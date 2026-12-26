package com.linleon.reader.core.network

import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.smb.SmbClientAdapter
import com.linleon.reader.core.network.webdav.WebDavClientAdapter
import com.linleon.reader.model.RemoteCatalogPage
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.SourceType

/** Unified RemoteCatalogRepository routing SMB2/3, WebDAV, OPDS 1.2/2.0, and Calibre profiles. */
class NetworkRemoteCatalogRepository(
    private val profileRepository: SourceProfileRepository,
    private val opdsHttpClient: OpdsHttpClient,
    private val smbClientAdapter: SmbClientAdapter,
    private val webDavClientAdapter: WebDavClientAdapter = WebDavClientAdapter(),
) : RemoteCatalogRepository {
    override suspend fun browse(
        profileId: String,
        pathOrUrl: String?,
    ): RemoteCatalogPage {
        val profile =
            profileRepository.getProfile(profileId)
                ?: error("Source profile not found")
        val password = profileRepository.getDecryptedPassword(profileId)
        return when (profile.type) {
            SourceType.SMB -> {
                val targetPath = pathOrUrl ?: profile.basePath
                val entries = smbClientAdapter.browse(profile, password, targetPath)
                RemoteCatalogPage(
                    title = targetPath.ifBlank { profile.shareName ?: profile.name },
                    entries = entries,
                )
            }
            SourceType.WEBDAV -> {
                val entries = webDavClientAdapter.browse(profile, password, pathOrUrl)
                RemoteCatalogPage(
                    title = WebDavClientAdapter.displayTitleForPath(profile, pathOrUrl),
                    entries = entries,
                )
            }
            SourceType.OPDS_1_2, SourceType.OPDS_2_0, SourceType.CALIBRE -> {
                val url = pathOrUrl?.takeIf { it.isNotBlank() } ?: profile.hostOrUrl
                opdsHttpClient.fetchCatalog(profile.id, url, profile.username, password)
            }
        }
    }

    override suspend fun search(
        profileId: String,
        query: String,
    ): RemoteCatalogPage {
        val profile =
            profileRepository.getProfile(profileId)
                ?: error("Source profile not found")
        val password = profileRepository.getDecryptedPassword(profileId)
        return when (profile.type) {
            SourceType.SMB -> {
                val entries =
                    smbClientAdapter
                        .browse(profile, password, profile.basePath)
                        .filter { it.title.contains(query, ignoreCase = true) }
                RemoteCatalogPage(title = "Search: $query", entries = entries)
            }
            SourceType.WEBDAV -> {
                val entries =
                    webDavClientAdapter
                        .browse(profile, password, null)
                        .filter { it.title.contains(query, ignoreCase = true) }
                RemoteCatalogPage(title = "Search: $query", entries = entries)
            }
            SourceType.OPDS_1_2, SourceType.OPDS_2_0, SourceType.CALIBRE -> {
                opdsHttpClient.searchCatalog(profile.id, profile.hostOrUrl, query, profile.username, password)
            }
        }
    }
}
