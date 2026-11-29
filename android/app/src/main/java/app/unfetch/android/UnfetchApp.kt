package app.unfetch.android

import android.app.Application
import app.unfetch.android.engine.DownloadCoordinator

class UnfetchApp : Application() {
    lateinit var coordinator: DownloadCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        coordinator = DownloadCoordinator(this)
    }
}
