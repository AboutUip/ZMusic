package com.kite.zmusic.plugin

import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.nio.charset.StandardCharsets

internal data class SurfaceBody(
    val pluginId: String,
    val kind: String,
    val node: Map<String, Any?>? = null,
    val path: String? = null,
)

internal data class SurfaceClaim(
    val pluginId: String,
    val surfaceId: String,
    val direction: String?,
    val hidden: Boolean = false,
    val disabled: Boolean = false,
    val replace: SurfaceBody? = null,
    val overlay: SurfaceBody? = null,
    val inject: Any? = null,
    val intercept: String? = null,
    val session: Boolean = false,
)

internal data class SurfaceResolved(
    val visible: Boolean,
    val enabled: Boolean,
    val replace: SurfaceBody?,
    val overlays: List<SurfaceBody>,
    val inject: Any?,
    val intercept: String?,
)

/**
 * 全应用表面、数据树和重放。改动默认写入 `store/<id>.replay.json`。
 */
internal object PluginHostRuntime {
    private val lock = Any()
    private val claims = LinkedHashMap<String, SurfaceClaim>()
    private val dataOverrides = LinkedHashMap<String, Any?>()
    private val live = LinkedHashMap<String, Any?>()
    private val dataOwner = LinkedHashMap<String, String>()
    var applyData: ((pluginId: String, path: String, value: Any?) -> Unit)? = null
    private val sessionPaths = HashSet<String>()
    private val mounted = HashSet<String>()
    private val appearance = LinkedHashMap<String, Map<String, Any?>>()
    private var order: List<String> = emptyList()
    private var storeDir: File? = null
    private var installedRoot: File? = null
    private val tick = mutableIntStateOf(0)
    private val dataListeners = LinkedHashMap<String, (String, Any?) -> Unit>()
    private var lyricSig = ""
    private val surfaceEvents = HashMap<String, Map<String, Any?>>()
    var playback: PluginPlaybackSnapshot = PluginPlaybackSnapshot.EMPTY

    fun revision(): Int = tick.intValue

    fun mount(surfaceId: String) {
        synchronized(lock) { mounted.add(surfaceId) }
    }

    fun installedDir(pluginId: String): File? {
        val root = installedRoot ?: return null
        return File(root, pluginId)
    }

    fun missingRequired(): Set<String> = synchronized(lock) {
        PluginSurfaceCatalog.required - mounted
    }

    fun boot(dir: File, installed: File, enabledIds: List<String>) {
        synchronized(lock) {
            storeDir = dir
            installedRoot = installed
            order = enabledIds
            claims.clear()
            dataOverrides.clear()
            live.clear()
            appearance.clear()
            enabledIds.forEach { reapplyLocked(it) }
        }
        tick.intValue++
    }

    fun setOrder(enabledIds: List<String>) {
        synchronized(lock) { order = enabledIds }
        tick.intValue++
    }

    fun notePlayback(next: PluginPlaybackSnapshot) {
        val sig = "${next.trackId}:${next.lyricOriginal.size}:${next.lyricTranslated.size}:${next.lyricWord.size}:${next.lyricWordTranslated.size}"
        val lyricChanged = sig != lyricSig
        playback = next
        if (lyricChanged) lyricSig = sig
        synchronized(lock) {
            val listeners = dataListeners.toList()
            listeners.forEach { (_, fn) ->
                fn("playback", playbackMap())
                fn("playback.volume", next.volume.toDouble())
                fn("playback.rate", next.rate.toDouble())
                fn("playback.quality", next.quality)
                fn(
                    "playback.sleep",
                    mapOf(
                        "active" to next.sleepActive,
                        "remainingMs" to next.sleepRemainingMs,
                        "waitForTrackEnd" to next.sleepWaitForTrackEnd,
                        "pendingStopAfterTrack" to next.sleepPendingStopAfterTrack,
                    ),
                )
                fn("queue", queueMap())
                fn("queue.tracks", next.queueTracks.map { it.toQueueMap() })
                fn("queue.index", next.queueIndex)
                fn("queue.source", queueSource())
                fn("lyric", lyricMap())
                if (lyricChanged) {
                    fn("lyric.original", next.lyricOriginal)
                    fn("lyric.translated", next.lyricTranslated)
                    fn("lyric.word", next.lyricWord)
                    fn("lyric.wordTranslated", next.lyricWordTranslated)
                }
            }
        }
    }

    fun listen(pluginId: String, listener: (String, Any?) -> Unit) {
        synchronized(lock) { dataListeners[pluginId] = listener }
    }

