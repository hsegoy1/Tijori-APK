package com.tijori.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.round

data class RecurringBill(
    val id: String = "",
    val name: String = "",
    val amountRs: Double = 0.0,
    val dueDay: Int = 1, // 1..28 day of month
    val category: String = "Home and bills",
    val active: Boolean = true
)

data class UpcomingBillItem(
    val bill: RecurringBill,
    val nextDueDate: String,
    val daysAway: Long
)

data class CashflowForecast(
    val bankBalance: Double,
    val fixedBillsTotal: Double,
    val ccDue: Double,
    val rentDue: Double,
    val groceryReserve: Double,
    val totalCommitted: Double,
    val safeToSpend30d: Double,
    val safeToSpendDaily: Double,
    val upcomingBills: List<UpcomingBillItem>
)

/**
 * Pure-JVM Recurring Bills & 30-Day Cashflow Forecast Engine.
 */
object RecurringBillsEngine {
    fun defaultBills(): List<RecurringBill> = listOf(
        RecurringBill(id = "rb_internet", name = "Internet / WiFi", amountRs = 1500.0, dueDay = 5, category = "Home and bills"),
        RecurringBill(id = "rb_nea", name = "Electricity (NEA)", amountRs = 1000.0, dueDay = 15, category = "Home and bills"),
        RecurringBill(id = "rb_mobile", name = "Mobile / Data", amountRs = 500.0, dueDay = 1, category = "Home and bills")
    )

    fun computeForecast(
        bankBalance: Double,
        ccDue: Double,
        rentDue: Double,
        groceryReserve: Double,
        bills: List<RecurringBill>,
        asOfDate: String = todayIso(),
        windowDays: Int = 30
    ): CashflowForecast {
        val today = runCatching { LocalDate.parse(asOfDate) }.getOrElse { LocalDate.now() }
        val upcoming = mutableListOf<UpcomingBillItem>()

        for (b in bills.filter { it.active && it.amountRs > 0.0 }) {
            val safeDay = b.dueDay.coerceIn(1, 28)
            val thisMonthDue = today.withDayOfMonth(safeDay.coerceAtMost(today.lengthOfMonth()))
            val nextDue = if (thisMonthDue.isBefore(today)) {
                val nm = today.plusMonths(1)
                nm.withDayOfMonth(safeDay.coerceAtMost(nm.lengthOfMonth()))
            } else {
                thisMonthDue
            }
            val daysAway = ChronoUnit.DAYS.between(today, nextDue)
            if (daysAway <= windowDays) {
                upcoming.add(UpcomingBillItem(b, nextDue.toString(), daysAway))
            }
        }

        val sorted = upcoming.sortedBy { it.daysAway }
        val billsTotal = round(sorted.sumOf { it.bill.amountRs })
        val cc = round(ccDue.coerceAtLeast(0.0))
        val rent = round(rentDue.coerceAtLeast(0.0))
        val groc = round(groceryReserve.coerceAtLeast(0.0))
        val committed = round(billsTotal + cc + rent + groc)
        val safeTotal = round(bankBalance - committed)
        val safeDaily = round((safeTotal / windowDays.coerceAtLeast(1)).coerceAtLeast(0.0))

        return CashflowForecast(
            bankBalance = round(bankBalance),
            fixedBillsTotal = billsTotal,
            ccDue = cc,
            rentDue = rent,
            groceryReserve = groc,
            totalCommitted = committed,
            safeToSpend30d = safeTotal,
            safeToSpendDaily = safeDaily,
            upcomingBills = sorted
        )
    }
}
