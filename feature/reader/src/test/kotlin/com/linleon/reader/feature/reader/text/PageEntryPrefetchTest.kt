package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageEntryPrefetchTest {
    private val pages =
        List(20) { i ->
            RenderedPage(listOf(TextBlock.Image(i, i, 0.0, "figure-$i")), i, 0, 0.0)
        }

    @Test
    fun heavyFiguresRemainWarmAcrossTwoPageWindowAndColdJumpStartsAtDestination() =
        runTest {
            // The 64-128 MiB session LRU holds 6+ full-size 1600px ARGB bitmaps simultaneously.
            val cache = LinkedHashMap<String, Unit>(8, 0.75f, true)
            val started = mutableListOf<String>()

            suspend fun enter(center: Int) {
                started.clear()
                prefetchPageImages(pages, center, { cache[it] != null }) { path ->
                    started += path
                    delay(10)
                    cache[path] = Unit
                    if (cache.size > 6) cache.remove(cache.keys.first())
                }
            }
            enter(0)
            assertEquals("figure-0", started.first())
            assertTrue(cache.containsKey("figure-1"))
            assertTrue(cache.containsKey("figure-2"))
            enter(1)
            assertTrue(cache.containsKey("figure-0"))
            assertTrue(cache.containsKey("figure-2"))
            assertTrue(cache.containsKey("figure-3"))
            enter(0)
            assertTrue("figure-0" !in started)
            enter(15)
            assertEquals("figure-15", started.first())
            assertTrue(cache.containsKey("figure-13"))
            assertTrue(cache.containsKey("figure-14"))
            assertTrue(cache.containsKey("figure-16"))
            assertTrue(cache.containsKey("figure-17"))
        }
}
