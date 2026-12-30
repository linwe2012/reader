package com.linleon.reader.feature.tts.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

/** HTTP response returned by [CloudTtsHttpTransport]. */
data class CloudHttpResponse(
    val statusCode: Int,
    val contentType: String?,
    val body: ByteArray,
) {
    val bodyText: String
        get() = body.toString(Charsets.UTF_8)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CloudHttpResponse) return false
        return statusCode == other.statusCode && contentType == other.contentType && body.contentEquals(other.body)
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + (contentType?.hashCode() ?: 0)
        result = 31 * result + body.contentHashCode()
        return result
    }
}

/** Injectable HTTP POST transport so cloud TTS engines are deterministic in JVM unit tests. */
interface CloudTtsHttpTransport {
    fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    ): CloudHttpResponse

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000
        const val DEFAULT_READ_TIMEOUT_MS = 60_000
    }
}

/** Standard [HttpURLConnection] transport for cloud TTS requests. */
class UrlConnectionCloudTtsHttpTransport : CloudTtsHttpTransport {
    override fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): CloudHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.doInput = true
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        headers.forEach { (key, value) ->
            connection.setRequestProperty(key, value)
        }
        return try {
            val payload = jsonBody.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { out ->
                out.write(payload)
                out.flush()
            }
            val status = connection.responseCode
            val contentType = connection.contentType
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body =
                if (stream != null) {
                    stream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    }
                } else {
                    ByteArray(0)
                }
            CloudHttpResponse(statusCode = status, contentType = contentType, body = body)
        } finally {
            connection.disconnect()
        }
    }
}

/** Decodes raw 16-bit LE PCM or RIFF/WAV payloads into mono float [SynthesizedAudio]. */
object CloudAudioDecoder {
    const val DEFAULT_SAMPLE_RATE = 24_000
    private const val PCM16_SCALE = 32768f

