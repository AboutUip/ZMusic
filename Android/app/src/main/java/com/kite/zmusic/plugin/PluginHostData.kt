package com.kite.zmusic.plugin

import androidx.compose.ui.graphics.toArgb
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.data.AppAppearance
import com.kite.zmusic.data.AudioQuality
import com.kite.zmusic.data.ChromeGlassMode
import com.kite.zmusic.data.ChromeWallpaperState
import com.kite.zmusic.data.CollectedAlbum
import com.kite.zmusic.data.ServerConfigRepository
import com.kite.zmusic.data.WallpaperFrame
import com.kite.zmusic.data.HomeFeed
import com.kite.zmusic.data.LibraryHeld
import com.kite.zmusic.data.LibraryRawHold
import com.kite.zmusic.data.mergePlugin
import com.kite.zmusic.data.dreamToPluginMap
import com.kite.zmusic.data.toPluginMap
import com.kite.zmusic.data.PlaylistSummary
import com.kite.zmusic.data.UserProfileBrief
import com.kite.zmusic.data.platform.MusicPlatform
import com.kite.zmusic.i18n.LanguageChoice
import org.json.JSONObject
import com.kite.zmusic.listen.ListenChatMsg
import kotlinx.coroutines.launch

/**
 * 把宿主已经拿到的账号、设置、外观和资料挂上数据树。
 * `set` 会写回对应的存储，所以绑这些路径的界面会跟着变。
 */
internal object PluginHostData {
    private var appRef: ZMusicApplication? = null
    private val sessionLock = Any()
    private val sessionFields = LinkedHashMap<String, Any?>()

    fun noteSession(fields: Map<String, Any?>) {
        val next = synchronized(sessionLock) {
            var changed = false
            fields.forEach { (key, value) ->
                if (sessionFields[key] != value) {
                    sessionFields[key] = value
                    changed = true
                }
            }
            if (!changed) return
            LinkedHashMap(sessionFields)
        }
        PluginHostRuntime.noteSection("session", next)
    }

    fun refreshHeld() {
        val app = appRef ?: return
        publishLibrary(app)
    }

    /** 给助手改用户能改的值。不另存一层插件覆盖，写完以界面自己的存储为准。 */
    fun writeUser(path: String, value: Any?): String {
        val app = appRef ?: return "应用还没准备好"
        val key = path.trim().trim('.')
        if (key.isEmpty()) return "路径为空"
        if (!userWritable(key)) return "不能改 $key"
        apply(app, "ai", key, value)
        return "已写入 $key"
    }

    fun readUser(path: String): String {
        val key = path.trim().trim('.')
        if (key.isEmpty()) return "路径为空"
        val value = PluginHostRuntime.getData(key)
        return if (value == null) "没有 $key" else PluginJson.stringify(value)
    }

    private fun userWritable(path: String): Boolean =
        path.startsWith("appearance.") ||
            path.startsWith("settings.") ||
            path.startsWith("playback.") ||
            path.startsWith("session.") ||
            path.startsWith("queue.")

    fun install(app: ZMusicApplication) {
        appRef = app
        LibraryRawHold.onChanged = { appRef?.let { publishLibrary(it) } }
        PluginHostRuntime.applyData = { pluginId, path, value -> apply(app, pluginId, path, value) }
        val scope = app.appScope
        scope.launch { app.sessionRepository.session.collect { publishAccount(app) } }
        scope.launch { app.container.libraryHomeRepository.snapshot.collect { publishAccount(app) } }
        scope.launch { app.container.playlistCollectionRepository.playlists.collect { publishLibrary(app) } }
        scope.launch { app.container.albumCollectionRepository.snapshot.collect { publishLibrary(app) } }
        scope.launch { app.container.homeFeedRepository.feed.collect { publishLibrary(app) } }
        scope.launch { app.container.searchHistoryRepository.items.collect { publishLibrary(app) } }
        scope.launch { app.container.likedPlaylistRepository.snapshot.collect { publishLibrary(app) } }
        scope.launch { app.themeStore.appearance.collect { publishAppearance(app) } }
        scope.launch { app.themeStore.fontScale.collect { publishAppearance(app) } }
        scope.launch { app.container.languageStore.choice.collect { publishAppearance(app) } }
        scope.launch { app.container.chromeGlassStore.style.collect { publishAppearance(app) } }
        scope.launch { app.container.chromeWallpaperStore.state.collect { publishAppearance(app) } }
        scope.launch { app.audioQualityStore.quality.collect { publishSettings(app) } }
        scope.launch { app.persistentPlaybackStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.foliaSupportStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.container.downloadAccelStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.predictiveBackStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.splashAccelStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.landscapeModeStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.ignoreStatusBarStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.container.pluginDebugStore.enabled.collect { publishSettings(app) } }
        scope.launch { app.musicPlatformStore.currentFlow.collect { publishSettings(app) } }
        scope.launch { app.appModeStore.mode.collect { publishSettings(app); noteSession(mapOf("appMode" to app.appModeStore.current().name)) } }
        scope.launch { app.networkMode.state.collect { noteSession(mapOf("network" to app.pluginEngine.network())) } }
        scope.launch { app.container.communityServerStore.endpoint.collect { publishSettings(app) } }
        scope.launch { app.container.betterNcmMarketStore.baseUrl.collect { publishSettings(app) } }
        scope.launch { app.container.uapiProStore.credentials.collect { publishSettings(app) } }
        scope.launch { app.container.miniQuickSkipStore.state.collect { publishSettings(app) } }
        scope.launch { app.container.realtimeCacheStore.state.collect { publishSettings(app) } }
        scope.launch { app.container.privacyStore.songUnlockGray.collect { publishSettings(app) } }
        scope.launch { app.container.aiModelStore.models.collect { publishSettings(app) } }
        scope.launch { app.personalFmModeStore.choice.collect { publishFmMode(app) } }
        noteSession(
            mapOf(
                "appMode" to app.appModeStore.current().name,
                "orientation" to if (
                    app.resources.configuration.orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ) "landscape" else "portrait",
                "foreground" to app.pluginEngine.hostFacts().foreground,
                "network" to app.pluginEngine.network(),
            ),
        )
        scope.launch { app.container.lyricRenderStore.wordRender.collect { publishSettings(app) } }
        scope.launch { app.container.lyricRenderStore.longLine.collect { publishSettings(app) } }
        scope.launch { app.container.lyricRenderStore.enterMotion.collect { publishSettings(app) } }
        scope.launch { app.container.lyricRenderStore.exitMotion.collect { publishSettings(app) } }
        scope.launch { app.playbackChromeStore.mode.collect { publishSettings(app) } }
        scope.launch { com.kite.zmusic.data.PlayerDisplayPrefsStore.saved.collect { publishAppearance(app) } }
        scope.launch { app.lyricOverlayStore.prefsFlow.collect { publishAppearance(app) } }
        scope.launch { app.loftChat.hasOlder.collect { publishLoft(app) } }
        scope.launch { app.loftChat.messages.collect { publishLoft(app) } }
        scope.launch { app.loftChat.translations.collect { publishLoft(app) } }
        publishAccount(app)
        publishLibrary(app)
        publishAppearance(app)
        publishSettings(app)
    }

