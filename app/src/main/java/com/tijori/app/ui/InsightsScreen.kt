@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

@Composable
fun InsightsScreen(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val rentLedger by vm.rentLedger.collectAsState()
    val kitchen by vm.kitchen.collectAsState()
    val v2Map by vm.analystV2Docs.collectAsState()
    val isRegen by vm.isRegeneratingInsight.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()
    val context = LocalContext.current

    var period by remember { mutableStateOf("daily") }
    var inspectingCard by remember { mutableStateOf<Pair<AnalystCard, FactsBundle>?>(null) }

    val bundle = remember(period, entries, rentLedger, kitchen, v2Map) {
        vm.buildFacts(period)
    }
    val doc = remember(period, v2Map, bundle) {
        v2Map[period] ?: AnalystV2.buildTemplateFallback(bundle)
    }

    fun executeAction(action: String, card: AnalystCard) {
        when (action) {
            "MARK_RENT_PAID" -> vm.openRentTab()
            "PAY_CARD" -> vm.openPayCc()
            "PLAN_MEAL" -> vm.selectKitchenTab(KitchenTab.Chef)
            "DRAFT_REMINDER" -> {
                val recId = card.factIds.firstOrNull { it.startsWith("receivable_") }
                val fact = recId?.let { bundle.byId(it) }
                if (fact != null) {
                    val alias = fact.values["personAlias"] as? String ?: ""
                    val name = bundle.personAliasToReal[alias] ?: alias
                    val amt = (fact.values["amount"] as? Number)?.toDouble() ?: 0.0
                    val msg = "Hey $name, quick reminder about ${fmtRs(amt)} pending on our split/lending whenever convenient."
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Tijori reminder", msg))
                    vm.showMessage("Copied reminder for $name")
                } else {
                    vm.openPeopleTab()
                }
            }
            "OPEN_ENTRIES" -> inspectingCard = card to bundle
            else -> inspectingCard = card to bundle
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Insights", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
            Surface(
                onClick = { if (!isRegen) vm.regenerateInsight(period) },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.SurfaceV2
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isRegen) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = TijoriColors.Free)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.Free, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = if (isRegen) "Updating…" else "Refresh",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.Ink
                    )
                }
            }
        }

        // Period Switcher (Daily | Weekly | Monthly)
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = TijoriColors.SurfaceV2,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(3.dp)) {
                listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly").forEach { (key, lbl) ->
                    val active = period == key
                    val bg by animateColorAsState(
                        targetValue = if (active) TijoriColors.SegActive else TijoriColors.SurfaceV2,
                        animationSpec = tween(180),
                        label = "insBg$key"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .clickable { period = key }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) TijoriColors.Ink else TijoriColors.TextDim
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = period,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "insightsTab"
        ) { activePeriod ->
            when (activePeriod) {
                "weekly" -> WeeklyInsightsContent(
                    bundle = bundle,
                    doc = doc,
                    entries = entries,
                    hidden = hidden,
                    onCardTap = { c -> inspectingCard = c to bundle },
                    onCardAction = { a, c -> executeAction(a, c) }
                )
                "monthly" -> MonthlyInsightsContent(
                    bundle = bundle,
                    doc = doc,
                    entries = entries,
                    hidden = hidden,
                    onCardTap = { c -> inspectingCard = c to bundle },
                    onCardAction = { a, c -> executeAction(a, c) }
                )
                else -> DailyInsightsContent(
                    bundle = bundle,
                    doc = doc,
                    entries = entries,
                    hidden = hidden,
                    onMarkRentPaid = { vm.openRentTab() },
                    onPayCard = { vm.openPayCc() },
                    onDraftReminder = { c -> executeAction("DRAFT_REMINDER", c) },
                    onLaterFact = { fid -> vm.dismissInsightFact(fid) },
                    onCardTap = { c -> inspectingCard = c to bundle }
                )
            }
        }

        // Collapsible Debug detail (shows fallback routing trace ONLY here per Section 1)
        var openDebug by remember(period) { mutableStateOf(false) }
        val diag = remember(doc.generatedAt, period) { vm.repo.getLastAiDiagnostic() }
        DebugDetailRow(
            expanded = openDebug,
            onToggle = { openDebug = !openDebug },
            model = doc.model,
            isTemplate = doc.isTemplateFallback,
            diag = diag,
            generatedAt = doc.generatedAt,
            onResetHidden = { vm.resetDismissedInsights() }
        )

        Spacer(Modifier.height(84.dp))
    }

    // Progressive Disclosure Bottom Sheet (Tap card -> reasoning + "Show entries" + Not useful / Don't show again)
    inspectingCard?.let { (card, cardBundle) ->
        EvidenceSheet(
            card = card,
            bundle = cardBundle,
            allEntries = entries,
            hidden = hidden,
            onDismiss = { inspectingCard = null },
            onAction = {
                inspectingCard = null
                executeAction(card.action, card)
            },
            onNotUseful = {
                card.factIds.firstOrNull()?.let { vm.dismissInsightFact(it) }
                inspectingCard = null
            },
            onDontShowKindAgain = {
                card.factIds.firstOrNull()?.let { fid ->
                    cardBundle.byId(fid)?.kind?.let { vm.dismissInsightKind(it) }
                }
                inspectingCard = null
            }
        )
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * DAILY: "Does anything need me?" (NeedsYouStack -> TijoriShelf -> 14-day DayStrip)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
private fun DailyInsightsContent(
    bundle: FactsBundle,
    doc: AnalystV2Doc,
    entries: List<Entry>,
    hidden: Boolean,
    onMarkRentPaid: () -> Unit,
    onPayCard: () -> Unit,
    onDraftReminder: (AnalystCard) -> Unit,
    onLaterFact: (String) -> Unit,
    onCardTap: (AnalystCard) -> Unit
) {
    val shelf = bundle.byId("tijori_shelf")
    val freeCash = (shelf?.values?.get("freeCash") as? Number)?.toDouble() ?: 0.0
    val unpaidRent = (shelf?.values?.get("unpaidRent") as? Number)?.toDouble() ?: 0.0
    val cardDue = (shelf?.values?.get("cardOutstanding") as? Number)?.toDouble() ?: 0.0
    val owedToUser = (shelf?.values?.get("owedToUser") as? Number)?.toDouble() ?: 0.0

    val rentFact = bundle.byId("rent_unpaid")
    val cardFact = bundle.byId("card_due")
    val overdueRec = bundle.byKind(FactKind.RECEIVABLE)
        .firstOrNull { ((it.values["daysOverdue"] as? Number)?.toInt() ?: 0) >= 14 }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (bundle.isQuietDay) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Quiet day", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                Text("Nothing spent today and no pending dues.", fontSize = 13.5.sp, color = TijoriColors.TextDim)
            }
        } else {
            NeedsYouStack(
                bundle = bundle,
                rentFact = rentFact,
                cardFact = cardFact,
                overdueRec = overdueRec,
                hidden = hidden,
                onMarkRentPaid = onMarkRentPaid,
                onPayCard = onPayCard,
                onDraftReminder = { fid ->
                    onDraftReminder(AnalystCard(type = "DECISION", factIds = listOf(fid), action = "DRAFT_REMINDER"))
                },
                onLater = onLaterFact
            )
        }

        // Signature Tijori Shelf directly on #000000 black (no outer box!)
        TijoriShelf(
            freeCash = freeCash,
            unpaidRent = unpaidRent,
            cardDue = cardDue,
            owedToUser = owedToUser,
            hidden = hidden
        )

        // Last 14 days strip directly on #000000 black
        DayStrip(entries = entries, hidden = hidden)

        // Optional remaining Daily AI card (max 2 total, excluding already-shown obligations)
        val extraCards = doc.cards.filter { c ->
            c.factIds.none { it == "rent_unpaid" || it == "card_due" || it == overdueRec?.id }
        }.take(2)
        if (extraCards.isNotEmpty() && !bundle.isQuietDay) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Worth a look", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextDim)
                extraCards.forEach { card ->
                    DecisionCard(
                        card = card,
                        bundle = bundle,
                        hidden = hidden,
                        onTap = { onCardTap(card) },
                        onPrimaryAction = { onCardTap(card) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NeedsYouStack(
    bundle: FactsBundle,
    rentFact: InsightFact?,
    cardFact: InsightFact?,
    overdueRec: InsightFact?,
    hidden: Boolean,
    onMarkRentPaid: () -> Unit,
    onPayCard: () -> Unit,
    onDraftReminder: (String) -> Unit,
    onLater: (String) -> Unit
) {
    val hasAny = rentFact != null || overdueRec != null || cardFact != null
    if (!hasAny) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Needs you", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextDim)

        rentFact?.let { rf ->
            val amt = (rf.values["amount"] as? Number)?.toDouble() ?: 0.0
            val months = (rf.values["months"] as? List<*>)?.joinToString(", ") { it.toString() }.orEmpty()
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Rent: $months", fontSize = 14.sp, color = TijoriColors.TextDim)
                    Text(
                        fmtRs(amt, hidden),
                        style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.Committed
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = onMarkRentPaid,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Mark paid", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { onLater(rf.id) }) {
                            Text("Later", fontSize = 13.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
            }
        }

        overdueRec?.let { rec ->
            val alias = rec.values["personAlias"] as? String ?: ""
            val name = bundle.personAliasToReal[alias] ?: alias
            val amt = (rec.values["amount"] as? Number)?.toDouble() ?: 0.0
            val days = (rec.values["daysOverdue"] as? Number)?.toInt() ?: 0
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("$name owes ${fmtRs(amt, hidden)}", style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Owed)
                    Text("$days days", fontSize = 13.sp, color = TijoriColors.TextDim)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { onDraftReminder(rec.id) },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.SegActive, contentColor = TijoriColors.Ink),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Draft reminder", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        TextButton(onClick = { onLater(rec.id) }) {
                            Text("Later", fontSize = 13.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
            }
        }

        if (rentFact == null && overdueRec == null && cardFact != null) {
            val amt = (cardFact.values["amount"] as? Number)?.toDouble() ?: 0.0
            val count = (cardFact.values["itemCount"] as? Number)?.toInt() ?: 0
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Credit card · $count unpaid charges", fontSize = 14.sp, color = TijoriColors.TextDim)
                    Text(
                        fmtRs(amt, hidden),
                        style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.Committed
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = onPayCard,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Pay card", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { onLater(cardFact.id) }) {
                            Text("Later", fontSize = 13.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TijoriShelf(
    freeCash: Double,
    unpaidRent: Double,
    cardDue: Double,
    owedToUser: Double,
    hidden: Boolean
) {
    val cd = "Tijori shelf: ${fmtRs(freeCash, hidden)} free, ${fmtRs(unpaidRent, hidden)} rent, ${fmtRs(cardDue, hidden)} card, ${fmtRs(owedToUser, hidden)} owed to you"
    Column(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = cd },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text("Yours after dues", fontSize = 13.5.sp, color = TijoriColors.TextDim)
            Text(
                fmtRs(freeCash, hidden),
                style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = TijoriColors.Ink
            )
        }

        Canvas(modifier = Modifier.fillMaxWidth().height(12.dp)) {
            val free = max(0.0, freeCash)
            val rent = max(0.0, unpaidRent)
            val card = max(0.0, cardDue)
            val total = free + rent + card
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            if (total <= 0.5) {
                drawRoundRect(TijoriColors.SurfaceAlt, cornerRadius = r)
                return@Canvas
            }
            val segs = mutableListOf<Pair<Double, Color>>()
            if (free > 0.5) segs.add(free to TijoriColors.Free)
            if (rent > 0.5) segs.add(rent to TijoriColors.Committed)
            if (card > 0.5) segs.add(card to TijoriColors.Due)

            val gap = 3.dp.toPx()
            val minSeg = 6.dp.toPx() // Spec: minimum width 6dp so small segments stay visible!
            val usable = size.width - gap * (segs.size - 1).coerceAtLeast(0)
            val widths = segs.map { (v, _) -> max(minSeg, ((v / total) * usable).toFloat()) }.toMutableList()
            val sumW = widths.sum()
            if (sumW > usable && sumW > 0f) {
                val sc = usable / sumW
                for (i in widths.indices) widths[i] *= sc
            }
            var x = 0f
            for (i in segs.indices) {
                drawRoundRect(
                    color = segs[i].second,
                    topLeft = Offset(x, 0f),
                    size = Size(widths[i], size.height),
                    cornerRadius = r
                )
                x += widths[i] + gap
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("free ${fmtRs(freeCash, hidden)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Free)
            if (unpaidRent > 0.5) {
                Text("rent ${fmtRs(unpaidRent, hidden)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Committed)
            }
            if (cardDue > 0.5) {
                Text("card ${fmtRs(cardDue, hidden)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Due)
            }
        }

        if (owedToUser > 0.5) {
            Text(
                "+ ${fmtRs(owedToUser, hidden)} owed to you",
                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                color = TijoriColors.Owed
            )
        }
    }
}

@Composable
private fun DayStrip(entries: List<Entry>, hidden: Boolean) {
    val today = LocalDate.now()
    val deduped = remember(entries) {
        FinanceEngine.dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
    }
    val byDay = remember(deduped) { deduped.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } } }
    val days14 = remember(byDay, today) {
        (13 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d to (byDay[d.toString()] ?: 0.0)
        }
    }
    val maxDay = max(500.0, days14.maxOfOrNull { it.second } ?: 500.0)
    val todaySpend = days14.lastOrNull()?.second ?: 0.0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Last 14 days spending strip, today ${fmtRs(todaySpend, hidden)}" },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Last 14 days", fontSize = 13.sp, color = TijoriColors.TextDim)
            Text("today ${fmtRs(todaySpend, hidden)}", style = TabularNumStyle.copy(fontSize = 12.5.sp), color = TijoriColors.Ink)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(34.dp)) {
            val count = days14.size
            val slotW = size.width / count
            val barW = (slotW * 0.45f).coerceAtLeast(4.dp.toPx())
            days14.forEachIndexed { idx, (_, amt) ->
                val cx = idx * slotW + slotW / 2f
                val isToday = idx == count - 1
                if (amt <= 0.5) {
                    drawRoundRect(
                        color = if (isToday) TijoriColors.Free else TijoriColors.SurfaceAlt,
                        topLeft = Offset(cx - barW / 2f, size.height - 4.dp.toPx()),
                        size = Size(barW, 3.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                } else {
                    val frac = (amt / maxDay).toFloat().coerceIn(0.15f, 1f)
                    val h = size.height * frac
                    val col = when {
                        isToday -> TijoriColors.Ink
                        frac > 0.7f -> TijoriColors.Committed
                        else -> TijoriColors.Free
                    }
                    drawRoundRect(
                        color = col,
                        topLeft = Offset(cx - barW / 2f, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * WEEKLY: "What did my habits do?" (Spend + Food money + HabitDots + Pager Cards)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
private fun WeeklyInsightsContent(
    bundle: FactsBundle,
    doc: AnalystV2Doc,
    entries: List<Entry>,
    hidden: Boolean,
    onCardTap: (AnalystCard) -> Unit,
    onCardAction: (String, AnalystCard) -> Unit
) {
    val spendFact = bundle.byId("period_spend")
    val weekSpend = (spendFact?.values?.get("amount") as? Number)?.toDouble() ?: 0.0
    val baseValid = spendFact?.values?.get("baselineValid") as? Boolean ?: false
    val deltaPct = (spendFact?.values?.get("deltaPct") as? Number)?.toInt()

    val foodFact = bundle.byId("food_split")
    val homeFood = (foodFact?.values?.get("homeSpend") as? Number)?.toDouble() ?: 0.0
    val outFood = (foodFact?.values?.get("outsideSpend") as? Number)?.toDouble() ?: 0.0
    val habits = bundle.byKind(FactKind.HABIT)

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // Week hero directly on black
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("This week", fontSize = 14.sp, color = TijoriColors.TextDim)
                Text(
                    fmtRs(weekSpend, hidden),
                    style = TabularNumStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                    color = TijoriColors.Ink
                )
            }
            if (baseValid && deltaPct != null) {
                val txt = when {
                    deltaPct < 0 -> "${abs(deltaPct)}% below a usual week"
                    deltaPct > 0 -> "$deltaPct% above a usual week"
                    else -> "Right on a usual week"
                }
                Text(txt, fontSize = 13.sp, color = if (deltaPct <= 0) TijoriColors.Free else TijoriColors.Committed)
            }
        }

        // Food money proportional bars directly on black
        if (homeFood + outFood > 0.5) {
            val maxF = max(homeFood, outFood).coerceAtLeast(1.0)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Food money", fontSize = 13.sp, color = TijoriColors.TextDim)
                SimpleMetricBarRow("home", homeFood, maxF, TijoriColors.Free, hidden)
                SimpleMetricBarRow("outside", outFood, maxF, TijoriColors.Committed, hidden)
            }
        }

        // HabitDots (M T W T F S S)
        HabitDots(habits = habits)

        // Swipeable DecisionCards in HorizontalPager (max 4)
        if (doc.cards.isNotEmpty()) {
            CardPagerSection(
                title = "Worth a look",
                cards = doc.cards.take(4),
                bundle = bundle,
                hidden = hidden,
                onTap = onCardTap,
                onAction = onCardAction
            )
        }
    }
}

@Composable
private fun SimpleMetricBarRow(
    label: String,
    amount: Double,
    maxAmount: Double,
    barColor: Color,
    hidden: Boolean
) {
    val frac = (amount / maxAmount).toFloat().coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "$label ${fmtRs(amount, hidden)}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(label, fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.width(74.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(TijoriColors.SurfaceV2)
        ) {
            if (frac > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(frac.coerceAtLeast(0.04f))
                        .clip(RoundedCornerShape(999.dp))
                        .background(barColor)
                )
            }
        }
        Text(
            fmtRs(amount, hidden),
            style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = TijoriColors.Ink
        )
    }
}

@Composable
private fun HabitDots(habits: List<InsightFact>) {
    if (habits.isEmpty()) return
    val letters = listOf("M", "T", "W", "T", "F", "S", "S")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Repeats", fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                letters.forEach { ch ->
                    Text(ch, fontSize = 10.5.sp, color = TijoriColors.TextDim, modifier = Modifier.width(12.dp))
                }
            }
        }
        habits.forEach { h ->
            val phrase = h.values["phrase"] as? String ?: ""
            val count = (h.values["count"] as? Number)?.toInt() ?: 0
            val dots = (h.values["weekDots"] as? List<*>)?.map { it == true } ?: List(7) { false }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "$phrase repeated $count times" },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = phrase,
                    fontSize = 13.5.sp,
                    color = TijoriColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${count}x",
                    style = TabularNumStyle.copy(fontSize = 12.sp),
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(end = 10.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (i in 0..6) {
                        val hit = dots.getOrNull(i) == true
                        Box(
                            modifier = Modifier
                                .size(if (hit) 8.dp else 4.dp)
                                .clip(CircleShape)
                                .background(if (hit) TijoriColors.Free else TijoriColors.SurfaceAlt)
                        )
                    }
                }
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * MONTHLY: "Where did it go, and what was unusual?"
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
private fun MonthlyInsightsContent(
    bundle: FactsBundle,
    doc: AnalystV2Doc,
    entries: List<Entry>,
    hidden: Boolean,
    onCardTap: (AnalystCard) -> Unit,
    onCardAction: (String, AnalystCard) -> Unit
) {
    val today = LocalDate.now()
    val monthName = today.month.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
    val spendFact = bundle.byId("period_spend")
    val inc = (spendFact?.values?.get("income") as? Number)?.toDouble() ?: 0.0
    val outAll = (spendFact?.values?.get("amount") as? Number)?.toDouble() ?: 0.0
    val kept = inc - outAll

    val oneOffFacts = bundle.byKind(FactKind.ONE_OFF)
    val oneOffIds = remember(oneOffFacts) { oneOffFacts.flatMap { it.evidence }.toSet() }

    var everydayOnly by remember { mutableStateOf(false) }
    var useBsCalendar by remember { mutableStateOf(false) }

    val curYm = today.toString().take(7)
    val monthExp = remember(entries, curYm, everydayOnly, oneOffIds) {
        FinanceEngine.dedupeSplitGroups(entries)
            .filter { (it.type == "expense" || it.type == "split") && it.date.startsWith(curYm) && it.date <= today.toString() }
            .filter { !everydayOnly || it.id !in oneOffIds }
    }
    val categoryTotals = remember(monthExp) {
        monthExp.groupBy { it.category }
            .mapValues { (_, l) -> l.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // Month In / Out / Kept directly on black
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$monthName so far", fontSize = 14.sp, color = TijoriColors.TextDim)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MonthSummaryStat("In", inc, TijoriColors.Free, hidden)
                MonthSummaryStat("Out", outAll, TijoriColors.Ink, hidden)
                MonthSummaryStat("Kept", kept, if (kept >= 0) TijoriColors.Free else TijoriColors.Due, hidden)
            }
        }

        // [Everyday | All] toggle + CategoryBars
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Where it went", fontSize = 13.sp, color = TijoriColors.TextDim)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(TijoriColors.SurfaceV2)
                        .padding(2.dp)
                ) {
                    listOf(true to "Everyday", false to "All").forEach { (isEv, lbl) ->
                        val active = everydayOnly == isEv
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) TijoriColors.SegActive else TijoriColors.SurfaceV2)
                                .clickable { everydayOnly = isEv }
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(lbl, fontSize = 11.5.sp, color = if (active) TijoriColors.Ink else TijoriColors.TextDim)
                        }
                    }
                }
            }

            if (categoryTotals.isEmpty()) {
                Text("No spend logged for this filter yet.", fontSize = 13.sp, color = TijoriColors.TextDim)
            } else {
                val maxCat = categoryTotals.maxOfOrNull { it.second }?.coerceAtLeast(1.0) ?: 1.0
                categoryTotals.forEach { (cat, amt) ->
                    SimpleMetricBarRow(cat, amt, maxCat, TijoriColors.Free, hidden)
                }
            }

            if (oneOffFacts.isNotEmpty()) {
                val summary = oneOffFacts.take(3).joinToString(", ") { f ->
                    val note = f.values["note"] as? String ?: ""
                    val amt = (f.values["amount"] as? Number)?.toDouble() ?: 0.0
                    "$note ${fmtRs(amt, hidden)}"
                }
                Text("One-offs: $summary", fontSize = 12.sp, color = TijoriColors.TextDim)
            }
        }

        // Spend calendar (7-column heatmap with BS / AD toggle)
        SpendHeatmap(
            entries = entries,
            useBs = useBsCalendar,
            onToggleCalendar = { useBsCalendar = !useBsCalendar }
        )

        // Swipeable DecisionCards (max 5)
        if (doc.cards.isNotEmpty()) {
            CardPagerSection(
                title = "Notes for $monthName",
                cards = doc.cards.take(5),
                bundle = bundle,
                hidden = hidden,
                onTap = onCardTap,
                onAction = onCardAction
            )
        }
    }
}

