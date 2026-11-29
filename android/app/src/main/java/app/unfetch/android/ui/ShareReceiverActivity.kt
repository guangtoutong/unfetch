package app.unfetch.android.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unfetch.android.UnfetchApp
import app.unfetch.android.engine.DownloadCoordinator
import app.unfetch.android.model.DownloadOptions
import app.unfetch.android.model.EngineKind
import app.unfetch.android.model.QualityPreset
import app.unfetch.android.model.UrlUtils
import app.unfetch.android.model.VideoInfoPreview
import app.unfetch.android.ui.theme.UnfetchTheme
import coil.compose.AsyncImage

/**
 * 接收来自 X / 浏览器 / B站 / YouTube 的系统分享（ACTION_SEND），
 * 以半透明底部弹窗呈现，自动预解析视频封面与标题，选完画质一键扔进后台或发送到桌面端下载。
 */
class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedText = if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
        val extractedUrl = UrlUtils.extractUrl(sharedText)
        if (extractedUrl.isNullOrBlank()) {
            Toast.makeText(this, "未在分享内容中识别到有效链接", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val coordinator = (application as UnfetchApp).coordinator
        val settings = coordinator.settings.value
        val defaultQuality = QualityPreset.fromKey(settings.defaultQuality)
        val detectedEngine = UrlUtils.detectEngine(extractedUrl)
        val tag = UrlUtils.detectProtocolTag(extractedUrl, detectedEngine)
        val hasRemote = settings.remoteUrl.isNotBlank()

        setContent {
            UnfetchTheme {
                ShareBottomSheet(
                    coordinator = coordinator,
                    url = extractedUrl,
                    tag = tag,
                    defaultQuality = defaultQuality,
                    defaultSubtitles = settings.downloadSubtitlesDefault,
                    defaultEngine = detectedEngine,
                    hasRemote = hasRemote,
                    onStartDownload = { options, preview ->
                        val res = coordinator.enqueueDownload(extractedUrl, options, preview)
                        res.fold(
                            onSuccess = {
                                val msg = if (options.forceEngine == EngineKind.REMOTE) {
                                    "已发送到桌面端 unfetch"
                                } else {
                                    "已加入 unfetch 后台下载"
                                }
                                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                                finish()
                            },
                            onFailure = {
                                Toast.makeText(this, it.message ?: "添加失败", Toast.LENGTH_LONG).show()
                            }
                        )
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareBottomSheet(
    coordinator: DownloadCoordinator,
    url: String,
    tag: String,
    defaultQuality: QualityPreset,
    defaultSubtitles: Boolean,
    defaultEngine: EngineKind,
    hasRemote: Boolean,
    onStartDownload: (DownloadOptions, VideoInfoPreview?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedQuality by remember { mutableStateOf(defaultQuality) }
    var selectedEngine by remember { mutableStateOf(defaultEngine) }
    var downloadSubs by remember { mutableStateOf(defaultSubtitles) }
    var downloadPlaylist by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<VideoInfoPreview?>(null) }
    var loadingPreview by remember { mutableStateOf(defaultEngine == EngineKind.YTDLP) }

    LaunchedEffect(url) {
        if (defaultEngine == EngineKind.YTDLP) {
            loadingPreview = true
            coordinator.previewVideo(url).onSuccess { preview = it }
            loadingPreview = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("unfetch 后台下载", style = MaterialTheme.typography.titleLarge)
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = tag,
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 视频封面预览卡片（解析中或已解析出封面时展示）
                if (preview != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (preview!!.thumbnail.isNotBlank()) {
                            AsyncImage(
                                model = preview!!.thumbnail,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 88.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preview!!.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                if (preview!!.uploader.isNotBlank()) append(preview!!.uploader)
                                val dur = UrlUtils.formatDuration(preview!!.durationSeconds)
                                if (dur.isNotBlank()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(dur)
                                }
                            }
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (loadingPreview) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("下载方式", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedEngine == EngineKind.YTDLP,
                        onClick = { selectedEngine = EngineKind.YTDLP },
                        label = { Text("视频站 (yt-dlp)") }
                    )
                    FilterChip(
                        selected = selectedEngine == EngineKind.CORE,
                        onClick = { selectedEngine = EngineKind.CORE },
                        label = { Text("多线程 / BT") }
                    )
                    if (hasRemote) {
                        FilterChip(
                            selected = selectedEngine == EngineKind.REMOTE,
                            onClick = { selectedEngine = EngineKind.REMOTE },
                            label = { Text("发到桌面端") }
                        )
                    }
                }

                if (selectedEngine == EngineKind.YTDLP || selectedEngine == EngineKind.REMOTE) {
                    Spacer(Modifier.height(10.dp))
                    Text("画质 / 格式", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QualityPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedQuality == preset,
                                onClick = { selectedQuality = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                }

                if (selectedEngine == EngineKind.YTDLP) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = downloadSubs,
                            onClick = { downloadSubs = !downloadSubs },
                            label = { Text("嵌入字幕") }
                        )
                        FilterChip(
                            selected = downloadPlaylist,
                            onClick = { downloadPlaylist = !downloadPlaylist },
                            label = { Text("下载整个列表") }
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            onStartDownload(
                                DownloadOptions(
                                    quality = selectedQuality,
                                    downloadSubtitles = downloadSubs,
                                    downloadPlaylist = downloadPlaylist,
                                    forceEngine = selectedEngine
                                ),
                                preview
                            )
                        },
                        modifier = Modifier.weight(2f)
                    ) {
                        Text(if (selectedEngine == EngineKind.REMOTE) "发送到电脑下载" else "立即后台下载")
                    }
                }
            }
        }
    }
}