    private fun publishFmMode(app: ZMusicApplication) {
        val choice = app.personalFmModeStore.current()
        PluginHostRuntime.noteSection(
            "playback.fmMode",
            mapOf(
                "mode" to choice.mode,
                "submode" to choice.submode,
            ),
        )
    }

    private fun publishAccount(app: ZMusicApplication) {
        val session = app.sessionRepository.session.value
        val profile = app.container.libraryHomeRepository.snapshot.value.profile
        val uid = profile?.userId?.takeIf { it > 0L }
            ?: app.container.playlistCollectionRepository.selfUserId.value.takeIf { it > 0L }
        PluginHostRuntime.noteSection(
            "account",
            mapOf(
                "session" to mapOf(
                    "loggedIn" to (session != null),
                    "guest" to (session?.isGuest == true),
                    "label" to session?.displayLabel,
                    "cookie" to session?.cookie,
                    "uid" to uid,
                ),
                "profile" to profile?.toDataMap(),
            ),
        )
    }

    private fun publishLibrary(app: ZMusicApplication) {
        val home = app.container.libraryHomeRepository.snapshot.value
        val lists = app.container.playlistCollectionRepository.playlists.value
        PluginHostRuntime.noteSection(
            "library",
            mapOf(
                "home" to mapOf(
                    "loading" to home.loading,
                    "error" to home.error,
                    "guest" to home.isGuest,
                    "likedTrackCount" to home.likedTrackCount,
                    "profile" to home.profile?.toDataMap(),
                    "createdPlaylistCount" to home.subcount?.createdPlaylistCount,
                    "subPlaylistCount" to home.subcount?.subPlaylistCount,
                    "subAlbumCount" to home.subcount?.subAlbumCount,
                    "subArtistCount" to home.subcount?.subArtistCount,
                ),
                "playlist" to lists.map { it.toDataMap() },
                "album" to app.container.albumCollectionRepository.peek().albums.map { it.toDataMap() },
                "search" to app.container.searchHistoryRepository.items.value,
                "song" to app.container.likedPlaylistRepository.peek()?.tracks.orEmpty().map { it.toPluginSnap().toQueueMap() },
                "homeFeed" to app.container.homeFeedRepository.peek().toDataMap(),
                "artist" to LibraryHeld.artists.map { artist ->
                    mapOf(
                        "id" to artist.id,
                        "name" to artist.name,
                        "coverUrl" to artist.coverUrl,
                        "musicSize" to artist.musicSize,
                        "albumSize" to artist.albumSize,
                    )
                },
                "comment" to mapOf(
                    "songId" to LibraryHeld.commentSongId,
                    "comments" to LibraryHeld.comments.map { comment ->
                        mapOf(
                            "commentId" to comment.commentId,
                            "content" to comment.content,
                            "timeMs" to comment.timeMs,
                            "likedCount" to comment.likedCount,
                            "liked" to comment.liked,
                            "replyCount" to comment.replyCount,
                            "userId" to comment.userId,
                            "nickname" to comment.nickname,
                            "avatarUrl" to comment.avatarUrl,
                            "repliedContent" to comment.repliedContent,
                            "repliedNickname" to comment.repliedNickname,
                        )
                    },
                ),
                "cloud" to app.container.cloudDiskRepository.lastPage?.let { page ->
                    mapOf(
                        "count" to page.count,
                        "sizeBytes" to page.sizeBytes,
                        "maxSizeBytes" to page.maxSizeBytes,
                        "hasMore" to page.hasMore,
                        "songs" to page.songs.map { song ->
                            song.track.toPluginSnap().toQueueMap().also { row ->
                                row["fileName"] = song.fileName
                                row["fileSize"] = song.fileSize
                                row["bitrate"] = song.bitrate
                                row["addTime"] = song.addTime
                                row["matched"] = song.matched
                            }
                        },
                    )
                },
                "raw" to rawBranches(),
            ),
        )
    }

    private fun rawBranches(): Map<String, Any?> {
        val (single, paged) = LibraryRawHold.copy()
        val out = LinkedHashMap<String, Any?>()
        single.forEach { (branch, text) ->
            out[branch] = runCatching { PluginJsonSanitize.clean(JSONObject(text)) }.getOrNull()
        }
        paged.forEach { (branch, texts) ->
            out[branch] = mapOf(
                "pages" to texts.map { text ->
                    runCatching { PluginJsonSanitize.clean(JSONObject(text)) }.getOrNull()
                },
            )
        }
        return out
    }

