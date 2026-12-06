package com.kite.zmusic.data

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * 应用私有目录里的 Node.js。按本机 ABI 下载一份可执行文件，校验压缩包，
 * 解出后用 `node -v` 确认能跑。关掉模组开关不删除这份文件。
 */
class FoliaNodeRuntime(context: Context) {
    private val root = File(context.applicationContext.filesDir, "folia-node")

    fun buildForDevice(): FoliaNodeBuild? {
        val byAbi = BUILDS.associateBy { it.abi }
        val primary = Build.SUPPORTED_ABIS.firstOrNull()
        if (primary != null && primary in byAbi) return byAbi.getValue(primary)
        return Build.SUPPORTED_ABIS.firstNotNullOfOrNull { byAbi[it] }
    }

    fun isReady(build: FoliaNodeBuild): Boolean {
        val binary = binary(build)
        val stamp = stamp(build)
        if (!binary.isFile || !stamp.isFile) return false
        return stamp.readText() == stampText(build, binary.length())
    }

    fun binary(build: FoliaNodeBuild): File = File(directory(build), "node")

    suspend fun install(
        build: FoliaNodeBuild,
        http: OkHttpClient,
        onCall: (Call) -> Unit,
        onPercent: (Int) -> Unit,
    ): Result<File> {
        val dir = directory(build)
        dir.mkdirs()
        val partial = File(dir, "node.zip.partial")
        val incoming = File(dir, "node.incoming")
        partial.delete()
        incoming.delete()
        return try {
            download(build, http, partial, onCall, onPercent)
            coroutineContext.ensureActive()
            val digest = sha256(partial)
            if (!digest.equals(build.sha256, ignoreCase = true)) {
                partial.delete()
                return Result.failure(IllegalStateException("checksum"))
            }
            extractNode(partial, incoming)
            partial.delete()
            coroutineContext.ensureActive()
            markExecutable(incoming)
            if (!probe(incoming)) {
                incoming.delete()
                return Result.failure(IllegalStateException("probe"))
            }
            val dest = binary(build)
            if (dest.exists() && !dest.delete()) {
                incoming.delete()
                return Result.failure(IllegalStateException("replace"))
            }
            if (!incoming.renameTo(dest)) {
                incoming.copyTo(dest, overwrite = true)
                incoming.delete()
            }
            markExecutable(dest)
            stamp(build).writeText(stampText(build, dest.length()))
            Result.success(dest)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            partial.delete()
            incoming.delete()
            throw cancelled
        } catch (error: Exception) {
            partial.delete()
            incoming.delete()
            if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("cancelled", error)
            Result.failure(error)
        }
    }

    /** 给后续模组主进程用。调用方负责结束进程。 */
    fun launch(binary: File, args: List<String>, directory: File): Process =
        ProcessBuilder(command(binary, args))
            .directory(directory)
            .redirectErrorStream(true)
            .start()

    private fun command(binary: File, args: List<String>): List<String> {
        val direct = listOf(binary.absolutePath) + args
        if (preferLinker) return listOf(LINKER) + direct
        return direct
    }

    private fun directory(build: FoliaNodeBuild) = File(root, build.abi)

    private fun stamp(build: FoliaNodeBuild) = File(directory(build), "stamp")

    private fun stampText(build: FoliaNodeBuild, bytes: Long) = "${build.version} ${build.abi} $bytes"

    private suspend fun download(
        build: FoliaNodeBuild,
        http: OkHttpClient,
        dest: File,
        onCall: (Call) -> Unit,
        onPercent: (Int) -> Unit,
    ) {
        val client = http.newBuilder()
            .readTimeout(2, TimeUnit.MINUTES)
            .callTimeout(10, TimeUnit.MINUTES)
            .build()
        val call = client.newCall(
            Request.Builder()
                .url(build.url)
                .header("User-Agent", "ZMusic")
                .build(),
        )
        onCall(call)
        call.execute().use { response ->
            if (!response.isSuccessful) error("http ${response.code}")
            val body = response.body ?: error("empty")
            val total = body.contentLength()
            var sent = -1
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var received = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        if (total > 0L) {
                            val percent = ((received * 100) / total).toInt().coerceIn(0, 99)
                            if (percent != sent) {
                                sent = percent
                                onPercent(percent)
                            }
                        }
                    }
                }
            }
        }
        onPercent(100)
    }

    private fun extractNode(zip: File, dest: File) {
        ZipInputStream(zip.inputStream().buffered()).use { archive ->
            while (true) {
                val entry = archive.nextEntry ?: break
                val name = entry.name.substringAfterLast('/')
                if (entry.isDirectory || name != ENTRY) continue
                if (entry.size > MAX_BINARY) error("binary-too-large")
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = archive.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BINARY) error("binary-too-large")
                        output.write(buffer, 0, read)
                    }
                }
                return
            }
        }
        error("no-binary")
    }

    private fun markExecutable(binary: File) {
        binary.setReadable(true, true)
        if (!binary.setExecutable(true, true)) {
            Runtime.getRuntime().exec(arrayOf("chmod", "755", binary.absolutePath)).waitFor()
        }
    }

    private fun probe(binary: File): Boolean {
        val direct = runProbe(listOf(binary.absolutePath, "-v"), binary.parentFile)
        if (direct.ok) {
            preferLinker = false
            return true
        }
        val linked = runProbe(listOf(LINKER, binary.absolutePath, "-v"), binary.parentFile)
        if (linked.ok) {
            preferLinker = true
            return true
        }
        Log.w(TAG, "probe failed direct=${direct.output} linker=${linked.output}")
        return false
    }

    private fun runProbe(command: List<String>, directory: File?): ProbeResult {
        val process = try {
            ProcessBuilder(command)
                .directory(directory)
                .redirectErrorStream(true)
                .start()
        } catch (error: java.io.IOException) {
            return ProbeResult(false, error.message.orEmpty())
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        val finished = process.waitFor(20, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return ProbeResult(false, output.ifBlank { "timeout" })
        }
        val ok = process.exitValue() == 0 && output.startsWith("v$VERSION")
        return ProbeResult(ok, output.ifBlank { "exit ${process.exitValue()}" })
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val VERSION = "26.13.1"
        private const val TAG = "FoliaNode"
        private const val LINKER = "/system/bin/linker64"
        private const val ENTRY = "libeliza_node.so"
        @Volatile
        private var preferLinker = false

        private data class ProbeResult(val ok: Boolean, val output: String)
        private const val MAX_BINARY = 200L * 1024 * 1024
        private const val RELEASE =
            "https://github.com/elizaOS/eliza/releases/download/android-node-v26.13.1-ndk-29.0.14206865"

        private val BUILDS = listOf(
            FoliaNodeBuild(
                abi = "arm64-v8a",
                version = VERSION,
                url = "$RELEASE/node-v26.13.1-android-arm64-v8a.zip",
                sha256 = "d7fca8aa23ca08a14dcb68873c1b51f02b61dfab41bf1b2054fbea92bb2b607d",
            ),
            FoliaNodeBuild(
                abi = "x86_64",
                version = VERSION,
                url = "$RELEASE/node-v26.13.1-android-x86_64.zip",
                sha256 = "bda92689e4fb00c9602ac667fa2134e761a42360d8cd6b4dbeca50575875a70a",
            ),
        )
    }
}

data class FoliaNodeBuild(
    val abi: String,
    val version: String,
    val url: String,
    val sha256: String,
)
