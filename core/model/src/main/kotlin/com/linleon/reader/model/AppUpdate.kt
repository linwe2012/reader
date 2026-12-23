package com.linleon.reader.model

/** Downloadable release asset attached to a GitHub Release. */
data class AppReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
)

/** Available Reader update resolved from GitHub Releases. */
data class AppUpdateInfo(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val assets: List<AppReleaseAsset>,
)

/** Checks for newer Reader releases without sending any reading data or user content. */
interface AppUpdateChecker {
    suspend fun checkForUpdate(
        currentVersion: String,
        includePrereleases: Boolean = true,
    ): Result<AppUpdateInfo?>
}

/** Semantic version comparison and ABI-aware APK asset selection. */
object VersionComparator {
    private val versionRegex = Regex("(\\d+)\\.(\\d+)(?:\\.(\\d+))?")

    fun extractVersion(tagOrVersion: String): String {
        val cleaned =
            tagOrVersion
                .trim()
                .removePrefix("preview-v")
                .removePrefix("preview-")
                .removePrefix("v")
        return versionRegex.find(cleaned)?.value ?: cleaned
    }

    /** Returns > 0 if [remote] is newer than [current], 0 if equal, < 0 if older. */
    fun compare(
        current: String,
        remote: String,
    ): Int {
        val curParts = parseParts(extractVersion(current))
        val remParts = parseParts(extractVersion(remote))
        val maxLen = maxOf(curParts.size, remParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val r = remParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    fun selectBestApkAsset(
        assets: List<AppReleaseAsset>,
        supportedAbis: List<String>,
    ): AppReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        for (abi in supportedAbis) {
            val match = apks.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) } ?: apks.firstOrNull()
    }

    private fun parseParts(version: String): List<Int> =
        version
            .split('.')
            .map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
}
