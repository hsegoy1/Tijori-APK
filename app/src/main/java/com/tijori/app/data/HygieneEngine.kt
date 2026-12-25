package com.tijori.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AiCleanupItem(
    val id: String = "",
    val kind: String = "AUTO_POLISH", // AUTO_POLISH | CASH_CHECKIN | ATM_SMS | UNSORTED
    val entryId: String? = null,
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
 * Pure-JVM Daily Hygiene & Needs Attention Engine:
 *  - Reviews last 14 days of vague / low-confidence / Unsorted entries.
 *  - Auto-applies safe category upgrades while preserving original values for 1-tap Undo / Edit.
 *  - Flags leftover ATM cash (untouched >= 2 days) and unlogged ATM withdrawal SMS alerts.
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
        windowDays: Int = 14
    ): HygienePassResult {
        val today = runCatching { LocalDate.parse(asOfDate) }.getOrElse { LocalDate.now() }
        val cutoff = today.minusDays(windowDays.toLong())
        val existingIds = existingItems.map { it.id }.toSet()

        val autoUpdates = mutableListOf<Entry>()
        val newItems = mutableListOf<AiCleanupItem>()

        // 1. Review recent expense/split entries for safe category polish or Unsorted flags
        for (e in entries) {
            if (e.type != "expense" && e.type != "split") continue
            val d = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: continue
            if (d.isBefore(cutoff)) continue

            val isUnsorted = e.category.equals("Unsorted", ignoreCase = true) || e.categoryId == "unsorted"
            val needsReview = isUnsorted || !e.catSure || isVagueNote(e.note)
            if (!needsReview) continue

            val itemIdPolish = "hyg_pol_${e.id}"
            if (isUnsorted || !e.catSure) {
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
                } else if ((isUnsorted || isVagueNote(e.note)) && "hyg_chk_${e.id}" !in existingIds) {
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
            } else if (isVagueNote(e.note) && "hyg_chk_${e.id}" !in existingIds) {
                newItems.add(
                    AiCleanupItem(
                        id = "hyg_chk_${e.id}",
                        kind = "UNSORTED",
                        entryId = e.id,
                        title = "Clarify '${e.note.take(28)}'",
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

        // 2. Leftover ATM Cash Check-in (remaining >= Rs. 100 and untouched for >= 2 days)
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

        // 3. Unmatched ATM withdrawal SMS alerts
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
