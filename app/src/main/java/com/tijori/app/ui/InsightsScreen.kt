@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.fmtRs

@Composable
fun InsightsScreen(vm: TijoriViewModel) {
    val insightsMap by vm.insights.collectAsState()
    val isRegen by vm.isRegeneratingInsight.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()

    var period by remember { mutableStateOf("daily") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("AI Insights", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
            Surface(
                onClick = { if (!isRegen) vm.regenerateInsight(period) },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.AccentSoft
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isRegen) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TijoriColors.Accent)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(15.dp))
                    }
                    Text(
                        text = if (isRegen) "Analyzing…" else "Regenerate",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.Accent
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly").forEach { (key, lbl) ->
                    val active = period == key
                    val pillBg by animateColorAsState(
                        targetValue = if (active) TijoriColors.SegActive else TijoriColors.Surface,
                        animationSpec = tween(200),
                        label = "insBg$key"
                    )
                    val txtCol by animateColorAsState(
                        targetValue = if (active) TijoriColors.TextBright else TijoriColors.TextDim,
                        animationSpec = tween(200),
                        label = "insTxt$key"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .clickable { period = key }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = txtCol
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = period to insightsMap[period],
            transitionSpec = {
                fadeIn(tween(220)) togetherWith fadeOut(tween(150))
            },
            label = "insightPeriodSwitch"
        ) { (activePeriod, doc) ->
            var openFood by remember(activePeriod) { mutableStateOf(false) }
            var openFindings by remember(activePeriod) { mutableStateOf(false) }
            var openForecast by remember(activePeriod) { mutableStateOf(false) }
            var openDebug by remember(activePeriod) { mutableStateOf(false) }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (doc == null) {
                    Surface(
                        shape = RoundedCornerShape(TijoriDimens.CardRadius),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No $activePeriod analysis saved yet", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                            Text(
                                "Tap Regenerate above when online, or wait for your scheduled nightly report to sync from Firestore.",
                                fontSize = 13.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                    }
                } else {
                    val animScore = remember(doc.generatedAt, activePeriod) { Animatable(0f) }
                    LaunchedEffect(doc.healthScore, doc.generatedAt) {
                        animScore.animateTo(
                            targetValue = doc.healthScore.toFloat(),
                            animationSpec = tween(650, easing = FastOutSlowInEasing)
                        )
                    }
                    val ringColor = if (doc.healthScore >= 60) TijoriColors.Accent else TijoriColors.Due

                    Surface(
                        shape = RoundedCornerShape(TijoriDimens.CardRadius),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = doc.periodLabel.ifBlank { doc.day },
                                        fontSize = 12.sp,
                                        color = TijoriColors.TextDim
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${animScore.value.toInt()}",
                                        style = TabularNumStyle.copy(fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
                                        color = ringColor
                                    )
                                    Text(
                                        text = "Outflow ${fmtRs(doc.periodSpend, hidden)}",
                                        fontSize = 11.5.sp,
                                        color = TijoriColors.TextDim
                                    )
                                }
                                Box(modifier = Modifier.size(66.dp), contentAlignment = Alignment.Center) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val sw = 5.5.dp.toPx()
                                        val inset = sw / 2f
                                        val sz = Size(size.width - sw, size.height - sw)
                                        drawArc(TijoriColors.Hairline, -90f, 360f, false, Offset(inset, inset), sz, style = Stroke(sw, cap = StrokeCap.Round))
                                        drawArc(ringColor, -90f, 360f * (animScore.value / 100f), false, Offset(inset, inset), sz, style = Stroke(sw, cap = StrokeCap.Round))
                                    }
                                    Text(
                                        "${animScore.value.toInt()}",
                                        style = TabularNumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                        color = ringColor
                                    )
                                }
                            }

                            if (doc.healthSummary.isNotBlank()) {
                                Text(doc.healthSummary, fontSize = 14.sp, lineHeight = 20.sp, color = TijoriColors.Text)
                            }

                            if (doc.tip.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = TijoriColors.SurfaceAlt,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("Next action", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent)
                                        Text(doc.tip, fontSize = 13.sp, color = TijoriColors.TextBright)
                                    }
                                }
                            }
                            if (doc.followUpCheck.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = TijoriColors.Bg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Follow-up vs prior report", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                                        Text(doc.followUpCheck, fontSize = 12.5.sp, color = TijoriColors.Text)
                                    }
                                }
                            }
                        }
                    }

                    doc.lifestyleCoach?.let { lc ->
                        CollapsibleSection(
                            title = "Food, health & habit swaps",
                            meta = if (lc.smartSwaps.isNotEmpty()) "${lc.smartSwaps.size} swaps" else "Audit",
                            expanded = openFood,
                            onToggle = { openFood = !openFood }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (lc.foodAudit.isNotBlank()) SubNoteBlock("Food & nutrition", lc.foodAudit)
                                if (lc.healthAndFitness.isNotBlank()) SubNoteBlock("Health & fitness", lc.healthAndFitness)
                                if (lc.spendingHabits.isNotBlank()) SubNoteBlock("Spending habits", lc.spendingHabits)
                                lc.smartSwaps.forEach { s ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = TijoriColors.Bg,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text("${s.insteadOf}  →  ${s.tryThis}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Text)
                                            val save = if (s.monthlySavingRs > 0) "Save ~${fmtRs(s.monthlySavingRs)}/mo · " else ""
                                            Text("$save${s.lifeBenefit}", fontSize = 12.sp, color = TijoriColors.Accent)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (doc.insights.isNotEmpty() || doc.patterns.isNotEmpty()) {
                        CollapsibleSection(
                            title = "Audit findings & patterns",
                            meta = "${doc.insights.size + doc.patterns.size} items",
                            expanded = openFindings,
                            onToggle = { openFindings = !openFindings }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                doc.insights.forEach { ins ->
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            ins.title,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (ins.type == "danger" || ins.type == "warning") TijoriColors.Due else TijoriColors.Text
                                        )
                                        Text(ins.desc, fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                        if (ins.suggestion.isNotBlank()) {
                                            Text(ins.suggestion, fontSize = 12.sp, color = TijoriColors.Accent)
                                        }
                                    }
                                    HorizontalDivider(color = TijoriColors.Hairline)
                                }
                                doc.patterns.forEach { p ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(p.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                                        Text(p.desc, fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                    }
                                }
                            }
                        }
                    }

                    if (doc.forecast != null || doc.trajectory != null || doc.watchlist.isNotEmpty()) {
                        CollapsibleSection(
                            title = "Forecast & watchlist",
                            meta = doc.trajectory?.direction ?: "Next period",
                            expanded = openForecast,
                            onToggle = { openForecast = !openForecast }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                doc.forecast?.let { fc ->
                                    if (fc.expectedTotal > 0) {
                                        SubNoteBlock("Expected next spend: ${fmtRs(fc.expectedTotal, hidden)}", fc.rationale)
                                    }
                                    if (fc.upcomingFixed.isNotBlank()) {
                                        SubNoteBlock("Upcoming fixed", fc.upcomingFixed)
                                    }
                                }
                                doc.trajectory?.let { tr ->
                                    if (tr.evidence.isNotBlank()) {
                                        SubNoteBlock("Trajectory (${tr.direction})", tr.evidence)
                                    }
                                }
                                doc.watchlist.forEach { w ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = TijoriColors.Bg,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(w.what, fontSize = 13.sp, color = TijoriColors.Text)
                                            if (w.threshold.isNotBlank()) {
                                                Text(w.threshold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Due)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val diag = remember(doc.generatedAt, activePeriod) { vm.repo.getLastAiDiagnostic() }
                    CollapsibleSection(
                        title = "Debug detail",
                        meta = if (openDebug) "Routing & model info" else "Tap to inspect",
                        expanded = openDebug,
                        onToggle = { openDebug = !openDebug }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Model: ${doc.model.ifBlank { "unknown" }}", fontSize = 12.sp, color = TijoriColors.Text)
                            if (diag.isNotBlank()) {
                                Text("Routing trace: $diag", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            }
                            Text("Generated: ${doc.generatedAt.take(19).replace("T", " ")} UTC", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(84.dp))
    }
}

@Composable
private fun CollapsibleSection(
    title: String,
    meta: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "chevRot"
    )
    Surface(
        shape = RoundedCornerShape(TijoriDimens.CardRadius),
        color = TijoriColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                    Text(meta, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                }
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TijoriColors.TextDim,
                    modifier = Modifier.rotate(chevronRot)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(150))
            ) {
                Column {
                    HorizontalDivider(color = TijoriColors.Hairline)
                    Box(modifier = Modifier.padding(16.dp)) { content() }
                }
            }
        }
    }
}

@Composable
private fun SubNoteBlock(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent)
        Text(body, fontSize = 13.sp, lineHeight = 18.sp, color = TijoriColors.TextDim)
    }
}
