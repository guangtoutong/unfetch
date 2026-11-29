package app.unfetch.android.engine

import android.content.Context
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * 托管嵌入的 Go 下载引擎（libunfetch_core.so，监听 127.0.0.1:19543）。
 * 负责 HTTP 多线程分片、BT/磁力链接、HLS/DASH/Metalink、FTP/ed2k。
 */
class CoreDaemonManager(
    private val context: Context,
    private val apiClient: CoreApiClient,
    private val scope: CoroutineScope
) {
    private var process: Process? = null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    val downloadDir: File
        get() {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.filesDir, "downloads")
            return File(base, "unfetch").apply { mkdirs() }
        }

    fun startIfNeeded() {
        scope.launch(Dispatchers.IO) {
            if (apiClient.isHealthy()) {
                _isRunning.value = true
                return@launch
            }
            val existing = process
            if (existing != null && existing.isAlive) {
                waitForHealthy()
                return@launch
            }
            launchBinary()
        }
    }

    fun restart() {
        scope.launch(Dispatchers.IO) {
            stopSync()
            delay(300)
            launchBinary()
        }
    }

    fun stopSync() {
        runCatching { process?.destroy() }
        process = null
        _isRunning.value = false
    }

    private suspend fun launchBinary() {
        val bin = File(context.applicationInfo.nativeLibraryDir, "libunfetch_core.so")
        if (!bin.exists()) {
            _lastError.value = "未找到 Go Core 二进制 (${bin.absolutePath})"
            _isRunning.value = false
            return
        }
        try {
            val pb = ProcessBuilder(bin.absolutePath)
                .directory(context.filesDir)
                .redirectErrorStream(true)
            val env = pb.environment()
            env["HOME"] = context.filesDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            env["UNFETCH_DOWNLOAD_DIR"] = downloadDir.absolutePath

            val proc = pb.start()
            process = proc
            _lastError.value = null

            // 后台消费 stdout 防止管道阻塞
            scope.launch(Dispatchers.IO) {
                runCatching {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            Log.d("unfetch-core", line)
                        }
                    }
                }
                _isRunning.value = false
            }

            waitForHealthy()
        } catch (t: Throwable) {
            Log.e("CoreDaemonManager", "Failed to start libunfetch_core.so", t)
            _lastError.value = t.message
            _isRunning.value = false
        }
    }

    private suspend fun waitForHealthy() {
        repeat(25) {
            if (apiClient.isHealthy()) {
                _isRunning.value = true
                return
            }
            delay(200)
        }
        _isRunning.value = apiClient.isHealthy()
    }
}
