package app.unfetch.android.engine

import android.content.Context
import android.net.ConnectivityManager
import android.os.Environment
import android.util.Log
import app.unfetch.android.data.SettingsStore
import app.unfetch.android.model.DownloadOptions
import app.unfetch.android.model.ProxyMode
import app.unfetch.android.model.QualityPreset
import app.unfetch.android.model.VideoInfoPreview
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class YtdlpProgress(
    val percent: Float,
    val etaSeconds: Long,
    val speedText: String,
    val statusLine: String
)

data class YtdlpResult(
    val file: File,
    val allFiles: List<File>,
    val title: String
)

class YtdlpEngine(
    private val context: Context,
    private val settingsStore: SettingsStore
) {
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false

    private val speedRegex = Regex("""at\s+([\d.]+\s*[KMGTP]?i?B/s)""", RegexOption.IGNORE_CASE)

    val videoOutputDir: File
        get() {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(context.filesDir, "videos")
            return File(base, "unfetch").apply { mkdirs() }
        }

    suspend fun ensureInitialized(): Result<String> = initMutex.withLock {
        if (initialized) {
            return Result.success(settingsStore.settings.value.ytdlpVersion)
        }
        withContext(Dispatchers.IO) {
            runCatching {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                initialized = true
                val ver = runCatching { YoutubeDL.getInstance().version(context.applicationContext) }
                    .getOrNull()
                    ?.ifBlank { null }
                    ?: "已就绪"
                settingsStore.update { it.copy(ytdlpVersion = ver) }
                ver
            }
        }
    }

    suspend fun updateBinary(nightly: Boolean = true): Result<String> = withContext(Dispatchers.IO) {
        ensureInitialized().onFailure { return@withContext Result.failure(it) }
        runCatching {
            val channel = if (nightly) {
                YoutubeDL.UpdateChannel._NIGHTLY
            } else {
                YoutubeDL.UpdateChannel._STABLE
            }
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, channel)
            val ver = YoutubeDL.getInstance().version(context.applicationContext) ?: "已更新"
            settingsStore.update { it.copy(ytdlpVersion = ver) }
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "已更新到 $ver"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "已是最新 ($ver)"
                else -> "当前版本: $ver"
            }
        }
    }

    /**
     * 按用户在设置里选择的代理模式解析代理：
     * - DIRECT：强制直连（返回 null，传 --proxy "" 禁止走环境变量代理）
     * - CUSTOM：使用用户手动填写的代理地址
     * - SYSTEM：自动继承 Android 系统/VPN 暴露的 HttpProxy（如 Clash Meta）
     */
    private fun resolveEffectiveProxy(): String? {
        val s = settingsStore.settings.value
        return when (ProxyMode.fromKey(s.proxyMode)) {
            ProxyMode.DIRECT -> null
            ProxyMode.CUSTOM -> s.proxy.trim().ifBlank { null }
            ProxyMode.SYSTEM -> runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val proxyInfo = cm.defaultProxy
                val host = proxyInfo?.host
                val port = proxyInfo?.port ?: -1
                if (!host.isNullOrBlank() && port > 0) "http://$host:$port" else ""
            }.getOrDefault("")
        }
    }

    private fun YoutubeDLRequest.applyProxyOption(effectiveProxy: String?) {
        when {
            effectiveProxy == null -> addOption("--proxy", "")
            effectiveProxy.isNotBlank() -> {
                Log.d("YtdlpEngine", "Using proxy: $effectiveProxy")
                addOption("--proxy", effectiveProxy)
            }
        }
    }

    /**
     * 预解析视频元数据（标题、作者、封面缩略图、时长、来源网站），不下载媒体文件。
     */
    suspend fun fetchVideoInfo(url: String): Result<VideoInfoPreview> = withContext(Dispatchers.IO) {
        ensureInitialized().onFailure { return@withContext Result.failure(it) }
        val settings = settingsStore.settings.value
        val effectiveProxy = resolveEffectiveProxy()
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--force-ipv4")
            addOption("--no-check-certificates")
            addOption("--extractor-retries", "5")
            addOption("--socket-timeout", "20")
            applyProxyOption(effectiveProxy)
        }
        runCatching {
            val info = YoutubeDL.getInstance().getInfo(request)
            VideoInfoPreview(
                url = url,
                title = info.title?.ifBlank { null } ?: url,
                uploader = info.uploader.orEmpty(),
                thumbnail = info.thumbnail.orEmpty(),
                durationSeconds = info.duration,
                extractor = info.extractorKey.orEmpty()
            )
        }
    }

    suspend fun download(
        taskId: String,
        url: String,
        options: DownloadOptions,
        onProgress: (YtdlpProgress) -> Unit
    ): Result<YtdlpResult> = withContext(Dispatchers.IO) {
        ensureInitialized().onFailure { return@withContext Result.failure(it) }

        val settings = settingsStore.settings.value
        val taskDir = File(videoOutputDir, taskId).apply { mkdirs() }
        val outputTemplate = File(taskDir, "%(title).80s [%(id)s].%(ext)s").absolutePath

        val effectiveProxy = resolveEffectiveProxy()
        val request = YoutubeDLRequest(url).apply {
            addOption("-o", outputTemplate)
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--progress")
            addOption("--continue")
            addOption("--concurrent-fragments", "8")
            addOption("--retries", "10")
            addOption("--fragment-retries", "10")
            addOption("--extractor-retries", "5")
            addOption("--socket-timeout", "20")
            addOption("--restrict-filenames")
            addOption("--force-ipv4")
            addOption("--no-check-certificates")
            addOption("--print", "after_move:UNFETCH_FILE:%(filepath)s")

            if (options.downloadPlaylist) {
                addOption("--yes-playlist")
            } else {
                addOption("--no-playlist")
            }

            if (options.downloadSubtitles) {
                addOption("--write-subs")
                addOption("--write-auto-subs")
                addOption("--sub-langs", "zh-Hans,zh-CN,zh,en.*")
                addOption("--embed-subs")
            }

            if (settings.speedLimitKBps > 0) {
                addOption("--limit-rate", "${settings.speedLimitKBps}K")
            }

            when (options.quality) {
                QualityPreset.P1080 -> {
                    addOption("-f", "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best")
                    addOption("--merge-output-format", "mp4")
                }
                QualityPreset.P720 -> {
                    addOption("-f", "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best")
                    addOption("--merge-output-format", "mp4")
                }
                QualityPreset.P480 -> {
                    addOption("-f", "bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best")
                    addOption("--merge-output-format", "mp4")
                }
                QualityPreset.AUDIO_MP3 -> {
                    addOption("-f", "bestaudio/best")
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                }
                QualityPreset.BEST -> {
                    addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best")
                    addOption("--merge-output-format", "mp4")
                }
            }

            applyProxyOption(effectiveProxy)
        }

        runCatching {
            val response = YoutubeDL.getInstance().execute(request, taskId) { progress, etaInSeconds, line ->
                val speed = speedRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                onProgress(
                    YtdlpProgress(
                        percent = if (progress >= 0f) progress.coerceIn(0f, 100f) else 0f,
                        etaSeconds = etaInSeconds,
                        speedText = speed,
                        statusLine = line
                    )
                )
            }

            val printedFiles = response.out
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("UNFETCH_FILE:") }
                .map { File(it.removePrefix("UNFETCH_FILE:").trim()) }
                .filter { it.exists() && it.isFile }
                .distinctBy { it.absolutePath }
                .toList()

            val downloadedFiles = printedFiles.ifEmpty {
                taskDir.listFiles()
                    ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                    ?.sortedByDescending { it.length() }
                    .orEmpty()
            }
            if (downloadedFiles.isEmpty()) error("下载完成但未找到输出文件")

            val movedFiles = downloadedFiles.map { src ->
                val target = File(videoOutputDir, src.name).let { candidate ->
                    if (!candidate.exists()) candidate
                    else File(videoOutputDir, "${taskId.take(6)}_${src.name}")
                }
                if (!src.renameTo(target)) {
                    src.copyTo(target, overwrite = true)
                    src.delete()
                }
                target
            }
            taskDir.deleteRecursively()

            val primaryFile = movedFiles.first()
            YtdlpResult(
                file = primaryFile,
                allFiles = movedFiles,
                title = primaryFile.nameWithoutExtension
            )
        }.onFailure { err ->
            Log.e("YtdlpEngine", "Download failed for $url", err)
            // 保留 .part 断点文件以便用户点「重试」时无缝断点续传，不再清空 taskDir
        }
    }

    fun cancel(taskId: String) {
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(taskId)
        }
    }
}
