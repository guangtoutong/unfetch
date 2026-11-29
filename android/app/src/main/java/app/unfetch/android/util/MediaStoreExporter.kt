package app.unfetch.android.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File

object MediaStoreExporter {

    /**
     * 将下载完成的文件导出到系统公共目录（Movies/unfetch、Music/unfetch 或 Download/unfetch），
     * 让视频/音频立即出现在系统相册和文件管理器中。
     */
    fun exportToPublicStorage(context: Context, sourceFile: File): String? {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        val ext = sourceFile.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"

        val isVideo = mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov")
        val isAudio = mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "opus", "flac", "wav")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, relativeDir) = when {
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/unfetch"
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/unfetch"
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/unfetch"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: return null
            return try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } catch (_: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val baseDir = when {
                isVideo -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                isAudio -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            }
            val targetDir = File(baseDir, "unfetch").apply { mkdirs() }
            val targetFile = File(targetDir, sourceFile.name)
            return runCatching {
                sourceFile.copyTo(targetFile, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), arrayOf(mime), null)
                targetFile.absolutePath
            }.getOrNull()
        }
    }
}
