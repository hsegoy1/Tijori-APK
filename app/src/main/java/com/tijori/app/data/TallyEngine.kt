package com.tijori.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class TallyMatchedPair(
    val statementRow: StatementRow,
    val entryIds: List<String>,
    val matchReason: String // "Exact" | "Split total" | "CC settlement" | "Fee delta" | "Subset sum"
)

data class TallyAmountMismatch(
    val statementRow: StatementRow,
    val entry: Entry,
    val delta: Double,
    val hint: String
)

data class TallySelfTransfer(
    val outRow: StatementRow,
    val inRow: StatementRow?,
    val reason: String
)

data class AiDetectiveProposal(
    val kind: String, // LINK_PAIR | MISSING_IN_TIJORI | LIKELY_DUPLICATE | WRONG_ACCOUNT | WALLET_FLOAT
    val statementRowId: String? = null,
    val entryId: String? = null,
    val title: String = "",
    val detail: String = "",
    val suggestedAmount: Double? = null
)

data class SavedStatementBatch(
    val statements: List<ParsedStatement> = emptyList(),
    val days: Int = 7,
    val partialMode: Boolean = false,
    val savedAt: String = "",
    val aiStatus: String = "PENDING_AI", // PENDING_AI | DONE | NONE
    val aiModelUsed: String = "",
    val aiProposals: List<AiDetectiveProposal> = emptyList()
)

data class TallySessionResult(
    val windowStart: String,
    val windowEnd: String,
    val sourceNames: List<String>,
    val partialMode: Boolean,
    val matched: List<TallyMatchedPair>,
    val selfTransfersCancelled: List<TallySelfTransfer>,
    val missingInTijori: List<StatementRow>,
    val missingOnStatement: List<Entry>,
    val amountMismatches: List<TallyAmountMismatch>,
    val combinedClosingBalance: Double?,
    val tijoriBankBalance: Double,
    val closingBalanceGap: Double?,
    val perSourceClosings: Map<String, Double>,
    val aiProposals: List<AiDetectiveProposal> = emptyList()
)

/**
 * Pure-JVM Multi-Account Weekly Tally Engine:
 *  - Cancels cross-account self-transfers (NMB <-> Laxmi CIPS, Bank <-> own eSewa/Khalti)
 *  - Enriches NMB PDF Fonepay QR rows with SMS clock timestamps via FPQR reference ID
 *  - Runs Pass 1 (Exact ±2d), Pass 2 (Split totalAmount, CC/Lending transfers, ±Rs. 20 fee delta, same-day subset sums)
 *  - Supports Partial-Upload Safe Mode + Pooled Bank Closing Balance check
 */
object TallyEngine {

