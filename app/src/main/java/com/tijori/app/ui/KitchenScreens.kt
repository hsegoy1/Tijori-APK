@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
private fun KitchenTopHeader(
    title: String,
    subtitle: String,
    vm: TijoriViewModel
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                Text(".", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
            }
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TijoriSpaceHeaderActions(vm = vm, isKitchen = true)
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 1: KITCHEN TODAY (Hero Calorie/Protein Ring + Snap Plate + Meals + Weight)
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
    val isSyncing by vm.isSyncing.collectAsState()
    val todayView = LocalView.current
    val todayStr = todayIso()
    val foodRoi = remember(entries, kitchen, todayStr) {
        FoodEconomyEngine.computeFoodRoi(entries, kitchen, windowDays = 30, asOfDate = todayStr)
    }
    val todayLogs = remember(kitchen.mealLogs, todayStr) { kitchen.mealLogs.filter { it.date == todayStr } }
    val kcalEaten = todayLogs.sumOf { it.kcal }
    val protEaten = todayLogs.sumOf { it.proteinG }
    val carbsEaten = todayLogs.sumOf { it.carbsG }
    val fatEaten = todayLogs.sumOf { it.fatG }
    val fiberEaten = todayLogs.sumOf { it.fiberG }

    val kcalTarget = kitchen.profile.dailyKcalTarget.coerceAtLeast(1000)
    val protTarget = kitchen.profile.dailyProteinTarget.coerceAtLeast(50)
    val kcalFrac = (kcalEaten.toFloat() / kcalTarget.toFloat()).coerceIn(0f, 1f)
    val protFrac = (protEaten.toFloat() / protTarget.toFloat()).coerceIn(0f, 1f)

    var showWeightDialog by remember { mutableStateOf(false) }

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
                subtitle = "${kitchen.profile.weightKg} kg · Visceral-fat target",
                vm = vm
            )

            // Hero Dual Ring Card (Google Health-style Calorie + Protein)
            Surface(
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(modifier = Modifier.size(196.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeOuter = 14.dp.toPx()
                            val strokeInner = 11.dp.toPx()
                            val padOuter = strokeOuter / 2f
                            val padInner = strokeOuter + 12.dp.toPx()

                            // Outer ring track (Calories)
                            drawArc(
                                color = TijoriColors.SurfaceAlt,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(padOuter, padOuter),
                                size = Size(size.width - padOuter * 2, size.height - padOuter * 2),
                                style = Stroke(width = strokeOuter, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = if (kcalEaten > kcalTarget + 120) TijoriColors.Due else TijoriColors.KitchenAccent,
                                startAngle = -90f,
                                sweepAngle = 360f * kcalFrac,
                                useCenter = false,
                                topLeft = Offset(padOuter, padOuter),
                                size = Size(size.width - padOuter * 2, size.height - padOuter * 2),
                                style = Stroke(width = strokeOuter, cap = StrokeCap.Round)
                            )

                            // Inner ring track (Protein)
                            drawArc(
                                color = TijoriColors.SurfaceAlt,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(padInner, padInner),
                                size = Size(size.width - padInner * 2, size.height - padInner * 2),
                                style = Stroke(width = strokeInner, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = TijoriColors.Accent,
                                startAngle = -90f,
                                sweepAngle = 360f * protFrac,
                                useCenter = false,
                                topLeft = Offset(padInner, padInner),
                                size = Size(size.width - padInner * 2, size.height - padInner * 2),
                                style = Stroke(width = strokeInner, cap = StrokeCap.Round)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$kcalEaten",
                                style = TabularNumStyle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold),
                                color = TijoriColors.TextBright
                            )
                            Text("of $kcalTarget kcal", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${protEaten}g / ${protTarget}g P",
                                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = TijoriColors.Accent
                            )
                        }
                    }

                    // Compact Macro Strip
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        MacroMiniStat("Left", "${(kcalTarget - kcalEaten).coerceAtLeast(0)} kcal", TijoriColors.KitchenAccent)
                        MacroMiniStat("Carbs", "${carbsEaten}g", TijoriColors.Text)
                        MacroMiniStat("Fat", "${fatEaten}g", TijoriColors.Text)
                        MacroMiniStat("Fiber", "${fiberEaten}/${kitchen.profile.dailyFiberTarget}g", TijoriColors.Accent)
                    }

                    // 7-Day Consistency Dots
                    val todayDate = LocalDate.now()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        for (i in 6 downTo 0) {
                            val d = todayDate.minusDays(i.toLong())
                            val dLogs = kitchen.mealLogs.filter { it.date == d.toString() }
                            val dKcal = dLogs.sumOf { it.kcal }
                            val dProt = dLogs.sumOf { it.proteinG }
                            val dotColor = when {
                                dLogs.isEmpty() -> TijoriColors.SurfaceAlt
                                dKcal <= kcalTarget + 100 && dProt >= (protTarget * 0.75).toInt() -> TijoriColors.Accent
                                dKcal <= kcalTarget + 150 -> TijoriColors.KitchenAccent
                                else -> TijoriColors.Due
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                                Text(
                                    text = d.dayOfWeek.name.first().toString(),
                                    fontSize = 11.5.sp,
                                    color = if (i == 0) TijoriColors.TextBright else TijoriColors.TextDim
                                )
                            }
                        }
                    }
                }
            }

            // Primary Meal Capture Row: Snap Plate | Gallery | Text Log
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSnapMealCamera("") },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    modifier = Modifier.weight(1.25f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Snap Plate", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                }
                OutlinedButton(
                    onClick = { onPickMealGallery("") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(0.8f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Gallery", tint = TijoriColors.Text, modifier = Modifier.size(17.dp))
                }
                OutlinedButton(
                    onClick = { vm.openMealSnapSheet(photoPath = null, hint = "") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Type Meal", fontSize = 12.5.sp, color = TijoriColors.TextBright)
                }
            }

            // Stage 8 Plate Drafts from Finance Eating-Out entries (1 entry feeds both spaces!)
            if (plateDrafts.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("From Tijori Finance (${plateDrafts.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent)
                        plateDrafts.take(3).forEach { draft ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(draft.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Ink)
                                    Text("${draft.date} · ${fmtRs(draft.amountRs)}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        onClick = {
                                            vm.dismissPlateDraft(draft.id)
                                            vm.openMealSnapSheet(photoPath = null, hint = draft.title)
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.KitchenSoft
                                    ) {
                                        Text("Log meal", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                    }
                                    IconButton(onClick = { vm.dismissPlateDraft(draft.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Finance <-> Kitchen 30-day Food ROI (collapsed to 1 sleek row by default!)
            var expandFoodRoi by remember { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                TijoriHaptics.tick(todayView)
                                expandFoodRoi = !expandFoodRoi
                            },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Food ROI · 30 days",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TijoriColors.KitchenAccent
                            )
                            Text(
                                "Home ${fmtRs(foodRoi.grocerySpendRs)} · Outside ${fmtRs(foodRoi.outsideSpendRs)}",
                                fontSize = 13.sp,
                                color = TijoriColors.TextBright
                            )
                        }
                        if (foodRoi.upcomingGroceryReserveRs > 0.0) {
                            Surface(
                                onClick = {
                                    TijoriHaptics.tick(todayView)
                                    vm.selectKitchenTab(KitchenTab.Shop)
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                color = TijoriColors.AccentSoft
                            ) {
                                Text(
                                    "Shop ~${fmtRs(foodRoi.upcomingGroceryReserveRs)}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TijoriColors.Accent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        } else {
                            Icon(
                                if (expandFoodRoi) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle Food ROI details",
                                tint = TijoriColors.TextDim
                            )
                        }
                    }

                    AnimatedVisibility(visible = expandFoodRoi) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Surface(
                                    shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                    color = TijoriColors.Bg,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Home", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        Text(fmtRs(foodRoi.grocerySpendRs), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Accent)
                                        val sub = foodRoi.costPerHomeMealRs?.let { "~${fmtRs(it)}/meal" } ?: "${foodRoi.homeMealCount} meals"
                                        Text(sub, fontSize = 11.sp, color = TijoriColors.TextDim)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                    color = TijoriColors.Bg,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Outside", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        Text(fmtRs(foodRoi.outsideSpendRs), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Due)
                                        val sub = foodRoi.costPerOutsideMealRs?.let { "~${fmtRs(it)}/meal" } ?: "${foodRoi.outsideMealCount} meals"
                                        Text(sub, fontSize = 11.sp, color = TijoriColors.TextDim)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                    color = TijoriColors.Bg,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("100g Prot.", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        val pText = foodRoi.costPer100gProteinRs?.let { "~${fmtRs(it)}" } ?: "—"
                                        Text(pText, style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = TijoriColors.KitchenAccent)
                                        Text("${foodRoi.totalProteinG}g logged", fontSize = 11.sp, color = TijoriColors.TextDim)
                                    }
                                }
                            }
                            Text(
                                foodRoi.smartInsight,
                                fontSize = 12.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                    }
                }
            }

            // Today's Planned Meals (from 4-day offline backup)
            val todayPlan = kitchen.mealPlan?.days?.find { it.date == todayStr } ?: kitchen.mealPlan?.days?.firstOrNull()
            if (todayPlan != null) {
                Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Today's Chef Plan", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text(
                                "See 4-day plan →",
                                fontSize = 12.sp,
                                color = TijoriColors.KitchenAccent,
                                modifier = Modifier.clickable { vm.selectKitchenTab(KitchenTab.Chef) }
                            )
                        }
                        if (todayPlan.motivation.isNotBlank()) {
                            Text(todayPlan.motivation, fontSize = 12.sp, color = TijoriColors.TextDim)
                        }
                        todayPlan.meals.forEach { slot ->
                            val alreadyLogged = todayLogs.any { it.slot.equals(slot.slot, ignoreCase = true) || it.title.equals(slot.title, ignoreCase = true) }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${slot.slot} · ${slot.cookMinutes}m · ${slot.gear}", fontSize = 11.sp, color = TijoriColors.KitchenAccent)
                                        Text(slot.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                        Text("${slot.kcal} kcal · ${slot.proteinG}g P · ${slot.fiberG}g fiber", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    if (alreadyLogged) {
                                        Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                                            Text("Done ✓", fontSize = 11.5.sp, color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                        }
                                    } else {
                                        Surface(
                                            onClick = { onSnapMealCamera(slot.title) },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.KitchenSoft,
                                            modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                                        ) {
                                            Text("Snap", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Logged Meals Today
            Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Logged Today (${todayLogs.size})", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    if (todayLogs.isEmpty()) {
                        Text("No meals logged yet today. Snap your plate or type your office khaja to track macros.", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                    } else {
                        todayLogs.forEach { m ->
                            Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(m.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                                            if (m.ateOutside) {
                                                Text("Outside", fontSize = 11.5.sp, color = TijoriColors.Due)
                                            }
                                        }
                                        Text("${m.slot} · ${m.kcal} kcal · ${m.proteinG}g P · ${m.fiberG}g fiber", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        if (m.deductedItems.isNotEmpty()) {
                                            Text("Deducted: ${m.deductedItems.joinToString(", ")}", fontSize = 11.sp, color = TijoriColors.Accent)
                                        }
                                    }
                                    IconButton(onClick = { vm.deleteMealLog(m.id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Weekly Weight Check-in Tile
            Surface(
                onClick = { showWeightDialog = true },
                shape = RoundedCornerShape(20.dp),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Weight Check-in", fontSize = 13.sp, color = TijoriColors.TextDim)
                        Text(
                            "${kitchen.profile.weightKg} kg · ${kitchen.profile.heightCm} cm",
                            style = TabularNumStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                            color = TijoriColors.TextBright
                        )
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceAlt) {
                        Text("Log kg", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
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
                }) {
                    Text("Save", color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeightDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}

@Composable
private fun MacroMiniStat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = color)
        Text(label, fontSize = 11.5.sp, color = TijoriColors.TextDim)
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 2: KITCHEN PANTRY (Zones, Fill Bars, Perishable Alerts, Empty Dabbas, Gear)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenPantryScreen(
    vm: TijoriViewModel,
    onSnapPantryCamera: (zoneId: String) -> Unit,
    onPickPantryGallery: (zoneId: String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val isScanning by vm.isScanningPantry.collectAsState()
    var filterKey by remember { mutableStateOf("ALL") } // ALL | EMPTY_DABBAS | VADA | GEAR | <zoneId>
    var showAddVadaDialog by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val expiringSoon = remember(kitchen.items) {
        kitchen.items.filter { it.fillLevel != "EMPTY" && it.isPerishable }.filter { item ->
            val age = try { ChronoUnit.DAYS.between(LocalDate.parse(item.addedDate), today) } catch (ignored: Exception) { 0L }
            age >= (item.freshDays - 2).coerceAtLeast(1)
        }
    }

    val activeZoneId = if (filterKey !in listOf("ALL", "EMPTY_DABBAS", "VADA", "GEAR")) filterKey
    else (kitchen.zones.firstOrNull()?.id ?: "z_fridge")

    if (showAddVadaDialog) {
        var vName by remember { mutableStateOf("") }
        var vKind by remember { mutableStateOf("COOKWARE") }
        var vSize by remember { mutableStateOf("Medium") }
        var vCount by remember { mutableStateOf(1) }
        var vZoneId by remember { mutableStateOf(kitchen.zones.firstOrNull()?.id.orEmpty()) }
        var vNote by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddVadaDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Add Vada / Cookware", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(KitchenDefaults.UTENSIL_STARTER_CATALOG) { preset ->
                            Surface(
                                onClick = { vName = preset },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                color = if (vName == preset) TijoriColors.KitchenSoft else TijoriColors.Bg
                            ) {
                                Text(preset, fontSize = 11.5.sp, color = if (vName == preset) TijoriColors.KitchenAccent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = vName,
                        onValueChange = { vName = it },
                        label = { Text("Name (e.g. Karai, Tawa)") },
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.RowRadius),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Type", fontSize = 12.sp, color = TijoriColors.TextDim)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(KitchenDefaults.UTENSIL_KINDS) { k ->
                            PantryFilterChip(KitchenDefaults.utensilKindLabel(k), vKind == k) { vKind = k }
                        }
                    }
                    Text("Size", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        KitchenDefaults.UTENSIL_SIZES.forEach { sz ->
                            val sel = vSize == sz
                            Surface(
                                onClick = { vSize = sz },
                                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text(sz.take(3), fontSize = 11.5.sp, color = if (sel) TijoriColors.KitchenAccent else TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Count", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vCount = (vCount - 1).coerceAtLeast(1) }, modifier = Modifier.size(36.dp), contentPadding = PaddingValues(0.dp)) { Text("−") }
                            Text("$vCount", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                            OutlinedButton(onClick = { vCount = (vCount + 1).coerceAtMost(20) }, modifier = Modifier.size(36.dp), contentPadding = PaddingValues(0.dp)) { Text("+") }
                        }
                    }
                    if (kitchen.zones.isNotEmpty()) {
                        Text("Stored in", fontSize = 12.sp, color = TijoriColors.TextDim)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(kitchen.zones) { z ->
                                PantryFilterChip(z.name, vZoneId == z.id) { vZoneId = z.id }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = vNote,
                        onValueChange = { vNote = it },
                        label = { Text("Note (optional, e.g. non-stick, 2L)") },
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.RowRadius),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (vName.isNotBlank()) {
                            vm.addOrUpdateUtensil(
                                KitchenUtensil(
                                    id = "ut_${System.currentTimeMillis()}",
                                    name = vName.trim(),
                                    kind = vKind,
                                    size = vSize,
                                    count = vCount,
                                    zoneId = vZoneId,
                                    note = vNote.trim()
                                )
                            )
                            showAddVadaDialog = false
                        }
                    },
                    enabled = vName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddVadaDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        KitchenTopHeader(
            title = "Pantry",
            subtitle = buildString {
                append("${kitchen.items.count { it.fillLevel != "EMPTY" }} stocked · ${kitchen.emptyDabbas.size} empty")
                if (kitchen.utensils.isNotEmpty()) append(" · ${kitchen.utensils.size} vada")
            },
            vm = vm
        )

        // Action bar: Snap Item(s) | Gallery | Manual
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { onSnapPantryCamera(activeZoneId) },
                enabled = !isScanning,
                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.weight(1.1f).height(44.dp)
            ) {
                if (isScanning) CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                else Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (isScanning) "Scanning…" else "Snap Item(s)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
            OutlinedButton(
                onClick = { onPickPantryGallery(activeZoneId) },
                enabled = !isScanning,
                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                modifier = Modifier.height(44.dp)
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Gallery", tint = TijoriColors.Text, modifier = Modifier.size(16.dp))
            }
            OutlinedButton(
                onClick = { vm.openManualPantryItemSheet(activeZoneId) },
                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                modifier = Modifier.weight(0.75f).height(44.dp)
            ) {
                Text("+ Add", fontSize = 12.5.sp, color = TijoriColors.TextBright)
            }
        }

        // Compact Import / Export JSON pill
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                onClick = { vm.openKitchenImportExportSheet("") },
                shape = RoundedCornerShape(TijoriDimens.FullPill),
                color = TijoriColors.Surface
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Rounded.DataObject, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(15.dp))
                    Text("Import / Export JSON", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                }
            }
        }

        // Perishable expiry alert banner
        if (expiringSoon.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = TijoriColors.DueSoft,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.DueBorder, RoundedCornerShape(16.dp))
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = TijoriColors.Due, modifier = Modifier.size(18.dp))
                    Text(
                        "Cook soon: ${expiringSoon.joinToString(", ") { it.name }}",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.TextBright
                    )
                }
            }
        }

        // Zone & Special Filter Row
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            item {
                PantryFilterChip("All (${kitchen.items.count { it.fillLevel != "EMPTY" }})", filterKey == "ALL") { filterKey = "ALL" }
            }
            items(kitchen.zones) { z ->
                val cnt = kitchen.items.count { it.zoneId == z.id && it.fillLevel != "EMPTY" }
                PantryFilterChip("${z.name} ($cnt)", filterKey == z.id) { filterKey = z.id }
            }
            item {
                PantryFilterChip("Empty Dabbas (${kitchen.emptyDabbas.size})", filterKey == "EMPTY_DABBAS") { filterKey = "EMPTY_DABBAS" }
            }
            item {
                PantryFilterChip("Vada (${kitchen.utensils.size})", filterKey == "VADA") { filterKey = "VADA" }
            }
            item {
                PantryFilterChip("Gear & Setup", filterKey == "GEAR") { filterKey = "GEAR" }
            }
        }

        when (filterKey) {
            "VADA" -> {
                val zoneNames = kitchen.zones.associate { it.id to it.name }
                Button(
                    onClick = { showAddVadaDialog = true },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSoft, contentColor = TijoriColors.KitchenAccent),
                    modifier = Modifier.fillMaxWidth().height(44.dp).border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(TijoriDimens.FullPill))
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Add Vada / Cookware", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                if (kitchen.utensils.isEmpty()) {
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No vada tracked yet. Add cookware like Karai, Tawa, or Pressure Cooker (or import JSON) so Chef AI adapts recipes strictly to what you own.",
                            fontSize = 13.sp,
                            color = TijoriColors.TextDim,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    kitchen.utensils.forEach { u ->
                        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (u.count > 1) "${u.name} ×${u.count}" else u.name,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.TextBright
                                    )
                                    val meta = buildList {
                                        add(KitchenDefaults.utensilKindLabel(u.kind))
                                        add(u.size)
                                        zoneNames[u.zoneId]?.let { add(it) }
                                    }.joinToString(" · ")
                                    Text(meta, fontSize = 12.sp, color = TijoriColors.TextDim)
                                    if (u.note.isNotBlank()) {
                                        Text(u.note, fontSize = 11.5.sp, color = TijoriColors.KitchenAccent)
                                    }
                                }
                                IconButton(onClick = { vm.removeUtensil(u.id) }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            "EMPTY_DABBAS" -> {
                if (kitchen.emptyDabbas.isEmpty()) {
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No empty dabbas tracked yet. Whenever you mark a pantry item as Empty, its container moves here automatically.",
                            fontSize = 13.sp,
                            color = TijoriColors.TextDim,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    val zoneNames = kitchen.zones.associate { it.id to it.name }
                    kitchen.emptyDabbas.forEach { d ->
                        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${d.size} Empty Dabba", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                    Text(
                                        "${zoneNames[d.zoneId] ?: "Kitchen"}${if (d.label.isNotBlank()) " · ${d.label}" else ""}",
                                        fontSize = 12.sp,
                                        color = TijoriColors.TextDim
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        onClick = { vm.openManualPantryItemSheet(d.zoneId, consumeDabbaId = d.id) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.KitchenSoft,
                                        modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                                    ) {
                                        Text("Fill Dabba", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                                    }
                                    IconButton(onClick = { vm.deleteEmptyDabba(d.id) }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "GEAR" -> {
                Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Active Kitchen Gear", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            (KitchenDefaults.GEAR_CATALOG + kitchen.profile.equipment).distinct().forEach { gear ->
                                val sel = gear in kitchen.profile.equipment
                                Surface(
                                    onClick = { vm.toggleKitchenGear(gear) },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                                    modifier = if (sel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                                ) {
                                    Text(if (sel) "✓ $gear" else gear, fontSize = 12.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                }
                            }
                        }
                        HorizontalDivider(color = TijoriColors.Hairline)
                        OutlinedButton(
                            onClick = { vm.reopenKitchenMappingWizard() },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Re-open Phase 1 Spatial Mapping Wizard", fontSize = 12.5.sp, color = TijoriColors.KitchenAccent)
                        }
                    }
                }
            }

            else -> {
                val zoneNames = kitchen.zones.associate { it.id to it.name }
                val visibleItems = kitchen.items.filter { item ->
                    item.fillLevel != "EMPTY" && (filterKey == "ALL" || item.zoneId == filterKey)
                }
                if (visibleItems.isEmpty()) {
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Text("No stocked items here yet. Tap Snap Item(s) to scan dabbas or groceries in one photo.", fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    visibleItems.forEach { item ->
                        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                        Text(
                                            "${zoneNames[item.zoneId] ?: "Kitchen"} · ${item.category} · ~${item.estimatedPortions} ${item.portionUnit}",
                                            fontSize = 11.5.sp,
                                            color = TijoriColors.TextDim
                                        )
                                    }
                                    IconButton(onClick = { vm.deletePantryItem(item.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                    }
                                }
                                // 5-Step Interactive Fill Selector (Full | 3/4 | Half | Low | Empty)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                    KitchenDefaults.FILL_LEVELS.forEach { lvl ->
                                        val sel = item.fillLevel == lvl
                                        val isWarn = lvl == "LOW" || lvl == "EMPTY"
                                        val bg = when {
                                            sel && isWarn -> TijoriColors.DueSoft
                                            sel -> TijoriColors.KitchenSoft
                                            else -> TijoriColors.Bg
                                        }
                                        val bdr = when {
                                            sel && isWarn -> TijoriColors.DueBorder
                                            sel -> TijoriColors.KitchenBorder
                                            else -> TijoriColors.Bg
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(bg)
                                                .border(if (sel) 1.dp else 0.dp, bdr, RoundedCornerShape(8.dp))
                                                .clickable { vm.setPantryItemFill(item.id, lvl) }
                                                .padding(vertical = 6.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = KitchenDefaults.fillLabel(lvl),
                                                fontSize = 11.sp,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                                            )
                                        }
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
}

@Composable
private fun PantryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TijoriColors.KitchenSoft else TijoriColors.Surface,
        modifier = if (selected) Modifier.border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) TijoriColors.TextBright else TijoriColors.TextDim,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 3: KITCHEN CHEF (4-Day Offline Backup Plan + 1-2 Buy Upgrade Ideas)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenChefScreen(
    vm: TijoriViewModel,
    onSnapMealCamera: (hint: String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val isGenerating by vm.isGeneratingMealPlan.collectAsState()
    var subMode by remember { mutableStateOf(0) } // 0 = 4-Day Plan, 1 = Upgrade Ideas (1-2 Buys)
    var selectedDayIdx by remember { mutableStateOf(0) }
    val plan = kitchen.mealPlan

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
                ?: "AI Priority · ${AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second} flagship",
            vm = vm
        )

        // Mode Switcher + Generate Fresh 4-Day Plan button
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(TijoriColors.Surface)
                    .padding(3.dp)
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
                        Text(lbl, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) TijoriColors.TextBright else TijoriColors.TextDim)
                    }
                }
            }
            Surface(
                onClick = { if (!isGenerating) vm.generateFourDayMealPlan() },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.KitchenSolid
            ) {
                Box(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                    if (isGenerating) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                    else Icon(Icons.Rounded.AutoAwesome, contentDescription = "Refresh 4-day plan", tint = TijoriColors.Bg, modifier = Modifier.size(17.dp))
                }
            }
        }

        if (plan == null) {
            Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No 4-Day Plan Cached Yet", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    Text(
                        "Tap below to generate 4 days of solo Kathmandu high-protein recipes (Chicken-forward, Buff/Pork-free, cold-morning friendly, post-7 PM dinners) matched to your mapped pantry and vada.",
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
        } else {
            if (plan.coachNote.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Kitchen Insight · Priority AI",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TijoriColors.KitchenAccent
                            )
                            Text(
                                plan.model.ifBlank { AiModelRouter.KITCHEN_FLAGSHIP_CHAIN.first().second },
                                fontSize = 10.5.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                        Text(plan.coachNote, fontSize = 12.5.sp, lineHeight = 18.sp, color = TijoriColors.TextBright)
                    }
                }
            }

            if (subMode == 0) {
                // 4-Day Selector Pills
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
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                val dayPlan = plan.days.getOrNull(selectedDayIdx.coerceIn(0, plan.days.lastIndex))
                dayPlan?.meals?.forEach { meal ->
                    ChefRecipeCard(
                        meal = meal,
                        onCookedSnap = { onSnapMealCamera(meal.title) },
                        onMarkEaten = { vm.quickLogPlannedMeal(meal) }
                    )
                }
            } else {
                // Upgrade Ideas (1-2 Buys)
                if (plan.upgradeIdeas.isEmpty()) {
                    Text("Regenerate the 4-day plan to fetch fresh 1–2 buy recipe upgrades.", fontSize = 13.sp, color = TijoriColors.TextDim)
                } else {
                    plan.upgradeIdeas.forEach { idea ->
                        var expanded by remember(idea.title) { mutableStateOf(false) }
                        Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${idea.slot} · ${idea.cookMinutes}m · ${idea.gear}", fontSize = 11.5.sp, color = TijoriColors.KitchenAccent, fontWeight = FontWeight.SemiBold)
                                    Text("${idea.proteinG}g P · ${idea.kcal} kcal", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Accent)
                                }
                                Text(idea.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                                if (idea.whyGood.isNotBlank()) Text(idea.whyGood, fontSize = 12.5.sp, color = TijoriColors.TextDim)

                                if (idea.haveIngredients.isNotEmpty()) {
                                    Text("Already have: ${idea.haveIngredients.joinToString(", ")}", fontSize = 12.sp, color = TijoriColors.Accent)
                                }
                                if (idea.missingIngredients.isNotEmpty()) {
                                    Text("Buy (1–2 items): ${idea.missingIngredients.joinToString(", ")}", fontSize = 12.sp, color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Medium)
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            idea.missingIngredients.forEach { ing ->
                                                vm.addShopItem(name = ing, category = "Produce", quantityHint = "For ${idea.title.take(18)}", reason = "Recipe")
                                            }
                                            vm.showMessage("Added ${idea.missingIngredients.size} item(s) to Shop")
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) {
                                        Text("+ Add Missing to Shop", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    if (idea.steps.isNotEmpty()) {
                                        OutlinedButton(onClick = { expanded = !expanded }, shape = RoundedCornerShape(999.dp), modifier = Modifier.height(40.dp)) {
                                            Text(if (expanded) "Hide" else "Steps", fontSize = 12.sp, color = TijoriColors.Text)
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
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }
}

@Composable
private fun ChefRecipeCard(
    meal: MealSlotPlan,
    onCookedSnap: () -> Unit,
    onMarkEaten: () -> Unit
) {
    var expanded by remember(meal.title) { mutableStateOf(false) }

    Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${meal.slot} · ${meal.cookMinutes} min · ${meal.gear}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent)
                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                    Text(
                        "${meal.proteinG}g P · ${meal.kcal} kcal",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Text(meal.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)

            if (meal.expiryRescue.isNotBlank()) {
                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.DueSoft) {
                    Text("Uses expiring: ${meal.expiryRescue}", fontSize = 11.sp, color = TijoriColors.Due, modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp))
                }
            }

            if (meal.visceralFatWhy.isNotBlank()) {
                Text(meal.visceralFatWhy, fontSize = 12.sp, color = TijoriColors.TextDim, lineHeight = 17.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(if (expanded) "Hide ingredients & steps" else "Show solo portions & steps (${meal.steps.size})", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TijoriColors.KitchenAccent)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(18.dp))
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(),
                exit = shrinkVertically(tween(160)) + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (meal.ingredients.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Solo Portions", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim)
                                meal.ingredients.forEach { ing ->
                                    Text("• $ing", fontSize = 12.5.sp, color = TijoriColors.Text)
                                }
                            }
                        }
                    }
                    if (meal.steps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Steps", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim)
                            meal.steps.forEachIndexed { i, st ->
                                Text("${i + 1}. $st", fontSize = 12.5.sp, color = TijoriColors.Text, lineHeight = 18.sp)
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onCookedSnap,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    modifier = Modifier.weight(1.2f).height(42.dp)
                ) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Cooked → Snap", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onMarkEaten,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(0.9f).height(42.dp)
                ) {
                    Text("Mark Eaten", fontSize = 12.sp, color = TijoriColors.TextBright)
                }
            }
        }
    }
}

/* ═══════════════════════════════════════════════════════════════════════
 * TAB 4: KITCHEN SHOP (Grouped Checklist + Empty Dabba Refills + Finance Bridge)
 * ═══════════════════════════════════════════════════════════════════════ */
@Composable
fun KitchenShopScreen(vm: TijoriViewModel) {
    val kitchen by vm.kitchen.collectAsState()
    val groceryDrafts by vm.groceryDrafts.collectAsState()
    val view = LocalView.current
    var newItemTxt by remember { mutableStateOf("") }
    var newItemCat by remember { mutableStateOf("Produce") }
    var justRestockedCount by remember { mutableStateOf(0) }
    var justRestockedEstimate by remember { mutableStateOf(0.0) }
    var pricingItem by remember { mutableStateOf<ShopItem?>(null) }
    var priceInputTxt by remember { mutableStateOf("") }

    val checkedCount = kitchen.shopItems.count { it.checked }
    val cartEstimate = remember(kitchen.shopItems, kitchen.priceHistory) {
        FoodEconomyEngine.estimateShopCart(kitchen.shopItems, kitchen.priceHistory)
    }

    if (pricingItem != null) {
        val target = pricingItem!!
        val existingStat = cartEstimate.perItemEstimates[target.id]
        AlertDialog(
            onDismissRequest = { pricingItem = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Price memory · ${target.name}", color = TijoriColors.TextBright, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (existingStat != null) {
                            "Last: ${fmtRs(existingStat.lastPriceRs)} · Avg: ${fmtRs(existingStat.avgPriceRs)} (${existingStat.sampleCount} record${if (existingStat.sampleCount == 1) "" else "s"})"
                        } else {
                            "Save what you usually pay so Tijori estimates your cart automatically."
                        },
                        fontSize = 12.sp,
                        color = TijoriColors.TextDim
                    )
                    OutlinedTextField(
                        value = priceInputTxt,
                        onValueChange = { priceInputTxt = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Price (Rs.)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val px = priceInputTxt.toDoubleOrNull()
                        if (px != null && px > 0.0) {
                            TijoriHaptics.confirm(view)
                            vm.recordShopItemPrice(target.name, px, target.category)
                            pricingItem = null
                        } else {
                            TijoriHaptics.reject(view)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                ) {
                    Text("Save price")
                }
            },
            dismissButton = {
                TextButton(onClick = { pricingItem = null }) {
                    Text("Cancel", color = TijoriColors.TextDim)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        KitchenTopHeader(
            title = "Shop",
            subtitle = "${kitchen.shopItems.count { !it.checked }} to buy · ${kitchen.emptyDabbas.size} empty dabbas free",
            vm = vm
        )

        // Estimated Cart Total card (learns from receipts & price memory!)
        if (cartEstimate.totalCount > 0) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.SurfaceV2,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("ESTIMATED CART", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                            Text(
                                text = if (cartEstimate.estimatedTotalRs > 0.0) "~${fmtRs(cartEstimate.estimatedTotalRs)}" else "Tap 'Set Rs.' to learn prices",
                                style = TabularNumStyle.copy(fontSize = if (cartEstimate.estimatedTotalRs > 0.0) 20.sp else 13.sp, fontWeight = FontWeight.Bold),
                                color = TijoriColors.TextBright
                            )
                            Text(
                                "${cartEstimate.knownCount}/${cartEstimate.totalCount} items priced · ${kitchen.priceHistory.size} saved records",
                                fontSize = 11.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                        if (cartEstimate.estimatedTotalRs > 0.0) {
                            Surface(
                                onClick = {
                                    TijoriHaptics.confirm(view)
                                    vm.openGroceryExpenseInFinance(
                                        prefillAmountRs = cartEstimate.estimatedTotalRs,
                                        noteHint = kitchen.shopItems.filterNot { it.checked }.take(4).joinToString(", ") { it.name }
                                    )
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.AccentSoft
                            ) {
                                Text(
                                    "Log Rs.",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TijoriColors.Accent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                    if (cartEstimate.priceHikeAlerts.isNotEmpty()) {
                        Text(
                            "Price alert: ${cartEstimate.priceHikeAlerts.joinToString(" · ")} above avg",
                            fontSize = 11.sp,
                            color = TijoriColors.Due
                        )
                    }
                }
            }
        }

        // Finance <-> Kitchen Bridge: grocery expense drafts from Finance
        if (groceryDrafts.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.SurfaceV2,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.AccentBorder.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "From Tijori Finance (${groceryDrafts.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.Accent
                    )
                    groceryDrafts.take(3).forEach { draft ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    draft.candidateItems.joinToString(", "),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TijoriColors.Ink
                                )
                                Text(
                                    "${draft.date} · ${fmtRs(draft.amountRs)}",
                                    fontSize = 11.sp,
                                    color = TijoriColors.TextDim
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    onClick = {
                                        TijoriHaptics.confirm(view)
                                        vm.confirmGroceryDraft(draft.id)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = TijoriColors.AccentSoft
                                ) {
                                    Text(
                                        "Restock",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.Accent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        TijoriHaptics.tick(view)
                                        vm.dismissGroceryDraft(draft.id)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Finance <-> Kitchen Bridge banner right after restocking
        if (justRestockedCount > 0) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = TijoriColors.AccentSoft,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Restocked $justRestockedCount item(s) into Pantry ✓", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text("Log this grocery run in Tijori Finance?", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                    }
                    Button(
                        onClick = {
                            TijoriHaptics.confirm(view)
                            val prefill = justRestockedEstimate
                            justRestockedCount = 0
                            justRestockedEstimate = 0.0
                            vm.openGroceryExpenseInFinance(prefillAmountRs = prefill)
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                    ) {
                        Text("Log Rs.", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Quick Add Item Row
        Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newItemTxt,
                        onValueChange = { newItemTxt = it },
                        placeholder = { Text("Add grocery (e.g. Chicken 500g, Eggs)", color = TijoriColors.TextDim, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (newItemTxt.isNotBlank()) {
                                TijoriHaptics.confirm(view)
                                vm.addShopItem(newItemTxt.trim(), newItemCat, "1 pack", "Manual")
                                newItemTxt = ""
                            }
                        }),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (newItemTxt.isNotBlank()) {
                                TijoriHaptics.confirm(view)
                                vm.addShopItem(newItemTxt.trim(), newItemCat, "1 pack", "Manual")
                                newItemTxt = ""
                            } else {
                                TijoriHaptics.reject(view)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text("Add", fontWeight = FontWeight.Bold)
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KitchenDefaults.ITEM_CATEGORIES.forEach { cat ->
                        val sel = newItemCat == cat
                        Surface(
                            onClick = {
                                TijoriHaptics.tick(view)
                                newItemCat = cat
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg
                        ) {
                            Text(cat, fontSize = 11.5.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
            }
        }

        if (checkedCount > 0) {
            Button(
                onClick = {
                    TijoriHaptics.confirm(view)
                    justRestockedEstimate = kitchen.shopItems
                        .filter { it.checked }
                        .sumOf { FoodEconomyEngine.matchPriceStat(it.name, kitchen.priceHistory)?.lastPriceRs ?: 0.0 }
                    justRestockedCount = vm.restockCheckedShopItems()
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Done Shopping → Restock $checkedCount Item(s)", fontWeight = FontWeight.Bold)
            }
        }

        if (kitchen.shopItems.isEmpty()) {
            Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Shopping list is clear. Items marked Low/Empty in Pantry or added from Chef Upgrade Ideas appear here automatically.",
                    fontSize = 13.sp,
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            val grouped = kitchen.shopItems.groupBy { it.category }
            grouped.forEach { (cat, list) ->
                Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(cat.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                        list.sortedBy { it.checked }.forEach { item ->
                            val stat = cartEstimate.perItemEstimates[item.id]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(TijoriColors.Bg)
                                    .clickable {
                                        TijoriHaptics.tick(view)
                                        vm.toggleShopItemChecked(item.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = if (item.checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (item.checked) TijoriColors.Accent else TijoriColors.TextDim,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = item.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (item.checked) TijoriColors.TextDim else TijoriColors.TextBright
                                        )
                                        Text("${item.reason} · ${item.quantityHint}", fontSize = 11.sp, color = TijoriColors.TextDim)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (!item.checked) {
                                        val pillColor = when (stat?.trend) {
                                            "UP" -> TijoriColors.DueSoft
                                            "DOWN" -> TijoriColors.AccentSoft
                                            else -> TijoriColors.SurfaceAlt
                                        }
                                        val pillTextCol = when (stat?.trend) {
                                            "UP" -> TijoriColors.Due
                                            "DOWN" -> TijoriColors.Accent
                                            else -> TijoriColors.TextDim
                                        }
                                        val label = if (stat != null) {
                                            val trendTxt = when (stat.trend) {
                                                "UP" -> " ▲+${stat.deltaPct}%"
                                                "DOWN" -> " ▼${stat.deltaPct}%"
                                                else -> ""
                                            }
                                            "~${fmtRs(stat.lastPriceRs)}$trendTxt"
                                        } else {
                                            "Set Rs."
                                        }
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.tick(view)
                                                priceInputTxt = stat?.lastPriceRs?.toInt()?.toString().orEmpty()
                                                pricingItem = item
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = pillColor
                                        ) {
                                            Text(
                                                label,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = pillTextCol,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            TijoriHaptics.reject(view)
                                            vm.deleteShopItem(item.id)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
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

