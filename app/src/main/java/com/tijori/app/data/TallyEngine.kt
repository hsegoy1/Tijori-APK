package com.tijori.app.data

import java.time.LocalDate
import java.time.YearMonth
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

data class TallySubsetSuggestion(
    val statementRow: StatementRow,
    val entries: List<Entry>,
    val isSameDayExact: Boolean = false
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
    val days: Int = 30,
    val partialMode: Boolean = true,
    val windowMode: String = "LAST_MONTH", // LAST_MONTH | THIS_MONTH | CUSTOM
    val windowStart: String = "",
    val windowEnd: String = "",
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
    val interestAndTdsRows: List<StatementRow> = emptyList(),
    val missingInTijori: List<StatementRow>,
    val missingOnStatement: List<Entry>,
    val amountMismatches: List<TallyAmountMismatch>,
    val subsetSuggestions: List<TallySubsetSuggestion> = emptyList(),
    val ignoredCount: Int = 0,
    val combinedClosingBalance: Double?,
    val balanceAsOfDate: String = "",
    val closingBalanceDivergenceWarning: String = "",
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
 * Pure-JVM Multi-Account Monthly Bank/Wallet + Nabil Credit Card Tally Engine:
 * - Default window = previous complete calendar month (partialMode = true)
 * - Cancels cross-account self-transfers across NMB, Laxmi Sunrise, Sanima, Nabil, eSewa, Khalti & connectIPS (±2d, fee-inclusive)
 * - Matches exact entries (±3d) and fee-inclusive transfers (+Rs. 1..15) automatically
 * - Groups Bank Interest & TDS micro-rows into a collapsible 1-tap bucket
 * - Flags same-day 2–3 entry exact sums for 1-tap Auto-Link All
 * - Reconciles Monthly Nabil Credit Card statements cleanly (±4d)
 */
object TallyEngine {

    const val IGNORED_ENTRY_ID = "IGNORED"

    /**
     * Previous complete calendar month window (e.g., on Jan 1 2027 -> 2026-12-01..2026-12-31).
     */
    fun defaultMonthlyWindow(today: LocalDate = LocalDate.now()): Pair<String, String> {
        val prev = YearMonth.from(today).minusMonths(1)
        return prev.atDay(1).toString() to prev.atEndOfMonth().toString()
    }

    fun thisMonthWindow(today: LocalDate = LocalDate.now()): Pair<String, String> {
        val ym = YearMonth.from(today)
        return ym.atDay(1).toString() to today.toString()
    }

    private val MATCH_STOPWORDS = setOf(
        "paid", "bank", "from", "with", "that", "this", "bill", "card",
        "load", "food", "sent", "cash", "shop", "into", "your", "have",
        "fonepay", "payment", "transfer", "esewa", "khalti", "nmb", "laxmi", "sanima", "nabil"
    )

    private val NON_ALNUM = Regex("[^a-z0-9]+")

    /**
     * Stable row fingerprint that intentionally omits description (merchant aliases change it).
     */
    fun fingerprint(row: StatementRow): String {
        val dr = String.format(Locale.US, "%.2f", row.debit)
        val cr = String.format(Locale.US, "%.2f", row.credit)
        val bal = row.balance?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        return listOf(row.sourceName.trim(), row.date.trim(), dr, cr, row.referenceId.trim(), bal)
            .joinToString("|")
    }

    /**
     * Safe closing balance fallback that picks the latest row by date + parsed time rather than assuming sort order.
     */
    fun latestRowBalance(st: ParsedStatement): Double? {
        if (st.closingBalance != null) return st.closingBalance
        return st.rows.filter { it.balance != null }
            .maxByOrNull { row ->
                val mins = parseTimeMinutes(row.timeLabel)
                String.format(Locale.US, "%s|%04d", row.date, mins)
            }?.balance
    }

    private fun parseTimeMinutes(label: String): Int {
        val m = Regex("(\\d{1,2}):(\\d{2})\\s*(AM|PM)?", RegexOption.IGNORE_CASE).find(label.trim()) ?: return 0
        var hr = m.groupValues[1].toIntOrNull() ?: return 0
        val mn = m.groupValues[2].toIntOrNull() ?: return 0
        val ampm = m.groupValues[3].uppercase(Locale.US)
        if (ampm == "PM" && hr < 12) hr += 12
        if (ampm == "AM" && hr == 12) hr = 0
        return hr * 60 + mn
    }

    private fun shiftIsoDate(iso: String, deltaDays: Long): String {
        return try {
            LocalDate.parse(iso).plusDays(deltaDays).toString()
        } catch (ignored: Exception) {
            iso
        }
    }

    private fun matchScore(sr: StatementRow, e: Entry): Long {
        val descLow = sr.description.lowercase(Locale.US)
        val nameHit = e.note.lowercase(Locale.US)
            .split(NON_ALNUM)
            .any { it.length > 3 && it !in MATCH_STOPWORDS && it in descLow }
        return daysBetween(sr.date, e.date) * 10L - if (nameHit) 15L else 0L
    }

    fun reconcileMonthly(
        statements: List<ParsedStatement>,
        tijoriEntries: List<Entry>,
        smsAlerts: List<ParsedSmsAlert> = emptyList(),
        ownPhones: Set<String> = emptySet(),
        learnedAliases: Map<String, MerchantAlias> = emptyMap(),
        watermarks: Map<String, AccountWatermark> = emptyMap(),
        windowStart: String = defaultMonthlyWindow().first,
        windowEnd: String = defaultMonthlyWindow().second,
        partialMode: Boolean = true,
        savedLinks: Map<String, List<String>> = emptyMap()
    ): TallySessionResult = reconcileWeekly(
        statements = statements,
        tijoriEntries = tijoriEntries,
        smsAlerts = smsAlerts,
        ownPhones = ownPhones,
        learnedAliases = learnedAliases,
        watermarks = watermarks,
        windowStart = windowStart,
        windowEnd = windowEnd,
        partialMode = partialMode,
        savedLinks = savedLinks
    )

    fun reconcileWeekly(
        statements: List<ParsedStatement>,
        tijoriEntries: List<Entry>,
        smsAlerts: List<ParsedSmsAlert> = emptyList(),
        ownPhones: Set<String> = emptySet(),
        learnedAliases: Map<String, MerchantAlias> = emptyMap(),
        watermarks: Map<String, AccountWatermark> = emptyMap(),
        windowStart: String,
        windowEnd: String,
        partialMode: Boolean = false,
        savedLinks: Map<String, List<String>> = emptyMap()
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
                prev == null -> WatermarkCheck(st.sourceName, "FIRST_RUN", "First monthly tally baseline")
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

        // 2. Cancel cross-statement self-transfers BEFORE matching against Tijori (±2 days, optional transfer fee <= Rs. 15)
        val cancelledIds = HashSet<String>()
        val selfTransfers = mutableListOf<TallySelfTransfer>()
        val refundPairs = mutableListOf<TallyRefundOrCashbackPair>()

        val debits = allStmtRows.filter { it.direction == "DEBIT" }
        val credits = allStmtRows.filter { it.direction == "CREDIT" }

        for (dr in debits) {
            if (dr.id in cancelledIds) continue
            val matchCr = credits.firstOrNull { cr ->
                val diff = dr.amount - cr.amount
                cr.id !in cancelledIds &&
                    cr.sourceName != dr.sourceName &&
                    daysBetween(dr.date, cr.date) <= 2L &&
                    isLikelyTransferMove(dr, cr, allOwnPhones) &&
                    (abs(diff) < 0.01 || (diff in 0.01..15.0 && isFeeInclusiveTransferDesc("${dr.description} ${cr.description}")))
            }
            if (matchCr != null) {
                cancelledIds.add(dr.id)
                cancelledIds.add(matchCr.id)
                val feeDiff = round((dr.amount - matchCr.amount) * 100.0) / 100.0
                val feeNote = if (feeDiff > 0.01) " (incl. ${fmtRs(feeDiff)} fee)" else ""
                selfTransfers.add(TallySelfTransfer(dr, matchCr, "${dr.sourceName} → ${matchCr.sourceName}$feeNote"))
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

        // 3. Prepare Tijori Bank candidate entries in [start - 3 .. end + 3] (report missing only inside start..end!)
        val candidateStart = shiftIsoDate(windowStart, -3L)
        val candidateEnd = shiftIsoDate(windowEnd, 3L)
        val dedupedBank = FinanceEngine.dedupeSplitGroups(tijoriEntries)
            .filter {
                it.account == "Bank" &&
                    it.type != "adjustment" &&
                    it.date in candidateStart..candidateEnd
            }
        val entryIdsInBank = dedupedBank.map { it.id }.toSet()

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
        val subsetSuggestions = mutableListOf<TallySubsetSuggestion>()
        var ignoredCount = 0

        // 3b. Pass 0 — Apply remembered tally_link decisions (including IGNORED rows)
        if (savedLinks.isNotEmpty()) {
            for (sr in activeStmtRows) {
                val linked = savedLinks[fingerprint(sr)] ?: continue
                if (IGNORED_ENTRY_ID in linked) {
                    matchedStmtIds.add(sr.id)
                    ignoredCount++
                    continue
                }
                val validIds = linked.filter { it in entryIdsInBank && it !in matchedEntryIds }
                if (validIds.isNotEmpty()) {
                    matchedStmtIds.add(sr.id)
                    matchedEntryIds.addAll(validIds)
                    matchedPairs.add(TallyMatchedPair(sr, validIds, "Remembered link"))
                }
            }
        }

        // 4. Pass 1 — Ranked Exact Match (±3 days): score every valid pair and assign best first
        val exactPairs = activeStmtRows
            .filter { it.id !in matchedStmtIds }
            .flatMap { sr ->
                dedupedBank.filter { e ->
                    e.id !in matchedEntryIds &&
                        entryDirection(e) == sr.direction &&
                        abs(entryBankAmount(e) - sr.amount) < 0.01 &&
                        daysBetween(sr.date, e.date) <= 3L
                }.map { sr to it }
            }
            .sortedWith(
                compareBy<Pair<StatementRow, Entry>>(
                    { (sr, e) -> matchScore(sr, e) },
                    { (sr, e) -> daysBetween(sr.date, e.date) },
                    { (sr, _) -> sr.id },
                    { (_, e) -> e.id }
                )
            )

        for ((sr, cand) in exactPairs) {
            if (sr.id in matchedStmtIds || cand.id in matchedEntryIds) continue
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

        // 4b. Pass 1b — Auto-match fee-inclusive transfers (+Rs. 1..15 with fee/transfer keywords, ±3 days)
        val feeInclusivePairs = activeStmtRows
            .filter { it.id !in matchedStmtIds && isFeeInclusiveTransferDesc(it.description) }
            .flatMap { sr ->
                dedupedBank.filter { e ->
                    val fee = sr.amount - entryBankAmount(e)
                    e.id !in matchedEntryIds &&
                        entryDirection(e) == sr.direction &&
                        daysBetween(sr.date, e.date) <= 3L &&
                        fee in 1.0..15.0
                }.map { sr to it }
            }
            .sortedWith(
                compareBy<Pair<StatementRow, Entry>>(
                    { (sr, e) -> daysBetween(sr.date, e.date) },
                    { (sr, e) -> sr.amount - entryBankAmount(e) }
                )
            )

        for ((sr, cand) in feeInclusivePairs) {
            if (sr.id in matchedStmtIds || cand.id in matchedEntryIds) continue
            matchedStmtIds.add(sr.id)
            matchedEntryIds.add(cand.id)
            val fee = round((sr.amount - entryBankAmount(cand)) * 100.0) / 100.0
            matchedPairs.add(TallyMatchedPair(sr, listOf(cand.id), "Exact + fee (${fmtRs(fee)})"))
        }

        // 5. Pass 2a — Small fee / rounding mismatch (max 3% clamped to [1.0, 25.0], ±1 day)
        val mismatchPairs = activeStmtRows
            .filter { it.id !in matchedStmtIds }
            .flatMap { sr ->
                val maxDelta = (sr.amount * 0.03).coerceIn(1.0, 25.0)
                dedupedBank.filter { e ->
                    e.id !in matchedEntryIds &&
                        entryDirection(e) == sr.direction &&
                        daysBetween(sr.date, e.date) <= 1L &&
                        abs(sr.amount - entryBankAmount(e)) in 0.5..maxDelta
                }.map { sr to it }
            }
            .sortedWith(
                compareBy<Pair<StatementRow, Entry>>(
                    { (sr, e) -> daysBetween(sr.date, e.date) },
                    { (sr, e) -> abs(sr.amount - entryBankAmount(e)) }
                )
            )

        for ((sr, cand) in mismatchPairs) {
            if (sr.id in matchedStmtIds || cand.id in matchedEntryIds) continue
            matchedStmtIds.add(sr.id)
            matchedEntryIds.add(cand.id)
            val diff = round((sr.amount - entryBankAmount(cand)) * 100.0) / 100.0
            val hint = if (diff > 0) "+${fmtRs(diff)} on statement (possible fee/rounding)" else "${fmtRs(diff)} less on statement"
            mismatches.add(TallyAmountMismatch(sr, cand, diff, hint))
        }

        // 6. Pass 2b — Suggest (do NOT auto-match) 2–3 entries summing to 1 statement row (±1 day); mark exact same-day sums!
        for (sr in activeStmtRows) {
            if (sr.id in matchedStmtIds) continue
            val sameDayUnmatched = dedupedBank.filter { e ->
                e.id !in matchedEntryIds &&
                    entryDirection(e) == sr.direction &&
                    daysBetween(sr.date, e.date) <= 1L
            }
            val subset = findSmallSubsetSum(sameDayUnmatched, sr.amount, ::entryBankAmount)
            if (subset != null && subset.size >= 2) {
                val exactSameDay = subset.all { it.date == sr.date }
                subsetSuggestions.add(TallySubsetSuggestion(sr, subset, isSameDayExact = exactSameDay))
            }
        }

        val allMissingInTijori = activeStmtRows.filter { it.id !in matchedStmtIds }
        val interestAndTds = allMissingInTijori.filter { StatementParser.isInterestOrTdsDesc(it.description) }
        val intTdsIds = interestAndTds.map { it.id }.toSet()
        val unloggedFees = allMissingInTijori.filter { it.id !in intTdsIds && it.isBankFee && it.direction == "DEBIT" }
        val feeIds = unloggedFees.map { it.id }.toSet()
        val missingInTijori = allMissingInTijori.filter { it.id !in feeIds && it.id !in intTdsIds }
        val missingOnStatement = if (partialMode) emptyList() else dedupedBank.filter {
            it.id !in matchedEntryIds && it.date in windowStart..windowEnd
        }

        // 7. First-Drift Breakpoint Pinpointing (earliest date with an unresolved discrepancy!)
        val driftEvents = mutableListOf<Triple<String, Double, String>>()
        for (sr in missingInTijori + unloggedFees) {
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
            "First gap on $firstDriftDate ($sameDayCount item${if (sameDayCount == 1) "" else "s"}): ${earliestDrift.third}"
        } else ""

        // 8. Date-aligned Pooled Closing Balance check (compare both sides on the SAME asOf date)
        val stmtMaxDates = bankWalletStmts.mapNotNull { st -> st.rows.maxOfOrNull { it.date } }
        val asOf = stmtMaxDates.minOrNull() ?: windowEnd
        val maxStmtDate = stmtMaxDates.maxOrNull() ?: windowEnd
        val divergenceWarning = if (stmtMaxDates.size >= 2 && daysBetween(asOf, maxStmtDate) > 7L) {
            "Statements end on different dates ($asOf vs $maxStmtDate) — balance rolled back to $asOf."
        } else ""

        val perSourceClosings = LinkedHashMap<String, Double>()
        for (st in bankWalletStmts) {
            val close = latestRowBalance(st) ?: continue
            val later = st.rows.filter { it.date > asOf }.sumOf { it.credit - it.debit }
            perSourceClosings[st.sourceName] = round((close - later) * 100.0) / 100.0
        }
        val combinedClosing = if (perSourceClosings.isNotEmpty()) round(perSourceClosings.values.sum() * 100.0) / 100.0 else null
        val tijoriBank = round((FinanceEngine.computeAccountBalances(tijoriEntries.filter { it.date <= asOf })["Bank"] ?: 0.0) * 100.0) / 100.0
        val closingGap = if (combinedClosing != null && !partialMode) round((combinedClosing - tijoriBank) * 100.0) / 100.0 else null

        // 9. Optional Monthly Nabil Credit Card Reconciliation
        val ccSummary = ccStmt?.let { reconcileCreditCardStatement(it, tijoriEntries, learnedAliases, savedLinks) }

        return TallySessionResult(
            windowStart = windowStart,
            windowEnd = windowEnd,
            sourceNames = statements.map { it.sourceName }.distinct(),
            partialMode = partialMode,
            matched = matchedPairs,
            selfTransfersCancelled = selfTransfers,
            refundCashbackPaired = refundPairs,
            unloggedBankFees = unloggedFees,
            interestAndTdsRows = interestAndTds,
            missingInTijori = missingInTijori,
            missingOnStatement = missingOnStatement,
            amountMismatches = mismatches,
            subsetSuggestions = subsetSuggestions,
            ignoredCount = ignoredCount,
            combinedClosingBalance = combinedClosing,
            balanceAsOfDate = asOf,
            closingBalanceDivergenceWarning = divergenceWarning,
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
        learnedAliases: Map<String, MerchantAlias> = emptyMap(),
        savedLinks: Map<String, List<String>> = emptyMap()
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
        val ccCreditsInTijori = deduped.filter {
            it.type == "cc_payment" || (it.account == "Credit Card" && it.type == "income")
        }
        val allEntryIds = deduped.map { it.id }.toSet()

        val matchedEntryIds = HashSet<String>()
        val missingSwipes = mutableListOf<StatementRow>()
        val missingPayments = mutableListOf<StatementRow>()
        var matchedCnt = 0

        for (r in decodedRows) {
            val linked = savedLinks[fingerprint(r)]
            if (linked != null) {
                if (IGNORED_ENTRY_ID in linked) {
                    matchedCnt++
                    continue
                }
                val valid = linked.filter { it in allEntryIds && it !in matchedEntryIds }
                if (valid.isNotEmpty()) {
                    matchedEntryIds.addAll(valid)
                    matchedCnt++
                    continue
                }
            }
            if (r.direction == "CREDIT") {
                val payHit = ccCreditsInTijori.firstOrNull { p ->
                    p.id !in matchedEntryIds && abs(p.amount - r.amount) < 0.5 && daysBetween(p.date, r.date) <= 4L
                }
                if (payHit != null) { matchedEntryIds.add(payHit.id); matchedCnt++ }
                else missingPayments.add(r)
            } else {
                val buyHit = ccPurchasesInTijori.firstOrNull { e ->
                    val amt = if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount
                    e.id !in matchedEntryIds && abs(amt - r.amount) < 0.5 && daysBetween(e.date, r.date) <= 4L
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

    private val TRANSFER_KEYWORDS = listOf(
        "esewa", "khalti", "cips", "connectips", "cps-", "ips", "accountft", "ibft",
        "fonepay ibft", "money transferred", "bank debit", "bank deposit", "fund transfer",
        "own account", "own acct", "self", "my account", "sanima", "laxmi", "nmb", "nabil",
        "meee", "mee", "withdraw", "load", "law:", "dla:"
    )

    private val FEE_TRANSFER_KEYWORDS = listOf(
        "fee", "charge", "chg", "ibft", "cips", "connectips", "ips", "fonepay",
        "esewa", "khalti", "transfer", "fund"
    )

    private fun isFeeInclusiveTransferDesc(desc: String): Boolean {
        val low = desc.lowercase(Locale.US)
        return FEE_TRANSFER_KEYWORDS.any { low.contains(it) }
    }

    private fun isLikelyTransferMove(dr: StatementRow, cr: StatementRow, ownPhones: Set<String>): Boolean {
        if (dr.counterpartyPhone.isNotBlank() && dr.counterpartyPhone in ownPhones) return true
        if (cr.counterpartyPhone.isNotBlank() && cr.counterpartyPhone in ownPhones) return true
        val dLow = dr.description.lowercase(Locale.US)
        val cLow = cr.description.lowercase(Locale.US)
        return TRANSFER_KEYWORDS.any { dLow.contains(it) } || TRANSFER_KEYWORDS.any { cLow.contains(it) }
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
