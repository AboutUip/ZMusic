package com.kite.zmusic.ui.player

import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Folium 模组的信任边界和文件。页面只跑 client；main / rpc 还没接到内嵌 Node，调用会得到 main-not-ready。
 *
 * 普通模组的 JSON 数据文件上限 5MB，带 sources 的音源模组 16MB，和桌面一致。
 * 文件目录另放，不占这个上限。
 */
internal class FoliaModHost(
    private val root: File,
    private val hostVersion: String,
) {
    private val modsDir = File(root, "mods")
    private val dataDir = File(root, "data")
    private val inboxDir = File(root, "inbox")
    private val indexFile = File(root, "index.json")
    private val lock = Any()

    init {
        modsDir.mkdirs()
        dataDir.mkdirs()
        inboxDir.mkdirs()
    }

    fun listJson(): String = synchronized(lock) {
        absorbInbox()
        JSONObject().put("mods", JSONArray().apply {
            records().forEach { put(describe(it)) }
        }).toString()
    }

    fun setEnabledJson(id: String, enabled: Boolean): String = synchronized(lock) {
        val all = records().toMutableList()
        val record = all.find { it.id == id } ?: return error("missing")
        val digest = digestOf(File(modsDir, id))
        if (enabled && record.approvedDigest != digest) return error("needs-confirm")
        val described = describe(record)
        if (enabled && described.optString("error") == "folia-range") return error("folia-range")
        if (enabled && described.optString("client").isEmpty() && !described.optBoolean("hasMain")) {
            return error("no-client")
        }
        record.enabled = enabled
        save(all)
        okMods()
    }

    fun confirmJson(id: String): String = synchronized(lock) {
        val all = records().toMutableList()
        val record = all.find { it.id == id } ?: return error("missing")
        val digest = digestOf(File(modsDir, id)) ?: return error("missing")
        record.approvedDigest = digest
        record.enabled = true
        save(all)
        okMods()
    }

    fun uninstallJson(id: String): String = synchronized(lock) {
        if (records().none { it.id == id }) return error("missing")
        File(modsDir, id).deleteRecursively()
        File(dataDir, id).deleteRecursively()
        save(records().filter { it.id != id })
        okMods()
    }

    fun installUri(resolver: android.content.ContentResolver, uri: android.net.Uri): String {
        val declared = try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (_: Exception) {
            -1L
        }
        if (declared > MAX_ZIP_BYTES) return error("bad-zip")
        val bytes = try {
            resolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_ZIP_BYTES) return error("bad-zip")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: return error("bad-zip")
        } catch (_: Exception) {
            return error("bad-zip")
        }
        return installBase64Bytes(bytes)
    }

    fun installBase64(encoded: String): String = synchronized(lock) {
        val bytes = try {
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            return error("bad-zip")
        }
        installBase64Bytes(bytes)
    }

    private fun installBase64Bytes(bytes: ByteArray): String = synchronized(lock) {
        installBytes(bytes)
    }

    fun storageJson(id: String, op: String, key: String?, value: String?): String = synchronized(lock) {
        if (records().none { it.id == id }) return error("missing")
        val file = File(File(dataDir, id).apply { mkdirs() }, "mod-data.json")
        val store = readStore(file)
        val result = when (op) {
            "keys" -> JSONArray(store.keys().asSequence().toList())
            "has" -> {
                if (key.isNullOrEmpty()) return error("bad-key")
                store.has(key)
            }
            "get" -> {
                if (key.isNullOrEmpty()) return error("bad-key")
                if (!store.has(key)) JSONObject.NULL else store.get(key)
            }
            "delete" -> {
                if (key.isNullOrEmpty()) return error("bad-key")
                store.remove(key)
                writeStore(file, store, capOf(id))
                true
            }
            "set" -> {
                if (key.isNullOrEmpty()) return error("bad-key")
                val parsed = try {
                    if (value == null) JSONObject.NULL else JSONArray("[$value]").get(0)
                } catch (_: Exception) {
                    return error("bad-value")
                }
                store.put(key, parsed)
                if (!writeStore(file, store, capOf(id))) {
                    store.remove(key)
                    return error("storage-too-large")
                }
                true
            }
            else -> return error("bad-op")
        }
        JSONObject().put("ok", true).put("result", result).toString()
    }

    /** 给 WebView 拦截用。摘要不符说明这是旧地址，不返回内容。 */
    fun open(id: String, digest: String, relative: String): Pair<String, InputStream>? = synchronized(lock) {
        if (relative.isEmpty() || relative.contains("..") || relative.startsWith("/")) return null
        val current = digestOf(File(modsDir, id)) ?: return null
        if (current != digest) return null
        val file = File(modsDir, id).resolve(relative)
        val rootFile = File(modsDir, id).canonicalFile
        val target = file.canonicalFile
        if (!target.path.startsWith(rootFile.path + File.separator) || !target.isFile) return null
        target.inputStream().use { stream ->
            val bytes = stream.readBytes()
            mimeOf(relative) to ByteArrayInputStream(bytes)
        }
    }

    private fun installBytes(bytes: ByteArray): String {
        if (bytes.size > MAX_ZIP_BYTES) return error("zip-too-large")
        val temp = File.createTempFile("folia-mod-", ".zip", root)
        return try {
            temp.writeBytes(bytes)
            ZipFile(temp).use { zip -> unpack(zip) }
        } catch (_: Exception) {
            error("bad-zip")
        } finally {
            temp.delete()
        }
    }

    private fun unpack(zip: ZipFile): String {
        val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
        if (entries.size > MAX_ENTRIES) return error("zip-too-large")
        var total = 0L
        entries.forEach { total += it.size }
        if (total > MAX_UNPACKED_BYTES) return error("zip-too-large")
        val names = entries.map { it.name.replace('\\', '/') }
        if (names.any { it.startsWith("/") || it.contains("..") }) return error("bad-zip")
        val manifestName = names
            .filter { it == "mod.json" || it.endsWith("/mod.json") }
            .minByOrNull { it.count { char -> char == '/' } }
            ?: return error("no-manifest")
        val prefix = manifestName.removeSuffix("mod.json")
        val manifestBytes = zip.getInputStream(entries.first { it.name.replace('\\', '/') == manifestName }).readBytes()
        val manifest = try {
            JSONObject(manifestBytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            return error("bad-manifest")
        }
        val id = manifest.optString("id")
        if (!ID.matches(id)) return error("bad-id")
        val client = manifest.optString("client")
        if (client.isNotEmpty() && !safeRelative(client)) return error("bad-client")
        val dest = File(modsDir, id)
        dest.deleteRecursively()
        dest.mkdirs()
        for (entry in entries) {
            val name = entry.name.replace('\\', '/')
            if (!name.startsWith(prefix) || name.endsWith("/")) continue
            val relative = name.removePrefix(prefix)
            if (relative.isEmpty() || !safeRelative(relative)) return error("bad-zip").also { dest.deleteRecursively() }
            val out = dest.resolve(relative)
            out.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        if (!File(dest, "mod.json").isFile) {
            dest.deleteRecursively()
            return error("no-manifest")
        }
        val digest = digestOf(dest) ?: return error("bad-zip")
        val existing = records()
        val previous = existing.find { it.id == id }
        val next = ModRecord(
            id = id,
            enabled = previous?.enabled == true && previous.approvedDigest == digest,
            approvedDigest = previous?.approvedDigest?.takeIf { it == digest },
        )
        save(existing.filter { it.id != id } + next)
        return JSONObject().put("ok", true).put("id", id).put("mods", JSONArray().apply {
            records().forEach { put(describe(it)) }
        }).toString()
    }

    private fun absorbInbox() {
        val zips = inboxDir.listFiles { file -> file.isFile && file.name.endsWith(".zip", ignoreCase = true) } ?: return
        for (zip in zips) {
            installBytes(zip.readBytes())
            zip.delete()
        }
    }

    private fun describe(record: ModRecord): JSONObject {
        val dir = File(modsDir, record.id)
        val manifest = readManifest(dir)
        val digest = digestOf(dir)
        val client = manifest?.optString("client").orEmpty()
        val hasClient = client.isNotEmpty() && safeRelative(client) && File(dir, client).isFile
        val hasMain = !manifest?.optString("main").isNullOrEmpty()
        val folia = manifest?.optString("folia")?.takeIf { it.isNotEmpty() }
        val rangeOk = allowsHost(folia, hostVersion)
        val approved = digest != null && record.approvedDigest == digest
        val trustStale = record.approvedDigest != null && digest != null && record.approvedDigest != digest
        val sources = manifest?.optJSONArray("sources")
        val kind = if (sources != null && sources.length() > 0) "source" else "standard"
        val status = when {
            manifest == null -> "error"
            !rangeOk -> "error"
            record.enabled && approved && (hasClient || hasMain) -> "loaded"
            else -> "disabled"
        }
        val error = when {
            manifest == null -> "bad-manifest"
            !rangeOk -> "folia-range"
            else -> null
        }
        val clientUrl = if (status == "loaded" && hasClient && digest != null) {
            "https://appassets.androidplatform.net/mods/${record.id}/$digest/$client"
        } else {
            null
        }
        return JSONObject()
            .put("id", record.id)
            .put("name", manifest?.optString("name").takeUnless { it.isNullOrEmpty() } ?: record.id)
            .put("version", manifest?.optString("version") ?: JSONObject.NULL)
            .put("author", manifest?.optString("author") ?: JSONObject.NULL)
            .put("description", manifest?.optString("description") ?: JSONObject.NULL)
            .put("permissions", manifest?.optJSONArray("permissions") ?: JSONArray())
            .put("status", status)
            .put("error", error ?: JSONObject.NULL)
            .put("enabled", record.enabled && approved && status == "loaded")
            .put("trustStale", trustStale)
            .put("approved", approved)
            .put("signature", JSONObject()
                .put("status", "unsigned")
                .put("reason", JSONObject.NULL)
                .put("keyId", JSONObject.NULL)
                .put("keyLabel", JSONObject.NULL)
                .put("signedAt", JSONObject.NULL))
            .put("devSource", false)
            .put("experimental", manifest?.optJSONArray("experimental") ?: JSONArray())
            .put("embedOrigins", JSONArray())
            .put("folia", folia ?: JSONObject.NULL)
            .put("hasMain", hasMain)
            .put("clientUrl", clientUrl ?: JSONObject.NULL)
            .put("loadOrder", 0)
            .put("warnings", JSONArray())
            .put("folium", manifest?.optInt("folium", 1) ?: 1)
            .put("tier", "user")
            .put("kind", kind)
            .put("contexts", JSONObject.NULL)
            .put("mainState", "none")
            .put("client", client)
    }

    private fun capOf(id: String): Int {
        val sources = readManifest(File(modsDir, id))?.optJSONArray("sources")
        return if (sources != null && sources.length() > 0) SOURCE_DATA_MAX else STANDARD_DATA_MAX
    }

    private fun okMods(): String = JSONObject()
        .put("ok", true)
        .put("mods", JSONArray().apply { records().forEach { put(describe(it)) } })
        .toString()

    private fun error(code: String): String = JSONObject().put("ok", false).put("error", code).put("mods", JSONArray()).toString()

    private fun records(): List<ModRecord> {
        if (!indexFile.isFile) return emptyList()
        return try {
            val array = JSONObject(indexFile.readText()).optJSONArray("mods") ?: return emptyList()
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    if (!ID.matches(id)) continue
                    add(ModRecord(id, item.optBoolean("enabled"), item.optString("approvedDigest").takeIf { it.isNotEmpty() }))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(records: List<ModRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(JSONObject()
                .put("id", record.id)
                .put("enabled", record.enabled)
                .put("approvedDigest", record.approvedDigest ?: JSONObject.NULL))
        }
        indexFile.writeText(JSONObject().put("mods", array).toString())
    }

    private fun readManifest(dir: File): JSONObject? {
        val file = File(dir, "mod.json")
        if (!file.isFile) return null
        return try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun readStore(file: File): JSONObject {
        if (!file.isFile) return JSONObject()
        return try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeStore(file: File, store: JSONObject, cap: Int): Boolean {
        val text = store.toString()
        if (text.toByteArray(Charsets.UTF_8).size > cap) return false
        file.parentFile?.mkdirs()
        file.writeText(text)
        return true
    }

    private data class ModRecord(val id: String, var enabled: Boolean, var approvedDigest: String?)

    companion object {
        private const val STANDARD_DATA_MAX = 5 * 1024 * 1024
        private const val SOURCE_DATA_MAX = 16 * 1024 * 1024
        private const val MAX_ZIP_BYTES = 32 * 1024 * 1024
        private const val MAX_UNPACKED_BYTES = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 4000
        private val ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$")

        fun mimeOf(path: String): String = when {
            path.endsWith(".html") -> "text/html"
            path.endsWith(".js") || path.endsWith(".mjs") -> "text/javascript"
            path.endsWith(".css") -> "text/css"
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".json") -> "application/json"
            path.endsWith(".wasm") -> "application/wasm"
            else -> "application/octet-stream"
        }

        fun digestOf(dir: File): String? {
            if (!dir.isDirectory) return null
            val files = dir.walkTopDown().filter { it.isFile }.sortedBy { relative(dir, it) }.toList()
            val digest = MessageDigest.getInstance("SHA-256")
            for (file in files) {
                digest.update(relative(dir, file).toByteArray(Charsets.UTF_8))
                digest.update(0)
                file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun allowsHost(range: String?, version: String): Boolean {
            if (range.isNullOrBlank()) return true
            val trimmed = range.trim()
            if (!trimmed.startsWith(">=")) return true
            return compareSemver(version, trimmed.removePrefix(">=").trim()) >= 0
        }

        private fun safeRelative(path: String): Boolean {
            if (path.isEmpty() || path.startsWith("/") || path.contains('\\') || path.split('/').any { it == ".." }) {
                return false
            }
            return true
        }

        private fun relative(root: File, file: File): String =
            root.toPath().relativize(file.toPath()).toString().replace('\\', '/')

        private fun compareSemver(left: String, right: String): Int {
            val a = semver(left)
            val b = semver(right)
            for (index in 0 until 3) {
                val diff = a[index] - b[index]
                if (diff != 0) return diff
            }
            return 0
        }

        private fun semver(raw: String): IntArray {
            val parts = raw.substringBefore('-').substringBefore('+').split('.')
            return IntArray(3) { index -> parts.getOrNull(index)?.toIntOrNull() ?: 0 }
        }
    }
}

internal class FoliaModInstallGate {
    val expectZip = java.util.concurrent.atomic.AtomicBoolean(false)
}

internal class FoliaModsJs(
    private val host: FoliaModHost,
    private val gate: FoliaModInstallGate,
) {
    @JavascriptInterface
    fun beginZipInstall() {
        gate.expectZip.set(true)
    }

    @JavascriptInterface
    fun list(): String = host.listJson()

    @JavascriptInterface
    fun setEnabled(id: String, enabled: String): String = host.setEnabledJson(id, enabled == "1")

    @JavascriptInterface
    fun confirm(id: String): String = host.confirmJson(id)

    @JavascriptInterface
    fun uninstall(id: String): String = host.uninstallJson(id)

    @JavascriptInterface
    fun installBase64(encoded: String): String = host.installBase64(encoded)

    @JavascriptInterface
    fun storage(id: String, op: String, key: String, value: String): String =
        host.storageJson(id, op, key.ifEmpty { null }, value.ifEmpty { null })
}