    fun unlisten(pluginId: String) {
        synchronized(lock) { dataListeners.remove(pluginId) }
    }

    fun query(surfaceId: String, landscape: Boolean): Map<String, Any?> {
        val resolved = resolve(surfaceId, landscape)
        return mapOf(
            "id" to surfaceId,
            "visible" to resolved.visible,
            "enabled" to resolved.enabled,
            "direction" to if (landscape) "landscape" else "portrait",
            "replaced" to (resolved.replace != null),
            "overlays" to resolved.overlays.size,
            "intercept" to resolved.intercept,
            "dataPath" to dataPathFor(surfaceId, landscape),
        )
    }

    fun noteSurfaceEvent(surfaceId: String, kind: String) {
        val value = mapOf(
            "kind" to kind,
            "at" to System.currentTimeMillis(),
        )
        val listeners = synchronized(lock) {
            surfaceEvents[surfaceId] = value
            dataListeners.toList()
        }
        val path = "surface.$surfaceId.event"
        listeners.forEach { (_, fn) -> fn(path, value) }
    }

    fun resolve(surfaceId: String, landscape: Boolean): SurfaceResolved {
        val mine = synchronized(lock) {
            orderedClaims().filter { it.surfaceId == surfaceId && directionOk(it.direction, landscape) }
        }
        val hidden = mine.any { it.hidden }
        val disabled = mine.any { it.disabled }
        val replace = mine.lastOrNull { it.replace != null }?.replace
        val overlays = mine.mapNotNull { it.overlay }
        val inject = mine.lastOrNull { it.inject != null }?.inject
        val intercept = mine.lastOrNull { it.intercept != null }?.intercept
        return SurfaceResolved(
            visible = !hidden,
            enabled = !disabled,
            replace = replace,
            overlays = overlays,
            inject = inject,
            intercept = intercept,
        )
    }

    fun hide(pluginId: String, surfaceId: String, direction: String?, session: Boolean) =
        mutate(pluginId, surfaceId, direction, session) { it.copy(hidden = true) }

    fun disable(pluginId: String, surfaceId: String, direction: String?, session: Boolean) =
        mutate(pluginId, surfaceId, direction, session) { it.copy(disabled = true) }

    fun replace(pluginId: String, surfaceId: String, body: SurfaceBody, direction: String?, session: Boolean): String? {
        if (!PluginSurfaceCatalog.allowsEmbed(surfaceId)) return "no_embed"
        return mutate(pluginId, surfaceId, direction, session) { it.copy(replace = body) }
    }

    fun overlay(pluginId: String, surfaceId: String, body: SurfaceBody, direction: String?, session: Boolean): String? {
        if (!PluginSurfaceCatalog.allowsEmbed(surfaceId)) return "no_embed"
        return mutate(pluginId, surfaceId, direction, session) { it.copy(overlay = body) }
    }

    fun inject(pluginId: String, surfaceId: String, value: Any?, direction: String?, session: Boolean) =
        mutate(pluginId, surfaceId, direction, session) { it.copy(inject = value) }

    fun intercept(pluginId: String, surfaceId: String, mode: String, direction: String?, session: Boolean): String? {
        if (mode != "observe" && mode != "consume") return "bad_mode"
        return mutate(pluginId, surfaceId, direction, session) { it.copy(intercept = mode) }
    }

    fun restore(pluginId: String, surfaceId: String?) {
        synchronized(lock) {
            val keys = claims.keys.filter { key ->
                val claim = claims[key] ?: return@filter false
                claim.pluginId == pluginId && (surfaceId == null || claim.surfaceId == surfaceId)
            }
            keys.forEach { claims.remove(it) }
            if (!persistLocked(pluginId)) return
        }
        tick.intValue++
    }

    fun noteSection(name: String, value: Any?) {
        val key = name.trim().trim('.')
        if (key.isEmpty()) return
        val listeners = synchronized(lock) {
            if (live[key] == value) return
            live[key] = value
            dataListeners.toList()
        }
        listeners.forEach { (_, fn) ->
            fn(key, value)
            notifyChildren(fn, key, value, 0)
        }
    }

    private fun notifyChildren(
        fn: (String, Any?) -> Unit,
        prefix: String,
        value: Any?,
        depth: Int,
    ) {
        if (depth >= 3) return
        val map = value as? Map<*, *> ?: return
        map.forEach { (childKey, child) ->
            val name = childKey?.toString() ?: return@forEach
            val path = "$prefix.$name"
            fn(path, child)
            notifyChildren(fn, path, child, depth + 1)
        }
    }

