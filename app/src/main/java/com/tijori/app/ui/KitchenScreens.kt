@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import java.time.LocalTime
import java.time.temporal.ChronoUnit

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
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                Text(".", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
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
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        badges.take(2).forEach { tag ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.SurfaceAlt
            ) {
                Text(
                    tag,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = TijoriColors.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 1: KITCHEN TODAY (10-Second Daily Dashboard)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenTodayScreen(
    vm: TijoriViewModel,
    onSnapMealCamera: (hint: String) -> Unit,
    onPickMealGallery: (hint: String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val entries by vm.entries.collectAsState()
    val plateDrafts by vm.plateDrafts.collectAsState()
    val groceryDrafts by vm.groceryDrafts.collectAsState()
    val isSyncing by vm.isSyncing.collectAsState()
    val isAdjusting by vm.isAdjustingMeal.collectAsState()
    val view = LocalView.current

    val todayStr = todayIso()
    val todayDate = LocalDate.now()
    val nowTime = LocalTime.now()
    val defaultSlot = remember(todayStr, nowTime.hour, nowTime.minute / 30) {
        KitchenEngine.timeWindowSlot(nowTime.hour, nowTime.minute)
    }
    var selectedSlot by remember(defaultSlot) { mutableStateOf(defaultSlot) }

    val todayLogs = remember(kitchen.mealLogs, todayStr) { kitchen.mealLogs.filter { it.date == todayStr } }
    val kcalEaten = todayLogs.sumOf { it.kcal }
    val protEaten = todayLogs.sumOf { it.proteinG }
    val carbsEaten = todayLogs.sumOf { it.carbsG }
    val fatEaten = todayLogs.sumOf { it.fatG }
    val fiberEaten = todayLogs.sumOf { it.fiberG }

    val kcalTarget = kitchen.profile.dailyKcalTarget.coerceAtLeast(1000)
    val protTarget = kitchen.profile.dailyProteinTarget.coerceAtLeast(50)
    val fiberTarget = kitchen.profile.dailyFiberTarget.coerceAtLeast(10)
    val kcalLeft = (kcalTarget - kcalEaten).coerceAtLeast(0)
    val protLeft = (protTarget - protEaten).coerceAtLeast(0)
    val kcalFrac = (kcalEaten.toFloat() / kcalTarget.toFloat()).coerceIn(0f, 1f)
    val protFrac = (protEaten.toFloat() / protTarget.toFloat()).coerceIn(0f, 1f)
    val fiberFrac = (fiberEaten.toFloat() / fiberTarget.toFloat()).coerceIn(0f, 1f)

    val todayPlan = remember(kitchen.mealPlan, todayStr) {
        KitchenEngine.selectDayPlan(kitchen.mealPlan, todayStr)
    }
    val focusedMeal = remember(todayPlan, selectedSlot) {
        todayPlan?.meals?.firstOrNull { KitchenEngine.normalizeSlot(it.slot) == selectedSlot }
            ?: todayPlan?.meals?.firstOrNull()
    }
    val expiringAlerts = remember(kitchen.items, todayStr) {
        KitchenEngine.computeExpiringSoon(kitchen.items, todayDate)
    }
    val prepNudges = remember(kitchen.mealPlan, todayStr) {
        KitchenEngine.computePrepAheadNudges(kitchen.mealPlan, todayStr)
    }
    val showInlineFridgeCheck = remember(kitchen.lastFridgeCheckDate, kitchen.dismissedFridgeCheckDate, kitchen.items, todayStr) {
        KitchenEngine.shouldShowQuickFridgeCheck(kitchen.lastFridgeCheckDate, kitchen.dismissedFridgeCheckDate, kitchen.items, todayDate)
    }
    val hasMorningOrLunchLogged = todayLogs.any {
        val s = KitchenEngine.normalizeSlot(it.slot)
        s == KitchenEngine.SLOT_MORNING || s == KitchenEngine.SLOT_LUNCH
    }
    val dinnerLogged = todayLogs.any { KitchenEngine.normalizeSlot(it.slot) == KitchenEngine.SLOT_DINNER }
    val foodRoi = remember(entries, kitchen, todayStr) {
        FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = 30, asOfDate = todayStr)
    }

    var showWeightDialog by remember { mutableStateOf(false) }
    var showAddUsualDialog by remember { mutableStateOf(false) }
    var expandFoodRoi by remember { mutableStateOf(false) }

    PullToRefreshBox(
        isRefreshing = isSyncing,
        onRefresh = { vm.syncNow(silent = false) },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KitchenTopHeader(
                title = "Kitchen",
                subtitle = "${kitchen.profile.weightKg} kg · Solo 9–6 Kathmandu",
                vm = vm
            )

            // 1. Compact Macro Summary Bar (replaces giant calorie ring!)
            Surface(
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = "$kcalLeft",
                                style = TabularNumStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                                color = if (kcalEaten > kcalTarget + 120) TijoriColors.Due else TijoriColors.TextBright
                            )
                            Text(
                                text = "kcal left / $kcalTarget",
                                fontSize = 12.sp,
                                color = TijoriColors.TextDim,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                        Text(
                            text = "${kcalEaten} eaten",
                            style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                            color = TijoriColors.KitchenAccent,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }

                    // Slim kcal progress bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(TijoriColors.Bg)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(kcalFrac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (kcalEaten > kcalTarget + 120) TijoriColors.Due else TijoriColors.KitchenAccent)
                        )
                    }

                    // Compact Protein / Fiber / C-F row
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompactMacroCell(
                            label = "Protein",
                            value = "${protEaten}/${protTarget}g",
                            fraction = protFrac,
                            barColor = TijoriColors.Accent,
                            modifier = Modifier.weight(1.1f)
                        )
                        CompactMacroCell(
                            label = "Fiber",
                            value = "${fiberEaten}/${fiberTarget}g",
                            fraction = fiberFrac,
                            barColor = TijoriColors.KitchenAccent,
                            modifier = Modifier.weight(0.95f)
                        )
                        Column(modifier = Modifier.weight(0.85f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Carbs / Fat", fontSize = 10.5.sp, color = TijoriColors.TextDim, maxLines = 1)
                            Text(
                                "${carbsEaten}g · ${fatEaten}g",
                                style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = TijoriColors.TextBright,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 2. Time-Aware "Up Next" Card (Single Focus) with 3-pill slot switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(TijoriColors.Surface)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf(
                    KitchenEngine.SLOT_MORNING to "Morning",
                    KitchenEngine.SLOT_LUNCH to "Lunch",
                    KitchenEngine.SLOT_DINNER to "Dinner"
                ).forEach { (slotKey, lbl) ->
                    val sel = selectedSlot == slotKey
                    val isNow = defaultSlot == slotKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (sel) TijoriColors.KitchenSoft else TijoriColors.Surface)
                            .clickable {
                                TijoriHaptics.tick(view)
                                selectedSlot = slotKey
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isNow && !sel) "• $lbl" else lbl,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                            maxLines = 1
                        )
                    }
                }
            }

            if (focusedMeal != null) {
                val badges = remember(focusedMeal) { KitchenEngine.sanitizeGearBadge(focusedMeal.gearBadge, focusedMeal.gear) }
                val slotLogged = todayLogs.any {
                    KitchenEngine.normalizeSlot(it.slot) == KitchenEngine.normalizeSlot(focusedMeal.slot) ||
                        it.title.equals(focusedMeal.title, ignoreCase = true)
                }
                Surface(
                    shape = RoundedCornerShape(TijoriDimens.CardRadius),
                    color = TijoriColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        // Locked header row: Slot · Prep min (left) + Protein · kcal pill (right)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${KitchenEngine.shortSlotLabel(focusedMeal.slot)} · ${focusedMeal.cookMinutes} min",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TijoriColors.KitchenAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                                Text(
                                    "${focusedMeal.proteinG}g P · ${focusedMeal.kcal} kcal",
                                    style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                    color = TijoriColors.TextBright,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            focusedMeal.title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = TijoriColors.TextBright,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            GearBadgeChips(badges)
                            if (focusedMeal.prepAhead.isNotBlank()) {
                                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.DueSoft) {
                                    Text(
                                        focusedMeal.prepAhead,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TijoriColors.Due,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { vm.openCookMode(focusedMeal) },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1.1f).heightIn(min = 42.dp)
                            ) {
                                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Cook", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { vm.quickLogPlannedMeal(focusedMeal) },
                                enabled = !slotLogged,
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 42.dp)
                            ) {
                                Text(
                                    if (slotLogged) "Eaten ✓" else "Mark Eaten",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (slotLogged) TijoriColors.Accent else TijoriColors.TextBright,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("No 4-day plan yet", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text("Tap Chef to generate meals from your pantry.", fontSize = 12.sp, color = TijoriColors.TextDim)
                        }
                        Button(
                            onClick = { vm.selectKitchenTab(KitchenTab.Chef) },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text("Open Chef", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            // 3. 1-Tap "My Usuals" Quick-Log Strip
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("My Usuals", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                    Text(
                        "+ Custom",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.KitchenAccent,
                        modifier = Modifier.clickable { showAddUsualDialog = true }.padding(4.dp)
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(kitchen.usualMeals, key = { it.id }) { u ->
                        Surface(
                            onClick = {
                                TijoriHaptics.confirm(view)
                                vm.quickLogUsualMeal(u)
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.Surface,
                            modifier = Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(u.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, maxLines = 1)
                                Text("${u.kcal}", fontSize = 10.5.sp, color = TijoriColors.KitchenAccent, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 4. Live Remaining Dinner Budget & "Adjust Tonight"
            if (hasMorningOrLunchLogged && !dinnerLogged) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Tonight's budget", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                            Text(
                                "$kcalLeft kcal · ${protLeft}g P left",
                                style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                color = TijoriColors.TextBright,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = {
                                val targetDate = todayPlan?.date ?: todayStr
                                vm.adjustPlannedMeal(
                                    targetDate = targetDate,
                                    targetSlot = KitchenEngine.SLOT_DINNER,
                                    reason = "Rebalance tonight's dinner to fit remaining budget: $kcalLeft kcal and ${protLeft}g protein left today",
                                    targetKcal = kcalLeft.coerceIn(250, 950),
                                    targetProteinG = protLeft.coerceIn(20, 75)
                                )
                            },
                            enabled = !isAdjusting,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            if (isAdjusting) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                            else Text("Adjust Tonight", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            // 5. "Use Soon" & Prep-Ahead Horizontal Strip
            if (expiringAlerts.isNotEmpty() || prepNudges.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Use Soon & Prep Ahead", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(prepNudges) { nudge ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.KitchenSoft,
                                modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                            ) {
                                Text("⏳ $nudge", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.KitchenAccent, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp), maxLines = 1)
                            }
                        }
                        items(expiringAlerts.take(6), key = { it.item.id }) { alert ->
                            val urgent = alert.daysLeft <= 2
                            Surface(
                                onClick = {
                                    vm.selectPantrySubTab(0)
                                    vm.selectKitchenTab(KitchenTab.Pantry)
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = if (urgent) TijoriColors.DueSoft else TijoriColors.Surface
                            ) {
                                Text(
                                    alert.shortLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (urgent) TijoriColors.Due else TijoriColors.TextBright,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Dismissible Quick Fridge Check (every 3-4 days)
            if (showInlineFridgeCheck) {
                QuickFridgeCheckInlineCard(
                    items = expiringAlerts.map { it.item }.ifEmpty { kitchen.items.filter { it.fillLevel != "EMPTY" && it.isPerishable } }.take(4),
                    onConfirm = { still, gone -> vm.confirmQuickFridgeCheck(still, gone) },
                    onDismiss = { vm.dismissQuickFridgeCheck() }
                )
            }

            // Subtle Finance -> Kitchen Chat bridge prompt
            val latestDraftRs = plateDrafts.firstOrNull()?.amountRs ?: groceryDrafts.firstOrNull()?.amountRs
            val latestDraftLabel = plateDrafts.firstOrNull()?.title ?: groceryDrafts.firstOrNull()?.candidateItems?.joinToString(", ")
            if (latestDraftRs != null && !latestDraftLabel.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = TijoriColors.SurfaceV2,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.AccentBorder.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Log items from your ${fmtRs(latestDraftRs)} spend in Kitchen Chat?",
                            fontSize = 12.sp,
                            color = TijoriColors.TextBright,
                            modifier = Modifier.weight(1f).padding(end = 6.dp),
                            maxLines = 2
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                onClick = {
                                    plateDrafts.firstOrNull()?.let { vm.dismissPlateDraft(it.id) }
                                    groceryDrafts.firstOrNull()?.let { vm.dismissGroceryDraft(it.id) }
                                    vm.openKitchenChat(autoStartVoice = false)
                                    vm.sendKitchenChat("I spent ${fmtRs(latestDraftRs)} on $latestDraftLabel — help me log it or update pantry.")
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.AccentSoft
                            ) {
                                Text("Open", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), maxLines = 1)
                            }
                            IconButton(
                                onClick = {
                                    plateDrafts.firstOrNull()?.let { vm.dismissPlateDraft(it.id) }
                                    groceryDrafts.firstOrNull()?.let { vm.dismissGroceryDraft(it.id) }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            // 6. Footer: Logged Today, compact Food ROI, Weight Check-in
            Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Logged Today (${todayLogs.size})", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text(
                            "+ Photo",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.KitchenAccent,
                            modifier = Modifier.clickable { onSnapMealCamera("") }.padding(4.dp)
                        )
                    }
                    if (todayLogs.isEmpty()) {
                        Text("Tap a Usual chip above, Mark Eaten, or use the Mic FAB.", fontSize = 12.sp, color = TijoriColors.TextDim)
                    } else {
                        todayLogs.forEach { m ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TijoriColors.Bg)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                    Text(m.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${KitchenEngine.shortSlotLabel(m.slot)} · ${m.kcal} kcal · ${m.proteinG}g P${if (m.ateOutside) " · Outside" else ""}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                }
                                IconButton(onClick = { vm.deleteMealLog(m.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Compact Food ROI
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { expandFoodRoi = !expandFoodRoi },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Food ROI · 30d", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent)
                            Text("Home ${fmtRs(foodRoi.grocerySpendRs)} · Outside ${fmtRs(foodRoi.outsideSpendRs)}", fontSize = 13.sp, color = TijoriColors.TextBright)
                        }
                        Icon(if (expandFoodRoi) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = TijoriColors.TextDim)
                    }
                    AnimatedVisibility(visible = expandFoodRoi) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(foodRoi.smartInsight, fontSize = 12.sp, color = TijoriColors.TextDim)
                            TextButton(
                                onClick = {
                                    vm.selectPantrySubTab(1)
                                    vm.selectKitchenTab(KitchenTab.Pantry)
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("Open Buy List →", fontSize = 12.sp, color = TijoriColors.Accent)
                            }
                        }
                    }
                }
            }

            // Weight Check-in
            Surface(onClick = { showWeightDialog = true }, shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Weight Check-in", fontSize = 12.sp, color = TijoriColors.TextDim)
                        Text("${kitchen.profile.weightKg} kg · ${kitchen.profile.heightCm} cm", style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = TijoriColors.TextBright)
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceAlt) {
                        Text("Log kg", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
        }
    }

    if (showWeightDialog) {
        var wTxt by remember { mutableStateOf(kitchen.profile.weightKg.toString()) }
        AlertDialog(
            onDismissRequest = { showWeightDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Log Current Weight", color = TijoriColors.TextBright) },
            text = {
                OutlinedTextField(
                    value = wTxt,
                    onValueChange = { wTxt = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Weight (kg)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    wTxt.toDoubleOrNull()?.let { if (it in 35.0..200.0) vm.logKitchenWeight(it) }
                    showWeightDialog = false
                }) { Text("Save", color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showWeightDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }

    if (showAddUsualDialog) {
        var uName by remember { mutableStateOf("") }
        var uKcal by remember { mutableStateOf("200") }
        var uProt by remember { mutableStateOf("12") }
        AlertDialog(
            onDismissRequest = { showAddUsualDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Add Custom Usual", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = uName, onValueChange = { uName = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = uKcal, onValueChange = { uKcal = it.filter { c -> c.isDigit() } }, label = { Text("kcal") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = uProt, onValueChange = { uProt = it.filter { c -> c.isDigit() } }, label = { Text("Protein g") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (uName.isNotBlank()) {
                        vm.addUsualMeal(UsualMeal(label = uName.trim(), slot = defaultSlot, kcal = uKcal.toIntOrNull() ?: 200, proteinG = uProt.toIntOrNull() ?: 10))
                        showAddUsualDialog = false
                    }
                }) { Text("Add", color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddUsualDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }
}

@Composable
private fun CompactMacroCell(
    label: String,
    value: String,
    fraction: Float,
    barColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 10.5.sp, color = TijoriColors.TextDim, maxLines = 1)
            Text(value, style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.TextBright, maxLines = 1)
        }
        Box(modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)).background(TijoriColors.Bg)) {
            Box(modifier = Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(999.dp)).background(barColor))
        }
    }
}

@Composable
fun QuickFridgeCheckInlineCard(
    items: List<PantryItem>,
    onConfirm: (stillIds: List<String>, goneIds: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) return
    val goneSet = remember(items) { mutableStateListOf<String>() }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = TijoriColors.Surface,
        modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Quick Fridge Check", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                Text("Dismiss", fontSize = 11.5.sp, color = TijoriColors.TextDim, modifier = Modifier.clickable(onClick = onDismiss))
            }
            Text("Still have ${items.joinToString(", ") { it.name }}?", fontSize = 12.sp, color = TijoriColors.TextDim)
            items.forEach { item ->
                val isGone = item.id in goneSet
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TijoriColors.Bg).padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.name, fontSize = 13.sp, color = if (isGone) TijoriColors.TextDim else TijoriColors.TextBright, textDecoration = if (isGone) TextDecoration.LineThrough else TextDecoration.None)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = { goneSet.remove(item.id) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (!isGone) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt
                        ) {
                            Text("✓", fontSize = 12.sp, color = if (!isGone) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                        Surface(
                            onClick = { if (!isGone) goneSet.add(item.id) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (isGone) TijoriColors.DueSoft else TijoriColors.SurfaceAlt
                        ) {
                            Text("Gone", fontSize = 11.sp, color = if (isGone) TijoriColors.Due else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    }
                }
            }
            Button(
                onClick = {
                    val gone = goneSet.toList()
                    val still = items.map { it.id }.filterNot { it in gone }
                    onConfirm(still, gone)
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(40.dp)
            ) {
                Text("Save Check", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 3: KITCHEN CHEF (Clean 4-Day Plan & Full-Screen Cook Mode)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenChefScreen(
    vm: TijoriViewModel
) {
    val kitchen by vm.kitchen.collectAsState()
    val isGenerating by vm.isGeneratingMealPlan.collectAsState()
    val isAdjusting by vm.isAdjustingMeal.collectAsState()
    var subMode by remember { mutableStateOf(0) } // 0 = 4-Day Plan, 1 = Upgrade (1–2 Buys)
    var selectedDayIdx by remember { mutableIntStateOf(0) }
    var expandInsight by remember { mutableStateOf(false) }
    var swapTarget by remember { mutableStateOf<Pair<String, MealSlotPlan>?>(null) }
    val plan = kitchen.mealPlan
    val todayStr = todayIso()
    val todayLogs = remember(kitchen.mealLogs, todayStr) { kitchen.mealLogs.filter { it.date == todayStr } }
    val remKcal = (kitchen.profile.dailyKcalTarget - todayLogs.sumOf { it.kcal }).coerceAtLeast(250)
    val remProt = (kitchen.profile.dailyProteinTarget - todayLogs.sumOf { it.proteinG }).coerceAtLeast(20)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        KitchenTopHeader(
            title = "Chef",
            subtitle = plan?.let { "AI Priority · via ${it.model.ifBlank { AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second }}" }
                ?: "AI Priority · ${AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second}",
            vm = vm
        )

        // Compact collapsible Kitchen Insight banner (2 lines preview!)
        if (plan != null && plan.coachNote.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = TijoriColors.KitchenSoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .clickable { expandInsight = !expandInsight }
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Kitchen Insight · Priority AI", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                        Icon(if (expandInsight) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        plan.coachNote,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = TijoriColors.TextBright,
                        maxLines = if (expandInsight) 10 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Mode Switcher + Regenerate 4-Day Plan icon
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.dp)).background(TijoriColors.Surface).padding(3.dp)
            ) {
                listOf("4-Day Plan", "Upgrade (1–2 Buys)").forEachIndexed { idx, lbl ->
                    val active = subMode == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) TijoriColors.KitchenSoft else TijoriColors.Surface)
                            .clickable { subMode = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) TijoriColors.TextBright else TijoriColors.TextDim, maxLines = 1)
                    }
                }
            }
            Surface(
                onClick = { if (!isGenerating) vm.generateFourDayMealPlan() },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.KitchenSolid
            ) {
                Box(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                    if (isGenerating || isAdjusting) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                    else Icon(Icons.Rounded.AutoAwesome, contentDescription = "Refresh 4-day plan", tint = TijoriColors.Bg, modifier = Modifier.size(17.dp))
                }
            }
        }

        if (plan == null) {
            Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No 4-Day Plan Cached Yet", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    Text(
                        "Generate 4 days of solo Kathmandu meals (Chicken-forward, Buff/Pork-free, 1-mug mornings, post-7 PM dinners) matched to your pantry & vada.",
                        fontSize = 12.5.sp,
                        color = TijoriColors.TextDim
                    )
                    Button(
                        onClick = { vm.generateFourDayMealPlan() },
                        enabled = !isGenerating,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(if (isGenerating) "Flagship AI crafting 4 days…" else "Generate 4-Day Backup Plan", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else if (subMode == 0) {
            // Day switcher
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                plan.days.forEachIndexed { idx, d ->
                    val sel = selectedDayIdx.coerceIn(0, plan.days.lastIndex) == idx
                    Surface(
                        onClick = { selectedDayIdx = idx },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Surface,
                        modifier = if (sel) Modifier.border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                    ) {
                        Text(
                            text = d.dayLabel,
                            fontSize = 12.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            val dayPlan = plan.days.getOrNull(selectedDayIdx.coerceIn(0, plan.days.lastIndex))
            dayPlan?.meals?.forEach { meal ->
                ChefRecipeCard(
                    meal = meal,
                    onOpenCookMode = { vm.openCookMode(meal) },
                    onSwapClick = { swapTarget = dayPlan.date to meal },
                    onMarkEaten = { vm.quickLogPlannedMeal(meal) }
                )
            }
        } else {
            if (plan.upgradeIdeas.isEmpty()) {
                Text("Regenerate the 4-day plan to fetch fresh 1–2 buy recipe upgrades.", fontSize = 13.sp, color = TijoriColors.TextDim)
            } else {
                plan.upgradeIdeas.forEach { idea ->
                    var expanded by remember(idea.title) { mutableStateOf(false) }
                    val badges = remember(idea) { KitchenEngine.sanitizeGearBadge(idea.gearBadge, idea.gear) }
                    Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${KitchenEngine.shortSlotLabel(idea.slot)} · ${idea.cookMinutes}m",
                                    fontSize = 11.5.sp,
                                    color = TijoriColors.KitchenAccent,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                                    Text("${idea.proteinG}g P · ${idea.kcal} kcal", style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold), color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp), maxLines = 1)
                                }
                            }
                            Text(idea.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                            GearBadgeChips(badges)
                            if (idea.whyGood.isNotBlank()) Text(idea.whyGood, fontSize = 12.sp, color = TijoriColors.TextDim)
                            if (idea.missingIngredients.isNotEmpty()) {
                                Text("Buy (1–2 items): ${idea.missingIngredients.joinToString(", ")}", fontSize = 12.sp, color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Medium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        idea.missingIngredients.forEach { ing ->
                                            vm.addShopItem(name = ing, category = FoodEconomyEngine.guessKitchenCategory(ing), quantityHint = "For ${idea.title.take(18)}", reason = "Recipe")
                                        }
                                        vm.showMessage("Added ${idea.missingIngredients.size} item(s) to Buy List")
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                    modifier = Modifier.weight(1f).height(40.dp)
                                ) {
                                    Text("+ Add to Buy List", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                if (idea.steps.isNotEmpty()) {
                                    OutlinedButton(onClick = { expanded = !expanded }, shape = RoundedCornerShape(999.dp), modifier = Modifier.height(40.dp)) {
                                        Text(if (expanded) "Hide" else "Steps", fontSize = 12.sp, color = TijoriColors.Text, maxLines = 1)
                                    }
                                }
                            }
                            AnimatedVisibility(visible = expanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                                    idea.steps.forEachIndexed { i, st ->
                                        Text("${i + 1}. $st", fontSize = 12.sp, color = TijoriColors.Text, lineHeight = 17.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }

    // 1-Tap Panic / Swap Menu Dialog
    swapTarget?.let { (date, meal) ->
        AlertDialog(
            onDismissRequest = { swapTarget = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Swap ${KitchenEngine.shortSlotLabel(meal.slot)}", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Forgot to soak / thaw (15m zero-prep)" to "Forgot to soak or thaw anything; needs a 15-minute zero-prep meal using only fridge/dry items.",
                        "Too tired (Air Fryer / 1-pan)" to "Too tired after 7 PM work; give me a super easy 15-min Air Fryer or 1-pan meal.",
                        "Rebalance for today's macros" to "Rebalance to fit today's remaining budget: $remKcal kcal and ${remProt}g protein.",
                        "Surprise me (Chicken / Eggs)" to "Surprise me with an appetizing solo high-protein Chicken or Egg Nepali dish (NO buff/pork)."
                    ).forEach { (label, reason) ->
                        Surface(
                            onClick = {
                                swapTarget = null
                                vm.adjustPlannedMeal(date, meal.slot, reason, if (reason.contains("Rebalance")) remKcal else meal.kcal, if (reason.contains("Rebalance")) remProt else meal.proteinG)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = TijoriColors.Bg,
                            modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.Hairline, RoundedCornerShape(14.dp))
                        ) {
                            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 13.dp, vertical = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { swapTarget = null }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}

@Composable
private fun ChefRecipeCard(
    meal: MealSlotPlan,
    onOpenCookMode: () -> Unit,
    onSwapClick: () -> Unit,
    onMarkEaten: () -> Unit
) {
    val badges = remember(meal) { KitchenEngine.sanitizeGearBadge(meal.gearBadge, meal.gear) }
    Surface(
        onClick = onOpenCookMode,
        shape = RoundedCornerShape(20.dp),
        color = TijoriColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            // Locked top row: Slot · Prep min (left, ellipsized) + P · kcal pill (right, pinned)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${KitchenEngine.shortSlotLabel(meal.slot)} · ${meal.cookMinutes} min",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.KitchenAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                    Text(
                        "${meal.proteinG}g P · ${meal.kcal} kcal",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Text(meal.title, fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright, maxLines = 2, overflow = TextOverflow.Ellipsis)

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                GearBadgeChips(badges)
                if (meal.prepAhead.isNotBlank()) {
                    Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.KitchenSoft) {
                        Text(meal.prepAhead, fontSize = 10.5.sp, color = TijoriColors.KitchenAccent, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), maxLines = 1)
                    }
                }
                if (meal.expiryRescue.isNotBlank()) {
                    Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.DueSoft) {
                        Text("Uses expiring: ${meal.expiryRescue}", fontSize = 10.5.sp, color = TijoriColors.Due, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), maxLines = 1)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onOpenCookMode,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.15f).heightIn(min = 40.dp)
                ) {
                    Text("Cook Mode", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSwapClick,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.75f).heightIn(min = 40.dp)
                ) {
                    Text("Swap", fontSize = 12.sp, color = TijoriColors.KitchenAccent, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onMarkEaten,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.95f).heightIn(min = 40.dp)
                ) {
                    Text("Mark Eaten", fontSize = 11.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                }
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 4: KITCHEN PANTRY (Unified Stock | Buy List | Vada)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenPantryScreen(
    vm: TijoriViewModel,
    onSnapPantryCamera: (zoneId: String) -> Unit,
    onPickPantryGallery: (zoneId: String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val subTab by vm.pantrySubTab.collectAsState()
    val isScanning by vm.isScanningPantry.collectAsState()
    val showFridgeCheck by vm.showFridgeCheckSheet.collectAsState()
    val groceryDrafts by vm.groceryDrafts.collectAsState()
    val view = LocalView.current

    var showOverflowMenu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var stockFilter by remember { mutableStateOf("ACTIVE") } // ACTIVE | EXPIRING | LOW | ALL
    var zoneFilter by remember { mutableStateOf("ALL_ZONES") }
    var fillPickerItem by remember { mutableStateOf<PantryItem?>(null) }
    var editingItem by remember { mutableStateOf<PantryItem?>(null) }
    var showAddVadaDialog by remember { mutableStateOf(false) }

    // Buy List state
    var newBuyTxt by remember { mutableStateOf("") }
    var newBuyCat by remember { mutableStateOf("Produce") }
    var pricingItem by remember { mutableStateOf<ShopItem?>(null) }
    var priceInputTxt by remember { mutableStateOf("") }
    var justRestockedCount by remember { mutableIntStateOf(0) }
    var justRestockedEstimate by remember { mutableStateOf(0.0) }

    val today = LocalDate.now()
    val buyCount = kitchen.shopItems.count { !it.checked }
    val activeZoneId = if (zoneFilter != "ALL_ZONES") zoneFilter else (kitchen.zones.firstOrNull()?.id ?: "z_fridge")
    val expiringMap = remember(kitchen.items, todayIso()) {
        KitchenEngine.computeExpiringSoon(kitchen.items, today).associateBy { it.item.id }
    }
    val suggestedRestocks = remember(kitchen) {
        KitchenEngine.computeSuggestedRestocks(kitchen)
    }

    if (showFridgeCheck) {
        val perishables = kitchen.items.filter { it.fillLevel != "EMPTY" && it.isPerishable }.take(6)
        AlertDialog(
            onDismissRequest = { vm.closeFridgeCheckSheet() },
            containerColor = TijoriColors.Surface,
            title = { Text("Quick Fridge Check", color = TijoriColors.TextBright) },
            text = {
                if (perishables.isEmpty()) {
                    Text("No perishable items currently tracked in your fridge.", color = TijoriColors.TextDim, fontSize = 13.sp)
                } else {
                    QuickFridgeCheckInlineCard(
                        items = perishables,
                        onConfirm = { still, gone -> vm.confirmQuickFridgeCheck(still, gone) },
                        onDismiss = { vm.closeFridgeCheckSheet() }
                    )
                }
            },
            confirmButton = {
                if (perishables.isEmpty()) TextButton(onClick = { vm.closeFridgeCheckSheet() }) { Text("OK", color = TijoriColors.KitchenAccent) }
            }
        )
    }

    // Compact Fill Quick-Picker Dialog
    fillPickerItem?.let { target ->
        AlertDialog(
            onDismissRequest = { fillPickerItem = null },
            containerColor = TijoriColors.Surface,
            title = { Text(target.name, color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KitchenDefaults.FILL_LEVELS.forEach { lvl ->
                        val sel = target.fillLevel == lvl
                        Surface(
                            onClick = {
                                TijoriHaptics.tick(view)
                                vm.setPantryItemFill(target.id, lvl)
                                fillPickerItem = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                            modifier = Modifier.fillMaxWidth().border(1.dp, if (sel) TijoriColors.KitchenBorder else TijoriColors.Hairline, RoundedCornerShape(12.dp))
                        ) {
                            Text(
                                KitchenDefaults.fillLabel(lvl),
                                fontSize = 14.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                color = if (lvl == "LOW" || lvl == "EMPTY") TijoriColors.Due else TijoriColors.TextBright,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { fillPickerItem = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    // Edit / Delete Pantry Item Dialog
    editingItem?.let { target ->
        var eName by remember(target.id) { mutableStateOf(target.name) }
        var ePortions by remember(target.id) { mutableStateOf(target.estimatedPortions.toString()) }
        var eNote by remember(target.id) { mutableStateOf(target.note) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Edit Item", color = TijoriColors.TextBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = eName, onValueChange = { eName = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ePortions, onValueChange = { ePortions = it.filter { c -> c.isDigit() } }, label = { Text("Est. portions") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = eNote, onValueChange = { eNote = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (eName.isNotBlank()) {
                        vm.updatePantryItem(target.copy(name = eName.trim(), estimatedPortions = ePortions.toIntOrNull() ?: target.estimatedPortions, note = eNote.trim()))
                    }
                    editingItem = null
                }) { Text("Save", color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.deletePantryItem(target.id)
                    editingItem = null
                }) { Text("Delete", color = TijoriColors.Due) }
            }
        )
    }

    if (showAddVadaDialog) {
        var vName by remember { mutableStateOf("") }
        var vKind by remember { mutableStateOf("COOKWARE") }
        var vSize by remember { mutableStateOf("Medium") }
        var vCount by remember { mutableIntStateOf(1) }
        var vZoneId by remember { mutableStateOf(kitchen.zones.firstOrNull()?.id.orEmpty()) }
        var vNote by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddVadaDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Add Vada / Cookware", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(KitchenDefaults.UTENSIL_STARTER_CATALOG) { preset ->
                            Surface(onClick = { vName = preset }, shape = RoundedCornerShape(999.dp), color = if (vName == preset) TijoriColors.KitchenSoft else TijoriColors.Bg) {
                                Text(preset, fontSize = 11.5.sp, color = if (vName == preset) TijoriColors.KitchenAccent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }
                    OutlinedTextField(value = vName, onValueChange = { vName = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(KitchenDefaults.UTENSIL_KINDS) { k -> PantryFilterChip(KitchenDefaults.utensilKindLabel(k), vKind == k) { vKind = k } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        KitchenDefaults.UTENSIL_SIZES.forEach { sz ->
                            val sel = vSize == sz
                            Surface(onClick = { vSize = sz }, shape = RoundedCornerShape(10.dp), color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg, modifier = Modifier.weight(1f)) {
                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text(sz.take(3), fontSize = 11.5.sp, color = if (sel) TijoriColors.KitchenAccent else TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Count", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vCount = (vCount - 1).coerceAtLeast(1) }, modifier = Modifier.size(34.dp), contentPadding = PaddingValues(0.dp)) { Text("−") }
                            Text("$vCount", fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                            OutlinedButton(onClick = { vCount = (vCount + 1).coerceAtMost(20) }, modifier = Modifier.size(34.dp), contentPadding = PaddingValues(0.dp)) { Text("+") }
                        }
                    }
                    OutlinedTextField(value = vNote, onValueChange = { vNote = it }, label = { Text("Note (e.g. serving only, 2L)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (vName.isNotBlank()) {
                            vm.addOrUpdateUtensil(KitchenUtensil(id = "ut_${System.currentTimeMillis()}", name = vName.trim(), kind = vKind, size = vSize, count = vCount, zoneId = vZoneId, note = vNote.trim()))
                            showAddVadaDialog = false
                        }
                    },
                    enabled = vName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddVadaDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    if (pricingItem != null) {
        val target = pricingItem!!
        AlertDialog(
            onDismissRequest = { pricingItem = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Price · ${target.name}", color = TijoriColors.TextBright) },
            text = {
                OutlinedTextField(value = priceInputTxt, onValueChange = { priceInputTxt = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Price (Rs.)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    val px = priceInputTxt.toDoubleOrNull()
                    if (px != null && px > 0.0) {
                        vm.recordShopItemPrice(target.name, px, target.category)
                        pricingItem = null
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pricingItem = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    val checkedCount = kitchen.shopItems.count { it.checked }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KitchenTopHeader(
                title = "Pantry",
                subtitle = "${kitchen.items.count { it.fillLevel != "EMPTY" }} stocked · $buyCount to buy · ${kitchen.utensils.size} vada",
                vm = vm,
                trailing = {
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More pantry options", tint = TijoriColors.TextBright)
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = TijoriColors.SurfaceAlt
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import / Export JSON", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.DataObject, contentDescription = null, tint = TijoriColors.KitchenAccent) },
                                onClick = {
                                    showOverflowMenu = false
                                    vm.openKitchenImportExportSheet("")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Quick Fridge Check", color = TijoriColors.TextBright) },
                                leadingIcon = { Icon(Icons.Rounded.Kitchen, contentDescription = null, tint = TijoriColors.Accent) },
                                onClick = {
                                    showOverflowMenu = false
                                    vm.openFridgeCheckSheet()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Re-open Setup Wizard", color = TijoriColors.TextDim) },
                                leadingIcon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = TijoriColors.TextDim) },
                                onClick = {
                                    showOverflowMenu = false
                                    vm.reopenKitchenMappingWizard()
                                }
                            )
                        }
                    }
                }
            )

            // Top Segmented Switch: Stock | Buy List (N) | Vada (N)
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(TijoriColors.Surface).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf(
                    "Stock",
                    "Buy List ($buyCount)",
                    "Vada (${kitchen.utensils.size})"
                ).forEachIndexed { idx, lbl ->
                    val sel = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (sel) TijoriColors.KitchenSoft else TijoriColors.Surface)
                            .clickable {
                                TijoriHaptics.tick(view)
                                vm.selectPantrySubTab(idx)
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.KitchenAccent else TijoriColors.TextDim, maxLines = 1)
                    }
                }
            }

            when (subTab) {
                0 -> {
                    // Camera / Gallery / Manual quick row (kept inside Pantry!)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onSnapPantryCamera(activeZoneId) },
                            enabled = !isScanning,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.weight(1.1f).height(42.dp)
                        ) {
                            if (isScanning) CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                            else Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (isScanning) "Scanning…" else "Scan Shelf", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onPickPantryGallery(activeZoneId) },
                            enabled = !isScanning,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Gallery", tint = TijoriColors.Text, modifier = Modifier.size(16.dp))
                        }
                        OutlinedButton(
                            onClick = { vm.openManualPantryItemSheet(activeZoneId) },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(0.75f).height(42.dp)
                        ) {
                            Text("+ Add", fontSize = 12.5.sp, color = TijoriColors.TextBright, maxLines = 1)
                        }
                    }

                    // Search Bar
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search pantry items…", fontSize = 13.sp, color = TijoriColors.TextDim) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = TijoriColors.Surface,
                            unfocusedContainerColor = TijoriColors.Surface,
                            focusedBorderColor = TijoriColors.KitchenBorder,
                            unfocusedBorderColor = TijoriColors.Hairline,
                            focusedTextColor = TijoriColors.TextBright,
                            unfocusedTextColor = TijoriColors.Text
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Quick status filters: Active | Expiring | Low | All
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("ACTIVE" to "Active", "EXPIRING" to "Expiring (${expiringMap.size})", "LOW" to "Low", "ALL" to "All").forEach { (k, l) ->
                            PantryFilterChip(l, stockFilter == k) { stockFilter = k }
                        }
                    }

                    // Zone filter row
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PantryFilterChip("All Zones", zoneFilter == "ALL_ZONES") { zoneFilter = "ALL_ZONES" } }
                        items(kitchen.zones) { z ->
                            PantryFilterChip(z.name, zoneFilter == z.id) { zoneFilter = z.id }
                        }
                    }

                    val zoneNames = kitchen.zones.associate { it.id to it.name }
                    val q = searchQuery.trim().lowercase()
                    val filteredItems = kitchen.items.filter { item ->
                        if (q.isNotBlank() && !item.name.lowercase().contains(q) && !item.note.lowercase().contains(q)) return@filter false
                        if (zoneFilter != "ALL_ZONES" && item.zoneId != zoneFilter) return@filter false
                        when (stockFilter) {
                            "ACTIVE" -> item.fillLevel != "EMPTY" && !KitchenEngine.isStapleItem(item)
                            "EXPIRING" -> item.id in expiringMap
                            "LOW" -> item.fillLevel == "LOW" || item.fillLevel == "EMPTY"
                            else -> true
                        }
                    }.sortedWith(compareBy<PantryItem> { if (it.fillLevel == "EMPTY") 2 else if (it.fillLevel == "LOW") 0 else 1 }.thenBy { it.name })

                    if (filteredItems.isEmpty()) {
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Text("No matching items in this filter.", fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            filteredItems.forEach { item ->
                                val backup = if (item.fillLevel == "LOW" || item.fillLevel == "EMPTY") {
                                    KitchenEngine.detectBackupMatch(item, kitchen.items, kitchen.zones)
                                } else null
                                val isStaple = KitchenEngine.isStapleItem(item)
                                val pillBg = when (item.fillLevel) {
                                    "LOW", "EMPTY" -> TijoriColors.DueSoft
                                    "HALF" -> TijoriColors.KitchenSoft
                                    else -> TijoriColors.AccentSoft
                                }
                                val pillFg = when (item.fillLevel) {
                                    "LOW", "EMPTY" -> TijoriColors.Due
                                    "HALF" -> TijoriColors.KitchenAccent
                                    else -> TijoriColors.Accent
                                }

                                Surface(
                                    onClick = { editingItem = item },
                                    shape = RoundedCornerShape(14.dp),
                                    color = TijoriColors.Surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    item.name,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (item.fillLevel == "EMPTY") TijoriColors.TextDim else TijoriColors.TextBright,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val zNm = zoneNames[item.zoneId] ?: "Kitchen"
                                                val expTag = expiringMap[item.id]?.let { " · ${it.daysLeft}d" }.orEmpty()
                                                val tierTag = if (isStaple) " · Staple" else " · ~${item.estimatedPortions} ${item.portionUnit}"
                                                Text("$zNm$tierTag$expTag", fontSize = 11.5.sp, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Surface(
                                                onClick = {
                                                    TijoriHaptics.tick(view)
                                                    fillPickerItem = item
                                                },
                                                shape = RoundedCornerShape(999.dp),
                                                color = pillBg
                                            ) {
                                                Text(
                                                    KitchenDefaults.fillLabel(item.fillLevel),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = pillFg,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                        if (backup != null) {
                                            val (backupItem, backupZone) = backup
                                            Surface(
                                                onClick = {
                                                    TijoriHaptics.confirm(view)
                                                    vm.refillFromBackup(item.id, backupItem.id, item.name)
                                                },
                                                shape = RoundedCornerShape(999.dp),
                                                color = TijoriColors.AccentSoft
                                            ) {
                                                Text(
                                                    "Refill from $backupZone",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = TijoriColors.Accent,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Unified Smart Buy List (merged from old Shop tab!)
                    val cartEstimate = remember(kitchen.shopItems, kitchen.priceHistory) {
                        FoodEconomyEngine.estimateShopCart(kitchen.shopItems, kitchen.priceHistory)
                    }

                    // Restocked -> Log Rs. bridge banner
                    if (justRestockedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = TijoriColors.AccentSoft,
                            modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(16.dp))
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Moved $justRestockedCount bought item(s) to Pantry ✓", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                    Text("Log spend in Finance?", fontSize = 11.sp, color = TijoriColors.TextDim)
                                }
                                Button(
                                    onClick = {
                                        val px = justRestockedEstimate
                                        justRestockedCount = 0
                                        justRestockedEstimate = 0.0
                                        vm.openGroceryExpenseInFinance(prefillAmountRs = px)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                                ) { Text("Log Rs.", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }

                    // Quick add bar
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newBuyTxt,
                                    onValueChange = { newBuyTxt = it },
                                    placeholder = { Text("Add item to Buy List…", fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = {
                                        if (newBuyTxt.isNotBlank()) {
                                            vm.addShopItem(newBuyTxt.trim(), newBuyCat, "1 pack", "Manual")
                                            newBuyTxt = ""
                                        }
                                    }),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        if (newBuyTxt.isNotBlank()) {
                                            vm.addShopItem(newBuyTxt.trim(), newBuyCat, "1 pack", "Manual")
                                            newBuyTxt = ""
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                    modifier = Modifier.height(50.dp)
                                ) { Text("Add", fontWeight = FontWeight.Bold) }
                            }
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                KitchenDefaults.ITEM_CATEGORIES.forEach { cat ->
                                    PantryFilterChip(cat, newBuyCat == cat) { newBuyCat = cat }
                                }
                            }
                        }
                    }

                    // Finance Grocery Drafts bridge
                    if (groceryDrafts.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("From Tijori Finance (${groceryDrafts.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent)
                                groceryDrafts.take(3).forEach { draft ->
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${draft.candidateItems.joinToString(", ")} · ${fmtRs(draft.amountRs)}", fontSize = 12.sp, color = TijoriColors.TextBright, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        TextButton(onClick = { vm.confirmGroceryDraft(draft.id) }) { Text("Restock", fontSize = 11.5.sp, color = TijoriColors.Accent) }
                                    }
                                }
                            }
                        }
                    }

                    // Active Buy List items
                    if (kitchen.shopItems.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("TO BUY ($buyCount)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                                    if (cartEstimate.estimatedTotalRs > 0.0) {
                                        Text("~${fmtRs(cartEstimate.estimatedTotalRs)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent)
                                    }
                                }
                                kitchen.shopItems.sortedBy { it.checked }.forEach { item ->
                                    val stat = cartEstimate.perItemEstimates[item.id]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(TijoriColors.Bg)
                                            .clickable { vm.toggleShopItemChecked(item.id) }
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                            Icon(if (item.checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = null, tint = if (item.checked) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.size(19.dp))
                                            Column {
                                                Text(item.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None, color = if (item.checked) TijoriColors.TextDim else TijoriColors.TextBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${item.reason} · ${item.quantityHint}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (!item.checked) {
                                                Surface(
                                                    onClick = {
                                                        priceInputTxt = stat?.lastPriceRs?.toInt()?.toString().orEmpty()
                                                        pricingItem = item
                                                    },
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = TijoriColors.SurfaceAlt
                                                ) {
                                                    Text(stat?.let { "~${fmtRs(it.lastPriceRs)}" } ?: "Rs.", fontSize = 11.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                                }
                                            }
                                            IconButton(onClick = { vm.deleteShopItem(item.id) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Smart "Suggested Restocks" (never sits awkwardly empty!)
                    if (suggestedRestocks.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("SUGGESTED RESTOCKS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent)
                                suggestedRestocks.forEach { sug ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(TijoriColors.Bg).padding(horizontal = 11.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(sug.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${sug.reason} · ${sug.quantityHint}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                        }
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.tick(view)
                                                vm.addShopItem(sug.name, sug.category, sug.quantityHint, sug.reason)
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.KitchenSoft
                                        ) {
                                            Text("+ Add", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    // Vada / Cookware sub-tab
                    val zoneNames = kitchen.zones.associate { it.id to it.name }
                    Button(
                        onClick = { showAddVadaDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSoft, contentColor = TijoriColors.KitchenAccent),
                        modifier = Modifier.fillMaxWidth().height(42.dp).border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Add Vada / Cookware", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                    if (kitchen.utensils.isEmpty()) {
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Text("No vada added yet. Track Karai, Air Fryer, Rice Cooker, or serving warnings so Cook Mode stays accurate.", fontSize = 12.5.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        kitchen.utensils.forEach { u ->
                            Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(if (u.count > 1) "${u.name} ×${u.count}" else u.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                        val meta = listOfNotNull(KitchenDefaults.utensilKindLabel(u.kind), u.size, zoneNames[u.zoneId]).joinToString(" · ")
                                        Text(meta, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        if (u.note.isNotBlank()) Text(u.note, fontSize = 11.5.sp, color = TijoriColors.KitchenAccent)
                                    }
                                    IconButton(onClick = { vm.removeUtensil(u.id) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (subTab == 1 && checkedCount > 0) 150.dp else TijoriDimens.BottomNavClearance))
        }

        // Sticky Bottom Bar in Buy List when items are checked off as bought!
        if (subTab == 1 && checkedCount > 0) {
            val estPx = kitchen.shopItems.filter { it.checked }.sumOf { FoodEconomyEngine.matchPriceStat(it.name, kitchen.priceHistory)?.lastPriceRs ?: 0.0 }
            Surface(
                color = TijoriColors.SurfaceAlt,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            TijoriHaptics.confirm(view)
                            justRestockedEstimate = estPx
                            justRestockedCount = vm.restockCheckedShopItems()
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.weight(1.2f).height(46.dp)
                    ) {
                        Text("Move $checkedCount Bought to Pantry", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { vm.openGroceryExpenseInFinance(prefillAmountRs = estPx) },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Text(if (estPx > 0) "Log ${fmtRs(estPx)}" else "Log Rs.", fontSize = 11.5.sp, color = TijoriColors.Accent, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PantryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TijoriColors.KitchenSoft else TijoriColors.Surface,
        modifier = if (selected) Modifier.border(1.2.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) TijoriColors.TextBright else TijoriColors.TextDim,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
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
                        vm.addManualPantryItem(
                            item = PantryItem(
                                id = "pi_${System.currentTimeMillis()}",
                                zoneId = zoneId,
                                name = name.trim(),
                                category = category,
                                fillLevel = fill,
                                estimatedPortions = (portionsTxt.toIntOrNull() ?: 4).coerceAtLeast(1),
                                isPerishable = isPerishable,
                                addedDate = todayIso(),
                                freshDays = if (category == "Meat & Eggs") 3 else 5,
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