    fun loftSend(text: String): Boolean {
        val app = appRef ?: return false
        if (text.isBlank()) return false
        app.loftChat.send(text)
        return true
    }

    fun loftLoadOlder(): Boolean {
        val app = appRef ?: return false
        app.loftChat.loadOlder()
        return true
    }

    fun loftTranslate(id: Long): Boolean {
        val app = appRef ?: return false
        val msg = app.loftChat.messages.value.firstOrNull { it.id == id || it.rowKey == id } ?: return false
        app.loftChat.translate(msg)
        return true
    }

    fun setAiModelEnabled(localId: String, enabled: Boolean): Boolean {
        val app = appRef ?: return false
        if (localId.isBlank()) return false
        if (app.container.aiModelStore.current().none { it.localId == localId }) return false
        app.container.aiModelStore.setEnabled(localId, enabled)
        return true
    }

    fun deleteAiModel(localId: String): Boolean {
        val app = appRef ?: return false
        if (localId.isBlank()) return false
        if (app.container.aiModelStore.current().none { it.localId == localId }) return false
        app.container.aiModelStore.delete(localId)
        return true
    }

    fun loftHideTranslation(id: Long): Boolean {
        val app = appRef ?: return false
        val msg = app.loftChat.messages.value.firstOrNull { it.id == id || it.rowKey == id } ?: return false
        app.loftChat.hideTranslation(msg)
        return true
    }

    private fun publishLoft(app: ZMusicApplication) {
        PluginHostRuntime.noteSection(
            "loft",
            mapOf(
                "hasOlder" to app.loftChat.hasOlder.value,
                "messages" to app.loftChat.messages.value.map { it.toDataMap() },
                "translations" to app.loftChat.translations.value.mapValues { (_, entry) ->
                    mapOf(
                        "text" to entry.text,
                        "visible" to entry.visible,
                        "loading" to entry.loading,
                        "error" to entry.error,
                    )
                },
            ),
        )
    }

    private fun publishAppearance(app: ZMusicApplication) {
        val glass = app.container.chromeGlassStore.current()
        val wallpaper = app.container.chromeWallpaperStore.current()
        PluginHostRuntime.noteSection(
            "appearance",
            mapOf(
                "theme" to app.themeStore.current().name,
                "fontScale" to app.themeStore.fontScale().toDouble(),
                "language" to app.container.languageStore.choice.value.name,
                "glass" to mapOf(
                    "mode" to glass.mode.name,
                    "refraction" to glass.refraction.toDouble(),
                    "blur" to glass.blur.toDouble(),
                ),
                "wallpaper" to mapOf(
                    "enabled" to wallpaper.enabled,
                ),
                "look" to lookMap(app, glass, wallpaper),
                "player" to mapOf(
                    "focus" to playerPrefs(app, portrait = false),
                    "portrait" to playerPrefs(app, portrait = true),
                    "dream" to dreamPrefs(app),
                    "dynamic" to playerPrefs(app, portrait = false),
                    "overlay" to app.lyricOverlayStore.current().toPluginMap(),
                ),
                "collection" to mapOf(
                    "liked" to PluginCollectionPresent.of(PluginCollections.LIBRARY_LIKED).asMap(),
                    "created" to PluginCollectionPresent.of(PluginCollections.LIBRARY_CREATED).asMap(),
                    "playlists" to PluginCollectionPresent.of(PluginCollections.LIBRARY_COLLECTED_PLAYLISTS).asMap(),
                    "albums" to PluginCollectionPresent.of(PluginCollections.LIBRARY_COLLECTED_ALBUMS).asMap(),
                ),
            ),
        )
    }

    private fun lookMap(
        app: ZMusicApplication,
        glass: com.kite.zmusic.data.ChromeGlassStyle,
        wallpaper: ChromeWallpaperState,
    ): Map<String, Any?> {
        val theme = PluginLookPresent.appearance() ?: app.themeStore.current()
        val shownGlass = PluginLookPresent.glass(glass)
        val shownWall = PluginLookPresent.wallpaper(wallpaper)
        val landscape = com.kite.zmusic.data.PlayerDisplayPrefsStore(app).load()
        val vinyl = PluginLookPresent.playerVinyl()
        val background = PluginLookPresent.playerBackground()
        val profile = PluginLookPresent.profilePath()
            ?: app.container.libraryHomeRepository.peek().profile?.backgroundUrl
        return mapOf(
            "appearance" to theme.name,
            "glass" to mapOf(
                "mode" to shownGlass.mode.name,
                "refraction" to shownGlass.refraction.toDouble(),
                "blur" to shownGlass.blur.toDouble(),
            ),
            "wallpaper" to mapOf(
                "enabled" to shownWall.enabled,
                "itemChrome" to shownWall.itemChrome.name,
                "coverage" to shownWall.coverage.map { it.name },
                "genericPortrait" to frameMap(shownWall.genericPortrait),
                "genericLandscape" to frameMap(shownWall.genericLandscape),
            ),
            "vinyl" to if (vinyl?.style != null) {
                mapOf(
                    "style" to vinyl.style.name,
                    "base" to vinyl.base?.toArgb(),
                    "groove" to vinyl.groove?.toArgb(),
                )
            } else {
                mapOf(
                    "style" to landscape.vinylColorStyle.name,
                    "base" to landscape.vinylCustomBaseArgb,
                    "groove" to landscape.vinylCustomGrooveArgb,
                )
            },
            "atmosphere" to mapOf(
                "rainNight" to PluginLookPresent.atmosphereRain(landscape.rainNightEnabled),
                "halo" to PluginLookPresent.atmosphereHalo(landscape.activeHalo),
            ),
            "background" to presetMap(
                background ?: landscape.backgroundPresets.getOrNull(landscape.backgroundPresetIndex),
            ),
            "profile" to profile,
        )
    }

