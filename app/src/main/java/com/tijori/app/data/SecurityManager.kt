package com.tijori.app.data

import java.security.MessageDigest

class SecurityManager(private val db: LocalDb) {
    fun isLockEnabled(): Boolean = db.getKv(KEY_LOCK_ENABLED) == "1" && !db.getKv(KEY_PIN_HASH).isNullOrBlank()

    fun isBiometricEnabled(): Boolean = db.getKv(KEY_BIO_ENABLED) != "0"

    fun hasPin(): Boolean = !db.getKv(KEY_PIN_HASH).isNullOrBlank()

    fun setPin(pin4: String) {
        db.putKv(KEY_PIN_HASH, sha256(pin4))
        db.putKv(KEY_LOCK_ENABLED, "1")
    }

    fun setLockEnabled(enabled: Boolean) {
        db.putKv(KEY_LOCK_ENABLED, if (enabled) "1" else "0")
    }

    fun setBiometricEnabled(enabled: Boolean) {
        db.putKv(KEY_BIO_ENABLED, if (enabled) "1" else "0")
    }

    fun verifyPin(pin4: String): Boolean {
        val stored = db.getKv(KEY_PIN_HASH) ?: return false
        return stored == sha256(pin4)
    }

    fun recordBackgroundTimestamp() {
        db.putKv(KEY_LAST_BG_MS, System.currentTimeMillis().toString())
    }

    fun shouldRelockAfterBackground(): Boolean {
        if (!isLockEnabled()) return false
        val lastBg = db.getKv(KEY_LAST_BG_MS)?.toLongOrNull() ?: return true
        val elapsed = System.currentTimeMillis() - lastBg
        return elapsed > GRACE_WINDOW_MS
    }

    private fun sha256(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("tijori_salt_$raw".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val KEY_LOCK_ENABLED = "sec_lock_enabled"
        private const val KEY_PIN_HASH = "sec_pin_hash"
        private const val KEY_BIO_ENABLED = "sec_bio_enabled"
        private const val KEY_LAST_BG_MS = "sec_last_bg_ms"
        const val GRACE_WINDOW_MS = 30_000L // 30-second grace window
    }
}
