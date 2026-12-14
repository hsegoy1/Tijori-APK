package com.tijori.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.tijori.app.data.TijoriRepository
import com.tijori.app.worker.AutoInsightWorker
import com.tijori.app.worker.SyncWorker
import java.util.concurrent.TimeUnit

class TijoriApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TijoriRepository.get(this)
        createChannels()
        scheduleWorkers()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_RECEIPTS,
                "Scanned receipts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies quietly when an offline receipt finishes scanning"
            }
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.createNotificationChannel(ch)
        }
    }

    private fun scheduleWorkers() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val syncReq = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "tijori_periodic_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            syncReq
        )

        // Automated Daily / Weekly / Monthly AI Analyst (gemini-4-hydrogen)
        val insightReq = PeriodicWorkRequestBuilder<AutoInsightWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "tijori_auto_insights",
            ExistingPeriodicWorkPolicy.KEEP,
            insightReq
        )
    }

    companion object {
        const val CHANNEL_RECEIPTS = "tijori_receipts"
    }
}
