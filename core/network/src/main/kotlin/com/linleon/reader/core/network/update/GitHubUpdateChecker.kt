package com.linleon.reader.core.network.update

import com.linleon.reader.model.AppReleaseAsset
import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.AppUpdateInfo
import com.linleon.reader.model.VersionComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub Releases for newer Reader builds.
 * Sends no user data, book titles, or reading history.
 */
class GitHubUpdateChecker(
    private val releasesApiUrl: String = DEFAULT_RELEASES_API_URL,
    private val httpClient: OkHttpClient = defaultClient(),
) : AppUpdateChecker {
    override suspend fun checkForUpdate(
        currentVersion: String,
        includePrereleases: Boolean,
    ): Result<AppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request =
                    Request
                        .Builder()
                        .url(releasesApiUrl)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "Reader-Android/$currentVersion")
                        .get()
                        .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Update check failed (HTTP ${response.code})")
                    }
                    val body = response.body.string()
                    val releases = parseReleases(body)
                    releases
                        .filter { includePrereleases || !it.isPrerelease }
                        .filter { VersionComparator.compare(currentVersion, it.tagName) > 0 }
                        .maxWithOrNull { a, b -> VersionComparator.compare(b.tagName, a.tagName) }
                }
            }
        }

    internal fun parseReleases(json: String): List<AppUpdateInfo> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array =
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONArray().put(JSONObject(trimmed))
            }
        val items = mutableListOf<AppUpdateInfo>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val tagName = obj.optString("tag_name").trim()
            if (tagName.isEmpty() || tagName.startsWith(DICTIONARY_RELEASE_TAG_PREFIX, ignoreCase = true)) continue
            val assets = parseAssets(obj.optJSONArray("assets"))
            items +=
                AppUpdateInfo(
                    tagName = tagName,
                    version = VersionComparator.extractVersion(tagName),
                    title = obj.optString("name").ifBlank { tagName },
                    notes = obj.optString("body"),
                    htmlUrl = obj.optString("html_url"),
                    isPrerelease = obj.optBoolean("prerelease", false),
                    assets = assets,
                )
        }
        return items
    }

    private fun parseAssets(assetsArray: JSONArray?): List<AppReleaseAsset> {
        if (assetsArray == null) return emptyList()
        val assets = mutableListOf<AppReleaseAsset>()
        for (i in 0 until assetsArray.length()) {
            val asset = assetsArray.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            if (name.isEmpty() || url.isEmpty()) continue
            assets +=
                AppReleaseAsset(
                    name = name,
                    downloadUrl = url,
                    sizeBytes = asset.optLong("size", 0L),
                )
        }
        return assets
    }

    companion object {
        const val DEFAULT_RELEASES_API_URL = "https://api.github.com/repos/linwe2012/reader/releases?per_page=10"
        private const val DICTIONARY_RELEASE_TAG_PREFIX = "dict-"
        private const val TIMEOUT_SECONDS = 15L

        private fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
    }
}
