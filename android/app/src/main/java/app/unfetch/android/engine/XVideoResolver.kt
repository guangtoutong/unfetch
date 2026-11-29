package app.unfetch.android.engine

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import app.unfetch.android.data.SettingsStore
import app.unfetch.android.model.ProxyMode
import app.unfetch.android.model.QualityPreset
import app.unfetch.android.model.UrlUtils
import app.unfetch.android.model.VideoInfoPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

@Serializable
private data class FxResponse(
    val code: Int = 0,
    val tweet: FxTweet? = null
)

@Serializable
private data class FxTweet(
    val id: String = "",
    val text: String = "",
    val author: FxAuthor? = null,
    val media: FxMedia? = null
)

@Serializable
private data class FxAuthor(
    val name: String = "",
    @SerialName("screen_name") val screenName: String = ""
)

@Serializable
private data class FxMedia(
    val all: List<FxMediaItem> = emptyList(),
    val videos: List<FxMediaItem> = emptyList()
)

@Serializable
private data class FxFormat(
    val url: String = "",
    val bitrate: Long = 0L,
    val container: String = "",
    val codec: String = ""
)

@Serializable
private data class FxMediaItem(
    val id: String = "",
    val url: String = "",
    @SerialName("thumbnail_url") val thumbnailUrl: String = "",
    val duration: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val type: String = "",
    val formats: List<FxFormat> = emptyList()
)

@Serializable
private data class VxResponse(
    val text: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("user_screen_name") val userScreenName: String = "",
    @SerialName("media_extended") val mediaExtended: List<VxMediaItem> = emptyList()
)

@Serializable
private data class VxMediaItem(
    val url: String = "",
    @SerialName("thumbnail_url") val thumbnailUrl: String = "",
    @SerialName("duration_millis") val durationMillis: Long = 0L,
    val type: String = ""
)

data class ResolvedXVideo(
    val directUrl: String,
    val thumbnail: String,
    val durationSeconds: Int
)

data class ResolvedXTweet(
    val tweetId: String,
    val title: String,
    val uploader: String,
    val thumbnail: String,
    val durationSeconds: Int,
    val videos: List<ResolvedXVideo>
)

data class DirectDownloadProgress(
    val percent: Float,
    val doneBytes: Long,
    val totalBytes: Long,
    val speedText: String,
    val etaSeconds: Long
)

/**
 * X (Twitter) 专用免登录高速解析与直链 MP4 下载器：
 * 优先走 api.fxtwitter.com，失败自动回退 api.vxtwitter.com，
 * 直接获取最高清 H.264 MP4 直链并用 OkHttp 支持断点续传下载，
 * 绕过 X 官方匿名 Guest Token 限流、TLS 碎分片中断与敏感标记拦截。
 */