    fun decodePcmOrWav(
        bytes: ByteArray,
        mimeType: String? = null,
        defaultSampleRate: Int = DEFAULT_SAMPLE_RATE,
    ): SynthesizedAudio {
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        ) {
            return decodeWav(bytes, defaultSampleRate)
        }
        val parsedRate = parseRateFromMimeType(mimeType) ?: defaultSampleRate
        return SynthesizedAudio(
            samples = pcm16LeToFloatArray(bytes, 0, bytes.size, channels = 1),
            sampleRate = parsedRate,
        )
    }

    internal fun parseRateFromMimeType(mimeType: String?): Int? {
        if (mimeType.isNullOrBlank()) return null
        val match = RATE_REGEX.find(mimeType.lowercase(Locale.ROOT)) ?: return null
        return match.groupValues
            .getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 8_000..192_000 }
    }

    private fun decodeWav(
        bytes: ByteArray,
        fallbackSampleRate: Int,
    ): SynthesizedAudio {
        var offset = 12
        var audioFormat = 1
        var channels = 1
        var sampleRate = fallbackSampleRate
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = readIntLe(bytes, offset + 4).coerceAtLeast(0)
            val bodyStart = offset + 8
            if (bodyStart > bytes.size) break
            val available = (bytes.size - bodyStart).coerceAtLeast(0)
            val safeSize = chunkSize.coerceAtMost(available)
            when (id) {
                "fmt " -> {
                    if (safeSize >= 16) {
                        audioFormat = readShortLe(bytes, bodyStart)
                        channels = readShortLe(bytes, bodyStart + 2).coerceAtLeast(1)
                        sampleRate = readIntLe(bytes, bodyStart + 4).takeIf { it in 8_000..192_000 } ?: fallbackSampleRate
                        bitsPerSample = readShortLe(bytes, bodyStart + 14)
                    }
                }
                "data" -> {
                    dataOffset = bodyStart
                    dataSize = safeSize
                    break
                }
            }
            val paddedSize = if (chunkSize % 2 == 1) chunkSize + 1 else chunkSize
            offset = bodyStart + paddedSize
        }

        if (dataOffset < 0 || dataSize <= 0) {
            return SynthesizedAudio(FloatArray(0), sampleRate)
        }

        val samples =
            when {
                audioFormat == 3 && bitsPerSample == 32 ->
                    pcmFloat32LeToMono(bytes, dataOffset, dataSize, channels)
                bitsPerSample == 8 ->
                    pcmUint8ToMono(bytes, dataOffset, dataSize, channels)
                else ->
                    pcm16LeToFloatArray(bytes, dataOffset, dataSize, channels)
            }
        return SynthesizedAudio(samples = samples, sampleRate = sampleRate)
    }

    internal fun pcm16LeToFloatArray(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        channels: Int = 1,
    ): FloatArray {
        val safeChannels = channels.coerceAtLeast(1)
        val frameBytes = 2 * safeChannels
        val frameCount = length / frameBytes
        if (frameCount <= 0) return FloatArray(0)
        val out = FloatArray(frameCount)
        var pos = offset
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until safeChannels) {
                val lo = bytes[pos].toInt() and 0xFF
                val hi = bytes[pos + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toFloat() / PCM16_SCALE
                sum += sample
                pos += 2
            }
            out[i] = (sum / safeChannels).coerceIn(-1f, 1f)
        }
        return out
    }

    private fun pcmFloat32LeToMono(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
    ): FloatArray {
        val safeChannels = channels.coerceAtLeast(1)
        val frameBytes = 4 * safeChannels
        val frameCount = length / frameBytes
        if (frameCount <= 0) return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes, offset, frameCount * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(frameCount)
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until safeChannels) {
                sum += buffer.float
            }
            out[i] = (sum / safeChannels).coerceIn(-1f, 1f)
        }
        return out
    }

    private fun pcmUint8ToMono(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
    ): FloatArray {
        val safeChannels = channels.coerceAtLeast(1)
        val frameCount = length / safeChannels
        if (frameCount <= 0) return FloatArray(0)
        val out = FloatArray(frameCount)
        var pos = offset
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until safeChannels) {
                val u = bytes[pos++].toInt() and 0xFF
                sum += (u - 128) / 128f
            }
            out[i] = (sum / safeChannels).coerceIn(-1f, 1f)
        }
        return out
    }

    private fun readShortLe(
        bytes: ByteArray,
        offset: Int,
    ): Int = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readIntLe(
        bytes: ByteArray,
        offset: Int,
    ): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private val RATE_REGEX = Regex("""rate=(\d+)""")
}

/**
 * Bounded disk + in-memory LRU audio cache for cloud TTS responses.
 * Stores mono 16-bit LE PCM with an 8-byte header (`RPCM` + sampleRate) so re-listening,
 * seeking, and rewinding consume zero cloud quota.
 */
