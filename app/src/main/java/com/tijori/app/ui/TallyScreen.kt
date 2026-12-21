@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tijori.app.data.fmtRs
import kotlin.math.abs

@Composable
fun TallyScreen(
    vm: TijoriViewModel,
    onPickStatementsClick: () -> Unit,
    onRequestSmsPermission: () -> Unit
) {
    val context = LocalContext.current
    val uploaded by vm.uploadedStatements.collectAsState()
    val session by vm.tallySession.collectAsState()
    val tallyDays by vm.tallyDays.collectAsState()
    val partialMode by vm.tallyPartialMode.collectAsState()
    val isRunningAi by vm.isRunningTallyAi.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val smsAiProposals by vm.smsAiProposals.collectAsState()
    val savedBatch by vm.savedStatementBatch.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()

    var subTab by remember { mutableStateOf(0) } // 0 = Weekly Statement, 1 = SMS Radar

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
            IconButton(onClick = { vm.closeTallyScreen() }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TijoriColors.Ink)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Tally & SMS Radar", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                Text("Reconcile NMB, Laxmi Sunrise, eSewa, Khalti & Nabil CC", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
        }

        // Sub-tab switcher
        Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(3.dp)) {
                val unmatchedSmsCnt = smsAlerts.count { it.status == "UNMATCHED" }
                listOf(0 to "Weekly Statement", 1 to "SMS Radar${if (unmatchedSmsCnt > 0) " ($unmatchedSmsCnt)" else ""}").forEach { (idx, lbl) ->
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

        if (subTab == 0) {
            // ── WEEKLY MULTI-FILE STATEMENT TALLY ──
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Drop Bank PDFs & Wallet Excels", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            Text("Saturday 7:30 PM reminder · Saved locally so Helium / Hydrogen / Nemotron audits overnight for Sunday review", fontSize = 11.5.sp, color = TijoriColors.TextDim)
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
                        Text(if (uploaded.isEmpty()) "Select PDF / XLSX Statements" else "+ Add More Statements (${uploaded.size} loaded)", fontWeight = FontWeight.SemiBold)
                    }

                    // Period Window Chips (7d | 14d | 30d)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "Last 7 days", 14 to "14 days", 30 to "30 days").forEach { (d, lbl) ->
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Partial-upload safe mode", fontSize = 13.sp, color = TijoriColors.Ink)
                            Text("Skip flagging Tijori entries from banks you didn't upload", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        Switch(checked = partialMode, onCheckedChange = { vm.setTallyPartialMode(it) })
                    }

                    savedBatch?.let { b ->
                        val statusTxt = when (b.aiStatus) {
                            "DONE" -> "Saved locally · Audited by ${b.aiModelUsed.ifBlank { "Heavy AI" }} ✓"
                            "PENDING_AI" -> "Saved locally · Queued for off-peak Helium / Hydrogen / Nemotron audit"
                            else -> "Saved locally"
                        }
                        val statusCol = if (b.aiStatus == "DONE") TijoriColors.Free else TijoriColors.Committed
                        Text(statusTxt, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = statusCol)
                    }
                    if (uploaded.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            uploaded.forEach { st ->
                                val balStr = st.closingBalance?.let { " · Bal ${fmtRs(it, hidden)}" } ?: ""
                                Text("• ${st.sourceName} (${st.rows.size} rows$balStr)", fontSize = 12.sp, color = TijoriColors.Free)
                            }
                        }
                    }
                }
            }

            session?.let { s ->
                // Pooled Closing Balance + Summary Card
                Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Matched ${s.matched.size}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                            Text("Internal cancelled ${s.selfTransfersCancelled.size}", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                            val reviewCnt = s.missingInTijori.size + s.amountMismatches.size + s.missingOnStatement.size
                            Text("Review $reviewCnt", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (reviewCnt == 0) TijoriColors.Free else TijoriColors.Committed)
                        }

                        if (s.combinedClosingBalance != null) {
                            HorizontalDivider(color = TijoriColors.Hairline)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Combined statements", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                Text(fmtRs(s.combinedClosingBalance, hidden), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Tijori Bank balance", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                Text(fmtRs(s.tijoriBankBalance, hidden), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                            }
                            s.closingBalanceGap?.let { gap ->
                                val gapColor = if (abs(gap) < 1.0) TijoriColors.Free else TijoriColors.Committed
                                Text(
                                    text = if (abs(gap) < 1.0) "Pooled Bank balanced ✓" else "Pooled gap: ${fmtRs(gap, hidden)}",
                                    style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                    color = gapColor
                                )
                            }
                        }

                        if (s.missingInTijori.isNotEmpty() || s.missingOnStatement.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { vm.runAiTallyDetective() },
                                enabled = !isRunningAi,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                if (isRunningAi) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = TijoriColors.Free)
                                else Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.Free, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isRunningAi) "Helium / Hydrogen auditing…" else "Run Heavy AI Audit Now", fontSize = 12.5.sp, color = TijoriColors.Ink)
                            }
                        }
                    }
                }

                // AI Detective Proposals
                if (s.aiProposals.isNotEmpty()) {
                    Text("AI Detective Clues (${s.aiProposals.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                    s.aiProposals.forEach { p ->
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(p.kind.replace("_", " "), fontSize = 10.5.sp, color = TijoriColors.Free, fontWeight = FontWeight.Bold)
                                Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                if (p.detail.isNotBlank()) Text(p.detail, fontSize = 12.5.sp, color = TijoriColors.TextDim)
                            }
                        }
                    }
                }

                // Bucket 1: On Statement, Missing in Tijori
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
                                        "${if (row.direction == "CREDIT") "+" else "−"}${fmtRs(row.amount, hidden)}",
                                        style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                        color = if (row.direction == "CREDIT") TijoriColors.Free else TijoriColors.Ink
                                    )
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

                // Bucket 2: Amount Mismatches (e.g. Rs 10-25 fee/rounding difference)
                if (s.amountMismatches.isNotEmpty()) {
                    Text("Amount mismatches (${s.amountMismatches.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Owed)
                    s.amountMismatches.forEach { mm ->
                        Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(mm.entry.note.ifBlank { mm.statementRow.description }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                Text(
                                    "Tijori ${fmtRs(mm.entry.totalAmount ?: mm.entry.amount, hidden)} vs ${mm.statementRow.sourceName} ${fmtRs(mm.statementRow.amount, hidden)} · ${mm.hint}",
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
                                    Text(fmtRs(e.totalAmount ?: e.amount, hidden), style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Ink)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        onClick = { vm.moveEntryToCcFromTally(e.id) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.SegActive
                                    ) {
                                        Text("Move to CC", fontSize = 11.5.sp, color = TijoriColors.Ink, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                    }
                                    Surface(
                                        onClick = { vm.deleteEntryFromTally(e.id) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.DueSoft
                                    ) {
                                        Text("Delete", fontSize = 11.5.sp, color = TijoriColors.Due, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ── LIVE SMS RADAR (NABIL_ALERT CC + NMB_ALERT QR/eSewa) ──
            val hasSmsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
            var smsLiveEnabled by remember { mutableStateOf(vm.repo.isSmsRadarEnabled()) }
            var ownPhoneTxt by remember { mutableStateOf(vm.repo.getOwnPhoneNumbersRaw()) }

            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Live SMS Watch (OTPs blocked)", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            Text("Captures Nabil Credit Card, NMB QR & eSewa alerts locally", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        Switch(
                            checked = smsLiveEnabled,
                            onCheckedChange = {
                                smsLiveEnabled = it
                                vm.setSmsRadarEnabled(it)
                            }
                        )
                    }

                    if (!hasSmsPerm) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = TijoriColors.Bg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Sideloaded APK SMS Setup (One UI):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Committed)
                                Text("1. Tap Open App Info → tap ⋮ (top right) → Allow restricted settings.\n2. Come back here and tap Grant SMS.", fontSize = 11.5.sp, color = TijoriColors.TextDim, lineHeight = 16.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                                context.startActivity(i)
                                            } catch (ignored: Exception) {}
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Open App Info", fontSize = 12.sp, color = TijoriColors.Ink)
                                    }
                                    Button(
                                        onClick = onRequestSmsPermission,
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Grant SMS", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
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
                            ) {
                                Text("Auto Scan + AI Check", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { vm.scanSmsInbox(30) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(0.8f)
                            ) {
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
                        ) {
                            Text("Save", fontSize = 12.5.sp)
                        }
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
                                    "${if (a.direction == "CREDIT") "+" else "−"}${fmtRs(a.amount, hidden)}",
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
                                ) {
                                    Text("+ Log to ${a.account}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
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
}
