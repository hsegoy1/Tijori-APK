package com.tijori.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AiCleanupItem(
    val id: String = "",
    val kind: String = "AUTO_POLISH", // AUTO_POLISH | CASH_CHECKIN | ATM_SMS | UNSORTED | DUPLICATE | MISSING_BILL | FEE_SUMMARY
    val entryId: String? = null,
    val duplicateOfEntryId: String? = null,
    val alertId: String? = null,
    val title: String = "",
    val detail: String = "",
    val originalNote: String = "",
    val newNote: String = "",
    val originalCategory: String = "",
    val originalSubcategory: String = "",
    val originalCategoryId: String? = null,
    val newCategory: String = "",
    val newSubcategory: String = "",
    val newCategoryId: String? = null,
    val date: String = todayIso(),
    val dismissed: Boolean = false,
    val undone: Boolean = false
)

data class HygienePassResult(
    val autoUpdates: List<Entry>,
    val items: List<AiCleanupItem>
)

/**
 * Pure-JVM Quiet Daily Watchdog & Needs Attention Engine:
 *  - NEVER re-flags AI_FINAL / USER_LOCKED entries unless the note is genuinely blank/vague and un-dismissed.
 *  - High-signal checks:
 *    1) Probable Duplicates (same date + same amount + same direction) -> 1-tap Merge / Delete Duplicate
 *    2) Missing Recurring Bills (due within ±2 days, not logged yet)
 *    3) Monthly Bank / Transfer Fee Summary (quiet single-line tally)
 *    4) Leftover ATM cash check-in & unlogged ATM SMS alerts
 */
object HygieneEngine {
    private val VAGUE_NOTES = setOf(
        "fonepay qr", "bank withdrawal", "nmb_alert debit", "nabil_alert debit",
        "pocket cash remainder (envelope closed)", "expense", "misc", "other", "cash"
    )

    fun isVagueNote(note: String): Boolean {
        val norm = note.trim().lowercase()
        return norm.length <= 2 || norm in VAGUE_NOTES || norm.startsWith("nmb_alert ") || norm.startsWith("nabil_alert ")
    }

