package com.kite.zmusic.plugin

internal fun runUserCommand(
name: String,
args: Map<String, Any?>,
player: PluginPlayerController,
openNav: (PluginNavRequest) -> Boolean,
playback: () -> PluginPlaybackSnapshot,
): Boolean? {
    return when (name) {
    "playback.play" -> player.play()
    "playback.pause" -> player.pause()
    "playback.toggle" -> if (playback().playing) player.pause() else player.play()
    "playback.next" -> player.next()
    "playback.previous" -> player.prev()
    "playback.seek" -> {
        val ms = (args["ms"] as? Number)?.toLong() ?: return false
        player.seek(ms)
    }
    "playback.playAt" -> {
        val index = (args["index"] as? Number)?.toInt() ?: return false
        player.playAt(index)
    }
    "playback.cycleMode" -> player.cycleMode()
    "playback.setMode" -> player.setMode(args["mode"] as? String ?: return false)
    "playback.setVolume" -> player.setVolume((args["level"] as? Number)?.toFloat() ?: return false)
    "playback.setRate" -> player.setPlaybackRate((args["rate"] as? Number)?.toFloat() ?: return false)
    "playback.sleepCancel" -> player.sleepCancel()
    "playback.sleepStart" -> player.sleepStart(
        (args["minutes"] as? Number)?.toInt() ?: return false,
        args["waitForTrackEnd"] == true,
    )
    "playback.openPlayer" -> player.openPlayer()
    "playback.dismissPlayer" -> openNav(PluginNavRequest("back"))
    "queue.clear" -> player.clearQueue()
    "queue.remove" -> player.removeQueueAt((args["index"] as? Number)?.toInt() ?: return false)
    "queue.move" -> player.moveQueue(
        (args["from"] as? Number)?.toInt() ?: return false,
        (args["to"] as? Number)?.toInt() ?: return false,
    )
    "queue.insertNext" -> {
        val track = trackFrom(args) ?: return false
        player.insertQueueNext(track)
    }
    "nav.back" -> openNav(PluginNavRequest("back"))
    "nav.open" -> openNav(
        PluginNavRequest(
            name = args["name"] as? String ?: return false,
            id = (args["id"] as? Number)?.toLong() ?: 0L,
            title = args["title"] as? String ?: "",
        ),
    )
    "nav.selectDestination" -> openNav(
        PluginNavRequest("destination", title = args["name"] as? String ?: return false),
    )
    "nav.setAppMode" -> openNav(
        PluginNavRequest("appMode", title = args["mode"] as? String ?: return false),
    )
    "nav.openSettingsPage" -> openNav(
        PluginNavRequest("settingsPage", title = args["key"] as? String ?: return false),
    )
    "playback.setQuality" -> player.setQuality(
        args["level"] as? String ?: args["quality"] as? String ?: return false,
    )
    "playback.setOutputDevice" -> when {
        args["smart"] == true -> player.selectSmartOutput()
        else -> player.selectOutput((args["id"] as? Number)?.toInt() ?: return false)
    }
    "queue.replace" -> {
        val tracks = tracksFrom(args) ?: return false
        player.replaceQueue(tracks)
    }
    "queue.playTracks" -> {
        val tracks = tracksFrom(args) ?: return false
        val index = (args["index"] as? Number)?.toInt() ?: 0
        player.playTracks(tracks, index)
    }
    "radio.startIntelligence" -> {
        val song = (args["songId"] as? Number)?.toLong() ?: playback().trackId ?: return false
        val playlist = (args["playlistId"] as? Number)?.toLong() ?: 0L
        player.startIntelligence(song, playlist)
    }
    "radio.setFmMode" -> player.setFmMode(
        args["mode"] as? String ?: return false,
        args["submode"] as? String,
    )
    "account.logout" -> player.logout()
    "lyricOverlay.toggle" -> player.toggleLyricOverlay()
    "lyricOverlay.unlock" -> player.unlockLyricOverlay()
    "track.download" -> {
        val track = trackFrom(args) ?: playback().track?.let {
            com.kite.zmusic.data.TrackRow(
                id = it.id,
                name = it.name,
                artists = it.artists,
                album = it.album,
                durationMs = it.durationMs,
                coverUrl = it.coverUrl,
            )
        } ?: return false
        player.download(track, args["level"] as? String ?: args["quality"] as? String)
    }
    "track.saveToCloud" -> {
        val track = trackFrom(args) ?: return false
        player.saveToCloud(track)
    }
    "share.to" -> {
        val track = trackFrom(args) ?: playback().track?.let {
            com.kite.zmusic.data.TrackRow(
                id = it.id,
                name = it.name,
                artists = it.artists,
                album = it.album,
                durationMs = it.durationMs,
                coverUrl = it.coverUrl,
            )
        } ?: return false
        player.share(track, args["target"] as? String ?: return false)
    }
    "listen.invite" -> player.listenInvite()
    "listen.send" -> player.listenSend(args["text"] as? String ?: return false)
    "listen.leave" -> player.listenLeave()
    "recognize.startHum" -> player.recognize("hum")
    "recognize.startListen" -> player.recognize("listen")
    "recognize.stop" -> player.recognize("stop")
    "lyric.selectCopy" -> {
        PluginLyricSelect.request("copy")
        true
    }
    "lyric.selectClear" -> {
        PluginLyricSelect.request("clear")
        true
    }
    "lyric.selectDismiss" -> {
        PluginLyricSelect.request("dismiss")
        true
    }
    "loft.send" -> PluginHostData.loftSend(args["text"] as? String ?: return false)
    "loft.loadOlder" -> PluginHostData.loftLoadOlder()
    "loft.translate" -> PluginHostData.loftTranslate((args["id"] as? Number)?.toLong() ?: return false)
    "loft.hideTranslation" -> PluginHostData.loftHideTranslation((args["id"] as? Number)?.toLong() ?: return false)
    "loft.close" -> {
        PluginLoft.request("close")
        true
    }
    "comment.setSort" -> {
        val sort = args["sort"] as? String ?: args["mode"] as? String ?: return false
        PluginCommentSheet.request("sort", sort)
        true
    }
    "comment.loadMore" -> {
        PluginCommentSheet.request("more")
        true
    }
    "ai.model.enable" -> {
        val id = args["localId"] as? String ?: return false
        val enabled = args["enabled"] as? Boolean ?: true
        PluginHostData.setAiModelEnabled(id, enabled)
    }
    "ai.model.delete" -> {
        val id = args["localId"] as? String ?: return false
        PluginHostData.deleteAiModel(id)
    }
    "poster.cancel" -> {
        PluginPoster.request("cancel")
        true
    }
    "poster.back" -> {
        PluginPoster.request("back")
        true
    }
    "poster.next" -> {
        PluginPoster.request("next")
        true
    }
    "poster.continue" -> {
        PluginPoster.request("continue")
        true
    }
    "poster.tone" -> {
        PluginPoster.request("tone", args["tone"] as? String ?: args["value"] as? String ?: return false)
        true
    }
    "poster.showTime" -> {
        val on = args["enabled"] as? Boolean ?: return false
        PluginPoster.request("time", if (on) "true" else "false")
        true
    }
    "poster.signature" -> {
        PluginPoster.request("signature", args["text"] as? String ?: return false)
        true
    }
    "poster.view" -> {
        PluginPoster.request("view")
        true
    }
    "wiki.close" -> {
        PluginWiki.request(mapOf("name" to "close"))
        true
    }
    "wiki.openAlbum" -> {
        val id = (args["id"] as? Number)?.toLong() ?: return false
        PluginWiki.request(
            mapOf(
                "name" to "album",
                "id" to id,
                "title" to (args["title"] as? String).orEmpty(),
                "coverUrl" to args["coverUrl"],
            ),
        )
        true
    }
    "wiki.openPlaylist" -> {
        val id = (args["id"] as? Number)?.toLong() ?: return false
        PluginWiki.request(
            mapOf(
                "name" to "playlist",
                "id" to id,
                "title" to (args["title"] as? String).orEmpty(),
                "coverUrl" to args["coverUrl"],
            ),
        )
        true
    }
    "score.expand" -> {
        PluginScore.request(mapOf("name" to "expand"))
        true
    }
    "score.play" -> {
        val index = (args["index"] as? Number)?.toInt() ?: return false
        PluginScore.request(mapOf("name" to "play", "index" to index))
        true
    }
    "vinylPick.back" -> {
        PluginVinylPick.request(mapOf("name" to "back"))
        true
    }
    "vinylPick.confirm" -> {
        PluginVinylPick.request(mapOf("name" to "confirm"))
        true
    }
    "vinylPick.focus" -> {
        val index = (args["index"] as? Number)?.toInt() ?: return false
        PluginVinylPick.request(mapOf("name" to "focus", "index" to index))
        true
    }
    "score.move" -> {
        val from = (args["from"] as? Number)?.toInt() ?: return false
        val to = (args["to"] as? Number)?.toInt() ?: return false
        PluginScore.request(mapOf("name" to "move", "from" to from, "to" to to))
        true
    }
    "wiki.playSimilar" -> {
        val id = (args["id"] as? Number)?.toLong() ?: return false
        PluginWiki.request(mapOf("name" to "similar", "id" to id))
        true
    }
        else -> null
    }
}

