@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tijori.app.data.CatSource
import com.tijori.app.data.CategoryEngine
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
import com.tijori.app.data.ResortPreviewItem
import com.tijori.app.data.fmtRs
import com.tijori.app.data.todayIso
import java.io.File
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun LedgerScreen(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val isSyncing by vm.isSyncing.collectAsState()
    val hidden = false // Selective Eye masks Bank & Free balances only
    val similarBulkPrompt by vm.similarBulkPrompt.collectAsState()
    val resortPreview by vm.resortPreview.collectAsState()
    val canUndoResort by vm.canUndoResort.collectAsState()
    val context = LocalContext.current

    var monthCursor by remember { mutableStateOf(YearMonth.now()) }
    var allTime by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var accountFilter by remember { mutableStateOf("All") }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    var correctingEntry by remember { mutableStateOf<Entry?>(null) }

    val ymStr = monthCursor.toString()
    val monthFmt = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }

    val filtered = remember(entries, ymStr, allTime, search, accountFilter) {
        entries.filter { e ->
            val okMonth = allTime || search.isNotBlank() || e.date.startsWith(ymStr)
            val okAcc = accountFilter == "All" || e.account == accountFilter
            val okQuery = search.isBlank() ||
                "${e.note} ${e.category} ${e.subcategory} ${e.person} ${e.account} ${e.amount} ${e.date}"
                    .contains(search.trim(), ignoreCase = true)
            okMonth && okAcc && okQuery
        }
    }

    val spend = remember(filtered) { FinanceEngine.sumExpenseLike(filtered) }
    val income = remember(filtered) {
        filtered.filter { it.type == "income" || it.type == "collect" }.sumOf { it.amount }
    }

    fun shareExport(filename: String, content: String, mime: String) {
        try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, filename)
            file.writeText(content)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Export Tijori backup"))
        } catch (e: Exception) {
            vm.showMessage("Export failed: ${e.message}")
        }
    }

    PullToRefreshBox(
        isRefreshing = isSyncing,
        onRefresh = { vm.syncNow(silent = false) },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = TijoriDimens.ScreenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Ledger",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Text,
                    maxLines = 1,
                    softWrap = false
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canUndoResort) {
                        Surface(
                            onClick = { vm.undoResortHistory() },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.DueSoft
                        ) {
                            Text(
                                text = "Undo sort",
                                fontSize = 11.5.sp,
                                color = TijoriColors.Due,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { vm.openTallyScreen() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Surface
                    ) {
                        Text(
                            text = "Tally",
                            fontSize = 11.5.sp,
                            color = TijoriColors.Committed,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = { vm.openResortHistoryPreview() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Surface
                    ) {
                        Text(
                            text = "Re-sort",
                            fontSize = 11.5.sp,
                            color = TijoriColors.Accent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = { shareExport("tijori-${todayIso()}.csv", vm.repo.exportCsvString(), "text/csv") },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Surface
                    ) {
                        Text(
                            text = "CSV",
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = { shareExport("tijori-backup-${todayIso()}.json", vm.repo.exportJsonString(), "application/json") },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Surface
                    ) {
                        Text(
                            text = "Backup",
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.Surface,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { allTime = false; monthCursor = monthCursor.minusMonths(1) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous", tint = TijoriColors.Text)
                        }
                        Text(
                            text = if (allTime) "All time" else monthCursor.atDay(1).format(monthFmt),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = TijoriColors.Text
                        )
                        IconButton(onClick = { allTime = false; monthCursor = monthCursor.plusMonths(1) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next", tint = TijoriColors.Text)
                        }
                    }
                }
                Surface(
                    onClick = { allTime = !allTime },
                    shape = RoundedCornerShape(999.dp),
                    color = if (allTime) TijoriColors.AccentSoft else TijoriColors.Surface
                ) {
                    Text(
                        text = if (allTime) "Month" else "All",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (allTime) TijoriColors.Accent else TijoriColors.TextDim,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search notes, person, category…", fontSize = 13.5.sp, color = TijoriColors.TextDim) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (search.isNotBlank()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TijoriColors.Surface,
                    unfocusedContainerColor = TijoriColors.Surface,
                    focusedBorderColor = TijoriColors.Accent,
                    unfocusedBorderColor = TijoriColors.Surface,
                    focusedTextColor = TijoriColors.Text,
                    unfocusedTextColor = TijoriColors.Text
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("All", "Bank", "Credit Card").forEach { acc ->
                    val sel = acc == accountFilter
                    Surface(
                        onClick = { accountFilter = acc },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.AccentSoft else TijoriColors.Surface
                    ) {
                        Text(
                            text = acc,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) TijoriColors.Accent else TijoriColors.TextDim,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${filtered.size} entries", fontSize = 12.sp, color = TijoriColors.TextDim)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (income > 0) {
                        Text("+${fmtRs(income, masked = false)}", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = TijoriColors.Accent)
                    }
                    Text("−${fmtRs(spend, masked = false)}", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Text)
                }
            }

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                    Text("No transactions for this filter.", fontSize = 13.5.sp, color = TijoriColors.TextDim)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 86.dp)
                ) {
                    items(filtered, key = { it.id }) { e ->
                        Box(modifier = Modifier.animateItem()) {
                            EntryRowCard(
                                entry = e,
                                hidden = hidden,
                                onEdit = { vm.openQuickLog(edit = e) },
                                onCategoryChipClick = { correctingEntry = e },
                                onQuickConfirmUnsure = { vm.confirmEntryCategory(e.id) },
                                onDelete = { confirmDeleteId = e.id }
                            )
                        }
                    }
                }
            }
        }
    }

    // 1. Category Correction Sheet (tap chip to confirm or pick v2 category)
    correctingEntry?.let { entry ->
        CategoryCorrectionSheet(
            entry = entry,
            onDismiss = { correctingEntry = null },
            onConfirmCurrent = {
                vm.confirmEntryCategory(entry.id)
                correctingEntry = null
            },
            onSelectCategory = { catId ->
                vm.correctEntryCategory(entry.id, catId)
                correctingEntry = null
            }
        )
    }

    // 2. "Apply to N similar past entries?" Dialog
    similarBulkPrompt?.let { (_, ids, label) ->
        AlertDialog(
            onDismissRequest = { vm.dismissSimilarBulkPrompt() },
            containerColor = TijoriColors.Surface,
            title = { Text("Apply to similar entries?", color = TijoriColors.TextBright) },
            text = {
                Text(
                    "Apply \"$label\" to ${ids.size} similar past ${if (ids.size == 1) "entry" else "entries"}? Entries you locked manually won't change.",
                    color = TijoriColors.TextDim,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.applySimilarBulkCorrection() }) {
                    Text("Apply to ${ids.size}", color = TijoriColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissSimilarBulkPrompt() }) {
                    Text("Just this one", color = TijoriColors.TextDim)
                }
            }
        )
    }

    // 3. Re-sort History Preview Sheet (explicit action with preview + undo!)
    resortPreview?.let { items ->
        ResortHistoryPreviewSheet(
            items = items,
            onDismiss = { vm.closeResortHistoryPreview() },
            onApply = { vm.applyResortHistory() }
        )
    }

    // 4. Delete Confirmation Dialog
    if (confirmDeleteId != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            containerColor = TijoriColors.Surface,
            title = { Text("Delete transaction?", color = TijoriColors.Text) },
            text = { Text("This removes the entry locally and syncs the deletion to Firestore.", color = TijoriColors.TextDim) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteId?.let { vm.deleteEntry(it) }
                    confirmDeleteId = null
                }) { Text("Delete", color = TijoriColors.Due) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteId = null }) { Text("Cancel", color = TijoriColors.TextDim) }
            }
        )
    }
}

