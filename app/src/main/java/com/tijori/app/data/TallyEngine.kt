package com.tijori.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class AccountWatermark(
    val sourceName: String,
    val lastReconciledDate: String,
    val lastClosingBalance: Double
)

data class WatermarkCheck(
    val sourceName: String,
    val status: String, // CONTINUOUS | GAP_DETECTED | FIRST_RUN
    val detail: String
)

data class TallyMatchedPair(
    val statementRow: StatementRow,
    val entryIds: List<String>,
    val matchReason: String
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

data class TallyRefundOrCashbackPair(
    val debitRow: StatementRow,
    val creditRow: StatementRow,
    val netAmount: Double,
    val note: String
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

data class CcTallySummary(
    val statementDate: String,
    val dueDate: String,
    val totalOutstanding: Double,
    val minimumPayment: Double,
    val interestCharges: Double,
    val feesCharges: Double,
    val matchedCount: Int,
    val missingCardSwipes: List<StatementRow>,
    val missingPayments: List<StatementRow>,
    val extraTijoriCardEntries: List<Entry>,
    val tijoriCcDue: Double,
    val ccBalanceGap: Double
)

data class TallySessionResult(
    val windowStart: String,
    val windowEnd: String,
    val sourceNames: List<String>,
    val partialMode: Boolean,
    val matched: List<TallyMatchedPair>,
    val selfTransfersCancelled: List<TallySelfTransfer>,
    val refundCashbackPaired: List<TallyRefundOrCashbackPair>,
    val unloggedBankFees: List<StatementRow>,
    val missingInTijori: List<StatementRow>,
    val missingOnStatement: List<Entry>,
    val amountMismatches: List<TallyAmountMismatch>,
    val combinedClosingBalance: Double?,
    val tijoriBankBalance: Double,
    val closingBalanceGap: Double?,
    val perSourceClosings: Map<String, Double>,
    val watermarkChecks: List<WatermarkCheck> = emptyList(),
    val firstDriftDate: String = "",
    val firstDriftDetail: String = "",
    val ccSummary: CcTallySummary? = null,
    val aiProposals: List<AiDetectiveProposal> = emptyList()
)

/**
 * Pure-JVM Multi-Account Weekly Bank/Wallet + Monthly Nabil Credit Card Tally Engine (v2.4):
 * - Fixes NMB 9-digit SMS vs 10-digit PDF FPQR prefix matching
 * - Decodes truncated bank codes & phone numbers via MerchantAliasEngine
 * - Cancels cross-account self-transfers & net-zero fee+cashback / refund pairs
 * - Separates ATM Cash envelope entries from Bank statement matching while matching ATM withdrawals 1-to-1
 * - Bundles micro bank fees for 1-tap logging
 * - Pinpoints exact First-Drift Breakpoint date & checks Continuity Watermarks
 * - Reconciles Monthly Nabil Credit Card statements cleanly
 */
object TallyEngine {

    fun reconcileWeekly(
        statements: List<ParsedStatement>,
        tijoriEntries: List<Entry>,
        smsAlerts: List<ParsedSmsAlert> = emptyList(),
        ownPhones: Set<String> = emptySet(),
        learnedAliases: Map<String, MerchantAlias> = emptyMap(),
        watermarks: Map<String, AccountWatermark> = emptyMap(),
        windowStart: String,
        windowEnd: String,
        partialMode: Boolean = false
    ): TallySessionResult {
        val bankWalletStmts = statements.filter { !it.isCreditCardStatement }
        val ccStmt = statements.lastOrNull { it.isCreditCardStatement }

        val detectedOwn = bankWalletStmts.mapNotNull { it.detectedOwnerPhone.takeIf { p -> p.length == 10 } }.toSet()
        val allOwnPhones = (ownPhones.map { it.filter { c -> c.isDigit() }.takeLast(10) } + detectedOwn)
            .filter { it.length == 10 }.toSet()

        // 0. Check Continuity Watermarks against each uploaded statement's openingBalance
        val wmChecks = bankWalletStmts.map { st ->
            val prev = watermarks[st.sourceName]
            when {
                prev == null -> WatermarkCheck(st.sourceName, "FIRST_RUN", "First weekly tally baseline")
                st.openingBalance != null && abs(st.openingBalance - prev.lastClosingBalance) < 0.5 ->
                    WatermarkCheck(st.sourceName, "CONTINUOUS", "Opening matches prior close (${fmtRs(prev.lastClosingBalance)}) ✓")
                st.openingBalance != null ->
                    WatermarkCheck(
                        st.sourceName,
                        "GAP_DETECTED",
                        "Opening ${fmtRs(st.openingBalance)} differs from prior close ${fmtRs(prev.lastClosingBalance)} (${prev.lastReconciledDate})"
                    )
                else -> WatermarkCheck(st.sourceName, "CONTINUOUS", "Continues from ${prev.lastReconciledDate}")
            }
        }

        // 1. Collect bank/wallet rows within [windowStart..windowEnd], enrich NMB FPQR timestamps via PREFIX match, and decode aliases!
        val smsWithTime = smsAlerts.filter { it.timeLabel.isNotBlank() }
        val allStmtRows = bankWalletStmts.flatMap { st ->
            st.rows.filter { it.date in windowStart..windowEnd }.map { r ->
                val matchedSms = smsWithTime.firstOrNull { sms ->
                    val refHit = r.referenceId.isNotBlank() && sms.referenceId.isNotBlank() &&
                        (r.referenceId.startsWith(sms.referenceId) || sms.referenceId.startsWith(r.referenceId))
                    val dateAmtHit = sms.date == r.date && abs(sms.amount - r.amount) < 0.01
                    refHit || (r.sourceName == "NMB Bank" && sms.sender.contains("NMB", ignoreCase = true) && dateAmtHit)
                }
                val decoded = MerchantAliasEngine.decodeDescription(r.description, r.counterpartyPhone, learnedAliases)
                r.copy(
                    timeLabel = if (r.timeLabel.isBlank() && matchedSms != null) matchedSms.timeLabel else r.timeLabel,
                    description = decoded
                )
            }
        }

        // 2. Cancel cross-statement self-transfers BEFORE matching against Tijori
        val cancelledIds = HashSet<String>()
        val selfTransfers = mutableListOf<TallySelfTransfer>()
        val refundPairs = mutableListOf<TallyRefundOrCashbackPair>()

        val debits = allStmtRows.filter { it.direction == "DEBIT" }
        val credits = allStmtRows.filter { it.direction == "CREDIT" }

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

        for (dr in debits) {
            if (dr.id in cancelledIds) continue
            if (dr.counterpartyPhone.isNotBlank() && dr.counterpartyPhone in allOwnPhones) {
                cancelledIds.add(dr.id)
                selfTransfers.add(TallySelfTransfer(dr, null, "Own wallet load (${dr.sourceName})"))
            }
        }

        // 2c. Pair net-zero Fee + Cashback (e.g. Khalti Rs 10 Fee + Rs 10 Cashback same day) AND exact Refund pairs!
        for (cr in credits) {
            if (cr.id in cancelledIds || !cr.isCashbackOrRefund) continue
            val pairedDr = debits.firstOrNull { dr ->
                dr.id !in cancelledIds &&
                    dr.sourceName == cr.sourceName &&
                    daysBetween(dr.date, cr.date) <= 3L &&
                    (abs(dr.amount - cr.amount) < 0.01 || (cr.description.contains("refund", ignoreCase = true) && dr.amount >= cr.amount))
            }
            if (pairedDr != null) {
                val net = round((pairedDr.amount - cr.amount) * 100.0) / 100.0
                if (abs(net) < 0.01) {
                    cancelledIds.add(pairedDr.id)
                    cancelledIds.add(cr.id)
                    refundPairs.add(TallyRefundOrCashbackPair(pairedDr, cr, 0.0, "Net-zero ${pairedDr.sourceName} fee/cashback or full refund"))
                } else {
                    cancelledIds.add(cr.id)
                    refundPairs.add(TallyRefundOrCashbackPair(pairedDr, cr, net, "Partial refund (${fmtRs(cr.amount)} back of ${fmtRs(pairedDr.amount)})"))
                }
            }
        }

        val activeStmtRows = allStmtRows.filter { it.id !in cancelledIds }

        // 3. Prepare Tijori Bank entries in window (EXCLUDES ATM Cash & Credit Card; INCLUDES atm_withdrawal 1-to-1!)
        val dedupedBank = FinanceEngine.dedupeSplitGroups(tijoriEntries)
            .filter {
                it.account == "Bank" &&
                    it.type != "adjustment" &&
                    it.date in windowStart..windowEnd
            }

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

        // 4. Pass 1 — Exact Match (±2 days)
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
                    AtmCashEngine.TYPE_ATM_WITHDRAWAL -> "ATM cash envelope"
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

        // 6. Pass 2b — Small fee / rounding mismatch (±Rs. 25, ±1 day)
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

        val allMissingInTijori = activeStmtRows.filter { it.id !in matchedStmtIds }
        val unloggedFees = allMissingInTijori.filter { it.isBankFee && it.direction == "DEBIT" }
        val feeIds = unloggedFees.map { it.id }.toSet()
        val missingInTijori = allMissingInTijori.filter { it.id !in feeIds }
        val missingOnStatement = if (partialMode) emptyList() else dedupedBank.filter { it.id !in matchedEntryIds }

        // 7. First-Drift Breakpoint Pinpointing (earliest date with an unresolved discrepancy!)
        val driftEvents = mutableListOf<Triple<String, Double, String>>()
        for (sr in allMissingInTijori) {
            val signed = if (sr.direction == "CREDIT") sr.amount else -sr.amount
            driftEvents.add(Triple(sr.date, signed, "${sr.sourceName}: ${sr.description.take(26)} (${fmtRs(sr.amount)})"))
        }
        for (mm in mismatches) {
            driftEvents.add(Triple(mm.statementRow.date, -mm.delta, "Amount diff on ${mm.entry.note.take(22)} (${mm.hint})"))
        }
        for (e in missingOnStatement) {
            val amt = entryBankAmount(e)
            driftEvents.add(Triple(e.date, amt, "In Tijori only: ${e.note.take(24)} (${fmtRs(amt)})"))
        }
        val earliestDrift = driftEvents.minByOrNull { it.first }
        val firstDriftDate = earliestDrift?.first.orEmpty()
        val firstDriftDetail = if (earliestDrift != null) {
            val sameDayCount = driftEvents.count { it.first == firstDriftDate }
            "First drift on $firstDriftDate ($sameDayCount item${if (sameDayCount == 1) "" else "s"}): ${earliestDrift.third}"
        } else ""

        // 8. Pooled Closing Balance check across all uploaded bank/wallet statements
        val perSourceClosings = LinkedHashMap<String, Double>()
        for (st in bankWalletStmts) {
            val cBal = st.closingBalance ?: st.rows.firstOrNull()?.balance
            if (cBal != null) perSourceClosings[st.sourceName] = round(cBal * 100.0) / 100.0
        }
        val combinedClosing = if (perSourceClosings.isNotEmpty()) round(perSourceClosings.values.sum() * 100.0) / 100.0 else null
        val tijoriBank = round((FinanceEngine.computeAccountBalances(tijoriEntries)["Bank"] ?: 0.0) * 100.0) / 100.0
        val closingGap = if (combinedClosing != null && !partialMode) round((combinedClosing - tijoriBank) * 100.0) / 100.0 else null

        // 9. Optional Monthly Nabil Credit Card Reconciliation
        val ccSummary = ccStmt?.let { reconcileCreditCardStatement(it, tijoriEntries, learnedAliases) }

        return TallySessionResult(
            windowStart = windowStart,
            windowEnd = windowEnd,
            sourceNames = statements.map { it.sourceName }.distinct(),
            partialMode = partialMode,
            matched = matchedPairs,
            selfTransfersCancelled = selfTransfers,
            refundCashbackPaired = refundPairs,
            unloggedBankFees = unloggedFees,
            missingInTijori = missingInTijori,
            missingOnStatement = missingOnStatement,
            amountMismatches = mismatches,
            combinedClosingBalance = combinedClosing,
            tijoriBankBalance = tijoriBank,
            closingBalanceGap = closingGap,
            perSourceClosings = perSourceClosings,
            watermarkChecks = wmChecks,
            firstDriftDate = firstDriftDate,
            firstDriftDetail = firstDriftDetail,
            ccSummary = ccSummary
        )
    }

    fun reconcileCreditCardStatement(
        ccStmt: ParsedStatement,
        tijoriEntries: List<Entry>,
        learnedAliases: Map<String, MerchantAlias> = emptyMap()
    ): CcTallySummary {
        val decodedRows = ccStmt.rows.map { r ->
            r.copy(description = MerchantAliasEngine.decodeDescription(r.description, "", learnedAliases))
        }
        val minDate = decodedRows.minOfOrNull { it.date } ?: "1900-01-01"
        val maxDate = decodedRows.maxOfOrNull { it.date } ?: todayIso()

        val deduped = FinanceEngine.dedupeSplitGroups(tijoriEntries)
        val ccPurchasesInTijori = deduped.filter {
            it.account == "Credit Card" && (it.type == "expense" || it.type == "split") &&
                daysBetween(it.date, minDate) <= 35L && it.date <= maxDate
        }
        val ccPaymentsInTijori = deduped.filter { it.type == "cc_payment" }

        val matchedEntryIds = HashSet<String>()
        val missingSwipes = mutableListOf<StatementRow>()
        val missingPayments = mutableListOf<StatementRow>()
        var matchedCnt = 0

        for (r in decodedRows) {
            if (r.direction == "CREDIT") {
                val payHit = ccPaymentsInTijori.firstOrNull { p ->
                    p.id !in matchedEntryIds && abs(p.amount - r.amount) < 0.5 && daysBetween(p.date, r.date) <= 4L
                }
                if (payHit != null) { matchedEntryIds.add(payHit.id); matchedCnt++ }
                else missingPayments.add(r)
            } else {
                val buyHit = ccPurchasesInTijori.firstOrNull { e ->
                    val amt = if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount
                    e.id !in matchedEntryIds && abs(amt - r.amount) < 0.5 && daysBetween(e.date, r.date) <= 3L
                }
                if (buyHit != null) { matchedEntryIds.add(buyHit.id); matchedCnt++ }
                else missingSwipes.add(r)
            }
        }

        val extraTijori = ccPurchasesInTijori.filter { it.id !in matchedEntryIds && it.date in minDate..maxDate }
        val curCcDue = FinanceEngine.computeSummary(tijoriEntries).ccDue
        val stmtOut = if (ccStmt.ccTotalOutstanding > 0.0) ccStmt.ccTotalOutstanding else (ccStmt.closingBalance ?: 0.0)

        return CcTallySummary(
            statementDate = ccStmt.ccStatementDate,
            dueDate = ccStmt.ccDueDate,
            totalOutstanding = stmtOut,
            minimumPayment = ccStmt.ccMinimumPayment,
            interestCharges = ccStmt.ccInterestCharges,
            feesCharges = ccStmt.ccFeesCharges,
            matchedCount = matchedCnt,
            missingCardSwipes = missingSwipes,
            missingPayments = missingPayments,
            extraTijoriCardEntries = extraTijori,
            tijoriCcDue = curCcDue,
            ccBalanceGap = round((stmtOut - curCcDue) * 100.0) / 100.0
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
        for (i in 0 until n) {
            for (j in (i + 1) until n) {
                if (abs(amtOf(items[i]) + amtOf(items[j]) - target) < 0.01) return listOf(items[i], items[j])
            }
        }
        for (i in 0 until n) {
            for (j in (i + 1) until n) {
                for (k in (j + 1) until n) {
                    if (abs(amtOf(items[i]) + amtOf(items[j]) + amtOf(items[k]) - target) < 0.01) return listOf(items[i], items[j], items[k])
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
