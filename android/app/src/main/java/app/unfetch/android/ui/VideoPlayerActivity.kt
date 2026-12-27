package app.unfetch.android.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.unfetch.android.ui.theme.UnfetchError
import app.unfetch.android.ui.theme.UnfetchTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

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

        fun launchStream(context: Context, streamUrl: String, title: String = "边下边播") {
            if (streamUrl.isBlank()) return
            launch(context, listOf(streamUrl), listOf(title), 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val paths = intent.getStringArrayListExtra(EXTRA_PATHS) ?: arrayListOf()
        val titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
        val startIdx = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, (paths.size - 1).coerceAtLeast(0))

        if (paths.isEmpty()) {
            finish()
            return
        }

        setContent {
            UnfetchTheme {
                Media3PlaylistPlayerScreen(
                    initialPaths = paths,
                    initialTitles = titles,
                    startIndex = startIdx,
                    onToggleOrientation = {
                        requestedOrientation = if (
                            requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        ) {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    },
                    onClose = { finish() }
                )
            }
        }
    }
}

private val SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private enum class LoopMode(val label: String) {
    AUTO_NEXT("顺序连播"),
    REPEAT_ALL("列表循环"),
    REPEAT_ONE("单集循环"),
    STOP("播完停止");

    fun next(): LoopMode = entries[(ordinal + 1) % entries.size]
}

