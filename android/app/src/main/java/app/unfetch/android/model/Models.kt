package app.unfetch.android.model

import kotlinx.serialization.Serializable

@Serializable
enum class EngineKind {
    YTDLP,
    CORE,
    REMOTE
}

@Serializable
enum class ProxyMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    DIRECT("direct", "直连（不用代理）"),
    CUSTOM("custom", "自定义代理");

    companion object {
        fun fromKey(key: String): ProxyMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

@Serializable
enum class TaskStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    DONE,
    ERROR
}

@Serializable
enum class QualityPreset(val key: String, val label: String) {
    BEST("best", "最高画质"),
    P1080("1080p", "1080p"),
    P720("720p", "720p"),
    P480("480p", "480p"),
    AUDIO_MP3("audio", "仅音频 MP3");

    companion object {
        fun fromKey(key: String): QualityPreset =
            entries.firstOrNull { it.key == key } ?: BEST
    }
}

@Serializable
data class VideoInfoPreview(
    val url: String,
    val title: String,
    val uploader: String = "",
    val thumbnail: String = "",
    val durationSeconds: Int = 0,
    val extractor: String = ""
)

@Serializable
data class DownloadOptions(
    val quality: QualityPreset = QualityPreset.BEST,
    val downloadSubtitles: Boolean = false,
    val downloadPlaylist: Boolean = false,
    val forceEngine: EngineKind? = null
)

@Serializable
data class DownloadTask(
    val id: String,
    val url: String,
    val title: String = "",
    val uploader: String = "",
    val thumbnail: String = "",
    val durationSeconds: Int = 0,
    val filename: String = "",
    val filePath: String = "",
    val galleryUri: String = "",
    val engine: EngineKind = EngineKind.YTDLP,
    val protocolTag: String = "VIDEO",
    val status: TaskStatus = TaskStatus.QUEUED,
    val progress: Float = 0f, // 0f..100f
    val totalBytes: Long = 0L,
    val doneBytes: Long = 0L,
    val speedText: String = "",
    val etaSeconds: Long = -1L,
    val priority: Int = 0,
    val quality: String = QualityPreset.BEST.key,
    val downloadSubtitles: Boolean = false,
    val downloadPlaylist: Boolean = false,
    val error: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null
)

@Serializable
data class AppSettings(
    val defaultQuality: String = QualityPreset.BEST.key,
    val proxyMode: String = ProxyMode.SYSTEM.key,
    val proxy: String = "",
    val saveToGallery: Boolean = true,
    val wifiOnly: Boolean = false,
    val speedLimitKBps: Int = 0, // 0 = 不限速
    val maxConcurrent: Int = 3,
    val httpThreads: Int = 8,
    val downloadSubtitlesDefault: Boolean = false,
    val ytdlpVersion: String = "未初始化",
    val coreEnabled: Boolean = true,
    val remoteUrl: String = "", // 例如 http://192.168.1.100:19543
    val remoteToken: String = ""
)

object UrlUtils {
    private val urlRegex = Regex(
        """(https?://[^\s<>"]+|magnet:\?[^\s<>"]+|ftp://[^\s<>"]+|ed2k://[^\s<>"]+)""",
        RegexOption.IGNORE_CASE
    )

    private val videoDomains = listOf(
        "x.com", "twitter.com", "t.co", "fxtwitter.com", "vxtwitter.com",
        "youtube.com", "youtu.be", "music.youtube.com",
        "bilibili.com", "b23.tv",
        "tiktok.com", "vm.tiktok.com", "douyin.com", "v.douyin.com",
        "instagram.com", "instagr.am", "threads.net",
        "facebook.com", "fb.watch", "fb.com",
        "reddit.com", "v.redd.it",
        "twitch.tv", "clips.twitch.tv",
        "vimeo.com", "dailymotion.com", "nicovideo.jp",
        "weibo.com", "weibo.cn", "xiaohongshu.com", "xhslink.com",
        "ixigua.com", "v.qq.com", "youku.com", "iqiyi.com",
        "pinterest.com", "pin.it", "soundcloud.com", "pornhub.com"
    )

    private val directFileExtensions = listOf(
        ".zip", ".tar", ".gz", ".7z", ".rar", ".apk", ".dmg", ".exe", ".iso",
        ".pdf", ".epub", ".bin", ".img", ".deb", ".rpm", ".torrent",
        ".m3u8", ".mpd", ".meta4", ".metalink"
    )

    fun extractUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = urlRegex.find(rawText.trim()) ?: return null
        return match.value.trimEnd('.', ',', ')', ']', '!', '?', ';', '"', '\'')
    }

    fun extractAllUrls(rawText: String?): List<String> {
        if (rawText.isNullOrBlank()) return emptyList()
        return urlRegex.findAll(rawText)
            .map { it.value.trimEnd('.', ',', ')', ']', '!', '?', ';', '"', '\'') }
            .distinct()
            .toList()
    }

    fun detectEngine(url: String): EngineKind {
        val lower = url.lowercase()
        if (lower.startsWith("magnet:") || lower.startsWith("ftp://") || lower.startsWith("ed2k://") || lower.startsWith("file://")) {
            return EngineKind.CORE
        }
        val pathPart = lower.substringBefore('?').substringBefore('#')
        if (directFileExtensions.any { pathPart.endsWith(it) }) {
            return EngineKind.CORE
        }
        if (videoDomains.any { lower.contains(it) }) {
            return EngineKind.YTDLP
        }
        if (pathPart.endsWith(".mp4") || pathPart.endsWith(".mkv") || pathPart.endsWith(".mp3")) {
            return EngineKind.CORE
        }
        return EngineKind.CORE
    }

    fun detectProtocolTag(url: String, engine: EngineKind): String {
        val lower = url.lowercase()
        return when {
            engine == EngineKind.REMOTE -> "远程"
            lower.startsWith("magnet:") || lower.contains(".torrent") -> "BT"
            lower.contains(".m3u8") -> "HLS"
            lower.contains(".mpd") -> "DASH"
            lower.contains(".meta4") || lower.contains(".metalink") -> "Metalink"
            lower.startsWith("ftp://") -> "FTP"
            lower.startsWith("ed2k://") -> "ED2K"
            lower.contains("x.com") || lower.contains("twitter.com") -> "X"
            lower.contains("youtube.com") || lower.contains("youtu.be") -> "YouTube"
            lower.contains("bilibili.com") || lower.contains("b23.tv") -> "Bilibili"
            lower.contains("tiktok.com") || lower.contains("douyin.com") -> "TikTok"
            lower.contains("instagram.com") -> "Instagram"
            lower.contains("xiaohongshu.com") || lower.contains("xhslink.com") -> "小红书"
            engine == EngineKind.YTDLP -> "Video"
            else -> "HTTP"
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024 && idx < units.lastIndex) {
            value /= 1024
            idx++
        }
        return if (idx == 0) "$bytes B" else String.format("%.1f %s", value, units[idx])
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> String.format("%d:%02d:%02d", h, m, s)
            else -> String.format("%02d:%02d", m, s)
        }
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        return formatEta(seconds.toLong())
    }
}