@Composable
private fun MonthSummaryStat(label: String, amount: Double, color: Color, hidden: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, color = TijoriColors.TextDim)
        Text(fmtRs(amount, hidden), style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = color)
    }
}

@Composable
private fun SpendHeatmap(
    entries: List<Entry>,
    useBs: Boolean,
    onToggleCalendar: () -> Unit
) {
    val today = LocalDate.now()
    val deduped = remember(entries) {
        FinanceEngine.dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" }
    }
    val byDay = remember(deduped) { deduped.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } } }

    // Build day cells for current AD month or current BS month
    val (calTitle, cells) = remember(today, byDay, useBs) {
        if (!useBs) {
            val ym = YearMonth.from(today)
            val title = "${today.month.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }} ${today.year}"
            val list = (1..ym.lengthOfMonth()).map { day ->
                val d = ym.atDay(day)
                Triple(day, byDay[d.toString()] ?: 0.0, d == today)
            }
            title to list
        } else {
            val curBs = NepaliCalendar.getNepaliDate(today)
            val title = "${curBs.monthName} ${curBs.year} BS"
            val list = mutableListOf<Triple<Int, Double, Boolean>>()
            var cursor = today.minusDays(35)
            val end = today.plusDays(35)
            while (!cursor.isAfter(end)) {
                val b = NepaliCalendar.getNepaliDate(cursor)
                if (b.year == curBs.year && b.month == curBs.month) {
                    list.add(Triple(b.day, byDay[cursor.toString()] ?: 0.0, cursor == today))
                }
                cursor = cursor.plusDays(1)
            }
            title to list
        }
    }
    val maxDay = max(500.0, cells.maxOfOrNull { it.second } ?: 500.0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Spend calendar heatmap for $calTitle" },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Spend calendar · $calTitle", fontSize = 13.sp, color = TijoriColors.TextDim)
            Surface(
                onClick = onToggleCalendar,
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.SurfaceV2
            ) {
                Text(if (useBs) "BS · switch AD" else "AD · switch BS", fontSize = 11.sp, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
        val rows = cells.chunked(7)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            rows.forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 0..6) {
                        val cell = row.getOrNull(i)
                        if (cell == null) {
                            Spacer(Modifier.weight(1f).height(26.dp))
                        } else {
                            val (dayNum, amt, isToday) = cell
                            val alpha = if (amt <= 0.5) 0f else (0.22f + 0.78f * (amt / maxDay).toFloat().coerceIn(0f, 1f))
                            val bg = if (amt <= 0.5) TijoriColors.SurfaceV2 else TijoriColors.Free.copy(alpha = alpha)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bg)
                                    .then(if (isToday) Modifier.border(1.dp, TijoriColors.Ink, RoundedCornerShape(6.dp)) else Modifier),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dayNum.toString(),
                                    style = TabularNumStyle.copy(fontSize = 10.5.sp),
                                    color = if (amt > maxDay * 0.5) TijoriColors.Bg else TijoriColors.TextDim
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * SHARED: Swipeable HorizontalPager DecisionCard + EvidenceSheet + DebugRow
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
private fun CardPagerSection(
    title: String,
    cards: List<AnalystCard>,
    bundle: FactsBundle,
    hidden: Boolean,
    onTap: (AnalystCard) -> Unit,
    onAction: (String, AnalystCard) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { cards.size })
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 13.sp, color = TijoriColors.TextDim)
            if (cards.size > 1) {
                Text("${pagerState.currentPage + 1} / ${cards.size}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.TextDim)
            }
        }
        HorizontalPager(
            state = pagerState,
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val card = cards[page]
            DecisionCard(
                card = card,
                bundle = bundle,
                hidden = hidden,
                onTap = { onTap(card) },
                onPrimaryAction = { onAction(card.action, card) }
            )
        }
    }
}

