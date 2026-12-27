package com.tijori.app.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object InsightScheduler {
    private const val ALARM_DAILY_REQ = 7845
    private const val ALARM_SAT_TALLY_REQ = 7846
    private const val ALARM_OFFPEAK_REQ = 7847
    private const val ALARM_MONTHLY_CC_REQ = 7848
    private const val ALARM_KITCHEN_WIDGET_REQ = 7849

    fun scheduleNextEveningAlarm(context: Context) {
        scheduleDaily830Pm(context)
        scheduleSaturday730PmReminder(context)
        scheduleMonthly27thCcReminder(context)
        scheduleNextKitchenWidgetRefresh(context)
    }

    /**
     * Schedules an exact/inexact wakeup at the next Up Next meal-window boundary
     * (00:01, 05:00, 10:30, or 16:30) so the Kitchen Glance Widget stays accurate.
     */
    fun scheduleNextKitchenWidgetRefresh(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerMs = com.tijori.app.data.KitchenEngine.nextWidgetBoundaryMillis()
        val intent = Intent(context, ScheduledInsightReceiver::class.java).apply {
            action = ScheduledInsightReceiver.ACTION_REFRESH_KITCHEN_WIDGETS
        }
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_KITCHEN_WIDGET_REQ,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            val canExact = if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
            if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        } catch (ignored: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }

    private fun scheduleDaily830Pm(context: Context) {
        val now = LocalDateTime.now()
        var target = now.withHour(20).withMinute(30).withSecond(0).withNano(0)
        if (!target.isAfter(now.plusMinutes(1))) target = target.plusDays(1)
        scheduleAlarmAt(context, ALARM_DAILY_REQ, ScheduledInsightReceiver.ACTION_RUN_NIGHTLY, target)
    }

    fun scheduleSaturday730PmReminder(context: Context) {
        val now = LocalDateTime.now()
        var target = now.withHour(19).withMinute(30).withSecond(0).withNano(0)
        while (target.dayOfWeek != DayOfWeek.SATURDAY || !target.isAfter(now.plusMinutes(1))) {
            target = target.plusDays(1)
        }
        scheduleAlarmAt(context, ALARM_SAT_TALLY_REQ, ScheduledInsightReceiver.ACTION_SATURDAY_TALLY_REMINDER, target)
    }

    /**
     * Monthly 27th 7:30 PM reminder to drop Nabil Credit Card statement into Tally.
     */
    fun scheduleMonthly27thCcReminder(context: Context) {
        val now = LocalDateTime.now()
        var target = now.withDayOfMonth(27).withHour(19).withMinute(30).withSecond(0).withNano(0)
        if (!target.isAfter(now.plusMinutes(1))) {
            target = target.plusMonths(1).withDayOfMonth(27)
        }
        scheduleAlarmAt(context, ALARM_MONTHLY_CC_REQ, ScheduledInsightReceiver.ACTION_MONTHLY_CC_REMINDER, target)
    }

    fun scheduleNextOffPeakRetry(context: Context) {
        val now = LocalDateTime.now()
        val candidates = listOf(
            now.withHour(23).withMinute(15).withSecond(0).withNano(0),
            now.plusDays(1).withHour(2).withMinute(30).withSecond(0).withNano(0),
            now.plusDays(1).withHour(6).withMinute(45).withSecond(0).withNano(0),
            now.withHour(2).withMinute(30).withSecond(0).withNano(0),
            now.withHour(6).withMinute(45).withSecond(0).withNano(0)
        ).filter { it.isAfter(now.plusMinutes(10)) }.sorted()
        val nextSlot = candidates.firstOrNull() ?: now.plusHours(3)
        scheduleAlarmAt(context, ALARM_OFFPEAK_REQ, ScheduledInsightReceiver.ACTION_OFFPEAK_RETRY, nextSlot)
    }

    private fun scheduleAlarmAt(context: Context, reqCode: Int, action: String, target: LocalDateTime) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerMs = target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(context, ScheduledInsightReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            val canExact = if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
            if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        } catch (ignored: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }

    fun enqueueImmediateAutoInsight(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val req = OneTimeWorkRequestBuilder<AutoInsightWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("tijori_auto_insight_immediate", ExistingWorkPolicy.KEEP, req)
    }

    fun enqueueOffPeakWorker(context: Context, delayMinutes: Long = 0L) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val builder = OneTimeWorkRequestBuilder<AutoInsightWorker>().setConstraints(constraints)
        if (delayMinutes > 0L) builder.setInitialDelay(delayMinutes, TimeUnit.MINUTES)
        WorkManager.getInstance(context).enqueueUniqueWork("tijori_offpeak_ai_retry", ExistingWorkPolicy.REPLACE, builder.build())
    }
}
