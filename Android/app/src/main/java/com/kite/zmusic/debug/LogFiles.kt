package com.kite.zmusic.debug

import android.content.Context
import android.os.Build
import java.io.File

internal class LogFiles(context: Context) {
    internal val root = File(context.applicationContext.filesDir, "debug-logs")
    val recording: File = File(root, "recording.log")
    val last: File = File(root, "last.log")
    val active: File = File(root, "active")
    val stop: File = File(root, "stop")
    val beat: File = File(root, "beat")

    fun prepareRecording() {
        root.mkdirs()
        stop.delete()
        if (recording.exists()) recording.delete()
        recording.writeText("")
    }

    fun header(mainPid: Int): String = buildString {
        append("ZMusic log session\n")
        append("time: ").append(System.currentTimeMillis()).append('\n')
        append("pid: ").append(mainPid).append('\n')
        append("sdk: ").append(Build.VERSION.SDK_INT).append('\n')
        append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        append("---- logcat ----\n")
    }

    fun markActive(mainPid: Int) {
        root.mkdirs()
        active.writeText(mainPid.toString())
        stop.delete()
    }

    fun requestStop() {
        root.mkdirs()
        stop.writeText("1")
    }

    fun pulse() {
        beat.writeText(System.currentTimeMillis().toString())
    }

    fun beatStale(maxAgeMs: Long = 3_000L): Boolean {
        val raw = beat.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: return true
        return System.currentTimeMillis() - raw > maxAgeMs
    }

    /**
     * 把未正常结束的记录收成上一次。采集进程还在写时不要动文件。
     * 返回 true 表示这次确实把 recording 收成了 last。
     */
    fun recoverIfAbandoned(): Boolean {
        if (!active.exists() || !recording.exists()) return false
        if (!beatStale()) return false
        finishRecording()
        return last.isFile && last.length() > 0L
    }

    fun finishRecording() {
        if (!recording.exists()) {
            active.delete()
            stop.delete()
            beat.delete()
            return
        }
        if (last.exists()) last.delete()
        if (!recording.renameTo(last)) {
            recording.copyTo(last, overwrite = true)
            recording.delete()
        }
        active.delete()
        stop.delete()
        beat.delete()
    }
}
