package com.kite.zmusic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NcmPlaybackParseTest {
    @Test
    fun unblockedUrlReadsDataObject() {
        val json = JSONObject("""{"code":200,"data":{"url":"https://x.example/a.mp3","id":9}}""")
        assertEquals("https://x.example/a.mp3", NcmPlaybackParse.unblockedSongUrl(json, 9))
    }

    @Test
    fun unblockedUrlReadsDataArray() {
        val json = JSONObject("""{"code":200,"data":[{"id":9,"url":"https://x.example/b.mp3"}]}""")
        assertEquals("https://x.example/b.mp3", NcmPlaybackParse.unblockedSongUrl(json, 9))
    }

    @Test
    fun unblockedUrlEmptyWhenMissing() {
        val json = JSONObject("""{"code":200,"data":{"url":""}}""")
        assertNull(NcmPlaybackParse.unblockedSongUrl(json, 9))
    }

    // ---- songUrlDetail：区分「整曲」与「试听片段」----

    @Test
    fun detailTreatsMissingFreeTrialAsFullTrack() {
        val json = JSONObject("""{"code":200,"data":[{"id":9,"url":"https://x.example/a.mp3"}]}""")
        val detail = NcmPlaybackParse.songUrlDetail(json, 9)
        assertEquals("https://x.example/a.mp3", detail?.url)
        assertFalse("缺省 freeTrialInfo 应视为整曲", detail?.trialOnly ?: true)
    }

    @Test
    fun detailTreatsJsonNullFreeTrialAsFullTrack() {
        val json = JSONObject("""{"code":200,"data":[{"id":9,"url":"u","freeTrialInfo":null}]}""")
        assertFalse(NcmPlaybackParse.songUrlDetail(json, 9)?.trialOnly ?: true)
    }

    @Test
    fun detailDetectsTrialFragment() {
        val json = JSONObject(
            """{"code":200,"data":[{"id":9,"url":"u","freeTrialInfo":{"start":0,"end":30}}]}""",
        )
        assertTrue("对象形态的 freeTrialInfo 是试听片段", NcmPlaybackParse.songUrlDetail(json, 9)?.trialOnly ?: false)
    }

    @Test
    fun detailAcceptsStringNullFreeTrialAsFullTrack() {
        // 兼容 API 的 unblock 分支会把 freeTrialInfo 写成字符串 "null"，不能误判成试听
        val json = JSONObject("""{"code":200,"data":[{"id":9,"url":"u","freeTrialInfo":"null"}]}""")
        assertFalse(NcmPlaybackParse.songUrlDetail(json, 9)?.trialOnly ?: true)
    }

    @Test
    fun detailSkipsBlankUrl() {
        val json = JSONObject("""{"code":200,"data":[{"id":9,"url":""}]}""")
        assertNull(NcmPlaybackParse.songUrlDetail(json, 9))
    }

    @Test
    fun detailRejectsNon200() {
        val json = JSONObject("""{"code":301,"data":[{"id":9,"url":"u"}]}""")
        assertNull(NcmPlaybackParse.songUrlDetail(json, 9))
    }

    @Test
    fun detailRequiresMatchingId() {
        val json = JSONObject("""{"code":200,"data":[{"id":8,"url":"u"}]}""")
        assertNull(NcmPlaybackParse.songUrlDetail(json, 9))
    }
}