@Composable
private fun DecisionCard(
    card: AnalystCard,
    bundle: FactsBundle,
    hidden: Boolean,
    onTap: () -> Unit,
    onPrimaryAction: () -> Unit
) {
    val titleText = FactsEngine.renderPlaceholders(card.title, bundle, hidden)
    val bodyText = FactsEngine.renderPlaceholders(card.body, bundle, hidden)
    val accent = when (card.type) {
        "DECISION" -> TijoriColors.Committed
        "WIN" -> TijoriColors.Free
        "SWAP" -> TijoriColors.Owed
        else -> TijoriColors.TextDim
    }
    val actionLabel = when (card.action) {
        "MARK_RENT_PAID" -> "Mark paid"
        "DRAFT_REMINDER" -> "Draft reminder"
        "PAY_CARD" -> "Pay card"
        "PLAN_MEAL" -> "Open chef"
        "OPEN_ENTRIES" -> "Show entries"
        else -> ""
    }

    Surface(
        onClick = onTap,
        shape = RoundedCornerShape(18.dp),
        color = TijoriColors.SurfaceV2,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(card.type.lowercase(Locale.US).replaceFirstChar { it.uppercase() }, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accent)
            Text(titleText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
            if (bodyText.isNotBlank()) {
                Text(bodyText, fontSize = 13.5.sp, lineHeight = 19.sp, color = TijoriColors.TextDim)
            }
            if (actionLabel.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$actionLabel →",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Free,
                    modifier = Modifier.clickable(onClick = onPrimaryAction)
                )
            }
        }
    }
}

