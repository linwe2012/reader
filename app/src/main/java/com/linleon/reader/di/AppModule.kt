package com.linleon.reader.di

import android.content.Context
import com.linleon.reader.ai.CompositeLocalLlmAdvisor
import com.linleon.reader.ai.LocalAiModelStore
import com.linleon.reader.core.database.ReaderDatabase
import com.linleon.reader.core.database.backup.RoomAppDataBackupManager
import com.linleon.reader.core.database.repository.DataStoreGazeProfileRepository
import com.linleon.reader.core.database.repository.DataStoreReaderSettingsRepository
import com.linleon.reader.core.database.repository.RoomBookRepository
import com.linleon.reader.core.database.repository.RoomBookmarkRepository
import com.linleon.reader.core.database.repository.RoomCollectionRepository
import com.linleon.reader.core.database.repository.RoomFolderScanRepository
import com.linleon.reader.core.database.repository.RoomReadingProgressRepository
import com.linleon.reader.core.database.repository.RoomReadingStatsRepository
import com.linleon.reader.core.database.repository.RoomTextStructureRepository
import com.linleon.reader.core.network.NetworkRemoteCatalogRepository
import com.linleon.reader.core.network.crypto.CredentialVault
import com.linleon.reader.core.network.crypto.KeystoreCredentialVault
import com.linleon.reader.core.network.opds.OpdsHttpClient
import com.linleon.reader.core.network.smb.SmbClientAdapter
import com.linleon.reader.core.network.update.GitHubUpdateChecker
import com.linleon.reader.core.network.webdav.WebDavClientAdapter
import com.linleon.reader.data.RoomSourceProfileRepository
import com.linleon.reader.download.WorkManagerBookDownloadManager
import com.linleon.reader.feature.library.importer.ReadiumMetadataExtractor
import com.linleon.reader.feature.library.importer.SafBookImporter
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.CustomFontImporter
import com.linleon.reader.feature.tts.BookDialogueStore
import com.linleon.reader.feature.tts.ReaderTtsController
import com.linleon.reader.feature.tts.engine.AndroidTtsEngine
import com.linleon.reader.feature.tts.engine.CloudTtsAudioCache
import com.linleon.reader.feature.tts.engine.GeminiTtsEngine
import com.linleon.reader.feature.tts.engine.OfflineVoicePackManager
import com.linleon.reader.feature.tts.engine.OpenAiCompatibleTtsEngine
import com.linleon.reader.feature.tts.engine.SherpaOnnxOfflineEngine
import com.linleon.reader.model.AppDataBackupManager
import com.linleon.reader.model.AppUpdateChecker
import com.linleon.reader.model.BookDownloadManager
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.FolderScanRepository
import com.linleon.reader.model.LocalAiModelManager
import com.linleon.reader.model.LocalLlmAdvisor
import com.linleon.reader.model.ReaderSettingsRepository
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.ReadingStatsRepository
import com.linleon.reader.model.RemoteCatalogRepository
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.TextStructureRepository
import com.linleon.reader.model.TtsController
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideReaderDatabase(
        @ApplicationContext context: Context,
    ): ReaderDatabase = ReaderDatabase.open(context)

    @Provides
    @Singleton
    fun provideBookRepository(database: ReaderDatabase): BookRepository = RoomBookRepository(database.bookDao(), database.collectionDao())

    @Provides
    @Singleton
    fun provideCollectionRepository(database: ReaderDatabase): CollectionRepository = RoomCollectionRepository(database.collectionDao())

    @Provides
    @Singleton
    fun provideBookmarkRepository(database: ReaderDatabase): BookmarkRepository = RoomBookmarkRepository(database.bookmarkDao())

    @Provides
    @Singleton
    fun provideReadingProgressRepository(database: ReaderDatabase): ReadingProgressRepository =
        RoomReadingProgressRepository(database.readingProgressDao())

    @Provides
    @Singleton
    fun provideReadingStatsRepository(database: ReaderDatabase): ReadingStatsRepository =
        RoomReadingStatsRepository(database.readingStatsDao())

    @Provides
    @Singleton
    fun provideReaderSettingsRepository(
        @ApplicationContext context: Context,
    ): ReaderSettingsRepository = DataStoreReaderSettingsRepository(context)

    @Provides
    @Singleton
    fun provideGazeProfileRepository(
        @ApplicationContext context: Context,
    ): com.linleon.reader.model.GazeProfileRepository = DataStoreGazeProfileRepository(context)

    @Provides
    @Singleton
    fun provideBookImporter(
        @ApplicationContext context: Context,
        bookRepository: BookRepository,
    ): BookImporter =
        SafBookImporter(
            context = context,
            bookRepository = bookRepository,
            metadataExtractor = ReadiumMetadataExtractor(context),
        )

    @Provides
    @Singleton
    fun provideCredentialVault(
        @ApplicationContext context: Context,
    ): CredentialVault = KeystoreCredentialVault(context)

    @Provides
    @Singleton
    fun provideSourceProfileRepository(
        database: ReaderDatabase,
        credentialVault: CredentialVault,
    ): SourceProfileRepository =
        RoomSourceProfileRepository(
            dao = database.sourceProfileDao(),
            credentialVault = credentialVault,
        )

    @Provides
    @Singleton
    fun provideOpdsHttpClient(): OpdsHttpClient = OpdsHttpClient()

    @Provides
    @Singleton
    fun provideSmbClientAdapter(): SmbClientAdapter = SmbClientAdapter()

    @Provides
    @Singleton
    fun provideWebDavClientAdapter(): WebDavClientAdapter = WebDavClientAdapter()

    @Provides
    @Singleton
    fun provideRemoteCatalogRepository(
        profileRepository: SourceProfileRepository,
        opdsHttpClient: OpdsHttpClient,
        smbClientAdapter: SmbClientAdapter,
        webDavClientAdapter: WebDavClientAdapter,
    ): RemoteCatalogRepository =
        NetworkRemoteCatalogRepository(
            profileRepository = profileRepository,
            opdsHttpClient = opdsHttpClient,
            smbClientAdapter = smbClientAdapter,
            webDavClientAdapter = webDavClientAdapter,
        )

    @Provides
    @Singleton
    fun provideBookDownloadManager(
        @ApplicationContext context: Context,
        bookRepository: BookRepository,
    ): BookDownloadManager = WorkManagerBookDownloadManager(context, bookRepository)

    @Provides
    @Singleton
    fun providePublicationSession(
        @ApplicationContext context: Context,
    ): ReadiumPublicationSession = ReadiumPublicationSession(context)

    @Provides
    @Singleton
    fun provideCustomFontImporter(
        @ApplicationContext context: Context,
    ): CustomFontImporter = CustomFontImporter(context)

    @Provides
    @Singleton
    fun provideFolderScanRepository(database: ReaderDatabase): FolderScanRepository =
        RoomFolderScanRepository(database.folderScanConfigDao())

    @Provides
    @Singleton
    fun provideTextStructureRepository(database: ReaderDatabase): TextStructureRepository =
        RoomTextStructureRepository(database.bookHeadingConfigDao())

    @Provides
    @Singleton
    fun provideAppUpdateChecker(): AppUpdateChecker = GitHubUpdateChecker()

    @Provides
    @Singleton
    fun provideLocalAiModelStore(
        @ApplicationContext context: Context,
        credentialVault: CredentialVault,
    ): LocalAiModelStore = LocalAiModelStore(context = context, credentialVault = credentialVault)

    @Provides
    @Singleton
    fun provideLocalAiModelManager(store: LocalAiModelStore): LocalAiModelManager = store

    @Provides
    @Singleton
    fun provideLocalLlmAdvisor(
        store: LocalAiModelStore,
        settingsRepository: ReaderSettingsRepository,
        credentialVault: CredentialVault,
    ): LocalLlmAdvisor =
        CompositeLocalLlmAdvisor(
            modelStore = store,
            settingsRepository = settingsRepository,
            credentialVault = credentialVault,
        )

    @Provides
    @Singleton
    fun provideAppDataBackupManager(
        database: ReaderDatabase,
        settingsRepository: ReaderSettingsRepository,
    ): AppDataBackupManager = RoomAppDataBackupManager(database, settingsRepository)

    @Provides
    @Singleton
    fun provideTtsController(
        @ApplicationContext context: Context,
        localLlmAdvisor: LocalLlmAdvisor,
    ): TtsController {
        val packManager = OfflineVoicePackManager(context)
        val dialogueStore = BookDialogueStore(context)
        val cloudAudioCache = CloudTtsAudioCache(java.io.File(context.cacheDir, "tts_cloud_cache"))
        var controllerRef: ReaderTtsController? = null
        val androidEngine = AndroidTtsEngine(context) { controllerRef?.refreshVoices() }
        val offlineEngine = SherpaOnnxOfflineEngine(packManager)
        val geminiEngine =
            GeminiTtsEngine(
                audioCache = cloudAudioCache,
                onStatusNotice = { notice -> controllerRef?.onCloudStatusNotice(notice) },
                onQuotaExhausted = { reason -> controllerRef?.onCloudQuotaExhaustedFallback(reason) ?: false },
            )
        val openAiEngine = OpenAiCompatibleTtsEngine(audioCache = cloudAudioCache)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        var activeFocusRequest: android.media.AudioFocusRequest? = null
        lateinit var controller: ReaderTtsController

        val focusListener =
            android.media.AudioManager.OnAudioFocusChangeListener { change ->
                when (change) {
                    android.media.AudioManager.AUDIOFOCUS_LOSS -> controller.onAudioFocusLost(transient = false)
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                    -> controller.onAudioFocusLost(transient = true)
                    android.media.AudioManager.AUDIOFOCUS_GAIN -> controller.onAudioFocusGained()
                }
            }

        controller =
            ReaderTtsController(
                androidEngine = androidEngine,
                offlineEngine = offlineEngine,
                packManager = packManager,
                dialogueAdvisor = localLlmAdvisor,
                dialogueStore = dialogueStore,
                geminiEngine = geminiEngine,
                openAiEngine = openAiEngine,
                cloudAudioCache = cloudAudioCache,
                onServiceStateChanged = { active ->
                    val serviceIntent =
                        android.content.Intent(
                            context,
                            com.linleon.reader.feature.tts.service.TtsPlaybackService::class.java,
                        )
                    runCatching {
                        if (active) {
                            androidx.core.content.ContextCompat
                                .startForegroundService(context, serviceIntent)
                        } else {
                            context.stopService(serviceIntent)
                        }
                    }
                },
                onAudioFocusRequest = { acquire ->
                    val manager = audioManager ?: return@ReaderTtsController
                    if (acquire) {
                        val request =
                            android.media.AudioFocusRequest
                                .Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                                .setAudioAttributes(
                                    android.media.AudioAttributes
                                        .Builder()
                                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                                        .build(),
                                ).setOnAudioFocusChangeListener(focusListener)
                                .build()
                        activeFocusRequest = request
                        manager.requestAudioFocus(request)
                    } else {
                        activeFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
                        activeFocusRequest = null
                    }
                },
            )
        controllerRef = controller
        return controller
    }
}
