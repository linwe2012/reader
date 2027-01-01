package com.linleon.reader.feature.reader.lookup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.linleon.reader.feature.reader.lookup.mdict.CatalogDictionaryItem
import com.linleon.reader.feature.reader.lookup.mdict.FreeDictionaryCatalog
import com.linleon.reader.model.ExternalDictionaryPlacement

/** Reader surface where an external dictionary app shortcut can be displayed. */
enum class ExternalDictionarySurface {
    POPUP,
    DEFINE,
}

/** An installed Android app activity that handles `ACTION_PROCESS_TEXT` for plain text lookups. */
data class ExternalDictionaryApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isEudic: Boolean = ExternalDictionaryApps.isEudicApp(packageName, label),
) {
    val id: String
        get() = "$packageName/$activityName"
}

/**
 * Discovers, filters, and launches external `ACTION_PROCESS_TEXT` dictionary apps directly
 * without forcing users through the Android system chooser pop-up on every lookup.
 */
object ExternalDictionaryApps {
    private val EUDIC_PACKAGES =
        setOf(
            "com.eusoft.eudic",
            "com.eusoft.freeeudic",
            "com.eusoft.eudic.en",
            "com.eusoft.es.en",
            "com.eusoft.fr.en",
            "com.eusoft.de.en",
        )

    /** Returns `true` if [packageName] or [label] corresponds to Eudic (欧路词典). */
    fun isEudicApp(
        packageName: String,
        label: String,
    ): Boolean {
        val pkg = packageName.lowercase()
        val name = label.lowercase()
        return pkg in EUDIC_PACKAGES ||
            pkg.contains("eudic") ||
            name.contains("eudic") ||
            name.contains("欧路") ||
            name.contains("歐路")
    }

    /** Queries all installed `ACTION_PROCESS_TEXT` (`text/plain`) handlers excluding this app. */
    fun queryInstalled(context: Context): List<ExternalDictionaryApp> {
        val intent =
            Intent(Intent.ACTION_PROCESS_TEXT).apply {
                type = "text/plain"
            }
        val pm = context.packageManager
        val selfPkg = context.packageName
        return runCatching {
            pm
                .queryIntentActivities(intent, 0)
                .asSequence()
                .filter { it.activityInfo.packageName != selfPkg }
                .map { info ->
                    val label =
                        runCatching { info.loadLabel(pm).toString().trim() }
                            .getOrDefault("")
                            .ifBlank { info.activityInfo.packageName }
                    ExternalDictionaryApp(
                        packageName = info.activityInfo.packageName,
                        activityName = info.activityInfo.name,
                        label = label,
                    )
                }.distinctBy { it.id }
                .sortedWith(
                    compareByDescending<ExternalDictionaryApp> { it.isEudic }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
                ).toList()
        }.getOrDefault(emptyList())
    }

    /** Resolves the configured placement for [app], defaulting to [ExternalDictionaryPlacement.BOTH]. */
    fun resolvePlacement(
        app: ExternalDictionaryApp,
        placements: Map<String, ExternalDictionaryPlacement>,
    ): ExternalDictionaryPlacement =
        placements[app.id] ?: placements[app.packageName] ?: ExternalDictionaryPlacement.BOTH

    /**
     * Resolves which external dictionary apps should appear as direct-launch buttons.
     *
     * When [hasConfiguredPinned] is `false` (user has never customized the list), Eudic is
     * enabled automatically if installed. Once the user explicitly toggles apps, only pinned IDs
     * (matching either `packageName/activityName` or `packageName`) are returned.
     *
     * When [surface] is non-null, results are further filtered by each app's [placements] setting.
     */
    fun resolveVisibleApps(
        installed: List<ExternalDictionaryApp>,
        pinnedIds: Set<String>,
        hasConfiguredPinned: Boolean,
        placements: Map<String, ExternalDictionaryPlacement> = emptyMap(),
        surface: ExternalDictionarySurface? = null,
    ): List<ExternalDictionaryApp> {
        val enabled =
            if (!hasConfiguredPinned) {
                installed.filter { it.isEudic }
            } else if (pinnedIds.isEmpty()) {
                emptyList()
            } else {
                installed.filter { app -> app.id in pinnedIds || app.packageName in pinnedIds }
            }
        if (surface == null) return enabled
        return enabled.filter { app ->
            val placement = resolvePlacement(app, placements)
            when (surface) {
                ExternalDictionarySurface.POPUP -> placement.showInPopup
                ExternalDictionarySurface.DEFINE -> placement.showInDefine
            }
        }
    }

    /** Loads the installed app/activity icon for [app] as an [ImageBitmap], or `null` if unavailable. */
    fun loadAppIcon(
        context: Context,
        app: ExternalDictionaryApp,
        sizePx: Int = 96,
    ): ImageBitmap? {
        val pm = context.packageManager
        val drawable =
            runCatching {
                pm.getActivityIcon(ComponentName(app.packageName, app.activityName))
            }.getOrNull()
                ?: runCatching {
                    pm.getApplicationIcon(app.packageName)
                }.getOrNull()
                ?: return null
        val safeSize = sizePx.coerceIn(32, 192)
        return runCatching {
            val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, safeSize, safeSize)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }

    /** Directly launches [app] with [text] via `ACTION_PROCESS_TEXT` (read-only). */
    fun launchApp(
        context: Context,
        app: ExternalDictionaryApp,
        text: String,
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val intent =
            Intent(Intent.ACTION_PROCESS_TEXT).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, clean)
                putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                setClassName(app.packageName, app.activityName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Suggests not-yet-installed open-license catalog dictionaries matching the script/language of
     * [query], optional [sourceLanguage] (e.g. book metadata language), and [targetLanguage]
     * (e.g. system/interface or preferred definition language).
     */
    fun suggestCatalogDownloads(
        query: String,
        installedIds: Set<String>,
        maxSuggestions: Int = 2,
        sourceLanguage: String? = null,
        targetLanguage: String? = null,
    ): List<CatalogDictionaryItem> {
        val clean = query.trim()
        val normSource = normalizeLanguageCode(sourceLanguage)
        val normTarget = normalizeLanguageCode(targetLanguage)
        val effectiveSource = resolveSourceLanguage(clean, normSource)
        val preferredIds =
            when (effectiveSource) {
                "en" ->
                    if (normTarget == "zh") {
                        listOf("catalog_ecdict_full", "catalog_oewn_2026")
                    } else {
                        listOf("catalog_oewn_2026", "catalog_ecdict_full")
                    }
                "zh" -> listOf("catalog_cc_cedict", "catalog_cc_canto")
                "ja" ->
                    when (normTarget) {
                        "fr" -> listOf("catalog_jmdict_fre", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "es" -> listOf("catalog_jmdict_spa", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "de" -> listOf("catalog_jmdict_ger", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "ru" -> listOf("catalog_jmdict_rus", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "nl" -> listOf("catalog_jmdict_dut", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "hu" -> listOf("catalog_jmdict_hun", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "sv" -> listOf("catalog_jmdict_swe", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        "sl" -> listOf("catalog_jmdict_slv", "catalog_jmdict_eng_common", "catalog_kanjidic2_en")
                        else -> listOf("catalog_jmdict_eng_common", "catalog_kanjidic2_en", "catalog_jmdict_eng")
                    }
                "ko" -> listOf("catalog_kaikki_ko", "catalog_oewn_2026")
                "vi" -> listOf("catalog_kaikki_vi", "catalog_oewn_2026")
                "fr" -> listOf("catalog_kaikki_fr", "catalog_oewn_2026")
                "pt" -> listOf("catalog_kaikki_pt", "catalog_oewn_2026")
                "ar" -> listOf("catalog_kaikki_ar", "catalog_oewn_2026")
                "it" -> listOf("catalog_kaikki_it", "catalog_oewn_2026")
                "ru" -> listOf("catalog_kaikki_ru", "catalog_oewn_2026")
                "de" -> listOf("catalog_kaikki_de", "catalog_oewn_2026")
                "es" -> listOf("catalog_kaikki_es", "catalog_oewn_2026")
                else ->
                    if (normTarget == "zh") {
                        listOf("catalog_ecdict_full", "catalog_cc_cedict", "catalog_oewn_2026")
                    } else {
                        listOf("catalog_cc_cedict", "catalog_oewn_2026")
                    }
            }
        val byId = FreeDictionaryCatalog.items.associateBy { it.id }
        return preferredIds
            .asSequence()
            .distinct()
            .filter { it !in installedIds }
            .mapNotNull { byId[it] }
            .take(maxSuggestions)
            .toList()
    }

    private fun resolveSourceLanguage(
        cleanQuery: String,
        normalizedHint: String,
    ): String {
        val hasKana = cleanQuery.any { it in '\u3040'..'\u30FF' }
        val hasHangul = cleanQuery.any { it in '\uAC00'..'\uD7AF' || it in '\u1100'..'\u11FF' }
        val hasHan = cleanQuery.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        val hasCyrillic = cleanQuery.any { it in '\u0400'..'\u04FF' }
        val hasArabic = cleanQuery.any { it in '\u0600'..'\u06FF' }
        return when {
            hasKana -> "ja"
            hasHangul -> "ko"
            hasHan -> if (normalizedHint == "ja") "ja" else "zh"
            hasCyrillic -> "ru"
            hasArabic -> "ar"
            normalizedHint.isNotEmpty() -> normalizedHint
            cleanQuery.isNotEmpty() -> "en"
            else -> ""
        }
    }

    private fun normalizeLanguageCode(raw: String?): String {
        val base =
            raw
                ?.trim()
                ?.lowercase()
                ?.substringBefore('-')
                ?.substringBefore('_')
                .orEmpty()
        return when (base) {
            "yue", "cmn", "wuu" -> "zh"
            else -> base
        }
    }
}