@Composable
private fun EntryRowCard(
    entry: Entry,
    hidden: Boolean,
    onEdit: () -> Unit,
    onCategoryChipClick: () -> Unit,
    onQuickConfirmUnsure: () -> Unit,
    onDelete: () -> Unit
) {
    val isExpenseLike = entry.type == "expense" || entry.type == "split"
    val isCcPay = entry.type == "cc_payment"
    val sign = when {
        isCcPay -> "⇄ "
        isExpenseLike -> "−"
        entry.type == "adjustment" -> if (entry.amount >= 0) "+" else "−"
        entry.type == "lending" -> "−"
        else -> "+"
    }
    val amtColor = when {
        isCcPay -> TijoriColors.TextDim
        isExpenseLike -> TijoriColors.Text
        entry.type == "lending" -> TijoriColors.Due
        entry.type == "adjustment" -> if (entry.amount >= 0) TijoriColors.Accent else TijoriColors.Due
        else -> TijoriColors.Accent
    }
    val dotColor = when {
        entry.syncStatus == "PENDING" -> TijoriColors.Due
        entry.account == "Credit Card" -> TijoriColors.Due
        isExpenseLike -> TijoriColors.Accent
        else -> TijoriColors.TextDim
    }
    val titleText = entry.note.ifBlank { entry.category }
    val metaText = buildString {
        append(entry.date)
        if (!isExpenseLike) {
            append(" · ")
            append(
                when (entry.type) {
                    "lending" -> "Lent"
                    "collect" -> "Collected"
                    "income" -> "Income"
                    "cc_payment" -> "Bank → CC"
                    "adjustment" -> "Adjust"
                    else -> entry.category
                }
            )
        }
        if (entry.person.isNotBlank()) append(" · ${entry.person}")
        if (!isCcPay) append(" · ${entry.account}")
        if (entry.syncStatus == "PENDING") append(" · offline")
    }

    val isPendingLlm = CatSource.fromString(entry.catSource) == CatSource.PENDING_LLM
    val isUnsure = !entry.catSure || isPendingLlm
    val hasBranches = !entry.lineItems.isNullOrEmpty()
    var showBranches by remember(entry.id) { mutableStateOf(false) }
    val chipLabel = when {
        isPendingLlm -> "Sorting…"
        hasBranches && entry.isMixed -> "Mixed (${entry.lineItems!!.size})"
        entry.subcategory.isNotBlank() && entry.subcategory != entry.category -> "${entry.category} · ${entry.subcategory}"
        else -> entry.category
    }

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(18.dp),
        color = TijoriColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = metaText,
                        fontSize = 11.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (hidden) "• • •" else "$sign${fmtRs(kotlin.math.abs(entry.amount))}",
                    style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = amtColor
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                }
            }

            if (isExpenseLike) {
                Row(
                    modifier = Modifier.padding(start = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dashColor = if (isUnsure) TijoriColors.Committed else TijoriColors.Hairline
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(TijoriColors.Bg)
                            .then(
                                if (isUnsure) {
                                    Modifier.drawBehind {
                                        drawRoundRect(
                                            color = dashColor,
                                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                            style = Stroke(
                                                width = 1.2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                                            )
                                        )
                                    }
                                } else {
                                    Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp))
                                }
                            )
                            .clickable(onClick = onCategoryChipClick)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isUnsure && !isPendingLlm) "$chipLabel ?" else chipLabel,
                            fontSize = 11.sp,
                            color = if (isUnsure) TijoriColors.Committed else TijoriColors.TextDim
                        )
                    }

                    // Expandable Main -> Branch items pill
                    if (hasBranches) {
                        Surface(
                            onClick = { showBranches = !showBranches },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            color = TijoriColors.AccentSoft
                        ) {
                            Text(
                                text = "${entry.lineItems!!.size} items ${if (showBranches) "▴" else "▾"}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TijoriColors.Accent,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // One-tap confirm chip for unsure categorized rows (non-Sorting)
                    if (isUnsure && !isPendingLlm) {
                        Surface(
                            onClick = onQuickConfirmUnsure,
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.AccentSoft
                        ) {
                            Text(
                                text = "Confirm ✓",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TijoriColors.TextBright,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Mixed-category suggestion chip (only if not already expanded via branch pill)
                    if (entry.isMixed && !hasBranches) {
                        Surface(
                            onClick = onEdit,
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.SurfaceAlt
                        ) {
                            Text(
                                text = "Split?",
                                fontSize = 11.5.sp,
                                color = TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (hasBranches && showBranches) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, top = 4.dp)
                        .clip(RoundedCornerShape(TijoriDimens.RowRadius))
                        .background(TijoriColors.Bg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    entry.lineItems!!.forEach { li ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(li.note, fontSize = 12.5.sp, color = TijoriColors.TextBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(li.category, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                            }
                            Text(
                                if (hidden) "• • •" else fmtRs(li.amount, false),
                                style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                color = TijoriColors.Text
                            )
                        }
                    }
                    HorizontalDivider(color = TijoriColors.Hairline)
                    Text(
                        text = "Edit branches →",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.Accent,
                        modifier = Modifier.clickable(onClick = onEdit).padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryCorrectionSheet(
    entry: Entry,
    onDismiss: () -> Unit,
    onConfirmCurrent: () -> Unit,
    onSelectCategory: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentId = entry.categoryId ?: CategoryEngine.findIdByDisplay(entry.category, entry.subcategory)
    val grouped = remember { CategoryEngine.TAXONOMY.groupBy { it.group } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = entry.note.ifBlank { entry.category },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = TijoriColors.TextBright
            )
            Text(
                text = "${entry.date} · ${fmtRs(entry.amount)} · Choosing a category saves a rule for this phrase.",
                fontSize = 12.sp,
                color = TijoriColors.TextDim
            )

            if (!entry.catSure && currentId != "unsorted") {
                Button(
                    onClick = onConfirmCurrent,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text("Confirm ${CategoryEngine.defById(currentId).shortLabel}", fontWeight = FontWeight.SemiBold)
                }
            }

            grouped.forEach { (groupName, defs) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(groupName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        defs.forEach { d ->
                            val sel = d.id == currentId
                            Surface(
                                onClick = { onSelectCategory(d.id) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg,
                                modifier = if (sel) Modifier.border(1.2.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                            ) {
                                Text(
                                    text = if (sel) "✓ ${d.sub}" else d.sub,
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) TijoriColors.TextBright else TijoriColors.Text,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResortHistoryPreviewSheet(
    items: List<ResortPreviewItem>,
    onDismiss: () -> Unit,
    onApply: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Re-sort history (${items.size})", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
            Text(
                "Only unconfirmed entries change. Your manual category choices, amounts, dates, and descriptions are never altered. You can undo right after.",
                fontSize = 12.sp,
                color = TijoriColors.TextDim,
                lineHeight = 17.sp
            )

            items.take(25).forEach { it ->
                Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(it.note, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(fmtRs(it.amount), style = TabularNumStyle.copy(fontSize = 12.5.sp), color = TijoriColors.TextDim)
                        }
                        Text("${it.oldLabel}  →  ${it.newGroup} · ${it.newSub}", fontSize = 11.5.sp, color = TijoriColors.Accent)
                    }
                }
            }
            if (items.size > 25) {
                Text("+ ${items.size - 25} more entries", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(999.dp), modifier = Modifier.weight(0.8f).height(46.dp)) {
                    Text("Cancel", color = TijoriColors.TextDim)
                }
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                    modifier = Modifier.weight(1.2f).height(46.dp)
                ) {
                    Text("Apply re-sort", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
