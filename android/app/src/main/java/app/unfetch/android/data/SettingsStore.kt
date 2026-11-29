package app.unfetch.android.data

import android.content.Context
import app.unfetch.android.model.AppSettings
import app.unfetch.android.model.ProxyMode
import app.unfetch.android.model.QualityPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("unfetch_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        defaultQuality = prefs.getString("default_quality", QualityPreset.BEST.key) ?: QualityPreset.BEST.key,
        proxyMode = prefs.getString("proxy_mode", ProxyMode.SYSTEM.key) ?: ProxyMode.SYSTEM.key,
        proxy = prefs.getString("proxy", "") ?: "",
        saveToGallery = prefs.getBoolean("save_to_gallery", true),
        wifiOnly = prefs.getBoolean("wifi_only", false),
        speedLimitKBps = prefs.getInt("speed_limit_kbps", 0),
        maxConcurrent = prefs.getInt("max_concurrent", 3),
        httpThreads = prefs.getInt("http_threads", 8),
        downloadSubtitlesDefault = prefs.getBoolean("download_subtitles_default", false),
        ytdlpVersion = prefs.getString("ytdlp_version", "初始化中...") ?: "初始化中...",
        coreEnabled = prefs.getBoolean("core_enabled", true),
        remoteUrl = prefs.getString("remote_url", "") ?: "",
        remoteToken = prefs.getString("remote_token", "") ?: ""
    )

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString("default_quality", next.defaultQuality)
            .putString("proxy_mode", next.proxyMode)
            .putString("proxy", next.proxy)
            .putBoolean("save_to_gallery", next.saveToGallery)
            .putBoolean("wifi_only", next.wifiOnly)
            .putInt("speed_limit_kbps", next.speedLimitKBps)
            .putInt("max_concurrent", next.maxConcurrent)
            .putInt("http_threads", next.httpThreads)
            .putBoolean("download_subtitles_default", next.downloadSubtitlesDefault)
            .putString("ytdlp_version", next.ytdlpVersion)
            .putBoolean("core_enabled", next.coreEnabled)
            .putString("remote_url", next.remoteUrl)
            .putString("remote_token", next.remoteToken)
            .apply()
    }
}
