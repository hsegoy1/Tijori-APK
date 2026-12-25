package com.tijori.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.round

data class ParsedSmsAlert(
    val id: String,
    val sender: String,
    val date: String,           // YYYY-MM-DD
    val timeLabel: String = "", // e.g. "2:31 PM"
    val timestampMs: Long = 0L,
    val amount: Double,
    val direction: String,      // DEBIT | CREDIT
    val account: String,        // Bank | Credit Card
    val merchant: String,
    val referenceId: String = "",
    val recipientPhone: String = "",
    val isSelfWalletLoad: Boolean = false,
    val isAtmWithdrawal: Boolean = false,
    val rawSnippet: String = "",
    val status: String = "UNMATCHED", // UNMATCHED | MATCHED | IGNORED | SELF_TRANSFER
    val linkedEntryId: String? = null
)

/**
 * Pure-Kotlin bank & credit card SMS parser tailored for Nepal (NABIL_ALERT, NMB_ALERT, generic Nepali banks).
 * Hard-drops OTP, PIN, CVV, verification, and promo messages in memory — never stored or sent to AI.
 */
object SmsBankParser {
    private val OTP_BLOCKLIST = Regex(
        "\\b(otp|one[\\s-]?time|verification\\s+code|passcode|cvv|mpin|tpin|pin\\s+is|code\\s+is|do\\s+not\\s+share|login\\s+code)\\b",
        RegexOption.IGNORE_CASE
    )

    // 1. NABIL_ALERT Credit Card:
    // "Dear Cardholder, Your Credit Card XXXX0891 was used at MEGA MART PVT LTD; KAT NPL for Purchase of NPR 980.00 on 08-DEC-26 NABIL BANK"
    private val NABIL_CC_REGEX = Regex(
        "Credit\\s+Card\\s+([A-Z0-9*xX]+)\\s+was\\s+used\\s+at\\s+(.+?)\\s+for\\s+(?:Purchase|Transaction|Payment)\\s+of\\s+(?:NPR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]+)?)\\s+on\\s+(\\d{2}-[A-Za-z]{3}-\\d{2,4})",
        RegexOption.IGNORE_CASE
    )

    // 2. NMB_ALERT QR / Account Withdrawal:
    // "A/C 0#18 withdrawn NPR 850.00 on 19/12/2026 (FBS:D:FPQR:148591163)."
    private val NMB_WITHDRAW_REGEX = Regex(
        "A/C\\s+[^\\s]+\\s+(withdrawn|debited|credited|deposited)\\s+(?:NPR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]+)?)\\s+on\\s+(\\d{2}[/-]\\d{2}[/-]\\d{2,4}|\\d{2}-[A-Za-z]{3}-\\d{2,4})(?:[^()]*\\(([^)]+)\\))?",
        RegexOption.IGNORE_CASE
    )

    // 3. NMB_ALERT Wallet Load (eSewa / Khalti):
    // "Your Esewa Wallet Load for 9851128649 of 875.00 is successful on 19-Dec-2026 14:43:41 ."
    private val WALLET_LOAD_REGEX = Regex(
        "(Esewa|Khalti|IME\\s*Pay)\\s+Wallet\\s+Load\\s+for\\s+(\\d{10})\\s+of\\s+(?:NPR\\s*|Rs\\.?\\s*)?([0-9,]+(?:\\.[0-9]+)?)\\s+is\\s+successful\\s+on\\s+(\\d{2}-[A-Za-z]{3}-\\d{2,4})(?:\\s+(\\d{2}:\\d{2}:\\d{2}))?",
        RegexOption.IGNORE_CASE
    )

