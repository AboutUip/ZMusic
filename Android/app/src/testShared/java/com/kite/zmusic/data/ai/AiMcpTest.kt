package com.kite.zmusic.data.ai

import com.kite.zmusic.plugin.PluginPlaybackSnapshot
import com.kite.zmusic.plugin.PluginPlayerController
import com.kite.zmusic.plugin.runUserCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMcpTest {
    private val docs = listOf(
        KbDoc("controls/play-next.md", "line-a\n添加到下一首播放\nline-c"),
        KbDoc("screens/screen-home.md", "首页搜索"),
    )

    @Test
    fun listsAndMatchesNames() {
        assertTrue(kbList(docs).contains("controls/play-next.md"))
        assertTrue(kbListMatch(docs, "play-next").contains("controls/play-next.md"))
        assertEquals("没有匹配的文件名", kbListMatch(docs, "missing"))
    }

    @Test
    fun grepReadSizeAndSearch() {
        val grep = kbGrep(docs, "controls/play-next.md", "下一首")
        assertTrue(grep.startsWith("2:"))
        val read = kbRead(docs, "controls/play-next.md", 2, 2)
        assertTrue(read.contains("添加到下一首播放"))
        assertTrue(kbSize(docs, "screens/screen-home.md").startsWith("screens/screen-home.md\t"))
        assertTrue(kbSearch(docs, "搜索").contains("screens/screen-home.md:1:"))
    }

    @Test
    fun registryFindsKnowledgeThroughCall() {
        val registry = AiMcpRegistry()
        installMetaMcp(registry)
        installKnowledgeMcp(registry) { docs }
        val listed = registry.call("mcp_list", """{"pattern":"kb_"}""")
        assertTrue(listed.contains("kb_search"))
        val found = registry.call("mcp_search", """{"query":"正则"}""")
        assertTrue(found.contains("kb_grep"))
        val read = registry.call(
            "mcp_call",
            """{"name":"kb_read","arguments":{"path":"controls/play-next.md","start":2,"end":2}}""",
        )
        assertTrue(read.contains("添加到下一首播放"))
    }

    @Test
    fun appSetAndDoRoundTripThroughRegistry() {
        val registry = AiMcpRegistry()
        var written = ""
        var acted = ""
        installAppMcp(
            registry,
            read = { path -> "值:$path" },
            write = { path, value ->
                written = "$path=$value"
                "已写入 $path"
            },
            act = { name, args ->
                acted = "$name:${args["ms"]}"
                "已执行 $name"
            },
        )
        val read = registry.call("app_get", """{"path":"settings.landscape"}""")
        assertEquals("值:settings.landscape", read)
        val write = registry.call("app_set", """{"path":"settings.landscape","value":true}""")
        assertEquals("已写入 settings.landscape", write)
        assertEquals("settings.landscape=true", written)
        val done = registry.call(
            "app_do",
            """{"name":"playback.seek","arguments":{"ms":1200}}""",
        )
        assertEquals("已执行 playback.seek", done)
        assertEquals("playback.seek:1200", acted)
    }

    @Test
    fun playbackToggleUsesThePlayer() {
        var played = false
        val player = object : PluginPlayerController by PluginPlayerController.Noop {
            override fun play(): Boolean {
                played = true
                return true
            }
        }
        val ok = runUserCommand(
            "playback.toggle",
            emptyMap(),
            player,
            { false },
            { PluginPlaybackSnapshot(playing = false) },
        )
        assertEquals(true, ok)
        assertTrue(played)
    }
}
