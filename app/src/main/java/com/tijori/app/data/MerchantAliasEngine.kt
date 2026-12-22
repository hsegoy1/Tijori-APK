package com.tijori.app.data

import java.util.Locale

data class MerchantAlias(
    val rawKey: String,          // normalized uppercase key e.g. "SAMIKSHY", "ODAN SEK", "9851128649"
    val displayName: String,     // clean human name e.g. "Samikshya Khaja Ghar", "Odan Sekuwa"
    val kind: String = "MERCHANT", // MERCHANT | PHONE
    val hits: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Pure-JVM Auto-Learning Merchant & Phone Directory.
 * Decodes cryptic truncated bank codes (e.g. "QR · Samikshy", "NARBNPKA:Samikshy", "GLBBNPKA:ODAN SEK",
 * "BBSM KALANKI", "162546310/ESEWA_LOAD/9851128649") into human-readable names so Stage 3 auto-categorization
 * and Tally work effortlessly.
 */
object MerchantAliasEngine {
    private val PHONE_10 = Regex("\\b(9[678]\\d{8})\\b")

    val BUILTIN_DEFAULTS: Map<String, String> = mapOf(
        "SAMIKSHY" to "Samikshya Khaja Ghar",
        "ODAN SEK" to "Odan Sekuwa",
        "SANEPA T" to "Sanepa Tandoori",
        "GUNA CIN" to "Guna Cinema",
        "BBSM KALANKI" to "Bhatbhateni Kalanki",
        "DARAZ KAYMU" to "Daraz Online",
        "KIRANA P" to "Kirana Pasal",
        "MEGA MART" to "Mega Mart",
        "CHITAWANKO BHETGHAT" to "Chitawanko Bhetghat Restaurant",
        "SHRESTHA MASU" to "Shrestha Masu Pasal",
        "NEW AAMA DAIRY" to "New Aama Dairy"
    )

    fun extractKeyFromDescription(rawDesc: String, phone: String = ""): String {
        val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
        if (cleanPhone.length == 10) return cleanPhone

        PHONE_10.find(rawDesc)?.let { m ->
            return m.groupValues[1]
        }

        val cleaned = rawDesc
            .replace(Regex("^QR\\s*·\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^FBS:D:FPQR:\\d+:\\d+:\\s*[A-Z0-9]+:\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^[A-Z]{6,10}:\\s*"), "")
            .replace(Regex("^Card number:[^,]+,\\s*(?:Purchase|Payment),\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex(",\\s*\\d{5,}.*$"), "")
            .trim()
            .uppercase(Locale.US)
        return cleaned.take(28)
    }

    /**
     * Resolves a raw statement description or SMS merchant using learned user aliases first,
     * then built-in Nepal shorthand defaults.
     */
    fun decodeDescription(
        rawDesc: String,
        phone: String = "",
        learnedAliases: Map<String, MerchantAlias> = emptyMap()
    ): String {
        val cleanPhone = phone.filter { it.isDigit() }.takeLast(10)
        if (cleanPhone.length == 10) {
            learnedAliases[cleanPhone]?.let { return it.displayName }
        }
        PHONE_10.find(rawDesc)?.groupValues?.get(1)?.let { foundPhone ->
            learnedAliases[foundPhone]?.let { return it.displayName }
        }

        val key = extractKeyFromDescription(rawDesc, phone)
        if (key.isNotBlank()) {
            learnedAliases[key]?.let { return it.displayName }
            // Substring/prefix match against learned merchant aliases
            learnedAliases.values.firstOrNull { a ->
                a.kind == "MERCHANT" && a.rawKey.length >= 4 &&
                    (key.startsWith(a.rawKey) || a.rawKey.startsWith(key) || rawDesc.contains(a.rawKey, ignoreCase = true))
            }?.let { return it.displayName }

            // Built-in Kathmandu defaults
            BUILTIN_DEFAULTS.entries.firstOrNull { (k, _) ->
                key.startsWith(k) || rawDesc.contains(k, ignoreCase = true)
            }?.let { return it.value }
        }
        return rawDesc
    }

    fun buildLearnedAlias(rawDesc: String, cleanLabel: String, phone: String = ""): MerchantAlias? {
        val clean = cleanLabel.trim()
        if (clean.isBlank()) return null
        val key = extractKeyFromDescription(rawDesc, phone)
        if (key.length < 3) return null
        val isPhone = key.length == 10 && key.all { it.isDigit() }
        return MerchantAlias(
            rawKey = key,
            displayName = clean.take(40),
            kind = if (isPhone) "PHONE" else "MERCHANT",
            hits = 1,
            updatedAt = System.currentTimeMillis()
        )
    }
}