    private fun presetMap(preset: com.kite.zmusic.data.PlayerBackgroundPreset?): Map<String, Any?>? =
        preset?.let {
            mapOf(
                "imagePath" to it.imagePath,
                "offsetX" to it.offsetX.toDouble(),
                "offsetY" to it.offsetY.toDouble(),
                "scale" to it.scale.toDouble(),
                "locked" to it.locked,
                "coverFill" to it.coverFill,
            )
        }

    private fun frameMap(frame: WallpaperFrame): Map<String, Any?> = mapOf(
        "imagePath" to frame.imagePath,
        "offsetX" to frame.offsetX.toDouble(),
        "offsetY" to frame.offsetY.toDouble(),
        "scale" to frame.scale.toDouble(),
    )

    private fun playerPrefs(app: ZMusicApplication, portrait: Boolean): Map<String, Any?> {
        val name = if (portrait) {
            com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS_PORTRAIT
        } else {
            com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS
        }
        return com.kite.zmusic.data.PlayerDisplayPrefsStore(app, name).load().toPluginMap()
    }

    private fun publishSettings(app: ZMusicApplication) {
        PluginHostRuntime.noteSection(
            "settings",
            mapOf(
                "platform" to app.musicPlatformStore.currentFlow.value.id,
                "quality" to app.audioQualityStore.current().level,
                "persistent" to app.persistentPlaybackStore.enabled.value,
                "folia" to app.foliaSupportStore.enabled.value,
                "download-accel" to app.container.downloadAccelStore.enabled.value,
                "predictive-back" to app.predictiveBackStore.enabled.value,
                "splash" to app.splashAccelStore.enabled.value,
                "landscape" to app.landscapeModeStore.enabled.value,
                "status-bar" to app.ignoreStatusBarStore.enabled.value,
                "plugin-debug" to app.container.pluginDebugStore.enabled.value,
                "word-lyric" to app.container.lyricRenderStore.wordRender.value.name,
                "long-lyric" to app.container.lyricRenderStore.longLine.value.name,
                "lyric-enter" to app.container.lyricRenderStore.enterMotion.value.name,
                "lyric-exit" to app.container.lyricRenderStore.exitMotion.value.name,
                "playback-chrome" to app.playbackChromeStore.current().name,
                "app-mode" to app.appModeStore.current().name,
                "language" to app.container.languageStore.choice.value.name,
                "appearance" to app.themeStore.current().name,
                "font-scale" to app.themeStore.fontScale().toDouble(),
                "glass" to app.container.chromeGlassStore.current().mode.name,
                "wallpaper" to app.container.chromeWallpaperStore.current().enabled,
                "music-server" to ServerConfigRepository(app).currentEndpoint().toBaseUrl(),
                "community-server" to app.container.communityServerStore.current().toBaseUrl(),
                "uapipro" to mapOf(
                    "baseUrl" to app.container.uapiProStore.current().baseUrl,
                    "hasKey" to app.container.uapiProStore.current().apiKey.isNotBlank(),
                ),
                "betterncm" to app.container.betterNcmMarketStore.current(),
                "quick-skip" to mapOf(
                    "enabled" to app.container.miniQuickSkipStore.current().enabled,
                    "axis" to app.container.miniQuickSkipStore.current().axis.name,
                ),
                "realtime-cache" to mapOf(
                    "enabled" to app.container.realtimeCacheStore.current().enabled,
                    "mode" to app.container.realtimeCacheStore.current().mode.name,
                    "spaceValue" to app.container.realtimeCacheStore.current().spaceValue,
                    "spaceUnit" to app.container.realtimeCacheStore.current().spaceUnit.name,
                ),
                "privacy" to mapOf(
                    "unlock-gray" to app.container.privacyStore.songUnlockGrayEnabled(),
                ),
                "lyric-motion" to mapOf(
                    "enter" to app.container.lyricRenderStore.enterMotion.value.name,
                    "exit" to app.container.lyricRenderStore.exitMotion.value.name,
                ),
                "ai-companion" to app.aiCompanionStore.current(),
                "ai-models" to app.container.aiModelStore.current().map { model ->
                    mapOf(
                        "localId" to model.localId,
                        "protocol" to model.protocol.name,
                        "baseUrl" to model.baseUrl,
                        "modelId" to model.modelId,
                        "hasKey" to model.apiKey.isNotBlank(),
                        "multimodal" to model.multimodal,
                        "thinking" to model.thinking,
                        "effort" to model.effort.name,
                        "streaming" to model.streaming,
                        "systemPrompt" to model.systemPrompt,
                        "enabled" to model.enabled,
                    )
                },
            ),
        )
    }

