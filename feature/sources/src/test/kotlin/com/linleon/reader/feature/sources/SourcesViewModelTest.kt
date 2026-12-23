package com.linleon.reader.feature.sources

import com.linleon.reader.model.Book
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.DownloadRequest
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.RemoteCatalogPage
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourcesViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun openingRemoteBookEntryEnqueuesDownloadAndUpsertsLibraryBook() =
        runTest {
            val profiles =
                MutableStateFlow(
                    listOf(
                        SourceProfile(
                            id = "p1",
                            name = "Home Calibre",
                            type = SourceType.CALIBRE,
                            hostOrUrl = "http://localhost:8080/opds",
                        ),
                    ),
                )
            val profileRepo =
                object : SourceProfileRepository {
                    override fun observeProfiles(): Flow<List<SourceProfile>> = profiles

                    override suspend fun getProfile(profileId: String): SourceProfile? = profiles.value.firstOrNull { it.id == profileId }

                    override suspend fun saveProfile(
                        profile: SourceProfile,
                        password: String?,
                    ) {
                        profiles.value = profiles.value.filterNot { it.id == profile.id } + profile
                    }

                    override suspend fun deleteProfile(profileId: String) {
                        profiles.value = profiles.value.filterNot { it.id == profileId }
                    }

                    override suspend fun getDecryptedPassword(profileId: String): String? = null
                }

            val remoteBook =
                RemoteEntry(
                    id = "e1",
                    profileId = "p1",
                    kind = RemoteEntryKind.BOOK,
                    title = "Hyperion",
                    author = "Dan Simmons",
                    pathOrUrl = "http://localhost:8080/download/hyperion.epub",
                    format = BookFormat.EPUB,
                    sizeBytes = 1024L,
                )
            val catalogRepo =
                object : RemoteCatalogRepository {
                    override suspend fun browse(
                        profileId: String,
                        pathOrUrl: String?,
                    ): RemoteCatalogPage = RemoteCatalogPage(title = "Calibre", entries = listOf(remoteBook))

                    override suspend fun search(
                        profileId: String,
                        query: String,
                    ): RemoteCatalogPage = RemoteCatalogPage(title = "Search", entries = listOf(remoteBook))
                }

            val savedBooks = mutableListOf<Book>()
            val bookRepo =
                object : BookRepository {
                    override fun observeBooks(query: LibraryQuery): Flow<List<Book>> = MutableStateFlow(savedBooks)

                    override fun observeBook(bookId: BookId): Flow<Book?> = MutableStateFlow(savedBooks.firstOrNull { it.id == bookId })

                    override suspend fun getBook(bookId: BookId): Book? = savedBooks.firstOrNull { it.id == bookId }

                    override suspend fun upsertBookPreservingOverrides(book: Book): Boolean {
                        savedBooks += book
                        return true
                    }

                    override suspend fun updateMetadataOverride(
                        bookId: BookId,
                        override: BookMetadataOverride,
                    ) = Unit

                    override suspend fun markOpened(
                        bookId: BookId,
                        openedAtEpochMs: Long,
                    ) = Unit

                    override suspend fun updateDownloadState(
                        bookId: BookId,
                        state: DownloadState,
                        progress: Float,
                        localFilePath: String?,
                        fileSizeBytes: Long?,
                        checksumSha256: String?,
                    ) = Unit

                    override suspend fun markAccessRevoked(
                        bookId: BookId,
                        revoked: Boolean,
                    ) = Unit

                    override suspend fun removeFromLibrary(bookId: BookId) = Unit
                }

            val enqueued = mutableListOf<DownloadRequest>()
            val downloadManager =
                object : BookDownloadManager {
                    override suspend fun enqueueDownload(request: DownloadRequest) {
                        enqueued += request
                    }

                    override suspend fun pauseDownload(bookId: BookId) = Unit

                    override suspend fun resumeDownload(bookId: BookId) = Unit

                    override suspend fun cancelDownload(bookId: BookId) = Unit
                }

            val vm = SourcesViewModel(profileRepo, catalogRepo, bookRepo, downloadManager)
            advanceUntilIdle()
            vm.openProfile(profiles.value.first())
            advanceUntilIdle()
            assertEquals(
                1,
                vm.uiState.value.currentPage
                    ?.entries
                    ?.size,
            )

            vm.openEntry(remoteBook)
            advanceUntilIdle()
            assertEquals(1, savedBooks.size)
            assertEquals(DownloadState.QUEUED, savedBooks.first().downloadState)
            assertTrue(enqueued.any { it.title == "Hyperion" })
        }
}
