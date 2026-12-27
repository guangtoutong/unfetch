package app.unfetch.android.util

import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.TaskStatus
import app.unfetch.android.ui.VideoPlayerActivity
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

data class DuplicateVideoMatch(
    val duplicate: DownloadTask,
    val kept: DownloadTask,
    val reason: String,
    val fileBytes: Long
)

object DuplicateVideoCleaner {

    private const val SAMPLE_SIZE = 64 * 1024 // 64 KB

    /**
     * 安全扫描已下载的重复视频：
     * 1. 来源 URL 完全相同（忽略首尾空格与末尾斜杠）
     * 2. 文件大小完全相同 + 快速采样哈希匹配 + 完整 SHA-256 校验（零误删）
     * 每组保留最早（或文件最大）的一份，返回待删除的重复副本列表。
     */
    fun findDuplicates(tasks: List<DownloadTask>): List<DuplicateVideoMatch> {
        val candidates = tasks
            .filter {
                it.status == TaskStatus.DONE &&
                    it.filePath.isNotBlank() &&
                    VideoPlayerActivity.isVideoFile(it.filePath)
            }
            .mapNotNull { task ->
                val f = File(task.filePath)
                if (f.exists() && f.isFile && f.length() > 0L) task to f else null
            }

        if (candidates.size < 2) return emptyList()

        val keptByUrl = mutableMapOf<String, DownloadTask>()
        val keptByHash = mutableMapOf<String, DownloadTask>()
        val markedIds = mutableSetOf<String>()
        val matches = mutableListOf<DuplicateVideoMatch>()

        // 先按文件大小降序、创建时间升序，优先保留更大的完整文件或最早的一份
        val sorted = candidates.sortedWith(
            compareByDescending<Pair<DownloadTask, File>> { it.second.length() }
                .thenBy { it.first.createdAt }
        )

        val sizeCounts = sorted.groupingBy { it.second.length() }.eachCount()
        val sampleCache = mutableMapOf<String, String>()
        val fullHashCache = mutableMapOf<String, String>()

        fun keyOf(task: DownloadTask): String = "${task.engine}_${task.id}"

        // 1) 检查完全相同的来源 URL（不同文件名重复下载）
        for ((task, file) in sorted) {
            val normUrl = normalizeUrl(task.url)
            if (normUrl.isBlank()) continue
            val existing = keptByUrl[normUrl]
            if (existing == null) {
                keptByUrl[normUrl] = task
            } else if (existing.filePath != task.filePath && keyOf(task) !in markedIds) {
                markedIds += keyOf(task)
                matches += DuplicateVideoMatch(
                    duplicate = task,
                    kept = existing,
                    reason = "来源链接相同",
                    fileBytes = file.length()
                )
            }
        }

        // 2) 检查同大小文件的真实内容 SHA-256（防改名/不同镜像重复下载）
        val sampleGroups = mutableMapOf<String, MutableList<Pair<DownloadTask, File>>>()
        for ((task, file) in sorted) {
            if (keyOf(task) in markedIds) continue
            val sz = file.length()
            if ((sizeCounts[sz] ?: 0) < 2) continue
            val sampleKey = "$sz:" + sampleCache.getOrPut(file.absolutePath) { fastSampleHash(file) }
            sampleGroups.getOrPut(sampleKey) { mutableListOf() }.add(task to file)
        }

        for ((_, group) in sampleGroups) {
            if (group.size < 2) continue
            for ((task, file) in group) {
                if (keyOf(task) in markedIds) continue
                val fullHash = fullHashCache.getOrPut(file.absolutePath) { sha256(file) }
                val existing = keptByHash[fullHash]
                if (existing == null) {
                    keptByHash[fullHash] = task
                } else if (keyOf(task) !in markedIds) {
                    markedIds += keyOf(task)
                    matches += DuplicateVideoMatch(
                        duplicate = task,
                        kept = existing,
                        reason = "文件内容完全相同",
                        fileBytes = file.length()
                    )
                }
            }
        }

        return matches
    }

    private fun normalizeUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.trimEnd('/')
    }

    private fun fastSampleHash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val len = file.length()
        val buf = ByteArray(SAMPLE_SIZE)
        RandomAccessFile(file, "r").use { raf ->
            val offsets = if (len <= SAMPLE_SIZE * 3L) {
                listOf(0L)
            } else {
                listOf(0L, (len - SAMPLE_SIZE) / 2L, len - SAMPLE_SIZE)
            }
            for (off in offsets) {
                raf.seek(off)
                val n = raf.read(buf)
                if (n > 0) md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }
}
