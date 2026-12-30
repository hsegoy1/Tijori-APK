package com.tijori.app

import com.tijori.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Stage24AiTakeoverTest {

    // ── 1. Clean Once, Lock Forever & v4->v5 Upgrade Backfill ──

    @Test
    fun fingerprint_normalizesWhitespaceCaseAmountAndAccount() {
        val fp1 = computeAiFingerprint("  Canteen   Lunch ", 220.4, "Bank")
        val fp2 = computeAiFingerprint("canteen lunch", 220.0, "bank")
        assertEquals("canteen lunch|220|bank", fp1)
        assertEquals(fp1, fp2)
        assertNotEquals(fp1, computeAiFingerprint("canteen lunch", 250.0, "bank"))
        assertNotEquals(fp1, computeAiFingerprint("canteen lunch", 220.0, "Credit Card"))
    }

    @Test
    fun upgradeBackfill_setsUserLockedAiFinalAndPendingCorrectly() {
        val userEntry = Entry(
            id = "u1", date = "2026-12-28", type = "expense", amount = 180.0,
            category = "Eating out", subcategory = "Khaja", categoryId = "eat_out.khaja",
            catSource = "USER", catSure = true, note = "Momo"
        )
        val (uState, uFp) = resolveUpgradeAiState(userEntry)
        assertEquals(AiState.USER_LOCKED, uState)
        assertEquals("momo|180|bank", uFp)

        val ruleEntry = userEntry.copy(id = "u2", catSource = "USER_RULE")
        assertEquals(AiState.USER_LOCKED, resolveUpgradeAiState(ruleEntry).first)

        val sureEntry = Entry(
            id = "a1", date = "2026-12-28", type = "expense", amount = 500.0,
            category = "Transport", subcategory = "Scooter fuel", categoryId = "transport.fuel",
            catSource = "WORDLIST", catSure = true, note = "Petrol"
        )
        val (aState, aFp) = resolveUpgradeAiState(sureEntry)
        assertEquals(AiState.AI_FINAL, aState)
        assertEquals("petrol|500|bank", aFp)

        val unsortedEntry = Entry(
            id = "p1", date = "2026-12-28", type = "expense", amount = 320.0,
            category = "Unsorted", subcategory = "Unsorted", categoryId = "unsorted",
            catSource = "PENDING_LLM", catSure = false, note = "Random shop"
        )
        val (pState, pFp) = resolveUpgradeAiState(unsortedEntry)
        assertEquals(AiState.PENDING, pState)
        assertEquals("", pFp)

        val incomeEntry = sureEntry.copy(id = "i1", type = "income")
        assertEquals(AiState.NONE, resolveUpgradeAiState(incomeEntry).first)
    }

    @Test
    fun categoryBatchClassifier_skipsFinalizedAndUserLocked_unlocksEditedAiFinalOnly() {
        val fpMomo = computeAiFingerprint("Momo", 200.0, "Bank")
        val aiFinalClean = Entry(
            id = "1", date = "2026-12-29", type = "expense", amount = 200.0,
            category = "Unsorted", subcategory = "Unsorted", categoryId = "unsorted",
            catSource = "PENDING_LLM", catSure = false, note = "Momo",
            aiState = AiState.AI_FINAL, aiFingerprint = fpMomo
        )
        assertTrue(aiFinalClean.isAiFinalizedForCurrentContent())
        assertFalse(CategoryBatchClassifier.isEntryEligibleForAi(aiFinalClean, emptyMap(), "2026-12-15"))

        // Editing note/amount on AI_FINAL invalidates fingerprint -> re-eligible once
        val aiFinalEdited = aiFinalClean.copy(amount = 350.0)
        assertFalse(aiFinalEdited.isAiFinalizedForCurrentContent())
        assertTrue(CategoryBatchClassifier.isEntryEligibleForAi(aiFinalEdited, emptyMap(), "2026-12-15"))

        // USER_LOCKED is NEVER auto-unlocked even if note or amount changes!
        val userLockedEdited = Entry(
            id = "2", date = "2026-12-29", type = "expense", amount = 999.0,
            category = "Unsorted", subcategory = "Unsorted", categoryId = "unsorted",
            catSource = "LLM", catSure = false, note = "Edited note",
            aiState = AiState.USER_LOCKED, aiFingerprint = fpMomo
        )
        assertFalse(CategoryBatchClassifier.isEntryEligibleForAi(userLockedEdited, emptyMap(), "2026-12-15"))
    }

    // ── 2. Multi-Expense Nepanglish Dump ──

    @Test
    fun shouldUseMultiExpenseAi_keepsSimpleFastPathOffline_triggersOnNepanglishDump() {
        assertFalse(AiTakeoverEngine.shouldUseMultiExpenseAi("chiya 80"))
        assertFalse(AiTakeoverEngine.shouldUseMultiExpenseAi("250 momo"))
        assertTrue(
            AiTakeoverEngine.shouldUseMultiExpenseAi(
                "Aaja pathao 160, chiya 80 cash, bhatbhateni 1450 card, ani Dinesh sanga 900 lunch split maile tireko"
            )
        )
        assertTrue(AiTakeoverEngine.shouldUseMultiExpenseAi("momo 250 ani coke 60"))
    }

    @Test
    fun parseMultiExpenseJson_routesAccountsSplitsAndStampsAiFinal() {
        val raw = """
            ```json
            {"entries":[
              {"type":"expense","amount":160,"account":"Bank","date":"today","note":"Pathao","categoryId":"transport.ride_hail"},
              {"type":"expense","amount":80,"account":"ATM Cash","date":"2026-12-30","note":"Chiya","categoryId":"eat_out.chiya_coffee"},
              {"type":"expense","amount":1450,"account":"Credit Card","date":"2026-12-30","note":"Bhatbhateni","categoryId":"home_food.staples"},
              {"type":"split","amount":900,"account":"Bank","date":"2026-12-30","note":"Lunch","person":"Dinesh","personShare":450,"categoryId":"eat_out.meal"}
            ]}
            ```
        """.trimIndent()
        val parsed = AiTakeoverEngine.parseMultiExpenseJson(raw, todayIso = "2026-12-30")
        assertEquals(4, parsed.size)
        assertEquals("Bank", parsed[0].account)
        assertEquals("ATM Cash", parsed[1].account)
        assertEquals("eat_out.chiya_coffee", parsed[1].categoryId)
        assertEquals("Credit Card", parsed[2].account)
        assertEquals("split", parsed[3].type)
        assertEquals("Dinesh", parsed[3].person)
        assertEquals(450.0, parsed[3].personShare ?: 0.0, 0.01)

        val splitEntry = AiTakeoverEngine.toAiFinalEntry(parsed[3], id = "1001")
        assertEquals(450.0, splitEntry.amount, 0.01)
        assertEquals(900.0, splitEntry.totalAmount ?: 0.0, 0.01)
        assertEquals(AiState.AI_FINAL, splitEntry.aiState)
        assertTrue(splitEntry.isAiFinalizedForCurrentContent())
    }

    // ── 3. Silent SMS Auto-Dedup & Self-Transfer Suppression ──

    @Test
    fun smsDedup_matchesExactWithin1DayAndFeeWithin15Rs_rejectsOutsideBounds() {
        val baseEntry = Entry(
            id = "e1", date = "2026-12-29", type = "expense", amount = 1000.0,
            account = "Bank", note = "Transfer to friend"
        )
        val feeSms = ParsedSmsAlert(
            id = "s1", sender = "SANIMA_ALERT", date = "2026-12-30", amount = 1010.0,
            direction = "DEBIT", account = "Bank", merchant = "CIPS Transfer",
            rawSnippet = "A/C debited NPR 1010.00 via connectIPS"
        )
        assertEquals("e1", AiTakeoverEngine.matchIncomingSmsToExisting(feeSms, listOf(baseEntry))?.id)

        val tooHighFee = feeSms.copy(id = "s2", amount = 1025.0)
        assertNull(AiTakeoverEngine.matchIncomingSmsToExisting(tooHighFee, listOf(baseEntry)))

        val tooOld = feeSms.copy(id = "s3", date = "2026-12-26", amount = 1000.0)
        assertNull(AiTakeoverEngine.matchIncomingSmsToExisting(tooOld, listOf(baseEntry)))

        val nonFeeDiff = ParsedSmsAlert(
            id = "s4", sender = "NABIL_ALERT", date = "2026-12-29", amount = 1010.0,
            direction = "DEBIT", account = "Bank", merchant = "Bhatbhateni Store",
            rawSnippet = "POS purchase NPR 1010"
        )
        assertNull(AiTakeoverEngine.matchIncomingSmsToExisting(nonFeeDiff, listOf(baseEntry)))
    }

    @Test
    fun selfTransferAlert_suppressesOwnWalletLoadAndCcSettlementPair() {
        val walletLoad = ParsedSmsAlert(
            id = "w1", sender = "NMB_ALERT", date = "2026-12-29", amount = 1500.0,
            direction = "DEBIT", account = "Bank", merchant = "eSewa load",
            recipientPhone = "9848032374", rawSnippet = "Esewa Wallet Load for 9848032374 of 1500.00"
        )
        assertTrue(AiTakeoverEngine.isSelfTransferAlert(walletLoad, setOf("9848032374"), emptyList()))

        val bankDebit = ParsedSmsAlert(
            id = "cc1", sender = "NMB_ALERT", date = "2026-12-29", amount = 5000.0,
            direction = "DEBIT", account = "Bank", merchant = "Nabil Card Bill"
        )
        val ccCredit = ParsedSmsAlert(
            id = "cc2", sender = "NABIL_ALERT", date = "2026-12-29", amount = 5000.0,
            direction = "CREDIT", account = "Credit Card", merchant = "Payment Received"
        )
        assertTrue(AiTakeoverEngine.isSelfTransferAlert(bankDebit, emptySet(), listOf(bankDebit, ccCredit)))
        assertTrue(AiTakeoverEngine.isSelfTransferAlert(ccCredit, emptySet(), listOf(bankDebit, ccCredit)))
    }

    // ── 4. Ask My Money Deterministic Context Builder ──

    @Test
    fun askMyMoneyContext_containsExactFigures_noCaJargon_andRespectsPrivacyMode() {
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 50000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-10", type = "expense", amount = 3200.0, category = "Eating out", subcategory = "Meal", account = "Bank", note = "Restaurant"),
            Entry(id = "3", date = "2026-12-05", type = "lending", amount = 2000.0, account = "Bank", person = "Suman", note = "Lent Suman")
        )
        val openCtx = AiTakeoverEngine.buildAskMyMoneyContext(
            question = "Who owes me money?",
            entries = entries,
            rentLedger = null,
            recurringBills = emptyList(),
            hidden = false,
            today = LocalDate.of(2026, 12, 30)
        )
        assertTrue(openCtx.contains("Suman"))
        assertTrue(openCtx.contains("Rs. 2000"))
        assertTrue(openCtx.contains("Eating out"))
        assertFalse(openCtx.lowercase().contains("liquidity"))
        assertFalse(openCtx.lowercase().contains("discretionary burn"))

        val hiddenCtx = AiTakeoverEngine.buildAskMyMoneyContext(
            question = "Who owes me money?",
            entries = entries,
            rentLedger = null,
            recurringBills = emptyList(),
            hidden = true,
            today = LocalDate.of(2026, 12, 30)
        )
        assertTrue(hiddenCtx.contains("[hidden]"))
        assertFalse(hiddenCtx.contains("Suman"))
        assertFalse(hiddenCtx.contains("Rs. 50000"))
    }

    // ── 5. Quiet Daily Watchdog ──

    @Test
    fun hygieneWatchdog_skipsFinalized_flagsDuplicatesMissingBillsAndFeeSummary_neverResurfacesDismissed() {
        val entries = listOf(
            // Finalized entry with clean note -> must NOT be flagged
            Entry(
                id = "10", date = "2026-12-28", type = "expense", amount = 250.0,
                category = "Unsorted", subcategory = "Unsorted", categoryId = "unsorted",
                catSource = "LLM", catSure = false, note = "Local stationery",
                aiState = AiState.AI_FINAL, aiFingerprint = computeAiFingerprint("Local stationery", 250.0, "Bank")
            ),
            // Duplicate pair on same date + same amount
            Entry(id = "101", date = "2026-12-29", type = "expense", amount = 180.0, category = "Eating out", note = "Momo", aiState = AiState.AI_FINAL, aiFingerprint = computeAiFingerprint("Momo", 180.0, "Bank")),
            Entry(id = "102", date = "2026-12-29", type = "expense", amount = 180.0, category = "Eating out", note = "Momo plate", aiState = AiState.AI_FINAL, aiFingerprint = computeAiFingerprint("Momo plate", 180.0, "Bank")),
            // Bank fee
            Entry(id = "201", date = "2026-12-20", type = "expense", amount = 10.0, category = "Admin and learning", categoryId = "admin_learning.fees_docs", note = "CIPS transfer fee", aiState = AiState.USER_LOCKED, aiFingerprint = computeAiFingerprint("CIPS transfer fee", 10.0, "Bank"))
        )
        val bills = listOf(
            RecurringBill(id = "rb_net", name = "Worldlink WiFi", amountRs = 1500.0, dueDay = 30, category = "Home and bills", active = true)
        )
        val pass1 = HygieneEngine.buildHygienePass(
            entries = entries,
            smsAlerts = emptyList(),
            atmStatus = AtmEnvelopeStatus(),
            existingItems = emptyList(),
            asOfDate = "2026-12-30",
            recurringBills = bills
        )
        assertTrue(pass1.items.none { it.entryId == "10" })
        assertTrue(pass1.items.any { it.kind == "DUPLICATE" && it.entryId == "102" })
        assertTrue(pass1.items.any { it.kind == "MISSING_BILL" && it.title.contains("Worldlink") })
        assertTrue(pass1.items.any { it.kind == "FEE_SUMMARY" && it.title.contains("Rs. 10") })

        // Dismissed items must NEVER resurface
        val dismissed = pass1.items.map { it.copy(dismissed = true) }
        val pass2 = HygieneEngine.buildHygienePass(
            entries = entries,
            smsAlerts = emptyList(),
            atmStatus = AtmEnvelopeStatus(),
            existingItems = dismissed,
            asOfDate = "2026-12-30",
            recurringBills = bills
        )
        assertTrue(pass2.items.isEmpty())
    }

    // ── 6. Shared Screenshot Router & Parser ──

    @Test
    fun screenshotRouterAndParser_distinguishStatementsFromPayments() {
        assertTrue(AiTakeoverEngine.isLikelyStatementFile("nmb_dec_statement.pdf", "application/pdf"))
        assertTrue(AiTakeoverEngine.isLikelyStatementFile("esewa_export.xlsx", ""))
        assertTrue(AiTakeoverEngine.isLikelyStatementFile("nabil_cc_statement.jpg", "image/jpeg"))
        assertFalse(AiTakeoverEngine.isLikelyStatementFile("Screenshot_20261230_esewa.jpg", "image/jpeg"))

        val shot = AiTakeoverEngine.parseScreenshotOutcome(
            """{"vendor":"Pathao","amount":195,"account":"Bank","date":"2026-12-30","categoryId":"transport.ride_hail","isStatement":false,"lineItems":[]}""",
            "2026-12-30"
        )
        assertNotNull(shot)
        assertEquals("Pathao", shot!!.vendor)
        assertEquals(195.0, shot.amount, 0.01)
        assertEquals("Bank", shot.account)
        assertEquals("transport.ride_hail", shot.categoryId)
        assertFalse(shot.isStatementHint)
    }
}
