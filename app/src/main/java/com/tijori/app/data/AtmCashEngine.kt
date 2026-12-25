package com.tijori.app.data

import java.util.Locale
import kotlin.math.round

data class AtmEnvelopeStatus(
    val totalWithdrawn: Double = 0.0,
    val totalSpentFromCash: Double = 0.0,
    val remainingCash: Double = 0.0,
    val lastWithdrawalDate: String = "",
    val lastWithdrawalAmount: Double = 0.0,
    val lastWithdrawalLocation: String = "",
    val hasActiveEnvelope: Boolean = false
)

/**
 * Pure-JVM Description-Driven ATM Cash Envelope Engine:
 *  - Logging "ATM" / "ATM withdrawal" records type="atm_withdrawal" (deducts Bank 1-to-1, 0 spend yet).
 *  - Writing standalone word "cash" in any expense description (e.g. "chiya samosa cash", "tempo cash")
 *    routes account="ATM Cash" (counts in real spend & categories, NEVER double-deducts Bank,
 *    and stays excluded from Saturday Bank statement tally).
 *  - Strictly ignores false positives like "cashback", "cashew", "cashier".
 */
object AtmCashEngine {
    const val ACCOUNT_ATM_CASH = "ATM Cash"
    const val TYPE_ATM_WITHDRAWAL = "atm_withdrawal"

    private val STANDALONE_CASH_WORD = Regex("(?<![a-zA-Z])cash(?![a-zA-Z])", RegexOption.IGNORE_CASE)
    private val ATM_WITHDRAWAL_PATTERN = Regex(
        "\\b(atm\\s*withdraw(?:al)?|atm\\s*cash|cash\\s*withdraw(?:al)?|withdrew\\s*cash|atm\\s*pull|cwd\\s*atm)\\b|^atm$",
        RegexOption.IGNORE_CASE
    )
    private val STATEMENT_ATM_PATTERN = Regex("\\b(atm|atmw|cash\\s*withdrawal|cwdr|cwd)\\b", RegexOption.IGNORE_CASE)
    private val ATM_LOCATION_AT_REGEX = Regex("@\\s*([A-Za-z0-9\\- ]{2,26})")

    fun isStandaloneCashDescription(note: String): Boolean {
        val clean = note.trim()
        if (clean.isBlank()) return false
        if (isAtmWithdrawalDescription(clean)) return false
        return STANDALONE_CASH_WORD.containsMatchIn(clean)
    }

    fun isAtmWithdrawalDescription(note: String): Boolean {
        return ATM_WITHDRAWAL_PATTERN.containsMatchIn(note.trim())
    }

    fun isStatementAtmRow(desc: String): Boolean {
        return STATEMENT_ATM_PATTERN.containsMatchIn(desc)
    }

    fun extractAtmLocation(desc: String): String {
        val m = ATM_LOCATION_AT_REGEX.find(desc) ?: return ""
        return m.groupValues[1].trim().trimEnd('.', ',', ')').take(24)
    }

    /**
     * Strips the standalone keyword "cash" (e.g. "chiya samosa cash" -> "chiya samosa")
     * for cleaner category classification while preserving the user's original description on the Entry.
     */
    fun stripCashWordForClassification(note: String): String {
        return STANDALONE_CASH_WORD.replace(note, " ")
            .replace(Regex("\\b(by|in|via|with|from)\\s*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Computes live ATM Cash Envelope state across all entries.
     */
    fun computeEnvelopeStatus(entries: List<Entry>): AtmEnvelopeStatus {
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val withdrawals = deduped.filter { it.type == TYPE_ATM_WITHDRAWAL }
        val cashSpends = deduped.filter {
            (it.type == "expense" || it.type == "split") &&
                (it.account.equals(ACCOUNT_ATM_CASH, ignoreCase = true) || it.account.equals("Cash", ignoreCase = true))
        }
        val withdrawn = round(withdrawals.sumOf { it.amount } * 100.0) / 100.0
        val spent = round(cashSpends.sumOf { if (it.type == "split") (it.totalAmount ?: it.amount) else it.amount } * 100.0) / 100.0
        val remaining = round((withdrawn - spent) * 100.0) / 100.0
        val latest = withdrawals.maxByOrNull { it.date + it.id }
        val lastLoc = latest?.note?.let { extractAtmLocation(it).ifBlank { it.removePrefix("ATM ·").removePrefix("ATM:").trim().take(24) } }.orEmpty()
        val cleanLoc = if (lastLoc.equals("ATM withdrawal", true) || lastLoc.equals("ATM", true)) "" else lastLoc
        return AtmEnvelopeStatus(
            totalWithdrawn = withdrawn,
            totalSpentFromCash = spent,
            remainingCash = remaining,
            lastWithdrawalDate = latest?.date.orEmpty(),
            lastWithdrawalAmount = latest?.amount ?: 0.0,
            lastWithdrawalLocation = cleanLoc,
            hasActiveEnvelope = remaining > 0.5 || remaining < -0.5
        )
    }
}
