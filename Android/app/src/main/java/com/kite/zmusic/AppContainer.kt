package com.kite.zmusic

import android.app.Application
import kotlinx.coroutines.launch
import com.kite.zmusic.data.AlbumCollectionRepository
import com.kite.zmusic.data.AlbumTracksCache
import com.kite.zmusic.data.AudioQualityStore
import com.kite.zmusic.data.BetterNcmMarketStore
import com.kite.zmusic.data.AudioOutputStore
import com.kite.zmusic.data.LyricOverlayStore
import com.kite.zmusic.data.LyricRenderStore
import com.kite.zmusic.data.PersistentPlaybackStore
import com.kite.zmusic.data.FoliaNodeCoordinator
import com.kite.zmusic.data.FoliaNodeRuntime
import com.kite.zmusic.data.FoliaSupportStore
import com.kite.zmusic.data.PrivacyStore
import com.kite.zmusic.data.IgnoreStatusBarStore
import com.kite.zmusic.data.PlaybackChromeStore
import com.kite.zmusic.data.AppModeStore
import com.kite.zmusic.data.LandscapeModeStore
import com.kite.zmusic.data.NcmPodcastClient
import com.kite.zmusic.data.PodcastPlayMemory
import com.kite.zmusic.data.PodcastSessionCache
import com.kite.zmusic.data.PredictiveBackStore
import com.kite.zmusic.data.MiniQuickSkipStore
import com.kite.zmusic.data.SplashAccelStore
import com.kite.zmusic.data.ChromeGlassStore
import com.kite.zmusic.data.LanguageStore
import com.kite.zmusic.data.ThemeStore
import com.kite.zmusic.data.ChromeWallpaperStore
import com.kite.zmusic.data.DownloadAccelIndex
import com.kite.zmusic.data.DownloadAccelStore
import com.kite.zmusic.data.RealtimeCacheController
import com.kite.zmusic.data.RealtimeCacheStore
import com.kite.zmusic.data.HomeFeedRepository
import com.kite.zmusic.data.LibraryHomeRepository
import com.kite.zmusic.data.LikedPlaylistRepository
import com.kite.zmusic.data.NcmAuthClient
import com.kite.zmusic.data.ncm.NcmDeviceProfileStore
import com.kite.zmusic.data.NetworkModeController
import com.kite.zmusic.data.NcmUserClient
import com.kite.zmusic.data.PersonalFmModeStore
import com.kite.zmusic.data.PlaylistCollectionRepository
import com.kite.zmusic.data.PlaylistEditor
import com.kite.zmusic.data.PlaylistTracksCache
import com.kite.zmusic.data.RecentPlayStore
import com.kite.zmusic.data.SearchHistoryRepository
import com.kite.zmusic.data.SessionRepository
import com.kite.zmusic.data.platform.CustomPlaySourceClient
import com.kite.zmusic.data.platform.CustomPlaySourceStore
import com.kite.zmusic.data.platform.MusicPlatformStore
import com.kite.zmusic.data.platform.OpenMusicCatalog
import com.kite.zmusic.data.platform.QishuiCatalog
import com.kite.zmusic.data.platform.QishuiSessionStore
import com.kite.zmusic.data.SessionWarmup
import com.kite.zmusic.data.ArtistRepository
import com.kite.zmusic.data.CatalogRepository
import com.kite.zmusic.data.CommentsRepository
import com.kite.zmusic.data.CommunityLoginRepository
import com.kite.zmusic.data.UApiProStore
import com.kite.zmusic.data.uapipro.UApiProClient
import com.kite.zmusic.data.CommunityServerStore
import com.kite.zmusic.data.QishuiServerStore
import com.kite.zmusic.data.ChangelogRepository
import com.kite.zmusic.data.CommunityXaiopClient
import com.kite.zmusic.data.AppUpdateCatalog
import com.kite.zmusic.data.AppUpdateCoordinator
import com.kite.zmusic.data.AppUpdateStore
import com.kite.zmusic.data.ApkDownloader
import com.kite.zmusic.data.DiskAppUpdateFiles
import com.kite.zmusic.data.PartnerRepository
import com.kite.zmusic.data.SponsorRepository
import com.kite.zmusic.data.SearchRepository
import com.kite.zmusic.data.CloudDiskRepository
import com.kite.zmusic.data.SongRepository
import com.kite.zmusic.data.SongWikiCache
import com.kite.zmusic.data.TrackExportRepository
import com.kite.zmusic.data.UserRepository
import com.kite.zmusic.data.UserSpaceBackgroundStore
import com.kite.zmusic.data.xaiop.OkHttpXaiop
import com.kite.zmusic.playback.DeviceLinkMonitor
import com.kite.zmusic.playback.MvPlayback
import com.kite.zmusic.playback.ModePlayback
import com.kite.zmusic.playback.PlaybackBridge
import com.kite.zmusic.playback.AudioOutputController
import com.kite.zmusic.plugin.PluginDebugDrop
import com.kite.zmusic.plugin.PluginDebugProbe
import com.kite.zmusic.plugin.PluginDebugStore
import com.kite.zmusic.plugin.PluginEngine
import com.kite.zmusic.ui.notice.IslandNoticeCenter
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 进程内依赖装配。Compose / ViewModel 从 [ZMusicApplication.container] 取，
 * 不要再 `NcmUserClient()`。
 */
