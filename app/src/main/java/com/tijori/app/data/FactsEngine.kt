package com.tijori.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.max
import kotlin.math.round

enum class FactKind {
    OBLIGATION,
    RECEIVABLE,
    SHELF,
    SPEND_SUMMARY,
    FORECAST,
    FOOD_SPLIT,
    HABIT,
    ONE_OFF,
    WEEKDAY_PEAK,
    MISSING_BILL,
    DATA_CONFIDENCE,
    PROTEIN_PRICE,
    EMPTY_DABBA_EFFECT,
    BUY_VS_EAT
}

enum class FactConfidence {
    HIGH,
    MEDIUM,
    LOW
}

data class InsightFact(
    val id: String,
    val kind: FactKind,
    val window: String,
    val values: Map<String, Any?>,
    val evidence: List<String> = emptyList(),
    val confidence: FactConfidence = FactConfidence.HIGH
)

data class FactsBundle(
    val periodType: String,
    val periodWindow: String,
    val asOfDate: String,
    val asOfWeekday: String,
    val facts: List<InsightFact>,
    val personAliasToReal: Map<String, String>,
    val personRealToAlias: Map<String, String>,
    val isQuietDay: Boolean
) {
    fun byId(id: String): InsightFact? = facts.find { it.id == id }
    fun byKind(kind: FactKind): List<InsightFact> = facts.filter { it.kind == kind }
}

/**
 * Deterministic, offline-first Facts Engine (Stage 2).
 * Kotlin calculates every number, window, weekday, and evidence ID;
 * downstream AI only selects, ranks, and phrases facts using placeholders.
 */
object FactsEngine {
    private val RECURRING_BILL_SUBCATS = listOf("Internet/Mobile", "Electricity", "Water", "Gas", "Gym")
    private val NON_HABIT_CATEGORIES = setOf("Housing & Utilities", "Home and bills", "Finance & Fees", "Admin and learning")
    private val NON_ONEOFF_CATEGORIES = setOf("Housing & Utilities", "Home and bills", "Groceries", "Home food", "Finance & Fees")
    private val PROTEIN_KEYWORDS = listOf("chicken", "mutton", "egg", "anda", "kukhura", "khasi", "paneer", "curd", "dahi", "sattu", "soy", "masu", "protein", "whey")