private enum class AspectMode(val label: String, val resizeMode: Int) {
    FIT("适应", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("铺满", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸", AspectRatioFrameLayout.RESIZE_MODE_FILL);

    fun next(): AspectMode = entries[(ordinal + 1) % entries.size]
}

private fun isRemoteUrl(pathOrUrl: String): Boolean =
    pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")

@OptIn(UnstableApi::class)
@Composable
private fun Media3PlaylistPlayerScreen(
    initialPaths: List<String>,
    initialTitles: List<String>,
    startIndex: Int,
    onToggleOrientation: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val prefs = remember { context.getSharedPreferences("unfetch_player", Context.MODE_PRIVATE) }

    val paths = remember { mutableStateListOf<String>().apply { addAll(initialPaths) } }
    val titles = remember { mutableStateListOf<String>().apply { addAll(initialTitles) } }

    var currentIndex by remember { mutableIntStateOf(startIndex.coerceIn(0, (paths.size - 1).coerceAtLeast(0))) }
    var loopMode by remember { mutableStateOf(LoopMode.AUTO_NEXT) }
    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }
    var isMuted by remember { mutableStateOf(false) }
    var speedIndex by remember { mutableIntStateOf(1) } // 1.0x
    var tempBoost2x by remember { mutableStateOf(false) }

    var showOverlay by remember { mutableStateOf(true) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var showPlaylist by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragMs by remember { mutableFloatStateOf(0f) }
    var hudHint by remember { mutableStateOf<String?>(null) }

    val currentPath = paths.getOrNull(currentIndex) ?: run {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val currentTitle = titles.getOrNull(currentIndex)?.takeIf { it.isNotBlank() }
        ?: if (isRemoteUrl(currentPath)) "边下边播流媒体" else File(currentPath).name
    val effectiveSpeed = if (tempBoost2x) 2.0f else SPEED_STEPS[speedIndex]

    fun saveProgress(path: String, pos: Long, dur: Long) {
        if (isRemoteUrl(path) || dur <= 0L) return
        val editor = prefs.edit()
        if (pos in 3000L until (dur - 4000L)) {
            editor.putLong("pos_$path", pos)
        } else {
            editor.remove("pos_$path")
        }
        editor.apply()
    }

    fun bumpOverlay() {
        showOverlay = true
        overlayTick += 1
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    // 初始化播放器监听 & 释放
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    if (dur > 0L) durationMs = dur
                } else if (state == Player.STATE_ENDED) {
                    val endedPath = paths.getOrNull(currentIndex)
                    if (endedPath != null && !isRemoteUrl(endedPath)) {
                        prefs.edit().remove("pos_$endedPath").apply()
                    }
                    when (loopMode) {
                        LoopMode.REPEAT_ONE -> {
                            exoPlayer.seekTo(0L)
                            exoPlayer.play()
                        }
                        LoopMode.AUTO_NEXT -> {
                            if (currentIndex < paths.lastIndex) {
                                currentIndex += 1
                            } else {
                                showOverlay = true
                            }
                        }
                        LoopMode.REPEAT_ALL -> {
                            currentIndex = if (currentIndex < paths.lastIndex) currentIndex + 1 else 0
                        }
                        LoopMode.STOP -> {
                            showOverlay = true
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    context,
                    "解码失败，可点右上角用外部播放器打开 (${error.errorCodeName})",
                    Toast.LENGTH_SHORT
                ).show()
                showOverlay = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            saveProgress(currentPath, exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // 切换当前视频
    LaunchedEffect(currentPath) {
        val uri = if (isRemoteUrl(currentPath)) Uri.parse(currentPath) else Uri.fromFile(File(currentPath))
        positionMs = 0L
        durationMs = 0L
        bufferedMs = 0L
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        if (!isRemoteUrl(currentPath)) {
            val saved = prefs.getLong("pos_$currentPath", 0L)
            if (saved > 3000L) {
                exoPlayer.seekTo(saved)
                hudHint = "已从 ${formatDuration(saved)} 续播"
            }
        }
        exoPlayer.volume = if (isMuted) 0f else 1f
        exoPlayer.playbackParameters = PlaybackParameters(effectiveSpeed)
        exoPlayer.play()
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(effectiveSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(effectiveSpeed)
    }

    // 周期刷新播放进度
    LaunchedEffect(exoPlayer, isDraggingSlider) {
        while (true) {
            if (!isDraggingSlider) {
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                if (dur > 0L) durationMs = dur
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            }
            delay(250)
        }
    }

    // 播放中自动隐藏控制栏
    LaunchedEffect(showOverlay, overlayTick, isPlaying, isDraggingSlider, showPlaylist) {
        if (showOverlay && isPlaying && !isDraggingSlider && !showPlaylist) {
            delay(3500)
            showOverlay = false
        }
    }

    // HUD 提示自动消失
    LaunchedEffect(hudHint) {
        if (hudHint != null && !tempBoost2x) {
            delay(950)
            hudHint = null
        }
    }

    fun seekBy(deltaMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
        val base = if (isDraggingSlider) sliderDragMs.toLong() else exoPlayer.currentPosition.coerceAtLeast(0L)
        val target = if (dur > 0L) (base + deltaMs).coerceIn(0L, dur) else (base + deltaMs).coerceAtLeast(0L)
        exoPlayer.seekTo(target)
        positionMs = target
        hudHint = if (deltaMs > 0) "+${deltaMs / 1000}s »" else "« ${deltaMs / 1000}s"
        bumpOverlay()
    }

    fun goPrev() {
        if (currentIndex > 0) {
            saveProgress(currentPath, exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
            currentIndex -= 1
            bumpOverlay()
        } else {
            Toast.makeText(context, "已经是第一个视频", Toast.LENGTH_SHORT).show()
        }
    }

    fun goNext() {
        if (currentIndex < paths.lastIndex) {
            saveProgress(currentPath, exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
            currentIndex += 1
            bumpOverlay()
        } else {
            Toast.makeText(context, "已经是最后一个视频", Toast.LENGTH_SHORT).show()
        }
    }

    fun deleteCurrentVideo() {
        if (isRemoteUrl(currentPath)) {
            Toast.makeText(context, "在线流无法直接删除", Toast.LENGTH_SHORT).show()
            return
        }
        val file = File(currentPath)
        runCatching { if (file.exists()) file.delete() }
        prefs.edit().remove("pos_$currentPath").apply()
        val removedIdx = currentIndex
        paths.removeAt(removedIdx)
        if (removedIdx < titles.size) titles.removeAt(removedIdx)
        Toast.makeText(context, "已删除：$currentTitle", Toast.LENGTH_SHORT).show()
        if (paths.isEmpty()) {
            onClose()
        } else {
            currentIndex = removedIdx.coerceAtMost(paths.lastIndex)
        }
    }

    // 手势状态
    var gestureAxis by remember { mutableIntStateOf(0) } // 0=none, 1=horizontal, 2=vertical
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var startLeftSide by remember { mutableStateOf(true) }
    var startBrightness by remember { mutableFloatStateOf(0.5f) }
    var startVolume by remember { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(currentPath) {
                detectTapGestures(
                    onTap = {
                        if (showPlaylist) {
                            showPlaylist = false
                        } else if (showOverlay) {
                            showOverlay = false
                        } else {
                            bumpOverlay()
                        }
                    },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width / 2f) {
                            seekBy(-10_000L)
                        } else {
                            seekBy(10_000L)
                        }
                    },
                    onPress = {
                        tempBoost2x = false
                        val releasedQuickly = withTimeoutOrNull(360) {
                            tryAwaitRelease()
                        }
                        if (releasedQuickly == null) {
                            tempBoost2x = true
                            hudHint = "2.0x 倍速播放中"
                            tryAwaitRelease()
                            tempBoost2x = false
                            hudHint = null
                        }
                    }
                )
            }
            .pointerInput(paths.size) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                detectDragGestures(
                    onDragStart = { startOffset ->
                        gestureAxis = 0
                        dragX = 0f
                        dragY = 0f
                        startLeftSide = startOffset.x < size.width / 2f
                        val lp = activity?.window?.attributes
                        startBrightness = if (lp != null && lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    },
                    onDragEnd = {
                        if (gestureAxis == 1 && abs(dragX) > 140f) {
                            if (dragX < 0) goNext() else goPrev()
                        }
                        gestureAxis = 0
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        if (gestureAxis == 0) {
                            if (abs(dragX) > 20f || abs(dragY) > 20f) {
                                gestureAxis = if (abs(dragX) > abs(dragY)) 1 else 2
                            }
                        }
                        if (gestureAxis == 2 && activity != null) {
                            val delta = -dragY / (size.height * 0.65f)
                            if (startLeftSide) {
                                val nextB = (startBrightness + delta).coerceIn(0.05f, 1f)
                                val lp = activity.window.attributes
                                lp.screenBrightness = nextB
                                activity.window.attributes = lp
                                hudHint = "亮度 ${(nextB * 100).roundToInt()}%"
                            } else {
                                val nextV = (startVolume + (delta * maxVol).roundToInt()).coerceIn(0, maxVol)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                isMuted = nextV == 0
                                hudHint = "音量 ${(nextV * 100 / maxVol)}%"
                            }
                        }
                    }
                )
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    resizeMode = aspectMode.resizeMode
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.resizeMode != aspectMode.resizeMode) {
                    view.resizeMode = aspectMode.resizeMode
                }
            }
        )

        // 中央 HUD 提示（双击快进/退、长按 2x、亮度/音量百分比、续播）
        hudHint?.let { hint ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
            ) {
                Text(
                    text = hint,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        }

        if (showOverlay) {
            // 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.84f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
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
                        text = "${currentIndex + 1}/${paths.size} · 左亮右音 · 长按2x · 双击±10s",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isRemoteUrl(currentPath)) {
                    IconButton(onClick = { showDeleteConfirm = true; bumpOverlay() }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除当前视频", tint = Color(0xFFFCA5A5))
                    }
                }
                if (paths.size > 1) {
                    IconButton(onClick = { showPlaylist = !showPlaylist; bumpOverlay() }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = "播放列表", tint = Color.White)
                    }
                }
                IconButton(onClick = { onToggleOrientation(); bumpOverlay() }) {
                    Icon(Icons.Default.ScreenRotation, contentDescription = "横竖屏", tint = Color.White)
                }
                IconButton(onClick = { openInExternalPlayer(context, currentPath) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "外部播放器", tint = Color.White)
                }
            }

            // 中央控制按钮：上个 / 快退10s / 播放暂停 / 快进10s / 下个
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (paths.size > 1) {
                    IconButton(onClick = { goPrev() }, enabled = currentIndex > 0) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "上一个",
                            tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                IconButton(onClick = { seekBy(-10_000L) }) {
                    Icon(Icons.Default.Replay10, contentDescription = "快退10秒", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF7C3AED).copy(alpha = 0.92f),
                    onClick = {
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                            saveProgress(currentPath, exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
                            showOverlay = true
                        } else {
                            exoPlayer.play()
                            bumpOverlay()
                        }
                    },
                    modifier = Modifier.size(62.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(onClick = { seekBy(10_000L) }) {
                    Icon(Icons.Default.Forward10, contentDescription = "快进10秒", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                if (paths.size > 1) {
                    IconButton(onClick = { goNext() }, enabled = currentIndex < paths.lastIndex) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "下一个",
                            tint = if (currentIndex < paths.lastIndex) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            // 底部控制栏：进度条 + 时间 + 静音 + 倍速 + 循环模式 + 画面比例
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                val safeDur = durationMs.coerceAtLeast(1L).toFloat()
                val displayPos = if (isDraggingSlider) sliderDragMs else positionMs.toFloat().coerceIn(0f, safeDur)

                Slider(
                    value = displayPos,
                    valueRange = 0f..safeDur,
                    onValueChange = { v ->
                        isDraggingSlider = true
                        sliderDragMs = v
                        bumpOverlay()
                    },
                    onValueChangeFinished = {
                        val target = sliderDragMs.toLong()
                        exoPlayer.seekTo(target)
                        positionMs = target
                        isDraggingSlider = false
                        bumpOverlay()
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFFA78BFA),
                        activeTrackColor = Color(0xFF7C3AED),
                        inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${formatDuration(displayPos.toLong())} / ${formatDuration(durationMs)}",
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        // 静音开关
                        IconButton(onClick = { isMuted = !isMuted; bumpOverlay() }) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isMuted) "取消静音" else "静音",
                                tint = if (isMuted) Color(0xFFFCA5A5) else Color.White
                            )
                        }
                        // 循环模式
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            onClick = {
                                loopMode = loopMode.next()
                                hudHint = loopMode.label
                                bumpOverlay()
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = if (loopMode == LoopMode.REPEAT_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                    contentDescription = loopMode.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(loopMode.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        // 画面比例
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            onClick = {
                                aspectMode = aspectMode.next()
                                hudHint = "比例：${aspectMode.label}"
                                bumpOverlay()
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Default.AspectRatio, contentDescription = "比例", tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(aspectMode.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        // 倍速
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (effectiveSpeed != 1.0f) Color(0xFF7C3AED) else Color.White.copy(alpha = 0.16f),
                            onClick = {
                                speedIndex = (speedIndex + 1) % SPEED_STEPS.size
                                hudHint = "倍速：${SPEED_STEPS[speedIndex]}x"
                                bumpOverlay()
                            }
                        ) {
                            Text(
                                text = "${effectiveSpeed}x",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // 右侧播放列表抽屉
        if (showPlaylist) {
            Surface(
                color = Color(0xEE10101D),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(280.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "播放列表 (${paths.size})",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { showPlaylist = false }) {
                            Icon(Icons.Default.Close, contentDescription = "关闭列表", tint = Color.White)
                        }
                    }
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        itemsIndexed(paths) { idx, path ->
                            val title = titles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: File(path).name
                            val active = idx == currentIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) Color(0x447C3AED) else Color.Transparent)
                                    .clickable {
                                        if (idx != currentIndex) {
                                            saveProgress(currentPath, exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
                                            currentIndex = idx
                                        }
                                        showPlaylist = false
                                        bumpOverlay()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    color = if (active) Color(0xFFA78BFA) else Color.White.copy(alpha = 0.55f),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(26.dp)
                                )
                                Text(
                                    text = title,
                                    color = if (active) Color.White else Color.White.copy(alpha = 0.82f),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除当前视频") },
            text = { Text("确定永久删除本地文件？\n$currentTitle") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    deleteCurrentVideo()
                }) {
                    Text("确认删除", color = UnfetchError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun openInExternalPlayer(context: Context, pathOrUrl: String) {
    if (isRemoteUrl(pathOrUrl)) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(pathOrUrl), "video/*")
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "选择外部播放器")) }
            .onFailure { Toast.makeText(context, "未找到外部播放器", Toast.LENGTH_SHORT).show() }
        return
    }
    val file = File(pathOrUrl)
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
