package com.kite.zmusic.data.ai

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

    fun call(name: String, arguments: String): String {
        val toolName = name.trim()
        if (toolName == CALL) {
            val root = runCatching { JSONObject(arguments.ifBlank { "{}" }) }.getOrElse {
                return "参数不是 JSON 对象"
            }
            val innerName = root.optString("name")
            if (innerName.isBlank()) return "没有这个 MCP"
            if (innerName == CALL) return "不能通过 mcp_call 再调用 mcp_call"
            val inner = root.opt("arguments")
            val payload = when (inner) {
                is JSONObject -> inner.toString()
                is String -> inner.ifBlank { "{}" }
                else -> "{}"
            }
            return call(innerName, payload)
        }
        val tool = tools[toolName] ?: return "没有这个 MCP"
        val args = runCatching { JSONObject(arguments.ifBlank { "{}" }) }.getOrElse {
            return "参数不是 JSON 对象"
        }
        return runCatching { tool.call(args).cap() }.getOrElse { error ->
            error.message?.lineSequence()?.firstOrNull().orEmpty().ifBlank { "调用失败" }.take(500)
        }
    }

    companion object {
        const val LIST = "mcp_list"
        const val SEARCH = "mcp_search"
        const val SCHEMA = "mcp_schema"
        const val CALL = "mcp_call"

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
                SCHEMA,
                "读取某一个 MCP 的完整说明和参数。",
                obj("name" to str("MCP 名称")),
            ),
            exposed(
                CALL,
                "按名称调用一个已登记的 MCP。arguments 是 JSON 对象。",
                obj(
                    "name" to str("要调用的 MCP 名称"),
                    "arguments" to obj(),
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
    val call: (JSONObject) -> String,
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
    call: (JSONObject) -> String,
): AiMcpTool = AiMcpTool(name, summary, description, obj(*fields), call)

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

private fun String.cap(): String = if (length <= 16_000) this else take(16_000) + "\n…已截断"
