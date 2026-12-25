package com.tijori.app.worker

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.tijori.app.data.SmsBankParser
import com.tijori.app.data.TijoriRepository

/**
 * Optional Push-Notification Capture Service for Nepal wallets & mobile banking apps
 * (eSewa, Khalti, Fonepay, NMB, Nabil, NIC Asia, Global IME, Sanima, etc.).
 * Reuses SmsBankParser (so OTPs/PINs are hard-dropped in memory) and deduplicates with SMS alerts.
 */
class BankNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty().lowercase()
        if (pkg !in SUPPORTED_HINT_PACKAGES && !FINANCIAL_PKG_KEYWORDS.any { pkg.contains(it) }) return

        val repo = TijoriRepository.get(applicationContext)
        if (!repo.isSmsRadarEnabled()) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = "$title $text".trim()
        if (combined.length < 10 || SmsBankParser.isOtpOrSensitive(combined)) return

        val sender = when {
            pkg.contains("esewa") -> "ESEWA_APP"
            pkg.contains("khalti") -> "KHALTI_APP"
            pkg.contains("nabil") -> "NABIL_APP"
            pkg.contains("nmb") -> "NMB_APP"
            else -> title.ifBlank { "BANK_APP" }.take(18)
        }
        repo.ingestIncomingSms(sender, combined, sbn.postTime)
    }

    companion object {
        private val SUPPORTED_HINT_PACKAGES = setOf(
            "com.f1soft.esewa",
            "com.khalti",
            "com.f1soft.nabilsmartbank",
            "com.f1soft.nmb.mbank",
            "com.fonepay.customer"
        )
        private val FINANCIAL_PKG_KEYWORDS = listOf(
            "esewa", "khalti", "fonepay", "nabil", "nmb", "nic", "global", "sanima", "siddhartha", "laxmi", "imepay"
        )
    }
}
