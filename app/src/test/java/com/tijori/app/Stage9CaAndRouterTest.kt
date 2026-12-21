package com.tijori.app

import com.tijori.app.data.AiModelRouter
import com.tijori.app.data.CaAnalystEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.FactsEngine
import com.tijori.app.data.NepaliCalendar
import com.tijori.app.data.RentLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Stage9CaAndRouterTest {

    @Test
    fun fourKeyLeastUsedBalancerPrioritizesHeliumHydrogenNemotronAndSpreadsPressure() {
        AiModelRouter.resetBalancerForTest()
        val keys = listOf("AIzaKey1", "AIzaKey2", "AIzaKey3", "AIzaKey4")
        val day = "2026-12-21"
        val now = 1_700_000_000_000L

        val plan1 = AiModelRouter.buildHeavyPlan(keys, "sk-or-test", now, day)
        assertEquals(9, plan1.size)
        assertEquals("gemini-helium", plan1.first().model)
        assertEquals(0, plan1.first().keyIndex)
        assertEquals("nvidia/nemotron-3-ultra-550b-a55b:free", plan1.last().model)
        assertTrue(plan1.none { it.model.contains("flash-lite") })

        AiModelRouter.recordCallSuccess(0, "gemini-helium", day)
        val plan2 = AiModelRouter.buildHeavyPlan(keys, "sk-or-test", now, day)
        assertEquals("gemini-helium", plan2.first().model)
        assertEquals(1, plan2.first().keyIndex)

        AiModelRouter.recordServerRateLimit(1, "gemini-helium", 429, now, day)
        val plan3 = AiModelRouter.buildHeavyPlan(keys, "sk-or-test", now + 1000L, day)
        assertEquals("gemini-helium", plan3.first().model)
        assertEquals(2, plan3.first().keyIndex)
        assertEquals(1, plan3[7].keyIndex)
        assertEquals("gemini-helium", plan3[7].model)
    }

    @Test
    fun trailing7DayRepeatDotsWorkOnMondayAndNeverShowBlankWeek() {
        val monday = LocalDate.of(2026, 12, 21)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-10", type = "expense", amount = 200.0, category = "Transport", subcategory = "Scooter fuel", note = "Petrol"),
            Entry(id = "2", date = "2026-12-16", type = "expense", amount = 200.0, category = "Transport", subcategory = "Scooter fuel", note = "Petrol"),
            Entry(id = "3", date = "2026-12-18", type = "expense", amount = 200.0, category = "Transport", subcategory = "Scooter fuel", note = "Petrol"),
            Entry(id = "4", date = "2026-12-19", type = "expense", amount = 200.0, category = "Transport", subcategory = "Scooter fuel", note = "Petrol")
        )
        val bundle = FactsEngine.buildFacts("weekly", entries, null, null, today = monday)
        val petrol = bundle.byId("habit_petrol")
        assertNotNull(petrol)
        val dots = petrol!!.values["weekDots"] as List<*>
        val labels = petrol.values["weekDotLabels"] as List<*>
        assertEquals(7, dots.size)
        assertEquals(listOf("T", "W", "T", "F", "S", "S", "M"), labels)
        assertEquals(listOf(false, true, false, true, true, false, false), dots)
        assertTrue((petrol.values["annualizedRunRate"] as Double) > 0.0)
    }

    @Test
    fun dailyNeverReportsQuietDayWhenUnpaidRentOrCardExists() {
        val today = LocalDate.of(2026, 12, 21)
        val billable = NepaliCalendar.billableAbs(today)
        val ledger = RentLedger(monthlyRent = 12147.5, startKey = billable - 1)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 590000.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-12", type = "expense", amount = 10133.8, account = "Credit Card", note = "Card spend")
        )
        val bundle = FactsEngine.buildFacts("daily", entries, ledger, dismissedFactIds = setOf("rent_unpaid"), today = today)
        assertFalse(bundle.isQuietDay)
    }

    @Test
    fun caAnalystRestoresAliasesAndProducesCleanOfflineFallbackWithoutPlaceholders() {
        val today = LocalDate.of(2026, 12, 21)
        val entries = listOf(
            Entry(id = "1", date = "2026-12-01", type = "income", amount = 99845.0, account = "Bank", note = "Salary"),
            Entry(id = "2", date = "2026-12-02", type = "lending", amount = 20000.0, account = "Bank", person = "Abhishek", note = "Advance")
        )
        val bundle = FactsEngine.buildFacts("monthly", entries, null, null, today = today)
        val rawJson = """
            {
              "headline": "Strong retention · P1 receivable ageing",
              "executiveBrief": "You have retained nearly all inflow so far, while P1 still owes Rs. 20,000.",
              "shelfCommentary": "Liquid buffer is healthy.",
              "paceOrStructureNote": "Core burn remains low.",
              "forecastOrAnnualNote": "Runway is strong.",
              "findings": [
                {
                  "kind": "RISK",
                  "title": "Follow up with P1",
                  "analysis": "P1 has held Rs. 20,000 for 19 days.",
                  "actionNote": "Send a reminder.",
                  "action": "DRAFT_REMINDER",
                  "evidenceIds": ["2"]
                }
              ],
              "watchlist": ["Collect Rs. 20,000 from P1"]
            }
        """.trimIndent()
        val parsed = CaAnalystEngine.parseResponse(rawJson, bundle, "gemini-helium", 0)
        assertNotNull(parsed)
        assertTrue(parsed!!.headline.contains("Abhishek"))
        assertFalse(parsed.headline.contains("P1"))
        assertTrue(parsed.findings.first().title.contains("Abhishek"))

        val fallback = CaAnalystEngine.buildOfflineCaFallback(bundle, unmatchedSmsCount = 2)
        assertFalse(fallback.headline.contains("{"))
        assertFalse(fallback.executiveBrief.contains("{"))
        assertTrue(fallback.findings.any { it.action == "OPEN_TALLY" })
    }
}
