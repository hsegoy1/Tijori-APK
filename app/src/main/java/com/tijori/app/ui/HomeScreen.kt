@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    vm: TijoriViewModel,
    onSnapBillClick: () -> Unit
) {
    val entries by vm.entries.collectAsState()
    val rentLedger by vm.rentLedger.collectAsState()
    val receipts by vm.receipts.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val tallySession by vm.tallySession.collectAsState()
    val hygieneItems by vm.hygieneItems.collectAsState()
    val pendingSync by vm.pendingSyncCount.collectAsState()
    val isSyncing by vm.isSyncing.collectAsState()
    val recurringBills by vm.recurringBills.collectAsState()
    val monthlySavingsGoal by vm.monthlySavingsGoal.collectAsState()
    val tallyBannerDismissed by vm.tallyBannerDismissed.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()
    var showReviewInbox by remember { mutableStateOf(false) }

    val summary = remember(entries, rentLedger) { FinanceEngine.computeSummary(entries, rentLedger) }
    val humanKpis = remember(entries, rentLedger, recurringBills, monthlySavingsGoal) {
        FinanceEngine.computeHumanKpis(entries, rentLedger, recurringBills, monthlySavingsGoal)
    }
    val atmStatus = remember(entries) { com.tijori.app.data.AtmCashEngine.computeEnvelopeStatus(entries) }
    val rentRem = remember(entries, rentLedger) { NepaliCalendar.rentRemainingMonths(rentLedger, entries) }
    val rentPaidTill = remember(entries, rentLedger) { NepaliCalendar.rentPaidTill(rentLedger, entries) }
    val readyReceipts = remember(receipts) { receipts.filter { it.status == "READY" } }
    val queuedReceipts = remember(receipts) { receipts.filter { it.status == "PENDING" || it.status == "SCANNING" } }
    val failedReceipts = remember(receipts) { receipts.filter { it.status == "FAILED" } }
    val unmatchedSmsList = remember(smsAlerts) { smsAlerts.filter { it.status == "UNMATCHED" } }
    val activeHygieneList = remember(hygieneItems) { hygieneItems.filter { !it.dismissed && !it.undone } }
    val tallyReviewCount = remember(tallySession) {
        tallySession?.let { s ->
            s.missingInTijori.size + s.unloggedBankFees.size + s.interestAndTdsRows.size +
                s.amountMismatches.size + s.missingOnStatement.size + s.subsetSuggestions.size +
                (s.ccSummary?.let { it.missingCardSwipes.size + it.missingPayments.size } ?: 0)
        } ?: 0
    }
    val totalReviewCount = unmatchedSmsList.size + activeHygieneList.size + tallyReviewCount

    val now = LocalDate.now()
    val showMonthlyTallyBanner = now.dayOfMonth in 1..5 && !vm.repo.isLastMonthTallied(now) && !tallyBannerDismissed
    val lastMonthName = remember(now) {
        now.minusMonths(1).month.name.lowercase().replaceFirstChar { it.uppercase() }
    }
    val daysInMonth = now.lengthOfMonth()
    val dayFraction = (now.dayOfMonth.toFloat() / daysInMonth.toFloat()).coerceIn(0.05f, 1f)
    val recentSpark = remember(entries) { FinanceEngine.buildChartSeries(entries, "W") }

    // Smooth hero number count-up & ring arc sweep
    val animatedHero = remember { Animatable(0f) }
    val animatedSweep = remember { Animatable(0f) }
    LaunchedEffect(summary.freeCash) {
        animatedHero.animateTo(
            targetValue = summary.freeCash.toFloat(),
            animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing)
        )
    }
    LaunchedEffect(dayFraction) {
        animatedSweep.animateTo(
            targetValue = dayFraction,
            animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing)
        )
    }

    PullToRefreshBox(
        isRefreshing = isSyncing,
        onRefresh = { vm.syncNow(silent = false) },
        modifier = Modifier.fillMaxSize()
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(TijoriDimens.CardGap)
    ) {
        // 1. Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Tijori",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    color = TijoriColors.Text
                )
                Text(
                    text = ".",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = TijoriColors.Accent
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = { vm.syncNow(silent = false) },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.Surface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                isSyncing -> TijoriColors.TextDim
                                pendingSync > 0 -> TijoriColors.Due
                                else -> TijoriColors.Accent
                            },
                            animationSpec = tween(250),
                            label = "syncDot"
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = when {
                                isSyncing -> "Syncing…"
                                pendingSync > 0 -> "$pendingSync offline"
                                else -> "Synced"
                            },
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim
                        )
                    }
                }
                IconButton(onClick = { vm.openAiChat() }) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "AI Log & Chat",
                        tint = TijoriColors.Accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { vm.togglePrivacy() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Toggle privacy",
                        tint = TijoriColors.TextDim,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { vm.openSettings() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "Lock & AI Settings",
                        tint = TijoriColors.TextDim,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // 1b. Conditional Monthly Tally Banner (days 1-5 only if last month not reconciled)
        AnimatedVisibility(
            visible = showMonthlyTallyBanner,
            enter = expandVertically(tween(240)) + fadeIn(),
            exit = shrinkVertically(tween(200)) + fadeOut()
        ) {
            Surface(
                onClick = { vm.openTallyScreen() },
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.WarnSoft,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.FactCheck, contentDescription = null, tint = TijoriColors.Committed, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tally $lastMonthName", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                        Text("Drop PDFs & wallets for a quick monthly check", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                    }
                    IconButton(onClick = { vm.dismissTallyBanner() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 2. Animated Receipt Status Banner
        val hasBanner = readyReceipts.isNotEmpty() || queuedReceipts.isNotEmpty() || failedReceipts.isNotEmpty()
        AnimatedVisibility(
            visible = hasBanner,
            enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(180))
        ) {
            when {
                readyReceipts.isNotEmpty() -> {
                    val first = readyReceipts.first()
                    Surface(
                        onClick = { vm.openReceiptReview(first) },
                        shape = RoundedCornerShape(18.dp),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(TijoriColors.Accent))
                            Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(18.dp))
                            Text(
                                text = "${readyReceipts.size} scanned receipt${if (readyReceipts.size > 1) "s" else ""} ready to review",
                                color = TijoriColors.Text,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TijoriColors.TextDim)
                        }
                    }
                }
                queuedReceipts.isNotEmpty() -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                            Text(
                                text = "${queuedReceipts.size} receipt queued offline — scans automatically when online",
                                color = TijoriColors.TextDim,
                                fontSize = 12.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                failedReceipts.isNotEmpty() -> {
                    val f = failedReceipts.first()
                    Surface(
                        onClick = { vm.retryReceipt(f.id) },
                        shape = RoundedCornerShape(18.dp),
                        color = TijoriColors.Surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = TijoriColors.Due, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Receipt scan failed — tap to retry",
                                color = TijoriColors.Text,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 3. Google Health Style Hero Ring Card + Quick Action Pills (AI Log · Snap bill · Adjust)
        Surface(
            onClick = { vm.openSpendDetail() },
            shape = RoundedCornerShape(TijoriDimens.CardRadius),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 22.dp, horizontal = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(204.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val heroColor by animateColorAsState(
                        targetValue = if (summary.freeCash < 0) TijoriColors.Due else TijoriColors.Accent,
                        animationSpec = tween(300),
                        label = "heroColor"
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeW = 10.dp.toPx()
                        val inset = strokeW / 2f
                        val arcSize = Size(size.width - strokeW, size.height - strokeW)
                        drawArc(
                            color = TijoriColors.Hairline,
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = heroColor,
                            startAngle = 140f,
                            sweepAngle = 260f * animatedSweep.value,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Yours after dues",
                            fontSize = 13.sp,
                            color = TijoriColors.TextDim
                        )
                        Spacer(Modifier.height(4.dp))
                        QuickPeekAmount(
                            amount = animatedHero.value.toDouble(),
                            masked = hidden,
                            style = TabularNumStyle.copy(
                                fontSize = 31.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.8).sp
                            ),
                            color = heroColor,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(Modifier.height(4.dp))
                        val paceDelta = when {
                            hidden -> "Hold number to peek"
                            summary.unpaidRent > 0.5 || summary.ccDue > 0.5 -> "After rent & card dues"
                            summary.prevMonthBaselineValid && summary.prevMonthSameDaySpend > 0 -> {
                                val pct = (((summary.monthSpend - summary.prevMonthSameDaySpend) / summary.prevMonthSameDaySpend) * 100.0).roundToInt()
                                if (pct > 0) "+$pct% vs last mo" else "$pct% vs last mo"
                            }
                            else -> "Day ${now.dayOfMonth} of $daysInMonth"
                        }
                        Text(
                            text = paceDelta,
                            fontSize = 12.sp,
                            color = TijoriColors.TextDim
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                // Compact Daily Safe Spend Pill (KPI #1)
                Surface(
                    onClick = { vm.openInsightsTab() },
                    shape = RoundedCornerShape(999.dp),
                    color = if (!hidden && humanKpis.safeSpendPerDay < 0) TijoriColors.WarnSoft else TijoriColors.SurfaceAlt
                ) {
                    val safeText = when {
                        hidden -> "Safe to spend: ••••/day"
                        humanKpis.safeSpendPerDay >= 0 -> "Safe to spend: ${fmtRs(humanKpis.safeSpendPerDay, false)}/day · ${humanKpis.daysLeftInMonth}d left"
                        else -> "Over budget by ${fmtRs(kotlin.math.abs(humanKpis.safeSpendTotal), false)} this month"
                    }
                    Text(
                        text = safeText,
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = if (!hidden && humanKpis.safeSpendPerDay < 0) TijoriColors.Due else TijoriColors.TextDim,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { vm.openAiChat() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.AccentSoft
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(15.dp))
                            Text("AI log", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent)
                        }
                    }
                    Surface(
                        onClick = onSnapBillClick,
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = TijoriColors.Text, modifier = Modifier.size(15.dp))
                            Text("Snap bill", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Text)
                        }
                    }
                    val unmatchedSms = remember(smsAlerts) { smsAlerts.count { it.status == "UNMATCHED" } }
                    Surface(
                        onClick = { vm.openTallyScreen() },
                        shape = RoundedCornerShape(999.dp),
                        color = if (unmatchedSms > 0) TijoriColors.WarnSoft else TijoriColors.SurfaceAlt
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.FactCheck, contentDescription = null, tint = if (unmatchedSms > 0) TijoriColors.Committed else TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                            Text(if (unmatchedSms > 0) "Tally ($unmatchedSms)" else "Tally", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Text)
                        }
                    }
                }
            }
        }

        // 4. 2x2 Google Health Tonal Metric Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TijoriDimens.CardGap)
        ) {
            MetricTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.AccountBalance,
                label = "Bank",
                value = fmtRs(summary.bank, masked = hidden),
                valueColor = if (summary.bank < 0) TijoriColors.Due else TijoriColors.Text,
                sub = if (hidden) "Hold to peek" else if (summary.ccDue > 0) "CC stays separate" else "Matches bank app",
                peekRawAmount = if (hidden) summary.bank else null,
                onClick = { vm.openReconcile() }
            )
            MetricTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CreditCard,
                label = "CC due",
                value = fmtRs(summary.ccDue, masked = false),
                valueColor = if (summary.ccDue > 0) TijoriColors.Due else TijoriColors.Accent,
                sub = if (summary.ccDue > 0) "Tap to settle" else "Settled",
                onClick = { vm.openPayCc() }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TijoriDimens.CardGap)
        ) {
            Surface(
                onClick = { vm.openSpendDetail() },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.BarChart, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        Text("Month spend", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = fmtRs(summary.monthSpend, masked = false),
                        style = TabularNumStyle.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                        color = TijoriColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    val maxSpark = max(1.0, recentSpark.maxOfOrNull { it.amount } ?: 1.0)
                    Row(
                        modifier = Modifier.fillMaxWidth().height(22.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        recentSpark.forEachIndexed { idx, pt ->
                            val targetFrac = (pt.amount / maxSpark).toFloat().coerceIn(0.15f, 1f)
                            val animFrac by animateFloatAsState(
                                targetValue = targetFrac,
                                animationSpec = tween(450 + idx * 35, easing = FastOutSlowInEasing),
                                label = "spark$idx"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(animFrac)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (idx == recentSpark.lastIndex) TijoriColors.Accent else TijoriColors.ChartBarMuted)
                            )
                        }
                    }
                }
            }

            val rentDueTotal = rentRem.sumOf { it.remaining }
            val rentValue = when {
                rentRem.isNotEmpty() -> "${rentRem.size} mo due"
                rentPaidTill != null -> "Paid"
                else -> "Set rent"
            }
            val rentSub = when {
                rentRem.isNotEmpty() -> fmtRs(rentDueTotal, masked = false)
                rentPaidTill != null -> "Till ${NepaliCalendar.absToLabel(rentPaidTill)}"
                else -> "Tap to configure"
            }
            MetricTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Home,
                label = "BS Rent",
                value = rentValue,
                valueColor = if (rentRem.isNotEmpty()) TijoriColors.Due else TijoriColors.Accent,
                sub = rentSub,
                onClick = { vm.openRentTab() }
            )
        }

        if (atmStatus.hasActiveEnvelope) {
            var showAtmSheet by remember { mutableStateOf(false) }
            var showWalletCheckDialog by remember { mutableStateOf(false) }
            var walletActualTxt by remember { mutableStateOf("") }

            if (showWalletCheckDialog) {
                AlertDialog(
                    onDismissRequest = { showWalletCheckDialog = false },
                    containerColor = TijoriColors.Surface,
                    title = { Text("Wallet check", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Tijori thinks you have ${fmtRs(atmStatus.remainingCash.coerceAtLeast(0.0), masked = false)} left. Enter actual pocket cash to auto-log the difference.",
                                fontSize = 12.5.sp,
                                color = TijoriColors.TextDim
                            )
                            OutlinedTextField(
                                value = walletActualTxt,
                                onValueChange = { walletActualTxt = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                label = { Text("Cash left in pocket (Rs.)") },
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                                ),
                                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val actual = walletActualTxt.toDoubleOrNull()
                                if (actual != null && actual >= 0.0) {
                                    vm.reconcileWalletCash(actual)
                                    walletActualTxt = ""
                                    showWalletCheckDialog = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                        ) { Text("Update") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showWalletCheckDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) }
                    }
                )
            }

            if (showAtmSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showAtmSheet = false },
                    containerColor = TijoriColors.Surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("ATM cash wallet", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text(
                            buildString {
                                append("Pulled ${fmtRs(atmStatus.totalWithdrawn, masked = false)}")
                                append(" · Spent ${fmtRs(atmStatus.totalSpentFromCash, masked = false)}")
                                if (atmStatus.lastWithdrawalLocation.isNotBlank()) append(" · ${atmStatus.lastWithdrawalLocation}")
                            },
                            fontSize = 12.5.sp,
                            color = TijoriColors.TextDim
                        )
                        Text(
                            if (atmStatus.remainingCash >= 0) "${fmtRs(atmStatus.remainingCash, masked = false)} remaining"
                            else "Overdrawn by ${fmtRs(kotlin.math.abs(atmStatus.remainingCash), masked = false)}",
                            style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                            color = if (atmStatus.remainingCash >= 0) TijoriColors.Free else TijoriColors.Committed
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    showAtmSheet = false
                                    vm.openCashSpendInFinance()
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("+ Cash spend", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            OutlinedButton(
                                onClick = {
                                    showAtmSheet = false
                                    walletActualTxt = ""
                                    showWalletCheckDialog = true
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Wallet check", fontSize = 13.sp, color = TijoriColors.TextBright) }
                        }
                        if (atmStatus.remainingCash > 0.5) {
                            TextButton(
                                onClick = {
                                    showAtmSheet = false
                                    vm.closeAtmEnvelope()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Close envelope (log remainder)", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }

            // Sleek 1-line pill on Home (tap for details/wallet check/close)
            Surface(
                onClick = { showAtmSheet = true },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Payments, contentDescription = null, tint = TijoriColors.Free, modifier = Modifier.size(18.dp))
                    Text(
                        text = buildString {
                            append(if (atmStatus.remainingCash >= 0) "${fmtRs(atmStatus.remainingCash, masked = false)} cash left" else "Cash overdrawn")
                            if (atmStatus.lastWithdrawalLocation.isNotBlank()) append(" · ${atmStatus.lastWithdrawalLocation}")
                        },
                        style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        color = TijoriColors.TextBright,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { vm.openCashSpendInFinance() },
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        color = TijoriColors.AccentSoft
                    ) {
                        Text(
                            "+ Spend",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Accent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 5. Unified Review (n) Inbox Row (Tally + SMS + Cleanup)
        if (totalReviewCount > 0) {
            if (showReviewInbox) {
                ModalBottomSheet(
                    onDismissRequest = { showReviewInbox = false },
                    containerColor = TijoriColors.Surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Review ($totalReviewCount)", style = MaterialTheme.typography.headlineSmall, color = TijoriColors.TextBright)

                        if (tallyReviewCount > 0) {
                            Surface(
                                onClick = {
                                    showReviewInbox = false
                                    vm.openTallyScreen()
                                },
                                shape = RoundedCornerShape(TijoriDimens.RowRadius),
                                color = TijoriColors.SurfaceAlt,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Statement Tally ($tallyReviewCount)", style = MaterialTheme.typography.titleMedium, color = TijoriColors.Committed)
                                        Text("Open Tally to add, link, or ignore", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                                    }
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TijoriColors.TextDim)
                                }
                            }
                        }

                        if (unmatchedSmsList.isNotEmpty()) {
                            Text("Unmatched SMS (${unmatchedSmsList.size})", style = MaterialTheme.typography.labelMedium, color = TijoriColors.Committed)
                            unmatchedSmsList.take(8).forEach { a ->
                                Surface(shape = RoundedCornerShape(TijoriDimens.RowRadius), color = TijoriColors.SurfaceAlt, modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(a.merchant, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${a.date} · ${a.account} · ${fmtRs(a.amount, false)}", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                                        }
                                        Surface(onClick = { vm.logSmsAlert(a.id) }, shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.AccentSoft) {
                                            Text("Add", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                        }
                                        Text("Ignore", style = MaterialTheme.typography.labelMedium, color = TijoriColors.TextDim, modifier = Modifier.clickable { vm.ignoreSmsAlert(a.id) }.padding(4.dp))
                                    }
                                }
                            }
                        }

                        if (activeHygieneList.isNotEmpty()) {
                            Text("Cleanup & Needs attention (${activeHygieneList.size})", style = MaterialTheme.typography.labelMedium, color = TijoriColors.Free)
                            activeHygieneList.take(8).forEach { item ->
                                Surface(shape = RoundedCornerShape(TijoriDimens.RowRadius), color = TijoriColors.SurfaceAlt, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(item.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TijoriColors.Ink)
                                        if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (item.kind == "AUTO_POLISH" && !item.entryId.isNullOrBlank()) {
                                                Surface(onClick = { vm.undoHygieneItem(item.id) }, shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.DueSoft) {
                                                    Text("Undo", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = TijoriColors.Due, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                                }
                                            }
                                            Text("Done", style = MaterialTheme.typography.labelMedium, color = TijoriColors.Free, modifier = Modifier.clickable { vm.dismissHygieneItem(item.id) }.padding(4.dp))
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            Surface(
                onClick = { showReviewInbox = true },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Inbox, contentDescription = null, tint = TijoriColors.Committed, modifier = Modifier.size(19.dp))
                        Text("Review ($totalReviewCount)", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TijoriColors.TextBright)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = buildList {
                                if (tallyReviewCount > 0) add("Tally $tallyReviewCount")
                                if (unmatchedSmsList.isNotEmpty()) add("SMS ${unmatchedSmsList.size}")
                                if (activeHygieneList.isNotEmpty()) add("AI ${activeHygieneList.size}")
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = TijoriColors.TextDim
                        )
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TijoriColors.TextDim)
                    }
                }
            }
        }

        // 6. People Owed Summary Row (clean, zero filler subtitle)
        Surface(
            onClick = { vm.openPeopleTab() },
            shape = RoundedCornerShape(TijoriDimens.CardRadius),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.PeopleOutline, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(19.dp))
                    Text("Owed to you", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Text)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = fmtRs(summary.owedTotal, masked = false),
                        style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = if (summary.owedTotal > 0.5) TijoriColors.Accent else TijoriColors.TextDim
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TijoriColors.TextDim)
                }
            }
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }
    }
}

@Composable
private fun MetricTile(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    sub: String,
    peekRawAmount: Double? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(TijoriDimens.CardRadius),
        color = TijoriColors.Surface,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                Text(label, fontSize = 12.5.sp, color = TijoriColors.TextDim)
            }
            Spacer(Modifier.height(10.dp))
            if (peekRawAmount != null) {
                QuickPeekAmount(
                    amount = peekRawAmount,
                    masked = true,
                    style = TabularNumStyle.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = value,
                    style = TabularNumStyle.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = sub,
                fontSize = 11.5.sp,
                color = TijoriColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/* ── Google Health Style Scrubbable Spend Detail Screen (Animated Bars + Smooth Scrubbing) ── */
@Composable
fun SpendDetailScreen(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()
    var range by remember { mutableStateOf("M") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val bars = remember(entries, range) { FinanceEngine.buildChartSeries(entries, range) }
    val cats = remember(entries, range) { FinanceEngine.computeCategoryBreakdown(entries, range) }
    var selectedIdx by remember(range, bars.size) { mutableIntStateOf((bars.lastIndex).coerceAtLeast(0)) }
    val haptic = LocalHapticFeedback.current

    // Smooth grow-in animation whenever range changes
    val chartGrow = remember { Animatable(0f) }
    LaunchedEffect(range, bars.size) {
        chartGrow.snapTo(0f)
        chartGrow.animateTo(1f, animationSpec = tween(480, easing = FastOutSlowInEasing))
    }

    val totalInRange = bars.sumOf { it.amount }
    val activeBar = bars.getOrNull(selectedIdx)
    val animatedActiveAmt by animateFloatAsState(
        targetValue = (activeBar?.amount ?: totalInRange).toFloat(),
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "scrubAmt"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { vm.closeSpendDetail() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TijoriColors.Text)
            }
            Text("Spending pace", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                listOf("W", "M", "6M").forEach { opt ->
                    val active = opt == range
                    val pillBg by animateColorAsState(
                        targetValue = if (active) TijoriColors.SegActive else TijoriColors.Surface,
                        animationSpec = tween(200),
                        label = "rangeBg$opt"
                    )
                    val txtColor by animateColorAsState(
                        targetValue = if (active) TijoriColors.TextBright else TijoriColors.TextDim,
                        animationSpec = tween(200),
                        label = "rangeTxt$opt"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .clickable { range = opt }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = opt,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = txtColor
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(TijoriDimens.CardRadius),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = activeBar?.detailLabel ?: "Total",
                    fontSize = 12.5.sp,
                    color = TijoriColors.TextDim
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = fmtRs(animatedActiveAmt.toDouble(), masked = false),
                    style = TabularNumStyle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
                    color = TijoriColors.Text
                )
                Text(
                    text = "Range total: ${fmtRs(totalInRange, masked = false)} · Slide finger across bars",
                    fontSize = 12.sp,
                    color = TijoriColors.Accent
                )
                Spacer(Modifier.height(18.dp))

                val maxVal = max(1.0, bars.maxOfOrNull { it.amount } ?: 1.0)
                val grow = chartGrow.value
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .pointerInput(bars) {
                            detectTapGestures { offset ->
                                if (bars.isNotEmpty()) {
                                    val idx = ((offset.x / size.width) * bars.size).toInt().coerceIn(0, bars.lastIndex)
                                    if (idx != selectedIdx) {
                                        selectedIdx = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                        }
                        .pointerInput(bars) {
                            detectHorizontalDragGestures { change, _ ->
                                if (bars.isNotEmpty()) {
                                    val idx = ((change.position.x / size.width) * bars.size).toInt().coerceIn(0, bars.lastIndex)
                                    if (idx != selectedIdx) {
                                        selectedIdx = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                        }
                ) {
                    val h = size.height
                    val w = size.width
                    for (i in 0..2) {
                        val y = h * (i / 3f) + 6.dp.toPx()
                        drawLine(TijoriColors.GridLine, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                    }
                    if (bars.isEmpty()) return@Canvas
                    val slotW = w / bars.size
                    val barW = min(slotW * 0.62f, 24.dp.toPx())
                    val topPad = 14.dp.toPx()
                    val usableH = h - topPad

                    bars.forEachIndexed { idx, pt ->
                        val frac = (pt.amount / maxVal).toFloat().coerceIn(0f, 1f) * grow
                        val bh = max(4.dp.toPx(), usableH * frac)
                        val left = idx * slotW + (slotW - barW) / 2f
                        val top = h - bh
                        val isSel = idx == selectedIdx

                        if (isSel) {
                            val cx = left + barW / 2f
                            drawLine(TijoriColors.Hairline, Offset(cx, 0f), Offset(cx, top - 6.dp.toPx()), strokeWidth = 1.2.dp.toPx())
                            drawCircle(TijoriColors.Accent, radius = 3.5.dp.toPx(), center = Offset(cx, top - 6.dp.toPx()))
                        }
                        drawRoundRect(
                            color = if (isSel) TijoriColors.Accent else TijoriColors.ChartBarMuted,
                            topLeft = Offset(left, top),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val step = max(1, bars.size / 4)
                    bars.forEachIndexed { idx, pt ->
                        if (idx == 0 || idx == bars.lastIndex || idx % step == 0) {
                            Text(pt.label, fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
            }
        }

        Text("Top categories", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
        Surface(
            shape = RoundedCornerShape(TijoriDimens.CardRadius),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val catTotal = max(1.0, cats.sumOf { it.second })
                if (cats.isEmpty()) {
                    Text("No spending recorded in this range.", fontSize = 13.sp, color = TijoriColors.TextDim)
                } else {
                    cats.take(6).forEach { (cat, amt) ->
                        val targetFrac = (amt / catTotal).toFloat().coerceIn(0.04f, 1f)
                        val animFrac by animateFloatAsState(
                            targetValue = targetFrac * chartGrow.value,
                            animationSpec = tween(420, easing = FastOutSlowInEasing),
                            label = "catBar$cat"
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedCategory = cat
                                }
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(cat, fontSize = 13.5.sp, color = TijoriColors.Text)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        fmtRs(amt, masked = false),
                                        style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                        color = TijoriColors.Text
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "View $cat transactions",
                                        tint = TijoriColors.TextDim,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(TijoriColors.Bg)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animFrac.coerceIn(0.02f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(TijoriColors.Accent)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }

    selectedCategory?.let { cat ->
        CategoryDetailSheet(
            vm = vm,
            category = cat,
            range = range,
            entries = entries,
            hidden = false,
            onDismiss = { selectedCategory = null }
        )
    }
}

@Composable
private fun CategoryDetailSheet(
    vm: TijoriViewModel,
    category: String,
    range: String,
    entries: List<Entry>,
    hidden: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val items = remember(entries, category, range) {
        FinanceEngine.computeCategoryTransactions(entries, category, range)
    }
    val totalAmount = remember(items) { items.sumOf { it.amount } }
    val rangeLabel = when (range) {
        "W" -> "Last 7 days"
        "6M" -> "Last 6 months"
        else -> "This month"
    }
    val cacheKey = "$range|$category"
    val reports by vm.categoryAiReports.collectAsState()
    val loadingKey by vm.categoryAiLoadingKey.collectAsState()
    val errors by vm.categoryAiErrors.collectAsState()
    val report = reports[cacheKey]
    val isLoading = loadingKey == cacheKey
    val errorMsg = errors[cacheKey]

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TijoriColors.Surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TijoriColors.Hairline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = category,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.TextBright
                    )
                    Text(
                        text = "$rangeLabel · ${items.size} ${if (items.size == 1) "item" else "items"}",
                        fontSize = 12.5.sp,
                        color = TijoriColors.TextDim
                    )
                }
                Text(
                    text = fmtRs(totalAmount, masked = hidden),
                    style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                    color = TijoriColors.Accent
                )
            }

            // Manual AI Analysis Card (Top) — never runs automatically
            Surface(
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Bg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = TijoriColors.Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "AI analysis",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TijoriColors.TextBright
                            )
                        }
                        when {
                            isLoading -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = TijoriColors.Accent
                                )
                            }
                            report != null -> {
                                Text(
                                    text = "Re-run",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TijoriColors.Accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = items.isNotEmpty()) {
                                            vm.analyzeCategory(category, range, rangeLabel, items, totalAmount)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            else -> {
                                Surface(
                                    onClick = {
                                        vm.analyzeCategory(category, range, rangeLabel, items, totalAmount)
                                    },
                                    enabled = items.isNotEmpty(),
                                    shape = RoundedCornerShape(999.dp),
                                    color = TijoriColors.AccentSoft
                                ) {
                                    Text(
                                        text = if (errorMsg != null) "Retry" else "Analyze",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.Accent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    when {
                        isLoading -> {
                            Text(
                                text = "Reviewing transactions…",
                                fontSize = 12.5.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                        report != null -> {
                            Text(
                                text = report.overview,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = TijoriColors.Text
                            )
                            if (report.suggestions.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(
                                        text = "Suggestions",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.TextDim
                                    )
                                    report.suggestions.forEach { s ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("•", fontSize = 13.sp, color = TijoriColors.Accent)
                                            Text(
                                                text = s,
                                                fontSize = 12.5.sp,
                                                lineHeight = 18.sp,
                                                color = TijoriColors.Text
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "Model: ${report.model}",
                                fontSize = 11.sp,
                                color = TijoriColors.TextDim.copy(alpha = 0.7f)
                            )
                        }
                        errorMsg != null -> {
                            Text(
                                text = errorMsg,
                                fontSize = 12.5.sp,
                                color = TijoriColors.Due
                            )
                        }
                        else -> {
                            Text(
                                text = "Tap Analyze for a brief formal overview and suggestions.",
                                fontSize = 12.5.sp,
                                color = TijoriColors.TextDim
                            )
                        }
                    }
                }
            }

            // Transactions list
            Text(
                text = "Transactions",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TijoriColors.TextDim
            )

            if (items.isEmpty()) {
                Text(
                    text = "No transactions found for this range.",
                    fontSize = 13.sp,
                    color = TijoriColors.TextDim
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEach { item ->
                        val metaParts = buildList {
                            add(item.date)
                            if (item.subcategory.isNotBlank() && item.subcategory != category) add(item.subcategory)
                            if (item.account.isNotBlank()) add(item.account)
                        }.joinToString(" · ")
                        Surface(
                            onClick = {
                                onDismiss()
                                vm.openQuickLog(item.entry)
                            },
                            shape = RoundedCornerShape(TijoriDimens.RowRadius),
                            color = TijoriColors.SurfaceAlt,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = item.note,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TijoriColors.TextBright,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.isBranch && item.parentNote.isNotBlank()) {
                                        Text(
                                            text = "from ${item.parentNote}",
                                            fontSize = 11.5.sp,
                                            color = TijoriColors.Accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = metaParts,
                                        fontSize = 11.5.sp,
                                        color = TijoriColors.TextDim,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = fmtRs(item.amount, masked = hidden),
                                    style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = TijoriColors.TextBright
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