    fun buildFacts(
        periodType: String,
        entries: List<Entry>,
        rentLedger: RentLedger? = null,
        kitchen: KitchenStateBlob? = null,
        confirmedNoSpendDates: Set<String> = emptySet(),
        dismissedFactIds: Set<String> = emptySet(),
        dismissedKinds: Set<FactKind> = emptySet(),
        today: LocalDate = LocalDate.now()
    ): FactsBundle {
        val todayStr = today.toString()
        val todayWeekday = FinanceEngine.weekdayName(todayStr)
        val deduped = FinanceEngine.dedupeSplitGroups(entries)
        val allExpenses = deduped.filter { it.type == "expense" || it.type == "split" }

        val correctness = FinanceEngine.computePeriodCorrectness(periodType, entries, rentLedger, today)
        val periodStart = when (periodType) {
            "weekly" -> today.minusDays(6)
            "monthly" -> today.withDayOfMonth(1)
            else -> today
        }
        val periodStartStr = periodStart.toString()
        val periodExp = allExpenses.filter { it.date in periodStartStr..todayStr }

        val earliestExpDate = allExpenses.minOfOrNull { it.date }?.let {
            try { LocalDate.parse(it) } catch (ignored: Exception) { null }
        }
        val historyDays = if (earliestExpDate != null) ChronoUnit.DAYS.between(earliestExpDate, today).coerceAtLeast(0L) else 0L

        val facts = mutableListOf<InsightFact>()

        // 1. Tijori Shelf (free = bank - card - unpaid_rent; owed NEVER counted as free)
        facts.add(
            InsightFact(
                id = "tijori_shelf",
                kind = FactKind.SHELF,
                window = "as_of:$todayStr",
                values = mapOf(
                    "bank" to round2(correctness.bank),
                    "cardOutstanding" to round2(correctness.cardOutstanding),
                    "unpaidRent" to round2(correctness.unpaidRent),
                    "freeCash" to round2(correctness.freeCash),
                    "cashStillToLeave" to round2(correctness.cashStillToLeave),
                    "owedToUser" to round2(correctness.owedToUser),
                    "runwayMonths" to correctness.forecast.runwayMonths
                ),
                evidence = emptyList(),
                confidence = FactConfidence.HIGH
            )
        )

        // 2. Unpaid Rent Obligation
        val rentRem = rentLedger?.let { NepaliCalendar.rentRemainingMonths(it, entries, today) }.orEmpty()
        val rentPaidTill = rentLedger?.let { NepaliCalendar.rentPaidTill(it, entries, today)?.let { k -> NepaliCalendar.absToLabel(k) } } ?: ""
        if (rentRem.isNotEmpty() && correctness.unpaidRent > 0.5) {
            val rentEvidence = deduped.filter {
                it.type == "expense" && (it.subcategory.equals("Rent", ignoreCase = true) || it.note.contains("rent", ignoreCase = true))
            }.sortedByDescending { it.date }.take(4).map { it.id }
            facts.add(
                InsightFact(
                    id = "rent_unpaid",
                    kind = FactKind.OBLIGATION,
                    window = "as_of:$todayStr",
                    values = mapOf(
                        "amount" to round2(correctness.unpaidRent),
                        "months" to rentRem.map { it.label },
                        "monthCount" to rentRem.size,
                        "paidTill" to rentPaidTill
                    ),
                    evidence = rentEvidence,
                    confidence = FactConfidence.HIGH
                )
            )
        }

        // 3. Credit Card Outstanding Obligation
        val unpaidCc = FinanceEngine.getUnpaidCcItems(entries)
        if (correctness.cardOutstanding > 0.5) {
            facts.add(
                InsightFact(
                    id = "card_due",
                    kind = FactKind.OBLIGATION,
                    window = "as_of:$todayStr",
                    values = mapOf(
                        "amount" to round2(correctness.cardOutstanding),
                        "itemCount" to unpaidCc.size,
                        "oldestDate" to (unpaidCc.minOfOrNull { it.date } ?: todayStr)
                    ),
                    evidence = unpaidCc.map { it.id },
                    confidence = FactConfidence.HIGH
                )
            )
        }

        // 4. Missing Expected Recurring Bills (3+ previous cycles, past usual day + 3d)
        val mStartStr = today.withDayOfMonth(1).toString()
        val curMonthExp = allExpenses.filter { it.date in mStartStr..todayStr }
        val priorExp = allExpenses.filter { it.date < mStartStr }
        val curPaidSubcats = curMonthExp.map { it.subcategory }.toSet()
        for (sub in RECURRING_BILL_SUBCATS) {
            if (sub in curPaidSubcats) continue
            val subPrior = priorExp.filter { it.subcategory.equals(sub, ignoreCase = true) }
            val byMonth = subPrior.groupBy { it.date.take(7) }
            if (byMonth.size >= 3) {
                val monthTotals = byMonth.values.map { list -> list.sumOf { it.amount } }
                val usualDays = byMonth.values.mapNotNull { list ->
                    list.mapNotNull { it.date.drop(8).take(2).toIntOrNull() }.minOrNull()?.toDouble()
                }
                val usualDay = FinanceEngine.computeMedian(usualDays).toInt().coerceIn(1, 28)
                if (today.dayOfMonth >= usualDay + 3) {
                    val expectedAmt = round2(FinanceEngine.computeMedian(monthTotals))
                    facts.add(
                        InsightFact(
                            id = "missing_bill_${slugify(sub)}",
                            kind = FactKind.MISSING_BILL,
                            window = "mtd:$mStartStr..$todayStr",
                            values = mapOf(
                                "subcategory" to sub,
                                "expectedAmount" to expectedAmt,
                                "usualDay" to usualDay,
                                "cyclesCount" to byMonth.size
                            ),
                            evidence = subPrior.sortedByDescending { it.date }.take(6).map { it.id },
                            confidence = FactConfidence.HIGH
                        )
                    )
                }
            }
        }

        // 5. Receivables with Ageing Buckets & Privacy Aliasing (P1, P2, ...)
        val openPeople = FinanceEngine.computePeopleSummaries(entries)
            .filter { it.balance > 0.5 }
            .sortedWith(compareByDescending<PersonSummary> { it.balance }.thenBy { it.name })
        val aliasToReal = LinkedHashMap<String, String>()
        val realToAlias = LinkedHashMap<String, String>()
        openPeople.forEachIndexed { idx, p ->
            val alias = "P${idx + 1}"
            aliasToReal[alias] = p.name
            realToAlias[p.name] = alias
            val oldestDate = p.activeTxns.minOfOrNull { it.date } ?: p.lastDate
            val daysOverdue = try {
                ChronoUnit.DAYS.between(LocalDate.parse(oldestDate), today).coerceAtLeast(0L).toInt()
            } catch (ignored: Exception) { 0 }
            val ageBucket = when {
                daysOverdue >= 45 -> "45d+"
                daysOverdue >= 30 -> "30d+"
                daysOverdue >= 14 -> "14d+"
                else -> "<14d"
            }
            facts.add(
                InsightFact(
                    id = "receivable_${alias.lowercase(Locale.US)}",
                    kind = FactKind.RECEIVABLE,
                    window = "as_of:$todayStr",
                    values = mapOf(
                        "personAlias" to alias,
                        "amount" to round2(p.balance),
                        "oldestDate" to oldestDate,
                        "daysOverdue" to daysOverdue,
                        "ageBucket" to ageBucket
                    ),
                    evidence = p.activeTxns.map { it.id },
                    confidence = FactConfidence.HIGH
                )
            )
        }

        // 6. One-Off Detection (rare & large, gated on 6+ weeks / 42+ days history)
        val oneOffIds = HashSet<String>()
        if (historyDays >= 42L && periodExp.isNotEmpty()) {
            val last42Start = today.minusDays(42).toString()
            val recent42 = allExpenses.filter { it.date in last42Start..todayStr }
            val phraseCounts42 = recent42.filter { it.note.isNotBlank() }
                .groupBy { normalizeKey(it.note) }
                .mapValues { it.value.size }
            val medianExp = FinanceEngine.computeMedian(allExpenses.map { it.amount })
            val threshold = max(2000.0, medianExp * 3.0)

            val oneOffs = periodExp.filter { e ->
                e.category !in NON_ONEOFF_CATEGORIES &&
                    !e.subcategory.equals("Rent", ignoreCase = true) &&
                    e.amount >= threshold &&
                    (e.note.isBlank() || (phraseCounts42[normalizeKey(e.note)] ?: 1) <= 1)
            }.sortedByDescending { it.amount }

            for (e in oneOffs.take(5)) {
                oneOffIds.add(e.id)
                facts.add(
                    InsightFact(
                        id = "one_off_${e.id}",
                        kind = FactKind.ONE_OFF,
                        window = correctness.periodWindow,
                        values = mapOf(
                            "note" to e.note.ifBlank { e.subcategory },
                            "category" to e.category,
                            "amount" to round2(e.amount),
                            "date" to e.date,
                            "weekday" to FinanceEngine.weekdayName(e.date)
                        ),
                        evidence = listOf(e.id),
                        confidence = FactConfidence.HIGH
                    )
                )
            }
        }

        // 7. Period Spend Summary (separates everyday spend vs one-offs)
        val oneOffSpend = round2(periodExp.filter { it.id in oneOffIds }.sumOf { it.amount })
        val everydaySpend = round2((correctness.periodSpend - oneOffSpend).coerceAtLeast(0.0))
        facts.add(
            InsightFact(
                id = "period_spend",
                kind = FactKind.SPEND_SUMMARY,
                window = correctness.periodWindow,
                values = mapOf(
                    "periodType" to periodType,
                    "amount" to round2(correctness.periodSpend),
                    "income" to round2(correctness.periodIncome),
                    "kept" to round2(correctness.periodIncome - correctness.periodSpend),
                    "everydaySpend" to everydaySpend,
                    "oneOffSpend" to oneOffSpend,
                    "fixedSpend" to round2(periodExp.filter { CategoryEngine.isRentEntry(it) || it.categoryId in setOf("home_bills.rent", "home_bills.utilities", "home_bills.internet_mobile", "home_bills.household") || it.category == "Housing & Utilities" }.sumOf { it.amount }),
                    "discretionarySpend" to round2(periodExp.filter { it.id !in oneOffIds && !CategoryEngine.isRentEntry(it) && it.categoryId !in setOf("home_bills.rent", "home_bills.utilities", "home_bills.internet_mobile", "home_bills.household") && it.category != "Housing & Utilities" }.sumOf { it.amount }),
                    "baselineAmount" to correctness.baseline.comparableBaseline,
                    "deltaPct" to correctness.baseline.deltaPct,
                    "baselineValid" to correctness.baseline.baselineValid
                ),
                evidence = periodExp.map { it.id },
                confidence = if (correctness.baseline.baselineValid) FactConfidence.HIGH else FactConfidence.MEDIUM
            )
        )

        // 8. Month Spend Forecast (deterministic Kotlin formula, never adds card or unpaid rent to spend)
        facts.add(
            InsightFact(
                id = "month_forecast",
                kind = FactKind.FORECAST,
                window = "mtd:$mStartStr..$todayStr",
                values = mapOf(
                    "spentSoFar" to round2(correctness.forecast.spentSoFar),
                    "knownFixedStillToOccur" to round2(correctness.forecast.knownFixedStillToOccur),
                    "medianDailyVariable" to round2(correctness.forecast.medianDailyVariable),
                    "daysLeft" to correctness.forecast.daysLeft,
                    "expectedMonthSpend" to round2(correctness.forecast.expectedMonthSpend),
                    "cashStillToLeave" to round2(correctness.forecast.cashStillToLeave),
                    "runwayMonths" to correctness.forecast.runwayMonths
                ),
                evidence = curMonthExp.map { it.id },
                confidence = if (today.dayOfMonth >= 5) FactConfidence.HIGH else FactConfidence.MEDIUM
            )
        )

        // 9. Food Split (strictly scoped to active period window)
        val homeFoodEntries = periodExp.filter { CategoryEngine.isHomeFood(it) }
        val outsideFoodEntries = periodExp.filter { CategoryEngine.isEatingOut(it) }
        if (homeFoodEntries.isNotEmpty() || outsideFoodEntries.isNotEmpty()) {
            facts.add(
                InsightFact(
                    id = "food_split",
                    kind = FactKind.FOOD_SPLIT,
                    window = correctness.periodWindow,
                    values = mapOf(
                        "homeSpend" to round2(correctness.homeFoodSpend),
                        "homeCount" to correctness.homeFoodCount,
                        "outsideSpend" to round2(correctness.outsideFoodSpend),
                        "outsideCount" to correctness.outsideFoodCount
                    ),
                    evidence = (homeFoodEntries + outsideFoodEntries).map { it.id },
                    confidence = FactConfidence.HIGH
                )
            )
        }

        // 10. Habits (3+ occurrences across 2+ distinct ISO weeks; full confidence at 6+ weeks history)
        val habitWindowDays = if (historyDays >= 42L) 42L else 28L
        val habitStart = today.minusDays(habitWindowDays - 1).toString()
        val habitPool = allExpenses.filter {
            it.date in habitStart..todayStr &&
                it.note.isNotBlank() &&
                it.category !in NON_HABIT_CATEGORIES &&
                !it.subcategory.equals("Rent", ignoreCase = true)
        }
        val wf = WeekFields.ISO
        val trailing7Dates = (6L downTo 0L).map { today.minusDays(it) }
        val trailing7Labels = trailing7Dates.map { it.dayOfWeek.name.first().toString() }
        val habitCandidates = habitPool.groupBy { normalizeKey(it.note) }
            .values
            .mapNotNull { group ->
                val weeks = group.mapNotNull { e ->
                    try {
                        val d = LocalDate.parse(e.date)
                        "${d.get(wf.weekBasedYear())}-W${d.get(wf.weekOfWeekBasedYear())}"
                    } catch (ignored: Exception) { null }
                }.toSet()
                if (group.size < 3 || weeks.size < 2) return@mapNotNull null

                val total = round2(group.sumOf { it.amount })
                val avg = round2(total / group.size.toDouble())
                val monthlyEst = round2(total * (30.0 / habitWindowDays.toDouble()))
                val annualizedEst = round2(monthlyEst * 12.0)
                val dotDates = group.map { it.date }.toSet()
                val weekDots = trailing7Dates.map { it.toString() in dotDates }
                val label = group.first().note.trim().replaceFirstChar { it.uppercase() }
                Triple(label, total, InsightFact(
                    id = "habit_${slugify(label)}",
                    kind = FactKind.HABIT,
                    window = "${habitWindowDays}d:$habitStart..$todayStr",
                    values = mapOf(
                        "phrase" to label,
                        "count" to group.size,
                        "weekCount" to weeks.size,
                        "totalSpend" to total,
                        "avgAmount" to avg,
                        "monthlyRunRate" to monthlyEst,
                        "annualizedRunRate" to annualizedEst,
                        "weekDots" to weekDots,
                        "weekDotLabels" to trailing7Labels
                    ),
                    evidence = group.map { it.id },
                    confidence = if (historyDays >= 42L) FactConfidence.HIGH else FactConfidence.MEDIUM
                ))
            }
            .sortedByDescending { it.second }
            .take(5)
        for ((_, _, f) in habitCandidates) {
            facts.add(f)
        }

        // 11. Peak Weekday (exact DayOfWeek from Kotlin)
        val peak = correctness.peakWeekday
        if (peak != null && peak.totalSpend > 0.0 && periodType != "daily") {
            val wkWindowStart = if (periodType == "monthly") periodStart else today.minusDays(29)
            val peakEvidence = allExpenses.filter {
                it.date >= wkWindowStart.toString() && it.date <= todayStr &&
                    FinanceEngine.weekdayName(it.date) == peak.dayOfWeek
            }.map { it.id }
            val isWeekend = peak.dayOfWeek == "Saturday" || peak.dayOfWeek == "Sunday"
            facts.add(
                InsightFact(
                    id = "weekday_peak",
                    kind = FactKind.WEEKDAY_PEAK,
                    window = if (periodType == "monthly") correctness.periodWindow else "30d:$wkWindowStart..$todayStr",
                    values = mapOf(
                        "dayOfWeek" to peak.dayOfWeek,
                        "averageSpend" to round2(peak.averageSpend),
                        "totalSpend" to round2(peak.totalSpend),
                        "dayCount" to peak.dayCount,
                        "isWeekend" to isWeekend
                    ),
                    evidence = peakEvidence,
                    confidence = if (historyDays >= 21L) FactConfidence.HIGH else FactConfidence.MEDIUM
                )
            )
        }

        // 12. Data Confidence (gaps in last 14 days where spend == 0 and NOT confirmed_no_spend)
        if (historyDays >= 7L) {
            val spendDates = allExpenses.map { it.date }.toSet()
            val checkDays = kotlin.math.min(14, historyDays.toInt())
            var unloggedCount = 0
            for (i in 1..checkDays) {
                val iso = today.minusDays(i.toLong()).toString()
                if (iso !in spendDates && iso !in confirmedNoSpendDates) {
                    unloggedCount++
                }
            }
            if (unloggedCount >= 3) {
                facts.add(
                    InsightFact(
                        id = "data_confidence",
                        kind = FactKind.DATA_CONFIDENCE,
                        window = "${checkDays}d:${today.minusDays(checkDays.toLong())}..${today.minusDays(1)}",
                        values = mapOf(
                            "unloggedDays" to unloggedCount,
                            "checkedDays" to checkDays,
                            "comparisonHidden" to (!correctness.baseline.baselineValid)
                        ),
                        evidence = emptyList(),
                        confidence = FactConfidence.HIGH
                    )
                )
            }
        }

        // 13. Kitchen Cross-Space Facts (cleanly silent when Kitchen isn't mapped yet or lacks threshold data)
        if (kitchen != null && kitchen.profile.mappingCompleted) {
            addKitchenFactsIfEligible(facts, allExpenses, kitchen, today)
        }

        // Filter out user-dismissed facts/kinds cleanly before LLM sees them
        val visibleFacts = facts.filter { it.id !in dismissedFactIds && it.kind !in dismissedKinds }

        val hasUnpaidDues = correctness.unpaidRent > 0.5 || correctness.cardOutstanding > 0.5 || correctness.owedToUser > 0.5
        val hasActionableObligation = hasUnpaidDues || visibleFacts.any {
            it.kind == FactKind.OBLIGATION || it.kind == FactKind.MISSING_BILL ||
                (it.kind == FactKind.RECEIVABLE && ((it.values["daysOverdue"] as? Number)?.toInt() ?: 0) >= 14)
        }
        val isQuietDay = periodType == "daily" && correctness.periodSpend <= 0.0 && !hasActionableObligation

        return FactsBundle(
            periodType = periodType,
            periodWindow = correctness.periodWindow,
            asOfDate = todayStr,
            asOfWeekday = todayWeekday,
            facts = visibleFacts,
            personAliasToReal = aliasToReal,
            personRealToAlias = realToAlias,
            isQuietDay = isQuietDay
        )
    }

