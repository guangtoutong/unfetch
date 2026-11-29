package app.unfetch.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import app.unfetch.android.UnfetchApp
import app.unfetch.android.model.DownloadTask
import app.unfetch.android.model.TaskStatus
import app.unfetch.android.model.UrlUtils
import app.unfetch.android.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 前台下载服务：
 * 1. 保持 Go Core Daemon 与 yt-dlp 进程在锁屏/切后台时不中断
 * 2. 持有 PARTIAL_WAKE_LOCK 与 WifiLock 防止息屏断网
 * 3. 在系统通知栏实时展示下载进度、网速、剩余时间与一键停止按钮
 */
class DownloadForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val app = application as UnfetchApp
        if (app.coordinator.settings.value.coreEnabled) {
            app.coordinator.coreDaemon.startIfNeeded()
        }

        scope.launch {
            app.coordinator.tasks.collectLatest { tasks ->
                val active = tasks.filter {
                    it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.QUEUED
                }
                if (active.isNotEmpty()) {
                    acquireLocks()
                } else {
                    releaseLocks()
                }
                updateNotification(active)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(emptyList())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireLocks() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "unfetch:download_wakelock")
                .apply { setReferenceCounted(false) }
        }
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(60 * 60 * 1000L) // 最长 1 小时安全上限
        }
        if (wifiLock == null) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "unfetch:download_wifilock")
                .apply { setReferenceCounted(false) }
        }
        if (wifiLock?.isHeld == false) {
            wifiLock?.acquire()
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val progressChannel = NotificationChannel(
                CHANNEL_ID,
                "unfetch 后台下载",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示正在进行的视频与文件下载进度"
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_DONE_ID,
                "unfetch 下载完成通知",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "视频或文件下载完成时提醒并支持点击播放"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }

    private fun updateNotification(active: List<DownloadTask>) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(active))
    }

    private fun buildNotification(active: List<DownloadTask>): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(openIntent)
            .setOngoing(active.isNotEmpty())
            .setOnlyAlertOnce(true)
            .addAction(0, "停止后台", stopIntent)

        if (active.isEmpty()) {
            builder
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("unfetch 下载引擎待命中")
                .setContentText("支持从 X / 浏览器一键分享到后台下载")
                .setProgress(0, 0, false)
        } else {
            val first = active.first()
            val title = if (active.size == 1) {
                first.title.ifBlank { first.url }
            } else {
                "正在下载 ${active.size} 个任务 · ${first.title}"
            }
            val pct = first.progress.toInt().coerceIn(0, 100)
            val etaStr = UrlUtils.formatEta(first.etaSeconds)
            val detail = buildString {
                append("$pct%")
                if (first.speedText.isNotBlank()) append(" · ${first.speedText}")
                if (etaStr.isNotBlank()) append(" · 剩余 $etaStr")
            }
            builder
                .setContentTitle(title)
                .setContentText(detail)
                .setProgress(100, pct, pct == 0)
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "unfetch_downloads"
        const val CHANNEL_DONE_ID = "unfetch_downloads_done"
        const val NOTIFICATION_ID = 19543
        const val ACTION_START = "app.unfetch.android.ACTION_START"
        const val ACTION_STOP = "app.unfetch.android.ACTION_STOP"
    }
}