    fun reconcileWeekly(
        statements: List<ParsedStatement>,
        tijoriEntries: List<Entry>,
        smsAlerts: List<ParsedSmsAlert> = emptyList(),
        ownPhones: Set<String> = emptySet(),
        windowStart: String,
        windowEnd: String,
        partialMode: Boolean = false
    ): TallySessionResult {
        val detectedOwn = statements.mapNotNull { it.detectedOwnerPhone.takeIf { p -> p.length == 10 } }.toSet()
        val allOwnPhones = (ownPhones.map { it.filter { c -> c.isDigit() }.takeLast(10) } + detectedOwn)
            .filter { it.length == 10 }.toSet()

        // Index SMS timestamps by FPQR reference ID to enrich cryptic NMB PDF rows!
        val smsByRef = smsAlerts.filter { it.referenceId.isNotBlank() && it.timeLabel.isNotBlank() }
            .associateBy { it.referenceId }

        // 1. Collect all statement rows within [windowStart..windowEnd] & enrich with SMS timestamps
        val allStmtRows = statements.flatMap { st ->
            st.rows.filter { it.date in windowStart..windowEnd }.map { r ->
                val matchedSms = if (r.referenceId.isNotBlank()) smsByRef[r.referenceId] else null
                if (matchedSms != null && r.timeLabel.isBlank()) {
                    r.copy(timeLabel = matchedSms.timeLabel)
                } else r
            }
        }

        // 2. Cancel cross-statement self-transfers BEFORE matching against Tijori!
        val cancelledIds = HashSet<String>()
        val selfTransfers = mutableListOf<TallySelfTransfer>()

        val debits = allStmtRows.filter { it.direction == "DEBIT" }
        val credits = allStmtRows.filter { it.direction == "CREDIT" }

        // 2a. Pair cross-source exact debit <-> credit within ±1 day (e.g. NMB Rs 7,500 <-> Laxmi Rs 7,500, NMB Rs 275 <-> eSewa Rs 275)
        for (dr in debits) {
            if (dr.id in cancelledIds) continue
            val matchCr = credits.firstOrNull { cr ->
                cr.id !in cancelledIds &&
                    cr.sourceName != dr.sourceName &&
                    abs(cr.amount - dr.amount) < 0.01 &&
                    daysBetween(dr.date, cr.date) <= 1L &&
                    isLikelyTransferMove(dr, cr, allOwnPhones)
            }
            if (matchCr != null) {
                cancelledIds.add(dr.id)
                cancelledIds.add(matchCr.id)
                selfTransfers.add(TallySelfTransfer(dr, matchCr, "${dr.sourceName} → ${matchCr.sourceName}"))
            }
        }

        // 2b. Single-sided own-wallet loads when the destination wallet statement wasn't uploaded (e.g. NMB ESEWA_LOAD to own number)
        for (dr in debits) {
            if (dr.id in cancelledIds) continue
            if (dr.counterpartyPhone.isNotBlank() && dr.counterpartyPhone in allOwnPhones) {
                cancelledIds.add(dr.id)
                selfTransfers.add(TallySelfTransfer(dr, null, "Own wallet load (${dr.sourceName})"))
            }
        }

        val activeStmtRows = allStmtRows.filter { it.id !in cancelledIds }

        // 3. Prepare Tijori Bank entries in window (deduped by splitGroupId, using Bank cash impact!)
        val dedupedBank = FinanceEngine.dedupeSplitGroups(tijoriEntries)
            .filter { it.account == "Bank" && it.type != "adjustment" && it.date in windowStart..windowEnd }

        fun entryDirection(e: Entry): String = when (e.type) {
            "income", "collect" -> "CREDIT"
            else -> "DEBIT"
        }

        fun entryBankAmount(e: Entry): Double = when (e.type) {
            "split" -> e.totalAmount ?: e.amount
            else -> e.amount
        }

        val matchedStmtIds = HashSet<String>()
        val matchedEntryIds = HashSet<String>()
        val matchedPairs = mutableListOf<TallyMatchedPair>()
        val mismatches = mutableListOf<TallyAmountMismatch>()

        // 4. Pass 1 — Exact Match (same direction, exact amount, date within ±2 days)
        for (sr in activeStmtRows) {
            if (sr.id in matchedStmtIds) continue
            val cand = dedupedBank.firstOrNull { e ->
                e.id !in matchedEntryIds &&
                    entryDirection(e) == sr.direction &&
                    abs(entryBankAmount(e) - sr.amount) < 0.01 &&
                    daysBetween(sr.date, e.date) <= 2L
            }
            if (cand != null) {
                matchedStmtIds.add(sr.id)
                matchedEntryIds.add(cand.id)
                val reason = when (cand.type) {
                    "split" -> "Split total"
                    "cc_payment" -> "CC settlement"
                    "lending" -> "Lending transfer"
                    "collect" -> "Collection"
                    else -> "Exact"
                }
                matchedPairs.add(TallyMatchedPair(sr, listOf(cand.id), reason))
            }
        }

        // 5. Pass 2a — Same-day 2..3 Tijori entry subset sum == 1 statement row
        for (sr in activeStmtRows) {
            if (sr.id in matchedStmtIds) continue
            val sameDayUnmatched = dedupedBank.filter { e ->
                e.id !in matchedEntryIds &&
                    entryDirection(e) == sr.direction &&
                    daysBetween(sr.date, e.date) <= 1L
            }
            val subset = findSmallSubsetSum(sameDayUnmatched, sr.amount, ::entryBankAmount)
            if (subset != null && subset.size >= 2) {
                matchedStmtIds.add(sr.id)
                subset.forEach { matchedEntryIds.add(it.id) }
                matchedPairs.add(TallyMatchedPair(sr, subset.map { it.id }, "Combined ${subset.size} entries"))
            }
        }

        // 6. Pass 2b — Small fee / rounding mismatch (±Rs. 25, same direction, within ±1 day)
        for (sr in activeStmtRows) {
            if (sr.id in matchedStmtIds) continue
            val cand = dedupedBank.firstOrNull { e ->
                e.id !in matchedEntryIds &&
                    entryDirection(e) == sr.direction &&
                    daysBetween(sr.date, e.date) <= 1L &&
                    abs(sr.amount - entryBankAmount(e)) in 0.5..25.0
            }
            if (cand != null) {
                matchedStmtIds.add(sr.id)
                matchedEntryIds.add(cand.id)
                val diff = round((sr.amount - entryBankAmount(cand)) * 100.0) / 100.0
                val hint = if (diff > 0) "+${fmtRs(diff)} on statement (possible fee/rounding)" else "${fmtRs(diff)} less on statement"
                mismatches.add(TallyAmountMismatch(sr, cand, diff, hint))
            }
        }

        val missingInTijori = activeStmtRows.filter { it.id !in matchedStmtIds }
        val missingOnStatement = if (partialMode) emptyList() else dedupedBank.filter { it.id !in matchedEntryIds }

        // 7. Pooled Closing Balance check across all uploaded statements
        val perSourceClosings = LinkedHashMap<String, Double>()
        for (st in statements) {
            val cBal = st.closingBalance ?: st.rows.firstOrNull()?.balance
            if (cBal != null) perSourceClosings[st.sourceName] = round(cBal * 100.0) / 100.0
        }
        val combinedClosing = if (perSourceClosings.isNotEmpty()) {
            round(perSourceClosings.values.sum() * 100.0) / 100.0
        } else null
        val tijoriBank = round((FinanceEngine.computeAccountBalances(tijoriEntries)["Bank"] ?: 0.0) * 100.0) / 100.0
        val closingGap = if (combinedClosing != null && !partialMode) {
            round((combinedClosing - tijoriBank) * 100.0) / 100.0
        } else null

        return TallySessionResult(
            windowStart = windowStart,
            windowEnd = windowEnd,
            sourceNames = statements.map { it.sourceName }.distinct(),
            partialMode = partialMode,
            matched = matchedPairs,
            selfTransfersCancelled = selfTransfers,
            missingInTijori = missingInTijori,
            missingOnStatement = missingOnStatement,
            amountMismatches = mismatches,
            combinedClosingBalance = combinedClosing,
            tijoriBankBalance = tijoriBank,
            closingBalanceGap = closingGap,
            perSourceClosings = perSourceClosings
        )
    }

