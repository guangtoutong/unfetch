package app.unfetch.android.engine

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import app.unfetch.android.data.SettingsStore
import app.unfetch.android.data.YtdlpTaskStore
import app.unfetch.android.model.AppSettings
import app.unfetch.android.model.DownloadOptions
import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.EngineKind
import app.unfetch.android.model.ProxyMode
import app.unfetch.android.model.QualityPreset
import app.unfetch.android.model.TaskStatus
import app.unfetch.android.model.UrlUtils
import app.unfetch.android.model.VideoInfoPreview
import app.unfetch.android.service.DownloadForegroundService
import app.unfetch.android.ui.MainActivity
import app.unfetch.android.util.MediaStoreExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadCoordinator(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsStore = SettingsStore(context)
    private val ytdlpTaskStore = YtdlpTaskStore(context)

    val coreApi = CoreApiClient(
        baseUrlProvider = { "http://127.0.0.1:19543" },
        tokenProvider = { "" },
        engineKind = EngineKind.CORE
    )
    val remoteApi = CoreApiClient(
        baseUrlProvider = { settingsStore.settings.value.remoteUrl },
        tokenProvider = { settingsStore.settings.value.remoteToken },
        engineKind = EngineKind.REMOTE
    )

    val coreDaemon = CoreDaemonManager(context, coreApi, scope)
    val ytdlpEngine = YtdlpEngine(context, settingsStore)
    val xVideoResolver = XVideoResolver(context, settingsStore)

    private val _ytdlpTasks = MutableStateFlow(ytdlpTaskStore.load())
    private val _coreTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    private val _remoteTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    private val _remoteConnected = MutableStateFlow(false)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val exportedCoreIds = ConcurrentHashMap.newKeySet<String>()

    private val _isUpdatingYtdlp = MutableStateFlow(false)
    val isUpdatingYtdlp: StateFlow<Boolean> = _isUpdatingYtdlp.asStateFlow()

    val tasks: StateFlow<List<DownloadTask>> = combine(_ytdlpTasks, _coreTasks) { yt, core ->
        (yt + core).sortedByDescending { it.createdAt }
    }.stateIn(scope, SharingStarted.Eagerly, _ytdlpTasks.value)

    val remoteTasks: StateFlow<List<DownloadTask>> = _remoteTasks.asStateFlow()
    val remoteConnected: StateFlow<Boolean> = _remoteConnected.asStateFlow()
    val settings: StateFlow<AppSettings> = settingsStore.settings
    val coreRunning: StateFlow<Boolean> = coreDaemon.isRunning

    init {
        scope.launch {
            ytdlpEngine.ensureInitialized()
        }
        if (settingsStore.settings.value.coreEnabled) {
            coreDaemon.startIfNeeded()
        }
        startPollers()
    }

    private fun startPollers() {
        // 本地 Go Core 轮询
        scope.launch {
            while (true) {
                if (coreDaemon.isRunning.value) {
                    val list = coreApi.listTasks()
                    _coreTasks.value = list
                    list.filter { it.status == TaskStatus.DONE && it.filePath.isNotBlank() }
                        .forEach { task ->
                            if (exportedCoreIds.add(task.id)) {
                                val file = File(task.filePath)
                                if (file.exists() && file.isFile) {
                                    if (settingsStore.settings.value.saveToGallery) {
                                        MediaStoreExporter.exportToPublicStorage(context, file)
                                    }
                                    showCompletionNotification(task)
                                }
                            }
                        }
                }
                delay(1200)
            }
        }

        // 远程桌面端 unfetch 轮询（配置了 remoteUrl 时启用）
        scope.launch {
            while (true) {
                val remoteUrl = settingsStore.settings.value.remoteUrl.trim()
                if (remoteUrl.isNotBlank()) {
                    val ok = remoteApi.isHealthy()
                    _remoteConnected.value = ok
                    if (ok) {
                        _remoteTasks.value = remoteApi.listTasks()
                    }
                } else {
                    _remoteConnected.value = false
                    if (_remoteTasks.value.isNotEmpty()) _remoteTasks.value = emptyList()
                }
                delay(2500)
            }
        }
    }

    fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun checkWifiGuard(): String? {
        if (settingsStore.settings.value.wifiOnly && !isWifiConnected()) {
            return "已开启「仅 Wi-Fi 下载」，当前处于移动网络"
        }
        return null
    }

    fun ensureForegroundService() {
        val intent = Intent(context, DownloadForegroundService::class.java).apply {
            action = DownloadForegroundService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    suspend fun previewVideo(url: String): Result<VideoInfoPreview> {
        if (xVideoResolver.isXUrl(url)) {
            val fast = xVideoResolver.fetchPreview(url)
            if (fast.isSuccess) return fast
        }
        return ytdlpEngine.fetchVideoInfo(url)
    }

    fun enqueueBatch(
        rawText: String,
        options: DownloadOptions = DownloadOptions(
            quality = QualityPreset.fromKey(settingsStore.settings.value.defaultQuality),
            downloadSubtitles = settingsStore.settings.value.downloadSubtitlesDefault
        )
    ): Result<Int> {
        val urls = UrlUtils.extractAllUrls(rawText)
        if (urls.isEmpty()) return Result.failure(IllegalArgumentException("未识别到有效链接"))
        if (options.forceEngine != EngineKind.REMOTE) {
            checkWifiGuard()?.let { return Result.failure(IllegalStateException(it)) }
        }
        var count = 0
        for (url in urls) {
            if (enqueueDownload(url, options).isSuccess) count++
        }
        return Result.success(count)
    }

    fun enqueueDownload(
        rawUrl: String,
        options: DownloadOptions = DownloadOptions(
            quality = QualityPreset.fromKey(settingsStore.settings.value.defaultQuality),
            downloadSubtitles = settingsStore.settings.value.downloadSubtitlesDefault
        ),
        preview: VideoInfoPreview? = null
    ): Result<String> {
        val url = UrlUtils.extractUrl(rawUrl) ?: rawUrl.trim()
        if (url.isBlank()) return Result.failure(IllegalArgumentException("链接不能为空"))

        val engine = options.forceEngine ?: UrlUtils.detectEngine(url)

        // 发送到远程桌面端不消耗手机流量，直接走 Remote API
        if (engine == EngineKind.REMOTE) {
            val remoteUrl = settingsStore.settings.value.remoteUrl.trim()
            if (remoteUrl.isBlank()) {
                return Result.failure(IllegalStateException("请先在「设置」中配置桌面端 unfetch 地址"))
            }
            scope.launch {
                val res = remoteApi.addTask(
                    url = url,
                    threads = settingsStore.settings.value.httpThreads,
                    quality = options.quality.key
                )
                if (res.isSuccess) {
                    _remoteTasks.value = remoteApi.listTasks()
                }
            }
            return Result.success("remote-queued")
        }

        checkWifiGuard()?.let { return Result.failure(IllegalStateException(it)) }
        ensureForegroundService()

        return if (engine == EngineKind.YTDLP) {
            // URL 去重：避免同一链接被重复分享/粘贴导致重复下载
            val normalizedUrl = url.substringBefore("?s=").trimEnd('/')
            val existing = _ytdlpTasks.value.firstOrNull {
                it.url.substringBefore("?s=").trimEnd('/') == normalizedUrl
            }
            if (existing != null) {
                return when (existing.status) {
                    TaskStatus.DOWNLOADING, TaskStatus.QUEUED ->
                        Result.failure(IllegalStateException("该链接已在下载队列中"))
                    TaskStatus.DONE ->
                        Result.failure(IllegalStateException("该视频已下载完成，无需重复下载"))
                    TaskStatus.PAUSED, TaskStatus.ERROR -> {
                        resumeOrRetry(existing)
                        Result.success(existing.id)
                    }
                }
            }

            val id = UUID.randomUUID().toString()
            val task = DownloadTask(
                id = id,
                url = url,
                title = preview?.title?.ifBlank { null } ?: url,
                uploader = preview?.uploader.orEmpty(),
                thumbnail = preview?.thumbnail.orEmpty(),
                durationSeconds = preview?.durationSeconds ?: 0,
                engine = EngineKind.YTDLP,
                protocolTag = UrlUtils.detectProtocolTag(url, EngineKind.YTDLP),
                status = TaskStatus.QUEUED,
                quality = options.quality.key,
                downloadSubtitles = options.downloadSubtitles,
                downloadPlaylist = options.downloadPlaylist
            )
            updateYtdlpTasks { listOf(task) + it }
            launchYtdlpTask(task, options)
            Result.success(id)
        } else {
            val s = settingsStore.settings.value
            scope.launch {
                if (!coreDaemon.isRunning.value) {
                    coreDaemon.startIfNeeded()
                    delay(1200)
                }
                val res = coreApi.addTask(url = url, threads = s.httpThreads, proxy = effectiveCoreProxy())
                if (res.isFailure) {
                    val fallbackId = UUID.randomUUID().toString()
                    val task = DownloadTask(
                        id = fallbackId,
                        url = url,
                        title = url,
                        engine = EngineKind.YTDLP,
                        protocolTag = UrlUtils.detectProtocolTag(url, EngineKind.YTDLP),
                        status = TaskStatus.QUEUED,
                        quality = options.quality.key,
                        downloadSubtitles = options.downloadSubtitles,
                        downloadPlaylist = options.downloadPlaylist
                    )
                    updateYtdlpTasks { listOf(task) + it }
                    launchYtdlpTask(task, options)
                } else {
                    _coreTasks.value = coreApi.listTasks()
                }
            }
            Result.success("core-queued")
        }
    }

    /**
     * 导入本地 .torrent 文件交给 Go Core 下载。
     */
    fun importTorrentUri(uri: Uri): Result<String> {
        checkWifiGuard()?.let { return Result.failure(IllegalStateException(it)) }
        return runCatching {
            val dir = File(context.filesDir, "torrents").apply { mkdirs() }
            val dest = File(dir, "import_${System.currentTimeMillis()}.torrent")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: error("无法读取种子文件")

            ensureForegroundService()
            scope.launch {
                if (!coreDaemon.isRunning.value) {
                    coreDaemon.startIfNeeded()
                    delay(1200)
                }
                coreApi.addTask(
                    url = dest.absolutePath,
                    threads = settingsStore.settings.value.httpThreads,
                    proxy = settingsStore.settings.value.proxy.trim()
                )
                _coreTasks.value = coreApi.listTasks()
            }
            dest.name
        }
    }

    private fun launchYtdlpTask(task: DownloadTask, options: DownloadOptions) {
        // 防抖：同一任务已在运行则不重复拉起进程
        if (activeJobs[task.id]?.isActive == true) return
        val job = scope.launch {
            mutateYtdlpTask(task.id) {
                it.copy(status = TaskStatus.DOWNLOADING, error = "", speedText = "解析中...")
            }

            // X (Twitter) 推文且非仅音频 MP3 模式时，优先走 fxtwitter/vxtwitter 直链 MP4 高速通道（免登录、绕过限流）
            var result: Result<YtdlpResult>? = null
            if (xVideoResolver.isXUrl(task.url) && options.quality != QualityPreset.AUDIO_MP3) {
                val resolved = xVideoResolver.resolve(task.url, options.quality)
                if (resolved.isSuccess) {
                    val tweet = resolved.getOrThrow()
                    mutateYtdlpTask(task.id) { current ->
                        current.copy(
                            title = tweet.title.ifBlank { current.title },
                            uploader = tweet.uploader.ifBlank { current.uploader },
                            thumbnail = tweet.thumbnail.ifBlank { current.thumbnail },
                            durationSeconds = if (tweet.durationSeconds > 0) tweet.durationSeconds else current.durationSeconds,
                            speedText = "直连 MP4 下载中..."
                        )
                    }
                    val directRes = xVideoResolver.downloadTweetVideos(
                        taskId = task.id,
                        tweet = tweet,
                        outputDir = ytdlpEngine.videoOutputDir
                    ) { prog ->
                        mutateYtdlpTask(task.id) { current ->
                            current.copy(
                                status = TaskStatus.DOWNLOADING,
                                progress = prog.percent,
                                doneBytes = prog.doneBytes,
                                totalBytes = prog.totalBytes,
                                speedText = prog.speedText.ifBlank { current.speedText },
                                etaSeconds = prog.etaSeconds
                            )
                        }
                    }
                    if (directRes.isSuccess) {
                        result = directRes
                    } else if (_ytdlpTasks.value.firstOrNull { it.id == task.id }?.status == TaskStatus.PAUSED) {
                        activeJobs.remove(task.id)
                        return@launch
                    }
                }
            }

            // 非 X 链接或直链通道未命中时，无缝回退 yt-dlp 引擎
            if (result == null) {
                if (task.thumbnail.isBlank()) {
                    launch {
                        ytdlpEngine.fetchVideoInfo(task.url).onSuccess { info ->
                            mutateYtdlpTask(task.id) { current ->
                                current.copy(
                                    title = if (current.title == current.url) info.title else current.title,
                                    uploader = info.uploader.ifBlank { current.uploader },
                                    thumbnail = info.thumbnail.ifBlank { current.thumbnail },
                                    durationSeconds = if (info.durationSeconds > 0) info.durationSeconds else current.durationSeconds
                                )
                            }
                        }
                    }
                }

                result = ytdlpEngine.download(task.id, task.url, options) { prog ->
                    mutateYtdlpTask(task.id) { current ->
                        current.copy(
                            status = TaskStatus.DOWNLOADING,
                            progress = if (prog.percent > 0f) prog.percent else current.progress,
                            etaSeconds = prog.etaSeconds,
                            speedText = prog.speedText.ifBlank { current.speedText }
                        )
                    }
                }
            }

            result.onSuccess { res ->
                val galleryUri = if (settingsStore.settings.value.saveToGallery) {
                    res.allFiles
                        .mapNotNull { MediaStoreExporter.exportToPublicStorage(context, it) }
                        .firstOrNull()
                        .orEmpty()
                } else {
                    ""
                }
                val totalLen = res.allFiles.sumOf { it.length() }
                var finishedTask: DownloadTask? = null
                mutateYtdlpTask(task.id) {
                    val updated = it.copy(
                        title = if (it.title == it.url) res.title else it.title,
                        filename = res.file.name,
                        filePath = res.file.absolutePath,
                        galleryUri = galleryUri,
                        totalBytes = totalLen,
                        doneBytes = totalLen,
                        progress = 100f,
                        speedText = "",
                        etaSeconds = -1L,
                        status = TaskStatus.DONE,
                        finishedAt = System.currentTimeMillis()
                    )
                    finishedTask = updated
                    updated
                }
                finishedTask?.let { showCompletionNotification(it) }
            }.onFailure { err ->
                mutateYtdlpTask(task.id) { current ->
                    if (current.status == TaskStatus.PAUSED) {
                        current
                    } else {
                        current.copy(
                            status = TaskStatus.ERROR,
                            speedText = "",
                            etaSeconds = -1L,
                            error = err.message?.take(220) ?: "下载失败"
                        )
                    }
                }
            }
            activeJobs.remove(task.id)
        }
        activeJobs[task.id] = job
    }

    fun pauseOrCancel(task: DownloadTask) {
        when (task.engine) {
            EngineKind.CORE -> scope.launch {
                coreApi.pauseTask(task.id)
                _coreTasks.value = coreApi.listTasks()
            }
            EngineKind.REMOTE -> scope.launch {
                remoteApi.pauseTask(task.id)
                _remoteTasks.value = remoteApi.listTasks()
            }
            EngineKind.YTDLP -> {
                mutateYtdlpTask(task.id) {
                    it.copy(status = TaskStatus.PAUSED, speedText = "", etaSeconds = -1L)
                }
                ytdlpEngine.cancel(task.id)
                activeJobs.remove(task.id)?.cancel()
            }
        }
    }

    fun resumeOrRetry(task: DownloadTask) {
        when (task.engine) {
            EngineKind.CORE -> {
                ensureForegroundService()
                scope.launch {
                    coreApi.resumeTask(task.id)
                    _coreTasks.value = coreApi.listTasks()
                }
            }
            EngineKind.REMOTE -> scope.launch {
                remoteApi.resumeTask(task.id)
                _remoteTasks.value = remoteApi.listTasks()
            }
            EngineKind.YTDLP -> {
                ensureForegroundService()
                launchYtdlpTask(
                    task,
                    DownloadOptions(
                        quality = QualityPreset.fromKey(task.quality),
                        downloadSubtitles = task.downloadSubtitles,
                        downloadPlaylist = task.downloadPlaylist
                    )
                )
            }
        }
    }

    fun prioritizeTask(task: DownloadTask) {
        val nextPriority = if (task.priority >= 2) 0 else 2
        when (task.engine) {
            EngineKind.CORE -> scope.launch {
                coreApi.setPriority(task.id, nextPriority)
                _coreTasks.value = coreApi.listTasks()
            }
            EngineKind.REMOTE -> scope.launch {
                remoteApi.setPriority(task.id, nextPriority)
                _remoteTasks.value = remoteApi.listTasks()
            }
            EngineKind.YTDLP -> Unit
        }
    }

    fun deleteTask(task: DownloadTask, deleteFile: Boolean = false) {
        when (task.engine) {
            EngineKind.CORE -> scope.launch {
                coreApi.deleteTask(task.id, deleteFile)
                _coreTasks.value = coreApi.listTasks()
            }
            EngineKind.REMOTE -> scope.launch {
                remoteApi.deleteTask(task.id, deleteFile)
                _remoteTasks.value = remoteApi.listTasks()
            }
            EngineKind.YTDLP -> {
                ytdlpEngine.cancel(task.id)
                activeJobs.remove(task.id)?.cancel()
                if (deleteFile && task.filePath.isNotBlank()) {
                    runCatching { File(task.filePath).delete() }
                }
                updateYtdlpTasks { list -> list.filterNot { it.id == task.id } }
            }
        }
    }

    fun pauseAll() {
        tasks.value
            .filter { it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.QUEUED }
            .forEach { pauseOrCancel(it) }
    }

    fun resumeAll() {
        tasks.value
            .filter { it.status == TaskStatus.PAUSED || it.status == TaskStatus.ERROR }
            .forEach { resumeOrRetry(it) }
    }

    fun clearCompleted() {
        tasks.value
            .filter { it.status == TaskStatus.DONE }
            .forEach { deleteTask(it, deleteFile = false) }
    }

    fun streamUrlFor(task: DownloadTask): String? = when (task.engine) {
        EngineKind.CORE -> coreApi.streamUrlFor(task.id)
        EngineKind.REMOTE -> remoteApi.streamUrlFor(task.id)
        EngineKind.YTDLP -> null
    }

    fun effectiveCoreProxy(): String {
        val s = settingsStore.settings.value
        return when (ProxyMode.fromKey(s.proxyMode)) {
            ProxyMode.DIRECT -> ""
            ProxyMode.CUSTOM -> s.proxy.trim()
            ProxyMode.SYSTEM -> runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val proxyInfo = cm.defaultProxy
                val host = proxyInfo?.host
                val port = proxyInfo?.port ?: -1
                if (!host.isNullOrBlank() && port > 0) "http://$host:$port" else ""
            }.getOrDefault("")
        }
    }

    fun syncCoreConfig() {
        val s = settingsStore.settings.value
        val coreProxy = effectiveCoreProxy()
        scope.launch {
            if (coreDaemon.isRunning.value) {
                coreApi.updateConfig(
                    proxy = coreProxy,
                    speedLimitBytesPerSec = s.speedLimitKBps.toLong() * 1024L,
                    maxConcurrent = s.maxConcurrent,
                    httpThreads = s.httpThreads
                )
            }
        }
    }

    fun testRemoteConnection(onResult: (Boolean) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val ok = remoteApi.isHealthy()
            _remoteConnected.value = ok
            if (ok) {
                _remoteTasks.value = remoteApi.listTasks()
            }
            launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    suspend fun updateYtdlpBinary(): Result<String> {
        if (_isUpdatingYtdlp.value) return Result.success("正在更新中...")
        _isUpdatingYtdlp.value = true
        return try {
            ytdlpEngine.updateBinary(nightly = true)
        } finally {
            _isUpdatingYtdlp.value = false
        }
    }

    private fun showCompletionNotification(task: DownloadTask) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            val file = File(task.filePath)
            val contentIntent = if (file.exists()) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(context, MainActivity::class.java)
            }

            val pending = PendingIntent.getActivity(
                context,
                task.id.hashCode(),
                contentIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(context, DownloadForegroundService.CHANNEL_DONE_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("下载完成 · ${task.protocolTag}")
                .setContentText(task.title.ifBlank { task.filename })
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()

            nm.notify(task.id.hashCode(), notification)
        }
    }

    private fun updateYtdlpTasks(transform: (List<DownloadTask>) -> List<DownloadTask>) {
        val next = transform(_ytdlpTasks.value)
        _ytdlpTasks.value = next
        ytdlpTaskStore.save(next)
    }

    private fun mutateYtdlpTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        updateYtdlpTasks { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }
}