    /** 只看插件 `set` 盖上去的值。没有盖层时返回 null，界面继续用宿主自己的状态。 */
    fun override(path: String): Any? {
        val key = path.trim().trim('.')
        if (key.isEmpty()) return null
        return synchronized(lock) { lookup(dataOverrides, key) }
    }

    fun getData(path: String): Any? {
        val key = path.trim().trim('.')
        if (key.isEmpty()) return null
        synchronized(lock) {
            lookup(dataOverrides, key)?.let { return it }
            lookup(live, key)?.let { return it }
        }
        return builtin(key)
    }

    private fun lookup(root: Map<String, Any?>, path: String): Any? {
        if (path in root) return root[path]
        val head = path.substringBefore('.')
        if (head == path) return null
        val child = root[head] ?: return null
        return descend(child, path.substringAfter('.'))
    }

    private fun descend(node: Any?, path: String): Any? {
        if (path.isEmpty()) return node
        val map = node as? Map<*, *> ?: return null
        val head = path.substringBefore('.')
        val child = map.entries.firstOrNull { it.key?.toString() == head }?.value ?: return null
        val rest = path.substringAfter('.', "")
        if (rest.isEmpty() || rest == path) return child
        return descend(child, rest)
    }

    fun setData(pluginId: String, path: String, value: Any?, session: Boolean): String? {
        val key = path.trim().trim('.')
        if (key.isEmpty()) return "bad_path"
        synchronized(lock) {
            dataOverrides[key] = value
            dataOwner[key] = pluginId
            if (session) sessionPaths.add(key) else sessionPaths.remove(key)
            if (!session && !persistLocked(pluginId)) return "disk"
            val listener = dataListeners[pluginId]
            listener?.invoke(key, value)
        }
        if (!session) applyData?.invoke(pluginId, key, value)
        tick.intValue++
        return null
    }

    fun rememberAppearance(pluginId: String, kind: String, raw: Map<String, Any?>, session: Boolean) {
        if (session) return
        synchronized(lock) {
            appearance["$pluginId|$kind"] = raw
            persistLocked(pluginId)
        }
    }

    fun forgetAppearance(pluginId: String, kind: String) {
        synchronized(lock) {
            appearance.remove("$pluginId|$kind")
            persistLocked(pluginId)
        }
    }

    fun dropMemory(pluginId: String) {
        synchronized(lock) {
            claims.keys.filter { claims[it]?.pluginId == pluginId }.forEach { claims.remove(it) }
            appearance.keys.filter { it.startsWith("$pluginId|") }.forEach { appearance.remove(it) }
        }
        PluginTextThemeBridge.clearIfOwner(pluginId)
        PluginCollectionPresent.clearIfOwner(pluginId)
        PluginLookPresent.clearIfOwner(pluginId)
        PluginStylePresent.clearIfOwner(pluginId)
        tick.intValue++
    }

    fun reapply(pluginId: String) {
        synchronized(lock) { reapplyLocked(pluginId) }
        tick.intValue++
    }

    private fun mutate(
        pluginId: String,
        surfaceId: String,
        direction: String?,
        session: Boolean,
        edit: (SurfaceClaim) -> SurfaceClaim,
    ): String? {
        if (surfaceId.isBlank()) return "bad_surface"
        val dir = direction?.trim()?.takeIf { it == "portrait" || it == "landscape" }
        synchronized(lock) {
            val key = "$pluginId|$surfaceId"
            val current = claims[key] ?: SurfaceClaim(pluginId, surfaceId, dir, session = session)
            claims[key] = edit(current.copy(direction = dir, session = session))
            if (!session && !persistLocked(pluginId)) return "disk"
        }
        tick.intValue++
        return null
    }

    private fun orderedClaims(): List<SurfaceClaim> {
        val rank = order.withIndex().associate { it.value to it.index }
        return claims.values.sortedBy { rank[it.pluginId] ?: Int.MAX_VALUE }
    }

    private fun directionOk(direction: String?, landscape: Boolean): Boolean {
        if (direction == null) return true
        return if (landscape) direction == "landscape" else direction == "portrait"
    }

