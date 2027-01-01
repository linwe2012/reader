package com.linleon.reader.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.linleon.reader.core.network.crypto.CredentialVault
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.LocalAiModelManager
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.LocalAiModelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Manages LiteRT-LM `.litertlm` model weights stored in app-private storage (`filesDir/local_ai`)
 * so large model binaries never bloat the APK. Also probes Android AICore availability when present.
 */
class LocalAiModelStore(
    private val context: Context,
    private val credentialVault: CredentialVault? = null,
    private val okHttpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build(),
) : LocalAiModelManager {
    val cacheDir: File = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
    private val modelsDir: File = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
    private val importedIndexFile: File = File(modelsDir, IMPORTED_INDEX_FILE)
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _importedModels = MutableStateFlow(loadImportedModels())
    override val importedModels: Flow<List<LocalAiModelSpec>> = _importedModels.asStateFlow()

    private val _modelStates = MutableStateFlow(buildInitialStates())
    override val modelStates: Flow<Map<String, LocalAiModelState>> = _modelStates.asStateFlow()

    fun hasCloudApiKey(): Boolean =
        runCatching {
            !credentialVault?.getSecret(AI_CLOUD_API_KEY_ID).isNullOrBlank()
        }.getOrDefault(false)

    override suspend fun availability(
        preferredBackend: LocalAiBackend,
        selectedModelId: String?,
    ): LocalAiAvailability =
        withContext(Dispatchers.IO) {
            val aicore = probeAiCore()
            val hasApiKey = hasCloudApiKey()
            val allSpecs = LocalAiCatalog.models + _importedModels.value
            val installedSpecs =
                allSpecs.filter { spec ->
                    val file = modelFileFor(spec)
                    file.isFile && file.length() > 0L
                }
            val selectedInstalled =
                selectedModelId
                    ?.let { id -> installedSpecs.firstOrNull { it.id == id } }
                    ?: installedSpecs.firstOrNull()

            when (preferredBackend) {
                LocalAiBackend.OFF ->
                    LocalAiAvailability(
                        isAvailable = false,
                        activeBackend = LocalAiBackend.OFF,
                        activeLabel = "Turned off",
                        detail = "Enable a local AI backend in Settings to use AI heading detection and translation.",
                        aicoreStatus = aicore.status,
                        installedModelCount = installedSpecs.size,
                        isSystemRestricted = aicore.isSystemRestricted,
                        isSystemAiSupported = aicore.isAvailable,
                    )

                LocalAiBackend.AICORE ->
                    when {
                        aicore.isAvailable ->
                            LocalAiAvailability(
                                isAvailable = true,
                                activeBackend = LocalAiBackend.AICORE,
                                activeLabel = "System AI (AICore)",
                                detail = "Using Android's built-in on-device model.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = false,
                                isSystemAiSupported = true,
                            )

                        aicore.isSystemRestricted ->
                            LocalAiAvailability(
                                isAvailable = false,
                                activeBackend = LocalAiBackend.OFF,
                                activeLabel = "System AI unavailable",
                                detail =
                                    "Android reported: ${aicore.status}. Switch to Auto or LiteRT-LM " +
                                        "to use a downloaded model.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = true,
                                isSystemAiSupported = false,
                            )

                        aicore.status == AICORE_NOT_BUNDLED_LABEL ->
                            LocalAiAvailability(
                                isAvailable = false,
                                activeBackend = LocalAiBackend.OFF,
                                activeLabel = "System AI not included",
                                detail =
                                    "This build does not include the System AI client. Switch to Auto or " +
                                        "LiteRT-LM to use a downloaded model.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = false,
                                isSystemAiSupported = false,
                            )

                        else ->
                            LocalAiAvailability(
                                isAvailable = false,
                                activeBackend = LocalAiBackend.OFF,
                                activeLabel = aicore.status,
                                detail = "Switch to Auto or LiteRT-LM to use a downloaded model meanwhile.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = false,
                                isSystemAiSupported = false,
                            )
                    }

                LocalAiBackend.LITERT_LM ->
                    if (selectedInstalled != null) {
                        LocalAiAvailability(
                            isAvailable = true,
                            activeBackend = LocalAiBackend.LITERT_LM,
                            activeLabel = selectedInstalled.displayName,
                            detail = "Using local LiteRT-LM model stored on this device.",
                            aicoreStatus = aicore.status,
                            installedModelCount = installedSpecs.size,
                            isSystemRestricted = aicore.isSystemRestricted,
                            isSystemAiSupported = aicore.isAvailable,
                        )
                    } else {
                        LocalAiAvailability(
                            isAvailable = false,
                            activeBackend = LocalAiBackend.OFF,
                            activeLabel = "No local model installed",
                            detail = "Download a model below or import a .litertlm file from storage.",
                            aicoreStatus = aicore.status,
                            installedModelCount = 0,
                            isSystemRestricted = aicore.isSystemRestricted,
                            isSystemAiSupported = aicore.isAvailable,
                        )
                    }

                LocalAiBackend.CLOUD_API ->
                    if (hasApiKey) {
                        LocalAiAvailability(
                            isAvailable = true,
                            activeBackend = LocalAiBackend.CLOUD_API,
                            activeLabel = "Cloud API",
                            detail = "Using your configured OpenAI-compatible API endpoint.",
                            aicoreStatus = aicore.status,
                            installedModelCount = installedSpecs.size,
                            isSystemRestricted = aicore.isSystemRestricted,
                            isSystemAiSupported = aicore.isAvailable,
                        )
                    } else {
                        LocalAiAvailability(
                            isAvailable = false,
                            activeBackend = LocalAiBackend.OFF,
                            activeLabel = "Cloud API not configured",
                            detail = "Add an OpenAI-compatible API key in AI Settings.",
                            aicoreStatus = aicore.status,
                            installedModelCount = installedSpecs.size,
                            isSystemRestricted = aicore.isSystemRestricted,
                            isSystemAiSupported = aicore.isAvailable,
                        )
                    }

                LocalAiBackend.AUTO ->
                    when {
                        aicore.isAvailable ->
                            LocalAiAvailability(
                                isAvailable = true,
                                activeBackend = LocalAiBackend.AICORE,
                                activeLabel = "Auto → System AI (AICore)",
                                detail = "Using Android's built-in on-device model.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = false,
                                isSystemAiSupported = true,
                            )

                        selectedInstalled != null ->
                            LocalAiAvailability(
                                isAvailable = true,
                                activeBackend = LocalAiBackend.LITERT_LM,
                                activeLabel = "Auto → LiteRT-LM (${selectedInstalled.displayName})",
                                detail = "Using local LiteRT-LM model stored on this device.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = aicore.isSystemRestricted,
                                isSystemAiSupported = aicore.isAvailable,
                            )

                        hasApiKey ->
                            LocalAiAvailability(
                                isAvailable = true,
                                activeBackend = LocalAiBackend.CLOUD_API,
                                activeLabel = "Auto → Cloud API",
                                detail = "Using your configured OpenAI-compatible API endpoint.",
                                aicoreStatus = aicore.status,
                                installedModelCount = installedSpecs.size,
                                isSystemRestricted = aicore.isSystemRestricted,
                                isSystemAiSupported = aicore.isAvailable,
                            )

                        else ->
                            LocalAiAvailability(
                                isAvailable = false,
                                activeBackend = LocalAiBackend.OFF,
                                activeLabel = "Auto → Heuristics",
                                detail = "Download a local model or add an API key in AI Settings.",
                                aicoreStatus = aicore.status,
                                installedModelCount = 0,
                                isSystemRestricted = aicore.isSystemRestricted,
                                isSystemAiSupported = aicore.isAvailable,
                            )
                    }
            }
        }

    fun getInstalledModelFile(modelId: String?): File? {
        val allSpecs = LocalAiCatalog.models + _importedModels.value
        val candidate =
            modelId?.let { id -> allSpecs.firstOrNull { it.id == id } }
                ?: allSpecs.firstOrNull { spec ->
                    val f = modelFileFor(spec)
                    f.isFile && f.length() > 0L
                }
        return candidate?.let(::modelFileFor)?.takeIf { it.isFile && it.length() > 0L }
    }

    override suspend fun downloadModel(spec: LocalAiModelSpec): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (spec.downloadUrl.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Model has no download URL"))
            }
            val target = modelFileFor(spec)
            val temp = File(modelsDir, "${spec.fileName}.part")
            val job = currentCoroutineContext()[Job]
            if (job != null) activeJobs[spec.id] = job

            updateState(spec.id) {
                LocalAiModelState(
                    modelId = spec.id,
                    isInstalled = false,
                    isDownloading = true,
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = spec.approxSizeBytes,
                    errorMessage = null,
                    filePath = null,
                )
            }

            try {
                val request = Request.Builder().url(spec.downloadUrl).build()
                val call = okHttpClient.newCall(request)
                activeCalls[spec.id] = call
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Download failed (HTTP ${response.code})")
                    }
                    val body = response.body
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: spec.approxSizeBytes
                    var downloaded = 0L
                    var lastReportedPct = -1
                    body.byteStream().use { input ->
                        FileOutputStream(temp).use { output ->
                            val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
                            while (currentCoroutineContext().isActive) {
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                val fraction =
                                    if (totalBytes > 0L) {
                                        (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                val pct = (fraction * 100f).toInt()
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    updateState(spec.id) {
                                        it.copy(
                                            isDownloading = true,
                                            progress = fraction,
                                            downloadedBytes = downloaded,
                                            totalBytes = totalBytes,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!currentCoroutineContext().isActive) {
                        throw CancellationException("Download canceled")
                    }
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    updateState(spec.id) {
                        LocalAiModelState(
                            modelId = spec.id,
                            isInstalled = true,
                            isDownloading = false,
                            progress = 1f,
                            downloadedBytes = target.length(),
                            totalBytes = target.length(),
                            errorMessage = null,
                            filePath = target.absolutePath,
                        )
                    }
                }
                Result.success(Unit)
            } catch (ex: CancellationException) {
                temp.delete()
                updateState(spec.id) {
                    LocalAiModelState(
                        modelId = spec.id,
                        isInstalled = target.isFile && target.length() > 0L,
                        isDownloading = false,
                        progress = 0f,
                        downloadedBytes = if (target.isFile) target.length() else 0L,
                        totalBytes = spec.approxSizeBytes,
                        errorMessage = null,
                        filePath = target.takeIf { it.isFile }?.absolutePath,
                    )
                }
                throw ex
            } catch (ex: Throwable) {
                temp.delete()
                val msg = ex.message?.takeIf { it.isNotBlank() } ?: "Download failed"
                updateState(spec.id) {
                    LocalAiModelState(
                        modelId = spec.id,
                        isInstalled = false,
                        isDownloading = false,
                        progress = 0f,
                        downloadedBytes = 0L,
                        totalBytes = spec.approxSizeBytes,
                        errorMessage = msg,
                        filePath = null,
                    )
                }
                Result.failure(ex)
            } finally {
                activeCalls.remove(spec.id)
                activeJobs.remove(spec.id)
            }
        }

    override fun cancelDownload(modelId: String) {
        activeCalls.remove(modelId)?.cancel()
        activeJobs.remove(modelId)?.cancel()
    }

    override suspend fun deleteModel(modelId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            cancelDownload(modelId)
            val allSpecs = LocalAiCatalog.models + _importedModels.value
            val spec =
                allSpecs.firstOrNull { it.id == modelId }
                    ?: return@withContext Result.failure(IllegalArgumentException("Model not found"))
            val file = modelFileFor(spec)
            if (file.exists()) file.delete()
            val part = File(modelsDir, "${spec.fileName}.part")
            if (part.exists()) part.delete()

            if (spec.isImported) {
                val updated = _importedModels.value.filterNot { it.id == modelId }
                _importedModels.value = updated
                saveImportedModels(updated)
                _modelStates.update { it - modelId }
            } else {
                updateState(modelId) {
                    LocalAiModelState(
                        modelId = modelId,
                        isInstalled = false,
                        isDownloading = false,
                        progress = 0f,
                        downloadedBytes = 0L,
                        totalBytes = spec.approxSizeBytes,
                    )
                }
            }
            Result.success(Unit)
        }

    override suspend fun importLocalModel(
        uriString: String,
        displayName: String?,
    ): Result<LocalAiModelSpec> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = uriString.toUri()
                val resolvedName =
                    displayName?.takeIf { it.isNotBlank() }
                        ?: queryDisplayName(uri)
                        ?: "imported-model.litertlm"
                val id = "imported-${UUID.randomUUID().toString().take(8)}"
                val safeFileName = "${id}_${resolvedName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
                val target = File(modelsDir, safeFileName)
                val input =
                    context.contentResolver.openInputStream(uri)
                        ?: error("Could not open selected model file.")
                input.use { stream ->
                    FileOutputStream(target).use { output ->
                        stream.copyTo(output, bufferSize = DOWNLOAD_BUFFER_BYTES)
                    }
                }
                if (target.length() <= 0L) {
                    target.delete()
                    error("Selected file is empty.")
                }
                val cleanTitle = resolvedName.removeSuffix(".litertlm").removeSuffix(".bin")
                val spec =
                    LocalAiModelSpec(
                        id = id,
                        displayName = cleanTitle,
                        fileName = safeFileName,
                        approxSizeBytes = target.length(),
                        downloadUrl = "",
                        description = "Imported from device storage.",
                        recommendedFor = formatStorageSize(target.length()),
                        isImported = true,
                    )
                val updated = _importedModels.value + spec
                _importedModels.value = updated
                saveImportedModels(updated)
                updateState(id) {
                    LocalAiModelState(
                        modelId = id,
                        isInstalled = true,
                        isDownloading = false,
                        progress = 1f,
                        downloadedBytes = target.length(),
                        totalBytes = target.length(),
                        filePath = target.absolutePath,
                    )
                }
                spec
            }
        }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
                }
        }.getOrNull()

    private data class AiCoreProbeResult(
        val status: String,
        val isAvailable: Boolean = false,
        val isSystemRestricted: Boolean = false,
    )

    private fun probeAiCore(): AiCoreProbeResult =
        runCatching {
            val clazz = Class.forName("com.google.mlkit.genai.prompt.Generation")
            val getClient = clazz.getMethod("getClient")
            val client = getClient.invoke(null) ?: return@runCatching AiCoreProbeResult(AICORE_NOT_BUNDLED_LABEL)
            val checkStatus = client.javaClass.getMethod("checkStatus")
            val future = checkStatus.invoke(client)
            val result =
                future
                    ?.javaClass
                    ?.getMethod("get")
                    ?.invoke(future)
            when (result?.toString()) {
                "AVAILABLE", "0" -> AiCoreProbeResult(status = AICORE_AVAILABLE_LABEL, isAvailable = true)
                "DOWNLOADABLE", "1" -> AiCoreProbeResult(status = AICORE_DOWNLOADABLE_LABEL)
                "DOWNLOADING", "2" -> AiCoreProbeResult(status = AICORE_DOWNLOADING_LABEL)
                "UNAVAILABLE", "3" ->
                    AiCoreProbeResult(
                        status = AICORE_UNAVAILABLE_LABEL,
                        isSystemRestricted = true,
                    )
                else -> AiCoreProbeResult(status = AICORE_UNKNOWN_LABEL)
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            classifyProbeFailure(error)
        }

    private fun classifyProbeFailure(error: Throwable): AiCoreProbeResult {
        var current: Throwable? = error
        var depth = 0
        var resolved: AiCoreProbeResult? = null
        while (current != null && depth < MAX_CAUSE_DEPTH && resolved == null) {
            resolved =
                when (current) {
                    is SecurityException ->
                        AiCoreProbeResult(
                            status = AICORE_RESTRICTED_LABEL,
                            isSystemRestricted = true,
                        )
                    is ClassNotFoundException, is NoClassDefFoundError, is NoSuchMethodException ->
                        AiCoreProbeResult(status = AICORE_NOT_BUNDLED_LABEL)
                    else -> null
                }
            current = current.cause
            depth++
        }
        return resolved ?: AiCoreProbeResult(status = AICORE_UNKNOWN_LABEL)
    }

    private fun modelFileFor(spec: LocalAiModelSpec): File = File(modelsDir, spec.fileName)

    private fun buildInitialStates(): Map<String, LocalAiModelState> {
        val allSpecs = LocalAiCatalog.models + _importedModels.value
        return allSpecs.associate { spec ->
            val file = modelFileFor(spec)
            val installed = file.isFile && file.length() > 0L
            spec.id to
                LocalAiModelState(
                    modelId = spec.id,
                    isInstalled = installed,
                    isDownloading = false,
                    progress = if (installed) 1f else 0f,
                    downloadedBytes = if (installed) file.length() else 0L,
                    totalBytes = if (installed) file.length() else spec.approxSizeBytes,
                    filePath = file.takeIf { installed }?.absolutePath,
                )
        }
    }

    private fun updateState(
        modelId: String,
        transform: (LocalAiModelState) -> LocalAiModelState,
    ) {
        _modelStates.update { current ->
            val existing = current[modelId] ?: LocalAiModelState(modelId = modelId)
            current + (modelId to transform(existing))
        }
    }

    private fun loadImportedModels(): List<LocalAiModelSpec> {
        if (!importedIndexFile.isFile) return emptyList()
        return runCatching {
            importedIndexFile
                .readLines(Charsets.UTF_8)
                .mapNotNull { line ->
                    val parts = line.split(INDEX_SEP)
                    if (parts.size < 4) return@mapNotNull null
                    val file = File(modelsDir, parts[2])
                    if (!file.isFile) return@mapNotNull null
                    val size = parts[3].toLongOrNull() ?: file.length()
                    LocalAiModelSpec(
                        id = parts[0],
                        displayName = parts[1],
                        fileName = parts[2],
                        approxSizeBytes = size,
                        downloadUrl = "",
                        description = "Imported from device storage.",
                        recommendedFor = formatStorageSize(size),
                        isImported = true,
                    )
                }
        }.getOrDefault(emptyList())
    }

    private fun saveImportedModels(list: List<LocalAiModelSpec>) {
        runCatching {
            val content =
                list.joinToString("\n") { spec ->
                    listOf(
                        spec.id,
                        spec.displayName.replace(INDEX_SEP, " ").replace("\n", " "),
                        spec.fileName,
                        spec.approxSizeBytes.toString(),
                    ).joinToString(INDEX_SEP)
                }
            importedIndexFile.writeText(content, Charsets.UTF_8)
        }
    }

    companion object {
        const val AI_CLOUD_API_KEY_ID = "ai_cloud_api_key"
        private const val MODELS_DIR_NAME = "local_ai"
        private const val CACHE_DIR_NAME = "local_ai_cache"
        private const val IMPORTED_INDEX_FILE = "imported_models.tsv"
        private const val INDEX_SEP = "\t"
        private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
        private const val AICORE_AVAILABLE_LABEL = "Available"
        private const val AICORE_DOWNLOADABLE_LABEL = "Downloadable via system"
        private const val AICORE_DOWNLOADING_LABEL = "Downloading via system"
        private const val AICORE_UNAVAILABLE_LABEL = "Unavailable on this device"
        private const val AICORE_RESTRICTED_LABEL = "Blocked by system"
        private const val AICORE_NOT_BUNDLED_LABEL = "Not included in this build"
        private const val AICORE_UNKNOWN_LABEL = "Unavailable"
        private const val MAX_CAUSE_DEPTH = 4

        fun formatStorageSize(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb >= 1000.0) {
                "%.1f GB".format(mb / 1024.0)
            } else {
                "%.0f MB".format(mb)
            }
        }
    }
}
