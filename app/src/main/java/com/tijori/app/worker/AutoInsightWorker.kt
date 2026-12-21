package com.tijori.app.worker

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.TijoriApp
import com.tijori.app.data.TijoriRepository

class AutoInsightWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Tijori Analyst")
            .setContentText("Sorting pending notes and updating insights…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIF_ID_RUNNING, notif)
    }

    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        return try {
            try { repo.syncWithFirestoreNow() } catch (ignored: Exception) {}
            // 1. Run batched LLM classifier first so unknown descriptions are sorted before analysis
            try { repo.runPendingCategoryBatchNow() } catch (ignored: Exception) {}
            // 2. Run scheduled Analyst v2 reports
            val ranPeriods = repo.runScheduledInsightsIfDue()
            // 3. Keep 4-day rolling Kitchen meal plan topped up if mapped and <= 1 day remains
            try { repo.refreshKitchenPlanIfLowBackup() } catch (ignored: Exception) {}

            if (ranPeriods.isNotEmpty()) {
                val primaryPeriod = ranPeriods.first()
                val doc = repo.analystV2Docs.value[primaryPeriod]
                if (doc != null && doc.headline.isNotBlank() && doc.headline != "Quiet day") {
                    val bundle = repo.buildFactsForPeriod(primaryPeriod)
                    val headline = com.tijori.app.data.FactsEngine.renderPlaceholders(doc.headline, bundle)
                    postInsightReadyNotification(primaryPeriod, headline)
                }
            }
            Result.success()
        } catch (ignored: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    private fun postInsightReadyNotification(period: String, headline: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_INSIGHTS)
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            NOTIF_ID_DONE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val titleLabel = period.replaceFirstChar { it.uppercase() }
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$titleLabel check-in")
            .setContentText(headline)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID_DONE, notif)
        } catch (ignored: SecurityException) {}
    }

    companion object {
        private const val NOTIF_ID_RUNNING = 7901
        private const val NOTIF_ID_DONE = 7902
    }
}