    private fun reapplyLocked(pluginId: String) {
        val file = replayFile(pluginId) ?: return
        if (!file.isFile) return
        val text = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return
        val root = PluginJson.parseObject(text) ?: return
        val surfaces = root["surfaces"] as? List<*> ?: emptyList<Any>()
        surfaces.forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val claim = claimFrom(pluginId, map) ?: return@forEach
            claims["$pluginId|${claim.surfaceId}"] = claim
        }
        val data = root["data"] as? Map<*, *> ?: emptyMap<String, Any?>()
        data.forEach { (k, v) ->
            val path = k as? String ?: return@forEach
            dataOverrides[path] = v
            dataOwner[path] = pluginId
            applyData?.invoke(pluginId, path, v)
        }
        val look = root["appearance"] as? Map<*, *> ?: emptyMap<String, Any?>()
        look.forEach { (k, v) ->
            val kind = k as? String ?: return@forEach
            val raw = v as? Map<*, *> ?: return@forEach
            val typed = raw.entries.associate { (ek, ev) -> ek.toString() to ev }
            appearance["$pluginId|$kind"] = typed
            applyAppearance(pluginId, kind, typed)
        }
    }

    private fun applyAppearance(pluginId: String, kind: String, raw: Map<String, Any?>) {
        when (kind) {
            "theme" -> PluginTextThemeBridge.set(pluginId, raw["value"] ?: raw)
            "look" -> {
                val region = raw["region"] as? String ?: return
                val root = installedRoot ?: return
                val patch = PluginLookParams.parse(
                    region,
                    raw["value"],
                    File(root, pluginId),
                ) ?: return
                PluginLookPresent.set(pluginId, region, patch)
            }
            "style" -> {
                val surface = raw["surface"] as? String ?: return
                PluginStylePresent.set(pluginId, surface, raw["value"])
            }
        }
    }

    private fun persistLocked(pluginId: String): Boolean {
        val dir = storeDir ?: return true
        dir.mkdirs()
        val surfaces = claims.values.filter { it.pluginId == pluginId && !it.session }.map { claimToMap(it) }
        val data = LinkedHashMap<String, Any?>()
        dataOverrides.forEach { (path, value) ->
            if (dataOwner[path] == pluginId && path !in sessionPaths) data[path] = value
        }
        val appearanceOut = LinkedHashMap<String, Any?>()
        appearance.forEach { (k, v) ->
            if (k.startsWith("$pluginId|")) appearanceOut[k.substringAfter('|')] = v
        }
        val root = mapOf(
            "surfaces" to surfaces,
            "data" to data,
            "appearance" to appearanceOut,
        )
        val file = File(dir, "$pluginId.replay.json")
        val staging = File(dir, "$pluginId.replay.json.tmp")
        return try {
            staging.writeText(PluginJson.stringify(root), StandardCharsets.UTF_8)
            if (file.exists() && !file.delete()) {
                staging.delete()
                return false
            }
            if (!staging.renameTo(file)) {
                staging.copyTo(file, overwrite = true)
                staging.delete()
            }
            true
        } catch (_: Exception) {
            runCatching { staging.delete() }
            false
        }
    }

    private fun replayFile(pluginId: String): File? {
        val dir = storeDir ?: return null
        return File(dir, "$pluginId.replay.json")
    }

    private fun claimToMap(claim: SurfaceClaim): Map<String, Any?> = mapOf(
        "surface" to claim.surfaceId,
        "direction" to claim.direction,
        "hidden" to claim.hidden,
        "disabled" to claim.disabled,
        "replace" to claim.replace?.let { bodyToMap(it) },
        "overlay" to claim.overlay?.let { bodyToMap(it) },
        "inject" to claim.inject,
        "intercept" to claim.intercept,
    )

    private fun bodyToMap(body: SurfaceBody): Map<String, Any?> = mapOf(
        "kind" to body.kind,
        "node" to body.node,
        "path" to body.path,
    )

    private fun claimFrom(pluginId: String, map: Map<*, *>): SurfaceClaim? {
        val surface = map["surface"] as? String ?: return null
        return SurfaceClaim(
            pluginId = pluginId,
            surfaceId = surface,
            direction = map["direction"] as? String,
            hidden = map["hidden"] == true,
            disabled = map["disabled"] == true,
            replace = bodyFrom(pluginId, map["replace"]),
            overlay = bodyFrom(pluginId, map["overlay"]),
            inject = map["inject"],
            intercept = map["intercept"] as? String,
            session = false,
        )
    }

    private fun bodyFrom(pluginId: String, raw: Any?): SurfaceBody? {
        val map = raw as? Map<*, *> ?: return null
        val kind = map["kind"] as? String ?: return null
        val node = map["node"] as? Map<*, *>
        val typed = node?.entries?.associate { (k, v) -> k.toString() to v }
        return SurfaceBody(
            pluginId = pluginId,
            kind = kind,
            node = typed,
            path = map["path"] as? String,
        )
    }

    fun parseBody(pluginId: String, raw: Any?): SurfaceBody? {
        val map = raw as? Map<*, *> ?: return null
        val kind = (map["kind"] as? String)?.trim()?.lowercase() ?: return null
        return when (kind) {
            "webview" -> {
                val path = (map["path"] as? String)?.trim().orEmpty()
                if (path.isEmpty() || path.contains("..")) return null
                SurfaceBody(pluginId, "webview", path = path)
            }
            "json" -> {
                val node = map["node"] as? Map<*, *> ?: map["root"] as? Map<*, *> ?: return null
                val typed = node.entries.associate { (k, v) -> k.toString() to v }
                SurfaceBody(pluginId, "json", node = typed)
            }
            else -> null
        }
    }

    private fun builtin(path: String): Any? = when {
        path == "playback" || path.startsWith("playback.") -> {
            val root = playbackMap()
            if (path == "playback") root else descend(root, path.removePrefix("playback."))
        }
        path == "queue" || path.startsWith("queue.") -> {
            val root = queueMap()
            if (path == "queue") root else descend(root, path.removePrefix("queue."))
        }
        path == "lyric.original" -> playback.lyricOriginal
        path == "lyric.translated" -> playback.lyricTranslated
        path == "lyric.word" -> playback.lyricWord
        path == "lyric.wordTranslated" -> playback.lyricWordTranslated
        path == "lyric" || path.startsWith("lyric.") -> {
            val root = lyricMap()
            if (path == "lyric") root else descend(root, path.removePrefix("lyric."))
        }
        path.startsWith("surface.") -> surfaceField(path)
        else -> null
    }

    private fun queueSource(): Map<String, Any?> = mapOf(
        "id" to playback.sourcePlaylistId,
        "title" to playback.sourcePlaylistTitle,
        "fm" to playback.fmActive,
        "intelligence" to playback.intelligenceActive,
    )

    private fun surfaceField(path: String): Any? {
        val rest = path.removePrefix("surface.")
        val dot = rest.lastIndexOf('.')
        if (dot <= 0 || dot >= rest.lastIndex) return null
        val id = rest.substring(0, dot)
        val field = rest.substring(dot + 1)
        if (field == "event") return synchronized(lock) { surfaceEvents[id] }
        val landscape = getData("session.orientation") == "landscape"
        val queried = query(id, landscape)
        return if (field in queried) queried[field] else null
    }

    private fun dataPathFor(id: String, landscape: Boolean = false): String = when {
        id == "sheet/player.queue" || id == "row/queue-track" -> "queue.tracks"
        id.endsWith(".lyrics") || id == "window/lyric-overlay" ||
            id == "component/portrait.classic.preview-lyrics" -> "lyric.original"
        id == "component/home.banner" || id == "row/home-banner" ||
            id == "component/home.playlists" || id == "row/home-playlist" ||
            id == "component/home.daily" || id == "component/home.new-songs" ||
            id == "component/home.mvs" || id == "component/home.daily-playlists" -> "library.homeFeed"
        id == "row/playlist" || id == "component/playlist.header" ||
            id == "component/library.collected-playlists" ||
            id == "component/library.created" || id == "component/library.liked" -> "library.playlist"
        id == "row/album" || id == "component/album.header" ||
            id == "component/library.collected-albums" -> "library.album"
        id == "row/artist" || id == "component/artist.header" ||
            id.startsWith("component/artist.") || id.startsWith("row/artist-") -> "library.artist"
        id.startsWith("component/album.") -> "library.album"
        id.startsWith("component/playlist.") -> "library.playlist"
        id == "row/comment" || id.startsWith("component/row.comment") ||
            id == "sheet/player.comments" || id.startsWith("component/comments") -> "library.comment"
        id == "route/cloud-disk" || id == "route/cloud-disk-search" -> "library.cloud"
        id.startsWith("row/search") || id.startsWith("component/search") -> "library.search"
        id.startsWith("settings/row/") -> "settings.${id.removePrefix("settings/row/")}"
        id.startsWith("settings/page/") -> "settings.${id.removePrefix("settings/page/")}"
        id.startsWith("chrome/app-mode") -> "session.appMode"
        id == "route/home" || id == "route/features" || id == "route/profile" -> "session.destination"
        id.startsWith("route/") -> "session.route"
        id.startsWith("component/player.settings") || id == "sheet/player.settings" -> "appearance.player.focus"
        id.startsWith("component/player.title.name") -> "appearance.player.focus.titleNameStyle"
        id.startsWith("component/player.title.source") -> "appearance.player.focus.titleSourceStyle"
        id.startsWith("component/player.title.artist") -> "appearance.player.focus.titleArtistStyle"
        id == "sheet/player.title-style" || id.startsWith("component/player.title") ->
            "appearance.player.focus"
        id.startsWith("component/player.lyric.playing") -> lyricPrefsRoot(landscape) + ".lyricPlayingStyle"
        id.startsWith("component/player.lyric.played-count") -> lyricPrefsRoot(landscape) + ".lyricPlayedCount"
        id.startsWith("component/player.lyric.played") -> lyricPrefsRoot(landscape) + ".lyricPlayedStyle"
        id.startsWith("component/player.lyric.unplayed") -> lyricPrefsRoot(landscape) + ".lyricUnplayedStyle"
        id.startsWith("component/player.lyric.upcoming") -> lyricPrefsRoot(landscape) + ".lyricUpcomingCount"
        id.startsWith("component/player.lyric.spacing") -> lyricPrefsRoot(landscape) + ".lyricLineSpacingDp"
        id == "sheet/player.lyric-style" || id.startsWith("component/player.lyric") ->
            lyricPrefsRoot(landscape)
        id == "sheet/player.background" || id.startsWith("component/player.background") ->
            lyricPrefsRoot(landscape) + ".backgroundPresets"
        id == "row/poster-lyric" || id.startsWith("row/poster-lyric/") -> "lyric.original"
        id == "sheet/player.poster" || id.startsWith("component/player.poster") -> "playback"
        id == "sheet/player.fm-mode" || id.startsWith("component/player.fm-mode") -> "playback.fmMode"
        id == "sheet/player.wiki" || id.startsWith("component/player.wiki") ||
            id.startsWith("row/wiki-") -> "library.wiki"
        id == "sheet/player.score" || id.startsWith("component/player.score") ||
            id.startsWith("row/score-track") -> "queue.tracks"
        id == "sheet/player.vinyl-pick" || id.startsWith("component/player.vinyl-pick") ||
            id.startsWith("row/vinyl-pick") -> "queue.tracks"
        id.startsWith("component/home.loft") || id == "route/home-loft" || id == "row/loft-message" -> "loft.messages"
        id.startsWith("component/podcast.") || id.startsWith("component/mv.") -> "playback"
        id.startsWith("stage/") || id.startsWith("component/player.transport") ||
            id.startsWith("chrome/mini") || id.startsWith("component/mini") ||
            id == "chrome/island" || id == "component/island.toggle" ||
            id == "chrome/notification" -> "playback"
        else -> id
    }

    private fun lyricPrefsRoot(landscape: Boolean): String =
        if (landscape) "appearance.player.focus" else "appearance.player.portrait"

    private fun playbackMap(): Map<String, Any?> = playback.stateMap() + mapOf(
        "track" to playback.trackArg(),
        "positionMs" to playback.positionMs,
        "durationMs" to playback.durationMs,
        "liked" to playback.liked,
        "mode" to playback.mode,
        "buffering" to playback.buffering,
        "error" to playback.error,
        "fm" to playback.fmActive,
        "intelligence" to playback.intelligenceActive,
        "queueIndex" to playback.queueIndex,
        "queueLength" to playback.queueLength,
        "volume" to playback.volume.toDouble(),
        "rate" to playback.rate.toDouble(),
        "quality" to playback.quality,
        "sleep" to mapOf(
            "active" to playback.sleepActive,
            "remainingMs" to playback.sleepRemainingMs,
            "waitForTrackEnd" to playback.sleepWaitForTrackEnd,
            "pendingStopAfterTrack" to playback.sleepPendingStopAfterTrack,
        ),
    )

    private fun queueMap(): Map<String, Any?> = mapOf(
        "tracks" to playback.queueTracks.map { it.toQueueMap() },
        "index" to playback.queueIndex,
        "length" to playback.queueLength,
        "source" to queueSource(),
        "truncated" to false,
    )

    private fun lyricMap(): Map<String, Any?> = playback.lyricEventMap()

    fun erase(pluginId: String) {
        dropMemory(pluginId)
        val file = replayFile(pluginId) ?: return
        file.delete()
    }
}
