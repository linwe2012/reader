package com.linleon.reader.feature.reader.lookup.custom

import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.DictionaryVisual
import com.linleon.reader.model.GoBoardEngine
import com.linleon.reader.model.GoMarkerType
import com.linleon.reader.model.GoPoint
import com.linleon.reader.model.StoneColor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            assertTrue("Bundled Go dictionary should contain at least 8 entries", pack.entries.size >= 8)

            for (entry in pack.entries) {
                val visual = entry.visual
                if (visual is DictionaryVisual.GoBoard) {
                    val snapshots = GoBoardEngine.simulate(entry.id, visual)
                    assertEquals(visual.totalStates, snapshots.size)
                }
                assertTrue("Entry ${entry.id} should have aliases", entry.aliases.isNotEmpty())
            }

            // Spot-check key teaching facts for the reference entries.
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

            val liberty = pack.entries.first { it.id == "liberty" }
            val libertySteps = GoBoardEngine.simulate(liberty.id, liberty.visual as DictionaryVisual.GoBoard)
            assertEquals(
                4,
                GoBoardEngine.groupAndLiberties(5, libertySteps[0].stones, GoPoint(2, 2)).liberties.size,
            )
            assertEquals(
                3,
                GoBoardEngine.groupAndLiberties(5, libertySteps[1].stones, GoPoint(2, 2)).liberties.size,
            )
            assertEquals(
                5,
                GoBoardEngine.groupAndLiberties(5, libertySteps[2].stones, GoPoint(2, 2)).liberties.size,
            )

            val capture = pack.entries.first { it.id == "capture" }
            val captureSteps = GoBoardEngine.simulate(capture.id, capture.visual as DictionaryVisual.GoBoard)
            assertEquals(4, captureSteps.size)
            assertEquals(StoneColor.BLACK, captureSteps[1].lastMoveColor)
            assertEquals(0, captureSteps[1].capturedLastMove.size)
            assertEquals(StoneColor.WHITE, captureSteps[2].lastMoveColor)
            assertEquals(GoPoint(4, 4), captureSteps[2].lastMove)
            assertEquals(0, captureSteps[2].capturedLastMove.size)
            assertTrue(
                captureSteps[2].markers.any { it.point == GoPoint(3, 2) && it.type == GoMarkerType.DANGER },
            )
            assertEquals(StoneColor.BLACK, captureSteps[3].lastMoveColor)
            assertEquals(setOf(GoPoint(1, 2), GoPoint(2, 2)), captureSteps[3].capturedLastMove)
            assertEquals("石を取る", capture.title.ja)

            val komi = pack.entries.first { it.id == "komi" }
            assertEquals(DictionaryVisual.None, komi.visual)

            assertEquals("呼吸点", liberty.title.ja)

            CustomDictionaryStore.preload(context)
            assertNotNull(CustomDictionaryStore.lookup("打吃"))
            assertNotNull(CustomDictionaryStore.lookup("シチョウ"))
            assertNotNull(CustomDictionaryStore.lookup("seki"))
            assertNotNull(CustomDictionaryStore.lookup("liberty"))
            assertNotNull(CustomDictionaryStore.lookup("气"))
            assertNotNull(CustomDictionaryStore.lookup("氣"))
            assertNotNull(CustomDictionaryStore.lookup("呼吸点"))
            assertNull(CustomDictionaryStore.lookup("口气")?.takeIf { it.isExactMatch })
            assertNull(CustomDictionaryStore.lookup("气数")?.takeIf { it.isExactMatch })
            assertEquals("dame", CustomDictionaryStore.lookup("ダメ")?.entry?.id)
            assertNotNull(CustomDictionaryStore.lookup("提子"))
            assertNotNull(CustomDictionaryStore.lookup("石を取る"))
            assertEquals("prisoners", CustomDictionaryStore.lookup("アゲハマ")?.entry?.id)
            assertEquals("prisoners", CustomDictionaryStore.lookup("agehama")?.entry?.id)
            assertNotNull(CustomDictionaryStore.lookup("コミ"))

            // Spot-check outcomes for newly added fundamentals, life & death, tactics, and shapes.
            val suicide = pack.entries.first { it.id == "suicide" }
            val suicideSteps = GoBoardEngine.simulate(suicide.id, suicide.visual as DictionaryVisual.GoBoard)
            assertEquals(1, suicideSteps.last().capturedLastMove.size)

            val prisoners = pack.entries.first { it.id == "prisoners" }
            val prisonerSteps = GoBoardEngine.simulate(prisoners.id, prisoners.visual as DictionaryVisual.GoBoard)
            assertEquals(2, prisonerSteps[1].capturedLastMove.size)

            val connectAndDie = pack.entries.first { it.id == "connect_and_die" }
            val cadSteps = GoBoardEngine.simulate(connectAndDie.id, connectAndDie.visual as DictionaryVisual.GoBoard)
            assertEquals(3, cadSteps.last().capturedLastMove.size)

            val doubleAtari = pack.entries.first { it.id == "double_atari" }
            val daSteps = GoBoardEngine.simulate(doubleAtari.id, doubleAtari.visual as DictionaryVisual.GoBoard)
            assertEquals(1, daSteps.last().capturedLastMove.size)

            val ponnuki = pack.entries.first { it.id == "ponnuki" }
            val ponnukiSteps = GoBoardEngine.simulate(ponnuki.id, ponnuki.visual as DictionaryVisual.GoBoard)
            assertEquals(1, ponnukiSteps[1].capturedLastMove.size)

            val twoEyes = pack.entries.first { it.id == "two_eyes" }
            val twoEyesSteps = GoBoardEngine.simulate(twoEyes.id, twoEyes.visual as DictionaryVisual.GoBoard)
            assertTrue(twoEyesSteps.size >= 2)
            assertEquals("two_eyes", CustomDictionaryStore.lookup("两眼活棋")?.entry?.id)
            assertEquals("area_scoring", CustomDictionaryStore.lookup("数子法")?.entry?.id)
            assertEquals("tengen", CustomDictionaryStore.lookup("天元")?.entry?.id)
            assertEquals("one_space_high_pincer", CustomDictionaryStore.lookup("一间高夹")?.entry?.id)
            assertEquals("two_space_high_pincer", CustomDictionaryStore.lookup("二间高夹")?.entry?.id)
            assertNull(CustomDictionaryStore.lookup("高夹")?.takeIf { it.isExactMatch })
            assertEquals("two_space_enclosure", CustomDictionaryStore.lookup("大跳守角")?.entry?.id)

            // Spot-check newly added Joseki (定式) entries and interactive board sequences.
            assertEquals("mi_yuting_flying_knife", CustomDictionaryStore.lookup("芈氏飞刀")?.entry?.id)
            assertEquals("large_avalanche_joseki", CustomDictionaryStore.lookup("大雪崩")?.entry?.id)
            assertEquals("magic_sword_joseki", CustomDictionaryStore.lookup("妖刀定式")?.entry?.id)
            assertEquals("taisha_joseki", CustomDictionaryStore.lookup("大斜")?.entry?.id)
            assertEquals("komoku_attach_pull_back", CustomDictionaryStore.lookup("小目托退定式")?.entry?.id)
            assertEquals("double_wing_joseki", CustomDictionaryStore.lookup("双飞燕")?.entry?.id)
            val flyingKnife = pack.entries.first { it.id == "mi_yuting_flying_knife" }
            val flyingKnifeSteps = GoBoardEngine.simulate(flyingKnife.id, flyingKnife.visual as DictionaryVisual.GoBoard)
            assertEquals(17, flyingKnifeSteps.size)

            // Spot-check newly added Fuseki (19x19 layouts) and additional Joseki.
            assertEquals("chinese_fuseki", CustomDictionaryStore.lookup("中国流")?.entry?.id)
            assertEquals("high_chinese_fuseki", CustomDictionaryStore.lookup("高中国流")?.entry?.id)
            assertEquals("mini_chinese_fuseki", CustomDictionaryStore.lookup("迷你中国流")?.entry?.id)
            assertEquals("kobayashi_fuseki", CustomDictionaryStore.lookup("小林流")?.entry?.id)
            assertEquals("sanrensei_fuseki", CustomDictionaryStore.lookup("三连星")?.entry?.id)
            assertEquals("cosmic_style_fuseki", CustomDictionaryStore.lookup("宇宙流")?.entry?.id)
            assertEquals("shusaku_fuseki", CustomDictionaryStore.lookup("秀策流")?.entry?.id)
            assertEquals("shin_fuseki", CustomDictionaryStore.lookup("新布局")?.entry?.id)
            assertEquals("yigai_joseki", CustomDictionaryStore.lookup("倚盖定式")?.entry?.id)
            assertEquals("daochuilian_joseki", CustomDictionaryStore.lookup("倒垂莲")?.entry?.id)
            assertEquals("ai_attach_enclosure_joseki", CustomDictionaryStore.lookup("碰无忧角")?.entry?.id)
            assertEquals("san_san_shoulder_hit_joseki", CustomDictionaryStore.lookup("三三肩冲定式")?.entry?.id)
            val chinese = pack.entries.first { it.id == "chinese_fuseki" }
            assertEquals(19, (chinese.visual as DictionaryVisual.GoBoard).boardSize)
        }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsGzipPayloadExceedingMaxDecompressedBytes() {
        val oversized =
            """{"schemaVersion":1,"packId":"big","name":{"en":"Big"},"domain":"go","entries":[]}"""
        val gzBytes =
            ByteArrayOutputStream()
                .also { out ->
                    GZIPOutputStream(out).use { it.write(oversized.toByteArray(Charsets.UTF_8)) }
                }.toByteArray()
        DictionaryPackParser.parseStream(ByteArrayInputStream(gzBytes), maxDecompressedBytes = 32)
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

    @Test
    fun loadsAndValidatesBundledChessXiangqiPokerAndBridgePacks() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val expectedPacks =
                mapOf(
                    "chess_dictionary" to "builtin-chess",
                    "xiangqi_dictionary" to "builtin-xiangqi",
                    "poker_dictionary" to "builtin-poker",
                    "bridge_dictionary" to "builtin-bridge",
                )
            val assetList = context.assets.list("dictionaries").orEmpty()
            for ((prefix, expectedPackId) in expectedPacks) {
                val assetFile =
                    requireNotNull(assetList.firstOrNull { it.startsWith("$prefix.") }) {
                        "Missing bundled $prefix asset in ${assetList.toList()}"
                    }
                val pack =
                    context.assets
                        .open("dictionaries/$assetFile")
                        .use(DictionaryPackParser::parseStream)
                assertEquals(expectedPackId, pack.packId)
                assertTrue("$expectedPackId should have >= 25 entries", pack.entries.size >= 25)
                var animatedCount = 0
                for (entry in pack.entries) {
                    assertTrue("${entry.id} must have aliases", entry.aliases.isNotEmpty())
                    val visual = entry.visual
                    if (visual is DictionaryVisual.SvgFrames) {
                        animatedCount++
                        assertTrue("${entry.id} must have >= 1 frame", visual.frames.isNotEmpty())
                        for (frame in visual.frames) {
                            val doc = parseSvgDocument(frame.svg, visual.width.toFloat(), visual.height.toFloat())
                            assertTrue("${entry.id} SVG should parse non-empty nodes", doc.nodes.isNotEmpty())
                        }
                    }
                }
                assertTrue("$expectedPackId should include animated SVG diagrams", animatedCount >= 15)
            }

            CustomDictionaryStore.preload(context)
            assertEquals("xiangqi_ma_hou_pao", CustomDictionaryStore.lookup("马后炮")?.entry?.id)
            assertEquals("xiangqi_dang_tou_pao", CustomDictionaryStore.lookup("当头炮")?.entry?.id)
            assertEquals("chess_en_passant", CustomDictionaryStore.lookup("en passant")?.entry?.id)
            assertEquals("chess_fianchetto", CustomDictionaryStore.lookup("fianchetto")?.entry?.id)
            assertEquals("chess_zugzwang", CustomDictionaryStore.lookup("zugzwang")?.entry?.id)
            assertEquals("poker_river", CustomDictionaryStore.lookup("河牌")?.entry?.id)
            assertEquals("poker_river", CustomDictionaryStore.lookup("river")?.entry?.id)
            assertEquals("poker_preflop", CustomDictionaryStore.lookup("翻前")?.entry?.id)
            assertEquals("poker_preflop", CustomDictionaryStore.lookup("pre-flop")?.entry?.id)
            assertEquals("poker_three_bet", CustomDictionaryStore.lookup("3-bet")?.entry?.id)
            assertEquals("poker_slow_play", CustomDictionaryStore.lookup("慢打")?.entry?.id)
            assertEquals("poker_slow_play", CustomDictionaryStore.lookup("slow play")?.entry?.id)
            assertEquals("poker_implied_odds", CustomDictionaryStore.lookup("implied odds")?.entry?.id)
            assertNotNull(CustomDictionaryStore.lookup("squeeze"))
            assertEquals("bridge_squeeze", CustomDictionaryStore.lookup("挤牌")?.entry?.id)
            assertEquals("bridge_finesse", CustomDictionaryStore.lookup("finesse")?.entry?.id)
        }
}