private fun tracksFrom(args: Map<String, Any?>): List<com.kite.zmusic.data.TrackRow>? {
    val raw = args["tracks"] as? List<*> ?: return null
    val tracks = raw.mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        trackFrom(map.entries.associate { (k, v) -> k.toString() to v })
    }
    return tracks.takeIf { it.isNotEmpty() }
}

private fun trackFrom(args: Map<String, Any?>): com.kite.zmusic.data.TrackRow? {
    val id = (args["id"] as? Number)?.toLong() ?: return null
    val name = args["name"] as? String ?: return null
    return com.kite.zmusic.data.TrackRow(
        id = id,
        name = name,
        artists = args["artists"] as? String ?: "",
        album = args["album"] as? String,
        durationMs = (args["durationMs"] as? Number)?.toLong() ?: 0L,
        coverUrl = args["coverUrl"] as? String,
    )
}

internal fun rewriteUserCatalog(
    name: String,
    args: MutableMap<String, Any?>,
): Pair<String, Map<String, Any?>>? {
    val op = when (name) {
        "library.likeTrack" -> "song.like"
        "playlist.create" -> "playlist.create"
        "playlist.rename" -> "playlist.rename"
        "playlist.delete" -> "playlist.delete"
        "playlist.subscribe" -> "playlist.subscribe"
        "playlist.unsubscribe" -> {
            args["subscribe"] = false
            "playlist.subscribe"
        }
        "playlist.addTracks" -> "playlist.add"
        "playlist.removeTracks" -> "playlist.remove"
        "album.subscribe" -> "album.subscribe"
        "album.unsubscribe" -> {
            args["subscribe"] = false
            "album.subscribe"
        }
        "artist.follow" -> "artist.follow"
        "artist.unfollow" -> {
            args["follow"] = false
            "artist.follow"
        }
        "user.follow" -> "user.follow"
        "user.unfollow" -> {
            args["follow"] = false
            "user.follow"
        }
        "comment.post" -> "comment.post"
        "comment.reply" -> "comment.post"
        "comment.like" -> "comment.like"
        "comment.hug" -> "comment.hug"
        "radio.startFm" -> "fm.start"
        else -> if (name in PluginCatalogOps.ALL) name else null
    } ?: return null
    return op to args
}