    // 4. Generic Nepali Bank DR/CR fallback:
    private val GENERIC_AMT_REGEX = Regex(
        "(?:NPR|Rs\\.?)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val FPQR_REF_REGEX = Regex("FPQR:(\\d+)", RegexOption.IGNORE_CASE)

    fun isOtpOrSensitive(body: String): Boolean {
        return OTP_BLOCKLIST.containsMatchIn(body)
    }

    fun isLikelyFinancialSender(sender: String): Boolean {
        val s = sender.uppercase(Locale.US)
        return listOf("NABIL", "NMB", "LAXMI", "SUNRISE", "NIC", "GLOBAL", "GBIME", "SANIMA", "SIDDHARTHA", "HIMALAYAN", "ESEWA", "KHALTI", "BANK", "ALERT", "CARD", "NEPAL").any { s.contains(it) }
    }

    fun parseSms(
        sender: String,
        body: String,
        timestampMs: Long,
        ownPhones: Set<String> = emptySet(),
        fallbackDate: String = todayIso()
    ): ParsedSmsAlert? {
        val clean = body.replace("\r", " ").replace("\n", " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isBlank() || isOtpOrSensitive(clean)) return null

        val cleanOwnPhones = ownPhones.map { it.filter { c -> c.isDigit() }.takeLast(10) }.filter { it.length == 10 }.toSet()
        val timeLabel = formatTimeFromMillis(timestampMs)

        // 1. Nabil Credit Card alert
        NABIL_CC_REGEX.find(clean)?.let { m ->
            val rawMerch = m.groupValues[2].trim().substringBefore(";").trim()
            val amt = parseAmount(m.groupValues[3]) ?: return null
            val isoDate = parseFlexibleDate(m.groupValues[4]) ?: dateFromMillis(timestampMs, fallbackDate)
            val id = "sms_${sender.hashCode()}_${isoDate}_${amt.toInt()}_${rawMerch.take(10).hashCode()}"
            return ParsedSmsAlert(
                id = id,
                sender = sender.trim(),
                date = isoDate,
                timeLabel = timeLabel,
                timestampMs = timestampMs,
                amount = amt,
                direction = "DEBIT",
                account = "Credit Card",
                merchant = titleCaseMerchant(rawMerch),
                rawSnippet = maskSensitiveDigits(clean).take(140)
            )
        }

        // 2. Wallet Load SMS (eSewa / Khalti)
        WALLET_LOAD_REGEX.find(clean)?.let { m ->
            val wallet = m.groupValues[1].trim().replaceFirstChar { it.uppercase() }
            val phone = m.groupValues[2].trim()
            val amt = parseAmount(m.groupValues[3]) ?: return null
            val isoDate = parseFlexibleDate(m.groupValues[4]) ?: dateFromMillis(timestampMs, fallbackDate)
            val clockStr = m.groupValues[5].trim()
            val isSelf = phone in cleanOwnPhones
            val niceTime = if (clockStr.isNotBlank()) formatClock24To12(clockStr) else timeLabel
            val merch = if (isSelf) "$wallet load (own wallet)" else "$wallet pay to ${maskPhone(phone)}"
            val id = "sms_wl_${isoDate}_${amt.toInt()}_${phone.takeLast(4)}_${clockStr.replace(":", "")}"
            return ParsedSmsAlert(
                id = id,
                sender = sender.trim(),
                date = isoDate,
                timeLabel = niceTime,
                timestampMs = timestampMs,
                amount = amt,
                direction = "DEBIT",
                account = "Bank",
                merchant = merch,
                recipientPhone = phone,
                isSelfWalletLoad = isSelf,
                rawSnippet = maskSensitiveDigits(clean).take(140),
                status = if (isSelf) "SELF_TRANSFER" else "UNMATCHED"
            )
        }

        // 3. NMB Account Withdrawal / Deposit (Fonepay QR etc.)
        NMB_WITHDRAW_REGEX.find(clean)?.let { m ->
            val verb = m.groupValues[1].lowercase(Locale.US)
            val amt = parseAmount(m.groupValues[2]) ?: return null
            val isoDate = parseFlexibleDate(m.groupValues[3]) ?: dateFromMillis(timestampMs, fallbackDate)
            val paren = m.groupValues[4].trim()
            val refId = FPQR_REF_REGEX.find(paren)?.groupValues?.get(1) ?: paren.take(24)
            val dir = if (verb == "credited" || verb == "deposited") "CREDIT" else "DEBIT"
            val isAtm = dir == "DEBIT" && (AtmCashEngine.isStatementAtmRow(paren) || AtmCashEngine.isStatementAtmRow(clean))
            val atmLoc = if (isAtm) AtmCashEngine.extractAtmLocation(paren.ifBlank { clean }) else ""
            val label = when {
                isAtm && atmLoc.isNotBlank() -> "ATM · $atmLoc"
                isAtm -> "ATM withdrawal"
                paren.contains("FPQR", ignoreCase = true) -> "Fonepay QR"
                paren.isNotBlank() -> paren.take(26)
                dir == "CREDIT" -> "Bank deposit"
                else -> "Bank withdrawal"
            }
            val id = "sms_nmb_${isoDate}_${amt.toInt()}_${refId.ifBlank { timestampMs.toString() }}"
            return ParsedSmsAlert(
                id = id,
                sender = sender.trim(),
                date = isoDate,
                timeLabel = timeLabel,
                timestampMs = timestampMs,
                amount = amt,
                direction = dir,
                account = "Bank",
                merchant = label,
                referenceId = refId,
                isAtmWithdrawal = isAtm,
                rawSnippet = maskSensitiveDigits(clean).take(140)
            )
        }

        // 4. Generic Nepali Bank DR/CR fallback (only if sender looks financial AND body has clear debit/credit verb)
        if (!isLikelyFinancialSender(sender)) return null
        val lower = clean.lowercase(Locale.US)
        val isDebit = listOf("debited", "withdrawn", "spent", "purchase", "paid", "deducted", "transferred to").any { lower.contains(it) }
        val isCredit = listOf("credited", "deposited", "received", "refunded").any { lower.contains(it) }
        if (!isDebit && !isCredit) return null

        val amtMatch = GENERIC_AMT_REGEX.find(clean) ?: return null
        val amt = parseAmount(amtMatch.groupValues[1]) ?: return null
        if (amt <= 0.0) return null
        val dir = if (isCredit && !isDebit) "CREDIT" else "DEBIT"
        val isCard = lower.contains("credit card")
        val isAtm = dir == "DEBIT" && !isCard && AtmCashEngine.isStatementAtmRow(clean)
        val atmLoc = if (isAtm) AtmCashEngine.extractAtmLocation(clean) else ""
        val isoDate = dateFromMillis(timestampMs, fallbackDate)
        val id = "sms_gen_${sender.hashCode()}_${isoDate}_${amt.toInt()}_${timestampMs / 60000L}"
        return ParsedSmsAlert(
            id = id,
            sender = sender.trim(),
            date = isoDate,
            timeLabel = timeLabel,
            timestampMs = timestampMs,
            amount = amt,
            direction = dir,
            account = if (isCard) "Credit Card" else "Bank",
            merchant = when {
                isAtm && atmLoc.isNotBlank() -> "ATM · $atmLoc"
                isAtm -> "ATM withdrawal"
                dir == "CREDIT" -> "$sender credit"
                else -> "$sender debit"
            },
            isAtmWithdrawal = isAtm,
            rawSnippet = maskSensitiveDigits(clean).take(140)
        )
    }

    fun maskSensitiveDigits(raw: String): String {
        return raw
            .replace(Regex("\\b\\d{10,16}\\b")) { m -> "****${m.value.takeLast(4)}" }
            .replace(Regex("A/C\\s*[0-9#*X]+", RegexOption.IGNORE_CASE), "A/C ****")
    }

    private fun maskPhone(p: String): String = if (p.length >= 10) "${p.take(3)}***${p.takeLast(3)}" else p

    private fun parseAmount(raw: String): Double? {
        val v = raw.replace(",", "").trim().toDoubleOrNull() ?: return null
        return if (v > 0.0 && v.isFinite()) round(v * 100.0) / 100.0 else null
    }

    private fun titleCaseMerchant(raw: String): String {
        return raw.lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            .take(40)
    }

    fun parseFlexibleDate(raw: String): String? {
        val s = raw.trim()
        val formats = listOf(
            DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.US),
            DateTimeFormatter.ofPattern("dd-MMM-yy", Locale.US),
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US),
            DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
        )
        for (fmt in formats) {
            try {
                // Case-normalize MMM like "DEC" -> "Dec"
                val norm = s.replace(Regex("-([A-Za-z]{3})-")) { m ->
                    "-" + m.groupValues[1].lowercase(Locale.US).replaceFirstChar { it.uppercase() } + "-"
                }
                val d = LocalDate.parse(norm, fmt)
                return d.toString()
            } catch (ignored: Exception) {}
        }
        return null
    }

    private fun dateFromMillis(ms: Long, fallback: String): String {
        if (ms <= 0L) return fallback
        return try {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        } catch (ignored: Exception) { fallback }
    }

    private fun formatTimeFromMillis(ms: Long): String {
        if (ms <= 0L) return ""
        return try {
            val ldt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime()
            ldt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        } catch (ignored: Exception) { "" }
    }

    private fun formatClock24To12(hms: String): String {
        return try {
            val p = hms.split(":")
            val hr = p[0].toInt()
            val mn = p[1].toInt()
            val ampm = if (hr >= 12) "PM" else "AM"
            val h12 = when {
                hr == 0 -> 12
                hr > 12 -> hr - 12
                else -> hr
            }
            "$h12:${mn.toString().padStart(2, '0')} $ampm"
        } catch (ignored: Exception) { "" }
    }
}
