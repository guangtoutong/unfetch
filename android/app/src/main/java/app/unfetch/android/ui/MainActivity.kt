package app.unfetch.android.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.unfetch.android.BuildConfig
import app.unfetch.android.UnfetchApp
import app.unfetch.android.engine.DownloadCoordinator
import app.unfetch.android.model.AppSettings
import app.unfetch.android.model.DownloadOptions
import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.EngineKind
import app.unfetch.android.model.ProxyMode
import app.unfetch.android.model.QualityPreset
import app.unfetch.android.model.TaskStatus
import app.unfetch.android.model.UrlUtils
import app.unfetch.android.model.VideoInfoPreview
import app.unfetch.android.ui.theme.UnfetchError
import app.unfetch.android.ui.theme.UnfetchSuccess
import app.unfetch.android.ui.theme.UnfetchTheme
import app.unfetch.android.util.DuplicateVideoCleaner
import app.unfetch.android.util.DuplicateVideoMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.unfetch.android.ui.theme.UnfetchWarning
import app.unfetch.android.util.UpdateChecker
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val coordinator = (application as UnfetchApp).coordinator

        setContent {
            UnfetchTheme {
                UnfetchMainScreen(coordinator = coordinator)
            }
        }
    }
}

private enum class TaskFilter(val label: String) {
    ALL("全部"),
    ACTIVE("下载中"),
    DONE("已完成"),
    ERROR("失败")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnfetchMainScreen(coordinator: DownloadCoordinator) {
    val context = LocalContext.current
    val tasks by coordinator.tasks.collectAsState()
    val remoteTasks by coordinator.remoteTasks.collectAsState()
    val remoteConnected by coordinator.remoteConnected.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val coreRunning by coordinator.coreRunning.collectAsState()
    val isUpdatingYtdlp by coordinator.isUpdatingYtdlp.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf(TaskFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }
    var pendingDeleteTask by remember { mutableStateOf<DownloadTask?>(null) }
    var duplicateMatches by remember { mutableStateOf<List<DuplicateVideoMatch>?>(null) }
    var scanningDuplicates by remember { mutableStateOf(false) }
    val mainScope = rememberCoroutineScope()

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // 选择本地 .torrent 种子文件
    val torrentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coordinator.importTorrentUri(uri).fold(
                onSuccess = { Toast.makeText(context, "已导入种子并开始下载", Toast.LENGTH_SHORT).show() },
                onFailure = { Toast.makeText(context, it.message ?: "导入失败", Toast.LENGTH_LONG).show() }
            )
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val filteredTasks = remember(tasks, filter) {
        when (filter) {
            TaskFilter.ALL -> tasks
            TaskFilter.ACTIVE -> tasks.filter {
                it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.QUEUED || it.status == TaskStatus.PAUSED
            }
            TaskFilter.DONE -> tasks.filter { it.status == TaskStatus.DONE }
            TaskFilter.ERROR -> tasks.filter { it.status == TaskStatus.ERROR }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("unfetch", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        val isOnline = if (currentTab == 1) remoteConnected else coreRunning
                        val badgeText = when {
                            currentTab == 1 && remoteConnected -> "桌面端已连"
                            currentTab == 1 -> "未连接桌面"
                            coreRunning -> "Core 在线"
                            else -> "Core 启动中"
                        }
                        Surface(
                            color = (if (isOnline) UnfetchSuccess else UnfetchWarning).copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    modifier = Modifier.size(6.dp).clip(CircleShape),
                                    color = if (isOnline) UnfetchSuccess else UnfetchWarning
                                ) {}
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isOnline) UnfetchSuccess else UnfetchWarning
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (currentTab == 0) {
                        val hasPausedOrError = tasks.any {
                            it.status == TaskStatus.PAUSED || it.status == TaskStatus.ERROR
                        }
                        val hasActive = tasks.any {
                            it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.QUEUED
                        }
                        if (hasPausedOrError) {
                            TextButton(onClick = {
                                coordinator.resumeAll()
                                Toast.makeText(context, "已全部开始下载", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "全部开始", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("全部开始")
                            }
                        } else if (hasActive) {
                            TextButton(onClick = {
                                coordinator.pauseAll()
                                Toast.makeText(context, "已全部暂停", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Default.Pause, contentDescription = "全部暂停", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("全部暂停")
                            }
                        }
                        Box {
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                            }
                            DropdownMenu(
                                expanded = showTopMenu,
                                onDismissRequest = { showTopMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("全部开始 / 重试") },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                    onClick = {
                                        showTopMenu = false
                                        coordinator.resumeAll()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("全部暂停") },
                                    leadingIcon = { Icon(Icons.Default.Pause, null) },
                                    onClick = {
                                        showTopMenu = false
                                        coordinator.pauseAll()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("导入 .torrent 种子") },
                                    leadingIcon = { Icon(Icons.Default.FileOpen, null) },
                                    onClick = {
                                        showTopMenu = false
                                        torrentPicker.launch(arrayOf("application/x-bittorrent", "*/*"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (scanningDuplicates) "正在扫描重复视频…" else "清理重复视频") },
                                    leadingIcon = { Icon(Icons.Default.DeleteSweep, null) },
                                    enabled = !scanningDuplicates,
                                    onClick = {
                                        showTopMenu = false
                                        scanningDuplicates = true
                                        mainScope.launch {
                                            val found = withContext(Dispatchers.IO) {
                                                DuplicateVideoCleaner.findDuplicates(tasks)
                                            }
                                            scanningDuplicates = false
                                            if (found.isEmpty()) {
                                                Toast.makeText(context, "未发现重复视频", Toast.LENGTH_SHORT).show()
                                            } else {
                                                duplicateMatches = found
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("清空已完成记录") },
                                    leadingIcon = { Icon(Icons.Default.DeleteSweep, null) },
                                    onClick = {
                                        showTopMenu = false
                                        coordinator.clearCompleted()
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            if (currentTab == 0 || (currentTab == 1 && remoteConnected)) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "添加下载")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Default.Download, contentDescription = "下载") },
                    label = { Text("下载 (${tasks.size})") }
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Default.Computer, contentDescription = "远程") },
                    label = { Text("远程 (${remoteTasks.size})") }
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                    label = { Text("设置") }
                )
            }
        }
    ) { padding ->
        when (currentTab) {
            0 -> LocalTasksTab(
                modifier = Modifier.fillMaxSize().padding(padding),
                filter = filter,
                onFilterChange = { filter = it },
                tasks = filteredTasks,
                coordinator = coordinator,
                onRequestDelete = { pendingDeleteTask = it }
            )
            1 -> RemoteTasksTab(
                modifier = Modifier.fillMaxSize().padding(padding),
                remoteUrl = settings.remoteUrl,
                remoteConnected = remoteConnected,
                remoteTasks = remoteTasks,
                coordinator = coordinator,
                onGoSettings = { currentTab = 2 },
                onRequestDelete = { pendingDeleteTask = it }
            )
            else -> SettingsScreen(
                modifier = Modifier.fillMaxSize().padding(padding),
                coordinator = coordinator,
                settings = settings,
                coreRunning = coreRunning,
                remoteConnected = remoteConnected,
                isUpdatingYtdlp = isUpdatingYtdlp
            )
        }
    }

    if (showAddDialog) {
        AddTaskDialog(
            coordinator = coordinator,
            defaultQuality = QualityPreset.fromKey(settings.defaultQuality),
            defaultSubtitles = settings.downloadSubtitlesDefault,
            defaultEngine = if (currentTab == 1 && settings.remoteUrl.isNotBlank()) EngineKind.REMOTE else null,
            hasRemote = settings.remoteUrl.isNotBlank(),
            onDismiss = { showAddDialog = false },
            onConfirm = { rawText, options, preview ->
                val urls = UrlUtils.extractAllUrls(rawText)
                val result = if (urls.size > 1) {
                    coordinator.enqueueBatch(rawText, options).map { "已批量加入 $it 个下载任务" }
                } else {
                    coordinator.enqueueDownload(rawText, options, preview).map {
                        if (options.forceEngine == EngineKind.REMOTE) "已发送到桌面端下载" else "已加入后台下载"
                    }
                }
                result.fold(
                    onSuccess = { msg ->
                        showAddDialog = false
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { err ->
                        Toast.makeText(context, err.message ?: "添加失败", Toast.LENGTH_LONG).show()
                    }
                )
            }
        )
    }

    duplicateMatches?.let { matches ->
        val totalBytes = matches.sumOf { it.fileBytes }
        AlertDialog(
            onDismissRequest = { duplicateMatches = null },
            title = { Text("发现 ${matches.size} 个重复视频") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "每组已自动保留较大/较早的一份，删除后预计释放 ${UrlUtils.formatBytes(totalBytes)}：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    matches.take(8).forEach { m ->
                        Text(
                            text = "• ${m.duplicate.title.ifBlank { File(m.duplicate.filePath).name }}（${UrlUtils.formatBytes(m.fileBytes)} · ${m.reason}）",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (matches.size > 8) {
                        Text(
                            text = "… 还有 ${matches.size - 8} 个重复文件",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        matches.forEach { m ->
                            coordinator.deleteTask(m.duplicate, deleteFile = true)
                        }
                        duplicateMatches = null
                        Toast.makeText(
                            context,
                            "已删除 ${matches.size} 个重复视频，释放 ${UrlUtils.formatBytes(totalBytes)}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                ) {
                    Text("删除重复（含文件）", color = UnfetchError)
                }
            },
            dismissButton = {
                TextButton(onClick = { duplicateMatches = null }) {
                    Text("取消")
                }
            }
        )
    }

    pendingDeleteTask?.let { task ->
        var deleteLocalFile by remember(task.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            title = { Text("删除任务") },
            text = {
                Column {
                    Text(
                        text = task.title.ifBlank { task.url },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (task.filePath.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = deleteLocalFile,
                                onCheckedChange = { deleteLocalFile = it }
                            )
                            Text("同时删除本地文件", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    coordinator.deleteTask(task, deleteFile = deleteLocalFile)
                    pendingDeleteTask = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun LocalTasksTab(
    modifier: Modifier,
    filter: TaskFilter,
    onFilterChange: (TaskFilter) -> Unit,
    tasks: List<DownloadTask>,
    coordinator: DownloadCoordinator,
    onRequestDelete: (DownloadTask) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TaskFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { onFilterChange(item) },
                    label = { Text(item.label) }
                )
            }
        }

        if (tasks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        "暂无下载任务",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点击右下角 + 添加链接（支持批量），点右上角导入 .torrent，或在 X / 浏览器直接「分享 → unfetch」",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tasks, key = { "${it.engine}_${it.id}" }) { task ->
                    TaskCard(
                        task = task,
                        streamUrl = coordinator.streamUrlFor(task),
                        onPause = { coordinator.pauseOrCancel(task) },
                        onResume = { coordinator.resumeOrRetry(task) },
                        onPrioritize = { coordinator.prioritizeTask(task) },
                        onDelete = { onRequestDelete(task) },
                        onOpen = {
                            if (VideoPlayerActivity.isVideoFile(task.filePath) && File(task.filePath).exists()) {
                                val videoTasks = tasks.filter {
                                    it.filePath.isNotBlank() &&
                                        VideoPlayerActivity.isVideoFile(it.filePath) &&
                                        File(it.filePath).exists()
                                }
                                val idx = videoTasks.indexOfFirst { it.id == task.id && it.engine == task.engine }
                                if (idx >= 0) {
                                    VideoPlayerActivity.launch(
                                        context = context,
                                        paths = videoTasks.map { it.filePath },
                                        titles = videoTasks.map { it.title.ifBlank { File(it.filePath).name } },
                                        startIndex = idx
                                    )
                                } else {
                                    openDownloadedFile(context, task)
                                }
                            } else {
                                openDownloadedFile(context, task)
                            }
                        },
                        onShare = { shareDownloadedFile(context, task) },
                        onStream = { url -> openStreamUrl(context, url) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteTasksTab(
    modifier: Modifier,
    remoteUrl: String,
    remoteConnected: Boolean,
    remoteTasks: List<DownloadTask>,
    coordinator: DownloadCoordinator,
    onGoSettings: () -> Unit,
    onRequestDelete: (DownloadTask) -> Unit
) {
    val context = LocalContext.current
    if (remoteUrl.isBlank()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("远程控制桌面端 unfetch", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "在桌面端开启远程模式后，前往「设置」填入局域网地址（如 http://192.168.1.100:19543）与 Token，即可手机远程下片并局域网边下边播。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onGoSettings) { Text("去配置远程桌面") }
            }
        }
        return
    }

    if (!remoteConnected) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("无法连接到桌面端", style = MaterialTheme.typography.titleMedium, color = UnfetchWarning)
                Spacer(Modifier.height(6.dp))
                Text(remoteUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = {
                    coordinator.testRemoteConnection { ok ->
                        Toast.makeText(context, if (ok) "连接成功" else "仍无法连接，请检查网络或 Token", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("重试连接") }
            }
        }
        return
    }

    if (remoteTasks.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("桌面端暂无任务，点右下角 + 直接发送到电脑下载", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(remoteTasks, key = { "remote_${it.id}" }) { task ->
                TaskCard(
                    task = task,
                    streamUrl = coordinator.streamUrlFor(task),
                    onPause = { coordinator.pauseOrCancel(task) },
                    onResume = { coordinator.resumeOrRetry(task) },
                    onPrioritize = { coordinator.prioritizeTask(task) },
                    onDelete = { onRequestDelete(task) },
                    onOpen = {
                        coordinator.streamUrlFor(task)?.let { openStreamUrl(context, it) }
                    },
                    onShare = {},
                    onStream = { url -> openStreamUrl(context, url) }
                )
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: DownloadTask,
    streamUrl: String?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPrioritize: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onStream: (String) -> Unit
) {
    val statusColor = when (task.status) {
        TaskStatus.DONE -> UnfetchSuccess
        TaskStatus.ERROR -> UnfetchError
        TaskStatus.PAUSED -> UnfetchWarning
        else -> MaterialTheme.colorScheme.secondary
    }
    val statusLabel = when (task.status) {
        TaskStatus.QUEUED -> "排队中"
        TaskStatus.DOWNLOADING -> "下载中"
        TaskStatus.PAUSED -> "已暂停"
        TaskStatus.DONE -> "已完成"
        TaskStatus.ERROR -> "失败"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = task.protocolTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(text = statusLabel, style = MaterialTheme.typography.labelSmall, color = statusColor)
                    if (task.priority >= 2) {
                        Text("置顶", style = MaterialTheme.typography.labelSmall, color = UnfetchWarning)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 边下边播按钮（Go Core / 远程任务正在下载或完成时支持 HTTP 206 流播）
                    if (streamUrl != null && (task.status == TaskStatus.DOWNLOADING || task.status == TaskStatus.DONE)) {
                        IconButton(onClick = { onStream(streamUrl) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.LiveTv,
                                contentDescription = "边下边播",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    // Go Core 任务置顶优先级按钮
                    if (task.engine != EngineKind.YTDLP && (task.status == TaskStatus.QUEUED || task.status == TaskStatus.DOWNLOADING)) {
                        IconButton(onClick = onPrioritize, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = "置顶优先",
                                modifier = Modifier.size(17.dp),
                                tint = if (task.priority >= 2) UnfetchWarning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    when (task.status) {
                        TaskStatus.DOWNLOADING, TaskStatus.QUEUED -> {
                            IconButton(onClick = onPause, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Pause, contentDescription = "暂停", modifier = Modifier.size(18.dp))
                            }
                        }
                        TaskStatus.PAUSED, TaskStatus.ERROR -> {
                            IconButton(onClick = onResume, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Refresh, contentDescription = "重试", modifier = Modifier.size(18.dp))
                            }
                        }
                        TaskStatus.DONE -> {
                            IconButton(onClick = onOpen, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "播放", modifier = Modifier.size(20.dp))
                            }
                            if (task.engine != EngineKind.REMOTE) {
                                IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Share, contentDescription = "分享", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "删除",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (task.thumbnail.isNotBlank()) {
                    Box(modifier = Modifier.size(width = 84.dp, height = 50.dp).clip(RoundedCornerShape(8.dp))) {
                        AsyncImage(
                            model = task.thumbnail,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        val dur = UrlUtils.formatDuration(task.durationSeconds)
                        if (dur.isNotBlank()) {
                            Text(
                                text = dur,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title.ifBlank { task.url },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (task.uploader.isNotBlank()) {
                        Text(
                            text = task.uploader,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (task.status == TaskStatus.DOWNLOADING || task.status == TaskStatus.QUEUED) {
                LinearProgressIndicator(
                    progress = { (task.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp))
                )
                Spacer(Modifier.height(6.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val leftMeta = when {
                    task.status == TaskStatus.DONE && task.totalBytes > 0 ->
                        UrlUtils.formatBytes(task.totalBytes) + if (task.galleryUri.isNotBlank()) " · 已入相册" else ""
                    task.totalBytes > 0 ->
                        "${UrlUtils.formatBytes(task.doneBytes)} / ${UrlUtils.formatBytes(task.totalBytes)}"
                    else -> "${task.progress.toInt()}%"
                }
                Text(
                    text = leftMeta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val rightMeta = buildString {
                    if (task.speedText.isNotBlank()) append(task.speedText)
                    val eta = UrlUtils.formatEta(task.etaSeconds)
                    if (eta.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append("剩余 $eta")
                    }
                }
                if (rightMeta.isNotBlank()) {
                    Text(
                        text = rightMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            if (task.error.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = task.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = UnfetchError,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddTaskDialog(
    coordinator: DownloadCoordinator,
    defaultQuality: QualityPreset,
    defaultSubtitles: Boolean,
    defaultEngine: EngineKind?,
    hasRemote: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, DownloadOptions, VideoInfoPreview?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var urlInput by remember {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()
        mutableStateOf(UrlUtils.extractUrl(clip).orEmpty())
    }
    var selectedQuality by remember { mutableStateOf(defaultQuality) }
    var engineMode by remember { mutableStateOf(defaultEngine) }
    var downloadSubs by remember { mutableStateOf(defaultSubtitles) }
    var downloadPlaylist by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<VideoInfoPreview?>(null) }
    var loadingPreview by remember { mutableStateOf(false) }

    val detectedCount = remember(urlInput) { UrlUtils.extractAllUrls(urlInput).size }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (detectedCount > 1) "批量新建 ($detectedCount 条链接)" else "新建下载任务") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        preview = null
                    },
                    label = { Text("视频 / 磁力 / 直链（支持多行批量粘贴）") },
                    placeholder = { Text("https://x.com/... 或 magnet:?xt=...") },
                    singleLine = false,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                if (detectedCount == 1 && engineMode != EngineKind.CORE) {
                    OutlinedButton(
                        enabled = !loadingPreview,
                        onClick = {
                            val single = UrlUtils.extractUrl(urlInput) ?: return@OutlinedButton
                            scope.launch {
                                loadingPreview = true
                                coordinator.previewVideo(single)
                                    .onSuccess { preview = it }
                                    .onFailure { Toast.makeText(context, "解析失败: ${it.message}", Toast.LENGTH_SHORT).show() }
                                loadingPreview = false
                            }
                        }
                    ) {
                        if (loadingPreview) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("正在解析视频信息...")
                        } else {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("预解析视频封面与标题")
                        }
                    }
                }

                preview?.let { info ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (info.thumbnail.isNotBlank()) {
                            AsyncImage(
                                model = info.thumbnail,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp, 44.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(info.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (info.uploader.isNotBlank()) {
                                Text(info.uploader, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                Text("下载引擎", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = engineMode == null, onClick = { engineMode = null }, label = { Text("自动识别") })
                    FilterChip(selected = engineMode == EngineKind.YTDLP, onClick = { engineMode = EngineKind.YTDLP }, label = { Text("yt-dlp 视频") })
                    FilterChip(selected = engineMode == EngineKind.CORE, onClick = { engineMode = EngineKind.CORE }, label = { Text("Go Core 多线程/BT") })
                    if (hasRemote) {
                        FilterChip(selected = engineMode == EngineKind.REMOTE, onClick = { engineMode = EngineKind.REMOTE }, label = { Text("发到桌面端") })
                    }
                }

                if (engineMode != EngineKind.CORE) {
                    Text("默认画质", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        QualityPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedQuality == preset,
                                onClick = { selectedQuality = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = downloadSubs, onClick = { downloadSubs = !downloadSubs }, label = { Text("嵌入字幕") })
                        FilterChip(selected = downloadPlaylist, onClick = { downloadPlaylist = !downloadPlaylist }, label = { Text("下载列表") })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlInput.isNotBlank()) {
                        onConfirm(
                            urlInput,
                            DownloadOptions(
                                quality = selectedQuality,
                                downloadSubtitles = downloadSubs,
                                downloadPlaylist = downloadPlaylist,
                                forceEngine = engineMode
                            ),
                            preview
                        )
                    }
                }
            ) {
                Text(if (detectedCount > 1) "批量下载 ($detectedCount)" else "开始下载")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    modifier: Modifier,
    coordinator: DownloadCoordinator,
    settings: AppSettings,
    coreRunning: Boolean,
    remoteConnected: Boolean,
    isUpdatingYtdlp: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var proxyInput by remember(settings.proxy) { mutableStateOf(settings.proxy) }
    var speedLimitInput by remember(settings.speedLimitKBps) {
        mutableStateOf(if (settings.speedLimitKBps > 0) settings.speedLimitKBps.toString() else "")
    }
    var remoteUrlInput by remember(settings.remoteUrl) { mutableStateOf(settings.remoteUrl) }
    var remoteTokenInput by remember(settings.remoteToken) { mutableStateOf(settings.remoteToken) }
    var checkingUpdate by remember { mutableStateOf(false) }

    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val isIgnoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. yt-dlp 引擎热更新
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("视频解析引擎 (yt-dlp + FFmpeg)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "当前版本：${settings.ytdlpVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    enabled = !isUpdatingYtdlp,
                    onClick = {
                        scope.launch {
                            val res = coordinator.updateYtdlpBinary()
                            val msg = res.fold(onSuccess = { it }, onFailure = { "更新失败: ${it.message}" })
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                ) {
                    if (isUpdatingYtdlp) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在热更新 yt-dlp...")
                    } else {
                        Icon(Icons.Default.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("一键热更新 yt-dlp")
                    }
                }
            }
        }

        // 2. 网络、限速与画质
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("下载偏好、限速与代理", style = MaterialTheme.typography.titleMedium)

                SettingSwitchRow(
                    title = "仅 Wi-Fi 下载保护",
                    subtitle = "处于移动流量时阻止启动新下载，防烧流量",
                    checked = settings.wifiOnly,
                    onCheckedChange = { v -> coordinator.settingsStore.update { it.copy(wifiOnly = v) } }
                )

                SettingSwitchRow(
                    title = "自动保存到系统相册",
                    subtitle = "下载完成后导出到 Movies/unfetch 或 Download/unfetch",
                    checked = settings.saveToGallery,
                    onCheckedChange = { v -> coordinator.settingsStore.update { it.copy(saveToGallery = v) } }
                )

                SettingSwitchRow(
                    title = "默认嵌入字幕",
                    subtitle = "yt-dlp 自动抓取中英文字幕并封装进视频",
                    checked = settings.downloadSubtitlesDefault,
                    onCheckedChange = { v -> coordinator.settingsStore.update { it.copy(downloadSubtitlesDefault = v) } }
                )

                Text("代理模式", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProxyMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.proxyMode == mode.key,
                            onClick = {
                                coordinator.settingsStore.update { it.copy(proxyMode = mode.key) }
                                coordinator.syncCoreConfig()
                                Toast.makeText(context, "代理模式已切换为：${mode.label}", Toast.LENGTH_SHORT).show()
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }

                if (settings.proxyMode == ProxyMode.CUSTOM.key) {
                    OutlinedTextField(
                        value = proxyInput,
                        onValueChange = { proxyInput = it },
                        label = { Text("HTTP / SOCKS5 代理（如 http://127.0.0.1:7890）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = speedLimitInput,
                    onValueChange = { speedLimitInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("全局限速 KB/s（留空或 0 表示不限速）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(onClick = {
                    val limit = speedLimitInput.toIntOrNull() ?: 0
                    coordinator.settingsStore.update {
                        it.copy(proxy = proxyInput.trim(), speedLimitKBps = limit)
                    }
                    coordinator.syncCoreConfig()
                    Toast.makeText(context, "网络与限速配置已同步到双引擎", Toast.LENGTH_SHORT).show()
                }) { Text("保存网络配置") }

                Text("默认视频画质", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QualityPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.defaultQuality == preset.key,
                            onClick = { coordinator.settingsStore.update { it.copy(defaultQuality = preset.key) } },
                            label = { Text(preset.label) }
                        )
                    }
                }
            }
        }

        // 4. 桌面端远程联动
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("桌面端 unfetch 远程联动", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (remoteConnected) "状态：已连接桌面端" else "在电脑端开启远程模式后填入地址与 Token，可在手机一键发任务到电脑下载",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (remoteConnected) UnfetchSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = remoteUrlInput,
                    onValueChange = { remoteUrlInput = it },
                    label = { Text("桌面端地址（如 http://192.168.1.100:19543）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remoteTokenInput,
                    onValueChange = { remoteTokenInput = it },
                    label = { Text("Remote Token（Bearer 鉴权）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        coordinator.settingsStore.update {
                            it.copy(remoteUrl = remoteUrlInput.trim(), remoteToken = remoteTokenInput.trim())
                        }
                        coordinator.testRemoteConnection { ok ->
                            Toast.makeText(
                                context,
                                if (ok) "连接桌面端成功！" else "已保存，但暂时无法连接到桌面端",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }) { Text("保存并测试连接") }
                }
            }
        }

        // 5. 后台保活与 Go Core 引擎
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("后台运行与 Go Core 引擎", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Go Core 状态：${if (coreRunning) "运行中 (127.0.0.1:19543)" else "未运行"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        coordinator.coreDaemon.restart()
                        Toast.makeText(context, "正在重启 Go Core...", Toast.LENGTH_SHORT).show()
                    }) { Text("重启 Go Core") }
                    Button(onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    }) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isIgnoringBattery) "已加入电池白名单" else "允许后台运行")
                    }
                }
            }
        }

        // 5. 关于与检查更新
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("关于 unfetch", style = MaterialTheme.typography.titleMedium)
                Text(
                    "版本：v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    enabled = !checkingUpdate,
                    onClick = {
                        scope.launch {
                            checkingUpdate = true
                            val res = UpdateChecker.checkLatest()
                            checkingUpdate = false
                            res.fold(
                                onSuccess = { info ->
                                    if (info.hasUpdate) {
                                        Toast.makeText(
                                            context,
                                            "发现新版本 v${info.latestVersion}，正在打开下载页",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "当前已是最新版本 (v${info.currentVersion})",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onFailure = {
                                    Toast.makeText(context, "检查更新失败: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                ) {
                    if (checkingUpdate) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在检查更新...")
                    } else {
                        Text("检查 GitHub 新版本")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun openDownloadedFile(context: Context, task: DownloadTask) {
    val file = File(task.filePath)
    if (!file.exists()) {
        Toast.makeText(context, "文件不存在或已被移动", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "打开文件")) }
        .onFailure { Toast.makeText(context, "没有找到可打开该文件的应用", Toast.LENGTH_SHORT).show() }
}

private fun openStreamUrl(context: Context, streamUrl: String) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(streamUrl), "video/*")
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "选择播放器边下边播")) }
        .onFailure { Toast.makeText(context, "请安装 VLC / MX Player 等播放器", Toast.LENGTH_SHORT).show() }
}

private fun shareDownloadedFile(context: Context, task: DownloadTask) {
    val file = File(task.filePath)
    if (!file.exists()) {
        Toast.makeText(context, "文件不存在", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "分享文件"))
}
