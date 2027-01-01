package com.linleon.reader.feature.reader.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalDictionaryAppsTest {
    private val eudic =
        ExternalDictionaryApp(
            packageName = "com.eusoft.eudic",
            activityName = "com.eusoft.eudic.MainActivity",
            label = "欧路词典",
        )
    private val pleco =
        ExternalDictionaryApp(
            packageName = "com.pleco.chinesesystem",
            activityName = "com.pleco.chinesesystem.LookupActivity",
            label = "Pleco",
        )
    private val translate =
        ExternalDictionaryApp(
            packageName = "com.google.android.apps.translate",
            activityName = "com.google.android.apps.translate.TranslateActivity",
            label = "Translate",
        )

    @Test
    fun isEudicAppDetectsPackageAndLocalizedNames() {
        assertTrue(ExternalDictionaryApps.isEudicApp("com.eusoft.eudic", "Dictionary"))
        assertTrue(ExternalDictionaryApps.isEudicApp("com.eusoft.freeeudic", "Free"))
        assertTrue(ExternalDictionaryApps.isEudicApp("com.example.dict", "欧路词典"))
        assertTrue(ExternalDictionaryApps.isEudicApp("com.example.dict", "EUDIC Pro"))
        assertFalse(ExternalDictionaryApps.isEudicApp("com.pleco.chinesesystem", "Pleco"))
    }

    @Test
    fun resolveVisibleAppsDefaultsToEudicWhenUnconfigured() {
        val visible =
            ExternalDictionaryApps.resolveVisibleApps(
                installed = listOf(eudic, pleco, translate),
                pinnedIds = emptySet(),
                hasConfiguredPinned = false,
            )
        assertEquals(listOf(eudic), visible)
    }

    @Test
    fun resolveVisibleAppsRespectsExplicitEmptySelection() {
        val visible =
            ExternalDictionaryApps.resolveVisibleApps(
                installed = listOf(eudic, pleco, translate),
                pinnedIds = emptySet(),
                hasConfiguredPinned = true,
            )
        assertTrue(visible.isEmpty())
    }

    @Test
    fun resolveVisibleAppsMatchesByIdOrPackageName() {
        val visible =
            ExternalDictionaryApps.resolveVisibleApps(
                installed = listOf(eudic, pleco, translate),
                pinnedIds = setOf(pleco.id, translate.packageName),
                hasConfiguredPinned = true,
            )
        assertEquals(listOf(pleco, translate), visible)
    }

    @Test
    fun suggestCatalogDownloadsMatchesQueryScriptAndSkipsInstalled() {
        val zh = ExternalDictionaryApps.suggestCatalogDownloads("你好世界", emptySet())
        assertEquals(listOf("catalog_cc_cedict", "catalog_cc_canto"), zh.map { it.id })

        val zhAfterInstall = ExternalDictionaryApps.suggestCatalogDownloads("你好世界", setOf("catalog_cc_cedict"))
        assertEquals(listOf("catalog_cc_canto"), zhAfterInstall.map { it.id })

        val en = ExternalDictionaryApps.suggestCatalogDownloads("ephemeral", emptySet())
        assertEquals("catalog_oewn_2026", en.first().id)

        val ja = ExternalDictionaryApps.suggestCatalogDownloads("こんにちは", emptySet())
        assertEquals("catalog_jmdict_eng_common", ja.first().id)
    }

    @Test
    fun suggestCatalogDownloadsUsesSourceAndTargetLanguages() {
        val enToZh =
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = "serendipity",
                installedIds = emptySet(),
                sourceLanguage = "en",
                targetLanguage = "zh-CN",
            )
        assertEquals(listOf("catalog_ecdict_full", "catalog_oewn_2026"), enToZh.map { it.id })

        val enToEn =
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = "serendipity",
                installedIds = emptySet(),
                sourceLanguage = "en",
                targetLanguage = "en-US",
            )
        assertEquals("catalog_oewn_2026", enToEn.first().id)

        val jaKanji =
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = "漢字",
                installedIds = emptySet(),
                sourceLanguage = "ja",
                targetLanguage = "en",
            )
        assertEquals("catalog_jmdict_eng_common", jaKanji.first().id)

        val jaToFr =
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = "食べる",
                installedIds = emptySet(),
                sourceLanguage = "ja",
                targetLanguage = "fr-FR",
            )
        assertEquals("catalog_jmdict_fre", jaToFr.first().id)

        val frWord =
            ExternalDictionaryApps.suggestCatalogDownloads(
                query = "bonjour",
                installedIds = emptySet(),
                sourceLanguage = "fr",
                targetLanguage = "en",
            )
        assertEquals("catalog_kaikki_fr", frWord.first().id)

        val ruWord = ExternalDictionaryApps.suggestCatalogDownloads("привет", emptySet())
        assertEquals("catalog_kaikki_ru", ruWord.first().id)
    }

    @Test
    fun resolveVisibleAppsFiltersBySurfacePlacement() {
        val installed = listOf(eudic, pleco, translate)
        val pinned = setOf(eudic.id, pleco.id, translate.id)
        val placements =
            mapOf(
                eudic.id to com.linleon.reader.model.ExternalDictionaryPlacement.BOTH,
                pleco.id to com.linleon.reader.model.ExternalDictionaryPlacement.POPUP_ONLY,
                translate.packageName to com.linleon.reader.model.ExternalDictionaryPlacement.DEFINE_ONLY,
            )

        val popupApps =
            ExternalDictionaryApps.resolveVisibleApps(
                installed = installed,
                pinnedIds = pinned,
                hasConfiguredPinned = true,
                placements = placements,
                surface = ExternalDictionarySurface.POPUP,
            )
        assertEquals(listOf(eudic, pleco), popupApps)

        val defineApps =
            ExternalDictionaryApps.resolveVisibleApps(
                installed = installed,
                pinnedIds = pinned,
                hasConfiguredPinned = true,
                placements = placements,
                surface = ExternalDictionarySurface.DEFINE,
            )
        assertEquals(listOf(eudic, translate), defineApps)
    }

    @Test
    fun externalDictionaryPlacementCodecRoundTrips() {
        val original =
            mapOf(
                eudic.id to com.linleon.reader.model.ExternalDictionaryPlacement.POPUP_ONLY,
                pleco.id to com.linleon.reader.model.ExternalDictionaryPlacement.DEFINE_ONLY,
            )
        val encoded =
            com.linleon.reader.model.ExternalDictionaryPlacementCodec
                .encodeMap(original)
        val decoded =
            com.linleon.reader.model.ExternalDictionaryPlacementCodec
                .decodeMap(encoded)
        assertEquals(original, decoded)
    }
}
