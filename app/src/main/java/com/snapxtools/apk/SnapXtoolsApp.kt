package com.snapxtools.apk

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.snapxtools.apk.data.cache.PhotoCacheDb
import com.snapxtools.apk.data.prefs.AppPrefs
import com.snapxtools.apk.worker.WorkScheduler

class SnapXtoolsApp : Application() {

    lateinit var cacheDb: PhotoCacheDb
        private set

    lateinit var prefs: AppPrefs
        private set

    override fun onCreate() {
        super.onCreate()
        cacheDb = PhotoCacheDb.getInstance(this)
        prefs = AppPrefs(this)
        createNotificationChannels()
        WorkScheduler.syncPeriodicSchedule(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_SCAN,
                getString(R.string.notif_channel_scan_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_scan_desc)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_SCAN = "snapxtools_scan"
    }
}