    private fun apply(app: ZMusicApplication, pluginId: String, path: String, value: Any?) {
        if (path == "appearance.collection" || path.startsWith("appearance.collection.")) {
            applyCollection(app, pluginId, path, value)
            return
        }
        if (path.startsWith("appearance.look.")) {
            applyLook(app, path.removePrefix("appearance.look."), value)
            return
        }
        if (path.startsWith("appearance.player.")) {
            applyPlayer(app, path, value)
            return
        }
        if (applyPublishedSettings(app, path, value)) return
        if (applyPlayback(app, path, value)) return
        if (applySession(app, path, value)) return
        when (path) {
            "appearance.theme" -> {
                val name = value as? String ?: return
                val next = AppAppearance.entries.firstOrNull { it.name.equals(name, true) } ?: return
                app.themeStore.set(next)
            }
            "appearance.fontScale" -> {
                val scale = (value as? Number)?.toFloat() ?: return
                app.themeStore.setFontScale(scale)
            }
            "appearance.language" -> {
                val name = value as? String ?: return
                val next = LanguageChoice.entries.firstOrNull { it.name.equals(name, true) } ?: return
                app.container.languageStore.set(next)
            }
            "appearance.glass", "appearance.glass.mode" -> {
                val name = when (value) {
                    is String -> value
                    is Map<*, *> -> value["mode"] as? String
                    else -> null
                } ?: return
                val mode = ChromeGlassMode.entries.firstOrNull { it.name.equals(name, true) } ?: return
                app.container.chromeGlassStore.setMode(mode)
            }
            "settings.quality" -> {
                val level = value as? String ?: return
                val quality = AudioQuality.entries.firstOrNull { it.level.equals(level, true) } ?: return
                app.audioQualityStore.set(quality)
            }
            "settings.platform" -> {
                val id = value as? String ?: return
                app.musicPlatformStore.set(MusicPlatform.fromId(id))
            }
            "settings.persistent" -> bool(value)?.let { app.persistentPlaybackStore.setEnabled(it) }
            "settings.folia" -> bool(value)?.let { app.foliaSupportStore.setEnabled(it) }
            "settings.folia.beats" -> bool(value)?.let { app.foliaSupportStore.setBeats(it) }
            "settings.folia.mods" -> bool(value)?.let { app.foliaSupportStore.setMods(it) }
            "settings.orientation", "settings.landscape.lock" -> {
                val name = value as? String ?: return
                val lock = com.kite.zmusic.data.OrientationLock.entries.firstOrNull { lock ->
                    lock.name.equals(name, true) || lock.persistKey().equals(name, true)
                } ?: return
                app.landscapeModeStore.setOrientationLock(lock)
            }
            "appearance.glass.refraction", "settings.glass.refraction" -> {
                val amount = (value as? Number)?.toFloat() ?: return
                app.container.chromeGlassStore.setRefraction(amount)
            }
            "appearance.glass.blur", "settings.glass.blur" -> {
                val amount = (value as? Number)?.toFloat() ?: return
                app.container.chromeGlassStore.setBlur(amount)
            }
            "settings.tune" -> applyTune(app, value)
            "settings.download-accel" -> bool(value)?.let { app.container.downloadAccelStore.setEnabled(it) }
            "settings.predictive-back" -> bool(value)?.let { app.predictiveBackStore.setEnabled(it) }
            "settings.splash" -> bool(value)?.let { app.splashAccelStore.setEnabled(it) }
            "settings.landscape" -> bool(value)?.let { app.landscapeModeStore.setEnabled(it) }
            "settings.status-bar" -> bool(value)?.let { app.ignoreStatusBarStore.setEnabled(it) }
            "settings.plugin-debug" -> bool(value)?.let { app.container.pluginDebugStore.setEnabled(it) }
            "settings.long-lyric" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.LongLyricRender.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.container.lyricRenderStore.setLongLine(mode)
            }
            "settings.lyric-enter" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.LyricMotion.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.container.lyricRenderStore.setEnterMotion(mode)
            }
            "settings.lyric-exit" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.LyricMotion.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.container.lyricRenderStore.setExitMotion(mode)
            }
            "settings.playback-chrome" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.PlaybackChromeMode.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.playbackChromeStore.setMode(mode)
            }
            "settings.ai-models" -> applyAiModels(app, value)
            "settings.word-lyric" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.LyricWordRender.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.container.lyricRenderStore.setWordRender(mode)
            }
            "settings.app-mode" -> {
                val name = value as? String ?: return
                val mode = com.kite.zmusic.data.AppMode.entries
                    .firstOrNull { it.name.equals(name, true) } ?: return
                app.appModeStore.set(mode)
            }
        }
    }

    private fun applyTune(app: ZMusicApplication, value: Any?) {
        val map = value as? Map<*, *> ?: return
        val store = app.container.tunePrefsStore
        var next = store.current()
        bool(map["enabled"])?.let { next = next.copy(enabled = it) }
        (map["preset"] as? String)?.let { name ->
            val preset = com.kite.zmusic.data.TunePreset.entries
                .firstOrNull { it.name.equals(name, true) || it.id.equals(name, true) }
                ?: return
            next = next.withPreset(preset)
        }
        (map["bass"] as? Number)?.let { next = next.copy(bass = it.toFloat()) }
        (map["loudness"] as? Number)?.let { next = next.copy(loudness = it.toFloat()) }
        (map["compress"] as? Number)?.let { next = next.copy(compress = it.toFloat()) }
        (map["reverb"] as? Number)?.let { next = next.copy(reverb = it.toFloat()) }
        (map["pitchSemitones"] as? Number)?.let { next = next.copy(pitchSemitones = it.toInt()) }
        (map["speed"] as? Number)?.let { next = next.copy(speed = it.toFloat()) }
        (map["eq"] as? List<*>)?.let { bands ->
            next = next.copy(
                preset = com.kite.zmusic.data.TunePreset.CUSTOM,
                eq = bands.mapNotNull { (it as? Number)?.toFloat() },
            )
        }
        store.set(next)
    }

    private fun applyAiModels(app: ZMusicApplication, value: Any?) {
        val rows = value as? List<*> ?: return
        val store = app.container.aiModelStore
        val known = store.current().map { it.localId }.toSet()
        val wanted = rows.mapNotNull { row ->
            val map = row as? Map<*, *> ?: return@mapNotNull null
            val id = map["localId"] as? String ?: return@mapNotNull null
            if (id !in known) return@mapNotNull null
            val enabled = bool(map["enabled"]) ?: return@mapNotNull null
            id to enabled
        }
        val turnOn = wanted.lastOrNull { it.second }?.first
        if (turnOn != null) {
            store.setEnabled(turnOn, true)
        } else {
            wanted.forEach { (id, _) -> store.setEnabled(id, false) }
        }
    }

    private fun applyLook(app: ZMusicApplication, path: String, value: Any?) {
        when (path) {
            "appearance", "theme" -> {
                val name = when (value) {
                    is String -> value
                    is Map<*, *> -> value["mode"] as? String ?: value["appearance"] as? String
                    else -> null
                } ?: return
                val next = AppAppearance.entries.firstOrNull { it.name.equals(name, true) } ?: return
                app.themeStore.set(next)
            }
            "glass", "glass.mode" -> apply(app, "", "appearance.glass", value)
            "wallpaper", "wallpaper.enabled" -> {
                val enabled = when (value) {
                    is Boolean -> value
                    is Map<*, *> -> bool(value["enabled"])
                    else -> bool(value)
                } ?: return
                app.container.chromeWallpaperStore.setEnabled(enabled)
            }
            "vinyl", "vinyl.style" -> {
                val name = when (value) {
                    is String -> value
                    is Map<*, *> -> value["style"] as? String
                    else -> null
                } ?: return
                applyPlayer(app, "appearance.player.focus.vinylColorStyle", name)
            }
            "atmosphere" -> {
                val map = value as? Map<*, *> ?: return
                if (map.containsKey("rainNight")) {
                    applyPlayer(app, "appearance.player.focus.rainNightEnabled", map["rainNight"])
                }
                if (map.containsKey("halo")) {
                    applyPlayer(app, "appearance.player.focus.activeHalo", map["halo"])
                }
            }
            "background", "background.enabled" -> {
                val enabled = when (value) {
                    is Boolean -> value
                    is Map<*, *> -> bool(value["enabled"]) ?: bool(value["locked"])
                    else -> bool(value)
                } ?: return
                applyPlayer(app, "appearance.player.focus.customBackgroundEnabled", enabled)
            }
        }
    }

    private fun applyCollection(
        app: ZMusicApplication,
        pluginId: String,
        path: String,
        value: Any?,
    ) {
        val rest = path.removePrefix("appearance.collection").removePrefix(".")
        if (rest.isEmpty()) {
            val map = value as? Map<*, *> ?: return
            map.forEach { (key, child) ->
                val name = key?.toString() ?: return@forEach
                applyCollection(app, pluginId, "appearance.collection.$name", child)
            }
            return
        }
        val regionKey = rest.substringBefore('.')
        val leaf = rest.substringAfter('.', "")
        val region = when (regionKey) {
            "liked" -> PluginCollections.LIBRARY_LIKED
            "created" -> PluginCollections.LIBRARY_CREATED
            "playlists" -> PluginCollections.LIBRARY_COLLECTED_PLAYLISTS
            "albums" -> PluginCollections.LIBRARY_COLLECTED_ALBUMS
            else -> return
        }
        val raw = when {
            leaf.isEmpty() && value is Map<*, *> -> value
            leaf.isNotEmpty() -> mapOf(leaf to value)
            else -> return
        }
        val partial = PluginCollectionParams.parsePartial(raw) ?: return
        if (PluginCollectionPresent.set(pluginId.ifBlank { "data" }, region, partial)) {
            publishAppearance(app)
        }
    }

    private fun applyPublishedSettings(app: ZMusicApplication, path: String, value: Any?): Boolean {
        when (path) {
            "settings.language" -> apply(app, "", "appearance.language", value)
            "settings.appearance" -> apply(app, "", "appearance.theme", value)
            "settings.font-scale" -> apply(app, "", "appearance.fontScale", value)
            "settings.glass" -> apply(app, "", "appearance.glass", value)
            "settings.wallpaper" -> {
                val enabled = bool(value) ?: return true
                app.container.chromeWallpaperStore.setEnabled(enabled)
            }
            "settings.music-server" -> persistServer(app, value, community = false)
            "settings.community-server" -> persistServer(app, value, community = true)
            "settings.betterncm" -> {
                val url = value as? String ?: return true
                if (url.isBlank()) return true
                app.container.betterNcmMarketStore.persist(url.trim())
            }
            "settings.uapipro", "settings.uapipro.baseUrl" -> {
                val url = when (value) {
                    is String -> value
                    is Map<*, *> -> value["baseUrl"] as? String
                    else -> null
                } ?: return true
                val current = app.container.uapiProStore.current()
                val key = (value as? Map<*, *>)?.get("apiKey") as? String ?: current.apiKey
                if (url.isBlank() || key.isBlank()) return true
                app.container.uapiProStore.persist(url, key)
            }
            "settings.quick-skip", "settings.quick-skip.enabled", "settings.quick-skip.axis" -> {
                val enabled = when {
                    path.endsWith(".enabled") -> bool(value)
                    value is Map<*, *> -> bool(value["enabled"])
                    else -> bool(value)
                }
                val axisName = when {
                    path.endsWith(".axis") -> value as? String
                    value is Map<*, *> -> value["axis"] as? String
                    else -> null
                }
                enabled?.let { app.container.miniQuickSkipStore.setEnabled(it) }
                axisName?.let { name ->
                    val axis = com.kite.zmusic.data.MiniQuickSkipAxis.entries
                        .firstOrNull { it.name.equals(name, true) } ?: return true
                    app.container.miniQuickSkipStore.setAxis(axis)
                }
            }
            "settings.realtime-cache",
            "settings.realtime-cache.enabled",
            "settings.realtime-cache.mode",
            "settings.realtime-cache.spaceValue",
            "settings.realtime-cache.spaceUnit",
            -> {
                val store = app.container.realtimeCacheStore
                val enabled = when {
                    path.endsWith(".enabled") -> bool(value)
                    value is Map<*, *> -> bool(value["enabled"])
                    else -> bool(value)
                }
                val modeName = when {
                    path.endsWith(".mode") -> value as? String
                    value is Map<*, *> -> value["mode"] as? String
                    else -> null
                }
                enabled?.let { store.setEnabled(it) }
                modeName?.let { name ->
                    val mode = com.kite.zmusic.data.RealtimeCacheMode.entries
                        .firstOrNull { it.name.equals(name, true) } ?: return true
                    store.setMode(mode)
                }
                if (value is Map<*, *> || path.endsWith(".spaceValue") || path.endsWith(".spaceUnit")) {
                    val space = when {
                        path.endsWith(".spaceValue") -> (value as? Number)?.toDouble()
                        value is Map<*, *> -> (value["spaceValue"] as? Number)?.toDouble()
                        else -> null
                    }
                    val unitName = when {
                        path.endsWith(".spaceUnit") -> value as? String
                        value is Map<*, *> -> value["spaceUnit"] as? String
                        else -> null
                    }
                    if (space != null || unitName != null) {
                        val unit = com.kite.zmusic.data.RealtimeCacheSpaceUnit.entries
                            .firstOrNull { it.name.equals(unitName, true) }
                            ?: store.current().spaceUnit
                        store.setSpace(space ?: store.current().spaceValue, unit)
                    }
                }
            }
            "settings.privacy", "settings.privacy.unlock-gray" -> {
                val enabled = when (value) {
                    is Map<*, *> -> bool(value["unlock-gray"])
                    else -> bool(value)
                } ?: return true
                app.container.privacyStore.setSongUnlockGray(enabled)
            }
            "settings.lyric-motion", "settings.lyric-motion.enter", "settings.lyric-motion.exit" -> {
                val enter = when {
                    path.endsWith(".enter") -> value as? String
                    value is Map<*, *> -> value["enter"] as? String
                    else -> null
                }
                val exit = when {
                    path.endsWith(".exit") -> value as? String
                    value is Map<*, *> -> value["exit"] as? String
                    else -> null
                }
                enter?.let { name ->
                    val mode = com.kite.zmusic.data.LyricMotion.entries
                        .firstOrNull { it.name.equals(name, true) } ?: return true
                    app.container.lyricRenderStore.setEnterMotion(mode)
                }
                exit?.let { name ->
                    val mode = com.kite.zmusic.data.LyricMotion.entries
                        .firstOrNull { it.name.equals(name, true) } ?: return true
                    app.container.lyricRenderStore.setExitMotion(mode)
                }
            }
            else -> return false
        }
        return true
    }

    private fun applySession(app: ZMusicApplication, path: String, value: Any?): Boolean {
        if (path == "session.overlay" && value !is String) {
            app.pluginEngine.openNav(PluginNavRequest("overlay"))
            return true
        }
        val name = value as? String ?: return path.startsWith("session.")
        when (path) {
            "session.appMode" -> {
                val mode = when (name.trim().lowercase()) {
                    "music", "音乐" -> com.kite.zmusic.data.AppMode.Music
                    "podcast", "播客" -> com.kite.zmusic.data.AppMode.Podcast
                    "chat", "对话", "ai" -> com.kite.zmusic.data.AppMode.Chat
                    else -> com.kite.zmusic.data.AppMode.entries
                        .firstOrNull { it.name.equals(name, true) }
                } ?: return true
                app.appModeStore.set(mode)
            }
            "session.destination" -> {
                app.pluginEngine.openNav(PluginNavRequest("destination", title = name))
            }
            "session.overlay" -> {
                app.pluginEngine.openNav(PluginNavRequest("overlay", title = name))
            }
            "session.route" -> {
                val route = name.removePrefix("route/").substringBefore('/').trim().lowercase()
                when (route) {
                    "home", "features", "profile" ->
                        app.pluginEngine.openNav(PluginNavRequest("destination", title = route))
                    "search", "settings", "charts", "fm", "daily", "workshop", "player" ->
                        app.pluginEngine.openNav(PluginNavRequest(route))
                    "cloud", "cloud-disk" ->
                        app.pluginEngine.openNav(PluginNavRequest("cloud"))
                    "creative-workshop" ->
                        app.pluginEngine.openNav(PluginNavRequest("workshop"))
                    else ->
                        app.pluginEngine.openNav(PluginNavRequest("overlay", title = route))
                }
            }
            else -> return false
        }
        return true
    }

    private fun applyPlayback(app: ZMusicApplication, path: String, value: Any?): Boolean {
        val bridge = app.playbackBridge
        when (path) {
            "playback.fmMode" -> {
                val mode = when (value) {
                    is String -> value
                    is Map<*, *> -> value["mode"] as? String
                    else -> null
                } ?: return true
                val sub = (value as? Map<*, *>)?.get("submode") as? String
                app.playbackBridge.applyPersonalFmMode(
                    com.kite.zmusic.data.PersonalFmModeChoice(
                        mode,
                        sub?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            }
            "playback.liked" -> {
                val liked = bool(value) ?: return true
                val track = bridge.ui.value.currentTrack ?: return true
                if (!app.likedPlaylistRepository.canSubmitLike()) return true
                app.likedPlaylistRepository.applyLocalLike(track, liked)
                app.likedPlaylistRepository.submitLike(track, liked, app.likedPlaylistRepository.likeCredential())
            }
            "playback.volume" -> {
                val level = (value as? Number)?.toFloat() ?: return true
                bridge.setUserVolume(level)
            }
            "playback.rate" -> {
                val rate = (value as? Number)?.toFloat() ?: return true
                bridge.setPluginPlaybackRate(rate)
            }
            "playback.quality" -> {
                val level = value as? String ?: return true
                val quality = com.kite.zmusic.data.AudioQuality.entries
                    .firstOrNull { it.level.equals(level, true) } ?: return true
                app.audioQualityStore.set(quality)
            }
            "playback.mode" -> {
                val name = value as? String ?: return true
                val mode = playbackModeFromPlugin(name) ?: return true
                bridge.setPlaybackMode(mode)
            }
            "playback.positionMs", "playback.position" -> {
                val ms = (value as? Number)?.toLong() ?: return true
                bridge.seekTo(ms)
            }
            "queue.index" -> {
                val index = (value as? Number)?.toInt() ?: return true
                bridge.playIndex(index)
            }
            "playback.sleep", "playback.sleep.active" -> {
                val active = when (value) {
                    is Map<*, *> -> bool(value["active"])
                    else -> bool(value)
                }
                if (active == false) {
                    bridge.cancelSleepTimer()
                    return true
                }
                val wait = (value as? Map<*, *>)?.let { bool(it["waitForTrackEnd"]) } ?: false
                val remaining = (value as? Map<*, *>)?.get("remainingMs") as? Number
                val minutes = remaining?.toLong()?.div(60_000L)?.toInt()?.coerceAtLeast(1)
                if (minutes != null) bridge.startSleepTimer(minutes, wait)
            }
            else -> return false
        }
        return true
    }

    private fun persistServer(app: ZMusicApplication, value: Any?, community: Boolean) {
        val url = when (value) {
            is String -> value
            is Map<*, *> -> value["url"] as? String ?: value["baseUrl"] as? String
            else -> null
        } ?: return
        val endpoint = ServerConfigRepository.parseEndpoint(url)
        if (community) {
            app.container.communityServerStore.persist(endpoint)
        } else {
            val repo = ServerConfigRepository(app)
            repo.persist(endpoint)
            repo.applyToRuntime()
        }
    }

    private fun applyPlayer(app: ZMusicApplication, path: String, value: Any?) {
        val rest = path.removePrefix("appearance.player.")
        val head = rest.substringBefore('.')
        val leaf = rest.substringAfter('.', "")
        val patch = when {
            leaf.isEmpty() && value is Map<*, *> -> value
            leaf.isNotEmpty() -> mapOf(leaf to value)
            else -> return
        }
        if (head == "overlay") {
            app.lyricOverlayStore.update { it.mergePlugin(patch) }
            return
        }
        if (head == "dream") {
            val allowed = setOf(
                "portraitPlayerMode",
                "dreamLyricScale",
                "dreamShowTranslation",
                "dreamLyricTapAutoPlay",
                "dreamArtistVisible",
                "dreamTitleScale",
                "dreamArtistScale",
                "dreamKeepScreenOn",
            )
            val slim = buildMap {
                for ((key, item) in patch) {
                    val name = key as? String ?: continue
                    if (name in allowed) put(name, item)
                }
            }
            val store = com.kite.zmusic.data.PlayerDisplayPrefsStore(
                app,
                com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS_PORTRAIT,
            )
            store.save(store.load().mergePlugin(slim))
            return
        }
        if (head != "focus" && head != "dynamic" && head != "portrait") return
        val name = if (head == "portrait") {
            com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS_PORTRAIT
        } else {
            com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS
        }
        val store = com.kite.zmusic.data.PlayerDisplayPrefsStore(app, name)
        store.save(store.load().mergePlugin(patch))
    }

    private fun dreamPrefs(app: ZMusicApplication): Map<String, Any?> {
        return com.kite.zmusic.data.PlayerDisplayPrefsStore(
            app,
            com.kite.zmusic.data.PlayerDisplayPrefsStore.PREFS_PORTRAIT,
        ).load().dreamToPluginMap()
    }

    private fun bool(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is String -> when (value.trim().lowercase()) {
            "true", "1", "on" -> true
            "false", "0", "off" -> false
            else -> null
        }
        is Number -> value.toInt() != 0
        else -> null
    }
}

private fun ListenChatMsg.toDataMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "rowKey" to rowKey,
    "uid" to uid,
    "nickname" to nickname,
    "avatarUrl" to avatarUrl,
    "text" to text,
    "at" to at,
    "peers" to peers,
)

