package com.linleon.reader.core.database.backup

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.core.database.ReaderDatabase
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity
import com.linleon.reader.core.database.repository.DataStoreReaderSettingsRepository
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.TextReplacementPresets
import com.linleon.reader.model.TextReplacementRule
import com.linleon.reader.model.TtsPlayerGlassStyle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomAppDataBackupManagerTest {
    private lateinit var sourceDb: ReaderDatabase
    private lateinit var targetDb: ReaderDatabase
    private lateinit var sourceDsFile: File
    private lateinit var targetDsFile: File

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        sourceDb =
            Room
                .inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        targetDb =
            Room
                .inMemoryDatabaseBuilder(context, ReaderDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        sourceDsFile = File(context.cacheDir, "backup-src-${System.nanoTime()}.preferences_pb")
        targetDsFile = File(context.cacheDir, "backup-dst-${System.nanoTime()}.preferences_pb")
    }

    @After
    fun tearDown() {
        sourceDb.close()
        targetDb.close()
        sourceDsFile.delete()
        targetDsFile.delete()
    }

    @Test
    fun exportAndImportRestoresAllUserDataAndRemapsByChecksum() =
        runTest {
            val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
            val sourceSettings =
                DataStoreReaderSettingsRepository(
                    PreferenceDataStoreFactory.create(scope = testScope) { sourceDsFile },
                )
            val targetSettings =
                DataStoreReaderSettingsRepository(
                    PreferenceDataStoreFactory.create(scope = testScope) { targetDsFile },
                )

            sourceSettings.update {
                it.copy(
                    appThemeMode = AppThemeMode.DARK,
                    themePreset = ReaderThemePreset.WARM_SEPIA,
                    fontSizeScale = 1.35f,
                    ttsSpeechRate = 1.5f,
                    extraDimEnabled = true,
                    nightWarmthEnabled = true,
                    nightWarmthLevel = 0.62f,
                    accentColorHex = "#4C6A5B",
                    chineseScriptMode = ChineseScriptMode.TRADITIONAL_TW,
                    textReplacementRules =
                        listOf(
                            TextReplacementPresets.byId(TextReplacementPresets.ID_PS_NOTES)!!,
                            TextReplacementRule(
                                id = "custom-1",
                                name = "Strip ad",
                                pattern = "AD_TAG",
                                replacement = "",
                                bookId = "book-old",
                            ),
                        ),
                    scrollBackgroundTextureWithText = true,
                    readerOverlayBlurEnabled = true,
                    readerOverlayGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                    liquidGlassVariant = com.linleon.reader.model.LiquidGlassVariant.CLEAR,
                    floatingLibraryBottomBar = true,
                    overlayFrostedBlurRadiusDp = 28f,
                    overlayFrostedDimLevel = 0.22f,
                    overlayFrostedTransparency = 0.35f,
                    overlayLiquidBlurRadiusDp = 12f,
                    overlayLiquidDimLevel = 0.16f,
                    overlayLiquidTransparency = 0.62f,
                    overlayLiquidRefractionHeightDp = 11f,
                    overlayLiquidRefraction = 0.72f,
                    overlayLiquidDispersion = 0.05f,
                    overlayLiquidHighlight = 1.05f,
                    overlayLiquidLensRefractionHeightDp = 22f,
                    overlayLiquidLensRefraction = 0.84f,
                    overlayLiquidLensDispersion = 0.52f,
                    overlayLiquidLensHighlight = 0.95f,
                    overlayLiquidWiggle = 0.82f,
                    overlayLiquidCornerRadiusDp = 20f,
                    overlayLiquidLargeBlurRadiusDp = 28f,
                    overlayLiquidLargeDimLevel = 0.24f,
                    overlayLiquidLargeTransparency = 0.42f,
                    overlayLiquidLargeRefractionHeightDp = 12f,
                    overlayLiquidLargeRefraction = 0.34f,
                    overlayLiquidLargeDispersion = 0.04f,
                    overlayLiquidLargeHighlight = 0.78f,
                    overlayLiquidLargeCornerRadiusDp = 26f,
                    overlayLiquidPopupBlurRadiusDp = 20f,
                    overlayLiquidPopupTintStrength = 0.62f,
                    overlayLiquidPopupDimLevel = 0.05f,
                    overlayLiquidPopupRefractionHeightDp = 11f,
                    overlayLiquidPopupRefraction = 0.36f,
                    overlayLiquidPopupDispersion = 0.03f,
                    overlayLiquidPopupHighlight = 0.82f,
                    overlayLiquidPopupCornerRadiusDp = 28f,
                    overlayLiquidPopupTintHex = "#FFFFFF",
                    overlayGlassTintHex = "#2A4D69",
                    ttsOverlayBlurEnabled = true,
                    ttsPlayerGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                    ttsPlayerDimLevel = 0.45f,
                    ttsPlayerTransparency = 0.35f,
                    ttsPlayerBlurRadiusDp = 32f,
                    ttsPlayerDepth = 0.30f,
                    ttsPlayerShadow = 0.70f,
                    ttsLiquidGlassDimLevel = 0.28f,
                    ttsLiquidGlassCornerRadiusDp = 18f,
                    lastLibraryCollectionId = "col-favorites",
                    readingStatsIdleTimeoutMinutes = 2,
                )
            }
            sourceDb.collectionDao().upsertCollection(CollectionEntity("col-1", "Favorites", 100L))
            sourceDb.bookDao().upsertBook(
                BookEntity(
                    id = "book-old",
                    sourceType = "LOCAL_SAF",
                    sourceUri = "content://docs/1",
                    remotePath = null,
                    sourceProfileId = null,
                    localFilePath = "/data/user/0/local.txt",
                    format = "TXT",
                    title = "raw_name",
                    author = "",
                    coverPath = null,
                    titleOverride = "My Clean Title",
                    authorOverride = "Author A",
                    coverOverridePath = null,
                    downloadState = "LOCAL",
                    downloadProgress = 1f,
                    fileSizeBytes = 2048L,
                    checksumSha256 = "abc123sha",
                    addedAtEpochMs = 10L,
                    lastOpenedAtEpochMs = 999L,
                    totalReadingTimeSeconds = 5_040L,
                    accessRevoked = false,
                ),
            )
            sourceDb.collectionDao().insertCrossRef(BookCollectionCrossRef("book-old", "col-1"))
            sourceDb.readingProgressDao().upsertProgress(
                ReadingProgressEntity("book-old", """{"href":"chapter1"}""", 0.42, 500L),
            )
            sourceDb.bookmarkDao().upsertBookmark(
                BookmarkEntity("bm-1", "book-old", """{"href":"chapter1"}""", "Ch 1", "Excerpt", 0.42, 600L),
            )
            sourceDb.folderScanConfigDao().upsertConfig(
                FolderScanConfigEntity(
                    treeUri = "content://tree/books",
                    displayName = "Books",
                    includeSubfolders = true,
                    enabledFormatsCsv = "EPUB,TXT",
                    discoverTxt = true,
                    minTxtSizeBytes = 1024L,
                    includeHiddenFiles = false,
                    includeHiddenFolders = false,
                    excludedPathsEncoded = "",
                    excludedPatternsEncoded = "",
                    lastScannedAtEpochMs = 123L,
                ),
            )
            sourceDb.bookHeadingConfigDao().upsertConfig(
                BookHeadingConfigEntity(
                    bookId = "book-old",
                    detectChaptersEnabled = true,
                    suggestTitleEnabled = false,
                    preset = "CHINESE_CHAPTER",
                    customRegex = "",
                    enableLocalLlmSuggestions = true,
                    acceptedLlmLinesCsv = "10,20",
                    rejectedLlmLinesCsv = "",
                    previousConfigJson = null,
                    updatedAtEpochMs = 700L,
                    detectionMode = "HEURISTICS",
                    aiSampleChars = 16000,
                ),
            )
            sourceDb.sourceProfileDao().upsertProfile(
                SourceProfileEntity(
                    id = "prof-1",
                    name = "My NAS",
                    type = "SMB",
                    hostOrUrl = "192.168.31.202",
                    shareName = "books",
                    basePath = "/",
                    username = "leon",
                    domain = "",
                    hasStoredPassword = true,
                    createdAtEpochMs = 50L,
                ),
            )

            // Pre-populate target DB with the SAME file under a brand new book ID (simulating reinstall + re-scan).
            targetDb.bookDao().upsertBook(
                BookEntity(
                    id = "book-new",
                    sourceType = "LOCAL_SAF",
                    sourceUri = "content://docs/rescan",
                    remotePath = null,
                    sourceProfileId = null,
                    localFilePath = "/data/user/0/rescan.txt",
                    format = "TXT",
                    title = "raw_name",
                    author = "",
                    coverPath = null,
                    titleOverride = null,
                    authorOverride = null,
                    coverOverridePath = null,
                    downloadState = "LOCAL",
                    downloadProgress = 1f,
                    fileSizeBytes = 2048L,
                    checksumSha256 = "abc123sha",
                    addedAtEpochMs = 2000L,
                    lastOpenedAtEpochMs = null,
                    accessRevoked = false,
                ),
            )

            val exporter = RoomAppDataBackupManager(sourceDb, sourceSettings)
            val json = exporter.exportToJson(appVersion = "0.2.21")
            assertFalse("Passwords must never be exported", json.contains("hasStoredPassword"))
            assertFalse("Device-local gaze profiles must never be exported", json.contains("gaze_profiles"))
            assertFalse("Device-local gaze profiles must never be exported", json.contains("GazeCalibrationProfile"))

            val importer = RoomAppDataBackupManager(targetDb, targetSettings)
            val summary = importer.importFromJson(json)
            assertTrue(summary.settingsRestored)
            assertEquals(1, summary.collectionsRestored)
            assertEquals(1, summary.booksRestored)
            assertEquals(1, summary.progressRestored)
            assertEquals(1, summary.bookmarksRestored)
            assertEquals(1, summary.foldersRestored)
            assertEquals(1, summary.sourceProfilesRestored)
            assertEquals(1, summary.headingConfigsRestored)

            val restoredSettings = targetSettings.settings.first()
            assertEquals(AppThemeMode.DARK, restoredSettings.appThemeMode)
            assertEquals(ReaderThemePreset.WARM_SEPIA, restoredSettings.themePreset)
            assertEquals(1.35f, restoredSettings.fontSizeScale, 0.001f)
            assertEquals(1.5f, restoredSettings.ttsSpeechRate, 0.001f)
            assertTrue(restoredSettings.extraDimEnabled)
            assertTrue(restoredSettings.nightWarmthEnabled)
            assertEquals(0.62f, restoredSettings.nightWarmthLevel, 0.001f)
            assertEquals("#4C6A5B", restoredSettings.accentColorHex)
            assertEquals(ChineseScriptMode.TRADITIONAL_TW, restoredSettings.chineseScriptMode)
            assertEquals(2, restoredSettings.textReplacementRules.size)
            assertEquals(TextReplacementPresets.ID_PS_NOTES, restoredSettings.textReplacementRules[0].id)
            assertEquals("book-old", restoredSettings.textReplacementRules[1].bookId)
            assertTrue(restoredSettings.scrollBackgroundTextureWithText)
            assertTrue(restoredSettings.readerOverlayBlurEnabled)
            assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, restoredSettings.readerOverlayGlassStyle)
            assertEquals(com.linleon.reader.model.LiquidGlassVariant.CLEAR, restoredSettings.liquidGlassVariant)
            assertTrue(restoredSettings.floatingLibraryBottomBar)
            assertEquals(28f, restoredSettings.overlayFrostedBlurRadiusDp, 0.001f)
            assertEquals(0.22f, restoredSettings.overlayFrostedDimLevel, 0.001f)
            assertEquals(0.35f, restoredSettings.overlayFrostedTransparency, 0.001f)
            assertEquals(12f, restoredSettings.overlayLiquidBlurRadiusDp, 0.001f)
            assertEquals(0.16f, restoredSettings.overlayLiquidDimLevel, 0.001f)
            assertEquals(0.62f, restoredSettings.overlayLiquidTransparency, 0.001f)
            assertEquals(11f, restoredSettings.overlayLiquidRefractionHeightDp, 0.001f)
            assertEquals(0.72f, restoredSettings.overlayLiquidRefraction, 0.001f)
            assertEquals(0.05f, restoredSettings.overlayLiquidDispersion, 0.001f)
            assertEquals(1.05f, restoredSettings.overlayLiquidHighlight, 0.001f)
            assertEquals(22f, restoredSettings.overlayLiquidLensRefractionHeightDp, 0.001f)
            assertEquals(0.84f, restoredSettings.overlayLiquidLensRefraction, 0.001f)
            assertEquals(0.52f, restoredSettings.overlayLiquidLensDispersion, 0.001f)
            assertEquals(0.95f, restoredSettings.overlayLiquidLensHighlight, 0.001f)
            assertEquals(0.82f, restoredSettings.overlayLiquidWiggle, 0.001f)
            assertEquals(20f, restoredSettings.overlayLiquidCornerRadiusDp, 0.001f)
            assertEquals(28f, restoredSettings.overlayLiquidLargeBlurRadiusDp, 0.001f)
            assertEquals(0.24f, restoredSettings.overlayLiquidLargeDimLevel, 0.001f)
            assertEquals(0.42f, restoredSettings.overlayLiquidLargeTransparency, 0.001f)
            assertEquals(12f, restoredSettings.overlayLiquidLargeRefractionHeightDp, 0.001f)
            assertEquals(0.34f, restoredSettings.overlayLiquidLargeRefraction, 0.001f)
            assertEquals(0.04f, restoredSettings.overlayLiquidLargeDispersion, 0.001f)
            assertEquals(0.78f, restoredSettings.overlayLiquidLargeHighlight, 0.001f)
            assertEquals(26f, restoredSettings.overlayLiquidLargeCornerRadiusDp, 0.001f)
            assertEquals(20f, restoredSettings.overlayLiquidPopupBlurRadiusDp, 0.001f)
            assertEquals(0.62f, restoredSettings.overlayLiquidPopupTintStrength, 0.001f)
            assertEquals(0.05f, restoredSettings.overlayLiquidPopupDimLevel, 0.001f)
            assertEquals(11f, restoredSettings.overlayLiquidPopupRefractionHeightDp, 0.001f)
            assertEquals(0.36f, restoredSettings.overlayLiquidPopupRefraction, 0.001f)
            assertEquals(0.03f, restoredSettings.overlayLiquidPopupDispersion, 0.001f)
            assertEquals(0.82f, restoredSettings.overlayLiquidPopupHighlight, 0.001f)
            assertEquals(28f, restoredSettings.overlayLiquidPopupCornerRadiusDp, 0.001f)
            assertEquals("#FFFFFF", restoredSettings.overlayLiquidPopupTintHex)
            assertEquals("#2A4D69", restoredSettings.overlayGlassTintHex)
            assertTrue(restoredSettings.ttsOverlayBlurEnabled)
            assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, restoredSettings.ttsPlayerGlassStyle)
            assertEquals(0.45f, restoredSettings.ttsPlayerDimLevel, 0.001f)
            assertEquals(0.35f, restoredSettings.ttsPlayerTransparency, 0.001f)
            assertEquals(32f, restoredSettings.ttsPlayerBlurRadiusDp, 0.001f)
            assertEquals(0.30f, restoredSettings.ttsPlayerDepth, 0.001f)
            assertEquals(0.70f, restoredSettings.ttsPlayerShadow, 0.001f)
            assertEquals(0.28f, restoredSettings.ttsLiquidGlassDimLevel, 0.001f)
            assertEquals(18f, restoredSettings.ttsLiquidGlassCornerRadiusDp, 0.001f)
            assertEquals("col-favorites", restoredSettings.lastLibraryCollectionId)
            assertEquals(2, restoredSettings.readingStatsIdleTimeoutMinutes)

            val remappedBook = targetDb.bookDao().getBookById("book-new")
            assertNotNull(remappedBook)
            assertEquals("My Clean Title", remappedBook?.titleOverride)
            assertEquals("Author A", remappedBook?.authorOverride)
            assertEquals(5_040L, remappedBook?.totalReadingTimeSeconds)
            assertEquals(listOf("col-1"), targetDb.collectionDao().getCollectionIdsForBook("book-new"))
            assertEquals(0.42, targetDb.readingProgressDao().getProgress("book-new")?.progression ?: -1.0, 0.001)
            assertEquals(1, targetDb.bookmarkDao().getAllBookmarks().count { it.bookId == "book-new" })
            assertEquals("CHINESE_CHAPTER", targetDb.bookHeadingConfigDao().getConfig("book-new")?.preset)
            assertFalse(targetDb.sourceProfileDao().getProfile("prof-1")?.hasStoredPassword ?: true)
        }
}
