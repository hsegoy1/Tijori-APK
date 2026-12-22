package com.tijori.app

import com.tijori.app.data.AccountWatermark
import com.tijori.app.data.AtmCashEngine
import com.tijori.app.data.CaAnalystEngine
import com.tijori.app.data.CaReportDoc
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.MerchantAlias
import com.tijori.app.data.MerchantAliasEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.ParsedSmsAlert
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.RentLedger
import com.tijori.app.data.StatementParser
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage10V24FeaturesTest {

    @Test
    fun exactBsCalendarTableMatchesRealDatesAcrossYears() {
        val d1 = NepaliCalendar.getNepaliDate(LocalDate.of(2026, 12, 16))
        assertEquals(2083, d1.year)
        assertEquals("Poush", d1.monthName)
        assertEquals(1, d1.day)

        val d2 = NepaliCalendar.getNepaliDate(LocalDate.of(2026, 12, 17))
        assertEquals(2, d2.day)

        val d3 = NepaliCalendar.getNepaliDate(LocalDate.of(2026, 12, 22))
        assertEquals(2083, d3.year)
        assertEquals("Poush", d3.monthName)
        assertEquals(7, d3.day)
    }

    @Test
    fun atmCashEnvelopeDetectsStandaloneCashIgnoresCashbackAndKeepsBankClean() {
        assertTrue(AtmCashEngine.isStandaloneCashDescription("chiya samosa cash"))
        assertTrue(AtmCashEngine.isStandaloneCashDescription("Cash tempo"))
        assertFalse(AtmCashEngine.isStandaloneCashDescription("Khalti cashback received"))
        assertFalse(AtmCashEngine.isStandaloneCashDescription("Roasted cashew 250g"))
        assertTrue(AtmCashEngine.isAtmWithdrawalDescription("ATM withdrawal"))
        assertTrue(AtmCashEngine.isAtmWithdrawalDescription("ATM"))
        assertEquals("chiya samosa", AtmCashEngine.stripCashWordForClassification("chiya samosa cash"))

        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 50000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-10", type = AtmCashEngine.TYPE_ATM_WITHDRAWAL, amount = 5000.0, account = "Bank", note = "ATM withdrawal"),
            Entry(id = "3", date = "2026-12-11", type = "expense", amount = 180.0, account = AtmCashEngine.ACCOUNT_ATM_CASH, category = "Eating out", subcategory = "Khaja", note = "Momo cash"),
            Entry(id = "4", date = "2026-12-12", type = "expense", amount = 220.0, account = AtmCashEngine.ACCOUNT_ATM_CASH, category = "Home food", subcategory = "Vegetables and fruit", note = "Tarkari cash")
        )
        val summary = FinanceEngine.computeSummary(entries, null, LocalDate.of(2026, 12, 20))
        // Bank deducted ONCE (50,000 - 5,000 = 45,000); Spend counts ONLY actual cash purchases (180 + 220 = 400)!
        assertEquals(45000.0, summary.bank, 0.01)
        assertEquals(400.0, summary.monthSpend, 0.01)

        val env = AtmCashEngine.computeEnvelopeStatus(entries)
        assertTrue(env.hasActiveEnvelope)
        assertEquals(4600.0, env.remainingCash, 0.01)
    }

    @Test
    fun merchantAliasDirectoryDecodesBuiltinsAndLearnedAliases() {
        assertEquals("Samikshya Khaja Ghar", MerchantAliasEngine.decodeDescription("QR · Samikshy"))
        assertEquals("Odan Sekuwa", MerchantAliasEngine.decodeDescription("FBS:D:FPQR:1485911635:9848032374: GLBBNPKA:ODAN SEK"))

        val learned = MerchantAliasEngine.buildLearnedAlias("162546310/ESEWA_LOAD/9851128649", "Dinesh Khaja", "9851128649")!!
        val map = mapOf(learned.rawKey to learned)
        assertEquals("Dinesh Khaja", MerchantAliasEngine.decodeDescription("162546310/ESEWA_LOAD/9851128649", "9851128649", map))
    }

    @Test
    fun nabilCcPdfParserUsesTransactionDateAndReconcilesPurchasesPaymentsAndFees() {
        val sampleCc = """
            Statement of Credit Card - 451132******0891
            YOUR BILL SUMMARY
            Statement Date Nov 25, 2026
            Credit Limit NPR 80,000.00
            Total Outstanding Balance NPR 9,755.00
            Total Minimum Payment NPR 1,951.00
            Credit Limit Payment Due Date Dec 10, 2026
            PREVIOUS BALANCE + PURCHASES & ADVANCES - PAYMENTS & CREDITS + INTEREST CHARGES + FEES & CHARGES = TOTAL OUTSTANDINGS
            5,187.00 9,755.00 5,187.00 0.00 0.00 9,755.00
            Oct 27, 2026 Oct 27, 2026 Card number: 451132******0891, Payment Credit ACT_0024247174 NPR 5,187.00 5,187.00
            Oct 26, 2026 Oct 29, 2026 Card number: 451132******0891, Purchase, BBSM KALANKI, 75002808 ACT_0024247174 NPR 1,485.00 1,485.00
            Nov 1, 2026 Nov 1, 2026 Card number: 451132******0891, Purchase, DARAZ KAYMU PVT LTD (daraz.com.np), 60106574 ACT_0024247174 NPR 8,270.00 8,270.00
        """.trimIndent()

        val cc = StatementParser.parseBankPdfText(sampleCc, "nabil_cc_nov.pdf")
        assertTrue(cc.isCreditCardStatement)
        assertEquals("2026-11-25", cc.ccStatementDate)
        assertEquals("2026-12-10", cc.ccDueDate)
        assertEquals(9755.0, cc.ccTotalOutstanding, 0.01)
        assertEquals(1951.0, cc.ccMinimumPayment, 0.01)
        assertEquals(3, cc.rows.size)
        // Must use TRANSACTION DATE (Oct 26), NOT Posted Date (Oct 29)!
        assertEquals("2026-10-26", cc.rows[1].date)
        assertEquals(1485.0, cc.rows[1].debit, 0.01)

        val entries = listOf(
            Entry(id = "p1", date = "2026-10-27", type = "cc_payment", amount = 5187.0, account = "Bank", note = "Paid CC"),
            Entry(id = "e1", date = "2026-10-26", type = "expense", amount = 1485.0, account = "Credit Card", note = "Bhatbhateni")
        )
        val summary = TallyEngine.reconcileCreditCardStatement(cc, entries)
        assertEquals(2, summary.matchedCount)
        assertEquals(1, summary.missingCardSwipes.size)
        assertEquals(8270.0, summary.missingCardSwipes.first().amount, 0.01)
        assertTrue(summary.missingPayments.isEmpty())
    }

    @Test
    fun tallyFixesNmb9vs10DigitFpqrPairsFeeCashbackAndPinpointsFirstDriftAndWatermarks() {
        val sms = ParsedSmsAlert(
            id = "sms1", sender = "NMB_ALERT", date = "2026-12-19", timeLabel = "2:31 PM",
            amount = 850.0, direction = "DEBIT", account = "Bank", merchant = "Fonepay QR",
            referenceId = "148591163" // 9 digits in NMB SMS!
        )
        val nmbStmt = ParsedStatement(
            sourceName = "NMB Bank",
            fileName = "nmb.pdf",
            openingBalance = 590000.0,
            closingBalance = 589150.0,
            rows = listOf(
                StatementRow(
                    id = "r1", sourceName = "NMB Bank", date = "2026-12-19",
                    description = "QR · ODAN SEK", debit = 850.0, balance = 589150.0,
                    referenceId = "1485911635" // 10 digits in NMB PDF!
                )
            )
        )
        val khaltiStmt = ParsedStatement(
            sourceName = "Khalti",
            fileName = "khalti.xlsx",
            openingBalance = 0.22,
            closingBalance = 0.22,
            rows = listOf(
                StatementRow("k1", "Khalti", "2026-12-18", "10:00 PM", "Fee of amount Rs 10.0", debit = 10.0, isBankFee = true),
                StatementRow("k2", "Khalti", "2026-12-18", "10:00 PM", "Cashback of Rs 10.0", credit = 10.0, isCashbackOrRefund = true)
            )
        )
        val watermarks = mapOf("NMB Bank" to AccountWatermark("NMB Bank", "2026-12-14", 590000.0))

        val session = TallyEngine.reconcileWeekly(
            statements = listOf(nmbStmt, khaltiStmt),
            tijoriEntries = emptyList(),
            smsAlerts = listOf(sms),
            watermarks = watermarks,
            windowStart = "2026-12-15",
            windowEnd = "2026-12-21",
            partialMode = false
        )

        // Khalti Rs 10 Fee + Rs 10 Cashback net-zero pair cancelled automatically!
        assertEquals(1, session.refundCashbackPaired.size)
        // NMB 9-digit SMS ref matched 10-digit PDF ref -> stitched "2:31 PM" & decoded "Odan Sekuwa"!
        assertEquals(1, session.missingInTijori.size)
        assertEquals("2:31 PM", session.missingInTijori.first().timeLabel)
        assertEquals("Odan Sekuwa", session.missingInTijori.first().description)
        // Continuity watermark verified continuous!
        assertEquals("CONTINUOUS", session.watermarkChecks.first { it.sourceName == "NMB Bank" }.status)
        // First-drift breakpoint pinpointed to exact date!
        assertEquals("2026-12-19", session.firstDriftDate)
    }

    @Test
    fun allTimeLedgerSearchAndUpcoming14DayRadarWorkAccurately() {
        val today = LocalDate.of(2026, 12, 22)
        val entries = listOf(
            Entry(id = "1", date = "2026-03-10", type = "expense", amount = 1800.0, account = "Bank", category = "Transport", subcategory = "Scooter service", note = "Scooter servicing & mobil"),
            Entry(id = "2", date = "2026-09-14", type = "expense", amount = 2400.0, account = "Bank", category = "Transport", subcategory = "Scooter service", note = "Scooter servicing brake pad"),
            Entry(id = "3", date = "2026-12-10", type = "expense", amount = 5000.0, account = "Credit Card", category = "Shopping", subcategory = "Clothing", note = "Shoes")
        )
        val res = FinanceEngine.searchAllTimeLedger(entries, "How much did I spend on scooter service in 2026?", today)
        assertEquals(2, res.matchedCount)
        assertEquals(4200.0, res.totalAmount, 0.01)

        val billable = NepaliCalendar.billableAbs(today)
        val rentLedger = RentLedger(monthlyRent = 12000.0, startKey = billable)
        val radar = FinanceEngine.computeUpcoming14DayRadar(entries, rentLedger, "2026-12-28", 5000.0, today)
        assertTrue(radar.items.any { it.kind == "CC_DUE" })
        assertTrue(radar.items.any { it.kind == "RENT" })
        assertEquals(17000.0, radar.totalExpected, 0.01)
    }

    @Test
    fun caSanitizerHealsEmbeddedFindingsAndWatchlistInsideExecutiveBrief() {
        val corruptedBrief = """
            No spend today vs 1.3k baseline. Free cash 551k after earmarking 34.4k for dues.

            Liquidity strong: 551k free cash covers 16.2 months.

            Daily burn zero vs 1.3k baseline; 14-day median variable 675/day.

            Month-end forecast 42.3k. Runway holds at 16.2m.

            [{"kind":"PRIORITY","title":"Two months rent arrears 24.3k","analysis":"Rent unpaid for Kartik and Mangsir.","actionNote":"Pay both months.","action":"MARK_RENT_PAID","evidenceIds":[]},{"kind":"RISK","title":"Receivables 27.2k ageing","analysis":"Four counterparties owe 27,215.","actionNote":"Send reminders.","action":"DRAFT_REMINDER","evidenceIds":["101"]}]

            ["Rent payment execution for 2 months","Ranjan receivable collection"]
        """.trimIndent()

        val healed = CaAnalystEngine.sanitizeReport(
            CaReportDoc(
                periodType = "daily",
                headline = "Zero spend Tuesday",
                executiveBrief = corruptedBrief
            )
        )
        assertFalse(healed.executiveBrief.contains("[{\"kind\""))
        assertFalse(healed.executiveBrief.contains("[\"Rent"))
        assertEquals("No spend today vs 1.3k baseline. Free cash 551k after earmarking 34.4k for dues.", healed.executiveBrief)
        assertEquals("Liquidity strong: 551k free cash covers 16.2 months.", healed.shelfCommentary)
        assertEquals("Daily burn zero vs 1.3k baseline; 14-day median variable 675/day.", healed.paceOrStructureNote)
        assertEquals("Month-end forecast 42.3k. Runway holds at 16.2m.", healed.forecastOrAnnualNote)
        assertEquals(2, healed.findings.size)
        assertEquals("PRIORITY", healed.findings[0].kind)
        assertEquals("MARK_RENT_PAID", healed.findings[0].action)
        assertEquals(listOf("101"), healed.findings[1].evidenceIds)
        assertEquals(2, healed.watchlist.size)

        val schema = CaAnalystEngine.buildGeminiResponseSchema()
        assertEquals("OBJECT", schema.get("type").asString)
        assertTrue(schema.getAsJsonObject("properties").has("findings"))
        assertTrue(schema.getAsJsonObject("properties").has("watchlist"))
    }

}
