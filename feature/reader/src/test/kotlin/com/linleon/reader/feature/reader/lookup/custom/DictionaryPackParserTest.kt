package com.linleon.reader.feature.reader.lookup.custom

import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.GoBoardEngine
import com.linleon.reader.model.GoPoint
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictionaryPackParserTest {
    @Test
    fun loadsAndValidatesBundledGzipGoDictionaryAsset() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val assetFile =
                requireNotNull(
                    context.assets
                        .list("dictionaries")
                        ?.firstOrNull { it.startsWith("go_dictionary.") },
                ) { "Missing bundled go_dictionary asset" }
            val pack =
                context.assets
                    .open("dictionaries/$assetFile")
                    .use(DictionaryPackParser::parseStream)

            assertEquals("builtin-go", pack.packId)
            assertEquals(5, pack.entries.size)

            for (entry in pack.entries) {
                val visual = entry.visual as DictionaryVisual.GoBoard
                val snapshots = GoBoardEngine.simulate(entry.id, visual)
                assertEquals(visual.totalStates, snapshots.size)
                assertTrue("Entry ${entry.id} should have aliases", entry.aliases.isNotEmpty())
            }

            // Spot-check key teaching facts for the 5 reference entries.
            val snapback = pack.entries.first { it.id == "snapback" }
            val snapSteps = GoBoardEngine.simulate(snapback.id, snapback.visual as DictionaryVisual.GoBoard)
            assertEquals(1, snapSteps[2].capturedLastMove.size)
            assertEquals(8, snapSteps[3].capturedLastMove.size)

            val ko = pack.entries.first { it.id == "ko" }
            val koSteps = GoBoardEngine.simulate(ko.id, ko.visual as DictionaryVisual.GoBoard)
            assertEquals(1, koSteps[1].capturedLastMove.size)

            val seki = pack.entries.first { it.id == "seki" }
            val sekiVisual = seki.visual as DictionaryVisual.GoBoard
            val sekiBoard = GoBoardEngine.initialBoard(seki.id, sekiVisual)
            val blackLibs = GoBoardEngine.groupAndLiberties(sekiVisual.boardSize, sekiBoard, GoPoint(0, 0)).liberties
            val whiteLibs = GoBoardEngine.groupAndLiberties(sekiVisual.boardSize, sekiBoard, GoPoint(3, 0)).liberties
            assertEquals(setOf(GoPoint(2, 0), GoPoint(2, 1)), blackLibs)
            assertEquals(blackLibs, whiteLibs)

            CustomDictionaryStore.preload(context)
            assertNotNull(CustomDictionaryStore.lookup("打吃"))
            assertNotNull(CustomDictionaryStore.lookup("シチョウ"))
            assertNotNull(CustomDictionaryStore.lookup("seki"))
        }

    @Test
    fun parsesPlainJsonWithSvgFramesVisual() {
        val json =
            """
            {
              "schemaVersion": 1,
              "packId": "svg-demo",
              "name": { "en": "SVG Demo" },
              "domain": "general",
              "entries": [
                {
                  "id": "demo",
                  "title": { "en": "Demo Term" },
                  "aliases": ["demo"],
                  "summary": { "en": "An SVG animation sample." },
                  "visual": {
                    "type": "svg_frames",
                    "width": 120,
                    "height": 120,
                    "frames": [
                      { "svg": "<svg viewBox='0 0 120 120'></svg>", "durationMs": 800, "note": { "en": "Frame 1" } }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()

        val pack = DictionaryPackParser.parseJson(json)
        assertEquals(1, pack.entries.size)
        val visual = pack.entries.first().visual as DictionaryVisual.SvgFrames
        assertEquals(120, visual.width)
        assertEquals(1, visual.frames.size)
        val frameNote =
            visual.frames
                .first()
                .note
                ?.resolve("en")
        assertEquals("Frame 1", frameNote)

        // Verify transparent GZIP magic-byte decompression matches plain JSON.
        val gzBytes =
            ByteArrayOutputStream()
                .also { out ->
                    GZIPOutputStream(out).use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }.toByteArray()
        val gzPack = DictionaryPackParser.parseStream(ByteArrayInputStream(gzBytes))
        assertEquals(pack.packId, gzPack.packId)
        assertEquals(pack.entries.size, gzPack.entries.size)
    }
}
