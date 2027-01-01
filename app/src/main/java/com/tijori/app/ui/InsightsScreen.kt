@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

@Composable
fun InsightsScreen(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val rentLedger by vm.rentLedger.collectAsState()
    val caReports by vm.caReports.collectAsState()
    val caArchive by vm.caArchive.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val hygieneItems by vm.hygieneItems.collectAsState()
    val recurringBills by vm.recurringBills.collectAsState()
    val monthlySavingsGoal by vm.monthlySavingsGoal.collectAsState()
    val isRegen by vm.isRegeneratingInsight.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()
    val askAnswer by vm.askMyMoneyAnswer.collectAsState()
    val askError by vm.askMyMoneyError.collectAsState()
    val askLoading by vm.askMyMoneyLoading.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current

    var period by remember { mutableStateOf("daily") }
    var askQuery by remember { mutableStateOf("") }
    var inspectingFinding by remember { mutableStateOf<CaFinding?>(null) }
    var showArchiveSheet by remember { mutableStateOf(false) }
    var showNeedsAttention by remember { mutableStateOf(false) }
    var showBillsSheet by remember { mutableStateOf(false) }
    var showAddBillDialog by remember { mutableStateOf(false) }

    val unmatchedSms = remember(smsAlerts) { smsAlerts.filter { it.status == "UNMATCHED" } }
    val activeHygiene = remember(hygieneItems) { hygieneItems.filterNot { it.dismissed } }
    val summary = remember(entries, rentLedger) { FinanceEngine.computeSummary(entries, rentLedger) }
    val kpis = remember(entries, rentLedger, recurringBills, monthlySavingsGoal) {
        FinanceEngine.computeHumanKpis(entries, rentLedger, recurringBills, monthlySavingsGoal)
    }
    val rentRemTotal = remember(entries, rentLedger) {
        NepaliCalendar.rentRemainingMonths(rentLedger, entries).sumOf { it.remaining }
    }
    val forecast = remember(summary, rentRemTotal, recurringBills) {
        RecurringBillsEngine.computeForecast(
            bankBalance = summary.bank,
            ccDue = summary.ccDue,
            rentDue = rentRemTotal,
            groceryReserve = 0.0,
            bills = recurringBills
        )
    }
    val reportPeriod = if (period == "charts") "daily" else period
    val bundle = remember(reportPeriod, entries, rentLedger, caReports) { vm.buildFacts(reportPeriod) }
    val report = remember(reportPeriod, caReports, bundle, unmatchedSms.size) {
        caReports[reportPeriod] ?: CaAnalystEngine.buildOfflineCaFallback(bundle, unmatchedSms.size)
    }

    val rentFact = bundle.byId("rent_unpaid")
    val overdueRec = bundle.byKind(FactKind.RECEIVABLE)
        .firstOrNull { ((it.values["daysOverdue"] as? Number)?.toInt() ?: 0) >= 14 }
    val hasNeedsHandling = rentFact != null || summary.ccDue > 0.5 || overdueRec != null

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
                    val msg = "Hey $name, quick reminder about ${fmtRs(amt)} pending whenever convenient."
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Tijori reminder", msg))
                    vm.showMessage("Copied reminder for $name")
                } else {
                    vm.openPeopleTab()
                }
            }
            else -> if (finding != null) inspectingFinding = finding
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Money Check",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Plain-English coach",
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim
                )
            }
            if (caArchive.isNotEmpty()) {
                Surface(
                    onClick = { showArchiveSheet = true },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.SurfaceV2
                ) {
                    Text(
                        text = "History (${caArchive.size})",
                        fontSize = 11.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
            if (period != "charts") {
                Surface(
                    onClick = { if (!isRegen) vm.regenerateInsight(reportPeriod) },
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
                            text = if (isRegen) "Checking…" else "Run Brief",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Ink,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Top KPI pill strip: Daily Safe Spend + Cleanup
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = {
                    TijoriHaptics.tick(view)
                    showBillsSheet = true
                },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.weight(1.3f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Safe to spend", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Text(
                        text = when {
                            hidden -> "• • • /day"
                            else -> "${fmtRs(kpis.safeSpendPerDay, false)}/day"
                        },
                        style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        color = if (hidden || kpis.safeSpendPerDay >= 0) TijoriColors.Free else TijoriColors.Due,
                        maxLines = 1
                    )
                    Text(
                        text = if (hidden) "Hold eye to show · Bills" else "Next ${kpis.daysLeftInMonth} days · tap for bills",
                        fontSize = 11.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1
                    )
                }
            }
            Surface(
                onClick = {
                    TijoriHaptics.tick(view)
                    showNeedsAttention = true
                },
                shape = RoundedCornerShape(TijoriDimens.CardRadius),
                color = TijoriColors.Surface,
                modifier = Modifier.weight(0.9f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Cleanup", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Text(
                        text = if (activeHygiene.isNotEmpty()) "${activeHygiene.size} to check" else "All clear",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (activeHygiene.isNotEmpty()) TijoriColors.Committed else TijoriColors.Free,
                        maxLines = 1
                    )
                    Text("Review edits", fontSize = 11.5.sp, color = TijoriColors.TextDim, maxLines = 1)
                }
            }
        }

        // 4-tab Period switcher: Daily | Weekly | Monthly | Charts
        Surface(shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(3.dp)) {
                listOf("daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "charts" to "Charts").forEach { (key, lbl) ->
                    val active = period == key
                    val bg by animateColorAsState(
                        targetValue = if (active) TijoriColors.SegActive else TijoriColors.SurfaceV2,
                        animationSpec = tween(180),
                        label = "briefTab$key"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .clickable {
                                if (!active) {
                                    TijoriHaptics.tick(view)
                                    period = key
                                }
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) TijoriColors.Ink else TijoriColors.TextDim,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        if (period == "charts") {
            InsightsChartsTab(
                vm = vm,
                entries = entries,
                rentLedger = rentLedger,
                hidden = hidden
            )
        } else {
            // Ask My Money plain-English Q&A bar
            Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = askQuery,
                            onValueChange = { askQuery = it },
                            placeholder = { Text("Ask my money…", color = TijoriColors.TextDim, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(999.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (askQuery.isNotBlank() && !askLoading) vm.askMyMoney(askQuery)
                            }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = TijoriColors.Bg,
                                unfocusedContainerColor = TijoriColors.Bg,
                                focusedBorderColor = TijoriColors.Free,
                                unfocusedBorderColor = TijoriColors.Hairline,
                                focusedTextColor = TijoriColors.Ink,
                                unfocusedTextColor = TijoriColors.Ink
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (askLoading) {
                            TextButton(onClick = { TijoriHaptics.tick(view); vm.cancelAskMyMoney() }) {
                                Text("Cancel", fontSize = 12.sp, color = TijoriColors.Due, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (askQuery.isNotBlank()) {
                                        TijoriHaptics.tick(view)
                                        vm.askMyMoney(askQuery)
                                    }
                                },
                                enabled = askQuery.isNotBlank(),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Ask", tint = if (askQuery.isNotBlank()) TijoriColors.Free else TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Food spend this month?",
                            "Who owes me money?",
                            "Can I spend Rs. 10,000?"
                        ).forEach { chip ->
                            Surface(
                                onClick = {
                                    TijoriHaptics.tick(view)
                                    askQuery = chip
                                    vm.askMyMoney(chip)
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.SurfaceV2
                            ) {
                                Text(
                                    text = chip,
                                    fontSize = 11.5.sp,
                                    color = TijoriColors.TextDim,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    if (askLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TijoriColors.Free)
                            Text("Checking your numbers…", fontSize = 12.sp, color = TijoriColors.TextDim)
                        }
                    } else if (!askAnswer.isNullOrBlank()) {
                        Surface(shape = RoundedCornerShape(12.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = askAnswer.orEmpty(),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = TijoriColors.Ink,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { askQuery = ""; vm.clearAskMyMoney() },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear answer", tint = TijoriColors.TextDim, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    } else if (!askError.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(askError.orEmpty(), fontSize = 12.sp, color = TijoriColors.Due, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.clearAskMyMoney() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("Clear", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            }
                        }
                    }
                }
            }

            // 1. The Straight Answer (Top Card)
            Surface(shape = RoundedCornerShape(20.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (report.isOfflineFallback) "THE STRAIGHT ANSWER · OFFLINE" else "THE STRAIGHT ANSWER",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (report.isOfflineFallback) TijoriColors.Committed else TijoriColors.Free
                        )
                        if (isRegen) Text("Checking…", fontSize = 11.sp, color = TijoriColors.Free)
                    }
                    Text(report.headline, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, lineHeight = 23.sp)
                    if (report.executiveBrief.isNotBlank()) {
                        Text(report.executiveBrief, fontSize = 13.5.sp, lineHeight = 20.sp, color = TijoriColors.TextDim)
                    }
                }
            }

            // 2. Conditional: Needs Handling Now (hidden completely when clear!)
            if (hasNeedsHandling) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Needs handling now", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Committed)
                    rentFact?.let { rf ->
                        val months = (rf.values["months"] as? List<*>)?.joinToString(", ") { it.toString() }.orEmpty()
                        SimpleActionRow("Rent due: $months", fmtRs(rentRemTotal, false), "Mark Rent Paid", TijoriColors.Committed) { vm.openRentTab() }
                    }
                    if (summary.ccDue > 0.5) {
                        SimpleActionRow("Card bill due", fmtRs(summary.ccDue, false), "Pay Card", TijoriColors.Due) { vm.openPayCc() }
                    }
                    overdueRec?.let { rec ->
                        val alias = rec.values["personAlias"] as? String ?: ""
                        val name = bundle.personAliasToReal[alias] ?: alias
                        val amt = (rec.values["amount"] as? Number)?.toDouble() ?: 0.0
                        val days = (rec.values["daysOverdue"] as? Number)?.toInt() ?: 0
                        SimpleActionRow("$name owes you (${days}d)", fmtRs(amt, false), "Copy Reminder", TijoriColors.Owed) { executeAction("DRAFT_REMINDER", null) }
                    }
                }
            }

            // 3. Deterministic Human KPIs (100% Offline)
            HumanKpisSection(kpis = kpis, hidden = hidden)

            // 4. Max 3 Plain Takeaways (HEADS UP / LEAK / WIN)
            val topFindings = report.findings.take(3)
            if (topFindings.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Key takeaways", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextDim)
                    topFindings.forEach { f ->
                        val kindLabel = when (f.kind.uppercase(Locale.US)) {
                            "LEAK", "EFFICIENCY" -> "LEAK"
                            "WIN" -> "WIN"
                            else -> "HEADS UP"
                        }
                        val accent = when (kindLabel) {
                            "WIN" -> TijoriColors.Free
                            "LEAK" -> TijoriColors.Due
                            else -> TijoriColors.Committed
                        }
                        val actionLbl = when (f.action) {
                            "MARK_RENT_PAID" -> "Mark rent paid →"
                            "PAY_CARD" -> "Pay card →"
                            "DRAFT_REMINDER" -> "Copy reminder →"
                            "OPEN_TALLY" -> "Open Tally →"
                            else -> if (f.evidenceIds.isNotEmpty()) "See ${f.evidenceIds.size} entries →" else ""
                        }
                        Surface(
                            onClick = { inspectingFinding = f },
                            shape = RoundedCornerShape(18.dp),
                            color = TijoriColors.SurfaceV2,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(kindLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                                Text(f.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                if (f.analysis.isNotBlank()) Text(f.analysis, fontSize = 13.sp, lineHeight = 19.sp, color = TijoriColors.TextDim)
                                if (f.actionNote.isNotBlank()) Text(f.actionNote, fontSize = 12.5.sp, color = TijoriColors.Ink, lineHeight = 18.sp)
                                if (actionLbl.isNotBlank()) {
                                    Text(
                                        text = actionLbl,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TijoriColors.Free,
                                        modifier = Modifier.clickable { executeAction(f.action, f) }.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Debug detail (collapsed)
            var openDebug by remember(reportPeriod) { mutableStateOf(false) }
            val diag = remember(report.generatedAt, reportPeriod) { vm.repo.getLastAiDiagnostic() }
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
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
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
                    OutlinedTextField(value = billName, onValueChange = { billName = it }, label = { Text("Name (e.g. Internet, NEA)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = billAmt, onValueChange = { billAmt = it.filter { ch -> ch.isDigit() || ch == '.' } }, label = { Text("Amount (Rs.)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = billDay, onValueChange = { billDay = it.filter { ch -> ch.isDigit() }.take(2) }, label = { Text("Due day of month (1-28)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = billAmt.toDoubleOrNull() ?: 0.0
                        val day = (billDay.toIntOrNull() ?: 1).coerceIn(1, 28)
                        if (billName.isNotBlank() && amt > 0.0) {
                            TijoriHaptics.confirm(view)
                            vm.saveRecurringBill(RecurringBill(id = "rb_${System.currentTimeMillis()}", name = billName.trim(), amountRs = amt, dueDay = day))
                            showAddBillDialog = false
                        } else TijoriHaptics.reject(view)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddBillDialog = false }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }

    if (showBillsSheet) {
        ModalBottomSheet(onDismissRequest = { showBillsSheet = false }, containerColor = TijoriColors.Surface) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Recurring bills", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    Surface(
                        onClick = { TijoriHaptics.tick(view); showAddBillDialog = true },
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        color = TijoriColors.AccentSoft
                    ) {
                        Text("+ Bill", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
                Text(
                    "Bills ${fmtRs(forecast.fixedBillsTotal)} · Rent ${fmtRs(forecast.rentDue)} · Card ${fmtRs(forecast.ccDue)}" +
                        if (monthlySavingsGoal > 0.5) " · Goal ${fmtRs(monthlySavingsGoal, false)}" else "",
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
                                IconButton(onClick = { TijoriHaptics.reject(view); vm.deleteRecurringBill(up.bill.id) }, modifier = Modifier.size(40.dp)) {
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
        ModalBottomSheet(onDismissRequest = { showNeedsAttention = false }, containerColor = TijoriColors.Surface) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Needs attention (${activeHygiene.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    Surface(
                        onClick = { TijoriHaptics.tick(view); vm.runDailyHygienePassNow() },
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
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when {
                                        item.kind == "DUPLICATE" && item.entryId != null -> {
                                            Button(
                                                onClick = { TijoriHaptics.reject(view); vm.deleteDuplicateHygieneItem(item.id, item.entryId) },
                                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.DueSolid, contentColor = TijoriColors.TextBright),
                                                modifier = Modifier.height(36.dp)
                                            ) { Text("Delete duplicate", fontSize = 12.sp) }
                                            OutlinedButton(
                                                onClick = { TijoriHaptics.tick(view); showNeedsAttention = false; vm.openEntryForEditById(item.entryId) },
                                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                modifier = Modifier.height(36.dp)
                                            ) { Text("Inspect", fontSize = 12.sp, color = TijoriColors.Ink) }
                                        }
                                        item.kind == "ATM_SMS" && item.alertId != null -> {
                                            Button(
                                                onClick = { TijoriHaptics.confirm(view); vm.logSmsAlert(item.alertId); vm.dismissHygieneItem(item.id) },
                                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                                modifier = Modifier.height(36.dp)
                                            ) { Text("Add ATM pull", fontSize = 12.sp) }
                                        }
                                        item.entryId != null -> {
                                            OutlinedButton(
                                                onClick = { TijoriHaptics.tick(view); showNeedsAttention = false; vm.openEntryForEditById(item.entryId) },
                                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                modifier = Modifier.height(36.dp)
                                            ) { Text("Edit", fontSize = 12.sp, color = TijoriColors.Ink) }
                                        }
                                    }
                                    if (item.kind == "AUTO_POLISH" && !item.undone) {
                                        TextButton(onClick = { TijoriHaptics.reject(view); vm.undoHygieneItem(item.id) }) {
                                            Text("Undo", fontSize = 12.sp, color = TijoriColors.Due)
                                        }
                                    }
                                    TextButton(onClick = { TijoriHaptics.tick(view); vm.dismissHygieneItem(item.id) }) {
                                        Text("Dismiss", fontSize = 12.sp, color = TijoriColors.TextDim)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showArchiveSheet) {
        ModalBottomSheet(onDismissRequest = { showArchiveSheet = false }, containerColor = TijoriColors.SurfaceV2) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Past briefs (${caArchive.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                caArchive.take(20).forEach { doc ->
                    Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${doc.periodType.replaceFirstChar { it.uppercase() }} · ${doc.asOfDate}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                                Text(doc.model, fontSize = 11.sp, color = TijoriColors.TextDim)
                            }
                            Text(doc.headline, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            if (doc.executiveBrief.isNotBlank()) Text(doc.executiveBrief, fontSize = 12.5.sp, color = TijoriColors.TextDim, lineHeight = 18.sp)
                        }
                    }
                }
            }
        }
    }

    inspectingFinding?.let { finding ->
        val evSet = remember(finding) { finding.evidenceIds.toSet() }
        val matched = remember(evSet, entries) { entries.filter { it.id in evSet } }
        ModalBottomSheet(onDismissRequest = { inspectingFinding = null }, containerColor = TijoriColors.SurfaceV2) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(finding.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                if (finding.analysis.isNotBlank()) Text(finding.analysis, fontSize = 14.sp, lineHeight = 20.sp, color = TijoriColors.TextDim)
                if (finding.actionNote.isNotBlank()) Text(finding.actionNote, fontSize = 13.5.sp, color = TijoriColors.Free)
                if (matched.isNotEmpty()) {
                    Text("Entries (${matched.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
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
                            Text(fmtRs(e.amount, false), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                        }
                    }
                }
                if (finding.action != "NONE" && finding.action != "OPEN_ENTRIES") {
                    Button(
                        onClick = { inspectingFinding = null; executeAction(finding.action, finding) },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text(
                            when (finding.action) {
                                "MARK_RENT_PAID" -> "Open Rent"
                                "PAY_CARD" -> "Pay Card"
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
}

@Composable
private fun HumanKpisSection(kpis: FinanceEngine.HumanKpis, hidden: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // KPI 2: Same-Day Pace vs Last Month
        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (kpis.paceIsGood) Icons.Rounded.TrendingDown else Icons.Rounded.TrendingUp,
                    contentDescription = null,
                    tint = if (kpis.paceIsGood) TijoriColors.Free else TijoriColors.Committed,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pace vs last month", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                    Text(
                        text = kpis.paceLabel,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (kpis.paceIsGood) TijoriColors.Free else TijoriColors.Committed
                    )
                }
            }
        }

        // KPI 3: 3-Bucket Money Split (Fixed · Everyday · One-Offs) + Savings Rate
        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("This month's split", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                    kpis.savingsRatePct?.let { pct ->
                        Text(
                            text = if (hidden) "Saved •••%" else "Saved $pct% (${fmtRs(kpis.savedRs, false)})",
                            style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            color = if (pct >= 20) TijoriColors.Free else if (pct >= 0) TijoriColors.Committed else TijoriColors.Due
                        )
                    }
                }
                val total = max(1.0, kpis.monthSpendTotal)
                Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                    val r = CornerRadius(size.height / 2f, size.height / 2f)
                    val fixedW = (kpis.fixedSpend / total).toFloat().coerceIn(0f, 1f) * size.width
                    val everydayW = (kpis.everydaySpend / total).toFloat().coerceIn(0f, 1f) * size.width
                    val oneOffW = (kpis.oneOffSpend / total).toFloat().coerceIn(0f, 1f) * size.width
                    drawRoundRect(TijoriColors.SurfaceAlt, cornerRadius = r)
                    if (fixedW > 1f) drawRoundRect(TijoriColors.Free, Offset(0f, 0f), Size(fixedW, size.height), r)
                    if (everydayW > 1f) drawRoundRect(TijoriColors.Committed, Offset(fixedW, 0f), Size(everydayW, size.height), r)
                    if (oneOffW > 1f) drawRoundRect(TijoriColors.Owed, Offset(fixedW + everydayW, 0f), Size(oneOffW, size.height), r)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Fixed ${fmtRs(kpis.fixedSpend, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Free)
                    Text("Everyday ${fmtRs(kpis.everydaySpend, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Committed)
                    Text("One-offs ${fmtRs(kpis.oneOffSpend, false)}", style = TabularNumStyle.copy(fontSize = 11.5.sp), color = TijoriColors.Owed)
                }
            }
        }

        // KPI 4: Food Split & Top 3 Money Drains
        Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Food & top 3 drains", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Eating out (${kpis.eatingOutCount}x)", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        Text(fmtRs(kpis.eatingOutSpend, false), style = TabularNumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Committed)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Groceries (${kpis.groceriesCount}x)", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        Text(fmtRs(kpis.groceriesSpend, false), style = TabularNumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Free)
                    }
                }
                if (kpis.topDrains.isNotEmpty()) {
                    HorizontalDivider(color = TijoriColors.Hairline)
                    val maxD = kpis.topDrains.maxOfOrNull { it.amount }?.coerceAtLeast(1.0) ?: 1.0
                    kpis.topDrains.forEach { d ->
                        val frac = (d.amount / maxD).toFloat().coerceIn(0.04f, 1f)
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(d.label, fontSize = 12.5.sp, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(108.dp))
                            Box(modifier = Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(999.dp)).background(TijoriColors.SurfaceAlt)) {
                                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(frac).clip(RoundedCornerShape(999.dp)).background(TijoriColors.Free))
                            }
                            Text(fmtRs(d.amount, false), style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = TijoriColors.Ink)
                        }
                    }
                }
            }
        }

        // KPI 5: Quiet Fee & Repeat Leak Counter (last 30d)
        if (kpis.feeTotalRs > 0.5 || kpis.smallRepeatTotalRs > 0.5) {
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Quiet leaks (last 30d)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                    if (kpis.feeTotalRs > 0.5) {
                        Text(
                            "Bank & transfer fees: ${fmtRs(kpis.feeTotalRs, false)} (${kpis.feeCount}x)",
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                            color = TijoriColors.Committed
                        )
                    }
                    if (kpis.smallRepeatTotalRs > 0.5) {
                        val topNote = if (kpis.smallRepeatTopLabel.isNotBlank()) " · top: ${kpis.smallRepeatTopLabel}" else ""
                        Text(
                            "Small repeats (3+): ${fmtRs(kpis.smallRepeatTotalRs, false)} (${kpis.smallRepeatCount}x$topNote)",
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                            color = TijoriColors.TextDim
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleActionRow(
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
                Text(title, fontSize = 13.sp, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(amountText, style = TabularNumStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = amountColor)
            }
            Surface(onClick = onClick, shape = RoundedCornerShape(999.dp), color = TijoriColors.SegActive) {
                Text(ctaLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp))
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
                val slotStr = if (keySlot >= 0) " (Key #${keySlot + 1})" else ""
                Text("Model: ${if (isOffline) "offline summary" else "$model$slotStr"}", fontSize = 11.5.sp, color = TijoriColors.Ink)
                if (diag.isNotBlank()) Text("Trace: $diag", fontSize = 11.sp, color = TijoriColors.TextDim)
                if (generatedAt.isNotBlank()) Text("Updated: ${generatedAt.take(19).replace("T", " ")} UTC", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                TextButton(onClick = onResetHidden, contentPadding = PaddingValues(0.dp)) {
                    Text("Restore hidden items", fontSize = 11.5.sp, color = TijoriColors.Free)
                }
            }
        }
    }
}