private fun UserProfileBrief.toDataMap(): Map<String, Any?> = mapOf(
    "userId" to userId,
    "nickname" to nickname,
    "avatarUrl" to avatarUrl,
    "signature" to signature,
    "level" to level,
    "listenSongs" to listenSongs,
    "listenDurationMs" to listenDurationMs,
    "backgroundUrl" to backgroundUrl,
    "vip" to vipKind.name,
    "gender" to gender,
    "birthdayMs" to birthdayMs,
    "follows" to follows,
    "followeds" to followeds,
    "artistFollows" to artistFollows,
    "followed" to followed,
    "artistId" to artistId,
    "expertTags" to expertTags,
    "medalCount" to medalCount,
)

private fun CollectedAlbum.toDataMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "coverUrl" to coverUrl,
    "artist" to artist,
    "artistId" to artistId,
    "size" to size,
    "publishTime" to publishTime,
    "company" to company,
    "type" to type,
    "subTime" to subTime,
)

private fun HomeFeed.toDataMap(): Map<String, Any?> = mapOf(
    "loading" to loading,
    "error" to error,
    "banners" to banners.map { banner ->
        mapOf(
            "title" to banner.title,
            "picUrl" to banner.picUrl,
            "targetId" to banner.targetId,
            "targetType" to banner.targetType,
            "url" to banner.url,
        )
    },
    "playlists" to playlists.map { card ->
        mapOf("id" to card.id, "name" to card.name, "coverUrl" to card.coverUrl, "playCount" to card.playCount)
    },
    "dailySongs" to dailySongs.map { it.toPluginSnap().toQueueMap() },
    "newSongs" to newSongs.map { it.toPluginSnap().toQueueMap() },
    "mvs" to mvs.map { mv ->
        mapOf("id" to mv.id, "name" to mv.name, "coverUrl" to mv.coverUrl)
    },
)

private fun PlaylistSummary.toDataMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "coverUrl" to coverUrl,
    "trackCount" to trackCount,
    "heart" to isHeartPlaylist,
    "owned" to isOwned,
    "subscribed" to isSubscribed,
    "playCount" to playCount,
    "createTime" to createTime,
    "subscribedTime" to subscribedTime,
)
