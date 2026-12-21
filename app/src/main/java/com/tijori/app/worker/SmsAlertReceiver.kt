package com.tijori.app.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.tijori.app.data.TijoriRepository

class SmsAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val repo = TijoriRepository.get(context)
        if (!repo.isSmsRadarEnabled()) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress.orEmpty()
        val fullBody = messages.joinToString("") { it.displayMessageBody.orEmpty() }
        val ts = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        repo.ingestIncomingSms(sender, fullBody, ts)
    }
}
