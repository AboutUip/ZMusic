package com.kite.zmusic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMatchTest {
    @Test
    fun nestedSongResultBecomesTracks() {
        val json = JSONObject(
            """
            {
              "code": 200,
              "data": {
                "result": [
                  {
                    "startTime": 12500,
                    "song": {
                      "id": 2058263032,
                      "name": "模拟的歌",
                      "dt": 215000,
                      "ar": [{"id": 1, "name": "模拟歌手"}],
                      "al": {"name": "模拟专辑", "picUrl": "https://example.test/c.jpg"}
                    }
                  },
                  {
                    "song": {
                      "song": {
                        "id": 42,
                        "name": "第二首",
                        "artists": [{"id": 2, "name": "另一位"}],
                        "album": {"name": "另一张"}
                      }
                    }
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val tracks = parseAudioMatch(json)
        assertEquals(listOf(2058263032L, 42L), tracks.map { it.id })
        assertEquals("模拟的歌", tracks[0].name)
        assertEquals("模拟歌手", tracks[0].artists)
        assertEquals("模拟专辑", tracks[0].album)
        assertEquals("第二首", tracks[1].name)
        assertEquals("另一位", tracks[1].artists)
    }

    @Test
    fun duplicateIdsCollapse() {
        val song = """{"id":7,"name":"同一首","ar":[{"name":"甲"}]}"""
        val json = JSONObject(
            """{"data":{"result":[{"song":$song}],"data":{"result":[{"song":$song}]}}}""",
        )
        val tracks = parseAudioMatch(json)
        assertEquals(1, tracks.size)
        assertEquals(7L, tracks[0].id)
    }

    @Test
    fun emptyResultIsEmpty() {
        val tracks = parseAudioMatch(JSONObject("""{"code":200,"data":{"result":[]}}"""))
        assertTrue(tracks.isEmpty())
    }
}
