@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

@Composable
fun QuickEntrySheet(
    vm: TijoriViewModel,
    editing: Entry?,
    prefill: Entry? = null,
    onSnapBillClick: () -> Unit,
    onPickGalleryClick: () -> Unit
) {
    val seed = editing ?: prefill
    val allEntries by vm.entries.collectAsState()
    val habits = remember(allEntries) { FinanceEngine.computeTopHabits(allEntries, 6) }
    val knownPeople = remember(allEntries) { FinanceEngine.getKnownPeople(allEntries) }

    var type by remember(seed) {
        mutableStateOf(
            when (seed?.type) {
                "income" -> "income"
                "split" -> "split"
                "lending" -> "expense"
                else -> "expense"
            }
        )
    }
    var amountTxt by remember(seed) {
        mutableStateOf(seed?.let { if (it.type == "split") (it.totalAmount ?: it.amount) else it.amount }?.takeIf { it > 0.0 }?.let { formatCleanNum(it) } ?: "")
    }
    var account by remember(seed) {
        mutableStateOf(if (seed?.type == "lending") "Lending" else (seed?.account?.takeIf { it.isNotBlank() } ?: "Bank"))
    }
    var sourceAcc by remember(seed) { mutableStateOf(seed?.account?.takeIf { it == "Credit Card" } ?: "Bank") }
    var lendPerson by remember(seed) { mutableStateOf(if (seed?.type == "lending") seed.person else "") }
    var category by remember(seed) {
        mutableStateOf(seed?.category?.takeIf { it.isNotBlank() } ?: "Food & Dining")
    }
    var subcategory by remember(seed) {
        mutableStateOf(seed?.subcategory?.takeIf { it.isNotBlank() } ?: "Eating Out")
    }
    var dateTxt by remember(seed) { mutableStateOf(seed?.date?.takeIf { it.length == 10 } ?: todayIso()) }
    var noteTxt by remember(seed) { mutableStateOf(seed?.note ?: "") }

    var yourShareTxt by remember(editing) {
        mutableStateOf(if (editing?.type == "split") formatCleanNum(editing.amount) else "")
    }
    var splitPerson by remember(editing) {
        mutableStateOf(if (editing?.type == "split") editing.person else "")
    }
    var theirShareTxt by remember(editing) {
        mutableStateOf(if (editing?.type == "split") formatCleanNum(editing.personShare ?: 0.0) else "")
    }

    val catMap = if (type == "income") TijoriCategories.INCOME else TijoriCategories.EXPENSE
    LaunchedEffect(type) {
        if (!catMap.containsKey(category)) {
            category = catMap.keys.first()
            subcategory = catMap[category]?.firstOrNull() ?: "Uncategorized"
        }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeQuickLog() },
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = TijoriColors.Bg,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(modifier = Modifier.padding(4.dp)) {
                        listOf("expense" to "Expense", "income" to "Income", "split" to "Split").forEach { (k, lbl) ->
                            val sel = type == k
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (sel) TijoriColors.AccentSoft else TijoriColors.Bg)
                                    .clickable { type = k }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 12.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim)
                            }
                        }
                    }
                }
                if (editing == null) {
                    Surface(
                        onClick = { vm.closeQuickLog(); onSnapBillClick() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = "Scan bill", tint = TijoriColors.Accent, modifier = Modifier.size(16.dp))
                            Text("Bill", fontSize = 12.sp, color = TijoriColors.Text)
                        }
                    }
                    Surface(
                        onClick = { vm.closeQuickLog(); onPickGalleryClick() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = "From gallery", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (editing == null && type == "expense" && habits.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    habits.forEach { h ->
                        Surface(
                            onClick = {
                                amountTxt = formatCleanNum(h.amount)
                                account = h.account
                                category = h.category
                                subcategory = h.subcategory
                                noteTxt = h.note
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.Bg
                        ) {
                            Text(
                                "${h.note} · ${h.amount.toInt()}",
                                fontSize = 12.sp,
                                color = TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = amountTxt,
                onValueChange = { amountTxt = it },
                prefix = { Text("Rs. ", fontSize = 22.sp, color = TijoriColors.TextDim, fontWeight = FontWeight.SemiBold) },
                placeholder = { Text(if (type == "split") "Total bill" else "0", fontSize = 26.sp, color = TijoriColors.TextDim) },
                textStyle = TabularNumStyle.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TijoriColors.Bg,
                    unfocusedContainerColor = TijoriColors.Bg,
                    focusedBorderColor = TijoriColors.Accent,
                    unfocusedBorderColor = TijoriColors.Hairline
                ),
                modifier = Modifier.fillMaxWidth()
            )

            val accOptions = if (type == "expense") listOf("Bank", "Credit Card", "Lending") else listOf("Bank", "Credit Card")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                accOptions.forEach { acc ->
                    val sel = account == acc
                    val accentCol = if (acc == "Credit Card") TijoriColors.Due else TijoriColors.Accent
                    val softCol = if (acc == "Credit Card") TijoriColors.DueSoft else TijoriColors.AccentSoft
                    Surface(
                        onClick = { account = acc },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) softCol else TijoriColors.Bg,
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, if (sel) accentCol else TijoriColors.Hairline, RoundedCornerShape(999.dp))
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(acc, fontSize = 12.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) accentCol else TijoriColors.TextDim)
                        }
                    }
                }
            }

            if (account == "Credit Card") {
                Text(
                    "Logged on today's date. Only deducts from Bank when you settle CC due.",
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim
                )
            }

            if (type == "expense" && account == "Lending") {
                if (knownPeople.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownPeople.forEach { p ->
                            val sel = lendPerson == p
                            Surface(
                                onClick = { lendPerson = p },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg
                            ) {
                                Text(p, fontSize = 12.sp, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = lendPerson,
                    onValueChange = { lendPerson = it },
                    label = { Text("Lent to (name)") },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Bank", "Credit Card").forEach { src ->
                        val sel = sourceAcc == src
                        Surface(
                            onClick = { sourceAcc = src },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text("From $src", fontSize = 12.sp, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim)
                            }
                        }
                    }
                }
            }

            if (type == "split") {
                val totalVal = amountTxt.toDoubleOrNull() ?: 0.0
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = {
                            if (totalVal > 0) {
                                val half = round((totalVal / 2.0) * 100.0) / 100.0
                                yourShareTxt = formatCleanNum(half)
                                theirShareTxt = formatCleanNum(round((totalVal - half) * 100.0) / 100.0)
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Bg,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text("Split 50/50", fontSize = 12.sp, color = TijoriColors.Accent)
                        }
                    }
                    Surface(
                        onClick = {
                            val mine = yourShareTxt.toDoubleOrNull() ?: 0.0
                            if (totalVal > 0 && mine <= totalVal) {
                                theirShareTxt = formatCleanNum(round((totalVal - mine) * 100.0) / 100.0)
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Bg,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text("Fill remainder", fontSize = 12.sp, color = TijoriColors.TextDim)
                        }
                    }
                }
                if (knownPeople.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownPeople.forEach { p ->
                            val sel = splitPerson == p
                            Surface(
                                onClick = { splitPerson = p },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg
                            ) {
                                Text(p, fontSize = 12.sp, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = splitPerson,
                    onValueChange = { splitPerson = it },
                    label = { Text("Split with (name)") },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = yourShareTxt,
                        onValueChange = { yourShareTxt = it },
                        label = { Text("Your share") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.PillRadius),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = theirShareTxt,
                        onValueChange = { theirShareTxt = it },
                        label = { Text("Their share") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.PillRadius),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (!(type == "expense" && account == "Lending")) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    catMap.keys.forEach { c ->
                        val sel = c == category
                        Surface(
                            onClick = {
                                category = c
                                subcategory = catMap[c]?.firstOrNull() ?: "Uncategorized"
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg
                        ) {
                            Text(
                                c,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.Accent else TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                val subs = catMap[category].orEmpty()
                if (subs.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        subs.forEach { s ->
                            val sel = s == subcategory
                            Surface(
                                onClick = { subcategory = s },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.SurfaceAlt else TijoriColors.Bg
                            ) {
                                Text(
                                    s,
                                    fontSize = 11.5.sp,
                                    color = if (sel) TijoriColors.Text else TijoriColors.TextDim,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = noteTxt,
                    onValueChange = { noteTxt = it },
                    placeholder = { Text("Note (e.g. Momo, Milk)", color = TijoriColors.TextDim) },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.weight(1.4f)
                )
                OutlinedTextField(
                    value = dateTxt,
                    onValueChange = { dateTxt = it },
                    label = { Text("Date", fontSize = 11.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = {
                    val amt = amountTxt.toDoubleOrNull()
                    if (amt == null || amt <= 0.0) {
                        vm.showMessage("Enter a valid amount")
                        return@Button
                    }
                    val safeDate = if (dateTxt.length == 10) dateTxt else todayIso()
                    val baseId = editing?.id ?: System.currentTimeMillis().toString()
                    when {
                        type == "split" -> {
                            val pName = splitPerson.trim()
                            val mine = yourShareTxt.toDoubleOrNull() ?: 0.0
                            val theirs = theirShareTxt.toDoubleOrNull() ?: 0.0
                            if (pName.isBlank() || theirs <= 0.0 || abs(amt - mine - theirs) > 1.0) {
                                vm.showMessage("Check split name & shares equal total")
                                return@Button
                            }
                            val entry = Entry(
                                id = baseId,
                                date = safeDate,
                                type = "split",
                                amount = mine,
                                totalAmount = amt,
                                category = category,
                                subcategory = subcategory,
                                account = if (account == "Credit Card") "Credit Card" else "Bank",
                                person = pName,
                                personShare = theirs,
                                splitGroupId = editing?.splitGroupId ?: "sg$baseId",
                                note = noteTxt.trim().ifBlank { "Split with $pName" },
                                syncStatus = "PENDING"
                            )
                            vm.saveEntry(entry, isEdit = editing != null)
                        }
                        type == "expense" && account == "Lending" -> {
                            val pName = lendPerson.trim()
                            if (pName.isBlank()) {
                                vm.showMessage("Enter person's name")
                                return@Button
                            }
                            val entry = Entry(
                                id = baseId,
                                date = safeDate,
                                type = "lending",
                                amount = amt,
                                account = sourceAcc,
                                person = pName,
                                note = noteTxt.trim().ifBlank { "Lent to $pName" },
                                syncStatus = "PENDING"
                            )
                            vm.saveEntry(entry, isEdit = editing != null)
                        }
                        else -> {
                            val entry = Entry(
                                id = baseId,
                                date = safeDate,
                                type = type,
                                amount = amt,
                                category = category,
                                subcategory = subcategory,
                                account = if (account == "Credit Card") "Credit Card" else "Bank",
                                note = noteTxt.trim().ifBlank { "—" },
                                syncStatus = "PENDING"
                            )
                            vm.saveEntry(entry, isEdit = editing != null)
                        }
                    }
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(if (editing != null) "Save changes" else "Save entry", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            Text(
                "Works offline · syncs to Firestore automatically",
                fontSize = 11.5.sp,
                color = TijoriColors.TextDim,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
fun ReceiptReviewSheet(
    vm: TijoriViewModel,
    receipt: QueuedReceipt
) {
    val entries by vm.entries.collectAsState()
    val knownPeople = remember(entries) { FinanceEngine.getKnownPeople(entries) }

    val items = remember(receipt.id) { mutableStateListOf<QueuedReceiptItem>().apply { addAll(receipt.items) } }
    var account by remember(receipt.id) { mutableStateOf("Bank") }
    var extraNote by remember(receipt.id) { mutableStateOf("") }
    var doSplit by remember(receipt.id) { mutableStateOf(false) }
    var splitPerson by remember(receipt.id) { mutableStateOf("") }
    var yourShareTxt by remember(receipt.id) { mutableStateOf("") }

    val thumbBmp = remember(receipt.imagePath) {
        try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(receipt.imagePath, opts)?.asImageBitmap()
        } catch (ignored: Exception) { null }
    }
    val liveTotal = items.sumOf { it.amount }

    ModalBottomSheet(
        onDismissRequest = { vm.closeReceiptReview() },
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Review scanned receipt", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                    Text(
                        "Scanned · ${receipt.modelUsed.ifBlank { "AI" }}",
                        fontSize = 11.sp,
                        color = TijoriColors.Accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.Bg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (thumbBmp != null) {
                        Image(
                            bitmap = thumbBmp,
                            contentDescription = "Receipt thumbnail",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(receipt.vendor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                        Text(
                            fmtRs(liveTotal),
                            style = TabularNumStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                            color = TijoriColors.Text
                        )
                        Text("${receipt.category} · ${receipt.date}", fontSize = 12.sp, color = TijoriColors.TextDim)
                    }
                }
            }

            items.forEachIndexed { idx, it ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = it.note,
                        onValueChange = { v -> items[idx] = it.copy(note = v) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = formatCleanNum(it.amount),
                        onValueChange = { v -> items[idx] = it.copy(amount = v.toDoubleOrNull() ?: 0.0) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.75f)
                    )
                    if (items.size > 1) {
                        IconButton(onClick = { items.removeAt(idx) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Text("Paid with", fontSize = 12.5.sp, color = TijoriColors.TextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Bank", "Credit Card").forEach { acc ->
                    val sel = account == acc
                    val c = if (acc == "Credit Card") TijoriColors.Due else TijoriColors.Accent
                    val soft = if (acc == "Credit Card") TijoriColors.DueSoft else TijoriColors.AccentSoft
                    Surface(
                        onClick = { account = acc },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) soft else TijoriColors.Bg,
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, if (sel) c else TijoriColors.Hairline, RoundedCornerShape(999.dp))
                    ) {
                        Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                            Text(acc, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) c else TijoriColors.TextDim)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = extraNote,
                onValueChange = { extraNote = it },
                placeholder = { Text("Add note (optional)", color = TijoriColors.TextDim) },
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Split with someone?", fontSize = 14.sp, color = TijoriColors.Text)
                Switch(
                    checked = doSplit,
                    onCheckedChange = {
                        doSplit = it
                        if (it && yourShareTxt.isBlank() && liveTotal > 0) {
                            yourShareTxt = formatCleanNum(round((liveTotal / 2.0) * 100.0) / 100.0)
                        }
                    }
                )
            }

            if (doSplit) {
                if (knownPeople.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        knownPeople.forEach { p ->
                            val sel = splitPerson == p
                            Surface(
                                onClick = { splitPerson = p },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg
                            ) {
                                Text(p, fontSize = 12.sp, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = splitPerson,
                        onValueChange = { splitPerson = it },
                        label = { Text("Person") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = yourShareTxt,
                        onValueChange = { yourShareTxt = it },
                        label = { Text("Your share") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { vm.discardReceipt(receipt.id) },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(0.75f).height(50.dp)
                ) {
                    Text("Discard", color = TijoriColors.TextDim)
                }
                Button(
                    onClick = {
                        vm.commitReceipt(
                            receiptId = receipt.id,
                            items = items.toList(),
                            account = account,
                            extraNote = extraNote,
                            splitPerson = if (doSplit) splitPerson.trim().takeIf { it.isNotBlank() } else null,
                            yourShare = if (doSplit) yourShareTxt.toDoubleOrNull() else null
                        )
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                    modifier = Modifier.weight(1.4f).height(50.dp)
                ) {
                    Text("Save transaction", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun PayCreditCardSheet(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val summary = remember(entries) { FinanceEngine.computeSummary(entries) }
    val unpaid = remember(entries) { FinanceEngine.getUnpaidCcItems(entries) }

    var payAmtTxt by remember { mutableStateOf(if (summary.ccDue > 0) summary.ccDue.toInt().toString() else "") }
    var noteTxt by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { vm.closePayCc() },
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Credit card settlement", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
            if (summary.ccDue < 1.0) {
                Text("Your credit card balance is settled (Rs. 0 due). Bank balance: ${fmtRs(summary.bank)}.", fontSize = 13.5.sp, color = TijoriColors.Accent)
            } else {
                val p = max(0.0, payAmtTxt.toDoubleOrNull() ?: 0.0)
                val nextBank = summary.bank - p
                val nextCc = max(0.0, summary.ccDue - p)
                Text("Deducts from Bank today without double-counting your purchase dates.", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                OutlinedTextField(
                    value = payAmtTxt,
                    onValueChange = { payAmtTxt = it },
                    label = { Text("Payment amount (Rs.)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Bank: ${fmtRs(summary.bank)} → ${fmtRs(nextBank)}", fontSize = 12.5.sp, color = TijoriColors.Text)
                        Text("CC due: ${fmtRs(summary.ccDue)} → ${fmtRs(nextCc)}", fontSize = 12.5.sp, color = if (nextCc < 0.5) TijoriColors.Accent else TijoriColors.Due)
                    }
                }
                OutlinedTextField(
                    value = noteTxt,
                    onValueChange = { noteTxt = it },
                    placeholder = { Text("Note (optional)", color = TijoriColors.TextDim) },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { if (p > 0) vm.payCreditCard(p, noteTxt) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Settle from Bank", fontWeight = FontWeight.SemiBold)
                }

                if (unpaid.isNotEmpty()) {
                    Text("Unpaid card charges (${unpaid.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                    unpaid.take(8).forEach { item ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${item.date.drop(5)} · ${item.note}", fontSize = 12.5.sp, color = TijoriColors.TextDim, modifier = Modifier.weight(1f))
                            Text(fmtRs(item.amount), style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReconcileSheet(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val bals = remember(entries) { FinanceEngine.computeAccountBalances(entries) }
    val bankBal = bals["Bank"] ?: 0.0
    val ccRaw = bals["Credit Card"] ?: 0.0
    val ccDue = if (ccRaw < -0.5) abs(ccRaw) else 0.0

    var target by remember { mutableStateOf("Bank") }
    var actualTxt by remember(target) {
        mutableStateOf(if (target == "Bank") bankBal.toInt().toString() else ccDue.toInt().toString())
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeReconcile() },
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Reconcile balance", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Bank", "Credit Card").forEach { acc ->
                    val sel = target == acc
                    Surface(
                        onClick = { target = acc },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(acc, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Text(
                if (target == "Bank") "Enter exact balance shown in your mobile banking app. Unpaid CC (${fmtRs(ccDue)}) stays separate."
                else "Enter actual unpaid CC bill from your bank statement (0 if fully paid).",
                fontSize = 12.sp,
                color = TijoriColors.TextDim
            )
            OutlinedTextField(
                value = actualTxt,
                onValueChange = { actualTxt = it },
                label = { Text(if (target == "Bank") "Actual Bank balance (Rs.)" else "Actual CC due (Rs.)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val v = actualTxt.toDoubleOrNull() ?: return@Button
                    val diff = if (target == "Bank") v - bankBal else -abs(v) - ccRaw
                    if (abs(diff) < 1.0) {
                        vm.closeReconcile()
                        vm.showMessage("Already matches")
                    } else {
                        vm.reconcileBalance(target, diff, "$target balance adjustment")
                    }
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Save adjustment", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun AiChatSheet(vm: TijoriViewModel) {
    val result by vm.aiChatResult.collectAsState()
    val loading by vm.aiChatLoading.collectAsState()
    val allEntries by vm.entries.collectAsState()
    var q by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { vm.closeAiChat() },
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Tijori AI", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                    Text("Type any spending to log, or ask a question", fontSize = 12.sp, color = TijoriColors.TextDim)
                }
                if (result != null) {
                    TextButton(onClick = { vm.clearAiResult() }) {
                        Text("Clear", fontSize = 12.sp, color = TijoriColors.TextDim)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "Spent 200 on tea",
                    "Rent status?",
                    "Who owes me?",
                    "Top spend this month?",
                    "Delete last"
                ).forEach { prompt ->
                    Surface(
                        onClick = { q = prompt; vm.sendAiCommand(prompt) },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.Bg
                    ) {
                        Text(prompt, fontSize = 12.sp, color = TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = q,
                    onValueChange = { q = it },
                    placeholder = { Text("e.g. '250 momo and 120 tea on CC'", color = TijoriColors.TextDim, fontSize = 13.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = TijoriColors.Bg,
                        unfocusedContainerColor = TijoriColors.Bg,
                        focusedBorderColor = TijoriColors.Accent,
                        unfocusedBorderColor = TijoriColors.Hairline,
                        focusedTextColor = TijoriColors.Text,
                        unfocusedTextColor = TijoriColors.Text
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val txt = q.trim()
                        if (txt.isNotBlank()) {
                            vm.sendAiCommand(txt)
                            q = ""
                        }
                    },
                    enabled = !loading && q.isNotBlank()
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TijoriColors.Accent)
                    else Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = TijoriColors.Accent)
                }
            }

            AnimatedVisibility(
                visible = result != null,
                enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = fadeOut(tween(150))
            ) {
                result?.let { r ->
                    when {
                        // A) Single Parsed Transaction -> Ready to Log in 1 Tap or Edit!
                        r.type == "complete" && r.data != null -> {
                            val d = r.data
                            var chosenAcc by remember(r) { mutableStateOf(if (d.account == "Credit Card") "Credit Card" else "Bank") }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = r.message.ifBlank { "Ready to log" },
                                            fontSize = 13.sp,
                                            color = TijoriColors.Text,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (r.model.isNotBlank()) {
                                            Text(r.model, fontSize = 10.5.sp, color = TijoriColors.TextDim)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = d.note.ifBlank { d.category },
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TijoriColors.Text
                                            )
                                            Text(
                                                text = buildString {
                                                    append("${d.type.replaceFirstChar { it.uppercase() }} · ${d.category}")
                                                    if (d.person.isNotBlank()) append(" · ${d.person}")
                                                    append(" · ${d.date}")
                                                },
                                                fontSize = 11.5.sp,
                                                color = TijoriColors.TextDim
                                            )
                                        }
                                        Text(
                                            text = fmtRs(d.amount),
                                            style = TabularNumStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                                            color = TijoriColors.Accent
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Bank", "Credit Card").forEach { acc ->
                                            val sel = chosenAcc == acc
                                            val col = if (acc == "Credit Card") TijoriColors.Due else TijoriColors.Accent
                                            val soft = if (acc == "Credit Card") TijoriColors.DueSoft else TijoriColors.AccentSoft
                                            Surface(
                                                onClick = { chosenAcc = acc },
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (sel) soft else TijoriColors.Surface,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                    Text(acc, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) col else TijoriColors.TextDim)
                                                }
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = { vm.openQuickLogFromAi(d.copy(account = chosenAcc)) },
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier.weight(0.8f).height(46.dp)
                                        ) {
                                            Text("Edit", color = TijoriColors.Text)
                                        }
                                        Button(
                                            onClick = { vm.logAiParsedEntries(listOf(d), chosenAcc) },
                                            shape = RoundedCornerShape(999.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                                            modifier = Modifier.weight(1.4f).height(46.dp)
                                        ) {
                                            Text("Log ${fmtRs(d.amount)}", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        // B) Multiple Parsed Transactions -> Editable Multi-Review + Log All!
                        r.type == "multi" && r.entries.isNotEmpty() -> {
                            val multiItems = remember(r) { mutableStateListOf<AiParsedEntry>().apply { addAll(r.entries) } }
                            var chosenAcc by remember(r) {
                                mutableStateOf(if (r.entries.firstOrNull()?.account == "Credit Card") "Credit Card" else "Bank")
                            }
                            val liveTotal = multiItems.sumOf { it.amount }

                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(r.message.ifBlank { "Review ${multiItems.size} items" }, fontSize = 13.sp, color = TijoriColors.Text)

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Bank", "Credit Card").forEach { acc ->
                                            val sel = chosenAcc == acc
                                            val col = if (acc == "Credit Card") TijoriColors.Due else TijoriColors.Accent
                                            val soft = if (acc == "Credit Card") TijoriColors.DueSoft else TijoriColors.AccentSoft
                                            Surface(
                                                onClick = { chosenAcc = acc },
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (sel) soft else TijoriColors.Surface,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                    Text(acc, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) col else TijoriColors.TextDim)
                                                }
                                            }
                                        }
                                    }

                                    multiItems.forEachIndexed { idx, item ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = item.note,
                                                onValueChange = { v -> multiItems[idx] = item.copy(note = v) },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1.4f)
                                            )
                                            OutlinedTextField(
                                                value = formatCleanNum(item.amount),
                                                onValueChange = { v -> multiItems[idx] = item.copy(amount = v.toDoubleOrNull() ?: 0.0) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(0.75f)
                                            )
                                            if (multiItems.size > 1) {
                                                IconButton(onClick = { multiItems.removeAt(idx) }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }

                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${multiItems.size} items · $chosenAcc", fontSize = 12.sp, color = TijoriColors.TextDim)
                                        Text(fmtRs(liveTotal), style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Text)
                                    }

                                    Button(
                                        onClick = { vm.logAiParsedEntries(multiItems.toList(), chosenAcc) },
                                        enabled = multiItems.any { it.amount > 0.0 },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Accent, contentColor = TijoriColors.Text),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text("Log ${multiItems.size} items", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        // C) Delete Last Action -> Confirm Button
                        r.type == "action" && r.action == "delete_last" && r.targetId.isNotBlank() -> {
                            val target = allEntries.find { it.id == r.targetId }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(r.message.ifBlank { "Delete this entry?" }, fontSize = 13.5.sp, color = TijoriColors.Text)
                                    if (target != null) {
                                        Text(
                                            "${target.note.ifBlank { target.category }} · ${fmtRs(target.amount)} (${target.date})",
                                            fontSize = 12.5.sp,
                                            color = TijoriColors.TextDim
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            vm.deleteEntry(r.targetId)
                                            vm.clearAiResult()
                                            vm.closeAiChat()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Due, contentColor = TijoriColors.Text),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Text("Confirm delete", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        // D) Clarify -> Question + One-Tap Suggestion Chips
                        r.type == "clarify" -> {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (r.message.isNotBlank()) Text(r.message, fontSize = 13.5.sp, color = TijoriColors.Text)
                                    if (r.question.isNotBlank()) Text(r.question, fontSize = 13.sp, color = TijoriColors.TextDim)
                                    if (r.suggestions.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            r.suggestions.forEach { sug ->
                                                Surface(
                                                    onClick = { vm.sendAiCommand(sug) },
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = TijoriColors.AccentSoft
                                                ) {
                                                    Text(sug, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TijoriColors.Accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // E) Standard Chat Answer
                        else -> {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = TijoriColors.Bg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(r.message.ifBlank { r.question }, fontSize = 13.5.sp, lineHeight = 20.sp, color = TijoriColors.Text)
                                    if (r.model.isNotBlank()) {
                                        Text("via ${r.model}", fontSize = 10.5.sp, color = TijoriColors.TextDim)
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

private fun formatCleanNum(v: Double): String {
    return if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v)
}
