package com.linleon.reader.core.network

import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.opds.OpdsParser
import com.linleon.reader.core.network.webdav.WebDavClientAdapter
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class Opds2AndWebDavTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var opdsClient: OpdsHttpClient
    private lateinit var webDavClient: WebDavClientAdapter

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        opdsClient = OpdsHttpClient()
        webDavClient = WebDavClientAdapter()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun parsesOpds2NavigationGroupsPublicationsCoversAndNextLink() {
        val json =
            """
            {
              "metadata": { "title": "Cloud OPDS 2" },
              "links": [
                { "rel": "next", "href": "/opds2?page=2", "type": "application/opds+json" },
                { "rel": "search", "href": "/opds2/search{?query}" }
              ],
              "navigation": [
                { "title": "Recently Added", "href": "/opds2/recent" }
              ],
              "groups": [
                {
                  "metadata": { "title": "Featured" },
                  "navigation": [
                    { "title": "Science Fiction", "href": "/opds2/scifi" }
                  ],
                  "publications": [
                    {
                      "metadata": {
                        "identifier": "urn:pub:group-1",
                        "title": "Solaris",
                        "author": [{ "name": "Stanislaw Lem" }, { "name": "Translator" }],
                        "subject": ["Classic", { "name": "Sci-Fi" }]
                      },
                      "links": [
                        {
                          "rel": "http://opds-spec.org/image/thumbnail",
                          "href": "/covers/solaris.jpg",
                          "type": "image/jpeg"
                        },
                        {
                          "rel": ["http://opds-spec.org/acquisition"],
                          "href": "/books/solaris.epub",
                          "type": "application/epub+zip"
                        }
                      ]
                    }
                  ]
                },
                {
                  "metadata": { "title": "More Shelves" },
                  "links": [
                    { "rel": "self", "href": "/opds2/shelves", "type": "application/opds+json" }
                  ]
                }
              ],
              "publications": [
                {
                  "metadata": {
                    "identifier": "urn:pub:root-1",
                    "title": "Dune",
                    "author": "Frank Herbert",
                    "belongsTo": { "series": { "name": "Dune Chronicles" } }
                  },
                  "images": [{ "href": "/covers/dune.png", "type": "image/png" }],
                  "links": [
                    { "rel": "alternate", "href": "/preview/dune.txt", "type": "text/plain" },
                    {
                      "rel": "http://opds-spec.org/acquisition/open-access",
                      "href": "/books/dune.pdf",
                      "type": "application/pdf"
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        val baseUrl = server.url("/opds2").toString()
        val page = OpdsParser.parse("p-opds2", baseUrl, json, contentType = null)

        assertEquals("Cloud OPDS 2", page.title)
        assertTrue(page.nextPageUrl!!.endsWith("/opds2?page=2"))
        assertNotNull(page.searchUrlTemplate)
        assertEquals(5, page.entries.size)

        val recent = page.entries[0]
        assertEquals(RemoteEntryKind.OPDS_FEED, recent.kind)
        assertEquals("Recently Added", recent.title)

        val dune = page.entries[1]
        assertEquals(RemoteEntryKind.BOOK, dune.kind)
        assertEquals("Dune", dune.title)
        assertEquals("Frank Herbert", dune.author)
        assertEquals(BookFormat.PDF, dune.format)
        assertEquals("Dune Chronicles", dune.series)
        assertTrue(dune.coverUrl!!.endsWith("/covers/dune.png"))
        assertTrue(dune.pathOrUrl.endsWith("/books/dune.pdf"))

        val scifi = page.entries[2]
        assertEquals(RemoteEntryKind.OPDS_FEED, scifi.kind)
        assertEquals("Science Fiction", scifi.title)

        val solaris = page.entries[3]
        assertEquals(RemoteEntryKind.BOOK, solaris.kind)
        assertEquals("Stanislaw Lem, Translator", solaris.author)
        assertEquals(BookFormat.EPUB, solaris.format)
        assertEquals(listOf("Classic", "Sci-Fi"), solaris.tags)
        assertTrue(solaris.coverUrl!!.endsWith("/covers/solaris.jpg"))

        val shelves = page.entries[4]
        assertEquals(RemoteEntryKind.OPDS_FEED, shelves.kind)
        assertEquals("More Shelves", shelves.title)
        assertTrue(shelves.pathOrUrl.endsWith("/opds2/shelves"))
    }

    @Test
    fun opdsClientSendsPreferredAcceptHeaderForOpds2AndAtom() =
        runTest {
            val payload = """{"metadata":{"title":"Empty"},"publications":[]}"""
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/opds+json")
                    .body(payload)
                    .build(),
            )

            val page = opdsClient.fetchCatalog("p1", server.url("/opds").toString())
            val recorded = server.takeRequest()

            assertEquals(OpdsHttpClient.CATALOG_ACCEPT_HEADER, recorded.headers["Accept"])
            assertEquals("Empty", page.title)
        }

    @Test
    fun preservesOpds1AtomParsingWithNextLinkAndCover() {
        val acqRel = OpdsParser.ACQUISITION_PREFIX
        val atomXml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Legacy Atom Catalog</title>
              <link rel="next" href="/atom?page=3" type="application/atom+xml"/>
              <link rel="search" href="/atom/search?q={searchTerms}" type="application/atom+xml"/>
              <entry>
                <id>urn:atom:1</id>
                <title>Neuromancer</title>
                <author><name>William Gibson</name></author>
                <category term="Cyberpunk"/>
                <link rel="http://opds-spec.org/image/thumbnail" href="/img/neuromancer.jpg" type="image/jpeg"/>
                <link rel="$acqRel" href="/dl/neuromancer.epub" type="application/epub+zip"/>
              </entry>
              <entry>
                <id>urn:atom:nav</id>
                <title>All Authors</title>
                <link rel="subsection" href="/atom/authors" type="application/atom+xml"/>
              </entry>
            </feed>
            """.trimIndent()
        val page = OpdsParser.parse("atom-1", server.url("/atom").toString(), atomXml, "application/atom+xml")

        assertEquals("Legacy Atom Catalog", page.title)
        assertTrue(page.nextPageUrl!!.endsWith("/atom?page=3"))
        assertTrue(page.searchUrlTemplate!!.contains("{searchTerms}"))
        assertEquals(2, page.entries.size)
        assertEquals(RemoteEntryKind.BOOK, page.entries[0].kind)
        assertEquals(BookFormat.EPUB, page.entries[0].format)
        assertTrue(page.entries[0].coverUrl!!.endsWith("/img/neuromancer.jpg"))
        assertEquals(RemoteEntryKind.OPDS_FEED, page.entries[1].kind)
    }

    @Test
    fun parsesNamespacedWebDavPropfindSkippingSelfAndUnsupportedFiles() {
        val requestUrl = server.url("/dav/My%20Books/").toString()
        val xml =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/My%20Books</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>My Books</d:displayname>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/My%20Books/Sci%20Fi/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>Sci Fi</d:displayname>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/My%20Books/C++%20Primer.epub</d:href>
                <d:propstat>
                  <d:prop>
                    <d:getcontentlength>4096</d:getcontentlength>
                    <d:getcontenttype>application/epub+zip</d:getcontenttype>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
                <d:propstat>
                  <d:prop><d:displayname/></d:prop>
                  <d:status>HTTP/1.1 404 Not Found</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/My%20Books/%E4%B8%89%E4%BD%93.pdf</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>三体</d:displayname>
                    <d:getcontentlength>2048</d:getcontentlength>
                    <d:getcontenttype>application/pdf</d:getcontenttype>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/My%20Books/cover.jpg</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>cover.jpg</d:displayname>
                    <d:getcontentlength>512</d:getcontentlength>
                    <d:getcontenttype>image/jpeg</d:getcontenttype>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
            """.trimIndent()

        val entries = WebDavClientAdapter.parseMultiStatus("wd-1", requestUrl, xml)
        assertEquals(3, entries.size)
        assertEquals(RemoteEntryKind.DIRECTORY, entries[0].kind)
        assertEquals("Sci Fi", entries[0].title)
        assertTrue(entries[0].pathOrUrl.endsWith("/dav/My%20Books/Sci%20Fi/"))

        assertEquals(RemoteEntryKind.BOOK, entries[1].kind)
        assertEquals("C++ Primer", entries[1].title)
        assertEquals(BookFormat.EPUB, entries[1].format)
        assertEquals(4096L, entries[1].sizeBytes)

        assertEquals(RemoteEntryKind.BOOK, entries[2].kind)
        assertEquals("三体", entries[2].title)
        assertEquals(BookFormat.PDF, entries[2].format)
        assertEquals(2048L, entries[2].sizeBytes)
    }

    @Test
    fun parsesUnprefixedWebDavResponses() {
        val requestUrl = server.url("/webdav/").toString()
        val xml =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <multistatus>
              <response>
                <href>/webdav/</href>
                <propstat>
                  <prop>
                    <displayname>webdav</displayname>
                    <resourcetype><collection/></resourcetype>
                  </prop>
                  <status>HTTP/1.1 200 OK</status>
                </propstat>
              </response>
              <response>
                <href>/webdav/notes.md</href>
                <propstat>
                  <prop>
                    <getcontentlength>128</getcontentlength>
                    <getcontenttype>text/markdown</getcontenttype>
                    <resourcetype/>
                  </prop>
                  <status>HTTP/1.1 200 OK</status>
                </propstat>
              </response>
            </multistatus>
            """.trimIndent()

        val entries = WebDavClientAdapter.parseMultiStatus("wd-2", requestUrl, xml)
        assertEquals(1, entries.size)
        assertEquals(RemoteEntryKind.BOOK, entries[0].kind)
        assertEquals("notes", entries[0].title)
        assertEquals(BookFormat.MARKDOWN, entries[0].format)
        assertEquals(128L, entries[0].sizeBytes)
    }

    @Test
    fun webDavBrowseSendsPropfindDepthAndBasicAuth() =
        runTest {
            val xml =
                """
                <?xml version="1.0" encoding="utf-8"?>
                <d:multistatus xmlns:d="DAV:">
                  <d:response>
                    <d:href>/dav/books/dune.txt</d:href>
                    <d:propstat>
                      <d:prop>
                        <d:displayname>dune.txt</d:displayname>
                        <d:getcontentlength>64</d:getcontentlength>
                        <d:getcontenttype>text/plain</d:getcontenttype>
                        <d:resourcetype/>
                      </d:prop>
                      <d:status>HTTP/1.1 200 OK</d:status>
                    </d:propstat>
                  </d:response>
                </d:multistatus>
                """.trimIndent()
            server.enqueue(MockResponse(code = 207, body = xml))

            val profile =
                SourceProfile(
                    id = "wd-auth",
                    name = "Nextcloud",
                    type = SourceType.WEBDAV,
                    hostOrUrl = server.url("/dav/books").toString(),
                    username = "alice",
                )
            val entries = webDavClient.browse(profile, password = "app-password")
            val req = server.takeRequest()

            assertEquals("PROPFIND", req.method)
            assertEquals("1", req.headers["Depth"])
            assertNotNull(req.headers["Authorization"])
            assertEquals(1, entries.size)
            assertEquals(BookFormat.TXT, entries[0].format)
        }

    @Test
    fun webDavDownloadStreamsFileAndReportsProgress() =
        runTest {
            val payload = "WEBDAV-BOOK-BYTES-0123456789"
            server.enqueue(MockResponse(code = 200, body = payload))

            val profile =
                SourceProfile(
                    id = "wd-dl",
                    name = "Koofr",
                    type = SourceType.WEBDAV,
                    hostOrUrl = server.url("/dav/books").toString(),
                    username = "reader",
                )
            val dest = File(tempFolder.root, "webdav-book.epub")
            var lastProgress = 0L
            val result =
                webDavClient.downloadFile(
                    profile = profile,
                    password = "pw",
                    remoteUrlOrPath = "webdav-book.epub",
                    destinationFile = dest,
                    onProgress = { done, _ -> lastProgress = done },
                )
            val req = server.takeRequest()

            assertEquals("GET", req.method)
            assertNotNull(req.headers["Authorization"])
            assertEquals(payload, dest.readText())
            assertEquals(payload.length.toLong(), result.bytesWritten)
            assertEquals(payload.length.toLong(), lastProgress)
            assertEquals(0L, result.resumedFromBytes)
            assertTrue(result.sha256Hex.isNotBlank())
        }

    @Test
    fun webDavRejectsNonHttpSchemesOffOriginAndTraversal() {
        val profile =
            SourceProfile(
                id = "wd-sec",
                name = "Cloud",
                type = SourceType.WEBDAV,
                hostOrUrl = server.url("/dav/books").toString(),
            )
        val rejectedTargets =
            listOf(
                "file:///etc/passwd",
                "https://evil.example.com/dav/books/a.epub",
                "../secret.epub",
                "%2e%2e/secret.epub",
            )
        for (target in rejectedTargets) {
            val error =
                runCatching {
                    WebDavClientAdapter.resolveTargetUrl(profile, target, trailingSlash = false)
                }.exceptionOrNull()
            assertTrue("Expected IOException for $target", error is IOException)
        }
        val validUrl = WebDavClientAdapter.resolveTargetUrl(profile, "Sci%20Fi", trailingSlash = true)
        assertTrue(validUrl.endsWith("/dav/books/Sci%20Fi/"))
        val rootError =
            runCatching {
                WebDavClientAdapter.resolveTargetUrl(profile, null, trailingSlash = true)
            }.exceptionOrNull()
        assertNull(rootError)
    }
}
