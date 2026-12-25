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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import kotlin.math.abs
import kotlin.math.max

@Composable
fun RentPeopleScreen(vm: TijoriViewModel) {
    val subTab by vm.rentPeopleSubTab.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                listOf("BS Rent", "People & Splits").forEachIndexed { idx, lbl ->
                    val active = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) TijoriColors.SegActive else TijoriColors.Surface)
                            .clickable { vm.setRentPeopleSubTab(idx) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            fontSize = 13.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) TijoriColors.TextBright else TijoriColors.TextDim
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { dir * (it / 8) } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(200)) { -dir * (it / 10) } + fadeOut(tween(150)))
            },
            label = "rentPeopleSub"
        ) { activeSub ->
            if (activeSub == 0) RentLedgerContent(vm) else PeopleLedgerContent(vm)
        }
    }
}

@Composable
private fun RentLedgerContent(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val ledger by vm.rentLedger.collectAsState()
    val hidden = false // Selective Eye masks Bank & Free balances only

    val curBs = remember { NepaliCalendar.getNepaliDate() }
    var bsYear by remember { mutableIntStateOf(curBs.year) }
    var showRentSettings by remember { mutableStateOf(false) }
    var payingMonthAbs by remember { mutableStateOf<Int?>(null) }

    val ranges = remember(bsYear) { NepaliCalendar.bsYearAdRanges(bsYear) }
    val rem = remember(ledger, entries) { NepaliCalendar.rentRemainingMonths(ledger, entries) }
    val remTotal = rem.sumOf { it.remaining }
    val paidTill = remember(ledger, entries) { NepaliCalendar.rentPaidTill(ledger, entries) }
    val adv = remember(entries) { NepaliCalendar.rentAdvanceTotal(entries) }
    val yearPaid = remember(ledger, bsYear, entries) { NepaliCalendar.rentYearPaidTotal(ledger, bsYear, entries) }
    val billable = NepaliCalendar.billableAbs()
    val nowA = NepaliCalendar.absNow()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { bsYear-- }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous year", tint = TijoriColors.Text)
                }
                Text("BS $bsYear", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                IconButton(onClick = { bsYear++ }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next year", tint = TijoriColors.Text)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(TijoriDimens.CardRadius),
            color = TijoriColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = { showRentSettings = true },
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    color = TijoriColors.SurfaceAlt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Monthly rent", fontSize = 12.sp, color = TijoriColors.TextDim)
                            Text("Tap to adjust rate from any month", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                fmtRs(ledger.monthlyRent, masked = false),
                                style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                                color = TijoriColors.Accent
                            )
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                SummaryRow(
                    left = if (rem.isNotEmpty()) "Remaining (${rem.size} mo)" else "Status",
                    right = if (rem.isNotEmpty()) fmtRs(remTotal, masked = false) else "Up to date",
                    rightColor = if (rem.isNotEmpty()) TijoriColors.Due else TijoriColors.Accent
                )
                SummaryRow(
                    left = "Paid till",
                    right = paidTill?.let { NepaliCalendar.absToLabel(it) } ?: "—",
                    rightColor = TijoriColors.Text
                )
                if (adv > 0.5) {
                    SummaryRow(
                        left = "Advance paid",
                        right = fmtRs(adv, masked = false),
                        rightColor = TijoriColors.Accent
                    )
                }
                SummaryRow(
                    left = "Total paid in BS $bsYear",
                    right = fmtRs(yearPaid, masked = false),
                    rightColor = TijoriColors.Text
                )
                val rentCtx = LocalContext.current
                val rentView = LocalView.current
                OutlinedButton(
                    onClick = {
                        TijoriHaptics.confirm(rentView)
                        val bmp = QrCardHelper.generateRentSummaryCard(
                            bsYear = bsYear,
                            monthlyRent = ledger.monthlyRent,
                            paidTillLabel = paidTill?.let { NepaliCalendar.absToLabel(it) } ?: "—",
                            remainingMonths = rem.size,
                            remainingTotal = remTotal,
                            advanceRs = adv,
                            yearPaidTotal = yearPaid
                        )
                        QrCardHelper.shareBitmap(rentCtx, bmp, "tijori_rent_bs_$bsYear.png", "Share Rent Summary")
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = TijoriColors.Accent)
                    Spacer(Modifier.width(6.dp))
                    Text("Share BS $bsYear rent card", fontSize = 12.5.sp, color = TijoriColors.Accent)
                }
            }
        }

        for (mi in 0 until 12) {
            val a = NepaliCalendar.absKey(bsYear, mi)
            val due = NepaliCalendar.rentDueFor(ledger, a)
            val paid = NepaliCalendar.rentPaidFor(ledger, a, entries)
            val (statusLabel, statusColor) = when {
                paid > 0 && paid + 0.5 >= due && due > 0 ->
                    if (a > billable) "Advance" to TijoriColors.Accent else "Paid" to TijoriColors.Accent
                paid > 0 && paid < due -> "Partial" to TijoriColors.Due
                paid <= 0 && due > 0 && a <= billable -> "Due" to TijoriColors.Due
                a == nowA -> "Next month" to TijoriColors.TextDim
                else -> "Upcoming" to TijoriColors.TextDim
            }

            Surface(
                onClick = { payingMonthAbs = a },
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.Surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${NepaliCalendar.MONTHS[mi]} $bsYear",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.Text
                        )
                        Text(
                            text = ranges[a] ?: "",
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = when (statusColor) {
                            TijoriColors.Due -> TijoriColors.DueSoft
                            TijoriColors.Accent -> TijoriColors.AccentSoft
                            else -> TijoriColors.SurfaceAlt
                        }
                    ) {
                        Text(
                            text = statusLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = if (paid > 0) "${fmtRs(paid, hidden)} / ${fmtRs(due, hidden)}" else fmtRs(due, hidden),
                        style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = TijoriColors.TextDim
                    )
                }
            }
        }

        Text(
            text = "Tap any month to pay. Extra money automatically rolls forward into upcoming months as advance. A month's rent becomes due after that month ends.",
            fontSize = 12.sp,
            color = TijoriColors.TextDim,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(84.dp))
    }

    if (showRentSettings) {
        var rentTxt by remember { mutableStateOf(if (ledger.monthlyRent > 0) ledger.monthlyRent.toInt().toString() else "") }
        var fromMonthIdx by remember { mutableIntStateOf(curBs.month) }
        var fromYearTxt by remember { mutableStateOf(curBs.year.toString()) }

        AlertDialog(
            onDismissRequest = { showRentSettings = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Monthly rent", color = TijoriColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = rentTxt,
                        onValueChange = { rentTxt = it },
                        label = { Text("Rent amount (Rs.)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Apply starting from:", fontSize = 12.sp, color = TijoriColors.TextDim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = { fromMonthIdx = (fromMonthIdx + 1) % 12 },
                            shape = RoundedCornerShape(10.dp),
                            color = TijoriColors.SurfaceAlt,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                NepaliCalendar.MONTHS[fromMonthIdx],
                                color = TijoriColors.Text,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        OutlinedTextField(
                            value = fromYearTxt,
                            onValueChange = { fromYearTxt = it },
                            label = { Text("BS Year") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = rentTxt.toDoubleOrNull()
                    val y = fromYearTxt.toIntOrNull() ?: curBs.year
                    if (v != null && v > 0) {
                        vm.updateMonthlyRent(v, y, fromMonthIdx)
                        showRentSettings = false
                    }
                }) { Text("Save", color = TijoriColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showRentSettings = false }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }

    payingMonthAbs?.let { anchor ->
        val due = NepaliCalendar.rentDueFor(ledger, anchor)
        val paid = NepaliCalendar.rentPaidFor(ledger, anchor, entries)
        val remaining = max(0.0, due - paid)
        var payAmtTxt by remember(anchor) {
            mutableStateOf((if (remaining > 0) remaining else due).toInt().toString())
        }
        var payAcc by remember { mutableStateOf("Bank") }
        val parsedAmt = payAmtTxt.toDoubleOrNull() ?: 0.0
        val allocPreview = remember(parsedAmt, anchor, ledger, entries) {
            NepaliCalendar.allocateRentPayment(ledger, anchor, parsedAmt, entries)
        }

        ModalBottomSheet(
            onDismissRequest = { payingMonthAbs = null },
            containerColor = TijoriColors.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Pay rent — ${NepaliCalendar.absToLabel(anchor)}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Text
                )
                Text(
                    "Due ${fmtRs(due)} · Paid ${fmtRs(paid)} · Remaining ${fmtRs(remaining)}",
                    fontSize = 12.5.sp,
                    color = TijoriColors.TextDim
                )
                OutlinedTextField(
                    value = payAmtTxt,
                    onValueChange = { payAmtTxt = it },
                    label = { Text("Amount (Rs.)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Bank", "Credit Card").forEach { acc ->
                        val sel = payAcc == acc
                        Surface(
                            onClick = { payAcc = acc },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(acc, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = TijoriColors.SurfaceAlt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (allocPreview.plan.isEmpty()) {
                            Text("Enter an amount to preview allocation.", fontSize = 12.sp, color = TijoriColors.TextDim)
                        } else {
                            allocPreview.plan.forEach { p ->
                                val tag = if (p.a > billable) " (advance)" else ""
                                Text(
                                    "${NepaliCalendar.absToLabel(p.a)}: +${fmtRs(p.put)}$tag",
                                    fontSize = 12.5.sp,
                                    color = if (p.a > billable) TijoriColors.Accent else TijoriColors.Text
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        if (parsedAmt > 0 && allocPreview.plan.isNotEmpty()) {
                            vm.payRent(anchor, parsedAmt, payAcc)
                            payingMonthAbs = null
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Confirm rent payment", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PeopleLedgerContent(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val hidden = false // Selective Eye masks Bank & Free balances only
    val context = LocalContext.current

    var showAll by remember { mutableStateOf(false) }
    val people = remember(entries) { FinanceEngine.computePeopleSummaries(entries) }
    val visible = remember(people, showAll) {
        if (showAll) people else people.filter { abs(it.balance) > 0.5 }
    }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val showFullHistory = remember { mutableStateMapOf<String, Boolean>() }
    var collectTarget by remember { mutableStateOf<PersonSummary?>(null) }
    var qrTarget by remember { mutableStateOf<PersonSummary?>(null) }
    val peopleView = LocalView.current

    if (qrTarget != null) {
        val person = qrTarget!!
        val esewaPhone = remember { vm.repo.getOwnPhoneSet().firstOrNull() ?: TijoriRepository.DEFAULT_OWN_PHONE }
        val qrBitmap = remember(person.name, esewaPhone) {
            QrCardHelper.generateMinimalEsewaQrCard(
                personName = person.name,
                esewaPhone = esewaPhone,
                esewaName = TijoriRepository.DEFAULT_ESEWA_NAME
            )
        }
        AlertDialog(
            onDismissRequest = { qrTarget = null },
            containerColor = TijoriColors.Bg,
            text = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "${person.name} eSewa QR",
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        TijoriHaptics.confirm(peopleView)
                        val slug = person.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "person" }
                        QrCardHelper.shareBitmap(context, qrBitmap, "esewa_qr_$slug.png", "Share QR for ${person.name}")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share QR")
                }
            },
            dismissButton = {
                TextButton(onClick = { qrTarget = null }) {
                    Text("Close", color = TijoriColors.TextDim)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val owedTotal = people.sumOf { max(0.0, it.balance) }
            Column {
                Text("Owed to you", fontSize = 12.sp, color = TijoriColors.TextDim)
                Text(
                    fmtRs(owedTotal, masked = false),
                    style = TabularNumStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    color = TijoriColors.Accent
                )
            }
            Surface(
                onClick = { showAll = !showAll },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.Surface
            ) {
                Text(
                    text = if (showAll) "Showing all (${people.size})" else "Active (${visible.size})",
                    fontSize = 12.sp,
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }

        if (visible.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                Text("Everyone is settled.", color = TijoriColors.TextDim, fontSize = 13.5.sp)
            }
        } else {
            visible.forEach { p ->
                val isExp = expanded[p.name] == true
                val fullHist = showFullHistory[p.name] == true
                val balColor = when {
                    p.balance > 0.5 -> TijoriColors.Accent
                    p.balance < -0.5 -> TijoriColors.Due
                    else -> TijoriColors.TextDim
                }
                val sub = when {
                    p.balance > 0.5 -> "owes you · ${p.lastDate}"
                    p.balance < -0.5 -> "you owe · ${p.lastDate}"
                    else -> "settled · ${p.lastDate}"
                }

                Surface(
                    shape = RoundedCornerShape(TijoriDimens.CardRadius),
                    color = TijoriColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded[p.name] = !isExp }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(balColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                                Text(sub, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            }
                            Text(
                                fmtRs(abs(p.balance), masked = hidden),
                                style = TabularNumStyle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold),
                                color = balColor
                            )
                            val pRot by animateFloatAsState(
                                targetValue = if (isExp) 180f else 0f,
                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                label = "pRot"
                            )
                            Icon(
                                Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TijoriColors.TextDim,
                                modifier = Modifier.rotate(pRot)
                            )
                        }

                        AnimatedVisibility(
                            visible = isExp,
                            enter = expandVertically(tween(250, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                            exit = shrinkVertically(tween(200)) + fadeOut(tween(140))
                        ) {
                            Column {
                            HorizontalDivider(color = TijoriColors.Hairline)
                            val rows = if (fullHist || p.balance <= 0.5) p.allTxns else p.activeTxns
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rows.forEach { t ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(t.date.drop(5), fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        Text(
                                            text = buildString {
                                                append(t.note.ifBlank { t.label })
                                                if (t.isPartialRem && t.originalAmount != null) {
                                                    append(" (rem. of ${fmtRs(t.originalAmount)})")
                                                }
                                            },
                                            fontSize = 12.5.sp,
                                            color = TijoriColors.Text,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${if (t.amount >= 0) "+" else "−"}${fmtRs(abs(t.amount), hidden)}",
                                            style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                            color = if (t.amount >= 0) TijoriColors.Text else TijoriColors.Accent
                                        )
                                    }
                                }

                                if (p.archivedCount > 0) {
                                    TextButton(
                                        onClick = { showFullHistory[p.name] = !fullHist },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            if (fullHist) "Hide ${p.archivedCount} settled items" else "Show ${p.archivedCount} settled items",
                                            color = TijoriColors.TextDim,
                                            fontSize = 12.sp
                                        )
                                    }
                                }

                                if (p.balance > 0.5) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.confirm(peopleView)
                                                collectTarget = p
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.AccentSoft,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                                Text("Collect", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent)
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.tick(peopleView)
                                                qrTarget = p
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.SurfaceAlt
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Rounded.QrCode2, contentDescription = "Show eSewa QR", tint = TijoriColors.TextBright, modifier = Modifier.size(16.dp))
                                                Text("QR", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.tick(peopleView)
                                                val lines = buildList {
                                                    add("Tijori Split Summary — ${p.name}")
                                                    add("Total Outstanding: ${fmtRs(p.balance)}")
                                                    add("")
                                                    p.activeTxns.reversed().forEach { t ->
                                                        val remStr = if (t.isPartialRem && t.originalAmount != null) " (rem. of ${fmtRs(t.originalAmount)})" else ""
                                                        add("• ${t.date}: ${t.note.ifBlank { t.label }}$remStr — ${fmtRs(t.amount)}")
                                                    }
                                                }.joinToString("\n")
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("Tijori split", lines))
                                                vm.showMessage("Copied ${p.name}'s breakdown")
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.SurfaceAlt,
                                            modifier = Modifier.weight(0.9f)
                                        ) {
                                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                                Text("Copy", fontSize = 12.5.sp, color = TijoriColors.Text)
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(84.dp))
    }

    collectTarget?.let { p ->
        var amtTxt by remember(p.name) { mutableStateOf(p.balance.toInt().toString()) }
        var noteTxt by remember(p.name) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { collectTarget = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Collect from ${p.name}", color = TijoriColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Outstanding: ${fmtRs(p.balance)}", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                    OutlinedTextField(
                        value = amtTxt,
                        onValueChange = { amtTxt = it },
                        label = { Text("Amount received (Rs.)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteTxt,
                        onValueChange = { noteTxt = it },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = amtTxt.toDoubleOrNull()
                    if (v != null && v > 0) {
                        vm.collectFromPerson(p.name, v, noteTxt)
                        collectTarget = null
                    }
                }) { Text("Save", color = TijoriColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { collectTarget = null }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}

@Composable
private fun SummaryRow(left: String, right: String, rightColor: androidx.compose.ui.graphics.Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left, fontSize = 13.sp, color = TijoriColors.TextDim)
        Text(right, style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = rightColor)
    }
}
