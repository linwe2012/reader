package com.linleon.reader.core.network.webdav

import com.linleon.reader.model.SourceProfile
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Safe HTTP(S) URL resolution, origin enforcement, and percent-decoding helpers for WebDAV. */
internal object WebDavUrlResolver {
    private const val HEX_RADIX = 16
    private const val HEX_SHIFT = 4
    private const val PERCENT_SEQ_LEN = 3
    private const val MAX_DECODE_PASSES = 2

    fun resolveTargetUrl(
        profile: SourceProfile,
        pathOrUrl: String?,
        trailingSlash: Boolean,
    ): String {
        val baseRoot = requireHttpUrl(profile.hostOrUrl, "Invalid WebDAV server URL")
        val trimmedBasePath = profile.basePath.trim('/')
        val rootUrl =
            if (trimmedBasePath.isEmpty()) {
                baseRoot
            } else {
                resolveSafeChild(baseRoot, trimmedBasePath, "Invalid WebDAV base path")
            }

        val rawTarget = pathOrUrl?.trim().orEmpty()
        val resolved =
            if (rawTarget.isEmpty()) {
                rootUrl
            } else {
                resolveSafeChild(rootUrl, rawTarget, "Invalid WebDAV target URL")
            }

        if (!isSameOrigin(baseRoot, resolved)) {
            throw IOException("WebDAV target URL must match configured server origin")
        }
        val urlString = resolved.toString()
        return if (trailingSlash && !urlString.endsWith("/")) "$urlString/" else urlString
    }

    fun displayTitleForPath(
        profile: SourceProfile,
        pathOrUrl: String?,
    ): String {
        val raw = pathOrUrl?.trim().orEmpty()
        val base = parseHttpUrl(profile.hostOrUrl)
        val parsed =
            if (raw.isEmpty() || base == null) {
                null
            } else if (raw.contains("://")) {
                raw.toHttpUrlOrNull()
            } else {
                base.resolve(raw)
            }
        return parsed
            ?.pathSegments
            ?.lastOrNull { it.isNotEmpty() }
            ?.takeIf { it.isNotBlank() }
            ?: profile.name
    }

    fun parseHttpUrl(raw: String): HttpUrl? =
        raw
            .trim()
            .toHttpUrlOrNull()
            ?.takeIf { it.scheme == "http" || it.scheme == "https" }

    fun isSameOrigin(
        expected: HttpUrl,
        candidate: HttpUrl,
    ): Boolean =
        expected.scheme == candidate.scheme &&
            expected.host.equals(candidate.host, ignoreCase = true) &&
            expected.port == candidate.port

    fun comparablePath(url: HttpUrl): String =
        url.pathSegments
            .filter { it.isNotEmpty() }
            .joinToString("/")

    fun hasTraversalSegment(rawPathOrUrl: String): Boolean {
        val withoutFragment = rawPathOrUrl.substringBefore('#').substringBefore('?')
        val pathOnly =
            if (withoutFragment.contains("://")) {
                val afterScheme = withoutFragment.substringAfter("://")
                if (afterScheme.contains('/')) afterScheme.substringAfter('/') else ""
            } else {
                withoutFragment
            }
        var candidate = pathOnly
        var found = false
        var pass = 0
        while (pass < MAX_DECODE_PASSES && !found) {
            if (candidate.split('/', '\\').any { it == ".." }) {
                found = true
            } else {
                val decoded = decodePercentUtf8(candidate)
                if (decoded == candidate) break
                candidate = decoded
                pass += 1
            }
        }
        return found || candidate.split('/', '\\').any { it == ".." }
    }

    private fun requireHttpUrl(
        raw: String,
        errorMessage: String,
    ): HttpUrl = parseHttpUrl(raw) ?: throw IOException(errorMessage)

    private fun resolveSafeChild(
        base: HttpUrl,
        rawTarget: String,
        errorMessage: String,
    ): HttpUrl {
        if (hasTraversalSegment(rawTarget)) {
            throw IOException("Path traversal is not allowed in WebDAV URLs")
        }
        val resolverBase = requireHttpUrl(base.toString().trimEnd('/') + "/", errorMessage)
        val candidate =
            if (rawTarget.contains("://")) {
                parseHttpUrl(rawTarget)
            } else {
                resolverBase.resolve(rawTarget)
            }
        return candidate ?: throw IOException(errorMessage)
    }

    private fun decodePercentUtf8(input: String): String {
        val out = ByteArrayOutputStream(input.length)
        var idx = 0
        while (idx < input.length) {
            val ch = input[idx]
            if (ch == '%' && idx + 2 < input.length) {
                val hi = input[idx + 1].digitToIntOrNull(HEX_RADIX)
                val lo = input[idx + 2].digitToIntOrNull(HEX_RADIX)
                if (hi != null && lo != null) {
                    out.write((hi shl HEX_SHIFT) + lo)
                    idx += PERCENT_SEQ_LEN
                    continue
                }
            }
            out.write(ch.toString().toByteArray(Charsets.UTF_8))
            idx += 1
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