@Composable
private fun EvidenceSheet(
    card: AnalystCard,
    bundle: FactsBundle,
    allEntries: List<Entry>,
    hidden: Boolean,
    onDismiss: () -> Unit,
    onAction: () -> Unit,
    onNotUseful: () -> Unit,
    onDontShowKindAgain: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showEntries by remember { mutableStateOf(false) }

    val evidenceIds = remember(card, bundle) {
        card.factIds.flatMap { fid -> bundle.byId(fid)?.evidence.orEmpty() }.toSet()
    }
    val evidenceEntries = remember(evidenceIds, allEntries) {
        allEntries.filter { it.id in evidenceIds }
    }

    val titleText = FactsEngine.renderPlaceholders(card.title, bundle, hidden)
    val bodyText = FactsEngine.renderPlaceholders(card.body, bundle, hidden)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TijoriColors.SurfaceV2
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(titleText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
            if (bodyText.isNotBlank()) {
                Text(bodyText, fontSize = 14.sp, lineHeight = 20.sp, color = TijoriColors.TextDim)
            }

            if (evidenceEntries.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showEntries = !showEntries },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (showEntries) "Hide entries (${evidenceEntries.size})" else "Show entries (${evidenceEntries.size})",
                        color = TijoriColors.Ink
                    )
                }
                AnimatedVisibility(visible = showEntries) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        evidenceEntries.take(25).forEach { e ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TijoriColors.Bg)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(e.note.ifBlank { e.category }, fontSize = 13.sp, color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${e.date} · ${e.category} · ${e.account}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                }
                                Text(fmtRs(e.amount, hidden), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                            }
                        }
                    }
                }
            }

            if (card.action != "NONE" && card.action != "OPEN_ENTRIES") {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    val lbl = when (card.action) {
                        "MARK_RENT_PAID" -> "Mark paid"
                        "DRAFT_REMINDER" -> "Draft reminder"
                        "PAY_CARD" -> "Pay card"
                        "PLAN_MEAL" -> "Open kitchen chef"
                        else -> "Open"
                    }
                    Text(lbl, fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(color = TijoriColors.Hairline)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onNotUseful) {
                    Text("Not useful", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                }
                TextButton(onClick = onDontShowKindAgain) {
                    Text("Don't show this again", fontSize = 12.5.sp, color = TijoriColors.Due)
                }
            }
        }
    }
}

@Composable
private fun DebugDetailRow(
    expanded: Boolean,
    onToggle: () -> Unit,
    model: String,
    isTemplate: Boolean,
    diag: String,
    generatedAt: String,
    onResetHidden: () -> Unit
) {
    val rot by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "dbgRot")
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Debug detail", fontSize = 12.sp, color = TijoriColors.TextDim)
            Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp).rotate(rot))
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(),
            exit = shrinkVertically(tween(160)) + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TijoriColors.SurfaceV2)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Source: ${if (isTemplate) "offline template" else model}", fontSize = 11.5.sp, color = TijoriColors.Ink)
                if (diag.isNotBlank()) Text("Routing trace: $diag", fontSize = 11.sp, color = TijoriColors.TextDim)
                if (generatedAt.isNotBlank()) Text("Updated: ${generatedAt.take(19).replace("T", " ")} UTC", fontSize = 10.5.sp, color = TijoriColors.TextDim)
                TextButton(onClick = onResetHidden, contentPadding = PaddingValues(0.dp)) {
                    Text("Restore hidden cards", fontSize = 11.5.sp, color = TijoriColors.Free)
                }
            }
        }
    }
}
