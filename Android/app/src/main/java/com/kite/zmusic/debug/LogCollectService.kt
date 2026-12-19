package com.kite.zmusic.debug

import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.io.File

/**
 * 独立进程跟 logcat，按行写入并 flush。主进程崩溃后这个进程还在，
 * 能把随后出现的崩溃栈一并收进文件。
 */
class LogCollectService : Service() {
    @Volatile
    private var stop = false
    private var logcat: Process? = null
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop = true
            logcat?.destroy()
            return START_NOT_STICKY
        }
        if (worker?.isAlive == true) return START_NOT_STICKY
        val mainPid = intent?.getIntExtra(EXTRA_PID, 0) ?: 0
        stop = false
        worker = Thread({ collect(mainPid) }, "log-collect").also { it.start() }
        return START_NOT_STICKY
    }

    private fun collect(mainPid: Int) {
        val files = LogFiles(this)
        files.prepareRecording()
        val out = files.recording.outputStream().bufferedWriter(Charsets.UTF_8)
        var process: Process? = null
        try {
            out.append(files.header(mainPid))
            out.flush()
            process = startLogcat()
            logcat = process
            Thread({ watch(mainPid, files, process) }, "log-watch").start()
            process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (!stop) {
                    val line = reader.readLine() ?: break
                    out.append(line)
                    out.append('\n')
                    out.flush()
                }
            }
        } catch (error: Throwable) {
            out.append("logcat failed: ")
            out.append(error.javaClass.simpleName)
            out.append(' ')
            out.append(error.message ?: "")
            out.append('\n')
            out.flush()
        } finally {
            process?.destroy()
            out.close()
            files.finishRecording()
            CrashWatch.onLogClosed(CrashFiles(files.root), sessionLog = true)
            stopSelf()
        }
    }

    private fun startLogcat(): Process =
        ProcessBuilder("/system/bin/logcat", "-v", "threadtime")
            .redirectErrorStream(true)
            .start()

    private fun watch(mainPid: Int, files: LogFiles, process: Process) {
        var deadAt = 0L
        while (!stop) {
            files.pulse()
            val dead = mainPid > 0 && !File("/proc/$mainPid").exists()
            if (dead && deadAt == 0L) deadAt = System.currentTimeMillis()
            val crashedLongEnough = deadAt > 0L && System.currentTimeMillis() - deadAt > 4_000L
            if (files.stop.exists() || crashedLongEnough) {
                if (crashedLongEnough && !files.stop.exists()) {
                    CrashWatch.noteArmedDeath(CrashFiles(files.root))
                }
                stop = true
                process.destroy()
                return
            }
            try {
                Thread.sleep(300)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    companion object {
        const val ACTION_STOP = "com.kite.zmusic.debug.LOG_STOP"
        const val EXTRA_PID = "pid"
    }
}