    private fun addKitchenFactsIfEligible(
        facts: MutableList<InsightFact>,
        allExpenses: List<Entry>,
        kitchen: KitchenStateBlob,
        today: LocalDate
    ) {
        val todayStr = today.toString()
        val last30Start = today.minusDays(29).toString()
        val recentMeals = kitchen.mealLogs.filter { it.date in last30Start..todayStr && it.proteinG > 0 }
        val homeMeals = recentMeals.filter { !it.ateOutside }
        val outsideMeals = recentMeals.filter { it.ateOutside }

        // A) Protein price: Rs per 10g protein home vs outside (ONLY when 5+ items on each side)
        if (homeMeals.size >= 5 && outsideMeals.size >= 5) {
            val homeFoodSpend = allExpenses.filter { it.date in last30Start..todayStr && CategoryEngine.isHomeFood(it) }
            val outFoodSpend = allExpenses.filter { it.date in last30Start..todayStr && CategoryEngine.isEatingOut(it) }
            val homeProtTotal = homeMeals.sumOf { it.proteinG }
            val outProtTotal = outsideMeals.sumOf { it.proteinG }
            val homeRs = homeFoodSpend.sumOf { it.amount }
            val outRs = outFoodSpend.sumOf { it.amount }
            if (homeFoodSpend.size >= 5 && outFoodSpend.size >= 5 && homeProtTotal > 0 && outProtTotal > 0 && homeRs > 0 && outRs > 0) {
                val homeRsPer10g = round2((homeRs / homeProtTotal.toDouble()) * 10.0)
                val outRsPer10g = round2((outRs / outProtTotal.toDouble()) * 10.0)
                facts.add(
                    InsightFact(
                        id = "protein_price",
                        kind = FactKind.PROTEIN_PRICE,
                        window = "30d:$last30Start..$todayStr",
                        values = mapOf(
                            "homeRsPer10g" to homeRsPer10g,
                            "outsideRsPer10g" to outRsPer10g,
                            "homeMealsCount" to homeMeals.size,
                            "outsideMealsCount" to outsideMeals.size,
                            "isRangeEstimate" to true
                        ),
                        evidence = (homeFoodSpend + outFoodSpend).map { it.id },
                        confidence = FactConfidence.MEDIUM
                    )
                )
            }
        }

        // B) Empty-dabba effect: outside food on days with no ready protein vs days with it (ONLY when 4+ weeks of data)
        val earliestMeal = kitchen.mealLogs.minOfOrNull { it.date }?.let {
            try { LocalDate.parse(it) } catch (ignored: Exception) { null }
        }
        val kitchenDays = if (earliestMeal != null) ChronoUnit.DAYS.between(earliestMeal, today) else 0L
        if (kitchenDays >= 28L) {
            val readyProteinNow = kitchen.items.any { it.fillLevel != "EMPTY" && isProteinItem(it.name, it.category) }
            val homeCookedDates = kitchen.mealLogs.filter { !it.ateOutside && it.proteinG >= 20 }.map { it.date }.toSet()
            val outByDate = allExpenses.filter { it.date in last30Start..todayStr && CategoryEngine.isEatingOut(it) }
                .groupBy { it.date }
                .mapValues { (_, l) -> l.sumOf { it.amount } }
            var withHomeSum = 0.0; var withHomeDays = 0
            var noHomeSum = 0.0; var noHomeDays = 0
            for (i in 0..27) {
                val iso = today.minusDays(i.toLong()).toString()
                val outAmt = outByDate[iso] ?: 0.0
                if (iso in homeCookedDates) { withHomeSum += outAmt; withHomeDays++ }
                else { noHomeSum += outAmt; noHomeDays++ }
            }
            if (withHomeDays >= 5 && noHomeDays >= 5) {
                facts.add(
                    InsightFact(
                        id = "empty_dabba_effect",
                        kind = FactKind.EMPTY_DABBA_EFFECT,
                        window = "28d:${today.minusDays(27)}..$todayStr",
                        values = mapOf(
                            "outsideAvgWithHomeProtein" to round2(withHomeSum / withHomeDays),
                            "outsideAvgWithoutHomeProtein" to round2(noHomeSum / noHomeDays),
                            "readyProteinInPantryNow" to readyProteinNow
                        ),
                        evidence = allExpenses.filter { it.date in last30Start..todayStr && CategoryEngine.isEatingOut(it) }.map { it.id },
                        confidence = FactConfidence.MEDIUM
                    )
                )
            }
        }

        // C) Buy vs Eat: protein bought vs protein meals logged in last 14 days (ONLY when both logs exist)
        val last14Start = today.minusDays(13).toString()
        val proteinBuys = allExpenses.filter {
            it.date in last14Start..todayStr &&
                CategoryEngine.isHomeFood(it) &&
                isProteinItem(it.note, it.subcategory)
        }
        val homeProteinMeals14 = kitchen.mealLogs.filter {
            it.date in last14Start..todayStr && !it.ateOutside && it.proteinG >= 15
        }
        if (proteinBuys.isNotEmpty() && homeProteinMeals14.isNotEmpty()) {
            facts.add(
                InsightFact(
                    id = "buy_vs_eat",
                    kind = FactKind.BUY_VS_EAT,
                    window = "14d:$last14Start..$todayStr",
                    values = mapOf(
                        "proteinGrocerySpend" to round2(proteinBuys.sumOf { it.amount }),
                        "proteinGroceryBuys" to proteinBuys.size,
                        "homeProteinMealsLogged" to homeProteinMeals14.size,
                        "homeProteinGramsLogged" to homeProteinMeals14.sumOf { it.proteinG }
                    ),
                    evidence = proteinBuys.map { it.id },
                    confidence = FactConfidence.MEDIUM
                )
            )
        }
    }

