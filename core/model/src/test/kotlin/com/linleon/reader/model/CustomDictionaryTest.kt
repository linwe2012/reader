package com.linleon.reader.model

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomDictionaryTest {
    @Test
    fun registryMatchesExactAliasesAndShortPassages() =
        runTest {
            val registry = CustomDictionaryRegistry()
            registry.registerPack(samplePack())

            val exactZh = registry.lookup("倒扑")
            assertNotNull(exactZh)
            assertEquals("snapback", exactZh?.entry?.id)
            assertTrue(exactZh?.isExactMatch == true)

            val exactEn = registry.lookup("  Snapback! ")
            assertNotNull(exactEn)
            assertEquals("snapback", exactEn?.entry?.id)
            assertTrue(exactEn?.isExactMatch == true)

            val passageZh = registry.lookup("黑棋在这里走了一步倒扑")
            assertNotNull(passageZh)
            assertEquals("snapback", passageZh?.entry?.id)
            assertTrue(passageZh?.isExactMatch == false)

            assertNull(registry.lookup("this is unrelated text"))
        }

    @Test
    fun registryCachesGoBoardSimulationAndInvalidatesOnUnregister() =
        runTest {
            val registry = CustomDictionaryRegistry()
            val pack = samplePack()
            registry.registerPack(pack)
            val entry = pack.entries.first()
            val visual = entry.visual as DictionaryVisual.GoBoard

            val first = registry.getOrSimulateGoBoard(entry, visual)
            val second = registry.getOrSimulateGoBoard(entry, visual)
            assertSame(first, second)
            assertEquals(4, first.size)
            assertEquals(1, first[2].capturedLastMove.size)
            assertEquals(8, first[3].capturedLastMove.size)

            registry.unregisterPack(pack.packId)
            assertNull(registry.lookup("snapback"))
            assertEquals(0, registry.state.value.entryCount)
        }

    @Test
    fun ensureLoadedRunsLoaderOnlyOnce() =
        runTest {
            val registry = CustomDictionaryRegistry()
            var loadCalls = 0
            val loader: suspend () -> List<DictionaryPack> = {
                loadCalls++
                listOf(samplePack())
            }
            registry.ensureLoaded(loader = loader)
            registry.ensureLoaded(loader = loader)
            assertEquals(1, loadCalls)
            assertTrue(registry.state.value.isLoaded)
            assertEquals(1, registry.state.value.entryCount)
        }

    @Test
    fun disablingAndReenablingPackUpdatesLookupAndActiveCounts() =
        runTest {
            val registry = CustomDictionaryRegistry()
            val pack = samplePack()
            registry.registerPack(pack, isBundled = false)
            assertNotNull(registry.lookup("snapback"))
            assertEquals(1, registry.state.value.entryCount)
            assertEquals(1, registry.state.value.packs.size)
            val packs = registry.state.value.packs
            val firstPack = packs.first()
            assertTrue(!firstPack.isBundled)

            registry.setDisabledPackIds(setOf(pack.packId))
            assertNull(registry.lookup("snapback"))
            assertEquals(0, registry.state.value.entryCount)
            assertEquals(1, registry.state.value.packs.size)
            assertTrue(pack.packId in registry.state.value.disabledPackIds)

            registry.setDisabledPackIds(emptySet())
            assertNotNull(registry.lookup("snapback"))
            assertEquals(1, registry.state.value.entryCount)
        }

    private fun samplePack(): DictionaryPack =
        DictionaryPack(
            schemaVersion = 1,
            packId = "test-go",
            name = LocalizedDictText(en = "Test Go", zh = "测试围棋", ja = "テスト囲碁"),
            domain = "go",
            priority = 10,
            entries =
                listOf(
                    DictionaryEntry(
                        id = "snapback",
                        packId = "test-go",
                        title = LocalizedDictText(en = "Snapback", zh = "倒扑", ja = "ウッテガエシ"),
                        reading = "dàopū · uttegaeshi",
                        category = "Tactics",
                        aliases = listOf("snapback", "倒扑", "ウッテガエシ"),
                        summary = LocalizedDictText(en = "Recapture trap", zh = "反提陷阱", ja = "取り返す手筋"),
                        visual =
                            DictionaryVisual.GoBoard(
                                boardSize = 6,
                                initialBlack =
                                    listOf(
                                        GoPoint(0, 0),
                                        GoPoint(0, 1),
                                        GoPoint(0, 2),
                                        GoPoint(1, 3),
                                        GoPoint(2, 3),
                                        GoPoint(3, 3),
                                        GoPoint(4, 2),
                                        GoPoint(4, 1),
                                        GoPoint(4, 0),
                                    ),
                                initialWhite =
                                    listOf(
                                        GoPoint(1, 0),
                                        GoPoint(2, 0),
                                        GoPoint(3, 0),
                                        GoPoint(3, 1),
                                        GoPoint(3, 2),
                                        GoPoint(2, 2),
                                        GoPoint(1, 2),
                                    ),
                                initialNote = LocalizedDictText(en = "Init", zh = "初始", ja = "初期"),
                                steps =
                                    listOf(
                                        GoStep(StoneColor.BLACK, GoPoint(2, 1), LocalizedDictText("1", "1", "1")),
                                        GoStep(StoneColor.WHITE, GoPoint(1, 1), LocalizedDictText("2", "2", "2")),
                                        GoStep(StoneColor.BLACK, GoPoint(2, 1), LocalizedDictText("3", "3", "3")),
                                    ),
                            ),
                    ),
                ),
        )
}
