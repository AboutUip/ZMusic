package com.kite.zmusic.debug

import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal enum class RecordOwner { USER, MODULE }

internal enum class HttpClass { STORED, UNREACHABLE, REJECTED, RETRY }

internal enum class HomeNotice { ARMED, MANUAL, EXPORTED }

internal interface CrashDebug {
    fun openAsModule()
    fun closeIfModule()
}

internal class BootHooks {
    var startRecording: Boolean = false
    var stopRecording: Boolean = false
}

/** 崩溃自检的全部落盘状态。与 logcat 采集共用 debug-logs 目录。 */
internal class CrashFiles(val root: File) {
    val pending: File get() = File(root, "pending-crash.log")
    val exportLog: File get() = File(root, "export.log")
    val last: File get() = File(root, "last.log")
    val active: File get() = File(root, "active")
    val stop: File get() = File(root, "stop")

    fun ensure() { root.mkdirs() }

    fun has(name: String): Boolean = File(root, name).isFile

    fun read(name: String): String = File(root, name).takeIf { it.isFile }?.readText()?.trim().orEmpty()

    fun write(name: String, text: String) {
        ensure()
        writeSynced(File(root, name), text)
    }

    fun delete(name: String) {
        File(root, name).delete()
    }

    val recordOwner: RecordOwner?
        get() = when (read(RECORD)) {
            "user" -> RecordOwner.USER
            "module" -> RecordOwner.MODULE
            else -> null
        }

    fun setRecord(owner: RecordOwner) {
        if (owner == RecordOwner.MODULE && recordOwner == RecordOwner.USER) return
        write(RECORD, if (owner == RecordOwner.USER) "user" else "module")
    }

    val captureArmed: Boolean get() = has(ARMED)
    val crash1: Boolean get() = has(CRASH_1)
    val crash2: Boolean get() = has(CRASH_2)
    val wantPending: Boolean get() = has(WANT)
    val handoffVersion: Int? get() = read(HANDOFF).toIntOrNull()
    val addrFail: Int get() = read(ADDR).toIntOrNull() ?: 0
    val exportNotice: Boolean get() = has(EXPORT_NOTICE)

    fun pendingReady(): Boolean = pending.isFile && pending.length() > 0L

    fun installId(): String {
        val existing = read(INSTALL)
        if (existing.matches(ID)) return existing
        val created = UUID.randomUUID().toString().replace("-", "").take(16)
        write(INSTALL, created)
        return created
    }

    companion object {
        const val RECORD = "record-on"
        const val CRASH_1 = "crash-1"
        const val CRASH_2 = "crash-2"
        const val ARMED = "capture-armed"
        const val WANT = "want-pending"
        const val HANDOFF = "handoff"
        const val ADDR = "addr-fail"
        const val EXPORT_NOTICE = "export-notice"
        const val INSTALL = "install-id"
        private val ID = Regex("^[A-Za-z0-9_-]{8,64}$")
    }
}

internal data class CrashIdentity(
    val installId: String,
    val sessionId: String,
    val versionName: String,
    val versionCode: Int,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val sdk: Int,
    val releaseName: String,
    val abi: String,
)

internal object CrashWatch {
    const val ADDR_LIMIT = 3
    const val BODY_MAX = 200_000
    const val COLLECTOR_WAIT_MS = 6_000L

    fun shouldWait(files: CrashFiles, collectorAlive: Boolean): Boolean {
        if (!collectorAlive) return false
        return files.wantPending || files.captureArmed || files.crash2 || files.crash1
    }

    /**
     * 本次记录已经收成 last 之后调用。
     * [sessionLog] 为真表示 last 来自这一轮 recording，而不是更早留下的文件。
     * 只有补录标记、没有这一轮日志时，不能把旧的 last 当成崩溃日志。
     */
    fun onLogClosed(files: CrashFiles, sessionLog: Boolean = false) {
        if (files.pendingReady()) {
            files.delete(CrashFiles.WANT)
            files.delete(CrashFiles.ARMED)
            return
        }
        val freeze = files.wantPending || files.crash2 || (sessionLog && files.captureArmed)
        if (!freeze) return
        val last = files.last
        if (!last.isFile || last.length() == 0L) return
        if (files.captureArmed) files.write(CrashFiles.CRASH_2, "1")
        copyAtomic(last, files.pending)
        files.delete(CrashFiles.ARMED)
        files.delete(CrashFiles.WANT)
    }

