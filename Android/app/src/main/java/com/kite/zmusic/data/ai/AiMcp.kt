package com.kite.zmusic.data.ai

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * MCP 总控。注入模型的只有发现和调用这几件基础工具。
 * 知识库和其他能力登记在这里，用 mcp_call 按名执行。登记数量不设上限。
 */
class AiMcpRegistry {
    private val tools = ConcurrentHashMap<String, AiMcpTool>()

    fun register(tool: AiMcpTool) {
        tools[tool.name] = tool
    }

    fun list(pattern: String?, offset: Int, limit: Int): String {
        val regex = pattern?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { Regex(raw) }.getOrNull()
        }
        if (!pattern.isNullOrBlank() && regex == null) return "正则无法编译"
        val matched = tools.values
            .sortedBy { it.name }
            .filter { regex == null || regex.containsMatchIn(it.name) || regex.containsMatchIn(it.summary) }
        return pageTools(matched, offset, limit)
    }

    fun search(query: String, limit: Int): String {
        val needle = query.trim()
        if (needle.isEmpty()) return "关键词为空"
        val matched = tools.values
            .sortedBy { it.name }
            .filter { tool ->
                tool.name.contains(needle, ignoreCase = true) ||
                    tool.summary.contains(needle, ignoreCase = true) ||
                    tool.description.contains(needle, ignoreCase = true)
            }
        if (matched.isEmpty()) return "没有匹配的 MCP"
        return pageTools(matched, 0, limit)
    }

    fun schema(name: String): String {
        val tool = tools[name.trim()] ?: return "没有这个 MCP"
        return buildString {
            append(tool.name)
            append('\n')
            append(tool.description)
            append("\n参数：\n")
            append(tool.parameters.toString())
        }
    }

    suspend fun call(name: String, arguments: String): String {
        val toolName = name.trim()
        if (toolName == CALL) {
            val root = runCatching { JSONObject(arguments.ifBlank { "{}" }) }.getOrElse {
                return "参数不是 JSON 对象"
            }
            val innerName = root.optString("name").trim()
            if (innerName.isBlank()) return "没有这个 MCP"
            if (innerName == CALL) return "不能通过 mcp_call 再调用 mcp_call"
            val payload = mcpArgumentsObject(root) ?: return "参数不是 JSON 对象"
            return call(innerName, payload)
        }
        val tool = tools[toolName] ?: return "没有这个 MCP"
        val args = runCatching { JSONObject(arguments.ifBlank { "{}" }) }.getOrElse {
            return "参数不是 JSON 对象"
        }
        return try {
            tool.call(args).cap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error.message?.lineSequence()?.firstOrNull().orEmpty().ifBlank { "调用失败" }.take(500)
        }
    }

    /** 按功能名或关键词返回统一的 Markdown 调用文档，里面带一条可照抄的 mcp_call 示例。 */
    fun doc(query: String): String {
        val needle = query.trim()
        if (needle.isEmpty()) return "名称是空的"
        val exact = tools[needle]
        val matched = if (exact != null) {
            listOf(exact)
        } else {
            tools.values.sortedBy { it.name }.filter { tool ->
                tool.name.contains(needle, ignoreCase = true) ||
                    tool.summary.contains(needle, ignoreCase = true) ||
                    tool.description.contains(needle, ignoreCase = true)
            }
        }
        if (matched.isEmpty()) return "没有匹配的 MCP"
        val shown = matched.take(DOC_LIMIT)
        val head = if (matched.size == 1) "" else "匹配到 ${matched.size} 个。\n\n"
        val body = shown.joinToString("\n\n---\n\n") { mcpCallDoc(it) }
        val more = if (matched.size > shown.size) {
            "\n\n还有 ${matched.size - shown.size} 个，把 name 写得更具体。"
        } else {
            ""
        }
        return head + body + more
    }

    companion object {
        const val LIST = "mcp_list"
        const val SEARCH = "mcp_search"
        const val DOC = "mcp_doc"
        const val SCHEMA = "mcp_schema"
        const val CALL = "mcp_call"
        private const val DOC_LIMIT = 3

        fun baseSpecs(): List<AiMcpExposed> = listOf(
            exposed(
                LIST,
                "列出已登记的 MCP。可按正则过滤名称或简介，并用 offset、limit 翻页。",
                obj(
                    "pattern" to str("可选，匹配名称或简介的正则"),
                    "offset" to num("从第几条开始，默认 0"),
                    "limit" to num("最多返回几条，默认 50，最大 200"),
                ),
            ),
            exposed(
                SEARCH,
                "在全部已登记 MCP 的名称、简介和说明里搜关键词。",
                obj("query" to str("关键词"), "limit" to num("最多返回几条，默认 30")),
            ),
            exposed(
                DOC,
                "按功能名或关键词读取一份 Markdown 调用文档。文档里有参数表和一条 mcp_call 示例，调用时照这份示例，不要自造字段名。",
                obj("name" to str("功能名或关键词，例如 song.search、放歌")),
            ),
            exposed(
                SCHEMA,
                "读取某一个 MCP 的完整说明和参数。",
                obj("name" to str("MCP 名称")),
            ),
            exposed(
                CALL,
                "按名称调用一个已登记的 MCP。arguments 是 JSON 对象。",
                obj(
                    "name" to str("要调用的 MCP 名称"),
                    "arguments" to JSONObject()
                        .put("type", "object")
                        .put("description", "这个 MCP 的参数，字段由该 MCP 自己决定")
                        .put("additionalProperties", true),
                ),
            ),
        )
    }
}