class CloudTtsAudioCache(
    private val cacheDir: File?,
    private val maxDiskBytes: Long = DEFAULT_MAX_DISK_BYTES,
) {
    private val memLock = Any()
    private val memoryLru = LinkedHashMap<String, SynthesizedAudio>(MAX_MEM_ENTRIES + 1, 0.75f, true)

    fun get(cacheKey: String): SynthesizedAudio? {
        val hashed = sha256Hex(cacheKey)
        synchronized(memLock) {
            memoryLru[hashed]?.let { return it }
        }
        val dir = cacheDir ?: return null
        val file = File(dir, "$hashed.rpcm")
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.size < HEADER_BYTES ||
                bytes[0] != MAGIC_0 ||
                bytes[1] != MAGIC_1 ||
                bytes[2] != MAGIC_2 ||
                bytes[3] != MAGIC_3
            ) {
                file.delete()
                return null
            }
            val sampleRate = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (sampleRate !in 8_000..192_000) {
                file.delete()
                return null
            }
            val samples = CloudAudioDecoder.pcm16LeToFloatArray(bytes, HEADER_BYTES, bytes.size - HEADER_BYTES, channels = 1)
            file.setLastModified(System.currentTimeMillis())
            SynthesizedAudio(samples = samples, sampleRate = sampleRate).also { putMemory(hashed, it) }
        }.getOrNull()
    }

    fun put(
        cacheKey: String,
        audio: SynthesizedAudio,
    ) {
        if (audio.samples.isEmpty() || audio.sampleRate <= 0) return
        val hashed = sha256Hex(cacheKey)
        putMemory(hashed, audio)
        val dir = cacheDir ?: return
        runCatching {
            dir.mkdirs()
            val target = File(dir, "$hashed.rpcm")
            val temp = File(dir, "$hashed.rpcm.tmp")
            val buf = ByteBuffer.allocate(HEADER_BYTES + audio.samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            buf.put(MAGIC_0)
            buf.put(MAGIC_1)
            buf.put(MAGIC_2)
            buf.put(MAGIC_3)
            buf.putInt(audio.sampleRate)
            for (sample in audio.samples) {
                val clamped = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                buf.putShort(clamped)
            }
            temp.writeBytes(buf.array())
            if (!temp.renameTo(target)) {
                target.writeBytes(buf.array())
                temp.delete()
            }
            trimDiskIfNeeded(dir)
        }
    }

    fun totalSizeBytes(): Long {
        val dir = cacheDir ?: return 0L
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun clear() {
        synchronized(memLock) { memoryLru.clear() }
        val dir = cacheDir ?: return
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private fun putMemory(
        hashed: String,
        audio: SynthesizedAudio,
    ) {
        synchronized(memLock) {
            memoryLru[hashed] = audio
            while (memoryLru.size > MAX_MEM_ENTRIES) {
                val oldest = memoryLru.keys.firstOrNull() ?: break
                memoryLru.remove(oldest)
            }
        }
    }

    private fun trimDiskIfNeeded(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".rpcm") }.orEmpty()
        var total = files.sumOf { it.length() }
        if (total <= maxDiskBytes) return
        val sortedOldestFirst = files.sortedBy { it.lastModified() }
        for (file in sortedOldestFirst) {
            if (total <= maxDiskBytes) break
            val len = file.length()
            if (file.delete()) {
                total -= len
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_MAX_DISK_BYTES = 120L * 1024L * 1024L
        private const val MAX_MEM_ENTRIES = 6
        private const val HEADER_BYTES = 8
        private const val MAGIC_0 = 'R'.code.toByte()
        private const val MAGIC_1 = 'P'.code.toByte()
        private const val MAGIC_2 = 'C'.code.toByte()
        private const val MAGIC_3 = 'M'.code.toByte()
    }
}

/**
 * Dependency-free JSON helper for cloud TTS payloads & responses so engines run identically
 * on Android and pure JVM unit tests without relying on Android's stubbed `org.json`.
 */
internal object CloudJson {
    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else ->
                    if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun findStringField(
        json: String,
        vararg keys: String,
    ): String? {
        for (key in keys) {
            val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            val match = regex.find(json) ?: continue
            val decoded = unescape(match.groupValues[1])
            if (decoded.isNotBlank()) return decoded
        }
        return null
    }

    fun findAllInlineData(json: String): List<Pair<String?, String>> {
        val results = mutableListOf<Pair<String?, String>>()
        val anchorRegex = Regex("\"(?:inlineData|inline_data)\"\\s*:\\s*\\{")
        for (match in anchorRegex.findAll(json)) {
            val startBrace = match.range.last
            val endBrace = findMatchingBrace(json, startBrace) ?: continue
            val block = json.substring(startBrace, endBrace + 1)
            val data = findStringField(block, "data")?.trim().orEmpty()
            if (data.isNotEmpty()) {
                val mime = findStringField(block, "mimeType", "mime_type")
                results += mime to data
            }
        }
        return results
    }

    private fun findMatchingBrace(
        json: String,
        openIndex: Int,
    ): Int? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in openIndex until json.length) {
            val ch = json[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return null
    }

    private fun unescape(raw: String): String {
        if (!raw.contains('\\')) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"', '\\', '/' -> {
                        sb.append(next)
                        i += 2
                    }
                    'b' -> {
                        sb.append('\b')
                        i += 2
                    }
                    'f' -> {
                        sb.append('\u000C')
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    't' -> {
                        sb.append('\t')
                        i += 2
                    }
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append(ch)
                        i++
                    }
                    else -> {
                        sb.append(next)
                        i += 2
                    }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