    private fun isLikelyTransferMove(dr: StatementRow, cr: StatementRow, ownPhones: Set<String>): Boolean {
        if (dr.counterpartyPhone.isNotBlank() && dr.counterpartyPhone in ownPhones) return true
        val dLow = dr.description.lowercase(Locale.US)
        val cLow = cr.description.lowercase(Locale.US)
        val transferWords = listOf(
            "esewa", "khalti", "cips", "cps-", "accountft", "ibft", "money transferred",
            "bank debit", "bank deposit", "fund transfer", "meee", "mee", "withdraw", "load", "law:", "dla:"
        )
        return transferWords.any { dLow.contains(it) } || transferWords.any { cLow.contains(it) }
    }

    private fun findSmallSubsetSum(
        items: List<Entry>,
        target: Double,
        amtOf: (Entry) -> Double
    ): List<Entry>? {
        val n = kotlin.math.min(items.size, 10)
        // Check pairs
        for (i in 0 until n) {
            for (j in (i + 1) until n) {
                if (abs(amtOf(items[i]) + amtOf(items[j]) - target) < 0.01) {
                    return listOf(items[i], items[j])
                }
            }
        }
        // Check triples
        for (i in 0 until n) {
            for (j in (i + 1) until n) {
                for (k in (j + 1) until n) {
                    if (abs(amtOf(items[i]) + amtOf(items[j]) + amtOf(items[k]) - target) < 0.01) {
                        return listOf(items[i], items[j], items[k])
                    }
                }
            }
        }
        return null
    }

    private fun daysBetween(d1: String, d2: String): Long {
        return try {
            abs(ChronoUnit.DAYS.between(LocalDate.parse(d1), LocalDate.parse(d2)))
        } catch (ignored: Exception) { 99L }
    }
}
