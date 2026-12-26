package com.tijori.app

import com.tijori.app.data.AnalystV2
import com.tijori.app.data.BatchClassifyItem
import com.tijori.app.data.CategoryBatchClassifier
import com.tijori.app.data.Entry
import com.tijori.app.data.FactsEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.ParsedStatement
import com.tijori.app.data.RentLedger
import com.tijori.app.data.SmsBankParser
import com.tijori.app.data.StatementParser
import com.tijori.app.data.StatementRow
import com.tijori.app.data.TallyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage4To8CompleteTest {

    @Test
    fun batchClassifierValidatesEnumAndFiltersInvalidTags() {
        val batch = listOf(
            BatchClassifyItem(1, "chana potato + omelette", "chana aalu + double omelette"),
            BatchClassifyItem(2, "unknown gizmo", "unknown gizmo")
        )
        val raw = """
            {
              "results": [
                {"id": 1, "categoryId": "eat_out.khaja", "tags": ["protein", "impulse"], "sure": true},
                {"id": 2, "categoryId": "made_up_cat", "tags": ["habit_leak"], "sure": true}
              ]
            }
        """.trimIndent()
        val parsed = CategoryBatchClassifier.parseAndValidateResponse(raw, batch)
        assertEquals(2, parsed.size)
        assertEquals("eat_out.khaja", parsed[0].categoryId)
        assertEquals(listOf("protein"), parsed[0].tags) // banned tag "impulse" stripped!
        assertTrue(parsed[0].sure)

        assertEquals("unsorted", parsed[1].categoryId) // invalid enum downgraded to unsorted!
        assertFalse(parsed[1].sure)
        assertTrue(parsed[1].tags.isEmpty())
    }

    @Test
    fun analystV2RejectsStrayDigitsBannedWordsUnknownFactsAndUnbackedSwaps() {
        val today = LocalDate.of(2026, 12, 20)
        val billable = NepaliCalendar.billableAbs(today)
        val ledger = RentLedger(monthlyRent = 12147.5, startKey = billable - 1)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 600000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-10", type = "expense", amount = 500.0, account = "Bank", category = "Eating out", subcategory = "Khaja", note = "Cinema snack")
        )
        val bundle = FactsEngine.buildFacts("daily", entries, ledger, today = today)

        // 1. Reject stray digits outside placeholders
        val strayDigitJson = """
            {"headline":"Rent pending","cards":[{"type":"DECISION","factIds":["rent_unpaid"],"title":"Rent due","body":"Pay Rs 24295 soon.","action":"MARK_RENT_PAID","priority":1}],"watchFactId":null}
        """.trimIndent()
        val r1 = AnalystV2.parseAndValidate(strayDigitJson, bundle, "gemini-4-hydrogen")
        assertFalse(r1.valid)
        assertTrue(r1.errors.any { it.contains("stray digits") })

        // 2. Reject banned words ("cap", "limit", "must", "immediately")
        val bannedWordJson = """
            {"headline":"Rent pending","cards":[{"type":"DECISION","factIds":["rent_unpaid"],"title":"Rent due","body":"You must pay {rent_unpaid.amount} immediately.","action":"MARK_RENT_PAID","priority":1}],"watchFactId":null}
        """.trimIndent()
        val r2 = AnalystV2.parseAndValidate(bannedWordJson, bundle, "gemini-4-hydrogen")
        assertFalse(r2.valid)
        assertTrue(r2.errors.any { it.contains("banned word") })

        // 3. Reject SWAP without a 3+ occurrence HABIT fact
        val badSwapJson = """
            {"headline":"Swap idea","cards":[{"type":"SWAP","factIds":["period_spend"],"title":"Cook at home","body":"Spend is {period_spend.amount}.","action":"PLAN_MEAL","priority":1}],"watchFactId":null}
        """.trimIndent()
        val r3 = AnalystV2.parseAndValidate(badSwapJson, bundle, "gemini-4-hydrogen")
        assertFalse(r3.valid)
        assertTrue(r3.errors.any { it.contains("SWAP") })

        // 4. Reject unknown fact IDs & repeated fact IDs
        val unknownFactJson = """
            {"headline":"Check","cards":[{"type":"PATTERN","factIds":["nonexistent_fact"],"title":"Check","body":"Nothing here.","action":"NONE","priority":1}],"watchFactId":null}
        """.trimIndent()
        assertFalse(AnalystV2.parseAndValidate(unknownFactJson, bundle, "gemini-4-hydrogen").valid)

        // 5. Accept clean placeholder-only JSON & verify template fallback renders exact Rs.
        val validJson = """
            {"headline":"Rent due: {rent_unpaid.amount}","cards":[{"type":"DECISION","factIds":["rent_unpaid"],"title":"Unpaid rent","body":"{rent_unpaid.months} pending for {rent_unpaid.amount}.","action":"MARK_RENT_PAID","priority":1}],"watchFactId":null}
        """.trimIndent()
        val r5 = AnalystV2.parseAndValidate(validJson, bundle, "gemini-4-hydrogen")
        assertTrue(r5.valid)
        assertEquals(1, r5.doc!!.cards.size)

        val fallback = AnalystV2.buildTemplateFallback(bundle)
        assertTrue(fallback.isTemplateFallback)
        val renderedHeadline = FactsEngine.renderPlaceholders(fallback.headline, bundle)
        assertTrue(renderedHeadline.contains("24,295"))
    }

    @Test
    fun smsBankParserHandlesNabilCcNmbQrEsewaSelfVsOtherAndBlocksOtp() {
        val ownPhones = setOf("9848032374")

        // Hard OTP drop
        assertNull(SmsBankParser.parseSms("NMB_ALERT", "Your OTP for login is 482910. Do not share.", 1000L, ownPhones))

        // Real NABIL_ALERT Credit Card SMS
        val cc = SmsBankParser.parseSms(
            sender = "NABIL_ALERT",
            body = "Dear Cardholder, Your Credit Card XXXX0891 was used at MEGA MART PVT LTD; KAT NPL for Purchase of NPR 980.00 on 08-DEC-26 NABIL BANK",
            timestampMs = 1796754420000L,
            ownPhones = ownPhones
        )
        assertNotNull(cc)
        assertEquals("Credit Card", cc!!.account)
        assertEquals(980.0, cc.amount, 0.01)
        assertEquals("2026-12-08", cc.date)
        assertEquals("Mega Mart Pvt Ltd", cc.merchant)

        // Real NMB_ALERT QR withdrawal
        val qr = SmsBankParser.parseSms(
            sender = "NMB_ALERT",
            body = "A/C 0#18 withdrawn NPR 850.00 on 19/12/2026 (FBS:D:FPQR:148591163).For Support:01-5970150",
            timestampMs = 1797670560000L,
            ownPhones = ownPhones
        )
        assertNotNull(qr)
        assertEquals("Bank", qr!!.account)
        assertEquals(850.0, qr.amount, 0.01)
        assertEquals("2026-12-19", qr.date)
        assertEquals("148591163", qr.referenceId)

        // Real NMB_ALERT eSewa load to OTHER person -> Direct Pay (UNMATCHED)
        val otherLoad = SmsBankParser.parseSms(
            sender = "NMB_ALERT",
            body = "Your Esewa Wallet Load for 9851128649 of 875.00 is successful on 19-Dec-2026 14:43:41 .",
            timestampMs = 1797671321000L,
            ownPhones = ownPhones
        )
        assertNotNull(otherLoad)
        assertFalse(otherLoad!!.isSelfWalletLoad)
        assertEquals("UNMATCHED", otherLoad.status)
        assertEquals(875.0, otherLoad.amount, 0.01)
        assertEquals("2026-12-19", otherLoad.date)

        // eSewa load to OWN number -> SELF_TRANSFER
        val selfLoad = SmsBankParser.parseSms(
            sender = "NMB_ALERT",
            body = "Your Esewa Wallet Load for 9848032374 of 275.00 is successful on 15-Dec-2026 10:31:32 .",
            timestampMs = 1797310592000L,
            ownPhones = ownPhones
        )
        assertNotNull(selfLoad)
        assertTrue(selfLoad!!.isSelfWalletLoad)
        assertEquals("SELF_TRANSFER", selfLoad.status)
    }

    @Test
    fun statementParserHandlesNmbBalanceDeltaAndLaxmiGluedSnAndTallyCancelsSelfTransfers() {
        val nmbSample = """
            NMB BANK
            Date
            Value Date
            Description
            Debit
            Credit
            Balance
            15-Dec-2026
            15-Dec-2026
            161765889/ESEWA_LOAD/9848032374
            275.00
            593,256.22
            13-Dec-2026
            13-Dec-2026
            CPS-FUND TRANSFER CHARGE-
            792693391
            8.00
            595,221.22
            13-Dec-2026
            13-Dec-2026
            CPS-SUNR/YOGESH
            PAUDEL/meee//792693391
            7,500.00
            595,229.22
            Transaction Summary
            Opening Balance
            :
            602,729.22
            Closing Balance
            :
            593,256.22
        """.trimIndent()

        val nmb = StatementParser.parseBankPdfText(nmbSample, "nmb.pdf")
        assertEquals("NMB Bank", nmb.sourceName)
        assertEquals(3, nmb.rows.size)
        assertEquals(275.0, nmb.rows[0].debit, 0.01)
        assertEquals("9848032374", nmb.rows[0].counterpartyPhone)
        assertEquals(8.0, nmb.rows[1].debit, 0.01)
        assertTrue(nmb.rows[1].isBankFee)
        assertEquals(7500.0, nmb.rows[2].debit, 0.01)
        assertEquals(593256.22, nmb.closingBalance!!, 0.01)

        val laxmiSample = """
            Electronic Account Statement
            Opening Balance : 6,786.07
            Closing Balance : 757.07
            2026-12-21 13:16:17 chg: 250.00 - 757.071
            2026-12-13 08:09:16 CIPS//ACCOUNTFT: - 7,500.00 8,532.076
        """.trimIndent()
        val laxmi = StatementParser.parseBankPdfText(laxmiSample, "laxmi.pdf")
        assertEquals("Laxmi Sunrise", laxmi.sourceName)
        assertEquals(2, laxmi.rows.size)
        assertEquals(250.0, laxmi.rows[0].debit, 0.01)
        assertEquals(757.07, laxmi.rows[0].balance!!, 0.01) // glued S.N "1" cleanly stripped!
        assertEquals(7500.0, laxmi.rows[1].credit, 0.01)
        assertEquals(8532.07, laxmi.rows[1].balance!!, 0.01) // glued S.N "6" cleanly stripped!

        // eSewa statement row matching NMB's Rs 275 own load + real Rs 275 NEA bill
        val esewa = ParsedStatement(
            sourceName = "eSewa",
            fileName = "esewa.xlsx",
            detectedOwnerPhone = "9848032374",
            closingBalance = 19.35,
            rows = listOf(
                StatementRow("es_1", "eSewa", "2026-12-15", "10:31 AM", "Paid For NEA - 100543112", debit = 275.0, balance = 19.35),
                StatementRow("es_2", "eSewa", "2026-12-15", "10:31 AM", "Money transferred from NMB BANK LTD.", credit = 275.0, balance = 294.35)
            )
        )

        // Tijori has the real Rs 275 electricity bill logged, NOT the Rs 7,500 or Rs 275 internal moves!
        val entries = listOf(
            Entry(id = "e_nea", date = "2026-12-15", type = "expense", amount = 275.0, account = "Bank", note = "NEA electricity")
        )

        val session = TallyEngine.reconcileWeekly(
            statements = listOf(nmb, laxmi, esewa),
            tijoriEntries = entries,
            windowStart = "2026-12-13",
            windowEnd = "2026-12-21",
            partialMode = false
        )

        // Both internal transfers (NMB 7,500 <-> Laxmi 7,500 AND NMB 275 <-> eSewa 275) MUST be cancelled!
        assertEquals(2, session.selfTransfersCancelled.size)
        // Real NEA bill Rs 275 matched cleanly!
        assertEquals(1, session.matched.size)
        // The 2 unlogged bank fees (Rs 8 NMB + Rs 250 Laxmi) are cleanly bundled into unloggedBankFees!
        assertEquals(2, session.unloggedBankFees.size)
        assertEquals(0, session.missingInTijori.size)
        assertTrue(session.missingOnStatement.isEmpty())
        // Date-aligned to asOf = 2026-12-15 (earliest statement max date):
        // NMB 593,256.22 + Laxmi (757.07 + 250.00 debit on Dec 21) + eSewa 19.35 = 594,282.64
        assertEquals("2026-12-15", session.balanceAsOfDate)
        assertEquals(594282.64, session.combinedClosingBalance!!, 0.01)
    }
}