data class AiMcpTool(
    val name: String,
    val summary: String,
    val description: String,
    val parameters: JSONObject,
    /** 调用示例。不填就按参数表里的示例拼一条。 */
    val example: JSONObject? = null,
    val call: suspend (JSONObject) -> String,
)

data class AiMcpExposed(
    val name: String,
    val description: String,
    val parameters: JSONObject,
)

fun installMetaMcp(registry: AiMcpRegistry) {
    registry.register(
        AiMcpTool(
            name = AiMcpRegistry.LIST,
            summary = "列出 MCP",
            description = "列出已登记的 MCP，可按正则过滤并翻页。",
            parameters = obj(
                "pattern" to str("可选正则"),
                "offset" to num("偏移"),
                "limit" to num("条数"),
            ),
        ) { args ->
            registry.list(
                pattern = args.optString("pattern").takeIf { it.isNotBlank() },
                offset = args.optInt("offset", 0),
                limit = args.optInt("limit", 50),
            )
        },
    )
    registry.register(
        AiMcpTool(
            name = AiMcpRegistry.SEARCH,
            summary = "搜索 MCP",
            description = "在名称、简介和说明里搜索 MCP。",
            parameters = obj("query" to str("关键词")),
        ) { args ->
            registry.search(args.optString("query"), args.optInt("limit", 30))
        },
    )
    registry.register(
        AiMcpTool(
            name = AiMcpRegistry.SCHEMA,
            summary = "查看 MCP 参数",
            description = "读取一个 MCP 的说明和参数。",
            parameters = obj("name" to str("名称")),
        ) { args ->
            registry.schema(args.optString("name"))
        },
    )
    registry.register(
        AiMcpTool(
            name = AiMcpRegistry.DOC,
            summary = "MCP 调用文档",
            description = "按功能名或关键词返回 Markdown。里面有参数表和一条 mcp_call 示例。",
            parameters = obj("name" to str("功能名或关键词")),
        ) { args ->
            registry.doc(args.optString("name").ifBlank { args.optString("query") })
        },
    )
}

