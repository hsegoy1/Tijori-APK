@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tijori.app.data.AtmCashEngine
import com.tijori.app.data.fmtRs
import kotlin.math.abs

@Composable
fun TallyScreen(
    vm: TijoriViewModel,
    onPickStatementsClick: () -> Unit,
    onRequestSmsPermission: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val entries by vm.entries.collectAsState()
    val uploaded by vm.uploadedStatements.collectAsState()
    val session by vm.tallySession.collectAsState()
    val tallyDays by vm.tallyDays.collectAsState()
    val partialMode by vm.tallyPartialMode.collectAsState()
    val autoDelete by vm.autoDeleteStatements.collectAsState()
    val isRunningAi by vm.isRunningTallyAi.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val smsAiProposals by vm.smsAiProposals.collectAsState()
    val savedBatch by vm.savedStatementBatch.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()

    val atmStatus = remember(entries) { AtmCashEngine.computeEnvelopeStatus(entries) }
    var subTab by remember { mutableStateOf(0) } // 0 = Weekly & CC Statements, 1 = SMS Radar
    var aliasingTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // Pair(rawDesc, phone)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = { vm.closeTallyScreen() }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TijoriColors.Ink)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Tally & SMS Radar", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                Text("NMB · Laxmi Sunrise · eSewa · Khalti · Nabil CC", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
        }

        // Sub-tab switcher
        Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(3.dp)) {
                val unmatchedSmsCnt = smsAlerts.count { it.status == "UNMATCHED" }
                listOf(0 to "Statements", 1 to "SMS Radar${if (unmatchedSmsCnt > 0) " ($unmatchedSmsCnt)" else ""}").forEach { (idx, lbl) ->
                    val active = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) TijoriColors.SegActive else TijoriColors.SurfaceV2)
                            .clickable { subTab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, fontSize = 12.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) TijoriColors.Ink else TijoriColors.TextDim)
                    }
                }
            }
        }

        // Live ATM Cash Envelope Card (only shown when active!)
        if (atmStatus.hasActiveEnvelope) {
            Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("ATM Cash Envelope", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                        Text(
                            if (atmStatus.remainingCash >= 0) "${fmtRs(atmStatus.remainingCash)} left (excluded from Bank tally)"
                            else "Overdrawn by ${fmtRs(abs(atmStatus.remainingCash))} — log ATM withdrawal",
                            fontSize = 13.sp,
                            color = TijoriColors.Ink
                        )
                    }
                    if (atmStatus.remainingCash > 0.5) {
                        OutlinedButton(onClick = { vm.closeAtmEnvelope() }, shape = RoundedCornerShape(999.dp)) {
                            Text("Close", fontSize = 12.sp, color = TijoriColors.Ink)
                        }
                    }
                }
            }
        }

        if (subTab == 0) {
            // ── WEEKLY & MONTHLY CC STATEMENT TALLY ──
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Drop Bank PDFs, Excels or Nabil CC", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            Text("Saturday 7:30 PM weekly · 27th monthly CC · or Share → Tijori", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        if (uploaded.isNotEmpty()) {
                            TextButton(onClick = { vm.clearUploadedStatements() }) {
                                Text("Clear", fontSize = 12.sp, color = TijoriColors.TextDim)
                            }
                        }
                    }

                    Button(
                        onClick = onPickStatementsClick,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (uploaded.isEmpty()) "Select PDF / XLSX / CC Image" else "+ Add More Files (${uploaded.size} loaded)", fontWeight = FontWeight.SemiBold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "Last 7d", 14 to "14d", 30 to "30d").forEach { (d, lbl) ->
                            val sel = tallyDays == d
                            Surface(
                                onClick = { vm.setTallyDays(d) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.SegActive else TijoriColors.Bg,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(lbl, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.Ink else TijoriColors.TextDim)
                                }
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-delete originals after import", fontSize = 12.5.sp, color = TijoriColors.Ink)
                            Text("Cleans Downloads once confirmed in Tijori", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        Switch(checked = autoDelete, onCheckedChange = { vm.setAutoDeleteStatements(it) })
                    }

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Partial-upload safe mode", fontSize = 12.5.sp, color = TijoriColors.Ink)
                            Text("Ignore Tijori entries from banks you skipped", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        Switch(checked = partialMode, onCheckedChange = { vm.setTallyPartialMode(it) })
                    }

                    savedBatch?.let { b ->
                        val statusTxt = when (b.aiStatus) {
                            "DONE" -> "Saved locally · Audited by ${b.aiModelUsed.ifBlank { "Heavy AI" }} ✓"
                            "PENDING_AI" -> "Saved locally · Queued for off-peak Helium / Hydrogen / Nemotron audit"
                            else -> "Saved locally"
                        }
                        Text(statusTxt, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (b.aiStatus == "DONE") TijoriColors.Free else TijoriColors.Committed)
                    }

                    if (uploaded.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            uploaded.forEach { st ->
                                val balStr = st.closingBalance?.let { if (hidden) " · Bal • • •" else " · Bal ${fmtRs(it)}" } ?: ""
                                Text("• ${st.sourceName} (${st.rows.size} rows$balStr)", fontSize = 12.sp, color = TijoriColors.Free)
                            }
                        }
                    }
                }
            }

            session?.let { s ->
                // Continuity Watermark + First-Drift Breakpoint + Pooled Closing Balance Card
                Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Matched ${s.matched.size}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                            Text("Internal ${s.selfTransfersCancelled.size}", fontSize = 12.sp, color = TijoriColors.TextDim)
                            if (s.refundCashbackPaired.isNotEmpty()) {
                                Text("Refund/CB ${s.refundCashbackPaired.size}", fontSize = 12.sp, color = TijoriColors.Owed)
                            }
                            val revCnt = s.missingInTijori.size + s.unloggedBankFees.size + s.amountMismatches.size + s.missingOnStatement.size
                            Text("Review $revCnt", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (revCnt == 0) TijoriColors.Free else TijoriColors.Committed)
                        }

                        // Continuity Watermark Checks
                        s.watermarkChecks.filter { it.status != "FIRST_RUN" }.forEach { wm ->
                            Text(
                                text = "${wm.sourceName}: ${wm.detail}",
                                fontSize = 11.5.sp,
                                color = if (wm.status == "CONTINUOUS") TijoriColors.Free else TijoriColors.Committed
                            )
                        }

                        // First-Drift Breakpoint Pinpointing!
                        if (s.firstDriftDetail.isNotBlank()) {
                            Surface(shape = RoundedCornerShape(12.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Flag, contentDescription = null, tint = TijoriColors.Committed, modifier = Modifier.size(16.dp))
                                    Text(s.firstDriftDetail, fontSize = 12.sp, color = TijoriColors.Ink, lineHeight = 16.sp)
                                }
                            }
                        }

                        if (s.combinedClosingBalance != null) {
                            HorizontalDivider(color = TijoriColors.Hairline)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Combined statements", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                QuickPeekAmount(s.combinedClosingBalance, masked = hidden, style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Tijori Bank balance", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                QuickPeekAmount(s.tijoriBankBalance, masked = hidden, style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                            }
                            s.closingBalanceGap?.let { gap ->
                                val gapCol = if (abs(gap) < 1.0) TijoriColors.Free else TijoriColors.Committed
                                Text(
                                    text = if (abs(gap) < 1.0) "Pooled Bank balanced ✓" else "Pooled gap: ${fmtRs(gap, false)}",
                                    style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                    color = gapCol
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (s.missingInTijori.isNotEmpty() || s.missingOnStatement.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { vm.runAiTallyDetective() },
                                    enabled = !isRunningAi,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Text(if (isRunningAi) "Auditing…" else "Heavy AI Audit", fontSize = 12.sp, color = TijoriColors.Ink)
                                }
                            }
                            Button(
                                onClick = {
                                    val cleanZero = vm.finishWeeklyTally()
                                    if (cleanZero) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                modifier = Modifier.weight(1f).height(42.dp)
                            ) {
                                Text("Finish Week & Purge", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Monthly Nabil Credit Card Statement Reconciliation Card!
                s.ccSummary?.let { cc ->
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Nabil Credit Card Statement", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Committed)
                                if (cc.dueDate.isNotBlank()) Text("Due ${cc.dueDate}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Due)
                            }
                            Text(
                                "Statement ${fmtRs(cc.totalOutstanding)} · Min pay ${fmtRs(cc.minimumPayment)} · Tijori CC ${fmtRs(cc.tijoriCcDue)}",
                                style = TabularNumStyle.copy(fontSize = 12.5.sp),
                                color = TijoriColors.Ink
                            )
                            if (cc.interestCharges > 0.0 || cc.feesCharges > 0.0) {
                                Text(
                                    "Alert: Interest ${fmtRs(cc.interestCharges)} · Fees ${fmtRs(cc.feesCharges)} detected!",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TijoriColors.Due
                                )
                            }
                            Text(
                                "Matched ${cc.matchedCount} · Missing swipes ${cc.missingCardSwipes.size} · Missing payments ${cc.missingPayments.size}",
                                fontSize = 12.sp,
                                color = TijoriColors.TextDim
                            )
                            cc.missingCardSwipes.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TijoriColors.Bg).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(row.description, fontSize = 13.sp, color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${row.date} · ${fmtRs(row.amount)}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    Surface(onClick = { vm.logCcStatementSwipe(row) }, shape = RoundedCornerShape(999.dp), color = TijoriColors.Free) {
                                        Text("+ Log CC", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Bg, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                    }
                                }
                            }
                            cc.missingPayments.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TijoriColors.Bg).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Payment Credit", fontSize = 13.sp, color = TijoriColors.Free)
                                        Text("${row.date} · ${fmtRs(row.amount)}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    Surface(onClick = { vm.logCcStatementSwipe(row) }, shape = RoundedCornerShape(999.dp), color = TijoriColors.SegActive) {
                                        Text("+ Log CC Pay", fontSize = 11.5.sp, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // One-Tap Micro-Fee Bundle Card!
                if (s.unloggedBankFees.isNotEmpty()) {
                    val feeTotal = s.unloggedBankFees.sumOf { it.amount }
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${s.unloggedBankFees.size} bank/transfer fee(s) detected", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                    Text(
                                        s.unloggedBankFees.take(3).joinToString(", ") { "${it.sourceName} ${fmtRs(it.amount)}" },
                                        fontSize = 11.5.sp,
                                        color = TijoriColors.TextDim
                                    )
                                }
                                Button(
                                    onClick = { vm.logAllBankFees() },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp)
                                ) {
                                    Text("Log all (${fmtRs(feeTotal)})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Actionable AI Detective Clues (1-tap Apply + Dismiss!)
                if (s.aiProposals.isNotEmpty()) {
                    Text("AI Detective Clues (${s.aiProposals.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                    s.aiProposals.forEachIndexed { idx, p ->
                        val cta = when (p.kind) {
                            "MISSING_IN_TIJORI" -> "+ Log"
                            "LINK_PAIR" -> p.suggestedAmount?.let { "Adjust ${fmtRs(it)}" } ?: "Apply"
                            "LIKELY_DUPLICATE" -> "Delete duplicate"
                            "WRONG_ACCOUNT" -> "Move to CC"
                            else -> ""
                        }
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.kind.replace("_", " "), fontSize = 10.5.sp, color = TijoriColors.Free, fontWeight = FontWeight.Bold)
                                Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                if (p.detail.isNotBlank()) Text(p.detail, fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (cta.isNotBlank()) {
                                        Surface(
                                            onClick = { vm.applyStatementAiProposal(p, idx) },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.Free
                                        ) {
                                            Text(cta, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Bg, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                        }
                                    }
                                    Surface(
                                        onClick = { vm.dismissStatementAiProposal(idx) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.Bg
                                    ) {
                                        Text("Dismiss", fontSize = 11.5.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Bucket 1: On Statement, Missing in Tijori (+ Quick Alias button!)
                if (s.missingInTijori.isNotEmpty()) {
                    Text("On statement, missing in Tijori (${s.missingInTijori.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Committed)
                    s.missingInTijori.forEach { row ->
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(row.description, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val timePart = if (row.timeLabel.isNotBlank()) " · ${row.timeLabel}" else ""
                                    Text("${row.sourceName} · ${row.date}$timePart", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "${if (row.direction == "CREDIT") "+" else "−"}${fmtRs(row.amount, false)}",
                                        style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                        color = if (row.direction == "CREDIT") TijoriColors.Free else TijoriColors.Ink
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Surface(
                                            onClick = { aliasingTarget = row.description to row.counterpartyPhone },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.Bg
                                        ) {
                                            Text("Name", fontSize = 11.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                        }
                                        Surface(
                                            onClick = { vm.logTallyStatementRow(row) },
                                            shape = RoundedCornerShape(999.dp),
                                            color = TijoriColors.AccentSoft
                                        ) {
                                            Text("+ Log", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bucket 2: Amount Mismatches
                if (s.amountMismatches.isNotEmpty()) {
                    Text("Amount mismatches (${s.amountMismatches.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Owed)
                    s.amountMismatches.forEach { mm ->
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(mm.entry.note.ifBlank { mm.statementRow.description }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                Text(
                                    "Tijori ${fmtRs(mm.entry.totalAmount ?: mm.entry.amount, false)} vs ${mm.statementRow.sourceName} ${fmtRs(mm.statementRow.amount, false)} · ${mm.hint}",
                                    fontSize = 12.sp,
                                    color = TijoriColors.TextDim
                                )
                                Button(
                                    onClick = { vm.adjustEntryFromTally(mm.entry.id, mm.statementRow.amount) },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.SegActive, contentColor = TijoriColors.Ink),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text("Adjust to ${fmtRs(mm.statementRow.amount)}", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Bucket 3: In Tijori, Missing on Statement
                if (s.missingOnStatement.isNotEmpty()) {
                    Text("In Tijori Bank, not on uploaded statements (${s.missingOnStatement.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Due)
                    s.missingOnStatement.forEach { e ->
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(e.note.ifBlank { e.category }, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Ink)
                                        Text("${e.date} · ${e.category}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    Text(fmtRs(e.totalAmount ?: e.amount, false), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(onClick = { vm.moveEntryToCcFromTally(e.id) }, shape = RoundedCornerShape(999.dp), color = TijoriColors.SegActive) {
                                        Text("Move to CC", fontSize = 11.5.sp, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                    }
                                    Surface(onClick = { vm.deleteEntryFromTally(e.id) }, shape = RoundedCornerShape(999.dp), color = TijoriColors.DueSoft) {
                                        Text("Delete", fontSize = 11.5.sp, color = TijoriColors.Due, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ── LIVE SMS RADAR ──
            val hasSmsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
            var smsLiveEnabled by remember { mutableStateOf(vm.repo.isSmsRadarEnabled()) }
            var ownPhoneTxt by remember { mutableStateOf(vm.repo.getOwnPhoneNumbersRaw()) }

            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Quiet SMS Watch (OTPs blocked)", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            Text("Silent all day · 8:30 PM lock-screen buttons only if you forgot to log", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        Switch(checked = smsLiveEnabled, onCheckedChange = { smsLiveEnabled = it; vm.setSmsRadarEnabled(it) })
                    }

                    if (!hasSmsPerm) {
                        Surface(shape = RoundedCornerShape(12.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Sideloaded APK SMS Setup (One UI):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Committed)
                                Text("1. Tap Open App Info → tap ⋮ (top right) → Allow restricted settings.\n2. Return here and tap Grant SMS.", fontSize = 11.5.sp, color = TijoriColors.TextDim, lineHeight = 16.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                            } catch (ignored: Exception) {}
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Open App Info", fontSize = 12.sp, color = TijoriColors.Ink) }
                                    Button(
                                        onClick = onRequestSmsPermission,
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Grant SMS", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                                }
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.runDailySmsAuditNow() },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                modifier = Modifier.weight(1.2f)
                            ) { Text("Auto Scan + AI Check", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            OutlinedButton(onClick = { vm.scanSmsInbox(30) }, shape = RoundedCornerShape(999.dp), modifier = Modifier.weight(0.8f)) {
                                Text("Scan 30d", fontSize = 12.sp, color = TijoriColors.Ink)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = ownPhoneTxt,
                            onValueChange = { ownPhoneTxt = it },
                            label = { Text("Your mobile no. (for own eSewa loads)", fontSize = 11.sp) },
                            placeholder = { Text("e.g. 9848032374", color = TijoriColors.TextDim, fontSize = 12.5.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { vm.saveOwnPhoneNumbers(ownPhoneTxt) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.SegActive, contentColor = TijoriColors.Ink),
                            modifier = Modifier.height(52.dp)
                        ) { Text("Save", fontSize = 12.5.sp) }
                    }

                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            } catch (ignored: Exception) {}
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp), tint = TijoriColors.Free)
                        Spacer(Modifier.width(6.dp))
                        Text("Enable eSewa / Khalti / Bank Notification Capture", fontSize = 11.5.sp, color = TijoriColors.Ink)
                    }
                }
            }

            if (smsAiProposals.isNotEmpty()) {
                Text("AI SMS Audit Findings (${smsAiProposals.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                smsAiProposals.forEachIndexed { idx, p ->
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(p.kind.replace("_", " "), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                                Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                if (p.detail.isNotBlank()) Text(p.detail, fontSize = 12.sp, color = TijoriColors.TextDim)
                            }
                            IconButton(onClick = { vm.dismissSmsAiProposal(idx) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            val unmatched = smsAlerts.filter { it.status == "UNMATCHED" }
            if (unmatched.isEmpty()) {
                Text("No unmatched bank or credit card SMS alerts.", fontSize = 13.sp, color = TijoriColors.TextDim)
            } else {
                Text("Unmatched SMS alerts (${unmatched.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Committed)
                unmatched.forEach { a ->
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(a.merchant, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                    Text("${a.sender} · ${a.account} · ${a.date}${if (a.timeLabel.isNotBlank()) " ${a.timeLabel}" else ""}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                }
                                Text(
                                    "${if (a.direction == "CREDIT") "+" else "−"}${fmtRs(a.amount, false)}",
                                    style = TabularNumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                                    color = if (a.account == "Credit Card") TijoriColors.Committed else TijoriColors.Ink
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { vm.logSmsAlert(a.id) },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) { Text("+ Log to ${a.account}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                                OutlinedButton(
                                    onClick = { aliasingTarget = a.merchant to a.recipientPhone },
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("Save alias", fontSize = 11.5.sp, color = TijoriColors.Ink) }
                                TextButton(onClick = { vm.ignoreSmsAlert(a.id) }) {
                                    Text("Ignore", fontSize = 12.sp, color = TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(76.dp))
    }

    // Merchant / Phone Auto-Learning Alias Dialog
    aliasingTarget?.let { (rawDesc, phone) ->
        var cleanName by remember(rawDesc) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { aliasingTarget = null },
            containerColor = TijoriColors.SurfaceV2,
            title = { Text("Save Merchant / Phone Alias", color = TijoriColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Raw: ${if (phone.isNotBlank()) phone else rawDesc.take(40)}", fontSize = 12.sp, color = TijoriColors.TextDim)
                    OutlinedTextField(
                        value = cleanName,
                        onValueChange = { cleanName = it },
                        placeholder = { Text("e.g. Samikshya Khaja Ghar, Dinesh", color = TijoriColors.TextDim) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (cleanName.isNotBlank()) vm.learnMerchantAlias(rawDesc, cleanName.trim(), phone)
                    aliasingTarget = null
                }) { Text("Save", color = TijoriColors.Free, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { aliasingTarget = null }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}
