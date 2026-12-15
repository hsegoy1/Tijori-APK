package com.tijori.app.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScheduledInsightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // Always schedule the next 8:45 PM alarm so daily automation never stops
        InsightScheduler.scheduleNextEveningAlarm(context)

        when (action) {
            ACTION_RUN_NIGHTLY,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                InsightScheduler.enqueueImmediateAutoInsight(context)
            }
        }
    }

    companion object {
        const val ACTION_RUN_NIGHTLY = "com.tijori.app.ACTION_RUN_NIGHTLY_INSIGHT"
    }
}