fun installKnowledgeMcp(registry: AiMcpRegistry, docs: () -> List<KbDoc>) {
    registry.register(kbTool("kb_list", "列出全部知识库文档", "返回知识库里全部文档的相对路径。") {
        kbList(docs())
    })
    registry.register(
        kbTool(
            "kb_list_match",
            "按正则列出知识库文件名",
            "用正则匹配文档路径，返回命中的文件名。",
            "pattern" to str("正则"),
        ) { args ->
            kbListMatch(docs(), args.optString("pattern"))
        },
    )
    registry.register(
        kbTool(
            "kb_grep",
            "在指定文档里按正则查找",
            "在一篇知识库文档里按正则匹配，返回行号和该行内容。",
            "path" to str("文档相对路径"),
            "pattern" to str("正则"),
        ) { args ->
            kbGrep(docs(), args.optString("path"), args.optString("pattern"))
        },
    )
    registry.register(
        kbTool(
            "kb_read",
            "按行读取知识库文档",
            "读取一篇文档。不传 start 和 end 则尽量读全文；传入则按 1 起算的行号区间读取。",
            "path" to str("文档相对路径"),
            "start" to num("起始行，含"),
            "end" to num("结束行，含"),
        ) { args ->
            kbRead(
                docs(),
                args.optString("path"),
                args.optIntOrNull("start"),
                args.optIntOrNull("end"),
            )
        },
    )
    registry.register(
        kbTool(
            "kb_size",
            "查看知识库文档大小",
            "给出一篇文档的字节数。不传 path 则列出全部文档的字节数。",
            "path" to str("可选，文档相对路径"),
        ) { args ->
            kbSize(docs(), args.optString("path").takeIf { it.isNotBlank() })
        },
    )
    registry.register(
        kbTool(
            "kb_search",
            "在全部知识库文档里搜关键词",
            "在所有文档里做不区分大小写的关键词搜索，返回路径、行号和该行。",
            "keyword" to str("关键词"),
        ) { args ->
            kbSearch(docs(), args.optString("keyword"))
        },
    )
}

private fun kbTool(
    name: String,
    summary: String,
    description: String,
    vararg fields: Pair<String, JSONObject>,
    call: suspend (JSONObject) -> String,
): AiMcpTool = AiMcpTool(name, summary, description, obj(*fields), call = call)

private fun pageTools(tools: List<AiMcpTool>, offset: Int, limit: Int): String {
    if (tools.isEmpty()) return "没有 MCP"
    val from = offset.coerceAtLeast(0)
    val size = limit.coerceIn(1, 200)
    val slice = tools.drop(from).take(size)
    if (slice.isEmpty()) return "这一页没有 MCP"
    val body = slice.joinToString("\n") { "${it.name}\t${it.summary}" }
    val more = if (from + slice.size < tools.size) "\n…共 ${tools.size} 个，下一页 offset=${from + slice.size}" else ""
    return body + more
}

private fun exposed(name: String, description: String, parameters: JSONObject) =
    AiMcpExposed(name, description, parameters)

private fun obj(vararg fields: Pair<String, JSONObject>): JSONObject {
    val properties = JSONObject()
    fields.forEach { (key, schema) -> properties.put(key, schema) }
    return JSONObject().put("type", "object").put("properties", properties)
}

private fun str(description: String) =
    JSONObject().put("type", "string").put("description", description)

private fun num(description: String) =
    JSONObject().put("type", "integer").put("description", description)

private fun JSONObject.optIntOrNull(name: String): Int? =
    if (!has(name) || isNull(name)) null else optInt(name)

/** arguments 只接受 JSON 对象，或这个对象的 JSON 字符串。字段名以 mcp_doc 为准。 */
private fun mcpArgumentsObject(root: JSONObject): String? {
    if (!root.has("arguments") || root.isNull("arguments")) return "{}"
    return when (val raw = root.get("arguments")) {
        is JSONObject -> raw.toString()
        is String -> {
            val text = raw.trim().ifBlank { "{}" }
            if (runCatching { JSONObject(text) }.isFailure) null else text
        }
        else -> null
    }
}

private fun mcpCallDoc(tool: AiMcpTool): String {
    val properties = tool.parameters.optJSONObject("properties") ?: JSONObject()
    val keys = properties.keys().asSequence().toList()
    val table = if (keys.isEmpty()) {
        "无。"
    } else {
        buildString {
            append("| 字段 | 类型 | 说明 | 示例 |\n| --- | --- | --- | --- |\n")
            for (key in keys) {
                val schema = properties.optJSONObject(key) ?: JSONObject()
                val type = schema.optString("type").ifBlank { "string" }
                val desc = schema.optString("description").replace("|", "\\|").replace("\n", " ")
                append("| ")
                append(key)
                append(" | ")
                append(type)
                append(" | ")
                append(desc)
                append(" | ")
                append(exampleLiteral(exampleValue(key, schema)))
                append(" |\n")
            }
        }.trimEnd()
    }
    val arguments = tool.example ?: JSONObject().apply {
        for (key in keys) {
            val schema = properties.optJSONObject(key) ?: continue
            put(key, exampleValue(key, schema))
        }
    }
    val call = JSONObject().put("name", tool.name).put("arguments", arguments)
    return buildString {
        append("# ").append(tool.name).append("\n\n")
        if (tool.summary.isNotBlank()) append(tool.summary).append("\n\n")
        val body = tool.description.trim()
        if (body.isNotEmpty()) append(body).append("\n\n")
        append("## 参数\n\n").append(table).append("\n\n")
        append("## 调用\n\n")
        append("用 mcp_call。arguments 是 JSON 对象，字段只用上表里的名字。\n\n")
        append("```json\n")
        append(call.toString(2))
        append("\n```")
    }
}

