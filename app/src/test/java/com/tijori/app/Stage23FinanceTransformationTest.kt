package com.tijori.app

import com.tijori.app.data.AiClient
import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.CaAnalystEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.FactsEngine
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.FirestoreRestClient
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.RecurringBill
import com.tijori.app.data.RentLedger
import com.tijori.app.data.StatementParser
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage23FinanceTransformationTest {

    // ─── 1. Monthly Tally, Sanima Parser, Self-Transfers, Fee-Inclusive & Interest/TDS ───

    @Test
    fun defaultMonthlyWindowReturnsPreviousCompleteCalendarMonth() {
        val (s1, e1) = TallyEngine.defaultMonthlyWindow(LocalDate.of(2027, 1, 1))
        assertEquals("2026-12-01", s1)
        assertEquals("2026-12-31", e1)

        val (s2, e2) = TallyEngine.defaultMonthlyWindow(LocalDate.of(2026, 3, 15))
        assertEquals("2026-02-01", s2)
        assertEquals("2026-02-28", e2)
    }

    @Test
    fun sanimaPdfParsesBothInlineAndBalanceDeltaRows() {
        val sanimaText = """
            SANIMA BANK LIMITED
            Account Statement
            Opening Balance: 10,000.00
            2026-12-01 2026-12-01 connectIPS transfer to Laxmi 2,010.00 - 7,990.00
            2026-12-15 2026-12-15 Interest Paid - 50.00 8,040.00
            2026-12-15 2026-12-15 TDS on Interest 2.50 - 8,037.50
            Closing Balance: 8,037.50
        """.trimIndent()
        val parsed = StatementParser.parseBankPdfText(sanimaText, "sanima_dec.pdf")
        assertEquals("Sanima Bank", parsed.sourceName)
        assertEquals(3, parsed.rows.size)
        assertEquals(2010.0, parsed.rows[0].debit, 0.01)
        assertEquals(50.0, parsed.rows[1].credit, 0.01)
        assertEquals(2.50, parsed.rows[2].debit, 0.01)
        assertEquals(8037.50, parsed.closingBalance ?: 0.0, 0.01)
    }

    @Test
    fun selfTransfersAutoCancelAcrossSanimaAndLaxmiWithFeeAndTwoDayLag() {
        val sanima = ParsedStatement(
            sourceName = "Sanima Bank",
            fileName = "sanima.pdf",
            rows = listOf(
                StatementRow("s1", "Sanima Bank", "2026-12-10", description = "connectIPS IBFT to Laxmi own account", debit = 5010.0)
            )
        )
        val laxmi = ParsedStatement(
            sourceName = "Laxmi Sunrise",
            fileName = "laxmi.pdf",
            rows = listOf(
                StatementRow("l1", "Laxmi Sunrise", "2026-12-12", description = "connectIPS credit from Sanima", credit = 5000.0)
            )
        )
        val res = TallyEngine.reconcileMonthly(
            statements = listOf(sanima, laxmi),
            tijoriEntries = emptyList(),
            windowStart = "2026-12-01",
            windowEnd = "2026-12-31"
        )
        assertEquals(1, res.selfTransfersCancelled.size)
        assertTrue(res.selfTransfersCancelled.first().reason.contains("fee"))
        assertTrue(res.missingInTijori.isEmpty())
    }

    @Test
    fun exactMatchUsesThreeDaysFeeInclusiveAutoMatchesAndInterestTdsGrouped() {
        val stmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb_dec.pdf",
            rows = listOf(
                StatementRow("r_3d", "NMB Bank", "2026-12-10", description = "QR Cafe", debit = 350.0),
                StatementRow("r_4d", "NMB Bank", "2026-12-10", description = "QR Books", debit = 700.0),
                StatementRow("r_fee_inc", "NMB Bank", "2026-12-14", description = "Fonepay IBFT transfer", debit = 1010.0),
                StatementRow("r_int", "NMB Bank", "2026-12-31", description = "Saving Int. Paid", credit = 45.0),
                StatementRow("r_tds", "NMB Bank", "2026-12-31", description = "TDS Deducted", debit = 2.25, isBankFee = true)
            )
        )
        val entries = listOf(
            Entry(id = "e_3d", date = "2026-12-13", type = "expense", amount = 350.0, account = "Bank", note = "Cafe"),
            Entry(id = "e_4d", date = "2026-12-14", type = "expense", amount = 700.0, account = "Bank", note = "Books"),
            Entry(id = "e_ibft", date = "2026-12-14", type = "expense", amount = 1000.0, account = "Bank", note = "Transfer")
        )
        val res = TallyEngine.reconcileMonthly(
            statements = listOf(stmt),
            tijoriEntries = entries,
            windowStart = "2026-12-01",
            windowEnd = "2026-12-31",
            partialMode = true
        )
        assertTrue(res.matched.any { it.statementRow.id == "r_3d" })
        assertTrue(res.matched.any { it.statementRow.id == "r_fee_inc" && it.matchReason.startsWith("Exact + fee") })
        assertEquals(listOf("r_4d"), res.missingInTijori.map { it.id })
        assertEquals(setOf("r_int", "r_tds"), res.interestAndTdsRows.map { it.id }.toSet())
        assertTrue(res.unloggedBankFees.isEmpty())
    }

    @Test
    fun sameDaySubsetSumMarksIsSameDayExactTrue() {
        val stmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb.pdf",
            rows = listOf(StatementRow("sum1", "NMB Bank", "2026-12-15", description = "QR Mart", debit = 300.0))
        )
        val entries = listOf(
            Entry(id = "a", date = "2026-12-15", type = "expense", amount = 120.0, account = "Bank", note = "Milk"),
            Entry(id = "b", date = "2026-12-15", type = "expense", amount = 180.0, account = "Bank", note = "Bread")
        )
        val res = TallyEngine.reconcileMonthly(listOf(stmt), entries, windowStart = "2026-12-01", windowEnd = "2026-12-31")
        assertEquals(1, res.subsetSuggestions.size)
        assertTrue(res.subsetSuggestions.first().isSameDayExact)
    }

    // ─── 2. Plain-English Insights Jargon Ban & 5 Deterministic Human KPIs ───

    @Test
    fun plainEnglishInsightsBansCaJargonAndCapsFindingsAtThree() {
        val promptLower = CaAnalystEngine.SYSTEM_PROMPT.lowercase()
        val bannedPhrases = listOf(
            "liquidity management", "cashflow retention", "idle-cash opportunity cost",
            "credit card float discipline", "receivable ageing", "discretionary burn",
            "category concentration", "verified 3+ repeats", "ca watchlist", "ca analysis"
        )
        // Ensure SYSTEM_PROMPT instructs banning jargon and never names CA Watchlist / CA Analysis as output sections
        assertTrue(promptLower.contains("plain"))
        assertFalse(promptLower.contains("you are a personal chartered accountant"))
        assertFalse(promptLower.contains("ca watchlist"))
        assertFalse(promptLower.contains("ca analysis"))

        val today = LocalDate.of(2026, 12, 20)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 50000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-10", type = "expense", amount = 3000.0, account = "Credit Card", note = "Groceries")
        )
        val bundle = FactsEngine.buildFacts("monthly", entries, null, today = today)
        val fallback = CaAnalystEngine.buildOfflineCaFallback(bundle, unmatchedSmsCount = 1)
        val allText = (fallback.headline + " " + fallback.executiveBrief + " " +
            fallback.findings.joinToString(" ") { "${it.kind} ${it.title} ${it.analysis} ${it.actionNote}" }).lowercase()
        for (phrase in bannedPhrases) {
            assertFalse("Fallback leaked banned jargon: $phrase", allText.contains(phrase))
        }

        val jsonFourFindings = """
            {
              "headline": "Checking your month",
              "executiveBrief": "You are spending less than you earn.",
              "findings": [
                {"kind":"PRIORITY","title":"One","analysis":"a","actionNote":"b","action":"NONE","evidenceIds":[]},
                {"kind":"EFFICIENCY","title":"Two","analysis":"a","actionNote":"b","action":"NONE","evidenceIds":[]},
                {"kind":"WIN","title":"Three","analysis":"a","actionNote":"b","action":"NONE","evidenceIds":[]},
                {"kind":"RISK","title":"Four","analysis":"a","actionNote":"b","action":"NONE","evidenceIds":[]}
              ]
            }
        """.trimIndent()
        val parsed = CaAnalystEngine.parseResponse(jsonFourFindings, bundle, "gemini-4-hydrogen", 0)!!
        assertEquals(3, parsed.findings.size)
        assertEquals(listOf("HEADS UP", "LEAK", "WIN"), parsed.findings.map { it.kind })
    }

    @Test
    fun humanKpisComputeAllFiveMetricsSafelyIncludingLastDayOfMonth() {
        val lastDay = LocalDate.of(2026, 12, 31)
        val billable = NepaliCalendar.billableAbs(lastDay)
        val rent = RentLedger(monthlyRent = 10000.0, startKey = billable)
        val bills = listOf(RecurringBill(id = "net", name = "WorldLink", amountRs = 1500.0, dueDay = 31))
        val entries = listOf(
            Entry(id = "inc", date = "2026-12-01", type = "income", amount = 60000.0, account = "Bank", note = "Salary"),
            Entry(id = "fix", date = "2026-12-05", type = "expense", amount = 10000.0, account = "Bank", category = "Home and bills", categoryId = "home_bills.rent", note = "Rent"),
            Entry(id = "oneoff", date = "2026-12-10", type = "expense", amount = 8000.0, account = "Bank", category = "Shopping", note = "Winter jacket"),
            Entry(id = "groc", date = "2026-12-12", type = "expense", amount = 2000.0, account = "Bank", category = "Home food", categoryId = "home_food.veg_fruit", note = "Vegetables"),
            Entry(id = "eat1", date = "2026-12-14", type = "expense", amount = 250.0, account = "Bank", category = "Eating out", categoryId = "eating_out.tea_coffee", note = "Chiya"),
            Entry(id = "eat2", date = "2026-12-15", type = "expense", amount = 250.0, account = "Bank", category = "Eating out", categoryId = "eating_out.tea_coffee", note = "Chiya"),
            Entry(id = "eat3", date = "2026-12-16", type = "expense", amount = 250.0, account = "Bank", category = "Eating out", categoryId = "eating_out.tea_coffee", note = "Chiya"),
            Entry(id = "fee", date = "2026-12-18", type = "expense", amount = 15.0, account = "Bank", category = "Admin and learning", categoryId = "admin_learning.fees_docs", note = "Bank transfer fee"),
            Entry(id = "prev", date = "2026-11-05", type = "expense", amount = 2500.0, account = "Bank", category = "Eating out", note = "Lunch")
        )
        val kpis = FinanceEngine.computeHumanKpis(entries, rent, bills, monthlySavingsGoal = 5000.0, today = lastDay)
        assertEquals(1, kpis.daysLeftInMonth)
        assertTrue(kpis.safeSpendPerDay.isFinite())
        assertEquals(1500.0, kpis.upcomingBillsThisMonth, 0.01)
        assertEquals(10000.0, kpis.fixedSpend, 0.01)
        assertEquals(8000.0, kpis.oneOffSpend, 0.01)
        assertEquals(2765.0, kpis.everydaySpend, 0.01)
        assertEquals(65, kpis.savingsRatePct)
        assertEquals(750.0, kpis.eatingOutSpend, 0.01)
        assertEquals(2000.0, kpis.groceriesSpend, 0.01)
        assertEquals(3, kpis.topDrains.size)
        assertEquals(15.0, kpis.feeTotalRs, 0.01)
        assertEquals(1, kpis.feeCount)
        assertEquals(750.0, kpis.smallRepeatTotalRs, 0.01)
        assertEquals(3, kpis.smallRepeatCount)
    }

    // ─── 3. Local Security, Privacy Mode Masking & HTTP Write Checks ───

    @Test
    fun noHardcodedApiKeysExistOnAiClient() {
        val fieldNames = AiClient::class.java.declaredFields.map { it.name }
        assertFalse(fieldNames.contains("DEFAULT_GEMINI_KEY"))
        assertFalse(fieldNames.contains("DEFAULT_OPENROUTER_KEY"))
    }

    @Test
    fun moneyWidgetFullyMasksFiguresWhenHiddenAndShowsRentAndCardTogether() {
        val today = LocalDate.of(2026, 12, 20)
        val billable = NepaliCalendar.billableAbs(today)
        val rent = RentLedger(monthlyRent = 12000.0, startKey = billable)
        val entries = listOf(
            Entry(id = "inc", date = "2026-12-01", type = "income", amount = 41500.0, account = "Bank", note = "Salary"),
            Entry(id = "cc", date = "2026-12-10", type = "expense", amount = 4500.0, account = "Credit Card", note = "Shoes")
        )

        val hiddenState = FinanceEngine.mapMoneyWidgetState(entries, rent, hidden = true, today = today)
        assertFalse(hiddenState.yoursAfterDuesText.contains("25"))
        assertFalse(hiddenState.rentText.contains("12"))
        assertFalse(hiddenState.cardText.contains("4,500"))
        assertEquals("Show", hiddenState.privacyButtonLabel)

        val shownState = FinanceEngine.mapMoneyWidgetState(entries, rent, hidden = false, today = today)
        assertTrue(shownState.yoursAfterDuesText.contains("25,000"))
        assertTrue(shownState.rentText.contains("Rent") && shownState.rentText.contains("12,000"))
        assertTrue(shownState.cardText.contains("Card") && shownState.cardText.contains("4,500"))
        assertEquals("Hide", shownState.privacyButtonLabel)
    }

    @Test
    fun firestoreEnsureWriteSuccessThrowsOnNon2xx() {
        FirestoreRestClient.ensureWriteSuccess("test", 200, "{}")
        FirestoreRestClient.ensureWriteSuccess("test", 204, "")
        assertThrows(RuntimeException::class.java) {
            FirestoreRestClient.ensureWriteSuccess("test", 403, "PERMISSION_DENIED")
        }
        assertThrows(RuntimeException::class.java) {
            FirestoreRestClient.ensureWriteSuccess("test", 500, "INTERNAL")
        }
    }

    // ─── 4. Router Hardening, No Paid Neon & Persistent Cooldowns ───

    @Test
    fun routerExcludesNeonUsesFlashLiteFastChainAndPersistsCooldowns() {
        AiModelRouter.resetBalancerForTest()
        assertTrue(AiModelRouter.FAST_ENTRY_CHAIN.first().second == "gemini-3.5-flash-lite")
        assertTrue(AiModelRouter.DEEP_ANALYSIS_CHAIN.first().second == "gemini-4-hydrogen")
        val allModels = (AiModelRouter.FAST_ENTRY_CHAIN + AiModelRouter.FAST_VISION_CHAIN + AiModelRouter.DEEP_ANALYSIS_CHAIN)
            .map { it.second }
        assertTrue(allModels.none { it.contains("neon", ignoreCase = true) })

        val now = 1_750_000_000_000L
        AiModelRouter.recordServerRateLimit(0, "gemini-4-hydrogen", 429, now, "2026-12-30")
        AiModelRouter.recordLastWorking(false, "gemini", "AIzaKey2", "gemini-helium")
        val json = AiModelRouter.exportPersistentStateJson(now)

        AiModelRouter.resetBalancerForTest()
        AiModelRouter.importPersistentStateJson(json, now)
        val plan = AiModelRouter.buildHeavyPlan(listOf("AIzaKey1", "AIzaKey2"), "", now + 500L, "2026-12-30")
        assertEquals("gemini-helium", plan.first().model)
        assertEquals(1, plan.first().keyIndex)
        val cooledIdx = plan.indexOfFirst { it.keyIndex == 0 && it.model == "gemini-4-hydrogen" }
        assertTrue(cooledIdx > 0)
    }
}