    fun noteJavaCrash(files: CrashFiles) {
        if (blocked(files)) return
        if (files.pendingReady()) return
        if (files.captureArmed) {
            files.write(CrashFiles.CRASH_2, "1")
            files.write(CrashFiles.WANT, "1")
            return
        }
        if (!files.crash1) {
            files.write(CrashFiles.CRASH_1, "1")
            if (recordingNow(files)) files.write(CrashFiles.WANT, "1")
        }
    }

    /** 补录期间主进程没了，且不是用户点停止。不要求 logcat 里有 FATAL。 */
    fun noteArmedDeath(files: CrashFiles) {
        if (files.stop.exists()) return
        if (!files.captureArmed) return
        if (blocked(files)) return
        if (files.pendingReady()) return
        files.write(CrashFiles.CRASH_2, "1")
        files.write(CrashFiles.WANT, "1")
    }

    fun userStart(files: CrashFiles) {
        files.delete(CrashFiles.HANDOFF)
        files.setRecord(RecordOwner.USER)
    }

    fun userStop(files: CrashFiles) {
        files.delete(CrashFiles.CRASH_1)
        files.delete(CrashFiles.CRASH_2)
        files.delete(CrashFiles.ARMED)
        files.delete(CrashFiles.WANT)
        files.delete(CrashFiles.RECORD)
        files.pending.delete()
    }

    fun boot(
        files: CrashFiles,
        versionCode: Int,
        debug: CrashDebug,
        online: Boolean,
        identity: CrashIdentity,
        post: (String) -> HttpClass,
    ): BootHooks {
        if (files.handoffVersion != null && files.handoffVersion != versionCode) {
            files.delete(CrashFiles.HANDOFF)
        }
        if (files.crash2 && !files.pendingReady()) files.delete(CrashFiles.CRASH_2)
        if (files.pending.isFile && files.pending.length() == 0L) files.pending.delete()
        val hooks = BootHooks()
        if (files.handoffVersion == versionCode) {
            clearCycle(files)
            debug.closeIfModule()
            return hooks
        }
        if (files.pendingReady()) {
            if (!online) return hooks
            val result = try {
                post(payload(files, identity, "crash", true))
            } catch (error: Throwable) {
                CrashWatchHttp.classify(error)
            }
            apply(files, versionCode, debug, hooks, result)
            return hooks
        }
        if (files.crash1) {
            files.write(CrashFiles.ARMED, "1")
            debug.openAsModule()
            files.setRecord(RecordOwner.MODULE)
            hooks.startRecording = true
            return hooks
        }
        if (files.recordOwner != null) {
            hooks.startRecording = true
            return hooks
        }
        debug.closeIfModule()
        return hooks
    }

    fun homeNotice(files: CrashFiles): HomeNotice? = when {
        files.captureArmed -> HomeNotice.ARMED
        files.recordOwner == RecordOwner.USER -> HomeNotice.MANUAL
        files.exportNotice -> HomeNotice.EXPORTED
        else -> null
    }

    fun dismissExportNotice(files: CrashFiles) {
        files.delete(CrashFiles.EXPORT_NOTICE)
    }

    fun settled(files: CrashFiles): File? {
        if (files.exportLog.isFile && files.exportLog.length() > 0L) return files.exportLog
        if (files.last.isFile && files.last.length() > 0L) return files.last
        return null
    }

    fun manualPayload(files: CrashFiles, identity: CrashIdentity): String? {
        val file = settled(files) ?: return null
        return payload(files, identity, "log", false, file)
    }

    private fun apply(
        files: CrashFiles,
        versionCode: Int,
        debug: CrashDebug,
        hooks: BootHooks,
        result: HttpClass,
    ) {
        when (result) {
            HttpClass.STORED -> finishDelivered(files, debug, hooks)
            HttpClass.RETRY -> Unit
            HttpClass.REJECTED -> release(files, versionCode, debug, hooks)
            HttpClass.UNREACHABLE -> {
                val next = files.addrFail + 1
                files.write(CrashFiles.ADDR, next.toString())
                if (next >= ADDR_LIMIT) release(files, versionCode, debug, hooks)
            }
        }
    }

    private fun finishDelivered(files: CrashFiles, debug: CrashDebug, hooks: BootHooks) {
        clearCycle(files)
        files.delete(CrashFiles.ADDR)
        files.delete(CrashFiles.RECORD)
        debug.closeIfModule()
        hooks.stopRecording = true
    }

