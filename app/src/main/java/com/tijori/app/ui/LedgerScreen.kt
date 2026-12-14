@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app.ui

import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tijori.app.data.Entry
import com.tijori.app.data.FinanceEngine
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
    val hidden by vm.privacyHidden.collectAsState()
    val context = LocalContext.current

    var monthCursor by remember { mutableStateOf(YearMonth.now()) }
    var allTime by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var accountFilter by remember { mutableStateOf("All") }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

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
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Ledger", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { shareExport("tijori-${todayIso()}.csv", vm.repo.exportCsvString(), "text/csv") },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.Surface
                ) {
                    Text("CSV", fontSize = 12.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
                Surface(
                    onClick = { shareExport("tijori-backup-${todayIso()}.json", vm.repo.exportJsonString(), "application/json") },
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.Surface
                ) {
                    Text("Backup", fontSize = 12.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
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
                    Text("+${fmtRs(income, masked = hidden)}", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = TijoriColors.Accent)
                }
                Text("−${fmtRs(spend, masked = hidden)}", style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Text)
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
                            onDelete = { confirmDeleteId = e.id }
                        )
                    }
                }
            }
        }
    }

    }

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
    val titleText = buildString {
        append(entry.note.ifBlank { entry.category })
        if (entry.person.isNotBlank()) append(" · ${entry.person}")
    }
    val metaText = buildString {
        append(entry.date)
        append(" · ")
        append(
            when (entry.type) {
                "split" -> "Split"
                "lending" -> "Lent"
                "collect" -> "Collected"
                "income" -> "Income"
                "cc_payment" -> "Bank → CC"
                "adjustment" -> "Adjust"
                else -> entry.category
            }
        )
        if (!isCcPay) append(" · ${entry.account}")
        if (entry.syncStatus == "PENDING") append(" · offline")
    }

    Surface(
        onClick = onEdit,
        shape = RoundedCornerShape(18.dp),
        color = TijoriColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
            IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
            }
        }
    }
}