private fun exampleValue(key: String, schema: JSONObject): Any {
    if (schema.has("example") && !schema.isNull("example")) return schema.get("example")
    return when (schema.optString("type")) {
        "integer", "number" -> when (key) {
            "id", "playlistId" -> 186016
            "page" -> 1
            "size", "limit" -> 5
            "ms" -> 30_000
            else -> 0
        }
        "boolean" -> true
        "object" -> JSONObject()
        "array" -> JSONArray()
        else -> when (key) {
            "query", "keywords" -> "晴天"
            "text" -> "在听"
            "message" -> "到副歌了"
            "title" -> "小萱"
            "op" -> "remove"
            "path" -> "controls/play-next.md"
            "pattern" -> "song"
            "name" -> "song.search"
            else -> "示例"
        }
    }
}

private fun exampleLiteral(value: Any): String = when (value) {
    is JSONObject, is JSONArray -> value.toString()
    else -> value.toString()
}.replace("|", "\\|")

private fun String.cap(): String = if (length <= 16_000) this else take(16_000) + "\n…已截断"

fun installAppMcp(
    registry: AiMcpRegistry,
    read: (String) -> String,
    write: (String, Any?) -> String,
    act: (String, Map<String, Any?>) -> String,
) {
    registry.register(
        AiMcpTool(
            name = "app_get",
            summary = "读取用户当前的值",
            description = "按路径读取设置、外观、播放页、播放状态。例如 settings.landscape、appearance.theme、appearance.player.dream、playback.volume。",
            parameters = obj("path" to str("数据路径")),
        ) { args -> read(args.optString("path")) },
    )
    registry.register(
        AiMcpTool(
            name = "app_set",
            summary = "修改用户能改的值",
            description = "写入一条用户能在界面里改的值。路径以 settings、appearance、playback、session、queue 开头。value 可以是布尔、数字、字符串或对象。例如把横屏开关写成 true，或把梦境歌词字号写成 1.2。",
            parameters = obj(
                "path" to str("数据路径"),
                "value" to JSONObject().put("description", "新的值"),
            ),
        ) { args ->
            if (!args.has("value")) return@AiMcpTool "缺少 value"
            write(args.optString("path"), jsonKotlin(args.get("value")))
        },
    )
    registry.register(
        AiMcpTool(
            name = "app_do",
            summary = "执行用户能做的动作",
            description = "执行播放、队列、导航、喜欢、歌单、评论、关注、下载、分享、一起听、识曲这些动作。name 如 playback.toggle、queue.remove、nav.open、playlist.addTracks、comment.post。arguments 是这个动作的参数。",
            parameters = obj(
                "name" to str("动作名"),
                "arguments" to obj(),
            ),
        ) { args ->
            val name = args.optString("name")
            if (name.isBlank()) return@AiMcpTool "缺少动作名"
            val raw = jsonKotlin(if (args.has("arguments") && !args.isNull("arguments")) args.get("arguments") else JSONObject())
            val payload = when (raw) {
                is Map<*, *> -> raw.entries.associate { (key, item) -> key.toString() to item }
                else -> emptyMap()
            }
            act(name, payload)
        },
    )
}

private fun jsonKotlin(raw: Any?): Any? = when (raw) {
    null, JSONObject.NULL -> null
    is JSONObject -> raw.keys().asSequence().associateWith { key -> jsonKotlin(raw.get(key)) }
    is JSONArray -> List(raw.length()) { index -> jsonKotlin(raw.get(index)) }
    else -> raw
}
