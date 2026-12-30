@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.tijori.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import com.tijori.app.data.AiDetectiveProposal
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
    val uploaded by vm.uploadedStatements.collectAsState()
    val session by vm.tallySession.collectAsState()
    val windowMode by vm.tallyWindowMode.collectAsState()
    val windowStart by vm.tallyWindowStart.collectAsState()
    val windowEnd by vm.tallyWindowEnd.collectAsState()
    val partialMode by vm.tallyPartialMode.collectAsState()
    val autoDelete by vm.autoDeleteStatements.collectAsState()
    val isRunningAi by vm.isRunningTallyAi.collectAsState()
    val smsAlerts by vm.smsAlerts.collectAsState()
    val smsAiProposals by vm.smsAiProposals.collectAsState()
    val savedBatch by vm.savedStatementBatch.collectAsState()
    val hidden by vm.privacyHidden.collectAsState()

    var subTab by remember { mutableStateOf(0) } // 0 = Monthly & CC Statements, 1 = SMS Radar
    var aliasingTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showTallySettings by remember { mutableStateOf(false) }
    var showMatchedExpanded by remember { mutableStateOf(false) }
    var hideMicroNoise by remember { mutableStateOf(true) } // Hides < Rs. 20 rows in Needs Your Eyes
    var showCustomDates by remember { mutableStateOf(false) }

    if (showCustomDates) {
        var sTxt by remember(windowStart) { mutableStateOf(windowStart) }
        var eTxt by remember(windowEnd) { mutableStateOf(windowEnd) }
        AlertDialog(
            onDismissRequest = { showCustomDates = false },
            containerColor = TijoriColors.SurfaceV2,
            title = { Text("Custom Tally Window", color = TijoriColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sTxt, onValueChange = { sTxt = it.trim() }, label = { Text("Start (YYYY-MM-DD)") }, singleLine = true)
                    OutlinedTextField(value = eTxt, onValueChange = { eTxt = it.trim() }, label = { Text("End (YYYY-MM-DD)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setTallyCustomWindow(sTxt, eTxt)
                    showCustomDates = false
                }) { Text("Apply", color = TijoriColors.Free, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDates = false }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }

    if (showTallySettings) {
        val hasSmsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        var smsLiveEnabled by remember { mutableStateOf(vm.repo.isSmsRadarEnabled()) }
        var ownPhoneTxt by remember { mutableStateOf(vm.repo.getOwnPhoneNumbersRaw()) }
        ModalBottomSheet(onDismissRequest = { showTallySettings = false }, containerColor = TijoriColors.Surface) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Tally & SMS Settings", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-delete originals after import", fontSize = 13.sp, color = TijoriColors.Ink)
                        Text("Cleans Downloads once confirmed in Tijori", fontSize = 12.sp, color = TijoriColors.TextDim)
                    }
                    Switch(checked = autoDelete, onCheckedChange = { vm.setAutoDeleteStatements(it) })
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Partial-upload safe mode", fontSize = 13.sp, color = TijoriColors.Ink)
                        Text("On by default · skips banks you didn't upload", fontSize = 12.sp, color = TijoriColors.TextDim)
                    }
                    Switch(checked = partialMode, onCheckedChange = { vm.setTallyPartialMode(it) })
                }
                HorizontalDivider(color = TijoriColors.Hairline)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quiet SMS Watch (OTPs blocked)", fontSize = 13.sp, color = TijoriColors.Ink)
                        Text("Silent all day · 8:30 PM check if unlogged", fontSize = 12.sp, color = TijoriColors.TextDim)
                    }
                    Switch(checked = smsLiveEnabled, onCheckedChange = { smsLiveEnabled = it; vm.setSmsRadarEnabled(it) })
                }
                if (!hasSmsPerm) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                } catch (ignored: Exception) {}
                            },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            modifier = Modifier.weight(1f)
                        ) { Text("App Info", fontSize = 12.sp, color = TijoriColors.Ink) }
                        Button(
                            onClick = onRequestSmsPermission,
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                            modifier = Modifier.weight(1f)
                        ) { Text("Grant SMS", fontSize = 12.sp) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = ownPhoneTxt,
                        onValueChange = { ownPhoneTxt = it },
                        label = { Text("Your mobile no.", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.RowRadius),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { vm.saveOwnPhoneNumbers(ownPhoneTxt) },
                        shape = RoundedCornerShape(TijoriDimens.RowRadius),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.SegActive, contentColor = TijoriColors.Ink),
                        modifier = Modifier.height(52.dp)
                    ) { Text("Save", fontSize = 12.5.sp) }
                }
                OutlinedButton(
                    onClick = {
                        try { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (ignored: Exception) {}
                    },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp), tint = TijoriColors.Free)
                    Spacer(Modifier.width(6.dp))
                    Text("Notification Capture (eSewa / Khalti / Bank)", fontSize = 12.sp, color = TijoriColors.Ink)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(TijoriDimens.CardGap)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = { vm.closeTallyScreen() }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TijoriColors.Ink)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Monthly Tally", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Ink)
                Text("Once a month · PDFs, wallets & SMS", fontSize = 12.sp, color = TijoriColors.TextDim)
            }
            IconButton(onClick = { showTallySettings = true }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Settings, contentDescription = "Tally settings", tint = TijoriColors.TextDim)
            }
        }

        // Sub-tab switcher
        Surface(shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(3.dp)) {
                val unmatchedSmsCnt = smsAlerts.count { it.status == "UNMATCHED" }
                listOf(0 to "Statements", 1 to "SMS Radar${if (unmatchedSmsCnt > 0) " ($unmatchedSmsCnt)" else ""}").forEach { (idx, lbl) ->
                    val active = subTab == idx
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(TijoriDimens.FullPill))
                            .background(if (active) TijoriColors.SegActive else TijoriColors.Surface)
                            .clickable { subTab = idx }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, fontSize = 12.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) TijoriColors.Ink else TijoriColors.TextDim)
                    }
                }
            }
        }

        if (subTab == 0) {
            // Upload card + Window selector pills
            Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Drop Bank PDFs, Excels or Nabil CC", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                            Text("1st of month 9 AM · NMB, Laxmi, Sanima, eSewa, Khalti", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        if (uploaded.isNotEmpty()) {
                            TextButton(onClick = { vm.clearUploadedStatements() }) { Text("Clear", fontSize = 12.sp, color = TijoriColors.TextDim) }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("LAST_MONTH" to "Last Month", "THIS_MONTH" to "This Month", "CUSTOM" to "Custom").forEach { (mode, lbl) ->
                            val active = windowMode == mode
                            Surface(
                                onClick = {
                                    if (mode == "CUSTOM") showCustomDates = true
                                    else vm.setTallyWindowMode(mode)
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                color = if (active) TijoriColors.SegActive else TijoriColors.SurfaceAlt,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                    Text(lbl, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) TijoriColors.Ink else TijoriColors.TextDim, maxLines = 1)
                                }
                            }
                        }
                    }
                    Text("$windowStart → $windowEnd", fontSize = 11.5.sp, color = TijoriColors.TextDim)

                    Button(
                        onClick = onPickStatementsClick,
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (uploaded.isEmpty()) "Select PDF / XLSX / CC Image" else "+ Add More Files (${uploaded.size})", fontWeight = FontWeight.SemiBold)
                    }

                    savedBatch?.let { b ->
                        val statusTxt = when (b.aiStatus) {
                            "DONE" -> "Checked by ${b.aiModelUsed.ifBlank { "AI" }} ✓"
                            "PENDING_AI" -> "Saved locally · queued for AI check"
                            else -> "Saved locally"
                        }
                        Text(statusTxt, style = MaterialTheme.typography.bodySmall, color = if (b.aiStatus == "DONE") TijoriColors.Free else TijoriColors.Committed)
                    }
                }
            }

            session?.let { s ->
                val unmatchedRowIds = (s.missingInTijori + s.unloggedBankFees + s.interestAndTdsRows).map { it.id }.toSet()
                val shownAiIndices = HashSet<Int>()

                fun aiForRow(rowId: String): Pair<Int, AiDetectiveProposal>? {
                    val idx = s.aiProposals.indexOfFirst { it.statementRowId == rowId }
                    return if (idx >= 0) { shownAiIndices.add(idx); idx to s.aiProposals[idx] } else null
                }

                fun aiForEntry(entryId: String): Pair<Int, AiDetectiveProposal>? {
                    val idx = s.aiProposals.indexOfFirst { it.entryId == entryId && it.statementRowId !in unmatchedRowIds }
                    return if (idx >= 0) { shownAiIndices.add(idx); idx to s.aiProposals[idx] } else null
                }

                // Balance summary card
                Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${s.sourceNames.joinToString(" · ")}  ·  ${s.windowStart} → ${s.windowEnd}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TijoriColors.TextDim
                        )
                        s.closingBalanceGap?.let { gap ->
                            val isBalanced = abs(gap) < 1.0
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (isBalanced) "Balanced" else "Unexplained", style = MaterialTheme.typography.headlineSmall, color = if (isBalanced) TijoriColors.Free else TijoriColors.Committed)
                                if (isBalanced) Text("Rs 0 ✓", style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Title, fontWeight = FontWeight.Bold), color = TijoriColors.Free)
                                else QuickPeekAmount(amount = abs(gap), masked = hidden, style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Title, fontWeight = FontWeight.Bold), color = TijoriColors.Committed)
                            }
                            if (s.balanceAsOfDate.isNotBlank()) {
                                Text("As of ${s.balanceAsOfDate} · Bank ${fmtRs(s.combinedClosingBalance ?: 0.0, masked = hidden)} vs Tijori ${fmtRs(s.tijoriBankBalance, masked = hidden)}", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                            }
                        }
                        if (s.closingBalanceDivergenceWarning.isNotBlank()) Text(s.closingBalanceDivergenceWarning, style = MaterialTheme.typography.bodySmall, color = TijoriColors.Committed)
                        s.watermarkChecks.filter { it.status == "GAP_DETECTED" }.forEach { wm ->
                            Text("${wm.sourceName}: ${wm.detail}", style = MaterialTheme.typography.bodySmall, color = TijoriColors.Committed)
                        }
                        if (s.firstDriftDetail.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Flag, contentDescription = null, tint = TijoriColors.Committed, modifier = Modifier.size(15.dp))
                                Text(s.firstDriftDetail, style = MaterialTheme.typography.bodySmall, color = TijoriColors.Text)
                            }
                        }
                    }
                }

                // ── TIER 1: NEEDS YOUR EYES ──
                val allMissing = s.missingInTijori
                val microHiddenCount = allMissing.count { it.amount < 20.0 }
                val visibleMissing = if (hideMicroNoise) allMissing.filter { it.amount >= 20.0 } else allMissing
                val tier1Count = visibleMissing.size + s.amountMismatches.size + s.missingOnStatement.size

                Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Needs your eyes ($tier1Count)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (tier1Count > 0) TijoriColors.Committed else TijoriColors.Free)
                            if (microHiddenCount > 0) {
                                Surface(
                                    onClick = { hideMicroNoise = !hideMicroNoise },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (hideMicroNoise) TijoriColors.SurfaceAlt else TijoriColors.WarnSoft
                                ) {
                                    Text(
                                        text = if (hideMicroNoise) "+ $microHiddenCount < Rs.20" else "Hide < Rs.20",
                                        fontSize = 11.sp,
                                        color = TijoriColors.TextDim,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (tier1Count == 0) {
                            Text("Nothing urgent here — looks clean ✓", fontSize = 13.sp, color = TijoriColors.Free)
                        } else {
                            visibleMissing.forEach { row ->
                                val aiPair = aiForRow(row.id)
                                val timePart = if (row.timeLabel.isNotBlank()) " · ${row.timeLabel}" else ""
                                TallyExceptionRow(
                                    title = row.description,
                                    amountLabel = "${if (row.direction == "CREDIT") "+" else "−"}${fmtRs(row.amount, false)}",
                                    dateMeta = "${row.sourceName} · ${row.date}$timePart",
                                    aiNote = aiPair?.second?.let { it.title + if (it.detail.isNotBlank()) " — ${it.detail}" else "" },
                                    actionLabel = "Add",
                                    onAction = { vm.logTallyStatementRow(row) },
                                    onIgnore = { vm.ignoreTallyStatementRow(row) },
                                    onRenameAlias = { aliasingTarget = row.description to row.counterpartyPhone }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                            s.amountMismatches.forEach { mm ->
                                val aiPair = aiForEntry(mm.entry.id)
                                TallyExceptionRow(
                                    title = mm.entry.note.ifBlank { mm.statementRow.description },
                                    amountLabel = fmtRs(mm.statementRow.amount, false),
                                    dateMeta = "${mm.statementRow.date} · Tijori ${fmtRs(mm.entry.totalAmount ?: mm.entry.amount, false)} (${mm.hint})",
                                    aiNote = aiPair?.second?.detail,
                                    actionLabel = "Adjust",
                                    onAction = { vm.adjustEntryFromTally(mm.entry.id, mm.statementRow.amount) },
                                    onIgnore = { vm.ignoreTallyStatementRow(mm.statementRow) }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                            s.missingOnStatement.forEach { e ->
                                val aiPair = aiForEntry(e.id)
                                TallyExceptionRow(
                                    title = e.note.ifBlank { e.category },
                                    amountLabel = fmtRs(e.totalAmount ?: e.amount, false),
                                    dateMeta = "${e.date} · In Tijori only · Hold to delete",
                                    aiNote = aiPair?.second?.let { it.title + if (it.detail.isNotBlank()) " — ${it.detail}" else "" },
                                    actionLabel = "Move CC",
                                    onAction = { vm.moveEntryToCcFromTally(e.id) },
                                    onLongPress = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.deleteEntryFromTally(e.id)
                                    }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                        }

                        val remainingAi = s.aiProposals.mapIndexedNotNull { idx, p -> if (idx !in shownAiIndices) idx to p else null }
                        remainingAi.forEach { (idx, p) ->
                            val cta = when (p.kind) {
                                "MISSING_IN_TIJORI" -> "Add"
                                "LINK_PAIR" -> "Apply"
                                "WRONG_ACCOUNT" -> "Move CC"
                                else -> ""
                            }
                            TallyExceptionRow(
                                title = p.title,
                                amountLabel = p.suggestedAmount?.let { fmtRs(it, false) }.orEmpty(),
                                dateMeta = p.kind.replace("_", " "),
                                aiNote = p.detail.takeIf { it.isNotBlank() },
                                actionLabel = cta.ifBlank { "Dismiss" },
                                onAction = {
                                    if (cta.isNotBlank()) vm.applyStatementAiProposal(p, idx)
                                    else vm.dismissStatementAiProposal(idx)
                                },
                                onIgnore = if (cta.isNotBlank()) ({ vm.dismissStatementAiProposal(idx) }) else null
                            )
                            HorizontalDivider(color = TijoriColors.Hairline)
                        }
                    }
                }

                // ── TIER 2: 1-TAP QUICK ACCEPT ──
                val sameDaySubsets = s.subsetSuggestions.filter { it.isSameDayExact }
                val hasTier2 = s.interestAndTdsRows.isNotEmpty() || s.unloggedBankFees.isNotEmpty() || s.subsetSuggestions.isNotEmpty()
                if (hasTier2) {
                    Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("1-tap quick accept", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                Surface(
                                    onClick = { vm.acceptAllQuickAccept() },
                                    shape = RoundedCornerShape(999.dp),
                                    color = TijoriColors.AccentSoft
                                ) {
                                    Text("Accept All", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
                                }
                            }
                            if (s.interestAndTdsRows.isNotEmpty()) {
                                val netIntTds = s.interestAndTdsRows.sumOf { it.credit - it.debit }
                                TallyExceptionRow(
                                    title = "${s.interestAndTdsRows.size} interest / TDS rows",
                                    amountLabel = "${if (netIntTds >= 0) "+" else "−"}${fmtRs(abs(netIntTds), false)}",
                                    dateMeta = s.interestAndTdsRows.take(2).joinToString(" · ") { it.sourceName },
                                    aiNote = null,
                                    actionLabel = "Log All",
                                    onAction = { vm.logAllInterestAndTds() },
                                    onIgnore = { vm.ignoreAllInterestAndTds() }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                            if (s.unloggedBankFees.isNotEmpty()) {
                                val feeTotal = s.unloggedBankFees.sumOf { it.amount }
                                TallyExceptionRow(
                                    title = if (s.unloggedBankFees.size == 1) "Bank fee" else "${s.unloggedBankFees.size} bank fees",
                                    amountLabel = "−${fmtRs(feeTotal, false)}",
                                    dateMeta = s.unloggedBankFees.take(2).joinToString(" · ") { "${it.date} ${it.sourceName}" },
                                    aiNote = null,
                                    actionLabel = "Log Fees",
                                    onAction = { vm.logAllBankFees() },
                                    onIgnore = { s.unloggedBankFees.forEach { vm.ignoreTallyStatementRow(it) } }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                            if (sameDaySubsets.size > 1) {
                                TextButton(onClick = { vm.autoLinkAllSubsets() }, contentPadding = PaddingValues(0.dp)) {
                                    Text("Auto-Link All (${sameDaySubsets.size} same-day sums)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                                }
                            }
                            s.subsetSuggestions.forEach { sug ->
                                val noteSummary = sug.entries.joinToString(" + ") { "${it.note.take(14).ifBlank { it.category }} (${fmtRs(it.totalAmount ?: it.amount, false)})" }
                                TallyExceptionRow(
                                    title = sug.statementRow.description,
                                    amountLabel = "${if (sug.statementRow.direction == "CREDIT") "+" else "−"}${fmtRs(sug.statementRow.amount, false)}",
                                    dateMeta = "${sug.statementRow.date}${if (sug.isSameDayExact) " · Same-day" else ""} · $noteSummary",
                                    aiNote = aiForRow(sug.statementRow.id)?.second?.detail,
                                    actionLabel = "Link ${sug.entries.size}",
                                    onAction = { vm.confirmTallySubsetSuggestion(sug.statementRow, sug.entries.map { it.id }) },
                                    onIgnore = { vm.ignoreTallyStatementRow(sug.statementRow) }
                                )
                                HorizontalDivider(color = TijoriColors.Hairline)
                            }
                        }
                    }
                }

                // ── TIER 3: AUTO-RECONCILED (COLLAPSED BY DEFAULT) ──
                Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val extraSummary = buildList {
                            if (s.selfTransfersCancelled.isNotEmpty()) add("${s.selfTransfersCancelled.size} internal")
                            if (s.refundCashbackPaired.isNotEmpty()) add("${s.refundCashbackPaired.size} refund/CB")
                            if (s.ignoredCount > 0) add("${s.ignoredCount} ignored")
                        }.joinToString(" · ")
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(TijoriDimens.RowRadius))
                                .clickable { showMatchedExpanded = !showMatchedExpanded }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "✓ Auto-reconciled: ${s.matched.size}" + if (extraSummary.isNotBlank()) " · $extraSummary" else "",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = TijoriColors.Free
                            )
                            Icon(if (showMatchedExpanded) Icons.Rounded.ExpandLess else Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = TijoriColors.TextDim)
                        }
                        AnimatedVisibility(visible = showMatchedExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                s.matched.forEach { mp ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${mp.statementRow.description.take(28)} · ${mp.matchReason}", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(fmtRs(mp.statementRow.amount, false), style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Meta), color = TijoriColors.TextDim)
                                    }
                                }
                                s.selfTransfersCancelled.forEach { st ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(st.reason, style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(fmtRs(st.outRow.amount, false), style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Meta), color = TijoriColors.TextDim)
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val cleanZero = vm.finishMonthlyTally()
                                if (cleanZero) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) { Text("Finish month", fontWeight = FontWeight.SemiBold) }

                        if (s.missingInTijori.isNotEmpty() || s.missingOnStatement.isNotEmpty()) {
                            TextButton(onClick = { vm.runAiTallyDetective() }, enabled = !isRunningAi, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text(if (isRunningAi) "Checking…" else "Ask AI to double-check", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                            }
                        }
                    }
                }

                // Monthly Nabil Credit Card Reconciliation Card
                s.ccSummary?.let { cc ->
                    Surface(shape = RoundedCornerShape(TijoriDimens.CardRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Nabil Credit Card", style = MaterialTheme.typography.titleMedium, color = TijoriColors.Committed)
                                if (cc.dueDate.isNotBlank()) Text("Due ${cc.dueDate}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = TijoriColors.Due)
                            }
                            Text("Statement ${fmtRs(cc.totalOutstanding)} · Min ${fmtRs(cc.minimumPayment)} · Tijori CC ${fmtRs(cc.tijoriCcDue)}", style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Meta), color = TijoriColors.Ink)
                            if (cc.interestCharges > 0.0 || cc.feesCharges > 0.0) {
                                Text("Interest ${fmtRs(cc.interestCharges)} · Fees ${fmtRs(cc.feesCharges)}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = TijoriColors.Due)
                            }
                            Text("✓ ${cc.matchedCount} matched · ${cc.missingCardSwipes.size} swipes · ${cc.missingPayments.size} credits", style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim)
                            cc.missingCardSwipes.forEach { row ->
                                HorizontalDivider(color = TijoriColors.Hairline)
                                TallyExceptionRow(title = row.description, amountLabel = fmtRs(row.amount, false), dateMeta = row.date, aiNote = null, actionLabel = "Add", onAction = { vm.logCcStatementSwipe(row) }, onIgnore = { vm.ignoreTallyStatementRow(row) })
                            }
                            cc.missingPayments.forEach { row ->
                                HorizontalDivider(color = TijoriColors.Hairline)
                                val isRefund = row.isCashbackOrRefund
                                TallyExceptionRow(title = if (isRefund) row.description.ifBlank { "Card Refund" } else "Payment Credit", amountLabel = "+${fmtRs(row.amount, false)}", dateMeta = if (isRefund) "${row.date} · Refund (lowers CC due)" else row.date, aiNote = null, actionLabel = if (isRefund) "Add Refund" else "Add Pay", onAction = { vm.logCcStatementSwipe(row) }, onIgnore = { vm.ignoreTallyStatementRow(row) })
                            }
                        }
                    }
                }
            }
        } else {
            // SMS Radar tab
            val hasSmsPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
            if (!hasSmsPerm) {
                Surface(onClick = { showTallySettings = true }, shape = RoundedCornerShape(TijoriDimens.RowRadius), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SMS permission needed — tap to set up", fontSize = 13.sp, color = TijoriColors.Committed, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.Settings, contentDescription = "Open settings", tint = TijoriColors.Committed, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { vm.runDailySmsAuditNow() },
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                        modifier = Modifier.weight(1.2f).height(46.dp)
                    ) { Text("Auto Scan + Check", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = { vm.scanSmsInbox(30) },
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        modifier = Modifier.weight(0.8f).height(46.dp)
                    ) { Text("Scan 30d", fontSize = 12.5.sp, color = TijoriColors.Ink) }
                }
            }
            if (smsAiProposals.isNotEmpty()) {
                Text("SMS Check Notes (${smsAiProposals.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Free)
                smsAiProposals.forEachIndexed { idx, p ->
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.SurfaceV2, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(p.kind.replace("_", " "), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Free)
                                Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Ink)
                                if (p.detail.isNotBlank()) Text(p.detail, fontSize = 12.sp, color = TijoriColors.TextDim)
                            }
                            IconButton(onClick = { vm.dismissSmsAiProposal(idx) }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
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
                                Text("${if (a.direction == "CREDIT") "+" else "−"}${fmtRs(a.amount, false)}", style = TabularNumStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = if (a.account == "Credit Card") TijoriColors.Committed else TijoriColors.Ink)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.logSmsAlert(a.id) }, shape = RoundedCornerShape(999.dp), colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                                    Text("+ Log to ${a.account}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(onClick = { aliasingTarget = a.merchant to a.recipientPhone }, shape = RoundedCornerShape(999.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                    Text("Save alias", fontSize = 11.5.sp, color = TijoriColors.Ink)
                                }
                                TextButton(onClick = { vm.ignoreSmsAlert(a.id) }) { Text("Ignore", fontSize = 12.sp, color = TijoriColors.TextDim) }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(TijoriDimens.BottomNavClearance))
    }

    aliasingTarget?.let { (rawDesc, phone) ->
        var cleanName by remember(rawDesc) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { aliasingTarget = null },
            containerColor = TijoriColors.SurfaceV2,
            title = { Text("Save Merchant / Phone Alias", color = TijoriColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Raw: ${if (phone.isNotBlank()) phone else rawDesc.take(40)}", fontSize = 12.sp, color = TijoriColors.TextDim)
                    OutlinedTextField(value = cleanName, onValueChange = { cleanName = it }, placeholder = { Text("e.g. Samikshya Khaja Ghar, Dinesh", color = TijoriColors.TextDim) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (cleanName.isNotBlank()) vm.learnMerchantAlias(rawDesc, cleanName.trim(), phone)
                    aliasingTarget = null
                }) { Text("Save", color = TijoriColors.Free, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { aliasingTarget = null }) { Text("Cancel", color = TijoriColors.TextDim) } }
        )
    }
}

@Composable
private fun TallyExceptionRow(
    title: String,
    amountLabel: String,
    dateMeta: String,
    aiNote: String?,
    actionLabel: String,
    onAction: () -> Unit,
    onIgnore: (() -> Unit)? = null,
    onRenameAlias: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onLongPress != null) Modifier.combinedClickable(onClick = {}, onLongClick = onLongPress) else Modifier)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TijoriColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 10.dp))
            if (amountLabel.isNotBlank()) {
                Text(amountLabel, style = TabularNumStyle.copy(fontSize = TijoriTypeScale.Body, fontWeight = FontWeight.SemiBold), color = if (amountLabel.startsWith("+")) TijoriColors.Free else TijoriColors.Ink)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dateMeta, style = MaterialTheme.typography.bodySmall, color = TijoriColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onRenameAlias != null) {
                    Text("Name", style = MaterialTheme.typography.labelMedium, color = TijoriColors.TextDim, modifier = Modifier.clickable { onRenameAlias() }.padding(horizontal = 4.dp, vertical = 4.dp))
                }
                Surface(onClick = onAction, shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.AccentSoft) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
                if (onIgnore != null) {
                    Text("Ignore", style = MaterialTheme.typography.labelMedium, color = TijoriColors.TextDim, modifier = Modifier.clickable { onIgnore() }.padding(horizontal = 4.dp, vertical = 4.dp))
                }
            }
        }
        if (!aiNote.isNullOrBlank()) {
            Text("Note: $aiNote", style = MaterialTheme.typography.bodySmall, color = TijoriColors.Free, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
