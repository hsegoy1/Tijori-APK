package com.tijori.app

import com.tijori.app.data.CatSource
import com.tijori.app.data.CategoryEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.PhraseRule
import com.tijori.app.data.QuantityHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage3CategorizationTest {

    @Test
    fun normalizationStripsAmountsPreservesQuantityHintsAndAppliesNepaliAliases() {
        val n1 = CategoryEngine.normalizePhrase("Rs. 250 Chiya + 2 Anda")
        assertEquals("tea + egg", n1.key)
        assertEquals(listOf("tea", "egg"), n1.clauses)
        assertEquals(QuantityHint.NONE, n1.quantityHint)

        val n2 = CategoryEngine.normalizePhrase("1 kg kukhura breast 480")
        assertEquals(QuantityHint.GROCERY, n2.quantityHint)
        assertTrue(n2.tokens.contains("chicken"))

        val n3 = CategoryEngine.normalizePhrase("Chicken momo 1 plate")
        assertEquals(QuantityHint.EAT_OUT, n3.quantityHint)
        assertTrue(n3.tokens.contains("momo"))
    }

    @Test
    fun kathmanduWordListDisambiguatesGroceryVsEatOutAndUsesOnlyAllowedTags() {
        // 1 kg chicken -> Home food · Protein + [protein]
        val homeChicken = CategoryEngine.classifyOffline("1 kg kukhura", emptyMap(), emptyList())
        assertEquals("home_food.protein", homeChicken.categoryId)
        assertEquals(CatSource.WORDLIST, homeChicken.source)
        assertTrue(homeChicken.sure)
        assertTrue("protein" in homeChicken.tags)

        // Chicken momo -> Eating out · Khaja + [fried] (or eating out)
        val momo = CategoryEngine.classifyOffline("Chicken momo 1 plate", emptyMap(), emptyList())
        assertEquals("eat_out.khaja", momo.categoryId)
        assertEquals(CatSource.WORDLIST, momo.source)

        // Milk tea -> Eating out · Chiya and coffee + [sweet_drink]
        val tea = CategoryEngine.classifyOffline("milk chiya", emptyMap(), emptyList())
        assertEquals("eat_out.chiya_coffee", tea.categoryId)
        assertTrue("sweet_drink" in tea.tags)

        // Winter jacket -> Shopping · Clothing + [durable, seasonal]
        val jacket = CategoryEngine.classifyOffline("winter jacket", emptyMap(), emptyList())
        assertEquals("shopping.clothing", jacket.categoryId)
        assertTrue("durable" in jacket.tags)
        assertTrue("seasonal" in jacket.tags)

        // Unknown description -> unsorted / PENDING_LLM (sure = false)
        val unknown = CategoryEngine.classifyOffline("xyzzy foobar bazaar", emptyMap(), emptyList())
        assertEquals("unsorted", unknown.categoryId)
        assertEquals(CatSource.PENDING_LLM, unknown.source)
        assertFalse(unknown.sure)

        // Ensure NO banned judgmental tags like impulse or habit_leak exist anywhere
        assertFalse("impulse" in CategoryEngine.ALLOWED_CLASSIFIER_TAGS)
        assertFalse("habit_leak" in CategoryEngine.ALLOWED_CLASSIFIER_TAGS)
    }

    @Test
    fun mixedDescriptionFlagsSplitSuggestion() {
        val mixed = CategoryEngine.classifyOffline("1 kg chicken + pathao to office", emptyMap(), emptyList())
        assertTrue(mixed.isMixed)
        assertTrue(mixed.sure)
    }

    @Test
    fun historyMatchRequiresConsistentCategoryAcrossStrongMatches() {
        val consistentHistory = listOf(
            Entry(id = "1", date = "2026-12-01", type = "expense", amount = 320.0, note = "Nirmala didi canteen", category = "Eating out", subcategory = "Meal", categoryId = "eat_out.meal", catSource = "USER", catSure = true),
            Entry(id = "2", date = "2026-12-05", type = "expense", amount = 280.0, note = "Nirmala didi canteen", category = "Eating out", subcategory = "Meal", categoryId = "eat_out.meal", catSource = "USER", catSure = true)
        )
        val matched = CategoryEngine.classifyOffline("nirmala didi canteen", emptyMap(), consistentHistory)
        assertEquals("eat_out.meal", matched.categoryId)
        assertEquals(CatSource.HISTORY, matched.source)
        assertTrue(matched.sure)

        // Conflicting history for the exact same phrase must NOT auto-apply
        val conflictingHistory = listOf(
            Entry(id = "1", date = "2026-12-01", type = "expense", amount = 500.0, note = "Kalimati Mart", category = "Home food", subcategory = "Other", categoryId = "home_food.other", catSource = "USER", catSure = true),
            Entry(id = "2", date = "2026-12-05", type = "expense", amount = 500.0, note = "Kalimati Mart", category = "Home and bills", subcategory = "Household", categoryId = "home_bills.household", catSource = "USER", catSure = true)
        )
        val conflicted = CategoryEngine.classifyOffline("Kalimati Mart", emptyMap(), conflictingHistory)
        assertTrue(conflicted.source != CatSource.HISTORY)
    }

    @Test
    fun precedenceEnforcesUserOverUserRuleOverHistoryOverWordlistOverLlm() {
        // Strict ranking order check
        assertTrue(CatSource.USER.rank > CatSource.USER_RULE.rank)
        assertTrue(CatSource.USER_RULE.rank > CatSource.HISTORY.rank)
        assertTrue(CatSource.HISTORY.rank > CatSource.WORDLIST.rank)
        assertTrue(CatSource.WORDLIST.rank > CatSource.LLM.rank)
        assertTrue(CatSource.LLM.rank > CatSource.LEGACY.rank)
        assertTrue(CatSource.LEGACY.rank > CatSource.PENDING_LLM.rank)

        // Lower source NEVER overwrites higher source
        assertFalse(CategoryEngine.canOverwrite("USER", CatSource.USER_RULE))
        assertFalse(CategoryEngine.canOverwrite("USER", CatSource.HISTORY))
        assertFalse(CategoryEngine.canOverwrite("USER", CatSource.WORDLIST))
        assertFalse(CategoryEngine.canOverwrite("USER", CatSource.LLM))
        assertFalse(CategoryEngine.canOverwrite("USER_RULE", CatSource.HISTORY))
        assertFalse(CategoryEngine.canOverwrite("HISTORY", CatSource.WORDLIST))
        assertFalse(CategoryEngine.canOverwrite("WORDLIST", CatSource.LLM))

        // Higher source CAN overwrite lower source
        assertTrue(CategoryEngine.canOverwrite("PENDING_LLM", CatSource.LLM))
        assertTrue(CategoryEngine.canOverwrite("LLM", CatSource.WORDLIST))
        assertTrue(CategoryEngine.canOverwrite("WORDLIST", CatSource.HISTORY))
        assertTrue(CategoryEngine.canOverwrite("HISTORY", CatSource.USER_RULE))
        assertTrue(CategoryEngine.canOverwrite("USER_RULE", CatSource.USER, isExplicitUserAction = true))

        // USER_RULE beats HISTORY and WORDLIST even for a word in the Kathmandu wordlist ("momo")
        val userRule = PhraseRule(phraseKey = "momo", categoryId = "social_fun.outings", source = "USER_RULE")
        val history = listOf(
            Entry(id = "h1", date = "2026-12-01", type = "expense", amount = 180.0, note = "momo", categoryId = "eat_out.khaja", catSource = "USER", catSure = true)
        )
        val res = CategoryEngine.classifyOffline("momo", mapOf("momo" to userRule), history)
        assertEquals("social_fun.outings", res.categoryId)
        assertEquals(CatSource.USER_RULE, res.source)
    }

    @Test
    fun userChoicesSurviveHistoryResortAndNeverAlterAmountDateOrDescription() {
        val userLocked = Entry(
            id = "u1",
            date = "2026-12-10",
            type = "expense",
            amount = 250.0,
            category = "Social and fun",
            subcategory = "Outings",
            categoryId = "social_fun.outings",
            catSource = "USER",
            catSure = true,
            note = "Momo with friends"
        )
        val legacyRow = Entry(
            id = "leg1",
            date = "2026-12-11",
            type = "expense",
            amount = 180.0,
            category = "Miscellaneous",
            subcategory = "Uncategorized",
            categoryId = "unsorted",
            catSource = "LEGACY",
            catSure = true,
            note = "Pathao to office"
        )

        val preview = CategoryEngine.planHistoryResort(listOf(userLocked, legacyRow), emptyMap())

        // USER-locked entry MUST NOT appear in re-sort preview
        assertTrue(preview.none { it.entryId == "u1" })

        // LEGACY entry IS cleanly re-sorted to transport.ride_hail while preserving exact date, amount, and note
        val reSorted = preview.firstOrNull { it.entryId == "leg1" }
        assertTrue(reSorted != null)
        assertEquals("transport.ride_hail", reSorted!!.newCategoryId)
        assertEquals("2026-12-11", reSorted.date)
        assertEquals(180.0, reSorted.amount, 0.001)
        assertEquals("Pathao to office", reSorted.note)

        // Applying WORDLIST result onto userLocked via applyIfAllowed must return userLocked completely unchanged
        val attempt = CategoryEngine.applyIfAllowed(
            userLocked,
            CategoryEngine.classifyOffline(userLocked.note, emptyMap(), emptyList())
        )
        assertEquals("social_fun.outings", attempt.categoryId)
        assertEquals("USER", attempt.catSource)
        assertEquals(250.0, attempt.amount, 0.001)
        assertEquals("2026-12-10", attempt.date)
        assertEquals("Momo with friends", attempt.note)
    }

    @Test
    fun similarPastEntriesFinderSkipsUserLockedRowsAndMatchesLowerPrecedenceRows() {
        val target = Entry(id = "e1", date = "2026-12-18", type = "expense", amount = 45.0, note = "Milk chiya", categoryId = "eat_out.chiya_coffee", catSource = "USER")
        val similarLegacy = Entry(id = "e2", date = "2026-12-12", type = "expense", amount = 40.0, note = "milk tea", categoryId = "unsorted", catSource = "LEGACY")
        val similarUserLocked = Entry(id = "e3", date = "2026-12-14", type = "expense", amount = 50.0, note = "milk tea", categoryId = "social_fun.outings", catSource = "USER")
        val unrelated = Entry(id = "e4", date = "2026-12-15", type = "expense", amount = 500.0, note = "Scooter fuel", categoryId = "transport.fuel", catSource = "WORDLIST")

        val similar = CategoryEngine.findSimilarPastEntries(
            targetEntry = target,
            allEntries = listOf(target, similarLegacy, similarUserLocked, unrelated),
            newCategoryId = "eat_out.chiya_coffee"
        )
        assertEquals(listOf("e2"), similar.map { it.id })
    }

    @Test
    fun legacyCategoryMappingCoversV1CategoriesCleanly() {
        assertEquals("home_food.protein", CategoryEngine.mapLegacyToCategoryId("Groceries", "Meat & Protein"))
        assertEquals("eat_out.chiya_coffee", CategoryEngine.mapLegacyToCategoryId("Food & Dining", "Tea & Coffee"))
        assertEquals("home_bills.rent", CategoryEngine.mapLegacyToCategoryId("Housing & Utilities", "Rent"))
        assertEquals("transport.fuel", CategoryEngine.mapLegacyToCategoryId("Transport", "Fuel"))
        assertEquals("admin_learning.fees_docs", CategoryEngine.mapLegacyToCategoryId("Finance & Fees", "IPO/ASBA Fees"))
        assertEquals("unsorted", CategoryEngine.mapLegacyToCategoryId("Miscellaneous", "Uncategorized"))
    }
}
