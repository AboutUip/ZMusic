package com.kite.zmusic.debug

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.kite.zmusic.BuildConfig
import com.kite.zmusic.ZMusicApplication
import com.kite.zmusic.i18n.t
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

internal object LogCollectController {
    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    fun recover(context: Context) {
        LogFiles(context).recoverIfAbandoned()
    }

    fun start(context: Context) = start(context, asUser = true, announce = true)

    fun start(context: Context, asUser: Boolean, announce: Boolean) {
        val app = context.applicationContext
        val logs = LogFiles(app)
        val marks = CrashFiles(logs.root)
        if (asUser) CrashWatch.userStart(marks) else marks.setRecord(RecordOwner.MODULE)
        if (_recording.value) return
        logs.markActive(Process.myPid())
        Log.i(TAG, "log collect started pid=${Process.myPid()}")
        app.startService(
            Intent(app, LogCollectService::class.java).putExtra(LogCollectService.EXTRA_PID, Process.myPid()),
        )
        _recording.value = true
        if (announce) sticky(app, on = true)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        CrashWatch.userStop(CrashFiles(LogFiles(app).root))
        if (!_recording.value) return
        Log.i(TAG, "log collect stopping")
        LogFiles(app).requestStop()
        app.startService(Intent(app, LogCollectService::class.java).setAction(LogCollectService.ACTION_STOP))
        _recording.value = false
        sticky(app, on = false)
    }

    /** 发送或释放之后停掉采集。标记已经由状态机清掉，这里不再当作用户停止。 */
    fun cease(context: Context) {
        val app = context.applicationContext
        if (_recording.value) {
            LogFiles(app).requestStop()
            app.startService(Intent(app, LogCollectService::class.java).setAction(LogCollectService.ACTION_STOP))
        }
        _recording.value = false
        sticky(app, on = false)
    }

    fun awaitSettled(context: Context, timeoutMs: Long = 2_000L): File? {
        val files = LogFiles(context)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!files.recording.exists() && files.last.isFile && files.last.length() > 0L) {
                return files.last
            }
            Thread.sleep(100)
        }
        return files.last.takeIf { it.isFile && it.length() > 0L }
    }

    fun lastFile(context: Context): File? = settledFile(context)

    fun settledFile(context: Context): File? = CrashWatch.settled(CrashFiles(LogFiles(context).root))

    fun readTail(file: File, maxBytes: Int = 1_500_000): List<String> {
        val length = file.length()
        val start = (length - maxBytes).coerceAtLeast(0L)
        file.inputStream().use { input ->
            if (start > 0L) input.skip(start)
            val text = input.bufferedReader(Charsets.UTF_8).readText()
            val lines = text.lineSequence().toList()
            return if (start > 0L && lines.size > 1) lines.drop(1) else lines
        }
    }

    fun saveToDownloads(context: Context, file: File): Boolean {
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "ZMusic-log-${file.lastModified()}.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: return false
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    fun shareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".fileprovider", file)

    private fun sticky(app: Context, on: Boolean) {
        val center = (app as? ZMusicApplication)?.takeIf { it.containerReady }?.islandNoticeCenter ?: return
        if (on) center.setSticky(t("日志记录中")) else center.clearSticky()
    }

    private const val TAG = "ZMusicLog"
}
