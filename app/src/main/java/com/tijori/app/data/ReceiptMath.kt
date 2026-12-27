package com.tijori.app.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * Pure-JVM helpers for Main + Branch receipts and post-discount proportional pricing.
 * - Never keeps a separate "Discount / Voucher" branch.
 * - Scales item prices proportionally so sum(branches) == final printed bill total to the exact paisa.
 */
object ReceiptMath {

    private val DISCOUNT_KEYWORDS = listOf(
        "discount", "voucher", "coupon", "promo", "rebate", "cashback", "markdown", "savings"
    )

    fun isDiscountLike(note: String): Boolean {
        val l = note.trim().lowercase(Locale.US)
        if (l.isBlank()) return false
        return DISCOUNT_KEYWORDS.any { l.contains(it) }
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    /**
     * Reconciles raw scanned items against the final printed bill total:
     * 1. Strips negative rows and discount/voucher rows (folding them into the effective target total
     *    if no explicit printedGrandTotal was supplied).
     * 2. Proportionally scales remaining positive items so every item reflects its FINAL post-discount
     *    / post-tax price and their sum matches printedGrandTotal to the exact paisa.
     */
    fun reconcileFinalItemPrices(
        rawItems: List<QueuedReceiptItem>,
        printedGrandTotal: Double
    ): List<QueuedReceiptItem> {
        val discountSum = rawItems.filter { it.amount < 0.0 || isDiscountLike(it.note) }
            .sumOf { abs(it.amount) }
        val realItems = rawItems.filter { it.amount > 0.0 && !isDiscountLike(it.note) }
        if (realItems.isEmpty()) return emptyList()

        val grossSum = realItems.sumOf { it.amount }
        val target = when {
            printedGrandTotal > 0.0 -> round2(printedGrandTotal)
            discountSum > 0.0 -> round2((grossSum - discountSum).coerceAtLeast(0.01))
            else -> round2(grossSum)
        }

        if (target <= 0.0 || grossSum <= 0.0 || abs(grossSum - target) < 0.01) {
            return realItems.map { it.copy(amount = round2(it.amount)) }
        }

        val scale = target / grossSum
        val adjusted = realItems.map { item ->
            item.copy(amount = round2((item.amount * scale).coerceAtLeast(0.0)))
        }.toMutableList()

        // Put any 1-2 paisa rounding drift on the largest item so sum == target EXACTLY
        val diff = round2(target - adjusted.sumOf { it.amount })
        if (abs(diff) >= 0.01) {
            val maxIdx = adjusted.indices.maxByOrNull { adjusted[it].amount } ?: 0
            val fixedAmt = round2((adjusted[maxIdx].amount + diff).coerceAtLeast(0.0))
            adjusted[maxIdx] = adjusted[maxIdx].copy(amount = fixedAmt)
        }
        return adjusted
    }

    /**
     * Converts a list of EntryLineItems into a single Main Entry (or merges them into an existing Main).
     * When merging into a plain existing entry with no lineItems yet, promotes its original note+amount
     * to Branch #1 so nothing is lost.
     */
    fun mergeBranchesIntoMain(
        main: Entry,
        incoming: List<EntryLineItem>,
        newAccount: String? = null
    ): Entry {
        val cleanIncoming = incoming.filter { it.amount > 0.0 && it.note.isNotBlank() }
        if (cleanIncoming.isEmpty()) return main

        val baseBranches = if (!main.lineItems.isNullOrEmpty()) {
            main.lineItems
        } else if (main.amount > 0.0) {
            listOf(
                EntryLineItem(
                    id = "${main.id}_b0",
                    note = main.note.ifBlank { main.category },
                    amount = round2(main.amount),
                    category = main.category,
                    subcategory = main.subcategory,
                    categoryId = main.categoryId
                )
            )
        } else emptyList()

        val merged = (baseBranches + cleanIncoming).mapIndexed { idx, li ->
            li.copy(id = li.id.ifBlank { "${main.id}_b${idx + 1}" }, amount = round2(li.amount))
        }
        val newTotal = round2(merged.sumOf { it.amount })
        val distinctCats = merged.map { it.category }.distinct()
        val effectiveAccount = newAccount?.takeIf { it.isNotBlank() } ?: main.account

        return if (main.type == "split") {
            val theirShare = main.personShare ?: 0.0
            val myShare = round2((newTotal - theirShare).coerceAtLeast(0.0))
            main.copy(
                amount = myShare,
                totalAmount = newTotal,
                account = effectiveAccount,
                isMixed = distinctCats.size > 1,
                lineItems = merged,
                syncStatus = "PENDING"
            )
        } else {
            main.copy(
                amount = newTotal,
                account = effectiveAccount,
                isMixed = distinctCats.size > 1,
                lineItems = merged,
                syncStatus = "PENDING"
            )
        }
    }

    /**
     * Recalculates Main Entry fields from an edited branch list.
     * If all branches are removed, clears lineItems to null while leaving amount as-is.
     */
    fun applyEditedBranches(main: Entry, branches: List<EntryLineItem>): Entry {
        val clean = branches.filter { it.amount > 0.0 && it.note.isNotBlank() }
        if (clean.isEmpty()) return main.copy(lineItems = null, isMixed = false)
        val total = round2(clean.sumOf { it.amount })
        val distinctCats = clean.map { it.category }.distinct()
        val primary = clean.maxByOrNull { it.amount } ?: clean.first()
        return if (main.type == "split") {
            val theirShare = main.personShare ?: 0.0
            main.copy(
                amount = round2((total - theirShare).coerceAtLeast(0.0)),
                totalAmount = total,
                isMixed = distinctCats.size > 1,
                lineItems = clean.mapIndexed { idx, li ->
                    li.copy(id = li.id.ifBlank { "${main.id}_b${idx + 1}" }, amount = round2(li.amount))
                }
            )
        } else {
            main.copy(
                amount = total,
                category = if (distinctCats.size == 1) primary.category else main.category,
                subcategory = if (distinctCats.size == 1) primary.subcategory else main.subcategory,
                categoryId = if (distinctCats.size == 1) primary.categoryId else main.categoryId,
                isMixed = distinctCats.size > 1,
                lineItems = clean.mapIndexed { idx, li ->
                    li.copy(id = li.id.ifBlank { "${main.id}_b${idx + 1}" }, amount = round2(li.amount))
                }
            )
        }
    }
}
