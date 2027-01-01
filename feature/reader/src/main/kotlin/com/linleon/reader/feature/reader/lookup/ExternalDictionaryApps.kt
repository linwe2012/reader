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

    /** Suggests not-yet-installed open-license catalog dictionaries matching the script of [query]. */
    fun suggestCatalogDownloads(
        query: String,
        installedIds: Set<String>,
        maxSuggestions: Int = 2,
    ): List<CatalogDictionaryItem> {
        val clean = query.trim()
        val hasKana = clean.any { it in '\u3040'..'\u30FF' }
        val hasHangul = clean.any { it in '\uAC00'..'\uD7AF' || it in '\u1100'..'\u11FF' }
        val hasHan = clean.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        val preferredIds =
            when {
                hasKana -> listOf("catalog_jmdict_eng_common", "catalog_kanjidic2_en", "catalog_jmdict_eng")
                hasHangul -> listOf("catalog_kaikki_ko", "catalog_oewn_2026")
                hasHan -> listOf("catalog_cc_cedict", "catalog_cc_canto")
                clean.isNotEmpty() -> listOf("catalog_oewn_2026", "catalog_cc_cedict")
                else -> listOf("catalog_cc_cedict", "catalog_oewn_2026")
            }
        val byId = FreeDictionaryCatalog.items.associateBy { it.id }
        return preferredIds
            .asSequence()
            .filter { it !in installedIds }
            .mapNotNull { byId[it] }
            .take(maxSuggestions)
            .toList()
    }
}
