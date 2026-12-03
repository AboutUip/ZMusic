package com.kite.zmusic.data.ai

import android.content.res.AssetManager

data class KbDoc(
    val path: String,
    val text: String,
)

fun kbList(docs: List<KbDoc>, limit: Int = 500): String {
    val paths = docs.map { it.path }.sorted()
    return joinCapped(paths, limit, "篇")
}

fun kbListMatch(docs: List<KbDoc>, pattern: String, limit: Int = 200): String {
    val regex = compilePattern(pattern) ?: return "正则无法编译"
    val paths = docs.map { it.path }.filter { regex.containsMatchIn(it) }.sorted()
    if (paths.isEmpty()) return "没有匹配的文件名"
    return joinCapped(paths, limit, "个文件名")
}

fun kbGrep(docs: List<KbDoc>, path: String, pattern: String, limit: Int = 80): String {
    val doc = findDoc(docs, path) ?: return "没有这篇文档"
    val regex = compilePattern(pattern) ?: return "正则无法编译"
    val hits = ArrayList<String>()
    doc.text.lineSequence().forEachIndexed { index, line ->
        if (hits.size >= limit) return@forEachIndexed
        if (regex.containsMatchIn(line)) hits.add("${index + 1}: $line")
    }
    if (hits.isEmpty()) return "没有匹配内容"
    return hits.joinToString("\n").capChars()
}

fun kbRead(docs: List<KbDoc>, path: String, start: Int?, end: Int?): String {
    val doc = findDoc(docs, path) ?: return "没有这篇文档"
    val lines = doc.text.lines()
    if (lines.isEmpty()) return ""
    val from = (start ?: 1).coerceAtLeast(1)
    val to = (end ?: lines.size).coerceAtLeast(from)
    if (from > lines.size) return "起始行超出文档"
    val slice = lines.subList(from - 1, to.coerceAtMost(lines.size))
    val capped = if (slice.size > 400) slice.take(400) else slice
    val body = capped.mapIndexed { offset, line -> "${from + offset}: $line" }.joinToString("\n")
    val note = if (slice.size > 400) "\n…已截断，只返回 400 行" else ""
    return (body + note).capChars()
}

fun kbSize(docs: List<KbDoc>, path: String?): String {
    if (!path.isNullOrBlank()) {
        val doc = findDoc(docs, path) ?: return "没有这篇文档"
        return "${doc.path}\t${doc.text.toByteArray(Charsets.UTF_8).size}"
    }
    val lines = docs.sortedBy { it.path }.map { doc ->
        "${doc.path}\t${doc.text.toByteArray(Charsets.UTF_8).size}"
    }
    return joinCapped(lines, 500, "篇")
}

fun kbSearch(docs: List<KbDoc>, keyword: String, limit: Int = 80): String {
    val needle = keyword.trim()
    if (needle.isEmpty()) return "关键词为空"
    val hits = ArrayList<String>()
    for (doc in docs.sortedBy { it.path }) {
        doc.text.lineSequence().forEachIndexed { index, line ->
            if (hits.size >= limit) return@forEachIndexed
            if (line.contains(needle, ignoreCase = true)) {
                hits.add("${doc.path}:${index + 1}: $line")
            }
        }
        if (hits.size >= limit) break
    }
    if (hits.isEmpty()) return "没有匹配内容"
    return hits.joinToString("\n").capChars()
}

fun findDoc(docs: List<KbDoc>, path: String): KbDoc? {
    val key = path.trim().trimStart('/').replace('\\', '/')
    if (key.isEmpty()) return null
    return docs.firstOrNull { it.path == key }
        ?: docs.firstOrNull { it.path.endsWith("/$key") || it.path.endsWith(key) }
}

class AssetKnowledge(
    private val assets: AssetManager,
    private val root: String = "assistant-knowledge",
) {
    private val cached: List<KbDoc> by lazy { load() }

    fun documents(): List<KbDoc> = cached

    private fun load(): List<KbDoc> {
        val paths = ArrayList<String>()
        walk(root, paths)
        return paths.sorted().mapNotNull { path ->
            val text = runCatching {
                assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: return@mapNotNull null
            KbDoc(path.removePrefix("$root/"), text)
        }
    }

    private fun walk(path: String, into: MutableList<String>) {
        val children = assets.list(path) ?: return
        if (children.isEmpty()) {
            if (path != root) into.add(path)
            return
        }
        for (child in children) {
            walk("$path/$child", into)
        }
    }
}

private fun compilePattern(pattern: String): Regex? {
    val raw = pattern.trim()
    if (raw.isEmpty() || raw.length > 200) return null
    return runCatching { Regex(raw) }.getOrNull()
}

private fun joinCapped(lines: List<String>, limit: Int, unit: String): String {
    if (lines.isEmpty()) return "没有文档"
    val shown = lines.take(limit)
    val body = shown.joinToString("\n")
    val note = if (lines.size > shown.size) "\n…共 ${lines.size} $unit，只列出 ${shown.size} 个" else ""
    return (body + note).capChars()
}

private fun String.capChars(): String {
    if (length <= 16_000) return this
    return take(16_000) + "\n…已截断"
}
