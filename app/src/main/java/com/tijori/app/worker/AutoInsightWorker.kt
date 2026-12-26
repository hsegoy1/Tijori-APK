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
import com.tijori.app.data.ParsedSmsAlert
import com.tijori.app.data.TijoriRepository
import com.tijori.app.data.fmtRs
import com.tijori.app.widget.QuickHabitReceiver

class AutoInsightWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Tijori CA & Tally")
            .setContentText("Auditing bank SMS, statements & CA brief…")
            .setProgress(100, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIF_ID_RUNNING, notif)
    }

    override suspend fun doWork(): Result {
        val repo = TijoriRepository.get(applicationContext)
        return try {
            try { repo.syncWithFirestoreNow() } catch (ignored: Exception) {}
            val aiSortedCount = try { repo.runPendingCategoryBatchNow() } catch (ignored: Exception) { 0 }
            val hygieneFlaggedCount = try { repo.runDailyHygienePassNow() } catch (ignored: Exception) { 0 }
            if (aiSortedCount > 0 || hygieneFlaggedCount > 0) {
                val msg = buildList {
                    if (aiSortedCount > 0) add("Sorted $aiSortedCount recent item(s)")
                    if (hygieneFlaggedCount > 0) add("$hygieneFlaggedCount need your attention")
                }.joinToString(" · ")
                postNotification(
                    NOTIF_ID_HYGIENE,
                    "Tijori · Daily AI Check",
                    "$msg — tap to review.",
                    MainActivity.ACTION_OPEN_INSIGHTS
                )
            }

            // 1. Evening-Only SMS Check -> Lock-Screen Action Buttons for 1..2 clean alerts, collapsed summary for 3+!
            val (unmatchedCount, smsDone) = try { repo.runAutonomousDailySmsAuditNow() } catch (ignored: Exception) { 0 to false }
            if (unmatchedCount > 0 && smsDone) {
                val unmatchedList = repo.smsAlerts.value.filter { it.status == "UNMATCHED" }
                if (unmatchedList.size in 1..2) {
                    unmatchedList.forEachIndexed { idx, alert ->
                        postActionableSmsNotification(NOTIF_ID_SMS_BASE + idx, alert)
                    }
                } else if (unmatchedList.size >= 3) {
                    val totalAmt = unmatchedList.sumOf { it.amount }
                    postNotification(
                        NOTIF_ID_SMS_SUMMARY,
                        "Tijori · ${unmatchedList.size} bank/card alerts to check",
                        "Total ${fmtRs(totalAmt)} unlogged across recent SMS — tap to review in Tally.",
                        MainActivity.ACTION_OPEN_TALLY
                    )
                }
            }

            // 2. Check upcoming Nabil CC due date (3 days prior warning)
            repo.checkUpcomingCcDueReminder()?.let { dueMsg ->
                postNotification(NOTIF_ID_CC_DUE, "Nabil Credit Card Due Soon", dueMsg, MainActivity.ACTION_OPEN_PAY_CC)
            }

            // 3. Process persisted Weekly Statement Batch saved in SQLite (off-peak safe!)
            val hadPendingBatch = repo.loadSavedStatementBatchLocal()?.aiStatus == "PENDING_AI"
            val batchDone = try { repo.runPendingStatementBatchAuditNow() } catch (ignored: Exception) { false }
            if (hadPendingBatch && batchDone) {
                val props = repo.loadSavedStatementBatchLocal()?.aiProposals.orEmpty()
                postNotification(
                    NOTIF_ID_STATEMENT,
                    "Weekly Statement Audit Ready",
                    if (props.isEmpty()) "Your weekly statements reconciled cleanly — tap to review." else "AI found ${props.size} item(s) to check in your weekly statement tally.",
                    MainActivity.ACTION_OPEN_TALLY
                )
            }

            // 4. Run due CA Insights
            val ranPeriods = repo.runScheduledInsightsIfDue()
            if (ranPeriods.isNotEmpty()) {
                val p = ranPeriods.first()
                val report = repo.caReports.value[p]
                if (report != null && report.headline.isNotBlank()) {
                    postNotification(NOTIF_ID_DONE, "${p.replaceFirstChar { it.uppercase() }} CA Brief", report.headline, MainActivity.ACTION_OPEN_INSIGHTS)
                }
            }

            try { repo.refreshKitchenPlanIfLowBackup() } catch (ignored: Exception) {}

            if (repo.hasAnyPendingOffPeakAiWork()) {
                InsightScheduler.scheduleNextOffPeakRetry(applicationContext)
            }
            Result.success()
        } catch (ignored: Exception) {
            InsightScheduler.scheduleNextOffPeakRetry(applicationContext)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun postActionableSmsNotification(notifId: Int, alert: ParsedSmsAlert) {
        if (!canNotify()) return
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_OPEN_TALLY)
        }
        val openPi = PendingIntent.getActivity(applicationContext, notifId, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val logIntent = Intent(applicationContext, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_LOG_SMS_ALERT
            putExtra(QuickHabitReceiver.EXTRA_SMS_ALERT_ID, alert.id)
            putExtra(QuickHabitReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val logPi = PendingIntent.getBroadcast(applicationContext, notifId + 100, logIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val ignoreIntent = Intent(applicationContext, QuickHabitReceiver::class.java).apply {
            action = QuickHabitReceiver.ACTION_IGNORE_SMS_ALERT
            putExtra(QuickHabitReceiver.EXTRA_SMS_ALERT_ID, alert.id)
            putExtra(QuickHabitReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val ignorePi = PendingIntent.getBroadcast(applicationContext, notifId + 200, ignoreIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${alert.merchant} · ${fmtRs(alert.amount)}")
            .setContentText("Unlogged ${alert.account} alert (${alert.date}${if (alert.timeLabel.isNotBlank()) " ${alert.timeLabel}" else ""})")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "+ Log ${fmtRs(alert.amount)}", logPi)
            .addAction(0, "Ignore", ignorePi)
            .build()
        try { NotificationManagerCompat.from(applicationContext).notify(notifId, notif) } catch (ignored: SecurityException) {}
    }

    private fun postNotification(id: Int, title: String, body: String, deepLinkAction: String) {
        if (!canNotify()) return
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ACTION, deepLinkAction)
        }
        val pi = PendingIntent.getActivity(applicationContext, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(applicationContext, TijoriApp.CHANNEL_INSIGHTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try { NotificationManagerCompat.from(applicationContext).notify(id, notif) } catch (ignored: SecurityException) {}
    }

    companion object {
        private const val NOTIF_ID_RUNNING = 7901
        private const val NOTIF_ID_DONE = 7902
        private const val NOTIF_ID_SMS_SUMMARY = 7903
        private const val NOTIF_ID_STATEMENT = 7904
        private const val NOTIF_ID_CC_DUE = 7905
        private const val NOTIF_ID_HYGIENE = 7906
        private const val NOTIF_ID_SMS_BASE = 7920
    }
}