    /**
     * Resolves placeholders like `{rent_unpaid.amount}` or `{receivable_p1.personAlias}` cleanly from a FactsBundle,
     * restoring aliased person names (P1 -> Abhishek) locally for UI display.
     */
    fun renderPlaceholders(template: String, bundle: FactsBundle, masked: Boolean = false): String {
        val factMap = bundle.facts.associateBy { it.id }
        val regex = Regex("\\{([a-zA-Z0-9_]+)\\.([a-zA-Z0-9_]+)\\}")
        return regex.replace(template) { m ->
            val fid = m.groupValues[1]
            val field = m.groupValues[2]
            val fact = factMap[fid] ?: return@replace m.value
            val rawVal = fact.values[field] ?: return@replace m.value
            formatFactValue(field, rawVal, bundle, masked)
        }
    }

    private fun formatFactValue(field: String, rawVal: Any, bundle: FactsBundle, masked: Boolean): String {
        if (field == "personAlias" && rawVal is String) {
            return bundle.personAliasToReal[rawVal] ?: rawVal
        }
        if (rawVal is List<*>) {
            return rawVal.joinToString(", ") { it.toString() }
        }
        if (rawVal is Number) {
            val isMoneyField = field.contains("amount", ignoreCase = true) ||
                field.contains("spend", ignoreCase = true) ||
                field.contains("cash", ignoreCase = true) ||
                field.contains("bank", ignoreCase = true) ||
                field.contains("rent", ignoreCase = true) ||
                field.contains("card", ignoreCase = true) ||
                field.contains("owed", ignoreCase = true) ||
                field.contains("income", ignoreCase = true) ||
                field.contains("kept", ignoreCase = true) ||
                field.contains("rs", ignoreCase = true) ||
                field.contains("rate", ignoreCase = true) ||
                field.contains("leave", ignoreCase = true) ||
                field.contains("variable", ignoreCase = true) ||
                field.contains("fixed", ignoreCase = true)
            return if (isMoneyField) {
                fmtRs(rawVal.toDouble(), masked)
            } else if (field.contains("pct", ignoreCase = true)) {
                val n = rawVal.toInt()
                if (n >= 0) "+$n%" else "$n%"
            } else {
                val d = rawVal.toDouble()
                if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
            }
        }
        return rawVal.toString()
    }

    private fun isProteinItem(name: String, categoryOrSub: String): Boolean {
        if (categoryOrSub.contains("Meat", ignoreCase = true) || categoryOrSub.contains("Protein", ignoreCase = true)) return true
        val lower = name.lowercase(Locale.US)
        return PROTEIN_KEYWORDS.any { lower.contains(it) }
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    private fun slugify(raw: String): String =
        raw.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifBlank { "item" }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
