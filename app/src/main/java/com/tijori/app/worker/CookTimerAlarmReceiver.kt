package com.tijori.app.worker

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tijori.app.MainActivity
import com.tijori.app.R
import com.tijori.app.TijoriApp

/**
 * Fires a high-priority notification + chime/vibration when a Cook Mode timer finishes,
 * even if the app was backgrounded or killed.
 */
class CookTimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val timerKey = intent.getStringExtra(EXTRA_TIMER_KEY).orEmpty()
        val mealTitle = intent.getStringExtra(EXTRA_MEAL_TITLE).orEmpty().ifBlank { "Cook Mode" }
        val stepLabel = intent.getStringExtra(EXTRA_STEP_LABEL).orEmpty().ifBlank { "Your timer finished" }

        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context, uri)?.play()
        } catch (ignored: Exception) {}

        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 300L, 180L, 300L), -1))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(600L)
            }
        } catch (ignored: Exception) {}

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tapPi = PendingIntent.getActivity(
            context,
            timerKey.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, TijoriApp.CHANNEL_COOK_TIMERS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Timer done · $mealTitle")
            .setContentText(stepLabel)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(tapPi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_BASE_ID + (timerKey.hashCode() and 0x0FFF), notif)
        } catch (ignored: SecurityException) {}
    }

    companion object {
        const val ACTION_TIMER_DONE = "com.tijori.app.ACTION_COOK_TIMER_DONE"
        const val EXTRA_TIMER_KEY = "timer_key"
        const val EXTRA_MEAL_TITLE = "meal_title"
        const val EXTRA_STEP_LABEL = "step_label"
        private const val NOTIF_BASE_ID = 9200
    }
}

object CookTimerScheduler {
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return try {
            am.canScheduleExactAlarms()
        } catch (ignored: Exception) {
            false
        }
    }

    fun scheduleTimerAlarm(
        context: Context,
        timerKey: String,
        mealTitle: String,
        stepLabel: String,
        triggerAtWallMs: Long
    ) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildPendingIntent(context, timerKey, mealTitle, stepLabel)
        try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
            }
        } catch (ignored: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWallMs, pi)
        }
    }

    fun cancelTimerAlarm(context: Context, timerKey: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, CookTimerAlarmReceiver::class.java).apply {
            action = CookTimerAlarmReceiver.ACTION_TIMER_DONE
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCodeFor(timerKey),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    private fun buildPendingIntent(
        context: Context,
        timerKey: String,
        mealTitle: String,
        stepLabel: String
    ): PendingIntent {
        val intent = Intent(context, CookTimerAlarmReceiver::class.java).apply {
            action = CookTimerAlarmReceiver.ACTION_TIMER_DONE
            putExtra(CookTimerAlarmReceiver.EXTRA_TIMER_KEY, timerKey)
            putExtra(CookTimerAlarmReceiver.EXTRA_MEAL_TITLE, mealTitle)
            putExtra(CookTimerAlarmReceiver.EXTRA_STEP_LABEL, stepLabel)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCodeFor(timerKey),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun reqCodeFor(timerKey: String): Int = 18000 + (timerKey.hashCode() and 0x7FFF)
}
