package app.unfetch.android.data

import android.content.Context
import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.TaskStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class YtdlpTaskStore(context: Context) {
    private val file = File(context.filesDir, "ytdlp_tasks.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    @Synchronized
    fun load(): List<DownloadTask> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val list = json.decodeFromString<List<DownloadTask>>(file.readText())
            // 如果上次进程被系统杀死，残留的 DOWNLOADING/QUEUED 标记为 PAUSED 以便用户一键重试
            list.map {
                if (it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.QUEUED) {
                    it.copy(status = TaskStatus.PAUSED, speedText = "", etaSeconds = -1L)
                } else {
                    it
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(tasks: List<DownloadTask>) {
        runCatching {
            file.writeText(json.encodeToString(tasks))
        }
    }
}