    private fun release(files: CrashFiles, versionCode: Int, debug: CrashDebug, hooks: BootHooks) {
        if (files.pendingReady()) copyAtomic(files.pending, files.exportLog)
        files.write(CrashFiles.HANDOFF, versionCode.toString())
        files.write(CrashFiles.EXPORT_NOTICE, "1")
        clearCycle(files)
        files.delete(CrashFiles.ADDR)
        files.delete(CrashFiles.RECORD)
        debug.closeIfModule()
        hooks.stopRecording = true
    }

    private fun clearCycle(files: CrashFiles) {
        files.delete(CrashFiles.CRASH_1)
        files.delete(CrashFiles.CRASH_2)
        files.delete(CrashFiles.ARMED)
        files.delete(CrashFiles.WANT)
        files.pending.delete()
    }

    private fun blocked(files: CrashFiles): Boolean =
        files.handoffVersion != null && files.recordOwner != RecordOwner.USER

    private fun recordingNow(files: CrashFiles): Boolean =
        files.recordOwner != null || files.active.exists()

    private fun payload(
        files: CrashFiles,
        identity: CrashIdentity,
        kind: String,
        fatal: Boolean,
        source: File = files.pending,
    ): String {
        val body = tailUtf8(redact(source.readText(Charsets.UTF_8)), BODY_MAX)
        val summary = redact(firstLine(body)).take(180)
        val id = identity.copy(installId = files.installId())
        return encode(id, kind, fatal, summary, body)
    }
}

internal fun tailUtf8(text: String, maxBytes: Int): String {
    val bytes = text.toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) return text
    var start = bytes.size - maxBytes
    while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) start++
    return "…[truncated]…\n" + String(bytes, start, bytes.size - start, Charsets.UTF_8)
}

private val secretBearer = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+""")
private val secretJwt = Regex("""\beyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}""")
private val secretAssign = Regex(
    """(?i)\b(authorization|cookie|set-cookie|password|passwd|secret|api[_-]?key|access[_-]?token|refresh[_-]?token|token|hmac|music_u|csrf|sessionid)\b(\s*[:=]\s*)(?:"[^"]*"|'[^']*'|\S+)""",
)

internal fun redact(text: String): String {
    val bearer = secretBearer.replace(text, "Bearer [redacted]")
    val jwt = secretJwt.replace(bearer, "[redacted-jwt]")
    return secretAssign.replace(jwt) { match ->
        match.groupValues[1] + match.groupValues[2] + "[redacted]"
    }
}

private fun firstLine(text: String): String {
    for (line in text.lineSequence()) {
        val trimmed = line.trim()
        if (trimmed.isNotEmpty()) return trimmed
    }
    return ""
}

private fun encode(
    id: CrashIdentity,
    kind: String,
    fatal: Boolean,
    summary: String,
    body: String,
): String = buildString {
    append('{')
    stringField("install_id", id.installId)
    stringField("session_id", id.sessionId)
    stringField("version_name", id.versionName)
    rawField("version_code", id.versionCode.toString())
    stringField("kind", kind)
    rawField("fatal", if (fatal) "true" else "false")
    stringField("summary", summary)
    stringField("manufacturer", id.manufacturer)
    stringField("brand", id.brand)
    stringField("model", id.model)
    rawField("sdk_int", id.sdk.toString())
    stringField("os_release", id.releaseName)
    stringField("abi", id.abi)
    append(jsonString("body")).append(':').append(jsonString(body))
    append('}')
}

private fun StringBuilder.stringField(name: String, value: String) {
    append(jsonString(name)).append(':').append(jsonString(value)).append(',')
}

private fun StringBuilder.rawField(name: String, literal: String) {
    append(jsonString(name)).append(':').append(literal).append(',')
}

private fun jsonString(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> out.append("\\\\")
            '"' -> out.append("\\\"")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else -> if (ch.code < 0x20) out.append("\\u%04x".format(ch.code)) else out.append(ch)
        }
    }
    out.append('"')
    return out.toString()
}

private fun writeSynced(file: File, text: String) {
    file.parentFile?.mkdirs()
    FileOutputStream(file).use { out ->
        out.write(text.toByteArray(Charsets.UTF_8))
        out.fd.sync()
    }
}

private fun copyAtomic(from: File, to: File) {
    val tmp = File(to.parentFile, to.name + ".tmp")
    from.inputStream().use { input ->
        FileOutputStream(tmp).use { out ->
            input.copyTo(out)
            out.fd.sync()
        }
    }
    if (to.exists()) to.delete()
    if (!tmp.renameTo(to)) {
        tmp.copyTo(to, overwrite = true)
        tmp.delete()
    }
}
