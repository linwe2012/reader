package com.linleon.reader.core.database.backup

import com.linleon.reader.core.database.ReaderDatabase
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity
import com.linleon.reader.model.AppDataBackupManager
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.BackupImportSummary
import com.linleon.reader.model.BookCoverStyleCodec
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookPublisherStyleOverrideCodec
import com.linleon.reader.model.BookRenderEngineModeCodec
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.BookThemeOverrideCodec
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.CustomThemePreset
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.PublisherColorMode
import com.linleon.reader.model.ReaderGestureCodec
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextReplacementRuleCodec
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.model.TtsUiState
import com.linleon.reader.model.TxtStringMapCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exports and imports all non-secret Reader user data as a single human-readable,
 * versioned JSON document so users can safely reinstall or migrate devices.
 */
class RoomAppDataBackupManager(
    private val database: ReaderDatabase,
    private val settingsRepository: ReaderSettingsRepository,
) : AppDataBackupManager {
    override suspend fun exportToJson(appVersion: String): String =
        withContext(Dispatchers.IO) {
            val settings = settingsRepository.settings.first()
            val books = database.bookDao().getAllBooks()
            val collections = database.collectionDao().getAllCollections()
            val crossRefs = database.collectionDao().getAllCrossRefs()
            val progressList = database.readingProgressDao().getAllProgress()
            val bookmarks = database.bookmarkDao().getAllBookmarks()
            val folders = database.folderScanConfigDao().getAllConfigs()
            val profiles = database.sourceProfileDao().getAllProfiles()
            val headingConfigs = database.bookHeadingConfigDao().getAllConfigs()

            val checksumByBookId = books.associate { it.id to it.checksumSha256 }
            val collectionsByBookId =
                crossRefs.groupBy(
                    keySelector = { it.bookId },
                    valueTransform = { it.collectionId },
                )

            JSONObject()
                .put("schemaVersion", SCHEMA_VERSION)
                .put("app", "com.linleon.reader")
                .put("appVersion", appVersion)
                .put("exportedAtEpochMs", System.currentTimeMillis())
                .put("settings", encodeSettings(settings))
                .put("collections", encodeCollections(collections))
                .put("folderScanConfigs", encodeFolders(folders))
                .put("sourceProfiles", encodeSourceProfiles(profiles))
                .put("books", encodeBooks(books, collectionsByBookId))
                .put("readingProgress", encodeProgress(progressList, checksumByBookId))
                .put("bookmarks", encodeBookmarks(bookmarks, checksumByBookId))
                .put("bookHeadingConfigs", encodeHeadingConfigs(headingConfigs, checksumByBookId))
                .toString(2)
        }

    override suspend fun importFromJson(json: String): BackupImportSummary =
        withContext(Dispatchers.IO) {
            val root = JSONObject(json)
            val version = root.optInt("schemaVersion", 0)
            require(version in 1..SCHEMA_VERSION) {
                "Unsupported backup schemaVersion: $version"
            }

            var settingsRestored = false
            root.optJSONObject("settings")?.let { settingsObj ->
                settingsRepository.update { current -> decodeSettings(settingsObj, current) }
                settingsRestored = true
            }

            val collectionIdMap = restoreCollections(root.optJSONArray("collections"))
            val foldersRestored = restoreFolders(root.optJSONArray("folderScanConfigs"))
            val profilesRestored = restoreSourceProfiles(root.optJSONArray("sourceProfiles"))
            val (booksRestored, bookIdMap) = restoreBooks(root.optJSONArray("books"), collectionIdMap)
            val progressRestored = restoreProgress(root.optJSONArray("readingProgress"), bookIdMap)
            val bookmarksRestored = restoreBookmarks(root.optJSONArray("bookmarks"), bookIdMap)
            val headingsRestored = restoreHeadingConfigs(root.optJSONArray("bookHeadingConfigs"), bookIdMap)

            BackupImportSummary(
                settingsRestored = settingsRestored,
                collectionsRestored = collectionIdMap.size,
                booksRestored = booksRestored,
                progressRestored = progressRestored,
                bookmarksRestored = bookmarksRestored,
                foldersRestored = foldersRestored,
                sourceProfilesRestored = profilesRestored,
                headingConfigsRestored = headingsRestored,
            )
        }

    private suspend fun restoreCollections(array: JSONArray?): Map<String, String> {
        if (array == null) return emptyMap()
        val dao = database.collectionDao()
        val existingByName = dao.getAllCollections().associateBy { it.name.lowercase() }.toMutableMap()
        val idMap = mutableMapOf<String, String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val oldId = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            if (oldId.isEmpty() || name.isEmpty()) continue
            val existing = existingByName[name.lowercase()]
            if (existing != null) {
                idMap[oldId] = existing.id
            } else {
                val entity =
                    CollectionEntity(
                        id = oldId,
                        name = name,
                        createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                    )
                dao.upsertCollection(entity)
                existingByName[name.lowercase()] = entity
                idMap[oldId] = entity.id
            }
        }
        return idMap
    }

    private suspend fun restoreFolders(array: JSONArray?): Int {
        if (array == null) return 0
        val dao = database.folderScanConfigDao()
        var count = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val treeUri = obj.optString("treeUri").trim()
            if (treeUri.isEmpty()) continue
            dao.upsertConfig(
                FolderScanConfigEntity(
                    treeUri = treeUri,
                    displayName = obj.optString("displayName", treeUri),
                    includeSubfolders = obj.optBoolean("includeSubfolders", true),
                    enabledFormatsCsv = obj.optString("enabledFormatsCsv", BookFormat.entries.joinToString(",") { it.name }),
                    discoverTxt = obj.optBoolean("discoverTxt", true),
                    minTxtSizeBytes = obj.optLong("minTxtSizeBytes", 0L).coerceAtLeast(0L),
                    includeHiddenFiles = obj.optBoolean("includeHiddenFiles", false),
                    includeHiddenFolders = obj.optBoolean("includeHiddenFolders", false),
                    excludedPathsEncoded = obj.optString("excludedPathsEncoded", ""),
                    excludedPatternsEncoded = obj.optString("excludedPatternsEncoded", ""),
                    lastScannedAtEpochMs = obj.optLongOrNull("lastScannedAtEpochMs"),
                    isEnabled = obj.optBoolean("isEnabled", true),
                ),
            )
            count += 1
        }
        return count
    }

    private suspend fun restoreSourceProfiles(array: JSONArray?): Int {
        if (array == null) return 0
        val dao = database.sourceProfileDao()
        var count = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val existing = dao.getProfile(id)
            dao.upsertProfile(
                SourceProfileEntity(
                    id = id,
                    name = obj.optString("name", id),
                    type = obj.optString("type", "OPDS"),
                    hostOrUrl = obj.optString("hostOrUrl", ""),
                    shareName = obj.optStringOrNull("shareName"),
                    basePath = obj.optString("basePath", "/"),
                    username = obj.optString("username", ""),
                    domain = obj.optString("domain", ""),
                    // Passwords are never exported; preserve flag only if already stored on this device.
                    hasStoredPassword = existing?.hasStoredPassword ?: false,
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                ),
            )
            count += 1
        }
        return count
    }

    private suspend fun restoreBooks(
        array: JSONArray?,
        collectionIdMap: Map<String, String>,
    ): Pair<Int, Map<String, String>> {
        if (array == null) return 0 to emptyMap()
        val bookDao = database.bookDao()
        val collectionDao = database.collectionDao()
        val existingBooks = bookDao.getAllBooks()
        val existingById = existingBooks.associateBy { it.id }.toMutableMap()
        val existingByChecksum =
            existingBooks
                .filter { !it.checksumSha256.isNullOrBlank() }
                .associateBy { it.checksumSha256!! }
                .toMutableMap()
        val bookIdMap = mutableMapOf<String, String>()
        var count = 0

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val oldId = obj.optString("id").trim()
            if (oldId.isEmpty()) continue
            val checksum = obj.optStringOrNull("checksumSha256")?.takeIf { it.isNotBlank() }
            val existing = existingById[oldId] ?: checksum?.let { existingByChecksum[it] }
            val targetId = existing?.id ?: oldId
            val titleOverride = obj.optStringOrNull("titleOverride")
            val authorOverride = obj.optStringOrNull("authorOverride")

            if (existing != null) {
                bookDao.upsertBook(
                    existing.copy(
                        titleOverride = existing.titleOverride ?: titleOverride,
                        authorOverride = existing.authorOverride ?: authorOverride,
                        totalReadingTimeSeconds =
                            maxOf(
                                existing.totalReadingTimeSeconds,
                                obj.optLong("totalReadingTimeSeconds", 0L).coerceAtLeast(0L),
                            ),
                        lastOpenedAtEpochMs =
                            listOfNotNull(
                                existing.lastOpenedAtEpochMs,
                                obj.optLongOrNull("lastOpenedAtEpochMs"),
                            ).maxOrNull(),
                    ),
                )
            } else {
                val safeSourceType =
                    obj
                        .optString("sourceType", BookSourceType.LOCAL_SAF.name)
                        .takeIf { raw -> runCatching { BookSourceType.valueOf(raw) }.isSuccess }
                        ?: BookSourceType.LOCAL_SAF.name
                val safeFormat =
                    obj
                        .optString("format", BookFormat.EPUB.name)
                        .takeIf { raw -> runCatching { BookFormat.valueOf(raw) }.isSuccess }
                        ?: BookFormat.EPUB.name
                val restoredEntity =
                    BookEntity(
                        id = targetId,
                        sourceType = safeSourceType,
                        sourceUri = obj.optString("sourceUri", ""),
                        remotePath = obj.optStringOrNull("remotePath"),
                        sourceProfileId = obj.optStringOrNull("sourceProfileId"),
                        localFilePath = null,
                        format = safeFormat,
                        title = obj.optString("title", "Untitled"),
                        author = obj.optString("author", ""),
                        coverPath = null,
                        titleOverride = titleOverride,
                        authorOverride = authorOverride,
                        coverOverridePath = null,
                        downloadState = DownloadState.REMOTE_ONLY.name,
                        downloadProgress = 0f,
                        fileSizeBytes = obj.optLong("fileSizeBytes", 0L).coerceAtLeast(0L),
                        checksumSha256 = checksum,
                        addedAtEpochMs = obj.optLong("addedAtEpochMs", System.currentTimeMillis()),
                        lastOpenedAtEpochMs = obj.optLongOrNull("lastOpenedAtEpochMs"),
                        totalReadingTimeSeconds = obj.optLong("totalReadingTimeSeconds", 0L).coerceAtLeast(0L),
                        accessRevoked = false,
                    )
                bookDao.upsertBook(restoredEntity)
                existingById[targetId] = restoredEntity
                if (checksum != null) existingByChecksum[checksum] = restoredEntity
            }

            val colIds = obj.optJSONArray("collectionIds")
            if (colIds != null) {
                for (j in 0 until colIds.length()) {
                    val mapped = collectionIdMap[colIds.optString(j)] ?: continue
                    collectionDao.insertCrossRef(BookCollectionCrossRef(bookId = targetId, collectionId = mapped))
                }
            }

            bookIdMap[oldId] = targetId
            count += 1
        }
        return count to bookIdMap
    }

    private suspend fun restoreProgress(
        array: JSONArray?,
        bookIdMap: Map<String, String>,
    ): Int {
        if (array == null) return 0
        val dao = database.readingProgressDao()
        val bookByChecksum =
            database
                .bookDao()
                .getAllBooks()
                .filter { !it.checksumSha256.isNullOrBlank() }
                .associateBy { it.checksumSha256!! }
        var count = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val oldBookId = obj.optString("bookId")
            val checksum = obj.optStringOrNull("checksumSha256")
            val targetId = bookIdMap[oldBookId] ?: checksum?.let { bookByChecksum[it]?.id } ?: continue
            val locatorJson = obj.optString("locatorJson")
            if (locatorJson.isBlank()) continue
            val incomingUpdated = obj.optLong("updatedAtEpochMs", 0L)
            val existing = dao.getProgress(targetId)
            if (existing == null || incomingUpdated >= existing.updatedAtEpochMs) {
                dao.upsertProgress(
                    ReadingProgressEntity(
                        bookId = targetId,
                        locatorJson = locatorJson,
                        progression = obj.optDouble("progression", 0.0).coerceIn(0.0, 1.0),
                        updatedAtEpochMs = incomingUpdated,
                    ),
                )
                count += 1
            }
        }
        return count
    }

    private suspend fun restoreBookmarks(
        array: JSONArray?,
        bookIdMap: Map<String, String>,
    ): Int {
        if (array == null) return 0
        val dao = database.bookmarkDao()
        val bookByChecksum =
            database
                .bookDao()
                .getAllBooks()
                .filter { !it.checksumSha256.isNullOrBlank() }
                .associateBy { it.checksumSha256!! }
        var count = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val oldBookId = obj.optString("bookId")
            val checksum = obj.optStringOrNull("checksumSha256")
            val targetBookId = bookIdMap[oldBookId] ?: checksum?.let { bookByChecksum[it]?.id } ?: continue
            val locatorJson = obj.optString("locatorJson")
            if (id.isEmpty() || locatorJson.isBlank()) continue
            dao.upsertBookmark(
                BookmarkEntity(
                    id = id,
                    bookId = targetBookId,
                    locatorJson = locatorJson,
                    chapterTitle = obj.optString("chapterTitle", ""),
                    excerpt = obj.optString("excerpt", ""),
                    progression = obj.optDouble("progression", 0.0).coerceIn(0.0, 1.0),
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                ),
            )
            count += 1
        }
        return count
    }

    private suspend fun restoreHeadingConfigs(
        array: JSONArray?,
        bookIdMap: Map<String, String>,
    ): Int {
        if (array == null) return 0
        val dao = database.bookHeadingConfigDao()
        val bookByChecksum =
            database
                .bookDao()
                .getAllBooks()
                .filter { !it.checksumSha256.isNullOrBlank() }
                .associateBy { it.checksumSha256!! }
        var count = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val oldBookId = obj.optString("bookId")
            val checksum = obj.optStringOrNull("checksumSha256")
            val targetBookId = bookIdMap[oldBookId] ?: checksum?.let { bookByChecksum[it]?.id } ?: continue
            dao.upsertConfig(
                BookHeadingConfigEntity(
                    bookId = targetBookId,
                    detectChaptersEnabled = obj.optBoolean("detectChaptersEnabled", true),
                    suggestTitleEnabled = obj.optBoolean("suggestTitleEnabled", true),
                    preset = obj.optString("preset", "ENGLISH_CHAPTER"),
                    customRegex = obj.optString("customRegex", ""),
                    enableLocalLlmSuggestions = obj.optBoolean("enableLocalLlmSuggestions", false),
                    acceptedLlmLinesCsv = obj.optString("acceptedLlmLinesCsv", ""),
                    rejectedLlmLinesCsv = obj.optString("rejectedLlmLinesCsv", ""),
                    previousConfigJson = null,
                    updatedAtEpochMs = obj.optLong("updatedAtEpochMs", System.currentTimeMillis()),
                    detectionMode = obj.optString("detectionMode", "HEURISTICS"),
                    aiSampleChars = obj.optInt("aiSampleChars", 16_000).coerceAtLeast(1_000),
                ),
            )
            count += 1
        }
        return count
    }

    private fun encodeSettings(s: ReaderSettings): JSONObject {
        val customTexturesJson =
            JSONArray().apply {
                s.customBackgroundTextures.forEach { tex ->
                    put(
                        JSONObject()
                            .put("id", tex.id)
                            .put("name", tex.name)
                            .put("lightFilePath", tex.lightFilePath)
                            .put("darkFilePath", tex.darkFilePath)
                            .put("tileRepeat", tex.tileRepeat),
                    )
                }
            }
        return JSONObject()
            .put("themePreset", s.themePreset.name)
            .put("followSystemTheme", s.followSystemTheme)
            .put("readerThemeMode", s.readerThemeMode?.name ?: JSONObject.NULL)
            .put("customBackgroundHex", s.customBackgroundHex)
            .put("customTextHex", s.customTextHex)
            .put("lightBackgroundHex", s.lightBackgroundHex ?: JSONObject.NULL)
            .put("lightTextHex", s.lightTextHex ?: JSONObject.NULL)
            .put("darkBackgroundHex", s.darkBackgroundHex ?: JSONObject.NULL)
            .put("darkTextHex", s.darkTextHex ?: JSONObject.NULL)
            .put("oledPureBlack", s.oledPureBlack)
            .put("backgroundTexture", s.backgroundTexture.name)
            .put("backgroundTextureIntensity", s.backgroundTextureIntensity.toDouble())
            .put("backgroundTextureScale", s.backgroundTextureScale.toDouble())
            .put("scrollBackgroundTextureWithText", s.scrollBackgroundTextureWithText)
            .put("activeCustomTextureId", s.activeCustomTextureId ?: JSONObject.NULL)
            .put("customBackgroundTextures", customTexturesJson)
            .put("savedThemePresets", encodeThemePresets(s.savedThemePresets))
            .put("activeCustomPresetId", s.activeCustomPresetId ?: JSONObject.NULL)
            .put("brightnessOverride", s.brightnessOverride?.toDouble() ?: JSONObject.NULL)
            .put("extraDimEnabled", s.extraDimEnabled)
            .put("extraDimLevel", s.extraDimLevel.toDouble())
            .put("nightWarmthEnabled", s.nightWarmthEnabled)
            .put("nightWarmthLevel", s.nightWarmthLevel.toDouble())
            .put("publisherStyles", s.publisherStyles)
            .put("epubPublisherStyles", s.epubPublisherStyles)
            .put("azw3PublisherStyles", s.azw3PublisherStyles)
            .put("publisherColorMode", s.publisherColorMode.name)
            .put("fontFamily", s.fontFamily)
            .put("customFontId", s.customFontId ?: JSONObject.NULL)
            .put("curatedFontFamilies", JSONArray(s.curatedFontFamilies))
            .put("fontSizeScale", s.fontSizeScale.toDouble())
            .put("fontWeight", s.fontWeight)
            .put("headingBold", s.headingBold)
            .put("headingSizeScale", s.headingSizeScale.toDouble())
            .put("chapterTitleTopMarginLines", s.chapterTitleTopMarginLines.toDouble())
            .put("chapterTitleBottomMarginLines", s.chapterTitleBottomMarginLines.toDouble())
            .put("lineHeight", s.lineHeight.toDouble())
            .put("paragraphSpacingEm", s.paragraphSpacingEm.toDouble())
            .put("letterSpacingEm", s.letterSpacingEm.toDouble())
            .put("horizontalMarginDp", s.horizontalMarginDp)
            .put("verticalMarginDp", s.verticalMarginDp)
            .put("textAlignment", s.textAlignment.name)
            .put("hyphenation", s.hyphenation)
            .put("wrapCodeBlocks", s.wrapCodeBlocks)
            .put("chineseScriptMode", s.chineseScriptMode.name)
            .put("textReplacementRules", TextReplacementRuleCodec.encode(s.textReplacementRules))
            .put("txtAutoReflowHardWraps", s.txtAutoReflowHardWraps)
            .put("txtFirstLineIndentCjk", s.txtFirstLineIndentCjk)
            .put("txtFullWidthPunctuation", s.txtFullWidthPunctuation)
            .put("txtSmartQuotes", s.txtSmartQuotes)
            .put("txtCjkLatinSpacing", s.txtCjkLatinSpacing)
            .put("txtChapterPageBreak", s.txtChapterPageBreak)
            .put("txtFootnotePeekEnabled", s.txtFootnotePeekEnabled)
            .put("txtCharsetOverrides", TxtStringMapCodec.encodeMap(s.txtCharsetOverrides))
            .put("txtTocOverrides", TxtStringMapCodec.encodeMap(s.txtTocOverrides))
            .put("columnMode", s.columnMode.name)
            .put("readingMode", s.readingMode.name)
            .put("comicReadingMode", s.comicReadingMode.name)
            .put("comicReadingDirectionRtl", s.comicReadingDirectionRtl)
            .put("volumeKeyNavigation", s.volumeKeyNavigation)
            .put("rememberJumpPosition", s.rememberJumpPosition)
            .put("gestureConfig", ReaderGestureCodec.encode(s.gestureConfig))
            .put(
                "verticalGestureConfig",
                s.verticalGestureConfig?.let(ReaderGestureCodec::encode) ?: JSONObject.NULL,
            ).put("animatePageTurns", s.animatePageTurns)
            .put("pageTurnStyle", s.pageTurnStyle.name)
            .put("pageTurnSoundEnabled", s.pageTurnSoundEnabled)
            .put("pageTurnSoundVolume", s.sanitizedPageTurnSoundVolume.toDouble())
            .put("pageTurnBackFaceTextEnabled", s.pageTurnBackFaceTextEnabled)
            .put("pageTurnSpeedMultiplier", s.sanitizedPageTurnSpeedMultiplier.toDouble())
            .put("animateBookOpenTransition", s.animateBookOpenTransition)
            .put("disableAnimationUnderSystemLoad", s.disableAnimationUnderSystemLoad)
            .put("bookAnimationSpeed", s.bookAnimationSpeed.name)
            .put("bookAnimationSpeedMultiplier", s.sanitizedBookAnimationSpeedMultiplier.toDouble())
            .put("bookDepthEffectEnabled", s.bookDepthEffectEnabled)
            .put("bookOpenRenderQuality", s.bookOpenRenderQuality.name)
            .put("pbrLibraryOpenMode", s.pbrLibraryOpenMode.name)
            .put("pbrDetailFullEnabled", s.pbrDetailFullEnabled)
            .put("pbrPomEnabled", s.pbrPomEnabled)
            .put("pageLightingOverlayEnabled", s.pageLightingOverlayEnabled)
            .put("pbrFullMinDurationMs", s.sanitizedPbrFullMinDurationMs)
            .put("developerPbrVisualsEnabled", s.developerPbrVisualsEnabled)
            .put("rustRenderEngineEnabled", s.rustRenderEngineEnabled)
            .put("fullScreenMode", s.fullScreenMode)
            .put("hideReaderStatusBar", s.hideReaderStatusBar)
            .put("hideReaderNavigationBar", s.hideReaderNavigationBar)
            .put("openLastBookOnLaunch", s.openLastBookOnLaunch)
            .put("keepScreenOnWhileReading", s.keepScreenOnWhileReading)
            .put("keepScreenOnMinutes", s.sanitizedKeepScreenOnMinutes)
            .put("autoScrollSpeedDpPerSec", s.sanitizedAutoScrollSpeedDpPerSec.toDouble())
            .put("autoScrollPageIntervalSec", s.sanitizedAutoScrollPageIntervalSec.toDouble())
            .put("autoScrollPauseOnTouch", s.autoScrollPauseOnTouch)
            .put("autoScrollKeepScreenOn", s.autoScrollKeepScreenOn)
            .put("epubBackgroundPreloadEnabled", s.epubBackgroundPreloadEnabled)
            .put("epubLastPageSnapshotEnabled", s.epubLastPageSnapshotEnabled)
            .put("showLibraryBottomBar", s.showLibraryBottomBar)
            .put("libraryTitleOnly", s.libraryTitleOnly)
            .put("showLibraryReadProgress", s.showLibraryReadProgress)
            .put("libraryCardDisplayMode", s.libraryCardDisplayMode.name)
            .put("libraryCardFrameMode", s.libraryCardFrameMode.name)
            .put("libraryCardItems", JSONArray(s.libraryCardItems.toList()))
            .put("libraryListDisplayMode", s.libraryListDisplayMode?.name ?: JSONObject.NULL)
            .put("libraryListFrameMode", s.libraryListFrameMode?.name ?: JSONObject.NULL)
            .put("libraryListItems", s.libraryListItems?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)
            .put("libraryGridColumns", s.libraryGridColumns)
            .put("libraryCoverRatio", s.libraryCoverRatio.name)
            .put("libraryCoverRadiusDp", s.libraryCoverRadiusDp)
            .put("libraryBookShadow", s.libraryBookShadow.name)
            .put("libraryProgressStyle", s.libraryProgressStyle.name)
            .put("librarySpineWidth", s.librarySpineWidth.name)
            .put("librarySpineShowRibbons", s.librarySpineShowRibbons)
            .put("librarySpineShowFormat", s.librarySpineShowFormat)
            .put("librarySpineShowProgress", s.librarySpineShowProgress)
            .put("libraryTitleBarMode", s.libraryTitleBarMode.name)
            .put("libraryBarItems", JSONArray(s.libraryBarItems.toList()))
            .put("lastLibraryCollectionId", s.lastLibraryCollectionId ?: JSONObject.NULL)
            .put("showReaderBottomTabBar", s.showReaderBottomTabBar)
            .put("showFloatingLightingControl", s.showFloatingLightingControl)
            .put("floatingLightingXFraction", s.sanitizedFloatingLightingXFraction.toDouble())
            .put("floatingLightingYFraction", s.sanitizedFloatingLightingYFraction.toDouble())
            .put("readerOverlayBlurEnabled", s.readerOverlayGlassStyle != TtsPlayerGlassStyle.SOLID)
            .put("readerOverlayGlassStyle", s.readerOverlayGlassStyle.name)
            .put("floatingLibraryBottomBar", s.floatingLibraryBottomBar)
            .put("overlayFrostedBlurRadiusDp", s.sanitizedOverlayFrostedBlurRadiusDp.toDouble())
            .put("overlayFrostedDimLevel", s.sanitizedOverlayFrostedDimLevel.toDouble())
            .put("overlayFrostedTransparency", s.sanitizedOverlayFrostedTransparency.toDouble())
            .put("overlayLiquidBlurRadiusDp", s.sanitizedOverlayLiquidBlurRadiusDp.toDouble())
            .put("overlayLiquidDimLevel", s.sanitizedOverlayLiquidDimLevel.toDouble())
            .put("overlayLiquidTransparency", s.sanitizedOverlayLiquidTransparency.toDouble())
            .put("overlayLiquidRefractionHeightDp", s.sanitizedOverlayLiquidRefractionHeightDp.toDouble())
            .put("overlayLiquidRefraction", s.sanitizedOverlayLiquidRefraction.toDouble())
            .put("overlayLiquidDispersion", s.sanitizedOverlayLiquidDispersion.toDouble())
            .put("overlayLiquidHighlight", s.sanitizedOverlayLiquidHighlight.toDouble())
            .put("overlayLiquidLensRefractionHeightDp", s.sanitizedOverlayLiquidLensRefractionHeightDp.toDouble())
            .put("overlayLiquidLensRefraction", s.sanitizedOverlayLiquidLensRefraction.toDouble())
            .put("overlayLiquidLensDispersion", s.sanitizedOverlayLiquidLensDispersion.toDouble())
            .put("overlayLiquidLensHighlight", s.sanitizedOverlayLiquidLensHighlight.toDouble())
            .put("overlayLiquidWiggle", s.sanitizedOverlayLiquidWiggle.toDouble())
            .put("overlayLiquidCornerRadiusDp", s.sanitizedOverlayLiquidCornerRadiusDp.toDouble())
            .put("overlayLiquidLargeBlurRadiusDp", s.sanitizedOverlayLiquidLargeBlurRadiusDp.toDouble())
            .put("overlayLiquidLargeDimLevel", s.sanitizedOverlayLiquidLargeDimLevel.toDouble())
            .put("overlayLiquidLargeTransparency", s.sanitizedOverlayLiquidLargeTransparency.toDouble())
            .put("overlayLiquidLargeRefractionHeightDp", s.sanitizedOverlayLiquidLargeRefractionHeightDp.toDouble())
            .put("overlayLiquidLargeRefraction", s.sanitizedOverlayLiquidLargeRefraction.toDouble())
            .put("overlayLiquidLargeDispersion", s.sanitizedOverlayLiquidLargeDispersion.toDouble())
            .put("overlayLiquidLargeHighlight", s.sanitizedOverlayLiquidLargeHighlight.toDouble())
            .put("overlayLiquidLargeCornerRadiusDp", s.sanitizedOverlayLiquidLargeCornerRadiusDp.toDouble())
            .put("overlayLiquidPopupBlurRadiusDp", s.sanitizedOverlayLiquidPopupBlurRadiusDp.toDouble())
            .put("overlayLiquidPopupTintStrength", s.sanitizedOverlayLiquidPopupTintStrength.toDouble())
            .put("overlayLiquidPopupDimLevel", s.sanitizedOverlayLiquidPopupDimLevel.toDouble())
            .put("overlayLiquidPopupRefractionHeightDp", s.sanitizedOverlayLiquidPopupRefractionHeightDp.toDouble())
            .put("overlayLiquidPopupRefraction", s.sanitizedOverlayLiquidPopupRefraction.toDouble())
            .put("overlayLiquidPopupDispersion", s.sanitizedOverlayLiquidPopupDispersion.toDouble())
            .put("overlayLiquidPopupHighlight", s.sanitizedOverlayLiquidPopupHighlight.toDouble())
            .put("overlayLiquidPopupCornerRadiusDp", s.sanitizedOverlayLiquidPopupCornerRadiusDp.toDouble())
            .put("overlayLiquidPopupTintHex", s.overlayLiquidPopupTintHex ?: JSONObject.NULL)
            .put("overlayGlassTintHex", s.overlayGlassTintHex ?: JSONObject.NULL)
            .put("ttsOverlayBlurEnabled", s.ttsPlayerGlassStyle != TtsPlayerGlassStyle.SOLID)
            .put("ttsPlayerGlassStyle", s.ttsPlayerGlassStyle.name)
            .put("ttsPlayerDimLevel", s.sanitizedTtsPlayerDimLevel.toDouble())
            .put("ttsPlayerTransparency", s.sanitizedTtsPlayerTransparency.toDouble())
            .put("ttsPlayerBlurRadiusDp", s.sanitizedTtsPlayerBlurRadiusDp.toDouble())
            .put("ttsPlayerDepth", s.sanitizedTtsPlayerDepth.toDouble())
            .put("ttsPlayerShadow", s.sanitizedTtsPlayerShadow.toDouble())
            .put("ttsLiquidGlassDimLevel", s.sanitizedTtsLiquidGlassDimLevel.toDouble())
            .put("ttsLiquidGlassCornerRadiusDp", s.sanitizedTtsLiquidGlassCornerRadiusDp.toDouble())
            .put("readerBottomBarItems", JSONArray(s.readerBottomBarItems))
            .put("readerTopBarItems", JSONArray(s.readerTopBarItems))
            .put("readerMenuOrder", JSONArray(s.readerMenuOrder))
            .put("readerHiddenControls", JSONArray(s.readerHiddenControls.toList()))
            .put("ttsEngineType", s.ttsEngineType.name)
            .put("ttsEnginePackage", s.ttsEnginePackage ?: JSONObject.NULL)
            .put("ttsMultilingualMode", s.ttsMultilingualMode)
            .put("ttsStripQuotesAndSymbols", s.ttsStripQuotesAndSymbols)
            .put("ttsLanguageTag", s.ttsLanguageTag)
            .put("ttsVoiceId", s.ttsVoiceId ?: JSONObject.NULL)
            .put("ttsSpeechRate", s.ttsSpeechRate.toDouble())
            .put("ttsPitch", s.ttsPitch.toDouble())
            // Cloud TTS non-secret settings only; API keys stay in KeystoreCredentialVault.
            .put("ttsGeminiModel", s.ttsGeminiModel)
            .put("ttsGeminiStylePrompt", s.ttsGeminiStylePrompt)
            .put("ttsGeminiAutoFallbackModel", s.ttsGeminiAutoFallbackModel)
            .put("ttsGeminiAutoFallbackOffline", s.ttsGeminiAutoFallbackOffline)
            .put("ttsOpenAiBaseUrl", s.ttsOpenAiBaseUrl)
            .put("ttsOpenAiModel", s.ttsOpenAiModel)
            .put("ttsOpenAiCustomVoice", s.ttsOpenAiCustomVoice)
            .put("showFooterBar", s.showFooterBar)
            .put("showFooterChapter", s.showFooterChapter)
            .put("showFooterProgress", s.showFooterProgress)
            .put("showFooterChapterProgress", s.showFooterChapterProgress)
            .put("showFooterPageNumber", s.showFooterPageNumber)
            .put("showFooterChapterPageNumber", s.showFooterChapterPageNumber)
            .put("showFooterProgressBar", s.showFooterProgressBar)
            .put("showFooterChapterProgressBar", s.showFooterChapterProgressBar)
            .put("showFooterBattery", s.showFooterBattery)
            .put("footerTimeFormat", s.footerTimeFormat.name)
            .put("showFooterSeparator", s.showFooterSeparator)
            .put("localAiBackend", s.localAiBackend.name)
            .put("selectedLocalAiModelId", s.selectedLocalAiModelId ?: JSONObject.NULL)
            // Cloud AI non-secret endpoint settings only; API keys stay in KeystoreCredentialVault.
            .put("aiApiBaseUrl", s.aiApiBaseUrl)
            .put("aiApiModel", s.aiApiModel)
            .put("disabledDictionaryPackIds", JSONArray(s.disabledDictionaryPackIds.toList()))
            .put("pinnedExternalDictionaryAppIds", JSONArray(s.pinnedExternalDictionaryAppIds.toList()))
            .put("externalDictionaryAppsConfigured", s.externalDictionaryAppsConfigured)
            .put(
                "externalDictionaryAppPlacements",
                com.linleon.reader.model.ExternalDictionaryPlacementCodec
                    .encodeMap(s.externalDictionaryAppPlacements),
            ).put("preferredDefinitionLanguage", s.preferredDefinitionLanguage)
            .put(
                "dictionaryPackLanguages",
                com.linleon.reader.model.DictionaryPackLanguageCodec
                    .encodeMap(s.dictionaryPackLanguages),
            ).put("bookCoverStyles", BookCoverStyleCodec.encodeMap(s.bookCoverStyles))
            .put("epubRenderEngineMode", s.epubRenderEngineMode.name)
            .put("bookRenderEngineModes", BookRenderEngineModeCodec.encodeMap(s.bookRenderEngineModes))
            .put("bookThemeOverrides", BookThemeOverrideCodec.encodeMap(s.bookThemeOverrides))
            .put("bookPublisherStyleOverrides", BookPublisherStyleOverrideCodec.encodeMap(s.bookPublisherStyleOverrides))
            .put("irNativeMathEnabled", s.irNativeMathEnabled)
            .put("customFonts", encodeCustomFonts(s.customFonts))
            .put("appLanguageTag", s.appLanguageTag)
            .put("appThemeMode", s.appThemeMode.name)
            .put("accentColorHex", s.accentColorHex ?: JSONObject.NULL)
            .put("autoCheckUpdates", s.autoCheckUpdates)
            .put("includeBetaUpdates", s.includeBetaUpdates)
            .put("trackReadingStats", s.trackReadingStats)
            .put("readingStatsIdleTimeoutMinutes", s.sanitizedReadingStatsIdleTimeoutMinutes)
            .put("scanAutostart", s.scanAutostart)
            .put("scanEverywhereOnDevice", s.scanEverywhereOnDevice)
            .put("scanInDownloads", s.scanInDownloads)
            .put("scanInSelectedFolders", s.scanInSelectedFolders)
            .put("scanDiscoverTxt", s.scanDiscoverTxt)
            .put("scanMinTxtSizeBytes", s.scanMinTxtSizeBytes)
            .put("scanIncludeHidden", s.scanIncludeHidden)
            .put("scanEnabledFormats", JSONArray(s.scanEnabledFormats.map { it.name }))
            .put("scanExcludedPaths", JSONArray(s.scanExcludedPaths.toList()))
            .put("scanExcludedPatterns", JSONArray(s.scanExcludedPatterns))
    }

    private fun decodeSettings(
        o: JSONObject,
        base: ReaderSettings,
    ): ReaderSettings {
        val resolvedReaderGlassStyle =
            if (o.has("readerOverlayGlassStyle") && !o.isNull("readerOverlayGlassStyle")) {
                o.optEnum("readerOverlayGlassStyle", base.readerOverlayGlassStyle)
            } else if (o.has("readerOverlayBlurEnabled") && !o.isNull("readerOverlayBlurEnabled")) {
                if (o.optBoolean("readerOverlayBlurEnabled", false)) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID
            } else {
                base.readerOverlayGlassStyle
            }
        val resolvedTtsGlassStyle =
            if (o.has("ttsPlayerGlassStyle") && !o.isNull("ttsPlayerGlassStyle")) {
                o.optEnum("ttsPlayerGlassStyle", base.ttsPlayerGlassStyle)
            } else if (o.has("ttsOverlayBlurEnabled") && !o.isNull("ttsOverlayBlurEnabled")) {
                if (o.optBoolean("ttsOverlayBlurEnabled", true)) TtsPlayerGlassStyle.FROSTED else TtsPlayerGlassStyle.SOLID
            } else {
                base.ttsPlayerGlassStyle
            }
        return base.copy(
            themePreset = o.optEnum("themePreset", base.themePreset),
            followSystemTheme = o.optBoolean("followSystemTheme", base.followSystemTheme),
            readerThemeMode =
                o.optStringOrNull("readerThemeMode")?.let { raw ->
                    runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
                } ?: base.readerThemeMode,
            customBackgroundHex = o.optString("customBackgroundHex", base.customBackgroundHex),
            customTextHex = o.optString("customTextHex", base.customTextHex),
            lightBackgroundHex =
                o.optStringOrNull("lightBackgroundHex")?.takeIf { ReaderSettings.isValidHexColor(it) } ?: base.lightBackgroundHex,
            lightTextHex = o.optStringOrNull("lightTextHex")?.takeIf { ReaderSettings.isValidHexColor(it) } ?: base.lightTextHex,
            darkBackgroundHex =
                o.optStringOrNull("darkBackgroundHex")?.takeIf { ReaderSettings.isValidHexColor(it) } ?: base.darkBackgroundHex,
            darkTextHex = o.optStringOrNull("darkTextHex")?.takeIf { ReaderSettings.isValidHexColor(it) } ?: base.darkTextHex,
            oledPureBlack = o.optBoolean("oledPureBlack", base.oledPureBlack),
            backgroundTexture = o.optEnum("backgroundTexture", base.backgroundTexture),
            backgroundTextureIntensity = o.optFloat("backgroundTextureIntensity", base.backgroundTextureIntensity),
            paperTextureOptions =
                com.linleon.reader.model.PaperTextureOptions(
                    scale = o.optFloat("backgroundTextureScale", base.backgroundTextureScale),
                    scrollWithText = o.optBoolean("scrollBackgroundTextureWithText", base.scrollBackgroundTextureWithText),
                ),
            activeCustomTextureId = o.optStringOrNull("activeCustomTextureId") ?: base.activeCustomTextureId,
            customBackgroundTextures =
                o.optJSONArray("customBackgroundTextures")?.let { arr ->
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                            val lightPath = obj.optString("lightFilePath").takeIf { it.isNotBlank() } ?: continue
                            val darkPath = obj.optString("darkFilePath").takeIf { it.isNotBlank() } ?: continue
                            add(
                                CustomBackgroundTexture(
                                    id = id,
                                    name = obj.optString("name", "Custom"),
                                    lightFilePath = lightPath,
                                    darkFilePath = darkPath,
                                    tileRepeat = obj.optBoolean("tileRepeat", true),
                                ),
                            )
                        }
                    }
                } ?: base.customBackgroundTextures,
            savedThemePresets = decodeThemePresets(o.optJSONArray("savedThemePresets")) ?: base.savedThemePresets,
            activeCustomPresetId = o.optStringOrNull("activeCustomPresetId"),
            brightnessOverride =
                if (o.has("brightnessOverride") && !o.isNull("brightnessOverride")) {
                    o.optDouble("brightnessOverride").toFloat().coerceIn(0.01f, 1f)
                } else {
                    null
                },
            extraDimEnabled = o.optBoolean("extraDimEnabled", base.extraDimEnabled),
            extraDimLevel = o.optFloat("extraDimLevel", base.extraDimLevel),
            nightWarmthEnabled = o.optBoolean("nightWarmthEnabled", base.nightWarmthEnabled),
            nightWarmthLevel = o.optFloat("nightWarmthLevel", base.nightWarmthLevel),
            publisherStyles = o.optBoolean("publisherStyles", base.publisherStyles),
            epubPublisherStyles = o.optBoolean("epubPublisherStyles", base.epubPublisherStyles),
            azw3PublisherStyles = o.optBoolean("azw3PublisherStyles", base.azw3PublisherStyles),
            publisherColorMode = o.optEnum("publisherColorMode", base.publisherColorMode),
            fontFamily = o.optString("fontFamily", base.fontFamily),
            customFontId = o.optStringOrNull("customFontId"),
            curatedFontFamilies =
                o
                    .optStringList("curatedFontFamilies")
                    ?.filter { it.isNotBlank() }
                    ?.distinct()
                    ?.ifEmpty { null }
                    ?: base.curatedFontFamilies,
            fontSizeScale = o.optFloat("fontSizeScale", base.fontSizeScale),
            fontWeight = o.optInt("fontWeight", base.fontWeight),
            headingBold = o.optBoolean("headingBold", base.headingBold),
            headingSizeScale = o.optFloat("headingSizeScale", base.headingSizeScale),
            chapterTitleTopMarginLines =
                o.optFloat("chapterTitleTopMarginLines", base.chapterTitleTopMarginLines),
            chapterTitleBottomMarginLines =
                o.optFloat("chapterTitleBottomMarginLines", base.chapterTitleBottomMarginLines),
            lineHeight = o.optFloat("lineHeight", base.lineHeight),
            paragraphSpacingEm = o.optFloat("paragraphSpacingEm", base.paragraphSpacingEm),
            letterSpacingEm = o.optFloat("letterSpacingEm", base.letterSpacingEm),
            horizontalMarginDp = o.optInt("horizontalMarginDp", base.horizontalMarginDp),
            verticalMarginDp = o.optInt("verticalMarginDp", base.verticalMarginDp),
            textAlignment = o.optEnum("textAlignment", base.textAlignment),
            hyphenation = o.optBoolean("hyphenation", base.hyphenation),
            wrapCodeBlocks = o.optBoolean("wrapCodeBlocks", base.wrapCodeBlocks),
            chineseScriptMode = o.optEnum("chineseScriptMode", base.chineseScriptMode),
            textReplacementRules =
                o.optStringOrNull("textReplacementRules")?.let(TextReplacementRuleCodec::decode)
                    ?: base.textReplacementRules,
            txtAutoReflowHardWraps = o.optBoolean("txtAutoReflowHardWraps", base.txtAutoReflowHardWraps),
            txtFirstLineIndentCjk = o.optBoolean("txtFirstLineIndentCjk", base.txtFirstLineIndentCjk),
            txtFullWidthPunctuation = o.optBoolean("txtFullWidthPunctuation", base.txtFullWidthPunctuation),
            txtSmartQuotes = o.optBoolean("txtSmartQuotes", base.txtSmartQuotes),
            txtCjkLatinSpacing = o.optBoolean("txtCjkLatinSpacing", base.txtCjkLatinSpacing),
            txtChapterPageBreak = o.optBoolean("txtChapterPageBreak", base.txtChapterPageBreak),
            txtFootnotePeekEnabled = o.optBoolean("txtFootnotePeekEnabled", base.txtFootnotePeekEnabled),
            txtCharsetOverrides =
                o.optStringOrNull("txtCharsetOverrides")?.let(TxtStringMapCodec::decodeMap)
                    ?: base.txtCharsetOverrides,
            txtTocOverrides =
                o.optStringOrNull("txtTocOverrides")?.let(TxtStringMapCodec::decodeMap)
                    ?: base.txtTocOverrides,
            columnMode = o.optEnum("columnMode", base.columnMode),
            readingMode = o.optEnum("readingMode", base.readingMode),
            comicReadingMode = o.optEnum("comicReadingMode", base.comicReadingMode),
            comicReadingDirectionRtl = o.optBoolean("comicReadingDirectionRtl", base.comicReadingDirectionRtl),
            volumeKeyNavigation = o.optBoolean("volumeKeyNavigation", base.volumeKeyNavigation),
            rememberJumpPosition = o.optBoolean("rememberJumpPosition", base.rememberJumpPosition),
            gestureConfig =
                o.optStringOrNull("gestureConfig")?.let(ReaderGestureCodec::decode) ?: base.gestureConfig,
            verticalGestureConfig =
                o.optStringOrNull("verticalGestureConfig")?.let(ReaderGestureCodec::decode),
            animatePageTurns = o.optBoolean("animatePageTurns", base.animatePageTurns),
            pageTurnStyle = o.optEnum("pageTurnStyle", base.pageTurnStyle),
            pageTurnSoundEnabled = o.optBoolean("pageTurnSoundEnabled", base.pageTurnSoundEnabled),
            pageTurnSoundVolume =
                o
                    .optFloat("pageTurnSoundVolume", base.pageTurnSoundVolume)
                    .coerceIn(ReaderSettings.MIN_PAGE_TURN_SOUND_VOLUME, ReaderSettings.MAX_PAGE_TURN_SOUND_VOLUME),
            pageTurnBackFaceTextEnabled = o.optBoolean("pageTurnBackFaceTextEnabled", base.pageTurnBackFaceTextEnabled),
            pageTurnSpeedMultiplier =
                o
                    .optFloat("pageTurnSpeedMultiplier", base.pageTurnSpeedMultiplier)
                    .coerceIn(ReaderSettings.MIN_PAGE_TURN_SPEED_MULTIPLIER, ReaderSettings.MAX_PAGE_TURN_SPEED_MULTIPLIER),
            animateBookOpenTransition = o.optBoolean("animateBookOpenTransition", base.animateBookOpenTransition),
            disableAnimationUnderSystemLoad =
                o.optBoolean("disableAnimationUnderSystemLoad", base.disableAnimationUnderSystemLoad),
            bookAnimationSpeed = o.optEnum("bookAnimationSpeed", base.bookAnimationSpeed),
            bookAnimationSpeedMultiplier =
                if (o.has("bookAnimationSpeedMultiplier") && !o.isNull("bookAnimationSpeedMultiplier")) {
                    o.optDouble("bookAnimationSpeedMultiplier", base.bookAnimationSpeedMultiplier.toDouble()).toFloat()
                } else {
                    com.linleon.reader.model.BookAnimationSpeed.defaultMultiplierFor(
                        o.optEnum("bookAnimationSpeed", base.bookAnimationSpeed),
                    )
                },
            bookDepthEffectEnabled = o.optBoolean("bookDepthEffectEnabled", base.bookDepthEffectEnabled),
            bookOpenRenderQuality = o.optEnum("bookOpenRenderQuality", base.bookOpenRenderQuality),
            pbrLibraryOpenMode = o.optEnum("pbrLibraryOpenMode", base.pbrLibraryOpenMode),
            pbrDetailFullEnabled = o.optBoolean("pbrDetailFullEnabled", base.pbrDetailFullEnabled),
            pbrPomEnabled = o.optBoolean("pbrPomEnabled", base.pbrPomEnabled),
            pageLightingOverlayEnabled = o.optBoolean("pageLightingOverlayEnabled", base.pageLightingOverlayEnabled),
            pbrFullMinDurationMs =
                o
                    .optInt("pbrFullMinDurationMs", base.pbrFullMinDurationMs)
                    .coerceIn(ReaderSettings.MIN_PBR_FULL_MIN_DURATION_MS, ReaderSettings.MAX_PBR_FULL_MIN_DURATION_MS),
            developerPbrVisualsEnabled =
                o.optBoolean("developerPbrVisualsEnabled", base.developerPbrVisualsEnabled),
            rustRenderEngineEnabled =
                o.optBoolean("rustRenderEngineEnabled", base.rustRenderEngineEnabled),
            fullScreenMode = o.optBoolean("fullScreenMode", base.fullScreenMode),
            hideReaderStatusBar = o.optBoolean("hideReaderStatusBar", base.hideReaderStatusBar),
            hideReaderNavigationBar = o.optBoolean("hideReaderNavigationBar", base.hideReaderNavigationBar),
            openLastBookOnLaunch = o.optBoolean("openLastBookOnLaunch", base.openLastBookOnLaunch),
            keepScreenOnWhileReading = o.optBoolean("keepScreenOnWhileReading", base.keepScreenOnWhileReading),
            keepScreenOnMinutes = o.optInt("keepScreenOnMinutes", base.keepScreenOnMinutes).coerceAtLeast(0),
            autoScrollSpeedDpPerSec =
                o
                    .optFloat("autoScrollSpeedDpPerSec", base.autoScrollSpeedDpPerSec)
                    .coerceIn(ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC, ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC),
            autoScrollPageIntervalSec =
                o
                    .optFloat("autoScrollPageIntervalSec", base.autoScrollPageIntervalSec)
                    .coerceIn(ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC, ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC),
            autoScrollPauseOnTouch = o.optBoolean("autoScrollPauseOnTouch", base.autoScrollPauseOnTouch),
            autoScrollKeepScreenOn = o.optBoolean("autoScrollKeepScreenOn", base.autoScrollKeepScreenOn),
            epubBackgroundPreloadEnabled =
                o.optBoolean("epubBackgroundPreloadEnabled", base.epubBackgroundPreloadEnabled),
            epubLastPageSnapshotEnabled =
                o.optBoolean("epubLastPageSnapshotEnabled", base.epubLastPageSnapshotEnabled),
            showLibraryBottomBar = o.optBoolean("showLibraryBottomBar", base.showLibraryBottomBar),
            libraryTitleOnly = o.optBoolean("libraryTitleOnly", base.libraryTitleOnly),
            showLibraryReadProgress = o.optBoolean("showLibraryReadProgress", base.showLibraryReadProgress),
            libraryCardDisplayMode = o.optEnum("libraryCardDisplayMode", base.libraryCardDisplayMode),
            libraryCardFrameMode = o.optEnum("libraryCardFrameMode", base.libraryCardFrameMode),
            libraryCardItems = o.optStringList("libraryCardItems")?.toSet() ?: base.libraryCardItems,
            libraryListDisplayMode =
                o.optStringOrNull("libraryListDisplayMode")?.let { raw ->
                    runCatching {
                        com.linleon.reader.model.LibraryCardDisplayMode
                            .valueOf(raw)
                    }.getOrNull()
                } ?: base.libraryListDisplayMode,
            libraryListFrameMode =
                o.optStringOrNull("libraryListFrameMode")?.let { raw ->
                    runCatching {
                        com.linleon.reader.model.LibraryCardFrameMode
                            .valueOf(raw)
                    }.getOrNull()
                } ?: base.libraryListFrameMode,
            libraryListItems = o.optStringList("libraryListItems")?.toSet() ?: base.libraryListItems,
            libraryGridColumns = o.optInt("libraryGridColumns", base.libraryGridColumns),
            libraryCoverRatio = o.optEnum("libraryCoverRatio", base.libraryCoverRatio),
            libraryCoverRadiusDp = o.optInt("libraryCoverRadiusDp", base.libraryCoverRadiusDp),
            libraryBookShadow = o.optEnum("libraryBookShadow", base.libraryBookShadow),
            libraryProgressStyle = o.optEnum("libraryProgressStyle", base.libraryProgressStyle),
            librarySpineWidth = o.optEnum("librarySpineWidth", base.librarySpineWidth),
            librarySpineShowRibbons = o.optBoolean("librarySpineShowRibbons", base.librarySpineShowRibbons),
            librarySpineShowFormat = o.optBoolean("librarySpineShowFormat", base.librarySpineShowFormat),
            librarySpineShowProgress = o.optBoolean("librarySpineShowProgress", base.librarySpineShowProgress),
            libraryTitleBarMode = o.optEnum("libraryTitleBarMode", base.libraryTitleBarMode),
            libraryBarItems =
                o.optStringList("libraryBarItems")?.toSet() ?: base.libraryBarItems,
            lastLibraryCollectionId = o.optStringOrNull("lastLibraryCollectionId")?.takeIf { it.isNotBlank() },
            showReaderBottomTabBar = o.optBoolean("showReaderBottomTabBar", base.showReaderBottomTabBar),
            showFloatingLightingControl =
                o.optBoolean("showFloatingLightingControl", base.showFloatingLightingControl),
            floatingLightingXFraction =
                o.optFloat("floatingLightingXFraction", base.floatingLightingXFraction).coerceIn(0f, 1f),
            floatingLightingYFraction =
                o.optFloat("floatingLightingYFraction", base.floatingLightingYFraction).coerceIn(0f, 1f),
            readerOverlayBlurEnabled = resolvedReaderGlassStyle != TtsPlayerGlassStyle.SOLID,
            readerOverlayGlassStyle = resolvedReaderGlassStyle,
            floatingLibraryBottomBar =
                o.optBoolean("floatingLibraryBottomBar", base.floatingLibraryBottomBar),
            overlayFrostedBlurRadiusDp =
                o
                    .optFloat("overlayFrostedBlurRadiusDp", base.overlayFrostedBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_FROSTED_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_FROSTED_BLUR_RADIUS_DP),
            overlayFrostedDimLevel =
                o
                    .optFloat("overlayFrostedDimLevel", base.overlayFrostedDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayFrostedTransparency =
                o
                    .optFloat("overlayFrostedTransparency", base.overlayFrostedTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_FROSTED_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_FROSTED_TRANSPARENCY),
            overlayLiquidBlurRadiusDp =
                o
                    .optFloat("overlayLiquidBlurRadiusDp", base.overlayLiquidBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_BLUR_RADIUS_DP),
            overlayLiquidDimLevel =
                o
                    .optFloat("overlayLiquidDimLevel", base.overlayLiquidDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidTransparency =
                o
                    .optFloat("overlayLiquidTransparency", base.overlayLiquidTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_LIQUID_TRANSPARENCY),
            overlayLiquidRefractionHeightDp =
                o
                    .optFloat("overlayLiquidRefractionHeightDp", base.overlayLiquidRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidRefraction =
                o
                    .optFloat("overlayLiquidRefraction", base.overlayLiquidRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidDispersion =
                o
                    .optFloat("overlayLiquidDispersion", base.overlayLiquidDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidHighlight =
                o
                    .optFloat("overlayLiquidHighlight", base.overlayLiquidHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidLensRefractionHeightDp =
                o
                    .optFloat("overlayLiquidLensRefractionHeightDp", base.overlayLiquidLensRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidLensRefraction =
                o
                    .optFloat("overlayLiquidLensRefraction", base.overlayLiquidLensRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidLensDispersion =
                o
                    .optFloat("overlayLiquidLensDispersion", base.overlayLiquidLensDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidLensHighlight =
                o
                    .optFloat("overlayLiquidLensHighlight", base.overlayLiquidLensHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidWiggle =
                o
                    .optFloat("overlayLiquidWiggle", base.overlayLiquidWiggle)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_WIGGLE, ReaderSettings.MAX_OVERLAY_LIQUID_WIGGLE),
            overlayLiquidCornerRadiusDp =
                o
                    .optFloat("overlayLiquidCornerRadiusDp", base.overlayLiquidCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidLargeBlurRadiusDp =
                o
                    .optFloat("overlayLiquidLargeBlurRadiusDp", base.overlayLiquidLargeBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP),
            overlayLiquidLargeDimLevel =
                o
                    .optFloat("overlayLiquidLargeDimLevel", base.overlayLiquidLargeDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidLargeTransparency =
                o
                    .optFloat("overlayLiquidLargeTransparency", base.overlayLiquidLargeTransparency)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_TRANSPARENCY, ReaderSettings.MAX_OVERLAY_LIQUID_TRANSPARENCY),
            overlayLiquidLargeRefractionHeightDp =
                o
                    .optFloat("overlayLiquidLargeRefractionHeightDp", base.overlayLiquidLargeRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidLargeRefraction =
                o
                    .optFloat("overlayLiquidLargeRefraction", base.overlayLiquidLargeRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidLargeDispersion =
                o
                    .optFloat("overlayLiquidLargeDispersion", base.overlayLiquidLargeDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidLargeHighlight =
                o
                    .optFloat("overlayLiquidLargeHighlight", base.overlayLiquidLargeHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidLargeCornerRadiusDp =
                o
                    .optFloat("overlayLiquidLargeCornerRadiusDp", base.overlayLiquidLargeCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidPopupBlurRadiusDp =
                o
                    .optFloat("overlayLiquidPopupBlurRadiusDp", base.overlayLiquidPopupBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_BLUR_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_LARGE_BLUR_RADIUS_DP),
            overlayLiquidPopupTintStrength =
                o
                    .optFloat("overlayLiquidPopupTintStrength", base.overlayLiquidPopupTintStrength)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                        ReaderSettings.MAX_OVERLAY_LIQUID_POPUP_TINT_STRENGTH,
                    ),
            overlayLiquidPopupDimLevel =
                o
                    .optFloat("overlayLiquidPopupDimLevel", base.overlayLiquidPopupDimLevel)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_GLASS_DIM_LEVEL, ReaderSettings.MAX_OVERLAY_GLASS_DIM_LEVEL),
            overlayLiquidPopupRefractionHeightDp =
                o
                    .optFloat("overlayLiquidPopupRefractionHeightDp", base.overlayLiquidPopupRefractionHeightDp)
                    .coerceIn(
                        ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                        ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION_HEIGHT_DP,
                    ),
            overlayLiquidPopupRefraction =
                o
                    .optFloat("overlayLiquidPopupRefraction", base.overlayLiquidPopupRefraction)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_REFRACTION, ReaderSettings.MAX_OVERLAY_LIQUID_REFRACTION),
            overlayLiquidPopupDispersion =
                o
                    .optFloat("overlayLiquidPopupDispersion", base.overlayLiquidPopupDispersion)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_DISPERSION, ReaderSettings.MAX_OVERLAY_LIQUID_DISPERSION),
            overlayLiquidPopupHighlight =
                o
                    .optFloat("overlayLiquidPopupHighlight", base.overlayLiquidPopupHighlight)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_HIGHLIGHT, ReaderSettings.MAX_OVERLAY_LIQUID_HIGHLIGHT),
            overlayLiquidPopupCornerRadiusDp =
                o
                    .optFloat("overlayLiquidPopupCornerRadiusDp", base.overlayLiquidPopupCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_OVERLAY_LIQUID_CORNER_RADIUS_DP, ReaderSettings.MAX_OVERLAY_LIQUID_CORNER_RADIUS_DP),
            overlayLiquidPopupTintHex =
                if (o.has("overlayLiquidPopupTintHex")) {
                    o.optString("overlayLiquidPopupTintHex").takeIf { !o.isNull("overlayLiquidPopupTintHex") && it.isNotBlank() }
                } else {
                    base.overlayLiquidPopupTintHex
                },
            overlayGlassTintHex =
                if (o.has("overlayGlassTintHex")) {
                    o.optString("overlayGlassTintHex").takeIf { !o.isNull("overlayGlassTintHex") && it.isNotBlank() }
                } else {
                    base.overlayGlassTintHex
                },
            ttsOverlayBlurEnabled = resolvedTtsGlassStyle != TtsPlayerGlassStyle.SOLID,
            ttsPlayerGlassStyle = resolvedTtsGlassStyle,
            ttsPlayerDimLevel =
                o
                    .optFloat("ttsPlayerDimLevel", base.ttsPlayerDimLevel)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_DIM_LEVEL, ReaderSettings.MAX_TTS_PLAYER_DIM_LEVEL),
            ttsPlayerTransparency =
                o
                    .optFloat("ttsPlayerTransparency", base.ttsPlayerTransparency)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_TRANSPARENCY, ReaderSettings.MAX_TTS_PLAYER_TRANSPARENCY),
            ttsPlayerBlurRadiusDp =
                o
                    .optFloat("ttsPlayerBlurRadiusDp", base.ttsPlayerBlurRadiusDp)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_BLUR_RADIUS_DP, ReaderSettings.MAX_TTS_PLAYER_BLUR_RADIUS_DP),
            ttsPlayerDepth =
                o
                    .optFloat("ttsPlayerDepth", base.ttsPlayerDepth)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_DEPTH, ReaderSettings.MAX_TTS_PLAYER_DEPTH),
            ttsPlayerShadow =
                o
                    .optFloat("ttsPlayerShadow", base.ttsPlayerShadow)
                    .coerceIn(ReaderSettings.MIN_TTS_PLAYER_SHADOW, ReaderSettings.MAX_TTS_PLAYER_SHADOW),
            ttsLiquidGlassDimLevel =
                o
                    .optFloat("ttsLiquidGlassDimLevel", base.ttsLiquidGlassDimLevel)
                    .coerceIn(ReaderSettings.MIN_TTS_LIQUID_GLASS_DIM_LEVEL, ReaderSettings.MAX_TTS_LIQUID_GLASS_DIM_LEVEL),
            ttsLiquidGlassCornerRadiusDp =
                o
                    .optFloat("ttsLiquidGlassCornerRadiusDp", base.ttsLiquidGlassCornerRadiusDp)
                    .coerceIn(ReaderSettings.MIN_TTS_LIQUID_GLASS_CORNER_RADIUS_DP, ReaderSettings.MAX_TTS_LIQUID_GLASS_CORNER_RADIUS_DP),
            readerBottomBarItems = o.optStringList("readerBottomBarItems") ?: base.readerBottomBarItems,
            readerTopBarItems = o.optStringList("readerTopBarItems") ?: base.readerTopBarItems,
            readerMenuOrder = o.optStringList("readerMenuOrder") ?: base.readerMenuOrder,
            readerHiddenControls = o.optStringList("readerHiddenControls")?.toSet() ?: base.readerHiddenControls,
            ttsEngineType = o.optEnum("ttsEngineType", base.ttsEngineType),
            ttsEnginePackage = o.optStringOrNull("ttsEnginePackage"),
            ttsMultilingualMode = o.optBoolean("ttsMultilingualMode", base.ttsMultilingualMode),
            ttsStripQuotesAndSymbols = o.optBoolean("ttsStripQuotesAndSymbols", base.ttsStripQuotesAndSymbols),
            ttsLanguageTag = o.optString("ttsLanguageTag", base.ttsLanguageTag),
            ttsVoiceId = o.optStringOrNull("ttsVoiceId"),
            ttsSpeechRate =
                o
                    .optFloat("ttsSpeechRate", base.ttsSpeechRate)
                    .coerceIn(TtsUiState.MIN_RATE, TtsUiState.MAX_RATE),
            ttsPitch =
                o
                    .optFloat("ttsPitch", base.ttsPitch)
                    .coerceIn(TtsUiState.MIN_PITCH, TtsUiState.MAX_PITCH),
            ttsGeminiModel = o.optString("ttsGeminiModel", base.ttsGeminiModel),
            ttsGeminiStylePrompt = o.optString("ttsGeminiStylePrompt", base.ttsGeminiStylePrompt),
            ttsGeminiAutoFallbackModel = o.optBoolean("ttsGeminiAutoFallbackModel", base.ttsGeminiAutoFallbackModel),
            ttsGeminiAutoFallbackOffline = o.optBoolean("ttsGeminiAutoFallbackOffline", base.ttsGeminiAutoFallbackOffline),
            ttsOpenAiBaseUrl = o.optString("ttsOpenAiBaseUrl", base.ttsOpenAiBaseUrl),
            ttsOpenAiModel = o.optString("ttsOpenAiModel", base.ttsOpenAiModel),
            ttsOpenAiCustomVoice = o.optString("ttsOpenAiCustomVoice", base.ttsOpenAiCustomVoice),
            showFooterBar = o.optBoolean("showFooterBar", base.showFooterBar),
            showFooterChapter = o.optBoolean("showFooterChapter", base.showFooterChapter),
            showFooterProgress =
                if (o.optBoolean("showFooterChapterProgress", base.showFooterChapterProgress)) {
                    false
                } else {
                    o.optBoolean("showFooterProgress", base.showFooterProgress)
                },
            showFooterChapterProgress =
                o.optBoolean("showFooterChapterProgress", base.showFooterChapterProgress),
            showFooterPageNumber =
                if (o.optBoolean("showFooterChapterPageNumber", base.showFooterChapterPageNumber)) {
                    false
                } else {
                    o.optBoolean("showFooterPageNumber", base.showFooterPageNumber)
                },
            showFooterChapterPageNumber =
                o.optBoolean("showFooterChapterPageNumber", base.showFooterChapterPageNumber),
            showFooterProgressBar =
                if (o.optBoolean("showFooterChapterProgressBar", base.showFooterChapterProgressBar)) {
                    false
                } else {
                    o.optBoolean("showFooterProgressBar", base.showFooterProgressBar)
                },
            showFooterChapterProgressBar =
                o.optBoolean("showFooterChapterProgressBar", base.showFooterChapterProgressBar),
            showFooterBattery = o.optBoolean("showFooterBattery", base.showFooterBattery),
            footerTimeFormat = o.optEnum("footerTimeFormat", base.footerTimeFormat),
            showFooterSeparator = o.optBoolean("showFooterSeparator", base.showFooterSeparator),
            localAiBackend = o.optEnum("localAiBackend", base.localAiBackend),
            selectedLocalAiModelId = o.optStringOrNull("selectedLocalAiModelId"),
            aiApiBaseUrl = o.optString("aiApiBaseUrl", base.aiApiBaseUrl),
            aiApiModel = o.optString("aiApiModel", base.aiApiModel),
            disabledDictionaryPackIds =
                o.optStringList("disabledDictionaryPackIds")?.toSet() ?: base.disabledDictionaryPackIds,
            pinnedExternalDictionaryAppIds =
                o.optStringList("pinnedExternalDictionaryAppIds")?.toSet() ?: base.pinnedExternalDictionaryAppIds,
            externalDictionaryAppsConfigured =
                o.optBoolean("externalDictionaryAppsConfigured", base.externalDictionaryAppsConfigured),
            externalDictionaryAppPlacements =
                o
                    .optStringOrNull("externalDictionaryAppPlacements")
                    ?.let(com.linleon.reader.model.ExternalDictionaryPlacementCodec::decodeMap)
                    ?: base.externalDictionaryAppPlacements,
            preferredDefinitionLanguage =
                o.optStringOrNull("preferredDefinitionLanguage") ?: base.preferredDefinitionLanguage,
            dictionaryPackLanguages =
                o.optStringOrNull("dictionaryPackLanguages")?.let {
                    com.linleon.reader.model.DictionaryPackLanguageCodec
                        .decodeMap(it)
                } ?: base.dictionaryPackLanguages,
            bookCoverStyles =
                o.optStringOrNull("bookCoverStyles")?.let(BookCoverStyleCodec::decodeMap) ?: base.bookCoverStyles,
            epubRenderEngineMode = o.optEnum("epubRenderEngineMode", base.epubRenderEngineMode),
            bookRenderEngineModes =
                o.optStringOrNull("bookRenderEngineModes")?.let(BookRenderEngineModeCodec::decodeMap)
                    ?: base.bookRenderEngineModes,
            bookThemeOverrides =
                o.optStringOrNull("bookThemeOverrides")?.let(BookThemeOverrideCodec::decodeMap)
                    ?: base.bookThemeOverrides,
            bookPublisherStyleOverrides =
                o.optStringOrNull("bookPublisherStyleOverrides")?.let(BookPublisherStyleOverrideCodec::decodeMap)
                    ?: base.bookPublisherStyleOverrides,
            irNativeMathEnabled = o.optBoolean("irNativeMathEnabled", base.irNativeMathEnabled),
            customFonts = decodeCustomFonts(o.optJSONArray("customFonts")) ?: base.customFonts,
            appLanguageTag = o.optString("appLanguageTag", base.appLanguageTag),
            appThemeMode = o.optEnum("appThemeMode", base.appThemeMode),
            accentColorHex = o.optStringOrNull("accentColorHex")?.takeIf { ReaderSettings.isValidHexColor(it) },
            autoCheckUpdates = o.optBoolean("autoCheckUpdates", base.autoCheckUpdates),
            includeBetaUpdates = o.optBoolean("includeBetaUpdates", base.includeBetaUpdates),
            trackReadingStats = o.optBoolean("trackReadingStats", base.trackReadingStats),
            readingStatsIdleTimeoutMinutes =
                o.optInt("readingStatsIdleTimeoutMinutes", base.readingStatsIdleTimeoutMinutes),
            scanAutostart = o.optBoolean("scanAutostart", base.scanAutostart),
            scanEverywhereOnDevice = o.optBoolean("scanEverywhereOnDevice", base.scanEverywhereOnDevice),
            scanInDownloads = o.optBoolean("scanInDownloads", base.scanInDownloads),
            scanInSelectedFolders = o.optBoolean("scanInSelectedFolders", base.scanInSelectedFolders),
            scanDiscoverTxt = o.optBoolean("scanDiscoverTxt", base.scanDiscoverTxt),
            scanMinTxtSizeBytes = o.optLong("scanMinTxtSizeBytes", base.scanMinTxtSizeBytes).coerceAtLeast(0L),
            scanIncludeHidden = o.optBoolean("scanIncludeHidden", base.scanIncludeHidden),
            scanEnabledFormats =
                o
                    .optStringList("scanEnabledFormats")
                    ?.mapNotNull { raw -> runCatching { BookFormat.valueOf(raw) }.getOrNull() }
                    ?.toSet()
                    ?.ifEmpty { BookFormat.entries.toSet() }
                    ?: base.scanEnabledFormats,
            scanExcludedPaths = o.optStringList("scanExcludedPaths")?.toSet() ?: base.scanExcludedPaths,
            scanExcludedPatterns = o.optStringList("scanExcludedPatterns") ?: base.scanExcludedPatterns,
        )
    }

    private fun encodeThemePresets(list: List<CustomThemePreset>): JSONArray =
        JSONArray().apply {
            for (p in list) {
                put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("backgroundHex", p.backgroundHex)
                        .put("textHex", p.textHex)
                        .put("illustrationId", p.illustrationId ?: JSONObject.NULL)
                        .put("darkBackgroundHex", p.darkBackgroundHex ?: JSONObject.NULL)
                        .put("darkTextHex", p.darkTextHex ?: JSONObject.NULL),
                )
            }
        }

    private fun decodeThemePresets(array: JSONArray?): List<CustomThemePreset>? {
        if (array == null) return null
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                add(
                    CustomThemePreset(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        backgroundHex = o.optString("backgroundHex", "#FFFFFF"),
                        textHex = o.optString("textHex", "#1A1A1A"),
                        illustrationId = o.optStringOrNull("illustrationId"),
                        darkBackgroundHex =
                            o
                                .optStringOrNull("darkBackgroundHex")
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase(),
                        darkTextHex =
                            o
                                .optStringOrNull("darkTextHex")
                                ?.takeIf { ReaderSettings.isValidHexColor(it) }
                                ?.uppercase(),
                    ),
                )
            }
        }
    }

    private fun encodeCustomFonts(list: List<CustomFont>): JSONArray =
        JSONArray().apply {
            for (f in list) {
                put(
                    JSONObject()
                        .put("id", f.id)
                        .put("displayName", f.displayName)
                        .put("fileName", f.fileName)
                        .put("filePath", f.filePath)
                        .put("format", f.format)
                        .put("supportsVariableWeight", f.supportsVariableWeight),
                )
            }
        }

    private fun decodeCustomFonts(array: JSONArray?): List<CustomFont>? {
        if (array == null) return null
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                add(
                    CustomFont(
                        id = o.optString("id"),
                        displayName = o.optString("displayName"),
                        fileName = o.optString("fileName"),
                        filePath = o.optString("filePath"),
                        format = o.optString("format"),
                        supportsVariableWeight = o.optBoolean("supportsVariableWeight", false),
                    ),
                )
            }
        }
    }

    private fun encodeCollections(list: List<CollectionEntity>): JSONArray =
        JSONArray().apply {
            for (c in list) {
                put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("createdAtEpochMs", c.createdAtEpochMs),
                )
            }
        }

    private fun encodeFolders(list: List<FolderScanConfigEntity>): JSONArray =
        JSONArray().apply {
            for (f in list) {
                put(
                    JSONObject()
                        .put("treeUri", f.treeUri)
                        .put("displayName", f.displayName)
                        .put("includeSubfolders", f.includeSubfolders)
                        .put("enabledFormatsCsv", f.enabledFormatsCsv)
                        .put("discoverTxt", f.discoverTxt)
                        .put("minTxtSizeBytes", f.minTxtSizeBytes)
                        .put("includeHiddenFiles", f.includeHiddenFiles)
                        .put("includeHiddenFolders", f.includeHiddenFolders)
                        .put("excludedPathsEncoded", f.excludedPathsEncoded)
                        .put("excludedPatternsEncoded", f.excludedPatternsEncoded)
                        .put("lastScannedAtEpochMs", f.lastScannedAtEpochMs ?: JSONObject.NULL)
                        .put("isEnabled", f.isEnabled),
                )
            }
        }

    private fun encodeSourceProfiles(list: List<SourceProfileEntity>): JSONArray =
        JSONArray().apply {
            for (p in list) {
                put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("type", p.type)
                        .put("hostOrUrl", p.hostOrUrl)
                        .put("shareName", p.shareName ?: JSONObject.NULL)
                        .put("basePath", p.basePath)
                        .put("username", p.username)
                        .put("domain", p.domain)
                        .put("createdAtEpochMs", p.createdAtEpochMs),
                )
            }
        }

    private fun encodeBooks(
        list: List<BookEntity>,
        collectionsByBookId: Map<String, List<String>>,
    ): JSONArray =
        JSONArray().apply {
            for (b in list) {
                put(
                    JSONObject()
                        .put("id", b.id)
                        .put("sourceType", b.sourceType)
                        .put("sourceUri", b.sourceUri)
                        .put("remotePath", b.remotePath ?: JSONObject.NULL)
                        .put("sourceProfileId", b.sourceProfileId ?: JSONObject.NULL)
                        .put("format", b.format)
                        .put("title", b.title)
                        .put("author", b.author)
                        .put("titleOverride", b.titleOverride ?: JSONObject.NULL)
                        .put("authorOverride", b.authorOverride ?: JSONObject.NULL)
                        .put("fileSizeBytes", b.fileSizeBytes)
                        .put("checksumSha256", b.checksumSha256 ?: JSONObject.NULL)
                        .put("addedAtEpochMs", b.addedAtEpochMs)
                        .put("lastOpenedAtEpochMs", b.lastOpenedAtEpochMs ?: JSONObject.NULL)
                        .put("totalReadingTimeSeconds", b.totalReadingTimeSeconds)
                        .put("collectionIds", JSONArray(collectionsByBookId[b.id].orEmpty())),
                )
            }
        }

    private fun encodeProgress(
        list: List<ReadingProgressEntity>,
        checksumByBookId: Map<String, String?>,
    ): JSONArray =
        JSONArray().apply {
            for (p in list) {
                put(
                    JSONObject()
                        .put("bookId", p.bookId)
                        .put("checksumSha256", checksumByBookId[p.bookId] ?: JSONObject.NULL)
                        .put("locatorJson", p.locatorJson)
                        .put("progression", p.progression)
                        .put("updatedAtEpochMs", p.updatedAtEpochMs),
                )
            }
        }

    private fun encodeBookmarks(
        list: List<BookmarkEntity>,
        checksumByBookId: Map<String, String?>,
    ): JSONArray =
        JSONArray().apply {
            for (b in list) {
                put(
                    JSONObject()
                        .put("id", b.id)
                        .put("bookId", b.bookId)
                        .put("checksumSha256", checksumByBookId[b.bookId] ?: JSONObject.NULL)
                        .put("locatorJson", b.locatorJson)
                        .put("chapterTitle", b.chapterTitle)
                        .put("excerpt", b.excerpt)
                        .put("progression", b.progression)
                        .put("createdAtEpochMs", b.createdAtEpochMs),
                )
            }
        }

    private fun encodeHeadingConfigs(
        list: List<BookHeadingConfigEntity>,
        checksumByBookId: Map<String, String?>,
    ): JSONArray =
        JSONArray().apply {
            for (h in list) {
                put(
                    JSONObject()
                        .put("bookId", h.bookId)
                        .put("checksumSha256", checksumByBookId[h.bookId] ?: JSONObject.NULL)
                        .put("detectChaptersEnabled", h.detectChaptersEnabled)
                        .put("suggestTitleEnabled", h.suggestTitleEnabled)
                        .put("preset", h.preset)
                        .put("customRegex", h.customRegex)
                        .put("enableLocalLlmSuggestions", h.enableLocalLlmSuggestions)
                        .put("acceptedLlmLinesCsv", h.acceptedLlmLinesCsv)
                        .put("rejectedLlmLinesCsv", h.rejectedLlmLinesCsv)
                        .put("updatedAtEpochMs", h.updatedAtEpochMs)
                        .put("detectionMode", h.detectionMode)
                        .put("aiSampleChars", h.aiSampleChars),
                )
            }
        }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

private inline fun <reified T : Enum<T>> JSONObject.optEnum(
    key: String,
    default: T,
): T {
    if (!has(key) || isNull(key)) return default
    val raw = optString(key)
    return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}

private fun JSONObject.optFloat(
    key: String,
    default: Float,
): Float = if (has(key) && !isNull(key)) optDouble(key, default.toDouble()).toFloat() else default

private fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

private fun JSONObject.optLongOrNull(key: String): Long? = if (has(key) && !isNull(key)) optLong(key) else null

private fun JSONObject.optStringList(key: String): List<String>? {
    val array = optJSONArray(key) ?: return null
    return buildList {
        for (i in 0 until array.length()) {
            val value = array.optString(i).trim()
            if (value.isNotEmpty()) add(value)
        }
    }
}
