package com.linleon.reader.core.database.repository

import com.linleon.reader.core.database.dao.BookHeadingConfigDao
import com.linleon.reader.core.database.dao.FolderScanConfigDao
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanRepository
import com.linleon.reader.model.HeadingDetectionMode
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.HeadingRuleConfig
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.TextStructureRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomFolderScanRepository(
    private val dao: FolderScanConfigDao,
) : FolderScanRepository {
    override fun observeConfigs(): Flow<List<FolderScanConfig>> = dao.observeConfigs().map { list -> list.map { it.toDomain() } }

    override suspend fun getConfig(treeUri: String): FolderScanConfig? = dao.getConfig(treeUri)?.toDomain()

    override suspend fun saveConfig(config: FolderScanConfig) {
        dao.upsertConfig(config.toEntity())
    }

    override suspend fun markScanned(
        treeUri: String,
        scannedAtEpochMs: Long,
    ) {
        dao.markScanned(treeUri, scannedAtEpochMs)
    }

    override suspend fun setEnabled(
        treeUri: String,
        enabled: Boolean,
    ) {
        dao.setEnabled(treeUri, enabled)
    }

    override suspend fun deleteConfig(treeUri: String) {
        dao.deleteConfig(treeUri)
    }

    private fun FolderScanConfigEntity.toDomain(): FolderScanConfig =
        FolderScanConfig(
            treeUri = treeUri,
            displayName = displayName,
            includeSubfolders = includeSubfolders,
            enabledFormats =
                enabledFormatsCsv
                    .split(',')
                    .mapNotNull { raw -> runCatching { BookFormat.valueOf(raw.trim()) }.getOrNull() }
                    .toSet()
                    .ifEmpty { BookFormat.entries.toSet() },
            discoverTxt = discoverTxt,
            minTxtSizeBytes = minTxtSizeBytes,
            includeHiddenFiles = includeHiddenFiles,
            includeHiddenFolders = includeHiddenFolders,
            excludedPaths =
                excludedPathsEncoded
                    .split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet(),
            excludedPatterns = excludedPatternsEncoded.split('\n').map { it.trim() }.filter { it.isNotEmpty() },
            lastScannedAtEpochMs = lastScannedAtEpochMs,
            isEnabled = isEnabled,
        )

    private fun FolderScanConfig.toEntity(): FolderScanConfigEntity =
        FolderScanConfigEntity(
            treeUri = treeUri,
            displayName = displayName,
            includeSubfolders = includeSubfolders,
            enabledFormatsCsv = enabledFormats.joinToString(",") { it.name },
            discoverTxt = discoverTxt,
            minTxtSizeBytes = minTxtSizeBytes.coerceAtLeast(0L),
            includeHiddenFiles = includeHiddenFiles,
            includeHiddenFolders = includeHiddenFolders,
            excludedPathsEncoded = excludedPaths.joinToString("\n"),
            excludedPatternsEncoded = excludedPatterns.joinToString("\n"),
            lastScannedAtEpochMs = lastScannedAtEpochMs,
            isEnabled = isEnabled,
        )
}

