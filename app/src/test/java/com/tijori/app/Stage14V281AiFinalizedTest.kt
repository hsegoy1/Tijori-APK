package com.tijori.app

import com.tijori.app.data.CatSource
import com.tijori.app.data.CategoryBatchClassifier
import com.tijori.app.data.CategoryEngine
import com.tijori.app.data.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage14V281AiFinalizedTest {

    @Test
    fun collectPendingBatchIncludesRecentUnsortedEvenIfPreviouslyStampedUserAndSkipsOlderThan14Days() {
        val entries = listOf(
            // Stuck Unsorted stamped USER within last 14 days -> MUST be picked up!
            Entry(
                id = "e1",
                date = "2026-12-26",
                type = "expense",
                amount = 540.0,
                category = "Unsorted",
                subcategory = "Unsorted",
                categoryId = "unsorted",
                catSource = CatSource.USER.name,
                catSure = true,
                account = "Bank",
                note = "Garden Pipe"
            ),
            // Unknown Nepali note within last 14 days -> MUST be picked up!
            Entry(
                id = "e2",
                date = "2026-12-20",
                type = "expense",
                amount = 30.0,
                category = "Unsorted",
                subcategory = "Unsorted",
                categoryId = "unsorted",
                catSource = CatSource.PENDING_LLM.name,
                catSure = false,
                account = "Bank",
                note = "bujha"
            ),
            // Older than 14 days -> MUST be skipped!
            Entry(
                id = "e_old",
                date = "2026-12-01",
                type = "expense",
                amount = 999.0,
                category = "Unsorted",
                subcategory = "Unsorted",
                categoryId = "unsorted",
                catSource = CatSource.PENDING_LLM.name,
                catSure = false,
                account = "Bank",
                note = "Very old item"
            )
        )

        val batch = CategoryBatchClassifier.collectPendingBatch(
            entries = entries,
            existingRules = emptyMap(),
            asOfDate = "2026-12-26",
            lookbackDays = 14
        )
        assertEquals(2, batch.size)
        val texts = batch.map { it.sampleDescription }.toSet()
        assertTrue("Garden Pipe" in texts)
        assertTrue("bujha" in texts)
        assertFalse("Very old item" in texts)
    }

    @Test
    fun finalizedEntriesAreSkippedUntilNoteChanges() {
        val garden = Entry(
            id = "e1",
            date = "2026-12-26",
            type = "expense",
            amount = 540.0,
            category = "Unsorted",
            subcategory = "Unsorted",
            categoryId = "unsorted",
            catSource = CatSource.LLM.name,
            catSure = false,
            account = "Bank",
            note = "bujha"
        )
        val finalizedMap = mapOf("e1" to CategoryEngine.normalizePhrase("bujha").key)

        // Exact same note -> skipped (no repetition!)
        assertFalse(
            CategoryBatchClassifier.isEntryEligibleForAi(
                e = garden,
                finalizedByEntry = finalizedMap,
                cutoffDateIso = "2026-12-12"
            )
        )

        // User edits note to clarify -> automatically becomes eligible again!
        val edited = garden.copy(note = "bhuja snacks")
        assertTrue(
            CategoryBatchClassifier.isEntryEligibleForAi(
                e = edited,
                finalizedByEntry = finalizedMap,
                cutoffDateIso = "2026-12-12"
            )
        )
    }
}
