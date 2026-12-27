@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tijori.app.data.*
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
private fun KitchenTopHeader(
    title: String,
    subtitle: String,
    vm: TijoriViewModel,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                Text(".", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
            }
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 11.5.sp, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (trailing != null) trailing()
            TijoriSpaceHeaderActions(vm = vm, isKitchen = true)
        }
    }
}

@Composable
private fun GearBadgeChips(badges: List<String>) {
    val clean = badges.filter { it.isNotBlank() }.take(2)
    if (clean.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        clean.forEach { tag ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.SurfaceAlt,
                modifier = Modifier.border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(999.dp))
            ) {
                Text(
                    tag,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = TijoriColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickFridgeCheckCard(
    items: List<PantryItem>,
    onConfirm: (stillHave: List<String>, gone: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val preview = remember(items) { items.filter { it.fillLevel != "EMPTY" && it.isPerishable }.take(5) }
    if (preview.isEmpty()) return
    val goneIds = remember(preview) { mutableStateListOf<String>() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = TijoriColors.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, TijoriColors.CardStrokeWarm, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.Kitchen, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(16.dp))
                    Text("Quick Fridge Check", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                }
            }
            Text("Tap anything already finished so Tonight stays accurate:", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                preview.forEach { it ->
                    val isGone = it.id in goneIds
                    Surface(
                        onClick = { if (isGone) goneIds.remove(it.id) else goneIds.add(it.id) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (isGone) TijoriColors.DueSoft else TijoriColors.AccentSoft,
                        modifier = Modifier.border(
                            1.dp,
                            if (isGone) TijoriColors.DueBorder else TijoriColors.CardStrokeMint,
                            RoundedCornerShape(999.dp)
                        )
                    ) {
                        Text(
                            if (isGone) "✕ ${it.name}" else "✓ ${it.name}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isGone) TijoriColors.Due else TijoriColors.Free,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Button(
                onClick = {
                    val still = preview.map { it.id }.filterNot { it in goneIds }
                    onConfirm(still, goneIds.toList())
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(38.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Text(
                    if (goneIds.isEmpty()) "All Still There" else "Mark ${goneIds.size} Gone",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 1: TONIGHT (Answers "What do I cook tonight?" in 5 seconds)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenTonightScreen(vm: TijoriViewModel) {
    val kitchen by vm.kitchen.collectAsState()
    val entries by vm.entries.collectAsState()
    val groceryDrafts by vm.groceryDrafts.collectAsState()
    val isRefreshing by vm.isRefreshingTonight.collectAsState()
    val canUndo by vm.canUndoKitchen.collectAsState()
    val queuedSnaps by vm.queuedMealSnaps.collectAsState()

    val todayStr = remember { KitchenEngine.effectiveMealDateIso() }
    val today = remember(todayStr) { runCatching { LocalDate.parse(todayStr) }.getOrElse { LocalDate.now() } }
    val todayLogs = remember(kitchen.mealLogs, todayStr) { kitchen.mealLogs.filter { it.date == todayStr } }
    val kcalEaten = todayLogs.sumOf { it.kcal }
    val protEaten = todayLogs.sumOf { it.proteinG }
    val kcalTarget = kitchen.profile.dailyKcalTarget.coerceAtLeast(1000)
    val protTarget = kitchen.profile.dailyProteinTarget.coerceAtLeast(50)

    val monthStart = today.withDayOfMonth(1).toString()
    val windowDays = today.dayOfMonth.coerceAtLeast(1)
    val roi = remember(entries, kitchen.mealLogs, kitchen.shopItems, kitchen.priceHistory, todayStr) {
        FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = windowDays, asOfDate = todayStr)
    }

    val expiringAlerts = remember(kitchen.items, today) { KitchenEngine.computeExpiringSoon(kitchen.items, today) }
    val prepNudges = remember(kitchen.zones, kitchen.items, kitchen.mealPlan, todayStr) {
        KitchenEngine.computeThawAndPrepNudges(kitchen, todayStr)
    }
    val tonightOptions = remember(kitchen.tonightOptions, kitchen.tonightOptionsDate, kitchen.savedDishes, kitchen.items, todayStr) {
        KitchenEngine.computeTonightOptions(kitchen, todayStr)
    }
    val showFridgeCheck = remember(kitchen.lastFridgeCheckDate, kitchen.dismissedFridgeCheckDate, kitchen.items, today) {
        KitchenEngine.shouldShowQuickFridgeCheck(kitchen.lastFridgeCheckDate, kitchen.dismissedFridgeCheckDate, kitchen.items, today)
    }

    var showAddUsual by remember { mutableStateOf(false) }
    var showWeightDialog by remember { mutableStateOf(false) }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { vm.refreshTonightOptions("Refresh Tonight's 3 solo dinner options using expiring items first") },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = TijoriDimens.BottomNavClearance + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            KitchenTopHeader(
                title = "Tonight",
                subtitle = "Home ~7 PM · Solo 1-person · ${today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}",
                vm = vm,
                trailing = {
                    if (canUndo) {
                        Surface(
                            onClick = { vm.undoDelete() },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.KitchenSoft,
                            modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = TijoriColors.KitchenAccent, modifier = Modifier.size(13.dp))
                                Text("Undo", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent)
                            }
                        }
                    }
                }
            )

            if (queuedSnaps.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = TijoriColors.Surface,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${queuedSnaps.size} queued meal photo${if (queuedSnaps.size == 1) "" else "s"} waiting for AI",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.KitchenAccent
                        )
                        queuedSnaps.take(3).forEach { snap ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${snap.hint.ifBlank { "Meal snap" }} · ${snap.status}",
                                    fontSize = 11.5.sp,
                                    color = if (snap.status == "FAILED") TijoriColors.Due else TijoriColors.TextDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (snap.status == "FAILED") {
                                        TextButton(onClick = { vm.retryQueuedMealSnap(snap.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                            Text("Retry", fontSize = 11.sp, color = TijoriColors.KitchenAccent)
                                        }
                                    }
                                    TextButton(onClick = { vm.removeQueuedMealSnap(snap.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                        Text("Remove", fontSize = 11.sp, color = TijoriColors.TextDim)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1. Compact Daily Fuel Card (Calories + Protein + Home vs. Outside Spend)
            KitchenHeroSurface(
                topColor = TijoriColors.KitchenGradTop,
                bottomColor = TijoriColors.KitchenGradBot,
                borderColor = TijoriColors.CardStrokeWarm
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(TijoriColors.KitchenSoft)
                                .border(1.dp, TijoriColors.KitchenBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Bolt, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(17.dp))
                        }
                        Text("Daily Fuel", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Text(
                            "${(kcalTarget - kcalEaten).coerceAtLeast(0)} kcal left",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.KitchenAccent,
                            style = TabularNumStyle,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MacroProgressTrack(
                        label = "Calories",
                        current = kcalEaten,
                        target = kcalTarget,
                        unit = "",
                        accent = TijoriColors.KitchenAccent,
                        modifier = Modifier.weight(1f)
                    )
                    MacroProgressTrack(
                        label = "Protein",
                        current = protEaten,
                        target = protTarget,
                        unit = "g",
                        accent = TijoriColors.Free,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = TijoriColors.Hairline)
                Spacer(Modifier.height(10.dp))
                HomeVsOutsideSplitBar(
                    homeRs = roi.grocerySpendRs,
                    outsideRs = roi.outsideSpendRs,
                    budgetRs = kitchen.profile.monthlyFoodBudgetRs
                )
            }

            // 2. Use-First & 9 PM Prep Strip (Expiring ALWAYS before prep reminders)
            if (expiringAlerts.isNotEmpty() || prepNudges.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        "USE FIRST & PREP",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = TijoriColors.TextDim,
                        letterSpacing = 0.8.sp
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        expiringAlerts.take(5).forEach { alert ->
                            val urgent = alert.daysLeft <= 2
                            Surface(
                                onClick = { vm.selectPantrySubTab(0); vm.selectKitchenTab(KitchenTab.Pantry) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (urgent) TijoriColors.DueSoft else TijoriColors.KitchenSoft,
                                modifier = Modifier.border(
                                    1.dp,
                                    if (urgent) TijoriColors.DueBorder else TijoriColors.KitchenBorder,
                                    RoundedCornerShape(999.dp)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = if (urgent) TijoriColors.Due else TijoriColors.KitchenAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        alert.shortLabel,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (urgent) TijoriColors.Due else TijoriColors.TextBright,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        prepNudges.forEach { nudge ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.FreezerSoft,
                                modifier = Modifier.border(1.dp, TijoriColors.Freezer.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = TijoriColors.Freezer, modifier = Modifier.size(13.dp))
                                    Text(nudge, fontSize = 11.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Recent Finance Grocery Draft -> 1-tap jump to Pantry restock
            groceryDrafts.firstOrNull()?.let { draft ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = TijoriColors.Surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, TijoriColors.CardStrokeMint, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Grocery spend detected", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                            Text(
                                "Rs. ${draft.amountRs.roundToInt()} · ${draft.candidateItems.take(3).joinToString(", ").ifBlank { draft.note }}",
                                fontSize = 11.5.sp,
                                color = TijoriColors.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        QuickIconPillButton(
                            label = "Restock",
                            icon = Icons.Rounded.AddShoppingCart,
                            bgColor = TijoriColors.AccentSoft,
                            contentColor = TijoriColors.Free,
                            borderColor = TijoriColors.CardStrokeMint,
                            onClick = {
                                if (draft.candidateItems.isNotEmpty()) {
                                    vm.restockFromReceiptItems(draft.candidateItems)
                                    vm.dismissGroceryDraft(draft.id)
                                } else {
                                    vm.selectPantrySubTab(0)
                                    vm.selectKitchenTab(KitchenTab.Pantry)
                                }
                            }
                        )
                    }
                }
            }

            // Quick Fridge Check (every 3 days)
            if (showFridgeCheck) {
                QuickFridgeCheckCard(
                    items = kitchen.items,
                    onConfirm = { still, gone -> vm.confirmQuickFridgeCheck(still, gone) },
                    onDismiss = { vm.dismissQuickFridgeCheck() }
                )
            }

            // 3. Tonight's 3 Options (<20 min active work)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tonight's 3 Options", fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    Text("Under 20 min active cook · Auto-deducts stock", fontSize = 11.sp, color = TijoriColors.TextDim)
                }
                Surface(
                    onClick = {
                        if (!isRefreshing) {
                            vm.refreshTonightOptions("Too tired / forgot to soak. Give me 3 effortless 15-minute zero-prep solo dinners (Air Fryer or 1-pan) from my active pantry.")
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = TijoriColors.KitchenAccent)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(13.dp))
                        }
                        Text("Too tired · 15m", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent, maxLines = 1)
                    }
                }
            }

            tonightOptions.forEachIndexed { idx, meal ->
                val badge = KitchenEngine.sanitizeGearBadge(meal.gearBadge, meal.gear)
                val cardBorder = if (idx == 0) TijoriColors.CardStrokeWarm else TijoriColors.CardStroke
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = TijoriColors.Surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, cardBorder, RoundedCornerShape(20.dp))
                        .clickable { vm.openCookMode(meal) }
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    if (idx == 0) listOf(Color(0xFF1F1C15), TijoriColors.Surface)
                                    else listOf(TijoriColors.SurfaceAlt, TijoriColors.Surface)
                                )
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CulinaryMedallion(title = meal.title, size = 40.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "${if (idx == 0) "Top Pick · " else ""}${meal.cookMinutes}m",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (idx == 0) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (meal.expiryRescue.isNotBlank()) {
                                        Text(
                                            "· Uses ${meal.expiryRescue}",
                                            fontSize = 10.5.sp,
                                            color = TijoriColors.Due,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    meal.title,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TijoriColors.TextBright,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            CompactKcalProteinPill(meal.kcal, meal.proteinG)
                        }

                        GearBadgeChips(badge)

                        if (meal.prepAhead.isNotBlank()) {
                            Text("Prep: ${meal.prepAhead}", fontSize = 11.5.sp, color = TijoriColors.Freezer)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickIconPillButton(
                                label = "Cook",
                                icon = Icons.Rounded.SoupKitchen,
                                bgColor = TijoriColors.SurfaceAlt,
                                contentColor = TijoriColors.TextBright,
                                borderColor = TijoriColors.CardStroke,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.openCookMode(meal) }
                            )
                            QuickIconPillButton(
                                label = "Cooked",
                                icon = Icons.Rounded.CheckCircle,
                                bgColor = TijoriColors.KitchenSolid,
                                contentColor = TijoriColors.Bg,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.logTonightMeal(meal, ateOutside = false) }
                            )
                        }
                    }
                }
            }

            // 4. 1-Tap "My Usuals" Strip
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("MY USUALS · 1-TAP LOG", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim, letterSpacing = 0.8.sp)
                    Text(
                        "+ Add",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.KitchenAccent,
                        modifier = Modifier.clickable { showAddUsual = true }.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(kitchen.usualMeals, key = { it.id }) { usual ->
                        Surface(
                            onClick = { vm.quickLogUsualMeal(usual) },
                            shape = RoundedCornerShape(16.dp),
                            color = TijoriColors.Surface,
                            modifier = Modifier.border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                CulinaryMedallion(title = usual.label, size = 26.dp)
                                Column {
                                    Text(usual.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, maxLines = 1)
                                    Text("${usual.kcal} kcal · ${usual.proteinG}g P", fontSize = 10.5.sp, color = TijoriColors.TextDim, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // 5. Logged Today
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Logged Today (${todayLogs.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                        Text(
                            "$kcalEaten kcal · ${protEaten}g P",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Free,
                            style = TabularNumStyle
                        )
                    }
                    if (todayLogs.isEmpty()) {
                        Text("Tap a Usual chip above, Cook on Tonight, or ask Kitchen Chat to log.", fontSize = 12.sp, color = TijoriColors.TextDim)
                    } else {
                        todayLogs.forEach { log ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TijoriColors.Bg)
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(log.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        buildString {
                                            append("${log.slot} · ${log.kcal} kcal · ${log.proteinG}g P")
                                            if (log.ateOutside) append(" · Outside")
                                            if (log.deductedItems.isNotEmpty()) append(" · Used ${log.deductedItems.take(2).joinToString(", ")}")
                                        },
                                        fontSize = 10.5.sp,
                                        color = TijoriColors.TextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { vm.deleteMealLog(log.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 6. Compact Weight Check-in
            Surface(
                onClick = { showWeightDialog = true },
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF152030)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MonitorWeight, contentDescription = null, tint = TijoriColors.Owed, modifier = Modifier.size(17.dp))
                        }
                        Column {
                            Text("Weight Check-in", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text(
                                "Target ${kitchen.profile.dailyKcalTarget} kcal · ${kitchen.profile.dailyProteinTarget}g P",
                                fontSize = 11.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                    }
                    Text(
                        "${"%.1f".format(kitchen.profile.weightKg)} kg",
                        style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.Owed
                    )
                }
            }
        }
    }

    if (showAddUsual) {
        var label by remember { mutableStateOf("") }
        var kcal by remember { mutableStateOf("250") }
        var prot by remember { mutableStateOf("12") }
        var slot by remember { mutableStateOf("Morning") }
        var outside by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddUsual = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Add My Usual", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Meal name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = kcal, onValueChange = { kcal = it.filter(Char::isDigit) }, label = { Text("kcal") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = prot, onValueChange = { prot = it.filter(Char::isDigit) }, label = { Text("Protein g") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Morning", "Lunch / Khaja", "Dinner").forEach { s ->
                            PantryFilterChip(label = s.substringBefore(" "), selected = slot == s, onClick = { slot = s })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Ate outside", fontSize = 12.5.sp, color = TijoriColors.Text)
                        Switch(checked = outside, onCheckedChange = { outside = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (label.isNotBlank()) {
                            vm.addUsualMeal(
                                UsualMeal(
                                    id = "us_${System.currentTimeMillis()}",
                                    label = label.trim(),
                                    slot = slot,
                                    kcal = kcal.toIntOrNull() ?: 200,
                                    proteinG = prot.toIntOrNull() ?: 10,
                                    ateOutside = outside
                                )
                            )
                            showAddUsual = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Add", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddUsual = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    if (showWeightDialog) {
        var wt by remember { mutableStateOf("%.1f".format(kitchen.profile.weightKg)) }
        AlertDialog(
            onDismissRequest = { showWeightDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Log Weight (kg)", color = TijoriColors.TextBright) },
            text = {
                OutlinedTextField(
                    value = wt,
                    onValueChange = { wt = it.filter { c -> c.isDigit() || c == '.' } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Current weight") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        wt.toDoubleOrNull()?.let { vm.logKitchenWeight(it) }
                        showWeightDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showWeightDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 3: SAVED (Offline Rotation + Cook Mode + Optional Weekly Shop Planner)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenSavedScreen(vm: TijoriViewModel) {
    val kitchen by vm.kitchen.collectAsState()
    val entries by vm.entries.collectAsState()
    val isPlanningShop by vm.isPlanningWeeklyShop.collectAsState()
    val weeklyShopPlan by vm.weeklyShopPlan.collectAsState()

    val today = remember { LocalDate.now() }
    val todayStr = remember { todayIso() }
    val roi = remember(entries, kitchen.mealLogs, kitchen.shopItems, kitchen.priceHistory, todayStr) {
        FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = today.dayOfMonth.coerceAtLeast(1), asOfDate = todayStr)
    }

    var filter by remember { mutableStateOf("All") }
    var editingDish by remember { mutableStateOf<SavedDish?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val dishes = remember(kitchen.savedDishes, filter) {
        val base = kitchen.savedDishes.ifEmpty { KitchenDefaults.DEFAULT_SAVED_DISHES }
        when (filter) {
            "Quick ≤15m" -> base.filter { it.cookMinutes <= 15 }
            "High Protein" -> base.filter { it.proteinG >= 30 }
            "Air Fryer" -> base.filter { it.gearBadge.any { g -> g.contains("air", ignoreCase = true) } }
            "Weekend" -> base.filter { it.title.contains("mutton", ignoreCase = true) || it.cookMinutes >= 22 }
            else -> base
        }.sortedByDescending { it.rating }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = TijoriDimens.BottomNavClearance + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        KitchenTopHeader(
            title = "Saved",
            subtitle = "Offline rotation (${kitchen.savedDishes.size}) · Powers Tonight widget",
            vm = vm,
            trailing = {
                IconButton(onClick = { showAddDialog = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add dish", tint = TijoriColors.KitchenAccent, modifier = Modifier.size(22.dp))
                }
            }
        )

        // Optional Weekly Shop Planner (AI runs ONLY when tapped!)
        KitchenHeroSurface(
            topColor = TijoriColors.MoneyGradTop,
            bottomColor = TijoriColors.MoneyGradBot,
            borderColor = TijoriColors.CardStrokeMint
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Weekly Shop Planner", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    Text(
                        "MTD Food Rs. ${roi.totalFoodSpendRs.roundToInt()} / Rs. ${kitchen.profile.monthlyFoodBudgetRs.roundToInt()} · AI runs only when tapped",
                        fontSize = 11.sp,
                        color = TijoriColors.TextDim
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.planWeeklyShop(roi.totalFoodSpendRs) },
                enabled = !isPlanningShop,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) {
                if (isPlanningShop) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                    Spacer(Modifier.width(8.dp))
                    Text("Planning 3–4 dinners…", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Plan 3–4 Dinners for Shopping", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            weeklyShopPlan?.let { (summary, items) ->
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = TijoriColors.Hairline)
                Spacer(Modifier.height(8.dp))
                Text(summary, fontSize = 12.sp, color = TijoriColors.TextBright, lineHeight = 17.sp)
                Spacer(Modifier.height(8.dp))
                items.forEach { it ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(it.name, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                            Text("${it.quantityHint}${if (it.estPriceRs > 0) " · ~Rs. ${it.estPriceRs.roundToInt()}" else ""}", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        TextButton(
                            onClick = {
                                vm.addShopItem(it.name, it.category, it.quantityHint, "Weekly Plan", estPriceRs = it.estPriceRs)
                                vm.showMessage("Added ${it.name} to Buy List")
                            }
                        ) { Text("+ Add", color = TijoriColors.Free, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.clearWeeklyShopPlan() },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(0.8f).height(38.dp)
                    ) { Text("Dismiss", fontSize = 12.sp, color = TijoriColors.TextDim) }
                    Button(
                        onClick = {
                            items.forEach { vm.addShopItem(it.name, it.category, it.quantityHint, "Weekly Plan", estPriceRs = it.estPriceRs) }
                            vm.clearWeeklyShopPlan()
                            vm.selectPantrySubTab(1)
                            vm.selectKitchenTab(KitchenTab.Pantry)
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.weight(1.2f).height(38.dp)
                    ) { Text("Add All to Buy List", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        // Filter row
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            listOf("All", "Quick ≤15m", "High Protein", "Air Fryer", "Weekend").forEach { f ->
                PantryFilterChip(label = f, selected = filter == f, onClick = { filter = f })
            }
        }

        // Saved Dish Rotation Cards
        dishes.forEach { dish ->
            val meal = dish.toMealSlotPlan()
            val isMutton = dish.title.contains("mutton", ignoreCase = true)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = TijoriColors.Surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(20.dp))
                    .clickable { vm.openCookMode(meal) }
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CulinaryMedallion(title = dish.title, size = 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${dish.slot} · ${dish.cookMinutes}m${if (isMutton) " · Weekend / Rare" else ""}",
                                fontSize = 11.sp,
                                color = if (isMutton) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(dish.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        CompactKcalProteinPill(dish.kcal, dish.proteinG)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GearBadgeChips(dish.gearBadge)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StarRatingRow(rating = dish.rating, onRate = { stars -> vm.rateSavedDish(dish.id, stars) }, starSize = 18.dp)
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = { editingDish = dish }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit dish", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                            }
                            IconButton(onClick = { vm.deleteSavedDish(dish.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete dish", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickIconPillButton(
                            label = "Cook",
                            icon = Icons.Rounded.SoupKitchen,
                            bgColor = TijoriColors.SurfaceAlt,
                            contentColor = TijoriColors.TextBright,
                            borderColor = TijoriColors.CardStroke,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.openCookMode(meal) }
                        )
                        QuickIconPillButton(
                            label = "Cooked",
                            icon = Icons.Rounded.CheckCircle,
                            bgColor = TijoriColors.KitchenSolid,
                            contentColor = TijoriColors.Bg,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.logTonightMeal(meal, ateOutside = false) }
                        )
                    }
                }
            }
        }

        // Editable Standing Rules / Memory (also saved from Kitchen Chat SAVE_RULE cards)
        KitchenRulesMemoryCard(vm = vm, rules = kitchen.profile.preferenceRules)
    }

    if (showAddDialog || editingDish != null) {
        val base = editingDish
        var title by remember(base) { mutableStateOf(base?.title.orEmpty()) }
        var slot by remember(base) { mutableStateOf(base?.slot ?: "Dinner") }
        var mins by remember(base) { mutableStateOf((base?.cookMinutes ?: 15).toString()) }
        var kcal by remember(base) { mutableStateOf((base?.kcal ?: 450).toString()) }
        var prot by remember(base) { mutableStateOf((base?.proteinG ?: 32).toString()) }
        var gear by remember(base) { mutableStateOf(base?.gearBadge?.joinToString(", ") ?: "Air Fryer") }
        var pantry by remember(base) { mutableStateOf(base?.usesPantryNames?.joinToString(", ").orEmpty()) }
        var rating by remember(base) { mutableStateOf(base?.rating ?: 4) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false; editingDish = null },
            containerColor = TijoriColors.Surface,
            title = { Text(if (base == null) "Add Saved Dish" else "Edit Saved Dish", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Dish title") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Morning", "Lunch / Khaja", "Dinner").forEach { s ->
                            PantryFilterChip(label = s.substringBefore(" "), selected = slot == s, onClick = { slot = s })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = mins, onValueChange = { mins = it.filter(Char::isDigit) }, label = { Text("Min") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = kcal, onValueChange = { kcal = it.filter(Char::isDigit) }, label = { Text("kcal") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = prot, onValueChange = { prot = it.filter(Char::isDigit) }, label = { Text("P(g)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = gear, onValueChange = { gear = it }, label = { Text("Gear (max 2, comma-sep)") }, singleLine = true)
                    OutlinedTextField(value = pantry, onValueChange = { pantry = it }, label = { Text("Active items used (comma-sep)") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Rating", fontSize = 12.5.sp, color = TijoriColors.Text)
                        StarRatingRow(rating = rating, onRate = { rating = it }, starSize = 22.dp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            vm.saveOrUpdateDish(
                                SavedDish(
                                    id = base?.id ?: "sd_${System.currentTimeMillis()}",
                                    title = title.trim(),
                                    slot = slot,
                                    cookMinutes = (mins.toIntOrNull() ?: 15).coerceAtLeast(1),
                                    gearBadge = KitchenEngine.sanitizeGearBadge(gear.split(",").map { it.trim() }),
                                    vesselsUsed = base?.vesselsUsed.orEmpty(),
                                    kcal = (kcal.toIntOrNull() ?: 450).coerceAtLeast(50),
                                    proteinG = (prot.toIntOrNull() ?: 30).coerceAtLeast(0),
                                    rating = rating,
                                    ingredients = base?.ingredients.orEmpty(),
                                    steps = base?.steps.orEmpty(),
                                    usesPantryNames = pantry.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                )
                            )
                            showAddDialog = false
                            editingDish = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false; editingDish = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }
}

@Composable
private fun KitchenRulesMemoryCard(vm: TijoriViewModel, rules: List<PreferenceRule>) {
    var editingRule by remember { mutableStateOf<PreferenceRule?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = TijoriColors.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI Memory & Rules", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    Text(
                        "Injected into Kitchen Chat & meal plans automatically",
                        fontSize = 11.sp,
                        color = TijoriColors.TextDim
                    )
                }
                TextButton(onClick = { showAdd = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("+ Add", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                }
            }
            if (rules.isEmpty()) {
                Text(
                    "No custom rules yet. Example: \"My morning Sattu shake is 240 kcal & 14g P\" or \"No spicy dinner on weekdays\".",
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim,
                    lineHeight = 16.sp
                )
            } else {
                rules.forEach { rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TijoriColors.Bg)
                            .clickable { editingRule = rule }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(rule.text, fontSize = 12.5.sp, color = TijoriColors.TextBright, lineHeight = 17.sp)
                            Text("Updated ${rule.updatedAt}", fontSize = 10.sp, color = TijoriColors.TextDim)
                        }
                        IconButton(onClick = { vm.deletePreferenceRule(rule.id) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Delete rule", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showAdd || editingRule != null) {
        val base = editingRule
        var txt by remember(base) { mutableStateOf(base?.text.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showAdd = false; editingRule = null },
            containerColor = TijoriColors.Surface,
            title = { Text(if (base == null) "Add Rule to Memory" else "Edit Rule", color = TijoriColors.TextBright) },
            text = {
                OutlinedTextField(
                    value = txt,
                    onValueChange = { txt = it },
                    placeholder = { Text("e.g. No heavy gravy after 8 PM", color = TijoriColors.TextDim) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (txt.isNotBlank()) {
                            if (base == null) vm.addPreferenceRule(txt)
                            else vm.updatePreferenceRule(base.copy(text = txt))
                            showAdd = false
                            editingRule = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false; editingRule = null }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 4: PANTRY (Low-Upkeep Active | Buy List | Staples & Gear)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenPantryScreen(
    vm: TijoriViewModel,
    onSnapPantryCamera: (String) -> Unit,
    onPickPantryGallery: (String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val entries by vm.entries.collectAsState()
    val groceryDrafts by vm.groceryDrafts.collectAsState()
    val subTab by vm.pantrySubTab.collectAsState()

    val today = remember { LocalDate.now() }
    val todayStr = remember { todayIso() }
    val zoneById = remember(kitchen.zones) { kitchen.zones.associateBy { it.id } }
    val defaultZoneId = kitchen.zones.firstOrNull { it.kind == "FRIDGE" }?.id ?: kitchen.zones.firstOrNull()?.id ?: "z_fridge"

    val activeItems = remember(kitchen.items) { kitchen.items.filterNot { KitchenEngine.isStapleItem(it) } }
    val stapleItems = remember(kitchen.items) { kitchen.items.filter { KitchenEngine.isStapleItem(it) } }
    val uncheckedShop = remember(kitchen.shopItems) { kitchen.shopItems.filter { !it.checked } }
    val checkedShop = remember(kitchen.shopItems) { kitchen.shopItems.filter { it.checked } }

    var menuExpanded by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var stockFilter by remember { mutableStateOf("All") }
    var editingItem by remember { mutableStateOf<PantryItem?>(null) }
    var splitTarget by remember { mutableStateOf<PantryItem?>(null) }
    var showAddVada by remember { mutableStateOf(false) }
    var shopInput by remember { mutableStateOf("") }
    var shopEstPrice by remember { mutableStateOf("") }

    val roi = remember(entries, kitchen.mealLogs, kitchen.shopItems, kitchen.priceHistory, todayStr) {
        FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = today.dayOfMonth.coerceAtLeast(1), asOfDate = todayStr)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = TijoriDimens.BottomNavClearance + if (subTab == 1 && checkedShop.isNotEmpty()) 88.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KitchenTopHeader(
                title = "Pantry",
                subtitle = "${activeItems.count { it.fillLevel != "EMPTY" }} active · ${uncheckedShop.size} to buy · ${kitchen.utensils.size} vada",
                vm = vm,
                trailing = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = TijoriColors.TextBright)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.background(TijoriColors.Surface)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import / Export JSON", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.DataObject, contentDescription = null, tint = TijoriColors.KitchenAccent) },
                                onClick = { menuExpanded = false; vm.openKitchenImportExportSheet() }
                            )
                            DropdownMenuItem(
                                text = { Text("Snap Pantry Photo", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = TijoriColors.Free) },
                                onClick = { menuExpanded = false; onSnapPantryCamera(defaultZoneId) }
                            )
                            DropdownMenuItem(
                                text = { Text("Pick from Gallery", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = TijoriColors.Text) },
                                onClick = { menuExpanded = false; onPickPantryGallery(defaultZoneId) }
                            )
                            DropdownMenuItem(
                                text = { Text("Quick Fridge Check", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.Kitchen, contentDescription = null, tint = TijoriColors.Owed) },
                                onClick = { menuExpanded = false; vm.openFridgeCheckSheet() }
                            )
                            DropdownMenuItem(
                                text = { Text("Re-run Setup Wizard", color = TijoriColors.TextDim) },
                                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, tint = TijoriColors.TextDim) },
                                onClick = { menuExpanded = false; vm.reopenKitchenMappingWizard() }
                            )
                        }
                    }
                }
            )

            // 3-Segment Switch: Active | Buy List (N) | Staples & Gear
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(999.dp))
            ) {
                Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val tabs = listOf(
                        "Active",
                        if (uncheckedShop.isNotEmpty()) "Buy List (${uncheckedShop.size})" else "Buy List",
                        "Staples & Gear"
                    )
                    tabs.forEachIndexed { idx, label ->
                        val sel = subTab == idx
                        Box(
                            modifier = Modifier
                                .weight(if (idx == 2) 1.15f else 1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) TijoriColors.KitchenSoft else Color.Transparent)
                                .then(if (sel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier)
                                .clickable { vm.selectPantrySubTab(idx) }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 11.5.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            when (subTab) {
                // ── SUB-TAB 0: ACTIVE (Proteins, Freezer, Fridge & Perishables) ──
                0 -> {
                    // Finance Receipt / Grocery Draft -> Primary 1-tap Restock Flow
                    groceryDrafts.forEach { draft ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = TijoriColors.Surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStrokeMint, RoundedCornerShape(16.dp))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Receipt / Grocery Spend · Rs. ${draft.amountRs.roundToInt()}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                                    IconButton(onClick = { vm.dismissGroceryDraft(draft.id) }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                                    }
                                }
                                Text(
                                    draft.candidateItems.ifEmpty { listOf(draft.note) }.joinToString(", "),
                                    fontSize = 11.5.sp,
                                    color = TijoriColors.TextDim,
                                    maxLines = 2
                                )
                                Button(
                                    onClick = {
                                        val list = draft.candidateItems.ifEmpty { listOf(draft.note) }.filter { it.isNotBlank() }
                                        vm.restockFromReceiptItems(list)
                                        vm.dismissGroceryDraft(draft.id)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Bg),
                                    modifier = Modifier.fillMaxWidth().height(36.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Text("Restock Items into Pantry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Search + Add Active bar
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search active stock…", fontSize = 12.5.sp, color = TijoriColors.TextDim) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            onClick = { vm.openManualPantryItemSheet(defaultZoneId) },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add item")
                        }
                    }

                    // Filter chips: All | Expiring | Low | Freezer | Fridge
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("All", "Expiring", "Low", "Freezer", "Fridge").forEach { f ->
                            PantryFilterChip(label = f, selected = stockFilter == f, onClick = { stockFilter = f })
                        }
                    }

                    val expiringIds = remember(activeItems, today) {
                        KitchenEngine.computeExpiringSoon(activeItems, today).map { it.item.id }.toSet()
                    }
                    val filtered = remember(activeItems, search, stockFilter, zoneById, expiringIds) {
                        activeItems.filter { it ->
                            val q = search.trim()
                            val matchQ = q.isBlank() || it.name.contains(q, ignoreCase = true)
                            val zKind = zoneById[it.zoneId]?.kind ?: "DRY"
                            val matchF = when (stockFilter) {
                                "Expiring" -> it.id in expiringIds
                                "Low" -> it.fillLevel in listOf("LOW", "EMPTY")
                                "Freezer" -> zKind == "FREEZER" || it.note.contains("freezer", ignoreCase = true)
                                "Fridge" -> zKind == "FRIDGE"
                                else -> true
                            }
                            matchQ && matchF
                        }.sortedWith(compareBy({ it.fillLevel == "EMPTY" }, { if (it.id in expiringIds) 0 else 1 }, { it.name.lowercase() }))
                    }

                    if (filtered.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = TijoriColors.Surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(18.dp))
                        ) {
                            Column(modifier = Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("No matching active items", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                Text("Tap + to add chicken, eggs, curd or snap a photo via ⋯ menu.", fontSize = 12.sp, color = TijoriColors.TextDim)
                            }
                        }
                    } else {
                        filtered.forEach { item ->
                            val zone = zoneById[item.zoneId]
                            val zKind = zone?.kind ?: "DRY"
                            val zName = zone?.name ?: "Kitchen"
                            val alert = remember(item, today) { KitchenEngine.computeExpiringSoon(listOf(item), today).firstOrNull() }
                            var fillMenuOpen by remember { mutableStateOf(false) }

                            val (pillBg, pillFg) = when (item.fillLevel) {
                                "FULL" -> TijoriColors.AccentSoft to TijoriColors.Free
                                "THREE_QUARTER" -> Color(0xFF152030) to TijoriColors.Owed
                                "HALF" -> TijoriColors.KitchenSoft to TijoriColors.KitchenAccent
                                "LOW" -> TijoriColors.DueSoft to TijoriColors.Due
                                else -> TijoriColors.SurfaceAlt to TijoriColors.TextDim
                            }

                            Surface(
                                onClick = { editingItem = item },
                                shape = RoundedCornerShape(14.dp),
                                color = TijoriColors.Surface,
                                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ZoneBadgeIcon(zoneKind = zKind, size = 30.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.name,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (item.fillLevel == "EMPTY") TijoriColors.TextDim else TijoriColors.TextBright,
                                            textDecoration = if (item.fillLevel == "EMPTY") TextDecoration.LineThrough else TextDecoration.None,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            buildString {
                                                append("$zName · ${KitchenEngine.formatQty(item.estimatedPortions, item.portionUnit)}")
                                                if (alert != null && item.fillLevel != "EMPTY") {
                                                    append(if (alert.daysLeft < 0) " · past" else if (alert.daysLeft == 0) " · today" else " · ${alert.daysLeft}d")
                                                }
                                            },
                                            fontSize = 11.sp,
                                            color = if (alert != null && alert.daysLeft <= 2 && item.fillLevel != "EMPTY") TijoriColors.Due else TijoriColors.TextDim,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box {
                                        Surface(
                                            onClick = { fillMenuOpen = true },
                                            shape = RoundedCornerShape(999.dp),
                                            color = pillBg
                                        ) {
                                            Text(
                                                KitchenDefaults.fillLabel(item.fillLevel),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = pillFg,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = fillMenuOpen,
                                            onDismissRequest = { fillMenuOpen = false },
                                            modifier = Modifier.background(TijoriColors.Surface)
                                        ) {
                                            KitchenDefaults.FILL_LEVELS.forEach { lvl ->
                                                DropdownMenuItem(
                                                    text = { Text(KitchenDefaults.fillLabel(lvl), color = TijoriColors.TextBright) },
                                                    onClick = {
                                                        fillMenuOpen = false
                                                        vm.setPantryItemFill(item.id, lvl)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── SUB-TAB 1: BUY LIST (Priced & Receipt-Connected) ──
                1 -> {
                    val estTotal = remember(uncheckedShop, kitchen.priceHistory) {
                        uncheckedShop.sumOf {
                            if (it.estPriceRs > 0.0) it.estPriceRs
                            else FoodEconomyEngine.matchPriceStat(it.name, kitchen.priceHistory)?.lastPriceRs ?: 0.0
                        }
                    }
                    KitchenHeroSurface(
                        topColor = TijoriColors.KitchenGradTop,
                        bottomColor = TijoriColors.KitchenGradBot,
                        borderColor = TijoriColors.CardStrokeWarm
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Estimated Basket", fontSize = 11.sp, color = TijoriColors.TextDim)
                                Text(
                                    if (estTotal > 0.0) "Rs. ${estTotal.roundToInt()}" else "Rs. —",
                                    style = TabularNumStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                                    color = TijoriColors.KitchenAccent
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("MTD Food Spend", fontSize = 11.sp, color = TijoriColors.TextDim)
                                Text(
                                    "Rs. ${roi.totalFoodSpendRs.roundToInt()} / ${kitchen.profile.monthlyFoodBudgetRs.roundToInt()}",
                                    style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = TijoriColors.TextBright
                                )
                            }
                        }
                    }

                    // Quick add row with optional est. Rs.
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = shopInput,
                            onValueChange = { shopInput = it },
                            placeholder = { Text("Add item (e.g. Eggs 12)", fontSize = 12.5.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.45f)
                        )
                        OutlinedTextField(
                            value = shopEstPrice,
                            onValueChange = { shopEstPrice = it.filter { c -> c.isDigit() } },
                            placeholder = { Text("Rs.", fontSize = 12.5.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.65f)
                        )
                        FilledIconButton(
                            onClick = {
                                if (shopInput.isNotBlank()) {
                                    val nm = shopInput.trim()
                                    val pr = shopEstPrice.toDoubleOrNull() ?: KitchenEngine.defaultEstPriceRs(nm)
                                    vm.addShopItem(nm, FoodEconomyEngine.guessKitchenCategory(nm), "1 pack", "Manual", estPriceRs = pr)
                                    shopInput = ""
                                    shopEstPrice = ""
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.size(48.dp)
                        ) { Icon(Icons.Rounded.Add, contentDescription = "Add") }
                    }

                    // Active Buy List items
                    kitchen.shopItems.forEach { s ->
                        val est = if (s.estPriceRs > 0.0) s.estPriceRs else FoodEconomyEngine.matchPriceStat(s.name, kitchen.priceHistory)?.lastPriceRs ?: 0.0
                        Surface(
                            onClick = { vm.toggleShopItemChecked(s.id) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (s.checked) TijoriColors.SurfaceAlt else TijoriColors.Surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, if (s.checked) TijoriColors.CardStrokeMint else TijoriColors.CardStroke, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    if (s.checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (s.checked) TijoriColors.Free else TijoriColors.TextDim,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        s.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (s.checked) TijoriColors.TextDim else TijoriColors.TextBright,
                                        textDecoration = if (s.checked) TextDecoration.LineThrough else TextDecoration.None
                                    )
                                    Text("${s.quantityHint} · ${s.reason}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                }
                                if (est > 0.0) {
                                    Text("~Rs. ${est.roundToInt()}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent, style = TabularNumStyle)
                                }
                                IconButton(onClick = { vm.deleteShopItem(s.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // Suggested Restocks
                    val suggested = remember(kitchen.items, kitchen.shopItems, kitchen.zones, kitchen.mealPlan, kitchen.priceHistory) {
                        KitchenEngine.computeSuggestedRestocks(kitchen)
                    }
                    if (suggested.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("SUGGESTED RESTOCKS", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim, letterSpacing = 0.8.sp)
                        suggested.forEach { sug ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = TijoriColors.Surface,
                                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sug.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                                        Text(
                                            "${sug.reason} · ${sug.quantityHint}${if (sug.estPriceRs > 0) " · ~Rs. ${sug.estPriceRs.roundToInt()}" else ""}",
                                            fontSize = 11.sp,
                                            color = TijoriColors.TextDim
                                        )
                                    }
                                    Surface(
                                        onClick = { vm.addShopItem(sug.name, sug.category, sug.quantityHint, sug.reason, estPriceRs = sug.estPriceRs) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.AccentSoft
                                    ) {
                                        Text("+ Add", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // ── SUB-TAB 2: STAPLES & GEAR (Read-Only Background Context) ──
                else -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(18.dp))
                            Text(
                                "Spices, dry backups & ${kitchen.utensils.size} vada stay here as background context for AI — zero daily upkeep needed.",
                                fontSize = 11.5.sp,
                                color = TijoriColors.TextDim,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    // Backup-aware Refill Suggestions
                    val refillPairs = remember(kitchen.items, kitchen.zones) {
                        kitchen.items.filter { it.fillLevel in listOf("LOW", "EMPTY") }.mapNotNull { item ->
                            KitchenEngine.detectBackupMatch(item, kitchen.items, kitchen.zones)?.let { (bak, zLabel) ->
                                Triple(item, bak, zLabel)
                            }
                        }
                    }
                    if (refillPairs.isNotEmpty()) {
                        Text("REFILL FROM BACKUP", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free, letterSpacing = 0.8.sp)
                        refillPairs.forEach { (primary, backup, zLabel) ->
                            Surface(
                                onClick = { vm.refillFromBackup(primary.id, backup.id, primary.name) },
                                shape = RoundedCornerShape(14.dp),
                                color = TijoriColors.AccentSoft,
                                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStrokeMint, RoundedCornerShape(14.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${primary.name} is ${KitchenDefaults.fillLabel(primary.fillLevel)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                        Text("Tap to refill from $zLabel", fontSize = 11.sp, color = TijoriColors.Free)
                                    }
                                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = TijoriColors.Free)
                                }
                            }
                        }
                    }

                    // Spices & Staples list (compact read-only chips/rows)
                    Text("SPICES & DRY STAPLES (${stapleItems.size})", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim, letterSpacing = 0.8.sp)
                    if (stapleItems.isEmpty()) {
                        Text("No spices or dry staples mapped yet.", fontSize = 12.sp, color = TijoriColors.TextDim)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            stapleItems.sortedBy { it.name.lowercase() }.forEach { st ->
                                Surface(
                                    onClick = { editingItem = st },
                                    shape = RoundedCornerShape(999.dp),
                                    color = TijoriColors.Surface,
                                    modifier = Modifier.border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(999.dp))
                                ) {
                                    Text(
                                        "${st.name} · ${KitchenDefaults.fillLabel(st.fillLevel)}",
                                        fontSize = 11.5.sp,
                                        color = if (st.fillLevel in listOf("LOW", "EMPTY")) TijoriColors.KitchenAccent else TijoriColors.Text,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Vada / Cookware & Appliances
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("VADA & APPLIANCES (${kitchen.utensils.size})", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim, letterSpacing = 0.8.sp)
                        Text(
                            "+ Add Vada",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.KitchenAccent,
                            modifier = Modifier.clickable { showAddVada = true }
                        )
                    }
                    kitchen.utensils.forEach { u ->
                        val zName = zoneById[u.zoneId]?.name ?: "Kitchen"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = TijoriColors.Surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.CardStroke, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (u.count > 1) "${u.name} ×${u.count}" else u.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.TextBright
                                    )
                                    Text(
                                        buildString {
                                            append("${KitchenDefaults.utensilKindLabel(u.kind)} · ${u.size} · $zName")
                                            if (u.note.isNotBlank()) append(" · ${u.note}")
                                        },
                                        fontSize = 11.sp,
                                        color = TijoriColors.TextDim
                                    )
                                }
                                IconButton(onClick = { vm.removeUtensil(u.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Bar on Buy List when items are ticked
        if (subTab == 1 && checkedShop.isNotEmpty()) {
            val checkedTotal = checkedShop.sumOf {
                if (it.estPriceRs > 0.0) it.estPriceRs
                else FoodEconomyEngine.matchPriceStat(it.name, kitchen.priceHistory)?.lastPriceRs ?: 0.0
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = TijoriColors.SurfaceAlt,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = TijoriDimens.BottomNavClearance + 10.dp)
                    .border(1.dp, TijoriColors.CardStrokeMint, RoundedCornerShape(20.dp))
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { vm.restockCheckedShopItems() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Bg),
                        modifier = Modifier.weight(1.25f).height(42.dp)
                    ) {
                        Text("Done Shopping (${checkedShop.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            vm.switchToSpace(AppSpace.Finance)
                            vm.selectTab(AppTab.Home)
                            vm.openQuickLogFromAi(
                                AiParsedEntry(
                                    type = "expense",
                                    amount = checkedTotal,
                                    account = "Bank",
                                    category = "Groceries",
                                    subcategory = "Kitchen restock",
                                    date = todayStr,
                                    note = checkedShop.take(3).joinToString(", ") { it.name }
                                )
                            )
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(0.85f).height(42.dp)
                    ) {
                        Text(if (checkedTotal > 0) "Log Rs.${checkedTotal.roundToInt()}" else "Log Rs.", fontSize = 12.sp, color = TijoriColors.TextBright, maxLines = 1)
                    }
                }
            }
        }
    }

    // Item Edit + Split into Freezer Packs Dialog
    editingItem?.let { target ->
        var name by remember(target) { mutableStateOf(target.name) }
        var qty by remember(target) { mutableStateOf(target.estimatedPortions.toString()) }
        var unit by remember(target) { mutableStateOf(target.portionUnit) }
        var zoneId by remember(target) { mutableStateOf(target.zoneId) }
        val isBulkProtein = target.name.contains("chicken", ignoreCase = true) ||
            target.name.contains("mutton", ignoreCase = true) ||
            target.name.contains("meat", ignoreCase = true) ||
            target.category == "Meat & Eggs"

        AlertDialog(
            onDismissRequest = { editingItem = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Edit Item", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it.filter(Char::isDigit) }, label = { Text("Qty") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        kitchen.zones.forEach { z ->
                            PantryFilterChip(label = z.name, selected = zoneId == z.id, onClick = { zoneId = z.id })
                        }
                    }
                    if (isBulkProtein) {
                        OutlinedButton(
                            onClick = { editingItem = null; splitTarget = target },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = TijoriColors.Freezer, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Split into Freezer Packs", color = TijoriColors.Freezer, fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = { vm.deletePantryItem(target.id); editingItem = null }) {
                        Text("Delete item", color = TijoriColors.Due, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val zKind = zoneById[zoneId]?.kind ?: "DRY"
                        vm.updatePantryItem(
                            target.copy(
                                name = name.trim().ifBlank { target.name },
                                estimatedPortions = (qty.toIntOrNull() ?: target.estimatedPortions).coerceAtLeast(0),
                                portionUnit = unit.trim().ifBlank { target.portionUnit },
                                zoneId = zoneId,
                                freshDays = KitchenEngine.safeFreshnessDays(name, target.category, zKind)
                            )
                        )
                        editingItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { editingItem = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    // Split into Freezer Packs Dialog
    splitTarget?.let { target ->
        var packs by remember { mutableStateOf("4") }
        var grams by remember { mutableStateOf("200") }
        AlertDialog(
            onDismissRequest = { splitTarget = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Split into Freezer Packs", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Splits ${target.name} into 1-meal Freezer packs (60d safe freshness).", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = packs, onValueChange = { packs = it.filter(Char::isDigit) }, label = { Text("Packs") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = grams, onValueChange = { grams = it.filter(Char::isDigit) }, label = { Text("g / pack") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.splitIntoFreezerPacks(target.id, (packs.toIntOrNull() ?: 4).coerceIn(2, 12), (grams.toIntOrNull() ?: 200).coerceIn(50, 1000))
                        splitTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Freezer, contentColor = TijoriColors.Bg)
                ) { Text("Split", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { splitTarget = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    if (showAddVada) {
        var name by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf("COOKWARE") }
        var size by remember { mutableStateOf("Medium") }
        var count by remember { mutableStateOf("1") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddVada = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Add Vada / Appliance", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (e.g. Karai)") }, singleLine = true)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        KitchenDefaults.UTENSIL_KINDS.forEach { k ->
                            PantryFilterChip(label = KitchenDefaults.utensilKindLabel(k), selected = kind == k, onClick = { kind = k })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = size, onValueChange = { size = it }, label = { Text("Size") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = count, onValueChange = { count = it.filter(Char::isDigit) }, label = { Text("Count") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(0.7f))
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            vm.addOrUpdateUtensil(
                                KitchenUtensil(
                                    id = "ut_${System.currentTimeMillis()}",
                                    name = name.trim(),
                                    kind = kind,
                                    size = size.trim().ifBlank { "Medium" },
                                    count = (count.toIntOrNull() ?: 1).coerceAtLeast(1),
                                    zoneId = kitchen.zones.firstOrNull { it.kind == "COUNTER" }?.id ?: defaultZoneId,
                                    note = note.trim()
                                )
                            )
                            showAddVada = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Add", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddVada = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }
}

@Composable
private fun PantryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TijoriColors.KitchenSoft else TijoriColors.Surface,
        modifier = Modifier.border(1.dp, if (selected) TijoriColors.KitchenBorder else TijoriColors.CardStroke, RoundedCornerShape(999.dp))
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) TijoriColors.TextBright else TijoriColors.TextDim,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * KITCHEN MODAL SHEETS (AI Pantry Scan Review, AI Meal Snap Review, Manual Item)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun PantryScanReviewSheet(
    vm: TijoriViewModel,
    zoneId: String,
    scanned: List<ScannedPantryItem>,
    photoPath: String
) {
    val kitchen by vm.kitchen.collectAsState()
    var targetZoneId by remember(zoneId) { mutableStateOf(zoneId) }
    val editable = remember(scanned) { mutableStateListOf<ScannedPantryItem>().apply { addAll(scanned) } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { vm.closePantryScanReview() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Review Scanned Items (${editable.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
            Text("Check AI's visual portion guesses and tap Save to add them to your Kitchen.", fontSize = 12.sp, color = TijoriColors.TextDim)

            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                kitchen.zones.forEach { z ->
                    val sel = targetZoneId == z.id
                    Surface(
                        onClick = { targetZoneId = z.id },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                        modifier = if (sel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                    ) {
                        Text(z.name, fontSize = 12.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
            }

            editable.forEachIndexed { idx, it ->
                Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = it.name,
                                onValueChange = { v -> editable[idx] = it.copy(name = v) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { editable.removeAt(idx) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                            }
                        }
                        Text(
                            if (it.isEmptyContainer) "Empty ${it.dabbaSize} dabba → goes to Empty Dabbas"
                            else "${it.category} · ${KitchenDefaults.fillLabel(it.fillLevel)} · ~${it.estimatedPortions} ${it.portionUnit}${if (it.isPerishable) " · Perishable (${it.freshDays}d)" else ""}",
                            fontSize = 11.5.sp,
                            color = if (it.isEmptyContainer) TijoriColors.KitchenAccent else TijoriColors.TextDim
                        )
                    }
                }
            }

            Button(
                onClick = { vm.commitScannedPantryItems(targetZoneId, editable.toList(), photoPath) },
                enabled = editable.isNotEmpty(),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Add ${editable.size} Item(s) to Pantry", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun MealSnapReviewSheet(
    vm: TijoriViewModel,
    initialPhotoPath: String?,
    initialHint: String
) {
    val analyzing by vm.isAnalyzingMeal.collectAsState()
    val analysis by vm.mealPhotoAnalysis.collectAsState()
    var hintTxt by remember(initialHint) { mutableStateOf(initialHint) }
    var ateOutside by remember { mutableStateOf(false) }
    val deductions = remember(analysis) { mutableStateListOf<PantryDeductionProposal>().apply { analysis?.let { addAll(it.deductions) } } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(initialPhotoPath) {
        if (!initialPhotoPath.isNullOrBlank() && analysis == null) {
            vm.analyzeMealNow(initialPhotoPath, initialHint, ateOutside)
        }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeMealSnapSheet() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Track Meal & Update Pantry", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)

            if (!initialPhotoPath.isNullOrBlank()) {
                val bmp = rememberThumbnailBitmap(initialPhotoPath)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Plate",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(16.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TijoriColors.Bg).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ate outside (don't deduct pantry)", fontSize = 13.sp, color = TijoriColors.TextBright)
                    Text("Use for office canteen lunch or khaja", fontSize = 11.sp, color = TijoriColors.TextDim)
                }
                Switch(checked = ateOutside, onCheckedChange = { ateOutside = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = hintTxt,
                    onValueChange = { hintTxt = it },
                    placeholder = { Text("Describe meal (e.g. Chana aalu + 2 eggs)", color = TijoriColors.TextDim, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { vm.analyzeMealNow(initialPhotoPath, hintTxt.trim(), ateOutside) },
                    enabled = !analyzing && (!initialPhotoPath.isNullOrBlank() || hintTxt.isNotBlank()),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    modifier = Modifier.height(52.dp)
                ) {
                    if (analyzing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                    else Text("Analyze", fontWeight = FontWeight.Bold)
                }
            }

            analysis?.let { a ->
                Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(a.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, modifier = Modifier.weight(1f))
                            Text("${a.kcal} kcal", style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = TijoriColors.KitchenAccent)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Protein ${a.proteinG}g", color = TijoriColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Carbs ${a.carbsG}g", color = TijoriColors.TextDim, fontSize = 12.sp)
                            Text("Fat ${a.fatG}g", color = TijoriColors.TextDim, fontSize = 12.sp)
                            Text("Fiber ${a.fiberG}g", color = TijoriColors.TextDim, fontSize = 12.sp)
                        }
                        if (a.feedback.isNotBlank()) Text(a.feedback, fontSize = 12.5.sp, color = TijoriColors.Text, lineHeight = 18.sp)

                        if (!ateOutside && deductions.isNotEmpty()) {
                            HorizontalDivider(color = TijoriColors.Hairline)
                            Text("Pantry auto-deductions:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                            deductions.forEachIndexed { idx, d ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { deductions[idx] = d.copy(selected = !d.selected) }.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(
                                            if (d.selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            contentDescription = null,
                                            tint = if (d.selected) TijoriColors.Accent else TijoriColors.TextDim,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(d.pantryItemName, fontSize = 13.sp, color = TijoriColors.TextBright)
                                    }
                                    Text(
                                        "${KitchenDefaults.fillLabel(d.currentFill)} → ${KitchenDefaults.fillLabel(d.nextFill)}",
                                        fontSize = 11.5.sp,
                                        color = if (d.nextFill == "EMPTY") TijoriColors.Due else TijoriColors.KitchenAccent
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                vm.commitMealLog(
                                    meal = MealLog(
                                        id = "meal_${System.currentTimeMillis()}",
                                        date = todayIso(),
                                        slot = a.slot,
                                        title = a.title,
                                        kcal = a.kcal,
                                        proteinG = a.proteinG,
                                        carbsG = a.carbsG,
                                        fatG = a.fatG,
                                        fiberG = a.fiberG,
                                        ateOutside = ateOutside,
                                        photoPath = initialPhotoPath.orEmpty(),
                                        feedback = a.feedback
                                    ),
                                    deductions = if (ateOutside) emptyList() else deductions.toList()
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Log Meal & Update Pantry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ManualPantryItemSheet(
    vm: TijoriViewModel,
    initialZoneId: String,
    consumeDabbaId: String?
) {
    val kitchen by vm.kitchen.collectAsState()
    var name by remember { mutableStateOf("") }
    var zoneId by remember(initialZoneId) { mutableStateOf(initialZoneId) }
    var category by remember { mutableStateOf("Dry Dabba") }
    var fill by remember { mutableStateOf("FULL") }
    var portionsTxt by remember { mutableStateOf("4") }
    var isPerishable by remember { mutableStateOf(false) }
    var dabbaSize by remember { mutableStateOf("Medium") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { vm.closeManualPantryItemSheet() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (consumeDabbaId != null) "Fill Empty Dabba" else "Add Pantry Item", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("Item name (e.g. Sattu, Eggs, Chicken)", color = TijoriColors.TextDim) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                kitchen.zones.forEach { z ->
                    val sel = zoneId == z.id
                    Surface(
                        onClick = { zoneId = z.id },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg
                    ) {
                        Text(z.name, fontSize = 12.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KitchenDefaults.ITEM_CATEGORIES.forEach { c ->
                    val sel = category == c
                    Surface(
                        onClick = {
                            category = c
                            isPerishable = c in listOf("Produce", "Meat & Eggs", "Dairy & Other")
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg
                    ) {
                        Text(c, fontSize = 12.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KitchenDefaults.FILL_LEVELS.filter { it != "EMPTY" }.forEach { lvl ->
                    val sel = fill == lvl
                    Surface(
                        onClick = { fill = lvl },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                            Text(KitchenDefaults.fillLabel(lvl), fontSize = 11.5.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = portionsTxt,
                    onValueChange = { portionsTxt = it.filter { c -> c.isDigit() } },
                    label = { Text("Est. solo portions", fontSize = 11.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Perishable", fontSize = 12.5.sp, color = TijoriColors.Text)
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = isPerishable, onCheckedChange = { isPerishable = it })
                }
            }
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val zoneKind = kitchen.zones.firstOrNull { it.id == zoneId }?.kind ?: "DRY"
                        val (defQty, defUnit) = KitchenEngine.defaultQtyForItem(name.trim(), category, zoneKind)
                        val parsedQty = portionsTxt.toIntOrNull()?.takeIf { it > 0 } ?: defQty
                        val safeDays = KitchenEngine.safeFreshnessDays(name.trim(), category, zoneKind)
                        val initCap = when (fill) {
                            "LOW" -> maxOf(defQty, parsedQty * 4)
                            "HALF" -> maxOf(defQty, parsedQty * 2)
                            "THREE_QUARTER" -> maxOf(defQty, (parsedQty * 4 + 2) / 3)
                            else -> maxOf(defQty, parsedQty)
                        }
                        vm.addManualPantryItem(
                            item = PantryItem(
                                id = "pi_${System.currentTimeMillis()}",
                                zoneId = zoneId,
                                name = name.trim(),
                                category = category,
                                fillLevel = fill,
                                estimatedPortions = parsedQty,
                                capacity = initCap,
                                portionUnit = defUnit,
                                isPerishable = isPerishable || zoneKind == "FREEZER",
                                addedDate = todayIso(),
                                freshDays = safeDays,
                                dabbaSize = dabbaSize
                            ),
                            consumeDabbaId = consumeDabbaId
                        )
                    }
                },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Save to Pantry", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun KitchenImportExportSheet(
    vm: TijoriViewModel,
    jsonText: String,
    onPickJsonFile: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val kitchen by vm.kitchen.collectAsState()
    var mode by remember { mutableStateOf(KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val parsedResult = remember(jsonText, kitchen.zones) {
        if (jsonText.isBlank()) null
        else KitchenInventoryCodec.parse(jsonText, existingZones = kitchen.zones)
    }
    val parsedOk = parsedResult?.getOrNull()
    val parseError = parsedResult?.exceptionOrNull()?.message

    fun exportKitchenFile() {
        try {
            val content = vm.exportKitchenInventoryJson()
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "tijori-kitchen-${todayIso()}.json")
            file.writeText(content)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Export Kitchen Inventory JSON"))
        } catch (e: Exception) {
            vm.showMessage("Export failed: ${e.message}")
        }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeKitchenImportExportSheet() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TijoriColors.Hairline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Import / Export Kitchen JSON",
                style = MaterialTheme.typography.headlineSmall,
                color = TijoriColors.TextBright
            )
            Text(
                "Paste JSON from Gemini or pick a .json file. Supports zones, items, emptyDabbas, utensils (or vada), profile, shopItems & priceHistory.",
                style = MaterialTheme.typography.bodySmall,
                color = TijoriColors.TextDim
            )

            // Action buttons row: Pick file | Paste | Export JSON
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onPickJsonFile,
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    modifier = Modifier.weight(1f).height(42.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pick .json", fontSize = 11.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        val pasted = clipboard.getText()?.text.orEmpty()
                        if (pasted.isNotBlank()) vm.updateKitchenImportSheetText(pasted)
                        else vm.showMessage("Clipboard is empty")
                    },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    modifier = Modifier.weight(0.85f).height(42.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = TijoriColors.Text, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Paste", fontSize = 11.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { exportKitchenFile() },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    modifier = Modifier.weight(0.95f).height(42.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.IosShare, contentDescription = null, tint = TijoriColors.Free, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export", fontSize = 11.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                }
            }

            // Editable JSON box
            OutlinedTextField(
                value = jsonText,
                onValueChange = { vm.updateKitchenImportSheetText(it) },
                label = { Text("Kitchen JSON (markdown fences OK)") },
                placeholder = { Text("{\"zones\": [...], \"items\": [...], \"vada\": [...]}") },
                minLines = 6,
                maxLines = 12,
                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                modifier = Modifier.fillMaxWidth()
            )

            // Live validation & preview card
            if (parseError != null) {
                Surface(
                    shape = RoundedCornerShape(TijoriDimens.RowRadius),
                    color = TijoriColors.DueSoft,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.DueBorder, RoundedCornerShape(TijoriDimens.RowRadius))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = TijoriColors.Due, modifier = Modifier.size(18.dp))
                        Text(parseError, style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextBright)
                    }
                }
            } else if (parsedOk != null) {
                Surface(
                    shape = RoundedCornerShape(TijoriDimens.RowRadius),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(TijoriDimens.RowRadius))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = buildString {
                                append("${parsedOk.zones.size} zones · ${parsedOk.items.size} items · ${parsedOk.emptyDabbas.size} empty dabbas · ${parsedOk.utensils.size} vada")
                                if (parsedOk.gearCount > 0) append(" · ${parsedOk.gearCount} gear")
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.TextBright
                        )
                        val zoneNames = parsedOk.zones.associate { it.id to it.name }
                        val grouped = parsedOk.items.groupBy { zoneNames[it.zoneId] ?: "Kitchen" }
                        grouped.entries.take(5).forEach { (zName, zItems) ->
                            val sample = zItems.take(4).joinToString(", ") { it.name }
                            val more = if (zItems.size > 4) " +${zItems.size - 4}" else ""
                            Text("$zName: $sample$more", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                        }
                        if (parsedOk.utensils.isNotEmpty()) {
                            val vadaPreview = parsedOk.utensils.take(5).joinToString(", ") {
                                if (it.count > 1) "${it.name}×${it.count}" else it.name
                            }
                            val moreV = if (parsedOk.utensils.size > 5) " +${parsedOk.utensils.size - 5}" else ""
                            Text("Vada: $vadaPreview$moreV", style = MaterialTheme.typography.bodySmall, color = TijoriColors.KitchenAccent)
                        }
                    }
                }
            }

            // Mode toggle chips: Replace Inventory vs Merge / Update
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val replaceSel = mode == KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY
                Surface(
                    onClick = { mode = KitchenInventoryCodec.ImportMode.REPLACE_INVENTORY },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    color = if (replaceSel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (replaceSel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(TijoriDimens.FullPill)) else Modifier)
                ) {
                    Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Replace Inventory",
                            fontSize = 12.5.sp,
                            fontWeight = if (replaceSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (replaceSel) TijoriColors.TextBright else TijoriColors.TextDim
                        )
                    }
                }
                val mergeSel = mode == KitchenInventoryCodec.ImportMode.MERGE
                Surface(
                    onClick = { mode = KitchenInventoryCodec.ImportMode.MERGE },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    color = if (mergeSel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (mergeSel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(TijoriDimens.FullPill)) else Modifier)
                ) {
                    Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Merge / Update",
                            fontSize = 12.5.sp,
                            fontWeight = if (mergeSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (mergeSel) TijoriColors.TextBright else TijoriColors.TextDim
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val res = vm.importKitchenInventory(jsonText, mode)
                    res.onFailure { err -> vm.showMessage(err.message ?: "Import failed") }
                },
                enabled = parsedOk != null,
                shape = RoundedCornerShape(TijoriDimens.FullPill),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Apply to Kitchen", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

