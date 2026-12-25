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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

@Composable
fun InsightsScreen(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val rentLedger by vm.rentLedger.collectAsState()
    val caReports by vm.caReports.collectAsState()
    val caArchive by vm.caArchive.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val hygieneItems by vm.hygieneItems.collectAsState()
    val recurringBills by vm.recurringBills.collectAsState()
    val kitchen by vm.kitchen.collectAsState()
    val isRegen by vm.isRegeneratingInsight.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()
    val context = LocalContext.current
    val insightsView = androidx.compose.ui.platform.LocalView.current

    var period by remember { mutableStateOf("daily") }
    var inspectingFinding by remember { mutableStateOf<CaFinding?>(null) }
    var showArchiveSheet by remember { mutableStateOf(false) }
    var showNeedsAttention by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }

    val unmatchedSms = remember(smsAlerts) { smsAlerts.filter { it.status == "UNMATCHED" } }
    val activeHygiene = remember(hygieneItems) { hygieneItems.filterNot { it.dismissed } }
    val summary = remember(entries, rentLedger) { FinanceEngine.computeSummary(entries, rentLedger) }
    val rentRemTotal = remember(entries, rentLedger) {
        NepaliCalendar.rentRemainingMonths(rentLedger, entries).sumOf { it.remaining }
    }
    val cartReserve = remember(kitchen.shopItems, kitchen.priceHistory) {
        FoodEconomyEngine.estimateShopCart(kitchen.shopItems, kitchen.priceHistory).estimatedTotalRs
    }
    val forecast = remember(summary, rentRemTotal, cartReserve, recurringBills) {
        RecurringBillsEngine.computeForecast(
            bankBalance = summary.bank,
            ccDue = summary.ccDue,
            rentDue = rentRemTotal,
            groceryReserve = cartReserve,
            bills = recurringBills
        )
    }
    val bundle = remember(period, entries, rentLedger, caReports) {
        vm.buildFacts(period)
    }
    val report = remember(period, caReports, bundle, unmatchedSms.size) {
        caReports[period] ?: CaAnalystEngine.buildOfflineCaFallback(bundle, unmatchedSms.size)
    }

    fun executeAction(action: String, finding: CaFinding?) {
        when (action) {
            "MARK_RENT_PAID" -> vm.openRentTab()
            "PAY_CARD" -> vm.openPayCc()
            "OPEN_TALLY" -> vm.openTallyScreen()
            "DRAFT_REMINDER" -> {
                val rec = bundle.byKind(FactKind.RECEIVABLE).firstOrNull()
                if (rec != null) {
                    val alias = rec.values["personAlias"] as? String ?: ""
                    val name = bundle.personAliasToReal[alias] ?: alias
                    val amt = (rec.values["amount"] as? Number)?.toDouble() ?: 0.0
                    val msg = "Hey $name, quick reminder about ${fmtRs(amt)} pending on our split/lending whenever convenient."
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Tijori reminder", msg))
                    vm.showMessage("Copied reminder for $name")
                } else {
                    vm.openPeopleTab()
                }
            }
            "OPEN_ENTRIES" -> if (finding != null) inspectingFinding = finding
            else -> if (finding != null) inspectingFinding = finding
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Personal CA",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Finance · Cashflow Advisor",
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (caArchive.isNotEmpty()) {
                    Surface(
                        onClick = { showArchiveSheet = true },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceV2
                    ) {
                        Text(
                            text = "Archive (${caArchive.size})",
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                Surface(
                    onClick = { if (!isRegen) vm.regenerateInsight(period) },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.SurfaceV2
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isRegen) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = TijoriColors.Free)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.Free, modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = if (isRegen) "Auditing…" else "Run AI",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Ink,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        if (showAddBillDialog) {
            var billName by remember { mutableStateOf("") }
            var billAmt by remember { mutableStateOf("") }
            var billDay by remember { mutableStateOf("1") }
            AlertDialog(
                onDismissRequest = { showAddBillDialog = false },
                containerColor = TijoriColors.Surface,
                title = { Text("Add recurring bill", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = billName,
                            onValueChange = { billName = it },
                            label = { Text("Name (e.g. Internet, NEA)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = billAmt,
                            onValueChange = { billAmt = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Amount (Rs.)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = billDay,
                            onValueChange = { billDay = it.filter { ch -> ch.isDigit() }.take(2) },
                            label = { Text("Due day of month (1-28)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val amt = billAmt.toDoubleOrNull() ?: 0.0
                            val day = (billDay.toIntOrNull() ?: 1).coerceIn(1, 28)
                            if (billName.isNotBlank() && amt > 0.0) {
                                TijoriHaptics.confirm(insightsView)
                                vm.saveRecurringBill(
                                    RecurringBill(
                                        id = "rb_${System.currentTimeMillis()}",
                                        name = billName.trim(),
                                        amountRs = amt,
                                        dueDay = day
                                    )
                                )
                                showAddBillDialog = false
                            } else {
                                TijoriHaptics.reject(insightsView)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                    ) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { showAddBillDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) }
                }
            )
        }

        var showBillsSheet by remember { mutableStateOf(false) }

        if (showBillsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showBillsSheet = false },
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
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Recurring bills & reserve", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Surface(
                            onClick = {
                                TijoriHaptics.tick(insightsView)
                                showAddBillDialog = true
                            },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            color = TijoriColors.AccentSoft
                        ) {
                            Text("+ Bill", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                    }
                    Text(
                        "Bills ${fmtRs(forecast.fixedBillsTotal)} · Rent ${fmtRs(forecast.rentDue)} · CC ${fmtRs(forecast.ccDue)} · Shop ~${fmtRs(forecast.groceryReserve)}",
                        fontSize = 12.sp,
                        color = TijoriColors.TextDim
                    )
                    if (forecast.upcomingBills.isEmpty()) {
                        Text("No recurring bills yet. Tap + Bill to add internet, NEA, or subscriptions.", fontSize = 13.sp, color = TijoriColors.TextDim)
                    } else {
                        forecast.upcomingBills.forEach { up ->
                            Surface(shape = RoundedCornerShape(TijoriDimens.RowRadius), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(up.bill.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Ink)
                                        Text("Due in ${up.daysAway}d · ${up.nextDueDate}", fontSize = 12.sp, color = TijoriColors.TextDim)
                                    }
                                    Text(fmtRs(up.bill.amountRs, masked = false), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                                    IconButton(
                                        onClick = {
                                            TijoriHaptics.reject(insightsView)
                                            vm.deleteRecurringBill(up.bill.id)
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove bill", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        if (showNeedsAttention) {
            ModalBottomSheet(
                onDismissRequest = { showNeedsAttention = false },
                containerColor = TijoriColors.Surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Needs attention (${activeHygiene.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Surface(
                            onClick = {
                                TijoriHaptics.tick(insightsView)
                                vm.runDailyHygienePassNow()
                            },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            color = TijoriColors.SegActive
                        ) {
                            Text("Re-check", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                    if (activeHygiene.isEmpty()) {
                        Text("Everything looks clean right now.", fontSize = 13.5.sp, color = TijoriColors.Free)
                    } else {
                        activeHygiene.take(10).forEach { item ->
                            Surface(shape = RoundedCornerShape(TijoriDimens.RowRadius), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(item.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                    Text(item.detail, fontSize = 12.sp, color = TijoriColors.TextDim)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                                        when {
                                            item.kind == "ATM_SMS" && item.alertId != null -> {
                                                Button(
                                                    onClick = {
                                                        TijoriHaptics.confirm(insightsView)
                                                        vm.logSmsAlert(item.alertId)
                                                        vm.dismissHygieneItem(item.id)
                                                    },
                                                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                                    modifier = Modifier.height(38.dp)
                                                ) { Text("Add ATM pull", fontSize = 12.sp) }
                                            }
                                            item.entryId != null -> {
                                                OutlinedButton(
                                                    onClick = {
                                                        TijoriHaptics.tick(insightsView)
                                                        showNeedsAttention = false
                                                        vm.openEntryForEditById(item.entryId)
                                                    },
                                                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                    modifier = Modifier.height(38.dp)
                                                ) { Text("Edit", fontSize = 12.sp, color = TijoriColors.Ink) }
                                            }
                                        }
                                        if (item.kind == "AUTO_POLISH" && !item.undone) {
                                            TextButton(
                                                onClick = {
                                                    TijoriHaptics.reject(insightsView)
                                                    vm.undoHygieneItem(item.id)
                                                }
                                            ) { Text("Undo", fontSize = 12.sp, color = TijoriColors.Due) }
                                        }
                                        TextButton(
                                            onClick = {
                                                TijoriHaptics.tick(insightsView)
                                                vm.dismissHygieneItem(item.id)
                                            }
                                        ) { Text("Dismiss", fontSize = 12.sp, color = TijoriColors.TextDim) }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        // Sleek 2-pill summary row (Safe to Spend + Needs Attention inbox)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = {
                    TijoriHaptics.tick(insightsView)
                    showBillsSheet = true
                },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.weight(1.2f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Safe 30d", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Text(
                        if (hidden) "• • • • •" else fmtRs(forecast.safeToSpend30d, masked = false),
                        style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        color = if (forecast.safeToSpend30d >= 0) TijoriColors.Free else TijoriColors.Due,
                        maxLines = 1
                    )
                    Text(
                        if (hidden) "Hold or open bills" else "${fmtRs(forecast.safeToSpendDaily, false)}/day · Bills",
                        fontSize = 11.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1
                    )
                }
            }
            Surface(
                onClick = {
                    TijoriHaptics.tick(insightsView)
                    showNeedsAttention = true
                },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.weight(0.95f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Cleanup", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Text(
                        if (activeHygiene.isNotEmpty()) "${activeHygiene.size} to check" else "All clear",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (activeHygiene.isNotEmpty()) TijoriColors.Committed else TijoriColors.Free,
                        maxLines = 1
                    )
                    Text("Review edits", fontSize = 11.5.sp, color = TijoriColors.TextDim, maxLines = 1)
                }
            }
        }

        Surface(shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(3.dp)) {
                listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly").forEach { (key, lbl) ->
                    val active = period == key
                    val bg by animateColorAsState(
                        targetValue = if (active) TijoriColors.SegActive else TijoriColors.SurfaceV2,
                        animationSpec = tween(180),
                        label = "caTabBg$key"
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

        CaExecutiveCard(report = report, isRegen = isRegen)

        AnimatedContent(
            targetState = period,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "caPeriodBody"
        ) { activePeriod ->
            when (activePeriod) {
                "weekly" -> WeeklyCaContent(
                    bundle = bundle,
                    report = report,
                    hidden = false,
                    onFindingTap = { f -> inspectingFinding = f },
                    onFindingAction = { a, f -> executeAction(a, f) }
                )
                "monthly" -> MonthlyCaContent(
                    bundle = bundle,
                    report = report,
                    entries = entries,
                    hidden = hidden,
                    onFindingTap = { f -> inspectingFinding = f },
                    onFindingAction = { a, f -> executeAction(a, f) }
                )
                else -> DailyCaContent(
                    bundle = bundle,
                    report = report,
                    entries = entries,
                    unmatchedSms = unmatchedSms,
                    upcomingRadar = remember(entries, rentLedger) { vm.getUpcoming14DayRadar() },
                    hidden = hidden,
                    onMarkRentPaid = { vm.openRentTab() },
                    onPayCard = { vm.openPayCc() },
                    onDraftReminder = { executeAction("DRAFT_REMINDER", null) },
                    onOpenTally = { vm.openTallyScreen() },
                    onLogSms = { id -> vm.logSmsAlert(id) },
                    onIgnoreSms = { id -> vm.ignoreSmsAlert(id) },
                    onFindingTap = { f -> inspectingFinding = f },
                    onFindingAction = { a, f -> executeAction(a, f) }
                )
            }
        }

        var openDebug by remember(period) { mutableStateOf(false) }
        val diag = remember(report.generatedAt, period) { vm.repo.getLastAiDiagnostic() }
        DebugDetailRow(
            expanded = openDebug,
            onToggle = { openDebug = !openDebug },
            model = report.model,
            keySlot = report.keySlotUsed,
            isOffline = report.isOfflineFallback,
            diag = diag,
            generatedAt = report.generatedAt,
            onResetHidden = { vm.resetDismissedInsights() }
        )

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }

    if (showArchiveSheet) {
        CaArchiveSheet(archive = caArchive, onDismiss = { showArchiveSheet = false })
    }

    inspectingFinding?.let { finding ->
        CaEvidenceSheet(
            finding = finding,
            allEntries = entries,
            hidden = hidden,
            onDismiss = { inspectingFinding = null },
            onAction = {
                inspectingFinding = null
                executeAction(finding.action, finding)
            }
        )
    }
}

@Composable
private fun CaExecutiveCard(report: CaReportDoc, isRegen: Boolean) {
    Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (report.isOfflineFallback) "OFFLINE SUMMARY · TAP RUN CA AI" else "CA ADVISOR BRIEF",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (report.isOfflineFallback) TijoriColors.Committed else TijoriColors.Free
                )
                if (isRegen) Text("Analyzing…", fontSize = 11.sp, color = TijoriColors.Free)
            }
            Text(report.headline, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, lineHeight = 23.sp)
            if (report.executiveBrief.isNotBlank()) {
                Text(report.executiveBrief, fontSize = 13.5.sp, lineHeight = 20.sp, color = TijoriColors.TextDim)
            }
        }
    }
}

@Composable
private fun PairedCaCommentary(text: String) {
    if (text.isBlank()) return
    Text(text = text, fontSize = 13.sp, lineHeight = 19.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun DailyCaContent(
    bundle: FactsBundle,
    report: CaReportDoc,
    entries: List<Entry>,
    unmatchedSms: List<ParsedSmsAlert>,
    upcomingRadar: FinanceEngine.Upcoming14DayRadar,
    hidden: Boolean,
    onMarkRentPaid: () -> Unit,
    onPayCard: () -> Unit,
    onDraftReminder: () -> Unit,
    onOpenTally: () -> Unit,
    onLogSms: (String) -> Unit,
    onIgnoreSms: (String) -> Unit,
    onFindingTap: (CaFinding) -> Unit,
    onFindingAction: (String, CaFinding) -> Unit
) {
    val shelf = bundle.byId("tijori_shelf")
    val freeCash = (shelf?.values?.get("freeCash") as? Number)?.toDouble() ?: 0.0
    val unpaidRent = (shelf?.values?.get("unpaidRent") as? Number)?.toDouble() ?: 0.0
    val cardDue = (shelf?.values?.get("cardOutstanding") as? Number)?.toDouble() ?: 0.0
    val owedToUser = (shelf?.values?.get("owedToUser") as? Number)?.toDouble() ?: 0.0

    val rentFact = bundle.byId("rent_unpaid")
    val overdueRec = bundle.byKind(FactKind.RECEIVABLE)
        .firstOrNull { ((it.values["daysOverdue"] as? Number)?.toInt() ?: 0) >= 14 }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (upcomingRadar.items.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.EventNote, contentDescription = null, tint = TijoriColors.Committed, modifier = Modifier.size(16.dp))
                    Text(upcomingRadar.summaryLine, fontSize = 12.5.sp, color = TijoriColors.Ink, lineHeight = 17.sp)
                }
            }
        }

        if (unmatchedSms.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Pinned SMS alerts (${unmatchedSms.size})", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Committed)
                    Text("Open Tally →", fontSize = 12.sp, color = TijoriColors.Free, modifier = Modifier.clickable(onClick = onOpenTally))
                }
                unmatchedSms.take(2).forEach { sms ->
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(sms.merchant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${sms.account} · ${sms.date}${if (sms.timeLabel.isNotBlank()) " ${sms.timeLabel}" else ""}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(fmtRs(sms.amount, false), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Committed)
                                Surface(onClick = { onLogSms(sms.id) }, shape = RoundedCornerShape(999.dp), color = TijoriColors.Free) {
                                    Text("+ Log", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Bg, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                }
                                IconButton(onClick = { onIgnoreSms(sms.id) }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Ignore", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (rentFact != null || overdueRec != null || cardDue > 0.5) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Actionable items", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextDim)
                rentFact?.let { rf ->
                    val months = (rf.values["months"] as? List<*>)?.joinToString(", ") { it.toString() }.orEmpty()
                    ActionObligationRow("Rent: $months", fmtRs(unpaidRent, false), "Mark paid", TijoriColors.Committed, onMarkRentPaid)
                }
                if (cardDue > 0.5) {
                    ActionObligationRow("Credit card float", fmtRs(cardDue, false), "Pay card", TijoriColors.Due, onPayCard)
                }
                overdueRec?.let { rec ->
                    val alias = rec.values["personAlias"] as? String ?: ""
                    val name = bundle.personAliasToReal[alias] ?: alias
                    val amt = (rec.values["amount"] as? Number)?.toDouble() ?: 0.0
                    val days = (rec.values["daysOverdue"] as? Number)?.toInt() ?: 0
                    ActionObligationRow("$name · ${days}d overdue", fmtRs(amt, false), "Remind", TijoriColors.Owed, onDraftReminder)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TijoriShelf(freeCash, unpaidRent, cardDue, owedToUser, hidden)
            PairedCaCommentary(report.shelfCommentary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DayStripWithMedian(entries = entries, hidden = false)
            PairedCaCommentary(report.paceOrStructureNote)
        }

        if (report.findings.isNotEmpty()) {
            CaFindingsList(report.findings, onFindingTap, onFindingAction)
        }

        if (report.watchlist.isNotEmpty()) {
            CaWatchlistCard(report.watchlist)
        }
    }
}

@Composable
private fun CaWatchlistCard(items: List<String>) {
    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("CA Watchlist", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Owed)
            items.forEach { w ->
                Text("• $w", fontSize = 13.sp, color = TijoriColors.Ink, lineHeight = 18.sp)
            }
        }
    }
}

@Composable
private fun ActionObligationRow(
    title: String,
    amountText: String,
    ctaLabel: String,
    amountColor: Color,
    onClick: () -> Unit
) {
    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.5.sp, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(amountText, style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = amountColor)
            }
            Surface(onClick = onClick, shape = RoundedCornerShape(999.dp), color = TijoriColors.SegActive) {
                Text(ctaLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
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
            QuickPeekAmount(amount = freeCash, masked = hidden, style = TabularNumStyle.copy(fontSize = 23.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Ink)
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
            val minSeg = 6.dp.toPx()
            val usable = size.width - gap * (segs.size - 1).coerceAtLeast(0)
            val widths = segs.map { (v, _) -> max(minSeg, ((v / total) * usable).toFloat()) }.toMutableList()
            val sumW = widths.sum()
            if (sumW > usable && sumW > 0f) {
                val sc = usable / sumW
                for (i in widths.indices) widths[i] *= sc
            }
            var x = 0f
            for (i in segs.indices) {
                drawRoundRect(segs[i].second, Offset(x, 0f), Size(widths[i], size.height), r)
                x += widths[i] + gap
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("free ${fmtRs(freeCash, hidden)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Free)
            if (unpaidRent > 0.5) Text("rent ${fmtRs(unpaidRent, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Committed)
            if (cardDue > 0.5) Text("card ${fmtRs(cardDue, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Due)
        }
        if (owedToUser > 0.5) {
            Text("+ ${fmtRs(owedToUser, false)} owed to you", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = TijoriColors.Owed)
        }
    }
}

@Composable
private fun DayStripWithMedian(entries: List<Entry>, hidden: Boolean) {
    val today = LocalDate.now()
    val deduped = remember(entries) { FinanceEngine.dedupeSplitGroups(entries).filter { it.type == "expense" || it.type == "split" } }
    val byDay = remember(deduped) { deduped.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } } }
    val days14 = remember(byDay, today) { (13 downTo 0).map { offset -> val d = today.minusDays(offset.toLong()); d to (byDay[d.toString()] ?: 0.0) } }
    val activeVals = remember(days14) { days14.map { it.second }.filter { it > 0.0 } }
    val medianBurn = remember(activeVals) { FinanceEngine.computeMedian(activeVals) }
    val maxDay = max(500.0, days14.maxOfOrNull { it.second } ?: 500.0)
    val todaySpend = days14.lastOrNull()?.second ?: 0.0

    Column(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "14-day daily burn strip" },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("14-day burn · median ${fmtRs(medianBurn, hidden)}", style = TabularNumStyle.copy(fontSize = 12.5.sp), color = TijoriColors.TextDim)
            Text("today ${fmtRs(todaySpend, hidden)}", style = TabularNumStyle.copy(fontSize = 12.5.sp), color = TijoriColors.Ink)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(42.dp)) {
            if (medianBurn > 0.5) {
                val medY = size.height * (1f - (medianBurn / maxDay).toFloat().coerceIn(0.1f, 0.9f))
                drawLine(
                    color = TijoriColors.TextDim.copy(alpha = 0.45f),
                    start = Offset(0f, medY),
                    end = Offset(size.width, medY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
            }
            val count = days14.size
            val slotW = size.width / count
            val barW = (slotW * 0.46f).coerceAtLeast(4.dp.toPx())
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
                    val frac = (amt / maxDay).toFloat().coerceIn(0.14f, 1f)
                    val h = size.height * frac
                    val col = when {
                        isToday -> TijoriColors.Ink
                        amt > medianBurn * 1.8 && medianBurn > 0.0 -> TijoriColors.Committed
                        else -> TijoriColors.Free
                    }
                    drawRoundRect(col, Offset(cx - barW / 2f, size.height - h), Size(barW, h), CornerRadius(3.dp.toPx(), 3.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun WeeklyCaContent(
    bundle: FactsBundle,
    report: CaReportDoc,
    hidden: Boolean,
    onFindingTap: (CaFinding) -> Unit,
    onFindingAction: (String, CaFinding) -> Unit
) {
    val spendFact = bundle.byId("period_spend")
    val weekSpend = (spendFact?.values?.get("amount") as? Number)?.toDouble() ?: 0.0
    val fixedSpend = (spendFact?.values?.get("fixedSpend") as? Number)?.toDouble() ?: 0.0
    val discSpend = (spendFact?.values?.get("discretionarySpend") as? Number)?.toDouble() ?: 0.0
    val oneOffSpend = (spendFact?.values?.get("oneOffSpend") as? Number)?.toDouble() ?: 0.0
    val baseValid = spendFact?.values?.get("baselineValid") as? Boolean ?: false
    val deltaPct = (spendFact?.values?.get("deltaPct") as? Number)?.toInt()

    val habits = bundle.byKind(FactKind.HABIT)

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("Trailing 7 days", fontSize = 13.5.sp, color = TijoriColors.TextDim)
                    if (baseValid && deltaPct != null) {
                        val txt = when {
                            deltaPct < 0 -> "${abs(deltaPct)}% below prior week"
                            deltaPct > 0 -> "$deltaPct% above prior week"
                            else -> "Flat vs prior week"
                        }
                        Text(txt, fontSize = 12.sp, color = if (deltaPct <= 0) TijoriColors.Free else TijoriColors.Committed)
                    }
                }
                Text(fmtRs(weekSpend, hidden), style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Ink)
            }

            val maxPart = max(1.0, max(fixedSpend, max(discSpend, oneOffSpend)))
            SimpleMetricBarRow("Discretionary", discSpend, maxPart, TijoriColors.Committed, hidden)
            SimpleMetricBarRow("Fixed & bills", fixedSpend, maxPart, TijoriColors.Free, hidden)
            if (oneOffSpend > 0.5) {
                SimpleMetricBarRow("One-offs", oneOffSpend, maxPart, TijoriColors.Owed, hidden)
            }
            PairedCaCommentary(report.shelfCommentary)
        }

        if (habits.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Trailing7DayRepeatMatrix(habits = habits, hidden = hidden)
                PairedCaCommentary(report.forecastOrAnnualNote.ifBlank { report.paceOrStructureNote })
            }
        }

        if (report.findings.isNotEmpty()) {
            CaFindingsList(report.findings, onFindingTap, onFindingAction)
        }

        if (report.watchlist.isNotEmpty()) {
            CaWatchlistCard(report.watchlist)
        }
    }
}

@Composable
private fun Trailing7DayRepeatMatrix(habits: List<InsightFact>, hidden: Boolean) {
    val letters = (habits.firstOrNull()?.values?.get("weekDotLabels") as? List<*>)
        ?.map { it.toString() }
        ?.takeIf { it.size == 7 }
        ?: (6L downTo 0L).map { LocalDate.now().minusDays(it).dayOfWeek.name.first().toString() }

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Verified 3+ repeats (last 7d)", fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                letters.forEach { ch ->
                    Text(ch, fontSize = 11.5.sp, color = TijoriColors.TextDim, modifier = Modifier.width(12.dp))
                }
            }
        }
        habits.forEach { h ->
            val phrase = h.values["phrase"] as? String ?: ""
            val count = (h.values["count"] as? Number)?.toInt() ?: 0
            val ann = (h.values["annualizedRunRate"] as? Number)?.toDouble() ?: 0.0
            val dots = (h.values["weekDots"] as? List<*>)?.map { it == true } ?: List(7) { false }
            Row(
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$phrase repeated $count times, annualized ${fmtRs(ann, hidden)}" },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(phrase, fontSize = 13.5.sp, color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${count}x · ~${fmtRs(ann, hidden)}/yr", style = TabularNumStyle.copy(fontSize = 11.sp), color = TijoriColors.TextDim)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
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

@Composable
private fun MonthlyCaContent(
    bundle: FactsBundle,
    report: CaReportDoc,
    entries: List<Entry>,
    hidden: Boolean,
    onFindingTap: (CaFinding) -> Unit,
    onFindingAction: (String, CaFinding) -> Unit
) {
    val today = LocalDate.now()
    val monthName = today.month.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
    val spendFact = bundle.byId("period_spend")
    val inc = (spendFact?.values?.get("income") as? Number)?.toDouble() ?: 0.0
    val outAll = (spendFact?.values?.get("amount") as? Number)?.toDouble() ?: 0.0
    val everyday = (spendFact?.values?.get("everydaySpend") as? Number)?.toDouble() ?: outAll
    val oneOff = (spendFact?.values?.get("oneOffSpend") as? Number)?.toDouble() ?: 0.0
    val kept = inc - outAll
    val retentionPct = if (inc > 0.5) round((kept / inc) * 100.0).toInt() else null

    val forecastFact = bundle.byId("month_forecast")
    val expMonth = (forecastFact?.values?.get("expectedMonthSpend") as? Number)?.toDouble() ?: outAll
    val cashToLeave = (forecastFact?.values?.get("cashStillToLeave") as? Number)?.toDouble() ?: 0.0
    val runway = (forecastFact?.values?.get("runwayMonths") as? Number)?.toDouble()

    val oneOffFacts = bundle.byKind(FactKind.ONE_OFF)
    val oneOffIds = remember(oneOffFacts) { oneOffFacts.flatMap { it.evidence }.toSet() }
    var everydayOnly by remember { mutableStateOf(false) }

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
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("$monthName cashflow retention", fontSize = 13.5.sp, color = TijoriColors.TextDim)
                if (retentionPct != null) {
                    Text(
                        "$retentionPct% kept",
                        style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = if (retentionPct >= 30) TijoriColors.Free else TijoriColors.Committed
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MonthSummaryStat("Inflow", inc, TijoriColors.Free, hidden)
                MonthSummaryStat("Outflow", outAll, TijoriColors.Ink, false)
                MonthSummaryStat("Retained", kept, if (kept >= 0) TijoriColors.Free else TijoriColors.Due, hidden)
            }
            if (inc > 0.5) {
                Canvas(modifier = Modifier.fillMaxWidth().height(11.dp)) {
                    val r = CornerRadius(size.height / 2f, size.height / 2f)
                    val evW = ((everyday / inc).toFloat().coerceIn(0f, 1f)) * size.width
                    val ooW = ((oneOff / inc).toFloat().coerceIn(0f, 1f - evW / size.width)) * size.width
                    val retW = (size.width - evW - ooW).coerceAtLeast(0f)
                    drawRoundRect(TijoriColors.SurfaceV2, cornerRadius = r)
                    if (evW > 2f) drawRoundRect(TijoriColors.Committed, Offset(0f, 0f), Size(evW, size.height), r)
                    if (ooW > 2f) drawRoundRect(TijoriColors.Owed, Offset(evW, 0f), Size(ooW, size.height), r)
                    if (retW > 2f) drawRoundRect(TijoriColors.Free, Offset(evW + ooW, 0f), Size(retW, size.height), r)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("everyday ${fmtRs(everyday, hidden)}", style = TabularNumStyle.copy(fontSize = 11.sp), color = TijoriColors.Committed)
                    if (oneOff > 0.5) Text("one-offs ${fmtRs(oneOff, hidden)}", style = TabularNumStyle.copy(fontSize = 11.sp), color = TijoriColors.Owed)
                    Text("retained ${fmtRs(kept.coerceAtLeast(0.0), hidden)}", style = TabularNumStyle.copy(fontSize = 11.sp), color = TijoriColors.Free)
                }
            }
            PairedCaCommentary(report.shelfCommentary)
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Category concentration", fontSize = 13.5.sp, color = TijoriColors.TextDim)
                Row(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(TijoriColors.SurfaceV2).padding(2.dp)) {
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
                    SimpleMetricBarRow(cat, amt, maxCat, TijoriColors.Free, false)
                }
            }
            if (oneOffFacts.isNotEmpty()) {
                val summary = oneOffFacts.take(3).joinToString(", ") { f ->
                    val note = (f.values["note"] as? String ?: "").take(22)
                    val amt = (f.values["amount"] as? Number)?.toDouble() ?: 0.0
                    "$note ${fmtRs(amt, hidden)}"
                }
                Text("One-offs excluded in Everyday: $summary", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
            PairedCaCommentary(report.paceOrStructureNote)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("Month-end projection", fontSize = 13.5.sp, color = TijoriColors.TextDim)
                Text(fmtRs(expMonth, false), style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Ink)
            }
            val maxProj = max(expMonth, outAll).coerceAtLeast(1.0)
            SimpleMetricBarRow("Spent so far", outAll, maxProj, TijoriColors.Free, false)
            SimpleMetricBarRow("Projected", expMonth, maxProj, TijoriColors.Committed, false)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cash still to leave: ${fmtRs(cashToLeave, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.TextDim)
                if (runway != null) {
                    Text("Runway: ${runway} mos", style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Free)
                }
            }
            PairedCaCommentary(report.forecastOrAnnualNote)
        }

        if (report.findings.isNotEmpty()) {
            CaFindingsList(report.findings, onFindingTap, onFindingAction)
        }

        if (report.watchlist.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("CA Watchlist", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Owed)
                    report.watchlist.forEach { w ->
                        Text("• $w", fontSize = 13.sp, color = TijoriColors.Ink, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CaFindingsList(
    findings: List<CaFinding>,
    onTap: (CaFinding) -> Unit,
    onAction: (String, CaFinding) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("CA Analysis & Recommendations", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextDim)
        findings.forEach { f ->
            val accent = when (f.kind) {
                "PRIORITY" -> TijoriColors.Committed
                "RISK", "LEAK" -> TijoriColors.Due
                "WIN" -> TijoriColors.Free
                else -> TijoriColors.Owed
            }
            val actionLbl = when (f.action) {
                "MARK_RENT_PAID" -> "Mark rent paid →"
                "PAY_CARD" -> "Settle card →"
                "DRAFT_REMINDER" -> "Copy reminder →"
                "OPEN_TALLY" -> "Open Tally →"
                "OPEN_ENTRIES" -> if (f.evidenceIds.isNotEmpty()) "Inspect ${f.evidenceIds.size} entries →" else ""
                else -> if (f.evidenceIds.isNotEmpty()) "Inspect entries →" else ""
            }
            Surface(onClick = { onTap(f) }, shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(f.kind.lowercase(Locale.US).replaceFirstChar { it.uppercase() }, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                    Text(f.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                    if (f.analysis.isNotBlank()) Text(f.analysis, fontSize = 13.sp, lineHeight = 19.sp, color = TijoriColors.TextDim)
                    if (f.actionNote.isNotBlank()) Text(f.actionNote, fontSize = 12.5.sp, color = TijoriColors.Ink, lineHeight = 18.sp)
                    if (actionLbl.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = actionLbl,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Free,
                            modifier = Modifier.clickable { onAction(f.action, f) }
                        )
                    }
                }
            }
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
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label ${fmtRs(amount, hidden)}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(label, fontSize = 13.sp, color = TijoriColors.TextDim, modifier = Modifier.width(86.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(999.dp)).background(TijoriColors.SurfaceV2)) {
            if (frac > 0.01f) {
                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(frac.coerceAtLeast(0.04f)).clip(RoundedCornerShape(999.dp)).background(barColor))
            }
        }
        Text(fmtRs(amount, masked = false), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = TijoriColors.Ink)
    }
}

@Composable
private fun MonthSummaryStat(label: String, amount: Double, color: Color, hidden: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 12.sp, color = TijoriColors.TextDim)
        QuickPeekAmount(amount = amount, masked = hidden, style = TabularNumStyle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold), color = color)
    }
}

@Composable
private fun CaEvidenceSheet(
    finding: CaFinding,
    allEntries: List<Entry>,
    hidden: Boolean,
    onDismiss: () -> Unit,
    onAction: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val evSet = remember(finding) { finding.evidenceIds.toSet() }
    val matched = remember(evSet, allEntries) { allEntries.filter { it.id in evSet } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = TijoriColors.SurfaceV2) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(finding.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
            if (finding.analysis.isNotBlank()) Text(finding.analysis, fontSize = 14.sp, lineHeight = 20.sp, color = TijoriColors.TextDim)
            if (finding.actionNote.isNotBlank()) Text(finding.actionNote, fontSize = 13.5.sp, color = TijoriColors.Free)

            if (matched.isNotEmpty()) {
                Text("Supporting entries (${matched.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                matched.take(20).forEach { e ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TijoriColors.Bg).padding(horizontal = 12.dp, vertical = 9.dp),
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

            if (finding.action != "NONE" && finding.action != "OPEN_ENTRIES") {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text(
                        when (finding.action) {
                            "MARK_RENT_PAID" -> "Open Rent Ledger"
                            "PAY_CARD" -> "Settle Credit Card"
                            "DRAFT_REMINDER" -> "Copy Reminder"
                            "OPEN_TALLY" -> "Open Tally"
                            else -> "Continue"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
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
    keySlot: Int,
    isOffline: Boolean,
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
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TijoriColors.SurfaceV2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val slotStr = if (keySlot >= 0) " (Google Key #${keySlot + 1})" else ""
                Text("Model: ${if (isOffline) "offline CA fallback" else "$model$slotStr"}", fontSize = 11.5.sp, color = TijoriColors.Ink)
                if (diag.isNotBlank()) Text("Routing trace: $diag", fontSize = 11.sp, color = TijoriColors.TextDim)
                if (generatedAt.isNotBlank()) Text("Updated: ${generatedAt.take(19).replace("T", " ")} UTC", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                TextButton(onClick = onResetHidden, contentPadding = PaddingValues(0.dp)) {
                    Text("Restore hidden items", fontSize = 11.5.sp, color = TijoriColors.Free)
                }
            }
        }
    }
}


@Composable
private fun CaArchiveSheet(
    archive: List<CaReportDoc>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = TijoriColors.SurfaceV2) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("CA Report Archive (${archive.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
            Text("Synced to Firestore so your Personal CA remembers multi-month trends.", fontSize = 12.sp, color = TijoriColors.TextDim)
            archive.take(20).forEach { doc ->
                Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${doc.periodType.replaceFirstChar { it.uppercase() }} · ${doc.asOfDate}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                            Text(doc.model, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        Text(doc.headline, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                        if (doc.executiveBrief.isNotBlank()) {
                            Text(doc.executiveBrief, fontSize = 12.5.sp, color = TijoriColors.TextDim, lineHeight = 18.sp)
                        }
                    }
                }
            }
        }
    }
}
