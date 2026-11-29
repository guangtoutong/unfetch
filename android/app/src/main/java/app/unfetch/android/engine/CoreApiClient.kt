package app.unfetch.android.engine

import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.EngineKind
import app.unfetch.android.model.TaskStatus
import app.unfetch.android.model.UrlUtils
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
private data class CoreMetaDto(
    val title: String = "",
    val thumbnail: String = "",
    val site: String = "",
    val duration: Int = 0
)

@Serializable
private data class CoreTaskDto(
    val id: String = "",
    val url: String = "",
    val filename: String = "",
    @SerialName("save_path") val savePath: String = "",
    val type: String = "http",
    val status: String = "queued",
    @SerialName("total_bytes") val totalBytes: Long = 0L,
    @SerialName("done_bytes") val doneBytes: Long = 0L,
    val speed: Long = 0L,
    val eta: Long = -1L,
    val priority: Int = 0,
    val error: String = "",
    val metadata: CoreMetaDto? = null
)

@Serializable
private data class AddCoreTaskBody(
    val url: String,
    val threads: Int = 8,
    val proxy: String = "",
    val quality: String = ""
)

@Serializable
private data class PatchPriorityBody(
    val priority: Int
)

@Serializable
private data class PatchConfigBody(
    val proxy: String? = null,
    @SerialName("speed_limit") val speedLimit: Long? = null,
    @SerialName("max_concurrent") val maxConcurrent: Int? = null,
    @SerialName("http_threads") val httpThreads: Int? = null
)

/**
 * 既用于访问手机本地嵌入式 Go Core（127.0.0.1:19543），
 * 也用于访问桌面端远程 unfetch（如 http://192.168.1.100:19543 + Bearer Token）。
 */
class CoreApiClient(
    private val baseUrlProvider: () -> String = { "http://127.0.0.1:19543" },
    private val tokenProvider: () -> String = { "" },
    private val engineKind: EngineKind = EngineKind.CORE
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun normalizedBase(): String = baseUrlProvider().trim().trimEnd('/')

    private fun Request.Builder.withAuth(): Request.Builder {
        val token = tokenProvider().trim()
        if (token.isNotEmpty()) {
            header("Authorization", "Bearer $token")
        }
        return this
    }

    fun isHealthy(): Boolean {
        val base = normalizedBase()
        if (base.isBlank()) return false
        val req = Request.Builder().url("$base/health").get().build()
        return runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    fun streamUrlFor(taskId: String): String {
        val base = normalizedBase()
        val token = tokenProvider().trim()
        return if (token.isNotEmpty()) {
            "$base/tasks/$taskId/stream?token=$token"
        } else {
            "$base/tasks/$taskId/stream"
        }
    }

    fun listTasks(): List<DownloadTask> {
        val base = normalizedBase()
        if (base.isBlank()) return emptyList()
        val req = Request.Builder().url("$base/tasks").withAuth().get().build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val dtos = json.decodeFromString<List<CoreTaskDto>>(body)
                dtos.map { it.toDownloadTask() }
            }
        }.getOrDefault(emptyList())
    }

    fun addTask(url: String, threads: Int = 8, proxy: String = "", quality: String = ""): Result<String> = runCatching {
        val base = normalizedBase()
        require(base.isNotBlank()) { "未配置服务地址" }
        val payload = json.encodeToString(
            AddCoreTaskBody.serializer(),
            AddCoreTaskBody(url = url, threads = threads, proxy = proxy, quality = quality)
        )
        val req = Request.Builder()
            .url("$base/tasks")
            .withAuth()
            .post(payload.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("API ${resp.code}: $body")
            val dto = json.decodeFromString<CoreTaskDto>(body)
            dto.id
        }
    }

    fun pauseTask(id: String) {
        val base = normalizedBase()
        if (base.isBlank()) return
        val req = Request.Builder()
            .url("$base/tasks/$id/pause")
            .withAuth()
            .patch("{}".toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    fun resumeTask(id: String) {
        val base = normalizedBase()
        if (base.isBlank()) return
        val req = Request.Builder()
            .url("$base/tasks/$id/resume")
            .withAuth()
            .patch("{}".toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    fun setPriority(id: String, priority: Int) {
        val base = normalizedBase()
        if (base.isBlank()) return
        val payload = json.encodeToString(PatchPriorityBody.serializer(), PatchPriorityBody(priority))
        val req = Request.Builder()
            .url("$base/tasks/$id/priority")
            .withAuth()
            .patch(payload.toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    fun deleteTask(id: String, deleteFile: Boolean = false) {
        val base = normalizedBase()
        if (base.isBlank()) return
        val req = Request.Builder()
            .url("$base/tasks/$id?delete_file=$deleteFile")
            .withAuth()
            .delete()
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    fun updateConfig(
        proxy: String? = null,
        speedLimitBytesPerSec: Long? = null,
        maxConcurrent: Int? = null,
        httpThreads: Int? = null
    ) {
        val base = normalizedBase()
        if (base.isBlank()) return
        val payload = json.encodeToString(
            PatchConfigBody.serializer(),
            PatchConfigBody(
                proxy = proxy,
                speedLimit = speedLimitBytesPerSec,
                maxConcurrent = maxConcurrent,
                httpThreads = httpThreads
            )
        )
        val req = Request.Builder()
            .url("$base/config")
            .withAuth()
            .patch(payload.toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    private fun CoreTaskDto.toDownloadTask(): DownloadTask {
        val mappedStatus = when (status.lowercase()) {
            "downloading" -> TaskStatus.DOWNLOADING
            "paused" -> TaskStatus.PAUSED
            "done" -> TaskStatus.DONE
            "error" -> TaskStatus.ERROR
            else -> TaskStatus.QUEUED
        }
        val pct = when {
            mappedStatus == TaskStatus.DONE -> 100f
            totalBytes > 0 -> ((doneBytes.toDouble() / totalBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
            else -> 0f
        }
        val fullPath = if (savePath.isNotBlank() && filename.isNotBlank()) {
            File(savePath, filename).absolutePath
        } else {
            savePath
        }
        val displayTitle = metadata?.title?.ifBlank { null } ?: filename.ifBlank { url }
        return DownloadTask(
            id = id,
            url = url,
            title = displayTitle,
            thumbnail = metadata?.thumbnail.orEmpty(),
            durationSeconds = metadata?.duration ?: 0,
            filename = filename,
            filePath = fullPath,
            engine = engineKind,
            protocolTag = if (engineKind == EngineKind.REMOTE) "远程·${type.uppercase()}" else type.uppercase(),
            status = mappedStatus,
            progress = pct,
            totalBytes = totalBytes,
            doneBytes = doneBytes,
            speedText = if (speed > 0) "${UrlUtils.formatBytes(speed)}/s" else "",
            etaSeconds = eta,
            priority = priority,
            error = error
        )
    }
}