    fun buildHygienePass(
        entries: List<Entry>,
        smsAlerts: List<ParsedSmsAlert>,
        atmStatus: AtmEnvelopeStatus,
        existingItems: List<AiCleanupItem>,
        phraseRules: Map<String, PhraseRule> = emptyMap(),
        asOfDate: String = todayIso(),
        windowDays: Int = 14,
        recurringBills: List<RecurringBill> = emptyList()
    ): HygienePassResult {
        val today = runCatching { LocalDate.parse(asOfDate) }.getOrElse { LocalDate.now() }
        val cutoff = today.minusDays(windowDays.toLong())
        val existingIds = existingItems.map { it.id }.toSet()

        val autoUpdates = mutableListOf<Entry>()
        val newItems = mutableListOf<AiCleanupItem>()

        // 1. Review recent expense/split entries (hard-skip USER_LOCKED and AI_FINAL unless genuinely blank/vague)
        for (e in entries) {
            if (e.type != "expense" && e.type != "split") continue
            val d = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: continue
            if (d.isBefore(cutoff)) continue

            val state = AiState.normalize(e.aiState)
            val isLocked = state == AiState.USER_LOCKED || CatSource.fromString(e.catSource) == CatSource.USER
            val isFinalized = e.isAiFinalizedForCurrentContent()
            val vague = isVagueNote(e.note)

            if (isLocked && !e.note.isBlank()) continue
            if (isFinalized && !vague) continue

            val isUnsorted = e.category.equals("Unsorted", ignoreCase = true) || e.categoryId == "unsorted"
            val needsReview = isUnsorted || !e.catSure || vague
            if (!needsReview) continue

            val itemIdPolish = "hyg_pol_${e.id}"
            if ((isUnsorted || !e.catSure) && !isFinalized && !isLocked) {
                val noteForCat = if (AtmCashEngine.isStandaloneCashDescription(e.note)) {
                    AtmCashEngine.stripCashWordForClassification(e.note)
                } else e.note

                val cls = CategoryEngine.classifyOffline(
                    description = noteForCat,
                    rules = phraseRules,
                    confirmedHistory = entries.filter { it.catSure && it.categoryId != "unsorted" }
                )
                val def = CategoryEngine.defById(cls.categoryId)
                val improved = cls.sure && cls.categoryId != "unsorted" && cls.categoryId != e.categoryId

                if (improved && itemIdPolish !in existingIds) {
                    val upgraded = e.copy(
                        category = def.group,
                        subcategory = def.sub,
                        categoryId = def.id,
                        catSource = cls.source.name,
                        catSure = true,
                        aiState = AiState.AI_FINAL,
                        aiFingerprint = e.currentAiFingerprint(),
                        syncStatus = "PENDING"
                    )
                    autoUpdates.add(upgraded)
                    newItems.add(
                        AiCleanupItem(
                            id = itemIdPolish,
                            kind = "AUTO_POLISH",
                            entryId = e.id,
                            title = "Recategorized '${e.note.take(28)}'",
                            detail = "${e.category} → ${def.group} · ${def.sub} (${fmtRs(e.amount)})",
                            originalNote = e.note,
                            newNote = e.note,
                            originalCategory = e.category,
                            originalSubcategory = e.subcategory,
                            originalCategoryId = e.categoryId,
                            newCategory = def.group,
                            newSubcategory = def.sub,
                            newCategoryId = def.id,
                            date = e.date
                        )
                    )
                } else if ((isUnsorted || vague) && "hyg_chk_${e.id}" !in existingIds) {
                    newItems.add(
                        AiCleanupItem(
                            id = "hyg_chk_${e.id}",
                            kind = "UNSORTED",
                            entryId = e.id,
                            title = "Check '${e.note.take(28)}'",
                            detail = "${fmtRs(e.amount)} on ${e.date} — tap to add a clear note or category",
                            originalNote = e.note,
                            originalCategory = e.category,
                            originalSubcategory = e.subcategory,
                            originalCategoryId = e.categoryId,
                            date = e.date
                        )
                    )
                }
            } else if (vague && "hyg_chk_${e.id}" !in existingIds) {
                newItems.add(
                    AiCleanupItem(
                        id = "hyg_chk_${e.id}",
                        kind = "UNSORTED",
                        entryId = e.id,
                        title = "Clarify '${e.note.take(28).ifBlank { "blank note" }}'",
                        detail = "${fmtRs(e.amount)} on ${e.date} — vague description, tap to update",
                        originalNote = e.note,
                        originalCategory = e.category,
                        originalSubcategory = e.subcategory,
                        originalCategoryId = e.categoryId,
                        date = e.date
                    )
                )
            }
        }

        // 2. Probable Duplicates (same date + same rounded amount + same direction/type group)
        val dedupedEntries = FinanceEngine.dedupeSplitGroups(entries)
            .filter { e ->
                val d = runCatching { LocalDate.parse(e.date) }.getOrNull()
                d != null && !d.isBefore(cutoff) && e.type != "adjustment"
            }
        val byDateAmtDir = dedupedEntries.groupBy { e ->
            val dir = if (e.type == "income" || e.type == "collect") "CR" else "DR"
            val amt = if (e.type == "split") (e.totalAmount ?: e.amount) else e.amount
            "${e.date}|${kotlin.math.round(amt).toLong()}|$dir"
        }
        for ((_, group) in byDateAmtDir) {
            if (group.size < 2) continue
            val sorted = group.sortedBy { it.id.toLongOrNull() ?: 0L }
            val original = sorted.first()
            for (dup in sorted.drop(1)) {
                val dupId = "hyg_dup_${original.id}_${dup.id}"
                if (dupId in existingIds) continue
                val amt = if (dup.type == "split") (dup.totalAmount ?: dup.amount) else dup.amount
                newItems.add(
                    AiCleanupItem(
                        id = dupId,
                        kind = "DUPLICATE",
                        entryId = dup.id,
                        duplicateOfEntryId = original.id,
                        title = "Possible duplicate · ${fmtRs(amt, false)}",
                        detail = "${dup.date}: '${dup.note.take(26)}' matches '${original.note.take(26)}'",
                        originalNote = dup.note,
                        date = dup.date
                    )
                )
            }
        }

        // 3. Missing Recurring Bills (due within ±2 days of today, not logged yet this month)
        val monthPrefix = asOfDate.take(7)
        val monthEntries = dedupedEntries.filter { it.date.startsWith(monthPrefix) && (it.type == "expense" || it.type == "split") }
        for (bill in recurringBills.filter { it.active && it.amountRs > 0.0 }) {
            val safeDay = bill.dueDay.coerceIn(1, today.lengthOfMonth())
            val dueDate = today.withDayOfMonth(safeDay)
            val daysDiff = ChronoUnit.DAYS.between(today, dueDate)
            if (daysDiff !in -2L..2L) continue

            val billId = "hyg_bill_${bill.id}_$monthPrefix"
            if (billId in existingIds) continue

            val billTokens = bill.name.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
            val alreadyLogged = monthEntries.any { e ->
                val noteLower = e.note.lowercase()
                val nameHit = billTokens.any { tok -> tok in noteLower }
                val amtHit = kotlin.math.abs(e.amount - bill.amountRs) <= bill.amountRs * 0.25 + 100.0
                nameHit || (amtHit && e.category.equals(bill.category, ignoreCase = true) &&
                    runCatching { kotlin.math.abs(ChronoUnit.DAYS.between(LocalDate.parse(e.date), dueDate)) <= 4L }.getOrDefault(false))
            }
            if (!alreadyLogged) {
                val whenLabel = when {
                    daysDiff == 0L -> "due today"
                    daysDiff > 0L -> "due in ${daysDiff}d"
                    else -> "due ${-daysDiff}d ago"
                }
                newItems.add(
                    AiCleanupItem(
                        id = billId,
                        kind = "MISSING_BILL",
                        title = "${bill.name} not logged ($whenLabel)",
                        detail = "Usually ~${fmtRs(bill.amountRs, false)} around day ${bill.dueDay} — log it once paid",
                        date = dueDate.toString()
                    )
                )
            }
        }

        // 4. Monthly Bank / Transfer Fee Summary (quiet single-line tally)
        val feeEntries = monthEntries.filter { e ->
            StatementParser.isFeeDescription(e.note) || e.categoryId == "admin_learning.fees_docs"
        }
        val feeTotal = feeEntries.sumOf { it.amount }
        if (feeEntries.isNotEmpty() && feeTotal >= 1.0) {
            val feeId = "hyg_fee_$monthPrefix"
            if (feeId !in existingIds) {
                newItems.add(
                    AiCleanupItem(
                        id = feeId,
                        kind = "FEE_SUMMARY",
                        title = "Bank & transfer fees: ${fmtRs(feeTotal, false)} this month",
                        detail = "${feeEntries.size} charge${if (feeEntries.size == 1) "" else "s"} logged in $monthPrefix",
                        date = asOfDate
                    )
                )
            }
        }

        // 5. Leftover ATM Cash Check-in (remaining >= Rs. 100 and untouched for >= 2 days)
        if (atmStatus.remainingCash >= 100.0 && atmStatus.lastWithdrawalDate.isNotBlank()) {
            val wDate = runCatching { LocalDate.parse(atmStatus.lastWithdrawalDate) }.getOrNull()
            val daysAgo = if (wDate != null) ChronoUnit.DAYS.between(wDate, today) else 0L
            val cashId = "hyg_cash_${atmStatus.lastWithdrawalDate}_${atmStatus.remainingCash.toInt()}"
            if (daysAgo >= 2 && cashId !in existingIds) {
                val place = if (atmStatus.lastWithdrawalLocation.isNotBlank()) " from ${atmStatus.lastWithdrawalLocation}" else ""
                newItems.add(
                    AiCleanupItem(
                        id = cashId,
                        kind = "CASH_CHECKIN",
                        title = "ATM cash check-in (${fmtRs(atmStatus.remainingCash)} left)",
                        detail = "Pulled ${daysAgo}d ago$place — still in your wallet, or log what you spent?",
                        date = asOfDate
                    )
                )
            }
        }

        // 6. Unmatched ATM withdrawal SMS alerts
        for (a in smsAlerts.filter { it.status == "UNMATCHED" && it.isAtmWithdrawal }) {
            val atmSmsId = "hyg_atm_sms_${a.id}"
            if (atmSmsId !in existingIds) {
                newItems.add(
                    AiCleanupItem(
                        id = atmSmsId,
                        kind = "ATM_SMS",
                        alertId = a.id,
                        title = "${a.merchant} · ${fmtRs(a.amount)}",
                        detail = "Unlogged ATM pull on ${a.date} — tap to move Bank → ATM Cash envelope",
                        date = a.date
                    )
                )
            }
        }

        return HygienePassResult(
            autoUpdates = autoUpdates,
            items = newItems.take(20)
        )
    }
}
