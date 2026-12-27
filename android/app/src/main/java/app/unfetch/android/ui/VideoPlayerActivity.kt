package app.unfetch.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import app.unfetch.android.ui.theme.UnfetchTheme
import java.io.File

class VideoPlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PATHS = "extra_paths"
        const val EXTRA_TITLES = "extra_titles"
        const val EXTRA_START_INDEX = "extra_start_index"

        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "m4v", "3gp", "ts", "avi", "flv")

        fun isVideoFile(path: String): Boolean {
            val ext = File(path).extension.lowercase()
            return ext in VIDEO_EXTS
        }

        fun launch(context: Context, paths: List<String>, titles: List<String>, startIndex: Int) {
            if (paths.isEmpty()) return
            val intent = Intent(context, VideoPlayerActivity::class.java).apply {
                putStringArrayListExtra(EXTRA_PATHS, ArrayList(paths))
                putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                putExtra(EXTRA_START_INDEX, startIndex.coerceIn(0, paths.lastIndex))
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val paths = intent.getStringArrayListExtra(EXTRA_PATHS) ?: arrayListOf()
        val titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
        val startIdx = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, (paths.size - 1).coerceAtLeast(0))

        if (paths.isEmpty()) {
            finish()
            return
        }

        setContent {
            UnfetchTheme {
                PlaylistVideoPlayerScreen(
                    paths = paths,
                    titles = titles,
                    startIndex = startIdx,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
private fun PlaylistVideoPlayerScreen(
    paths: List<String>,
    titles: List<String>,
    startIndex: Int,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var currentIndex by remember { mutableIntStateOf(startIndex) }
    var autoNext by remember { mutableStateOf(true) }
    var showOverlay by remember { mutableStateOf(true) }
    var dragAccumulator by remember { mutableFloatStateOf(0f) }

    val currentPath = paths[currentIndex]
    val currentTitle = titles.getOrNull(currentIndex)?.takeIf { it.isNotBlank() }
        ?: File(currentPath).name

    fun goPrev() {
        if (currentIndex > 0) {
            currentIndex -= 1
        } else {
            Toast.makeText(context, "已经是第一个视频", Toast.LENGTH_SHORT).show()
        }
    }

    fun goNext(fromAuto: Boolean = false) {
        if (currentIndex < paths.lastIndex) {
            currentIndex += 1
        } else if (!fromAuto) {
            Toast.makeText(context, "已经是最后一个视频", Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(paths.size) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulator = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount },
                    onDragEnd = {
                        if (dragAccumulator < -120f) {
                            goNext()
                        } else if (dragAccumulator > 120f) {
                            goPrev()
                        }
                        dragAccumulator = 0f
                    }
                )
            }
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .clickable { showOverlay = !showOverlay },
            factory = { ctx ->
                val container = FrameLayout(ctx)
                val videoView = VideoView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ).apply {
                        gravity = android.view.Gravity.CENTER
                    }
                }
                val controller = MediaController(ctx)
                controller.setAnchorView(videoView)
                videoView.setMediaController(controller)
                videoView.setOnPreparedListener { mp ->
                    mp.isLooping = false
                    videoView.start()
                }
                videoView.setOnErrorListener { _, _, _ ->
                    Toast.makeText(ctx, "当前编码无法直接播放，可点右上角用外部播放器打开", Toast.LENGTH_SHORT).show()
                    true
                }
                container.addView(videoView)
                container.tag = videoView
                container
            },
            update = { container ->
                val videoView = container.tag as VideoView
                val file = File(currentPath)
                if (videoView.getTag(videoView.id) != currentPath) {
                    videoView.setTag(videoView.id, currentPath)
                    videoView.setOnCompletionListener {
                        if (autoNext && currentIndex < paths.lastIndex) {
                            currentIndex += 1
                        }
                    }
                    if (file.exists()) {
                        videoView.setVideoURI(Uri.fromFile(file))
                        videoView.requestFocus()
                    } else {
                        Toast.makeText(context, "文件不存在：$currentTitle", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        if (showOverlay) {
            // 顶部控制栏：标题、序号、自动连播开关、上/下一个、外部播放器、关闭
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentTitle,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${currentIndex + 1} / ${paths.size} · 左右滑动切集",
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (autoNext) Color(0xFF7C3AED) else Color.White.copy(alpha = 0.2f),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .clickable { autoNext = !autoNext }
                    ) {
                        Text(
                            text = if (autoNext) "自动连播 ON" else "自动连播 OFF",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = { openInExternalPlayer(context, currentPath) }) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "外部播放器", tint = Color.White)
                    }
                }

                if (paths.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { goPrev() },
                            enabled = currentIndex > 0
                        ) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = "上一个",
                                tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }
                        Text(
                            text = "${currentIndex + 1} / ${paths.size}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        IconButton(
                            onClick = { goNext() },
                            enabled = currentIndex < paths.lastIndex
                        ) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "下一个",
                                tint = if (currentIndex < paths.lastIndex) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openInExternalPlayer(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "文件不存在", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "video/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "选择外部播放器")) }
        .onFailure { Toast.makeText(context, "未找到外部播放器", Toast.LENGTH_SHORT).show() }
}
