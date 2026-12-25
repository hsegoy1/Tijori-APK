package com.tijori.app

import com.tijori.app.data.AtmCashEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.HygieneEngine
import com.tijori.app.data.RecurringBill
import com.tijori.app.data.RecurringBillsEngine
import com.tijori.app.data.SmsBankParser
import com.tijori.app.ui.QrCardHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage12V26FeaturesTest {

    @Test
    fun smsBankParser_detectsNmbCwdAtmWithdrawalWithLocation() {
        val sms = "A/C 0#18 withdrawn NPR 1,000.00 on 23/12/2026 (CWD ATM @ LSL-KALANK).For Support:01-5970150 mail:call@nmb.com.np"
        val parsed = SmsBankParser.parseSms("NMB_ALERT", sms, 1766475720000L, ownPhones = setOf("9848032374"))
        assertNotNull(parsed)
        assertTrue(parsed!!.isAtmWithdrawal)
        assertEquals(1000.0, parsed.amount, 0.01)
        assertEquals("2026-12-23", parsed.date)
        assertTrue(parsed.merchant.contains("LSL-KALANK"))
    }

    @Test
    fun smsBankParser_detectsOwnEsewaLoadAsSelfTransfer() {
        val sms = "Your Esewa Wallet Load for 9848032374 of 600.00 is successful on 23-Dec-2026 19:23:34 ."
        val parsed = SmsBankParser.parseSms("NMB_ALERT", sms, 1766497114000L, ownPhones = setOf("9848032374"))
        assertNotNull(parsed)
        assertTrue(parsed!!.isSelfWalletLoad)
        assertEquals("SELF_TRANSFER", parsed.status)
        assertFalse(parsed.isAtmWithdrawal)
    }

    @Test
    fun atmCashEngine_tracksLastLocationAndStandaloneCwd() {
        assertTrue(AtmCashEngine.isStatementAtmRow("CWD @ LSL-KALANK"))
        assertEquals("LSL-KALANK", AtmCashEngine.extractAtmLocation("CWD ATM @ LSL-KALANK"))
        val entries = listOf(
            Entry(
                id = "w1",
                date = "2026-12-23",
                type = AtmCashEngine.TYPE_ATM_WITHDRAWAL,
                amount = 1000.0,
                account = "Bank",
                note = "ATM · LSL-KALANK"
            ),
            Entry(
                id = "s1",
                date = "2026-12-24",
                type = "expense",
                amount = 350.0,
                account = AtmCashEngine.ACCOUNT_ATM_CASH,
                note = "chiya momo cash"
            )
        )
        val status = AtmCashEngine.computeEnvelopeStatus(entries)
        assertEquals(1000.0, status.totalWithdrawn, 0.01)
        assertEquals(350.0, status.totalSpentFromCash, 0.01)
        assertEquals(650.0, status.remainingCash, 0.01)
        assertEquals("LSL-KALANK", status.lastWithdrawalLocation)
        assertTrue(status.hasActiveEnvelope)
    }

    @Test
    fun hygieneEngine_upgradesUnsortedAndFlagsStaleAtmCash() {
        val entries = listOf(
            Entry(
                id = "e1",
                date = "2026-12-24",
                type = "expense",
                amount = 120.0,
                category = "Unsorted",
                subcategory = "Unsorted",
                categoryId = "unsorted",
                catSure = false,
                note = "chiya samosa cash"
            ),
            Entry(
                id = "w1",
                date = "2026-12-22",
                type = AtmCashEngine.TYPE_ATM_WITHDRAWAL,
                amount = 1000.0,
                account = "Bank",
                note = "ATM · LSL-KALANK"
            )
        )
        val atm = AtmCashEngine.computeEnvelopeStatus(entries)
        val res = HygieneEngine.buildHygienePass(
            entries = entries,
            smsAlerts = emptyList(),
            atmStatus = atm,
            existingItems = emptyList(),
            asOfDate = "2026-12-25"
        )
        assertTrue(res.autoUpdates.any { it.id == "e1" && it.category != "Unsorted" })
        assertTrue(res.items.any { it.kind == "AUTO_POLISH" && it.entryId == "e1" })
        assertTrue(res.items.any { it.kind == "CASH_CHECKIN" })
    }

    @Test
    fun recurringBillsEngine_computesSafeToSpendAndUpcomingBills() {
        val bills = listOf(
            RecurringBill(id = "b1", name = "Internet", amountRs = 1500.0, dueDay = 5),
            RecurringBill(id = "b2", name = "NEA", amountRs = 1000.0, dueDay = 28)
        )
        val fc = RecurringBillsEngine.computeForecast(
            bankBalance = 20000.0,
            ccDue = 2500.0,
            rentDue = 5000.0,
            groceryReserve = 1000.0,
            bills = bills,
            asOfDate = "2026-12-25",
            windowDays = 30
        )
        assertEquals(2500.0, fc.fixedBillsTotal, 0.01)
        assertEquals(11000.0, fc.totalCommitted, 0.01)
        assertEquals(9000.0, fc.safeToSpend30d, 0.01)
        assertEquals(300.0, fc.safeToSpendDaily, 0.01)
        assertEquals("NEA", fc.upcomingBills.first().bill.name)
    }

    @Test
    fun qrCardHelper_buildsExactVerifiedEsewaPayloadWithoutAmount() {
        val payload = QrCardHelper.buildEsewaPayload("+977-9848032374", "Yogesh Paudel")
        assertEquals("""{"eSewa_id":"9848032374","name":"Yogesh Paudel"}""", payload)
    }
}
