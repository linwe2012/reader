package com.linleon.reader.core.network

import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.opds.OpdsParser
import com.linleon.reader.core.network.smb.SmbClientAdapter
import com.linleon.reader.core.network.smb.SmbFileMetadata
import com.linleon.reader.core.network.smb.SmbTransport
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpdsAndSmbNetworkTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: OpdsHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OpdsHttpClient()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun parsesOpds1AtomWithPaginationAndAuth() =
        runTest {
            val acqRel = OpdsParser.ACQUISITION_PREFIX
            val atomXml =
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <feed>
                  <title>Calibre Library</title>
                  <link rel="next" href="/opds?page=2" type="application/atom+xml"/>
                  <link rel="search" href="/opds/search?query={searchTerms}" type="application/atom+xml"/>
                  <entry>
                    <id>urn:book:1</id>
                    <title>Foundation</title>
                    <author><name>Isaac Asimov</name></author>
                    <category label="Sci-Fi"/>
                    <link rel="$acqRel" href="/download/foundation.epub" type="application/epub+zip"/>
                  </entry>
                </feed>
                """.trimIndent()
            server.enqueue(MockResponse(code = 200, body = atomXml))

            val baseUrl = server.url("/opds").toString()
            val page = client.fetchCatalog("p1", baseUrl, username = "alice", password = "secret")
            val recorded = server.takeRequest()

            assertNotNull(recorded.headers["Authorization"])
            assertEquals("Calibre Library", page.title)
            assertEquals(1, page.entries.size)
            assertEquals("Foundation", page.entries.first().title)
            assertEquals("Isaac Asimov", page.entries.first().author)
            assertEquals(BookFormat.EPUB, page.entries.first().format)
            assertTrue(page.nextPageUrl!!.endsWith("/opds?page=2"))
        }

    @Test
    fun parsesOpds2JsonCatalog() {
        val json =
            """
            {
              "metadata": { "title": "OPDS 2.0 Feed" },
              "links": [{ "rel": "next", "href": "/feed?p=2" }],
              "navigation": [{ "title": "By Author", "href": "/authors" }],
              "publications": [{
                "metadata": {
                  "identifier": "id-42",
                  "title": "Dune",
                  "author": { "name": "Frank Herbert" },
                  "belongsTo": { "series": { "name": "Dune Chronicles" } }
                },
                "links": [{ "href": "/books/dune.pdf", "type": "application/pdf" }]
              }]
            }
            """.trimIndent()
        val baseUrl = server.url("/feed").toString()
        val page = OpdsParser.parse("p2", baseUrl, json, "application/opds+json")
        assertEquals("OPDS 2.0 Feed", page.title)
        assertEquals(2, page.entries.size)
        assertEquals(RemoteEntryKind.OPDS_FEED, page.entries[0].kind)
        assertEquals(RemoteEntryKind.BOOK, page.entries[1].kind)
        assertEquals(BookFormat.PDF, page.entries[1].format)
        assertEquals("Dune Chronicles", page.entries[1].series)
    }

    @Test
    fun resumesPartialHttpDownloadWithIfRangeAndVerifiesChecksum() =
        runTest {
            val fullPayload = "0123456789ABCDEFGHIJ"
            val url = server.url("/book.epub").toString()
            val dest = File(tempFolder.root, "book.epub")
            File(tempFolder.root, "book.epub.part").writeText("0123456789")
            File(tempFolder.root, "book.epub.part.meta").writeText(
                """{"url":"$url","etag":"\"v1\"","lastModified":null,"totalBytes":20}""",
            )

            val expectedFile = File(tempFolder.root, "expected.bin").apply { writeText(fullPayload) }
            val expectedSha = OpdsHttpClient.sha256File(expectedFile)

            server.enqueue(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("ETag", "\"v1\"")
                    .addHeader("Content-Range", "bytes 10-19/20")
                    .body("ABCDEFGHIJ")
                    .build(),
            )

            val result =
                client.downloadResumable(
                    url = url,
                    destinationFile = dest,
                    expectedSizeBytes = fullPayload.length.toLong(),
                    expectedChecksumSha256 = expectedSha,
                )
            val req = server.takeRequest()

            assertEquals("bytes=10-", req.headers["Range"])
            assertEquals("\"v1\"", req.headers["If-Range"])
            assertEquals(10L, result.resumedFromBytes)
            assertEquals(fullPayload, dest.readText())
            assertEquals(expectedSha, result.sha256Hex)
        }

    @Test
    fun discardsStaleHttpPartialFileWhenEtagChanges() =
        runTest {
            val url = server.url("/book-updated.epub").toString()
            val dest = File(tempFolder.root, "book-updated.epub")
            File(tempFolder.root, "book-updated.epub.part").writeText("OLD-VERSION")
            File(tempFolder.root, "book-updated.epub.part.meta").writeText(
                """{"url":"$url","etag":"\"v1\"","lastModified":null,"totalBytes":22}""",
            )

            val newPayload = "NEW-VERSION-COMPLETE!!"
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("ETag", "\"v2\"")
                    .addHeader("Content-Range", "bytes 11-21/22")
                    .body("-COMPLETE!!")
                    .build(),
            )
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("ETag", "\"v2\"")
                    .body(newPayload)
                    .build(),
            )

            val result =
                client.downloadResumable(
                    url = url,
                    destinationFile = dest,
                    expectedSizeBytes = newPayload.length.toLong(),
                )
            val firstReq = server.takeRequest()
            val secondReq = server.takeRequest()

            assertEquals("bytes=11-", firstReq.headers["Range"])
            assertEquals(null, secondReq.headers["Range"])
            assertEquals(0L, result.resumedFromBytes)
            assertEquals(newPayload, dest.readText())
        }

    @Test
    fun smbAdapterRetriesAfterDisconnectAndResumesChunkedRead() =
        runTest {
            val content = "SMB-BOOK-PAYLOAD-DATA".toByteArray()
            var attempts = 0
            val flakyTransport =
                object : SmbTransport {
                    override fun listDirectory(
                        profile: SourceProfile,
                        password: String?,
                        relativePath: String,
                    ): List<RemoteEntry> = emptyList()

                    override fun fileSize(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                    ): Long = content.size.toLong()

                    override fun fileMetadata(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                    ): SmbFileMetadata = SmbFileMetadata(content.size.toLong(), lastModifiedEpochMs = 1_700_000_000_000L)

                    override fun readChunk(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                        offset: Long,
                        length: Int,
                    ): ByteArray {
                        attempts += 1
                        if (attempts == 1) throw IOException("Simulated SMB transport reset")
                        val start = offset.toInt()
                        val end = (start + length).coerceAtMost(content.size)
                        return content.copyOfRange(start, end)
                    }
                }

            val adapter = SmbClientAdapter(transport = flakyTransport, maxRetries = 3, chunkSizeBytes = 8)
            val profile =
                SourceProfile(
                    id = "nas-1",
                    name = "Home NAS",
                    type = SourceType.SMB,
                    hostOrUrl = "192.168.1.10",
                    shareName = "Books",
                )
            val dest = File(tempFolder.root, "smb-book.epub")
            val result = adapter.downloadResumable(profile, "pass", "sci-fi/smb-book.epub", dest)

            assertTrue(attempts >= 2)
            assertEquals("SMB-BOOK-PAYLOAD-DATA", dest.readText())
            assertEquals(content.size.toLong(), result.bytesWritten)
        }

    @Test
    fun smbAdapterRestartsFromZeroWhenRemoteFileTimestampChanges() =
        runTest {
            val newContent = "UPDATED-SMB-PAYLOAD!!".toByteArray()
            val transport =
                object : SmbTransport {
                    override fun listDirectory(
                        profile: SourceProfile,
                        password: String?,
                        relativePath: String,
                    ): List<RemoteEntry> = emptyList()

                    override fun fileSize(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                    ): Long = newContent.size.toLong()

                    override fun fileMetadata(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                    ): SmbFileMetadata = SmbFileMetadata(newContent.size.toLong(), lastModifiedEpochMs = 2_000_000L)

                    override fun readChunk(
                        profile: SourceProfile,
                        password: String?,
                        remotePath: String,
                        offset: Long,
                        length: Int,
                    ): ByteArray {
                        val start = offset.toInt()
                        val end = (start + length).coerceAtMost(newContent.size)
                        return newContent.copyOfRange(start, end)
                    }
                }

            val dest = File(tempFolder.root, "changed.epub")
            File(tempFolder.root, "changed.epub.part").writeText("STALE-PART")
            File(tempFolder.root, "changed.epub.part.meta").writeText(
                """{"remotePath":"sci-fi/changed.epub","sizeBytes":${newContent.size},"lastModifiedEpochMs":1000000}""",
            )

            val adapter = SmbClientAdapter(transport = transport, maxRetries = 2, chunkSizeBytes = 16)
            val profile =
                SourceProfile(
                    id = "nas-1",
                    name = "Home NAS",
                    type = SourceType.SMB,
                    hostOrUrl = "192.168.1.10",
                    shareName = "Books",
                )
            val result = adapter.downloadResumable(profile, "pass", "sci-fi/changed.epub", dest)

            assertEquals(0L, result.resumedFromBytes)
            assertEquals("UPDATED-SMB-PAYLOAD!!", dest.readText())
        }

    @Test
    fun restartsCleanlyWhenHttp206OmitsContentRangeHeader() =
        runTest {
            val fullPayload = "0123456789ABCDEFGHIJ"
            val url = server.url("/missing-range.epub").toString()
            val dest = File(tempFolder.root, "missing-range.epub")
            File(tempFolder.root, "missing-range.epub.part").writeText("0123456789")
            File(tempFolder.root, "missing-range.epub.part.meta").writeText(
                """{"url":"$url","etag":"\"v1\"","lastModified":null,"totalBytes":20}""",
            )

            // Malformed 206 without Content-Range (would corrupt if blindly appended)
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("ETag", "\"v1\"")
                    .body(fullPayload)
                    .build(),
            )
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("ETag", "\"v1\"")
                    .body(fullPayload)
                    .build(),
            )

            val result = client.downloadResumable(url = url, destinationFile = dest)
            assertEquals(0L, result.resumedFromBytes)
            assertEquals(fullPayload, dest.readText())
        }

    @Test
    fun restartsCleanlyWhenHttp206HasWrongContentRangeStart() =
        runTest {
            val fullPayload = "0123456789ABCDEFGHIJ"
            val url = server.url("/wrong-range.epub").toString()
            val dest = File(tempFolder.root, "wrong-range.epub")
            File(tempFolder.root, "wrong-range.epub.part").writeText("0123456789")
            File(tempFolder.root, "wrong-range.epub.part.meta").writeText(
                """{"url":"$url","etag":"\"v1\"","lastModified":null,"totalBytes":20}""",
            )

            // Server claims bytes 0-19/20 instead of starting at offset 10
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("ETag", "\"v1\"")
                    .addHeader("Content-Range", "bytes 0-19/20")
                    .body(fullPayload)
                    .build(),
            )
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("ETag", "\"v1\"")
                    .body(fullPayload)
                    .build(),
            )

            val result = client.downloadResumable(url = url, destinationFile = dest)
            assertEquals(0L, result.resumedFromBytes)
            assertEquals(fullPayload, dest.readText())
        }

    @Test
    fun rejectsMalformedHttp206WhenBodyLengthDisagreesWithContentRange() =
        runTest {
            val url = server.url("/corrupt-range.epub").toString()
            val dest = File(tempFolder.root, "corrupt-range.epub")
            val part = File(tempFolder.root, "corrupt-range.epub.part").apply { writeText("0123456789") }
            val meta =
                File(tempFolder.root, "corrupt-range.epub.part.meta").apply {
                    writeText("""{"url":"$url","etag":"\"v1\"","lastModified":null,"totalBytes":20}""")
                }

            // Content-Range claims 10 bytes (10-19/20) but server sends only 4 bytes (and also rejects restart with 500)
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("ETag", "\"v1\"")
                    .addHeader("Content-Range", "bytes 10-19/20")
                    .body("ABCD")
                    .build(),
            )
            server.enqueue(MockResponse(code = 500))

            var threw = false
            try {
                client.downloadResumable(url = url, destinationFile = dest)
            } catch (_: IOException) {
                threw = true
            }
            assertTrue("Expected IOException on malformed 206 resume response", threw)
            assertTrue("Corrupted file must never be promoted", !dest.exists())
            assertTrue("Staging part must be cleaned up", !part.exists() && !meta.exists())
        }
}
