package com.linleon.reader.feature.reader

import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.model.BookId
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.TocItem
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Link
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReadiumNavigationTest {
    @Test
    fun speechFollowKeepsDecimalNumbersTogether() =
        runBlocking {
            val paragraph = "Pi is 3.14.圆周率约为3.14。Next."
            val json = """{"href":"chapter.xhtml","type":"application/xhtml+xml","text":{"highlight":"$paragraph"}}"""
            val locator = ReadiumPublicationSession.toLocatorData(requireNotNull(ReadiumPublicationSession.fromLocatorJson(json)))
            var available = true
            val queue =
                ReadiumPublicationSession.collectSpeech(10, { available }) {
                    available = false
                    paragraph to locator
                }
            val expected = listOf("Pi is 3.14.", "圆周率约为3.14。", "Next.")
            assertEquals(expected, queue.map { it.text })
            assertEquals(expected, queue.map { JSONObject(it.locator.toJson()).getJSONObject("text").getString("highlight") })
        }

    @Test
    fun speechFollowParsesDenseElementOnce() =
        runBlocking {
            val paragraph = (1..200).joinToString(" ") { "Sentence $it." }
            val json = """{"href":"chapter.xhtml","type":"application/xhtml+xml","text":{"highlight":"$paragraph"}}"""
            val locator = ReadiumPublicationSession.toLocatorData(requireNotNull(ReadiumPublicationSession.fromLocatorJson(json)))
            var parses = 0
            val queue =
                ReadiumPublicationSession.collectSpeech(200, { true }, { raw ->
                    parses++
                    JSONObject(raw)
                }) { paragraph to locator }
            assertEquals(1, parses)
            assertEquals("Sentence 1.", JSONObject(queue.first().locator.toJson()).getJSONObject("text").getString("highlight"))
            assertEquals("Sentence 200.", JSONObject(queue.last().locator.toJson()).getJSONObject("text").getString("highlight"))
        }

    @Test
    fun speechFollowDistinguishesRepeatedSentencesByAdjacentText() =
        runBlocking {
            val json =
                """{"href":"chapter.xhtml","type":"application/xhtml+xml",
                "text":{"before":"Start. ","highlight":"Echo. Echo.","after":" End."}}"""
            val locator = ReadiumPublicationSession.toLocatorData(requireNotNull(ReadiumPublicationSession.fromLocatorJson(json)))
            var available = true
            val queue =
                ReadiumPublicationSession.collectSpeech(2, { available }) {
                    available = false
                    "Echo. Echo." to locator
                }
            val targets = queue.map { requireNotNull(ReadiumPublicationSession.fromLocatorJson(it.locator.toJson())) }
            assertEquals(listOf("Start. ", "Start. Echo. "), targets.map { it.text.before })
            assertEquals(listOf(" Echo. End.", " End."), targets.map { it.text.after })
            assertEquals(targets.map { it.text.before }, queue.map { it.locator.textBefore })
            assertEquals(targets.map { it.text.after }, queue.map { it.locator.textAfter })
        }

    @Test
    fun speechFollowSerializesEachSentence() =
        runBlocking {
            val json =
                """{"href":"chapter.xhtml","type":"application/xhtml+xml",
                "locations":{"fragments":["details"],"position":7},
                "text":{"highlight":"First. Second."}}"""
            val source = requireNotNull(ReadiumPublicationSession.fromLocatorJson(json))
            val locator = ReadiumPublicationSession.toLocatorData(source)
            val queue = ReadiumPublicationSession.collectSpeech(2, { true }) { "First. Second." to locator }
            val targets = queue.map { requireNotNull(ReadiumPublicationSession.fromLocatorJson(it.locator.toJson())) }
            assertEquals(listOf("First.", "Second."), targets.map { it.text.highlight })
            targets.forEach { assertEquals(source.locations, it.locations) }
            assertEquals("First. Second.", requireNotNull(ReadiumPublicationSession.fromLocatorJson(locator.toJson())).text.highlight)
        }

    @Test
    fun nearestBookmarkBreaksProgressTiesBySavedSection() {
        val toc = listOf(TocItem(href = "chapter.xhtml", title = "Chapter"))
        val bookmarks =
            listOf("intro", "details").map { section ->
                val json = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"fragments":["$section"]}}"""
                Bookmark(section, BookId("book"), json)
            }
        val current = requireNotNull(LocatorCodec.decode(bookmarks.last().locatorJson))
        assertEquals(1, findNearestBookmarkIndex(bookmarks, toc, 0, 0.0, current))
        val inline = current.copy(href = "chapter.xhtml#details", rawJson = null)
        assertEquals(1, findNearestBookmarkIndex(bookmarks, toc, 0, 0.0, inline))
        val separated = listOf(bookmarks.first(), bookmarks.last().copy(progression = 0.8))
        assertEquals(0, findNearestBookmarkIndex(separated, toc, 0, 0.1, current))
    }

    @Test
    fun bookmarkToggleDistinguishesSectionsWithoutProgression() {
        fun section(fragment: String) =
            """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"fragments":["$fragment"]}}"""

        val intro = Bookmark("intro", BookId("book"), section("intro"))
        val details = Bookmark("details", BookId("book"), section("details"))
        val current = requireNotNull(LocatorCodec.decode(details.locatorJson))
        val state = ReaderUiState(currentLocator = current, bookmarks = listOf(intro))
        assertNull(state.findPageBookmark())
        assertSame(details, state.copy(bookmarks = listOf(intro, details)).findPageBookmark())
        val inline = current.copy(href = "chapter.xhtml#details", rawJson = null)
        assertSame(details, state.copy(currentLocator = inline, bookmarks = listOf(intro, details)).findPageBookmark())
    }

    @Test
    fun nestedSectionResolvesToExactLink() {
        val root =
            requireNotNull(
                Link.fromJSON(
                    JSONObject(
                        """{"href":"chapter.xhtml","children":[{"href":"chapter.xhtml#intro",
                            "children":[{"href":"chapter.xhtml#details"}]}]}""",
                    ),
                ),
            )
        val links = listOf(root)
        assertSame(root, findTocLink(links, "chapter.xhtml"))
        assertSame(
            root.children
                .single()
                .children
                .single(),
            findTocLink(links, "chapter.xhtml#details"),
        )
        assertNull(findTocLink(links, "chapter.xhtml#absent"))
    }

    @Test
    fun drawerUsesSavedSectionWithinDocument() {
        val sections =
            listOf(
                TocItem(href = "chapter.xhtml#intro", title = "Intro"),
                TocItem(href = "chapter.xhtml#details", title = "Details"),
            )

        fun index(fragment: String): Int {
            val json = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"fragments":["$fragment"]}}"""
            val bookmark = Bookmark("section", BookId("book"), json)
            return resolveBookmarkChapterIndex(bookmark, sections)
        }

        assertEquals(1, index("details"))
        assertEquals(0, index("unknown"))
    }

    @Test
    fun savedLocatorRetainsSectionFragment() {
        val json = """{"href":"chapter.xhtml","type":"application/xhtml+xml","locations":{"fragments":["details"]}}"""
        val locator = requireNotNull(ReadiumPublicationSession.fromLocatorJson(json))
        val saved = ReadiumPublicationSession.toLocatorData(locator).toJson()
        val restored = requireNotNull(LocatorCodec.decode(saved))
        val target = requireNotNull(ReadiumPublicationSession.fromLocatorJson(restored.toJson()))
        assertEquals(listOf("details"), target.locations.fragments)
    }
}
