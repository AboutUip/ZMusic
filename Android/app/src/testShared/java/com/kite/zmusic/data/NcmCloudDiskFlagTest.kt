package com.kite.zmusic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NcmCloudDiskFlagTest {
    @Test
    fun cloudListMarksMatchedAndUnmatchedSongs() {
        val page = NcmCloudParse.page(
            JSONObject(
                """
                {"count":2,"data":[
                  {"songId":42,"songName":"Cloud","artist":"HUSH","album":"It's You","fileSize":9,
                   "simpleSong":{"id":42,"name":"Cloud","t":2,"dt":180000,"ar":[{"id":1,"name":"HUSH"}]}},
                  {"songId":7,"songName":"OnlyHere","artist":"A","fileSize":3,
                   "simpleSong":{"id":7,"name":"OnlyHere","t":0,"dt":1000}}
                ]}
                """.trimIndent(),
            ),
        )
        assertEquals(listOf(true, true), page.songs.map { it.track.fromCloudDisk })
        assertEquals(listOf(true, false), page.songs.map { it.matched })
        assertEquals(42L, page.songs[0].track.id)
    }

    @Test
    fun publicSongObjectIsNotACloudPlay() {
        val song = JSONObject("""{"id":42,"name":"Cloud","dt":180000,"ar":[{"name":"HUSH"}]}""")
        assertFalse(NcmLibraryParse.trackFromSongObject(song)!!.fromCloudDisk)
    }

    @Test
    fun cacheRoundTripKeepsTheCloudFlag() {
        val cloud = TrackRow(
            id = 42L,
            name = "Cloud",
            artists = "HUSH",
            album = "It's You",
            durationMs = 180_000L,
            fromCloudDisk = true,
        )
        val restored = NcmLibraryParse.trackFromCacheJson(NcmLibraryParse.trackToCacheJson(cloud))
        assertTrue(restored!!.fromCloudDisk)
        val publicRestored = NcmLibraryParse.trackFromCacheJson(
            NcmLibraryParse.trackToCacheJson(cloud.copy(fromCloudDisk = false)),
        )
        assertFalse(publicRestored!!.fromCloudDisk)
    }

    @Test
    fun coverRefreshDoesNotStripTheFlagAndACloudIncomingMarksTheRow() {
        val cloud = TrackRow(
            id = 42L,
            name = "Cloud",
            artists = "HUSH",
            album = null,
            durationMs = 180_000L,
            fromCloudDisk = true,
        )
        val publicRefresh = cloud.copy(fromCloudDisk = false, coverUrl = "https://cover")
        assertTrue(NcmLibraryParse.preferExistingCover(cloud, publicRefresh).fromCloudDisk)

        val public = cloud.copy(fromCloudDisk = false)
        assertTrue(NcmLibraryParse.preferExistingCover(public, cloud).fromCloudDisk)
        assertFalse(
            NcmLibraryParse.preferExistingCover(public, public.copy(name = "Cloud 2")).fromCloudDisk,
        )
    }
}
