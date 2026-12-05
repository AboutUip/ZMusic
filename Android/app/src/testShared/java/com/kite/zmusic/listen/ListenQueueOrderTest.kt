package com.kite.zmusic.listen

import com.kite.zmusic.data.TrackRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenQueueOrderTest {
    @Test
    fun sharedOrderKeepsCurrentSongAndPrefersLocalRows() {
        val local = listOf(row(1, "A"), row(2, "B-local"), row(3, "C"))
        val shared = listOf(row(3, "C-remote"), row(1, "A-remote"), row(3, "dup"))
        val merged = mergeSharedListenQueue(local, shared, currentId = 2)
        assertEquals(listOf(3L, 1L, 2L), merged.map { it.id })
        assertEquals("C", merged[0].name)
        assertEquals("A", merged[1].name)
        assertEquals("B-local", merged[2].name)
    }

    @Test
    fun incomingTrackStaysAtItsSharedSlot() {
        val ids = listOf(1L, 2L, 3L, 4L)
        assertEquals(3, listenSharedTrackIndex(ids, 4L))
        assertEquals(0, listenSharedTrackIndex(ids, 1L))
        assertEquals(-1, listenSharedTrackIndex(ids, 9L))
    }

    @Test
    fun postDropsDuplicatesAndCaps() {
        val tracks = (1..5).map { row(it.toLong(), "t$it") } + row(2, "again")
        val posted = listenQueueTracksForPost(tracks, cap = 3)
        assertEquals(listOf(1L, 2L, 3L), posted.map { it.id })
        val json = listenQueueOpJson(listOf(row(8, "夜曲")))
        assertEquals("queue", json?.getString("kind"))
        assertEquals(8L, json?.getJSONArray("tracks")?.getJSONObject(0)?.getLong("id"))
        assertNull(listenQueueOpJson(emptyList()))
    }

    @Test
    fun cloudFlagTravelsWithTheQueueItemAndDoesNotPaintAPublicPlay() {
        val cloud = row(8, "夜曲").copy(fromCloudDisk = true)
        val publicSame = row(8, "夜曲")
        val posted = listenQueueOpJson(listOf(cloud, publicSame.copy(id = 9)))
        val tracks = posted!!.getJSONArray("tracks")
        assertTrue(tracks.getJSONObject(0).optBoolean("cloud_disk"))
        assertFalse(tracks.getJSONObject(1).has("cloud_disk"))

        val snap = ListenTogetherClient.parseSnapshot(
            """
            {"ok":true,"id":"r1","clock":{"track_id":8,"cloud_disk":true,"playing":true},
             "queue":[
               {"id":8,"title":"夜曲","artists":"a","cover_url":"c","duration_ms":1000,"cloud_disk":true},
               {"id":9,"title":"公开","artists":"a","cover_url":"c","duration_ms":1000}
             ]}
            """.trimIndent(),
        )
        assertTrue(snap.clock.cloudDisk)
        assertEquals(true, snap.queue?.get(0)?.fromCloudDisk)
        assertEquals(false, snap.queue?.get(1)?.fromCloudDisk)

        val merged = mergeSharedListenQueue(
            local = listOf(publicSame),
            shared = listOf(cloud, row(9, "公开")),
            currentId = 8,
        )
        assertFalse(merged.first { it.id == 8L }.fromCloudDisk)
        val onlyShared = mergeSharedListenQueue(emptyList(), listOf(cloud), currentId = 0L)
        assertTrue(onlyShared.single().fromCloudDisk)
        val localCloud = mergeSharedListenQueue(
            local = listOf(cloud),
            shared = listOf(publicSame),
            currentId = 8,
        )
        assertTrue(localCloud.single().fromCloudDisk)
    }

    private fun row(id: Long, name: String) = TrackRow(
        id = id,
        name = name,
        artists = "artist",
        album = null,
        durationMs = 1_000L,
        coverUrl = "cover-$id",
    )
}
