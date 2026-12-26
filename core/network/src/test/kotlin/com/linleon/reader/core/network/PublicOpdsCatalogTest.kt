package com.linleon.reader.core.network

import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.model.PublicOpdsCatalogs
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PublicOpdsCatalogTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun curatedCatalogsHaveUniqueIdsAndOnlyAozoraUsesHttp() {
        val items = PublicOpdsCatalogs.items
        assertEquals(5, items.size)
        assertEquals(items.size, items.map { it.id }.toSet().size)
        items.forEach { item ->
            assertTrue(item.name.isNotBlank())
            assertTrue(item.description.isNotBlank())
            if (item.requiresCleartext) {
                assertTrue(item.url.startsWith("http://aozora.textlive.net/"))
            } else {
                assertTrue("Expected HTTPS for ${item.name}", item.url.startsWith("https://"))
            }
        }
    }

    @Test
    fun findMatchingProfileMatchesByIdOrNormalizedUrl() {
        val openLibrary = PublicOpdsCatalogs.items.first { it.id == "public_opds_open_library" }
        val byUrl =
            SourceProfile(
                id = "custom-id",
                name = "My Open Library",
                type = SourceType.OPDS_2_0,
                hostOrUrl = "https://openlibrary.org/opds",
            )
        assertNotNull(PublicOpdsCatalogs.findMatchingProfile(listOf(byUrl), openLibrary))
        assertNotNull(PublicOpdsCatalogs.findMatchingProfile(listOf(openLibrary.toSourceProfile(1L)), openLibrary))
        assertNull(PublicOpdsCatalogs.findMatchingProfile(emptyList(), openLibrary))
    }

    @Test
    fun opdsClientSendsIdentifiedUserAgentHeader() =
        runTest {
            val minimalOpds =
                """
                <?xml version="1.0" encoding="utf-8"?>
                <feed xmlns="http://www.w3.org/2005/Atom">
                    <title>Test Feed</title>
                </feed>
                """.trimIndent()
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/atom+xml")
                    .body(minimalOpds)
                    .build(),
            )
            val client = OpdsHttpClient()
            val page = client.fetchCatalog("p1", server.url("/opds").toString())
            assertEquals("Test Feed", page.title)
            val recorded = server.takeRequest()
            assertEquals(OpdsHttpClient.DEFAULT_USER_AGENT, recorded.headers["User-Agent"])
        }
}