class XVideoResolver(
    private val context: Context,
    private val settingsStore: SettingsStore
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val tweetRegex = Regex(
        """https?://(?:www\.|mobile\.)?(?:x\.com|twitter\.com|fxtwitter\.com|vxtwitter\.com)/([^/]+)/status/(\d+)""",
        RegexOption.IGNORE_CASE
    )
    private val iStatusRegex = Regex(
        """https?://(?:www\.|mobile\.)?(?:x\.com|twitter\.com)/i/status/(\d+)""",
        RegexOption.IGNORE_CASE
    )

    fun isXUrl(url: String): Boolean =
        tweetRegex.containsMatchIn(url) || iStatusRegex.containsMatchIn(url)

    private fun extractUserAndId(url: String): Pair<String, String>? {
        tweetRegex.find(url)?.let { m ->
            return m.groupValues[1] to m.groupValues[2]
        }
        iStatusRegex.find(url)?.let { m ->
            return "i" to m.groupValues[1]
        }
        return null
    }

    private fun buildClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)

        val s = settingsStore.settings.value
        when (ProxyMode.fromKey(s.proxyMode)) {
            ProxyMode.DIRECT -> builder.proxy(Proxy.NO_PROXY)
            ProxyMode.CUSTOM -> parseProxy(s.proxy.trim())?.let { builder.proxy(it) }
            ProxyMode.SYSTEM -> {
                val sysProxy = runCatching {
                    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val info = cm.defaultProxy
                    val host = info?.host
                    val port = info?.port ?: -1
                    if (!host.isNullOrBlank() && port > 0) {
                        Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
                    } else {
                        null
                    }
                }.getOrNull()
                if (sysProxy != null) builder.proxy(sysProxy)
            }
        }
        return builder.build()
    }

    private fun parseProxy(raw: String): Proxy? {
        if (raw.isBlank()) return null
        return runCatching {
            val uri = URI(if ("://" in raw) raw else "http://$raw")
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 7890
            val type = if (uri.scheme?.startsWith("socks", ignoreCase = true) == true) {
                Proxy.Type.SOCKS
            } else {
                Proxy.Type.HTTP
            }
            Proxy(type, InetSocketAddress(host, port))
        }.getOrNull()
    }

    suspend fun resolve(url: String, quality: QualityPreset = QualityPreset.BEST): Result<ResolvedXTweet> =
        withContext(Dispatchers.IO) {
            val pair = extractUserAndId(url)
                ?: return@withContext Result.failure(IllegalArgumentException("非标准 X 推文链接"))
            val (user, tweetId) = pair
            val client = buildClient()

            // 1. 优先尝试 api.fxtwitter.com
            resolveViaFx(client, user, tweetId, quality).onSuccess {
                if (it.videos.isNotEmpty()) return@withContext Result.success(it)
            }

            // 2. 自动回退 api.vxtwitter.com
            resolveViaVx(client, user, tweetId).onSuccess {
                if (it.videos.isNotEmpty()) return@withContext Result.success(it)
            }

            Result.failure(IllegalStateException("未在该推文中找到可下载的视频"))
        }

    suspend fun fetchPreview(url: String): Result<VideoInfoPreview> =
        resolve(url).map { tweet ->
            VideoInfoPreview(
                url = url,
                title = tweet.title,
                uploader = tweet.uploader,
                thumbnail = tweet.thumbnail,
                durationSeconds = tweet.durationSeconds,
                extractor = "X"
            )
        }

    private fun resolveViaFx(
        client: OkHttpClient,
        user: String,
        tweetId: String,
        quality: QualityPreset
    ): Result<ResolvedXTweet> = runCatching {
        val req = Request.Builder()
            .url("https://api.fxtwitter.com/$user/status/$tweetId")
            .header("User-Agent", "unfetch-android/0.4.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("fxtwitter HTTP ${resp.code}")
            val body = resp.body?.string() ?: error("empty fxtwitter body")
            val parsed = json.decodeFromString<FxResponse>(body)
            val tweet = parsed.tweet ?: error("missing tweet")
            val items = (tweet.media?.videos?.ifEmpty { null } ?: tweet.media?.all.orEmpty())
                .filter { it.type == "video" || it.type == "gif" }

            val videos = items.mapNotNull { item ->
                val chosenUrl = pickFxFormatUrl(item, quality) ?: return@mapNotNull null
                ResolvedXVideo(
                    directUrl = chosenUrl,
                    thumbnail = item.thumbnailUrl,
                    durationSeconds = item.duration.toInt()
                )
            }
            val uploader = tweet.author?.name?.ifBlank { null } ?: tweet.author?.screenName.orEmpty()
            val cleanText = tweet.text.replace(Regex("""\s+"""), " ").trim().take(90)
            val title = buildString {
                if (uploader.isNotBlank()) append("$uploader - ")
                append(cleanText.ifBlank { "X Video $tweetId" })
            }
            ResolvedXTweet(
                tweetId = tweetId,
                title = title,
                uploader = uploader,
                thumbnail = videos.firstOrNull()?.thumbnail.orEmpty(),
                durationSeconds = videos.firstOrNull()?.durationSeconds ?: 0,
                videos = videos
            )
        }
    }

    private fun pickFxFormatUrl(item: FxMediaItem, quality: QualityPreset): String? {
        val mp4s = item.formats
            .filter { it.container.equals("mp4", ignoreCase = true) && it.url.isNotBlank() }
            .sortedByDescending { it.bitrate }
        if (mp4s.isEmpty()) return item.url.ifBlank { null }

        return when (quality) {
            QualityPreset.P480 -> mp4s.lastOrNull { it.bitrate <= 1_000_000L }?.url ?: mp4s.last().url
            QualityPreset.P720 -> mp4s.firstOrNull { it.bitrate <= 2_500_000L }?.url ?: mp4s.first().url
            else -> mp4s.first().url
        }
    }

    private fun resolveViaVx(
        client: OkHttpClient,
        user: String,
        tweetId: String
    ): Result<ResolvedXTweet> = runCatching {
        val req = Request.Builder()
            .url("https://api.vxtwitter.com/$user/status/$tweetId")
            .header("User-Agent", "unfetch-android/0.4.0")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("vxtwitter HTTP ${resp.code}")
            val body = resp.body?.string() ?: error("empty vxtwitter body")
            val parsed = json.decodeFromString<VxResponse>(body)
            val videos = parsed.mediaExtended
                .filter { (it.type == "video" || it.type == "gif") && it.url.isNotBlank() }
                .map {
                    ResolvedXVideo(
                        directUrl = it.url,
                        thumbnail = it.thumbnailUrl,
                        durationSeconds = (it.durationMillis / 1000L).toInt()
                    )
                }
            val uploader = parsed.userName.ifBlank { parsed.userScreenName }
            val cleanText = parsed.text.replace(Regex("""\s+"""), " ").trim().take(90)
            val title = buildString {
                if (uploader.isNotBlank()) append("$uploader - ")
                append(cleanText.ifBlank { "X Video $tweetId" })
            }
            ResolvedXTweet(
                tweetId = tweetId,
                title = title,
                uploader = uploader,
                thumbnail = videos.firstOrNull()?.thumbnail.orEmpty(),
                durationSeconds = videos.firstOrNull()?.durationSeconds ?: 0,
                videos = videos
            )
        }
    }

    /**
     * 使用 OkHttp 下载 X 的直链 MP4（支持 Range 断点续传、实时网速/进度、限速与取消）。
     */
    suspend fun downloadTweetVideos(
        taskId: String,
        tweet: ResolvedXTweet,
        outputDir: File,
        onProgress: (DirectDownloadProgress) -> Unit
    ): Result<YtdlpResult> = withContext(Dispatchers.IO) {
        val client = buildClient()
        val taskDir = File(outputDir, taskId).apply { mkdirs() }
        val safeBase = sanitizeFilename(tweet.title).ifBlank { "x_${tweet.tweetId}" }
        val limitBytesPerSec = settingsStore.settings.value.speedLimitKBps.toLong() * 1024L

        runCatching {
            val savedFiles = mutableListOf<File>()
            val totalVideos = tweet.videos.size

            tweet.videos.forEachIndexed { index, video ->
                val suffix = if (totalVideos > 1) "_${index + 1}" else ""
                val partFile = File(taskDir, "${safeBase}_${tweet.tweetId}$suffix.mp4.part")
                val finalName = "${safeBase}_${tweet.tweetId}$suffix.mp4"

                downloadSingleFileWithResume(
                    client = client,
                    url = video.directUrl,
                    partFile = partFile,
                    limitBytesPerSec = limitBytesPerSec
                ) { done, total, speedBps ->
                    val singlePct = if (total > 0) (done.toDouble() / total.toDouble()) else 0.0
                    val overallPct = (((index + singlePct) / totalVideos) * 100.0).toFloat().coerceIn(0f, 100f)
                    val eta = if (speedBps > 0 && total > done) (total - done) / speedBps else -1L
                    onProgress(
                        DirectDownloadProgress(
                            percent = overallPct,
                            doneBytes = done,
                            totalBytes = total,
                            speedText = if (speedBps > 0) "${UrlUtils.formatBytes(speedBps)}/s" else "",
                            etaSeconds = eta
                        )
                    )
                }

                val destFile = File(outputDir, finalName).let { candidate ->
                    if (!candidate.exists()) candidate
                    else File(outputDir, "${taskId.take(6)}_$finalName")
                }
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                savedFiles += destFile
            }

            taskDir.deleteRecursively()
            YtdlpResult(
                file = savedFiles.first(),
                allFiles = savedFiles,
                title = tweet.title
            )
        }.onFailure { err ->
            Log.e("XVideoResolver", "Direct X download failed for ${tweet.tweetId}", err)
        }
    }

    private suspend fun downloadSingleFileWithResume(
        client: OkHttpClient,
        url: String,
        partFile: File,
        limitBytesPerSec: Long,
        onTick: (done: Long, total: Long, speedBps: Long) -> Unit
    ) {
        var existingLen = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .get()
        if (existingLen > 0L) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                if (resp.code == 416 && existingLen > 0L) {
                    return // 已完整下载
                }
                error("MP4 HTTP ${resp.code}")
            }
            val isPartial = resp.code == 206
            if (!isPartial) {
                existingLen = 0L
            }
            val contentLen = resp.body?.contentLength() ?: -1L
            val totalBytes = if (contentLen > 0L) existingLen + contentLen else -1L
            val input = resp.body?.byteStream() ?: error("empty mp4 stream")

            RandomAccessFile(partFile, "rw").use { raf ->
                raf.seek(existingLen)
                val buf = ByteArray(32 * 1024)
                var done = existingLen
                var lastTickTime = System.currentTimeMillis()
                var lastTickBytes = done
                var rateWindowStart = lastTickTime
                var rateWindowBytes = 0L

                while (coroutineContext.isActive) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    raf.write(buf, 0, read)
                    done += read
                    rateWindowBytes += read

                    // 简单限速控制
                    if (limitBytesPerSec > 0L) {
                        val elapsedMs = System.currentTimeMillis() - rateWindowStart
                        val expectedMs = (rateWindowBytes * 1000L) / limitBytesPerSec
                        if (expectedMs > elapsedMs) {
                            Thread.sleep((expectedMs - elapsedMs).coerceAtMost(250L))
                        }
                        if (elapsedMs >= 1000L) {
                            rateWindowStart = System.currentTimeMillis()
                            rateWindowBytes = 0L
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastTickTime >= 350L) {
                        val deltaBytes = done - lastTickBytes
                        val deltaMs = (now - lastTickTime).coerceAtLeast(1L)
                        val speedBps = (deltaBytes * 1000L) / deltaMs
                        onTick(done, totalBytes.coerceAtLeast(done), speedBps)
                        lastTickTime = now
                        lastTickBytes = done
                    }
                }
                if (!coroutineContext.isActive) {
                    error("已暂停")
                }
                onTick(done, totalBytes.coerceAtLeast(done), 0L)
            }
        }
    }

    private fun sanitizeFilename(raw: String): String =
        raw.replace(Regex("""[\\/:*?"<>|\r\n]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(64)
}
