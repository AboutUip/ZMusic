package com.kite.zmusic.listen

import com.kite.zmusic.data.TrackRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一起听不能切到从云盘点开的歌。公开入口的同一 id 仍要同步。
 */
class ListenTogetherCloudDiskTest {
    @Test
    fun rejectsOnlyACloudSwitch() {
        val publicA = track(1, cloud = false)
        val cloudB = track(2, cloud = true)
        val cloudSame = track(1, cloud = true)
        assertFalse(listenCloudSwitchRejected(false, publicA, cloudB))
        assertFalse(listenCloudSwitchRejected(true, publicA, track(2, cloud = false)))
        assertTrue(listenCloudSwitchRejected(true, publicA, cloudB))
        assertTrue(listenCloudSwitchRejected(true, null, cloudB))
        // 同一 id，但是从云盘点开的，仍然拒绝。
        assertTrue(listenCloudSwitchRejected(true, publicA, cloudSame))
        // 已经在播这首云盘歌，不算切歌。
        assertFalse(listenCloudSwitchRejected(true, cloudSame, cloudSame))
    }

    @Test
    fun remoteCloudClockIsIgnoredUntilItMatchesTheLocalSong() {
        val cloud = ListenPlaybackClock(trackId = 8, cloudDisk = true, playing = true)
        assertTrue(listenRemoteCloudTrackIgnored(cloud, localTrackId = 1))
        assertFalse(listenRemoteCloudTrackIgnored(cloud, localTrackId = 8))
        assertFalse(listenRemoteCloudTrackIgnored(cloud.copy(cloudDisk = false), localTrackId = 1))
        assertFalse(listenRemoteCloudTrackIgnored(cloud.copy(trackId = 0), localTrackId = 1))
    }

    @Test
    fun cloudPlaybackIsNotPostedAndALaterPublicSongStillIs() {
        val playingPublic = ListenLocalMemory(
            lastTrackId = 1L,
            lastPlayWhenReady = true,
            lastPosMs = 20_000L,
            lastPosAt = 0L,
            lastHasQueue = true,
        )
        val (onCloud, cloudEffect) = decide(
            playingPublic,
            now = 50L,
            snap = song(2, pos = 0, playing = true, cloud = true),
        )
        assertTrue(cloudEffect is ListenLocalEffect.Hold)
        assertEquals(2L, onCloud.lastTrackId)

        val (paused, pauseEffect) = decide(
            onCloud,
            now = 80L,
            snap = song(2, pos = 0, playing = false, cloud = true),
        )
        assertTrue(pauseEffect is ListenLocalEffect.Hold)
        assertEquals(2L, paused.lastTrackId)

        val (next, effect) = decide(
            paused,
            now = 120L,
            snap = song(3, pos = 0, playing = true, cloud = false),
        )
        val posted = effect as ListenLocalEffect.Post
        assertEquals("track", posted.op.kind)
        assertEquals(3L, posted.op.trackId)
        assertFalse(posted.op.cloudDisk)
        assertEquals(3L, next.lastTrackId)
    }

    @Test
    fun publicPlayOfTheSameIdStillSyncs() {
        val memory = ListenLocalMemory(
            lastTrackId = 1L,
            lastPlayWhenReady = true,
            lastPosMs = 10_000L,
            lastPosAt = 0L,
            lastHasQueue = true,
        )
        val (_, effect) = decide(
            memory,
            now = 40L,
            snap = song(8, pos = 0, playing = true, cloud = false),
        )
        val posted = effect as ListenLocalEffect.Post
        assertEquals(8L, posted.op.trackId)
        assertFalse(posted.op.cloudDisk)
    }

    @Test
    fun alreadyPlayingCloudSongDoesNotEnterTheRoom() {
        val idle = ListenLocalMemory()
        val (memory, effect) = decide(
            idle,
            now = 10L,
            snap = song(8, pos = 30_000L, playing = true, cloud = true),
        )
        assertTrue(effect is ListenLocalEffect.Hold)
        assertEquals(8L, memory.lastTrackId)
        val (_, later) = decide(
            memory,
            now = 400L,
            snap = song(8, pos = 31_000L, playing = false, cloud = true),
        )
        assertTrue(later is ListenLocalEffect.Hold)
    }

    private fun decide(
        memory: ListenLocalMemory,
        now: Long,
        snap: ListenLocalSnap,
    ) = decideLocalPlayback(
        inRoom = true,
        applyingRemote = false,
        nowElapsed = now,
        suppressUntil = 0L,
        hosting = true,
        memory = memory,
        snap = snap,
    )

    private fun song(id: Long, pos: Long, playing: Boolean, cloud: Boolean) = ListenLocalSnap(
        trackId = id,
        title = "t$id",
        artists = "a",
        coverUrl = "https://cover/$id",
        durationMs = 180_000L,
        positionMs = pos,
        playWhenReady = playing,
        hasQueue = true,
        fromCloudDisk = cloud,
    )

    private fun track(id: Long, cloud: Boolean) = TrackRow(
        id = id,
        name = "t$id",
        artists = "a",
        album = null,
        durationMs = 1_000L,
        fromCloudDisk = cloud,
    )
}