class RoomTextStructureRepository(
    private val dao: BookHeadingConfigDao,
) : TextStructureRepository {
    override fun observeRuleConfig(bookId: BookId): Flow<HeadingRuleConfig?> = dao.observeConfig(bookId.value).map { it?.toDomain() }

    override suspend fun getRuleConfig(bookId: BookId): HeadingRuleConfig? = dao.getConfig(bookId.value)?.toDomain()

    override suspend fun saveRuleConfig(
        config: HeadingRuleConfig,
        initialConfig: HeadingRuleConfig?,
    ) {
        val existing = dao.getConfig(config.bookId.value)
        val snapshot = (existing?.toDomain() ?: initialConfig)?.let(::encodeSnapshot) ?: config.previousConfigJson
        dao.upsertConfig(config.copy(previousConfigJson = snapshot).toEntity())
    }

    override suspend fun undoLastRuleConfig(bookId: BookId): HeadingRuleConfig? {
        val current = dao.getConfig(bookId.value) ?: return null
        val prevRaw = current.previousConfigJson ?: return null
        val restored = decodeSnapshot(bookId, prevRaw) ?: return null
        dao.upsertConfig(restored.copy(previousConfigJson = null).toEntity())
        return restored
    }

    private fun BookHeadingConfigEntity.toDomain(): HeadingRuleConfig =
        HeadingRuleConfig(
            bookId = BookId(bookId),
            detectChaptersEnabled = detectChaptersEnabled,
            suggestTitleEnabled = suggestTitleEnabled,
            preset = runCatching { HeadingPreset.valueOf(preset) }.getOrDefault(HeadingPreset.ENGLISH_CHAPTER),
            customRegex = customRegex,
            enableLocalLlmSuggestions = enableLocalLlmSuggestions,
            acceptedLlmHeadingLines = decodeIntSet(acceptedLlmLinesCsv),
            rejectedLlmHeadingLines = decodeIntSet(rejectedLlmLinesCsv),
            previousConfigJson = previousConfigJson,
            updatedAtEpochMs = updatedAtEpochMs,
            detectionMode =
                runCatching { HeadingDetectionMode.valueOf(detectionMode) }
                    .getOrDefault(HeadingDetectionMode.HEURISTICS),
            aiSampleChars = aiSampleChars.coerceAtLeast(1_000),
        )

    private fun HeadingRuleConfig.toEntity(): BookHeadingConfigEntity =
        BookHeadingConfigEntity(
            bookId = bookId.value,
            detectChaptersEnabled = detectChaptersEnabled,
            suggestTitleEnabled = suggestTitleEnabled,
            preset = preset.name,
            customRegex = customRegex,
            enableLocalLlmSuggestions = enableLocalLlmSuggestions,
            acceptedLlmLinesCsv = acceptedLlmHeadingLines.sorted().joinToString(","),
            rejectedLlmLinesCsv = rejectedLlmHeadingLines.sorted().joinToString(","),
            previousConfigJson = previousConfigJson,
            updatedAtEpochMs = updatedAtEpochMs,
            detectionMode = detectionMode.name,
            aiSampleChars = aiSampleChars,
        )

    private fun decodeIntSet(csv: String): Set<Int> =
        csv
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()

    private fun encodeSnapshot(config: HeadingRuleConfig): String =
        listOfNotNull(
            config.detectChaptersEnabled.toString(),
            config.suggestTitleEnabled.toString(),
            config.preset.name,
            config.customRegex.replace("\t", " ").replace("\n", " "),
            config.enableLocalLlmSuggestions.toString(),
            config.acceptedLlmHeadingLines.sorted().joinToString(","),
            config.rejectedLlmHeadingLines.sorted().joinToString(","),
            config.detectionMode.name,
            config.aiSampleChars.toString(),
            // Keep the legacy fields readable and store a lossless tail only when needed.
            config.customRegex.takeIf { '\t' in it || '\n' in it },
        ).joinToString(SNAPSHOT_SEP)

    private fun decodeSnapshot(
        bookId: BookId,
        raw: String,
    ): HeadingRuleConfig? {
        val parts = raw.split(SNAPSHOT_SEP, limit = SNAPSHOT_RAW_REGEX_INDEX + 1)
        if (parts.size < SNAPSHOT_MIN_FIELDS) return null
        val mode =
            parts
                .getOrNull(7)
                ?.let { runCatching { HeadingDetectionMode.valueOf(it) }.getOrNull() }
                ?: HeadingDetectionMode.HEURISTICS
        val sampleChars = parts.getOrNull(8)?.toIntOrNull() ?: LocalAiCatalog.DEFAULT_AI_SAMPLE_CHARS
        return HeadingRuleConfig(
            bookId = bookId,
            detectChaptersEnabled = parts[0].toBooleanStrictOrNull() ?: true,
            suggestTitleEnabled = parts[1].toBooleanStrictOrNull() ?: true,
            preset = runCatching { HeadingPreset.valueOf(parts[2]) }.getOrDefault(HeadingPreset.ENGLISH_CHAPTER),
            customRegex = parts.getOrNull(SNAPSHOT_RAW_REGEX_INDEX) ?: parts[3],
            enableLocalLlmSuggestions = parts[4].toBooleanStrictOrNull() ?: false,
            acceptedLlmHeadingLines = decodeIntSet(parts[5]),
            rejectedLlmHeadingLines = decodeIntSet(parts[6]),
            updatedAtEpochMs = System.currentTimeMillis(),
            detectionMode = mode,
            aiSampleChars = sampleChars,
        )
    }

    companion object {
        private const val SNAPSHOT_SEP = "\t"
        private const val SNAPSHOT_MIN_FIELDS = 7
        private const val SNAPSHOT_RAW_REGEX_INDEX = 9
    }
}