class AppContainer(app: Application) {
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val ncmUserClient = NcmUserClient(httpClient)
    val musicPlatformStore = MusicPlatformStore(app)
    val qishuiSessionStore = QishuiSessionStore(app)
    val customPlaySourceStore = CustomPlaySourceStore(app)
    val customPlaySourceClient = CustomPlaySourceClient(httpClient, customPlaySourceStore)
    val qishuiServerStore = QishuiServerStore(app)
    val qishuiCatalog = QishuiCatalog(httpClient, qishuiSessionStore)
    val openMusicCatalog = OpenMusicCatalog(httpClient)
    val ncmAuthClient = NcmAuthClient(httpClient, NcmDeviceProfileStore(app))
    val xaiop = OkHttpXaiop(httpClient)

    val sessionRepository = SessionRepository(app)
    val communityServerStore = CommunityServerStore(app)
    val uapiProStore = UApiProStore(app)
    val aiModelStore = com.kite.zmusic.data.ai.AiModelStore(app)
    val aiCompanionStore = com.kite.zmusic.data.ai.AiCompanionStore(app)
    val aiCompanionPersona = com.kite.zmusic.data.ai.AiCompanionPersonaStore(app)
    val aiChatClient = com.kite.zmusic.data.ai.AiChatClient()
    val aiChatMemory = com.kite.zmusic.data.ai.AiChatMemory()
    val aiMcpRegistry = com.kite.zmusic.data.ai.AiMcpRegistry().also { registry ->
        val knowledge = com.kite.zmusic.data.ai.AssetKnowledge(app.assets)
        com.kite.zmusic.data.ai.installMetaMcp(registry)
        com.kite.zmusic.data.ai.installKnowledgeMcp(registry) { knowledge.documents() }
    }
    val betterNcmMarketStore = BetterNcmMarketStore(app)
    val uapiProClient = UApiProClient(httpClient)
    val workshopAuthStore = com.kite.zmusic.workshop.WorkshopAuthStore(app)
    val communityLoginRepository = CommunityLoginRepository(
        sessionRepository,
        ncmAuthClient,
        ncmUserClient,
        communityServerStore,
        workshopAuthStore,
    )
    val audioQualityStore = AudioQualityStore(app)
    val tunePrefsStore = com.kite.zmusic.data.TunePrefsStore(app)
    val audioOutputStore = AudioOutputStore(app)
    val audioOutputController = AudioOutputController(app, audioOutputStore)
    val persistentPlaybackStore = PersistentPlaybackStore(app)
    val foliaSupportStore = FoliaSupportStore(app)
    val privacyStore = PrivacyStore(app)
    val predictiveBackStore = PredictiveBackStore(app)
    val landscapeModeStore = LandscapeModeStore(app)
    val appModeStore = AppModeStore(app)
    val podcastPlayMemory = PodcastPlayMemory(app)
    val podcastClient = NcmPodcastClient(httpClient)
    val podcastSessionCache = PodcastSessionCache()
    val ignoreStatusBarStore = IgnoreStatusBarStore(app)
    val playbackChromeStore = PlaybackChromeStore(app)
    val splashAccelStore = SplashAccelStore(app)
    val miniQuickSkipStore = MiniQuickSkipStore(app)
    val recentCollectionStore = com.kite.zmusic.data.RecentCollectionStore(app)
    val personalFmModeStore = PersonalFmModeStore(app)
    val lyricRenderStore = LyricRenderStore(app)
    val lyricOverlayStore = LyricOverlayStore(app)
    val chromeGlassStore = ChromeGlassStore(app)
    val themeStore = ThemeStore(app)
    val languageStore = LanguageStore(app)
    val chromeWallpaperStore = ChromeWallpaperStore(app)
    val downloadAccelStore = DownloadAccelStore(app)
    val realtimeCacheStore = RealtimeCacheStore(app)
    val playbackBridge = PlaybackBridge(
        app,
        sessionRepository,
        ncmUserClient,
        musicPlatformStore,
        qishuiCatalog,
        openMusicCatalog,
    )
    val modePlayback = ModePlayback(
        context = app,
        bridge = playbackBridge,
        isPodcastTrack = { id -> podcastPlayMemory.contains(id) },
    )
    val likedPlaylistRepository = LikedPlaylistRepository(
        app,
        sessionRepository,
        ncmAuthClient,
        ncmUserClient,
        musicPlatformStore,
        qishuiCatalog,
        qishuiSessionStore,
    )
    val homeFeedRepository = HomeFeedRepository(
        sessionRepository,
        ncmUserClient,
        personalFmModeStore,
        musicPlatformStore,
        qishuiCatalog,
        openMusicCatalog,
    )
    val playlistTracksCache = PlaylistTracksCache(
        app,
        ncmUserClient,
        musicPlatformStore,
        qishuiCatalog,
        openMusicCatalog,
    )
    val albumTracksCache = AlbumTracksCache(app, musicPlatformStore, openMusicCatalog)
    internal val songWikiCache = SongWikiCache(app)
    val searchHistoryRepository = SearchHistoryRepository(app)
    val playlistCollectionRepository = PlaylistCollectionRepository()
    val albumCollectionRepository = AlbumCollectionRepository()
    val libraryHomeRepository = LibraryHomeRepository(
        sessionRepository,
        likedPlaylistRepository,
        playlistCollectionRepository,
        albumCollectionRepository,
        ncmAuthClient,
        ncmUserClient,
        musicPlatformStore,
        qishuiCatalog,
        qishuiSessionStore,
        openMusicCatalog,
    )
    val userSpaceBackgroundStore = UserSpaceBackgroundStore(app)
    val sessionWarmup = SessionWarmup(
        sessionRepository,
        ncmAuthClient,
        onUserId = { uid -> playlistCollectionRepository.setSelfUserId(uid) },
    )
    val islandNoticeCenter = IslandNoticeCenter()
    val foliaNodeCoordinator = FoliaNodeCoordinator(
        http = httpClient,
        notices = islandNoticeCenter,
        store = foliaSupportStore,
        runtime = FoliaNodeRuntime(app),
    )
    private val communityXaiop = CommunityXaiopClient(
        xaiop,
        communityServerStore,
        islandNoticeCenter,
    )
    val changelogRepository = ChangelogRepository(communityXaiop)
    val sponsorRepository = SponsorRepository(communityXaiop)
    val partnerRepository = PartnerRepository(communityXaiop)
    val appUpdateStore = AppUpdateStore(app)
    val appUpdateCoordinator = AppUpdateCoordinator(
        context = app,
        catalog = AppUpdateCatalog(communityXaiop),
        prefs = appUpdateStore,
        downloader = ApkDownloader(
            httpClient.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(0, TimeUnit.MILLISECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build(),
        ),
        files = DiskAppUpdateFiles(java.io.File(app.filesDir, "updates")),
        notices = islandNoticeCenter,
        playbackBridge = playbackBridge,
        localVersion = BuildConfig.VERSION_NAME,
    )
    val deviceLinkMonitor = DeviceLinkMonitor(app, audioOutputController, islandNoticeCenter)
    val trackExportRepository = TrackExportRepository(app, audioQualityStore, ncmUserClient)
    val downloadAccelIndex = DownloadAccelIndex(app, trackExportRepository, downloadAccelStore)
    val realtimeCache = RealtimeCacheController(
        app,
        realtimeCacheStore,
        sessionRepository,
        ncmUserClient,
    )
    val studioStore = com.kite.zmusic.studio.StudioArrangementStore(app, httpClient) { trackId ->
        playbackBridge.analysisAudioUri(trackId)
    }
    val playlistEditor = PlaylistEditor(
        sessionRepository,
        ncmUserClient,
        playlistCollectionRepository,
        playlistTracksCache,
        likedPlaylistRepository,
        libraryHomeRepository,
        musicPlatformStore,
        qishuiSessionStore,
    )
    val recentPlayStore = RecentPlayStore(app)
    val mvPlayback = MvPlayback(
        app,
        sessionRepository,
        playbackBridge,
        ncmUserClient,
        onMvPlayed = { recentPlayStore.recordMv(it) },
    )
    val songRepository = SongRepository(ncmUserClient, songWikiCache)
    val catalogRepository = CatalogRepository(ncmUserClient, personalFmModeStore)
    val commentsRepository = CommentsRepository(
        ncmUserClient,
        ncmAuthClient,
        musicPlatformStore,
        openMusicCatalog,
    ) { playbackBridge.ui.value.currentTrack }
    val searchRepository = SearchRepository(ncmUserClient)
    val cloudDiskRepository = CloudDiskRepository(
        app,
        sessionRepository,
        libraryHomeRepository,
        ncmUserClient,
        httpClient,
    )
    val artistRepository = ArtistRepository(ncmUserClient, ncmAuthClient)
    val userRepository = UserRepository(ncmUserClient, ncmAuthClient)
    val networkMode = NetworkModeController(
        app,
        homeFeedRepository,
        libraryHomeRepository,
        likedPlaylistRepository,
    )
    val pluginDebugStore = PluginDebugStore(app)
    val bncmBridge = com.kite.zmusic.plugin.BetterNcmAndroidBridge(app)
    private val pluginEngineSlot = arrayOfNulls<PluginEngine>(1)
    private val pluginNav = com.kite.zmusic.plugin.PluginNavBus()
    private val pluginLocal = com.kite.zmusic.plugin.PluginAndroidLocal(
        app = app,
        session = sessionRepository,
        community = workshopAuthStore,
        facts = {
            pluginEngineSlot[0]?.hostFacts()
                ?: com.kite.zmusic.plugin.PluginHostFacts(online = true, dark = false, loggedIn = false)
        },
        nav = pluginNav,
    )
    val pluginEngine = PluginEngine(
        filesDir = app.filesDir,
        debugStore = pluginDebugStore,
        appVersionName = BuildConfig.VERSION_NAME,
        debugDropDir = app.getExternalFilesDir(null)?.let(PluginDebugDrop::dir),
        showNotice = { message, coverUrl -> islandNoticeCenter.show(message, coverUrl) },
        bundledDebugProbe = {
            PluginDebugProbe.copyFromAssets(
                app.assets,
                java.io.File(app.cacheDir, "plugin-engine/probe.zpp"),
            )
        },
        host = com.kite.zmusic.plugin.PluginHostBindings(
            player = com.kite.zmusic.plugin.PluginAndroidPlayer(
                mainHandler = android.os.Handler(android.os.Looper.getMainLooper()),
                playback = playbackBridge,
                likedRepo = likedPlaylistRepository,
                session = sessionRepository,
                audioQuality = audioQualityStore,
                lyricOverlay = lyricOverlayStore,
                audioOutput = audioOutputController,
                actions = com.kite.zmusic.plugin.PluginHostActions(
                    logout = {
                        playbackBridge.stopForLogout()
                        modePlayback.clear()
                        likedPlaylistRepository.clear()
                        homeFeedRepository.clear()
                        playlistTracksCache.clear()
                        albumTracksCache.clear()
                        songWikiCache.clear()
                        searchHistoryRepository.clear()
                        playlistCollectionRepository.clear()
                        libraryHomeRepository.clear()
                        sessionWarmup.invalidate()
                        podcastSessionCache.clear()
                        sessionRepository.clear()
                    },
                    download = { track, level ->
                        val host = app as? ZMusicApplication ?: return@PluginHostActions
                        val quality = com.kite.zmusic.data.AudioQuality.entries.firstOrNull {
                            it.level.equals(level?.trim(), ignoreCase = true)
                        } ?: audioQualityStore.current()
                        com.kite.zmusic.ui.catalog.launchTrackDownload(
                            host,
                            track,
                            com.kite.zmusic.data.TrackExportOptions(quality),
                        )
                    },
                    saveToCloud = { track ->
                        val host = app as? ZMusicApplication ?: return@PluginHostActions
                        host.appScope.launch {
                            val message = cloudDiskRepository.importPublicTrack(track)
                            islandNoticeCenter.show(message, track.coverUrl)
                        }
                    },
                    share = { track, target ->
                        val host = app as? ZMusicApplication ?: return@PluginHostActions false
                        val picked = when (target.trim().lowercase()) {
                            "moments", "wechatmoments" -> com.kite.zmusic.ui.player.NcmShareTarget.WeChatMoments
                            "wechat", "wechatfriend" -> com.kite.zmusic.ui.player.NcmShareTarget.WeChatFriend
                            "qq", "qqfriend" -> com.kite.zmusic.ui.player.NcmShareTarget.QqFriend
                            "link", "copylink" -> com.kite.zmusic.ui.player.NcmShareTarget.CopyLink
                            "album", "savetoalbum" -> com.kite.zmusic.ui.player.NcmShareTarget.SaveToAlbum
                            else -> null
                        } ?: return@PluginHostActions false
                        com.kite.zmusic.ui.catalog.shareTrackLikePlayer(host, host, track, picked)
                        true
                    },
                    listenInvite = { listenTogether.inviteMatchedPeer() },
                    listenSend = { text -> listenTogether.sendChat(text) },
                    listenLeave = { listenTogether.leave() },
                    recognize = { kind ->
                        val host = app as? ZMusicApplication ?: return@PluginHostActions
                        when (kind) {
                            "hum" -> host.songRecognize.beginHum()
                            "listen" -> host.songRecognize.beginAmbient()
                            "stop" -> host.songRecognize.cancel()
                        }
                    },
                ),
            ),
            httpClient = httpClient,
            device = com.kite.zmusic.plugin.PluginAndroidDevice(app, httpClient),
        ),
        catalog = com.kite.zmusic.plugin.PluginAndroidCatalog(
            user = ncmUserClient,
            auth = ncmAuthClient,
            session = sessionRepository,
            playback = playbackBridge,
            community = communityLoginRepository,
            liked = likedPlaylistRepository,
            platformStore = musicPlatformStore,
        ),
        local = pluginLocal,
        navBus = pluginNav,
        bncmBridge = bncmBridge,
        bncmEapi = { payload ->
            com.kite.zmusic.plugin.BetterNcmEapi(sessionRepository, ncmUserClient).call(payload)
        },
        bncmLibText = { name ->
            runCatching {
                app.assets.open("betterncm/libs/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        },
    )
    init {
        pluginEngineSlot[0] = pluginEngine
        com.kite.zmusic.data.ai.installAppMcp(
            aiMcpRegistry,
            read = { path -> com.kite.zmusic.plugin.PluginHostData.readUser(path) },
            write = { path, value -> com.kite.zmusic.plugin.PluginHostData.writeUser(path, value) },
            act = { name, args -> pluginEngine.performUser(name, args) },
        )
    }
    private val workshopHttp = httpClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    val workshopClient = com.kite.zmusic.workshop.WorkshopClient(
        http = workshopHttp,
        xaiop = xaiop,
        community = communityServerStore,
        auth = workshopAuthStore,
        marketCacheFile = java.io.File(app.cacheDir, "workshop/betterncm-plugins.json"),
    )
    val workshopDownloader = com.kite.zmusic.workshop.WorkshopDownloader(
        http = workshopHttp,
        client = workshopClient,
        auth = workshopAuthStore,
    )
    val workshopRepository = com.kite.zmusic.workshop.WorkshopRepository(
        client = workshopClient,
        downloader = workshopDownloader,
        pluginEngine = pluginEngine,
        auth = workshopAuthStore,
        notices = islandNoticeCenter,
        cacheDir = java.io.File(app.cacheDir, "workshop"),
    )
    private val listenTogetherClient = com.kite.zmusic.listen.ListenTogetherClient(
        http = workshopHttp,
        community = communityServerStore,
        auth = workshopAuthStore,
    )
    private val loftChatClient = com.kite.zmusic.listen.LoftChatClient(
        http = workshopHttp,
        community = communityServerStore,
        auth = workshopAuthStore,
    )
    val loftChat = com.kite.zmusic.listen.LoftChatController(
        client = loftChatClient,
        auth = workshopAuthStore,
        notices = islandNoticeCenter,
        uapiPro = uapiProClient,
    )
    val listenTogether = com.kite.zmusic.listen.ListenTogetherController(
        app = app,
        client = listenTogetherClient,
        auth = workshopAuthStore,
        playback = playbackBridge,
        songs = songRepository,
        session = sessionRepository,
        notices = islandNoticeCenter,
        uapiPro = uapiProClient,
        companionOccupied = { aiCompanionStore.current() },
    )
    val aiCompanion = com.kite.zmusic.data.ai.AiCompanionEngine(
        app = app,
        enabled = aiCompanionStore,
        persona = aiCompanionPersona,
        models = aiModelStore,
        client = aiChatClient,
        playback = playbackBridge,
        session = sessionRepository,
        users = ncmUserClient,
        auth = ncmAuthClient,
        platforms = musicPlatformStore,
        openCatalog = openMusicCatalog,
        catalog = catalogRepository,
        playlists = playlistCollectionRepository,
        editor = playlistEditor,
        liked = likedPlaylistRepository,
        studio = studioStore,
        listen = listenTogether,
        library = libraryHomeRepository,
    )
}
