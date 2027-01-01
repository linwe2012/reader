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
}
