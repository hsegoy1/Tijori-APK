@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

private data class EditableBranchInput(
    val id: String = "",
    val note: String = "",
    val amountTxt: String = "",
    val category: String = "Unsorted",
    val subcategory: String = "Unsorted",
    val categoryId: String? = null
)

@Composable
fun QuickEntrySheet(
    vm: TijoriViewModel,
    editing: Entry?,
    prefill: Entry? = null,
    onSnapBillClick: () -> Unit,
    onPickGalleryClick: () -> Unit
) {
    val entries by vm.entries.collectAsState()
    val habits = remember(entries) { FinanceEngine.computeTopHabits(entries, 6) }
    val knownPeople = remember(entries) { FinanceEngine.computePeopleSummaries(entries).map { it.name }.take(8) }
    val seed = editing ?: prefill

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
        mutableStateOf(
            seed?.let { if (it.type == "split") (it.totalAmount ?: it.amount) else it.amount }
                ?.takeIf { it > 0.0 }
                ?.let { formatCleanNum(it) } ?: ""
        )
    }
    var account by remember(seed) {
        mutableStateOf(if (seed?.type == "lending") "Lending" else (seed?.account?.takeIf { it.isNotBlank() } ?: "Bank"))
    }
    var sourceAcc by remember(seed) { mutableStateOf(seed?.account?.takeIf { it == "Credit Card" } ?: "Bank") }
    var lendPerson by remember(seed) { mutableStateOf(if (seed?.type == "lending") seed.person else "") }
    var category by remember(seed) {
        mutableStateOf(seed?.category?.takeIf { it.isNotBlank() } ?: "Unsorted")
    }
    var subcategory by remember(seed) {
        mutableStateOf(seed?.subcategory?.takeIf { it.isNotBlank() } ?: "Unsorted")
    }
    var manualCategoryOverride by remember(seed) {
        mutableStateOf(
            editing != null &&
                !editing.category.equals("Unsorted", ignoreCase = true) &&
                editing.categoryId != "unsorted"
        )
    }
    var showSubPicker by remember { mutableStateOf(false) }
    var dateTxt by remember(seed) { mutableStateOf(seed?.date?.takeIf { it.length == 10 } ?: todayIso()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var noteTxt by remember(seed) { mutableStateOf(seed?.note ?: "") }

    // Multi-person Split state
    var myShareTxt by remember(seed) {
        mutableStateOf(if (seed?.type == "split") formatCleanNum(seed.amount) else "")
    }
    val splitPeople = remember(seed) {
        mutableStateListOf<SplitPersonInput>().apply {
            if (seed?.type == "split" && seed.person.isNotBlank()) {
                add(SplitPersonInput(name = seed.person, amountTxt = formatCleanNum(seed.personShare ?: 0.0)))
            } else {
                add(SplitPersonInput())
            }
        }
    }

    // Main + Branch item breakdown state (manual multi-item shopping & editing scanned bills)
    val branchItems = remember(seed) {
        mutableStateListOf<EditableBranchInput>().apply {
            seed?.lineItems?.forEach { li ->
                add(
                    EditableBranchInput(
                        id = li.id,
                        note = li.note,
                        amountTxt = if (li.amount > 0.0) formatCleanNum(li.amount) else "",
                        category = li.category.ifBlank { "Unsorted" },
                        subcategory = li.subcategory.ifBlank { "Unsorted" },
                        categoryId = li.categoryId
                    )
                )
            }
        }
    }
    var showBranchesEditor by remember(seed) { mutableStateOf(!seed?.lineItems.isNullOrEmpty()) }

    val catMap = if (type == "income") TijoriCategories.INCOME else TijoriCategories.EXPENSE
    LaunchedEffect(type) {
        if (!catMap.containsKey(category)) {
            category = catMap.keys.first()
            subcategory = catMap[category]?.firstOrNull() ?: "Uncategorized"
        }
    }

    val liveAutoCat = remember(noteTxt, type, entries) {
        if (type == "expense" || type == "split") vm.previewOfflineCategory(noteTxt) else null
    }
    LaunchedEffect(liveAutoCat, manualCategoryOverride, type) {
        if (!manualCategoryOverride && liveAutoCat != null && (type == "expense" || type == "split")) {
            category = liveAutoCat.group
            subcategory = liveAutoCat.sub
        }
    }

    val evaluatedAmt = remember(amountTxt) { evaluateAmountExpr(amountTxt) }
    val amountPreview = remember(amountTxt) { formatAmountExprPreview(amountTxt) }
    val showMathPreview = amountPreview != null
    val focusManager = LocalFocusManager.current
    var calcTarget by remember { mutableStateOf("total") } // total | mine | friend_<idx> | branch_<idx>
    var showCalcPad by remember { mutableStateOf(false) }

    fun syncAmountFromBranchesTop() {
        val sum = round(branchItems.sumOf { evaluateAmountExpr(it.amountTxt) ?: 0.0 } * 100.0) / 100.0
        if (sum > 0.0) amountTxt = formatCleanNum(sum)
    }

    fun getCalcTargetValue(target: String): String = when {
        target == "mine" -> myShareTxt
        target.startsWith("friend_") -> {
            val idx = target.removePrefix("friend_").toIntOrNull()
            if (idx != null && idx in splitPeople.indices) splitPeople[idx].amountTxt else amountTxt
        }
        target.startsWith("branch_") -> {
            val idx = target.removePrefix("branch_").toIntOrNull()
            if (idx != null && idx in branchItems.indices) branchItems[idx].amountTxt else amountTxt
        }
        else -> amountTxt
    }

    fun setCalcTargetValue(target: String, next: String) {
        val clean = sanitizeAmountExprInput(next)
        when {
            target == "mine" -> myShareTxt = clean
            target.startsWith("friend_") -> {
                val idx = target.removePrefix("friend_").toIntOrNull()
                if (idx != null && idx in splitPeople.indices) {
                    splitPeople[idx] = splitPeople[idx].copy(amountTxt = clean)
                }
            }
            target.startsWith("branch_") -> {
                val idx = target.removePrefix("branch_").toIntOrNull()
                if (idx != null && idx in branchItems.indices) {
                    branchItems[idx] = branchItems[idx].copy(amountTxt = clean)
                    syncAmountFromBranchesTop()
                }
            }
            else -> amountTxt = clean
        }
    }

    fun getCalcTargetLabel(target: String): String = when {
        target == "mine" -> "Your share"
        target.startsWith("friend_") -> {
            val idx = target.removePrefix("friend_").toIntOrNull() ?: 0
            splitPeople.getOrNull(idx)?.name?.trim()?.takeIf { it.isNotBlank() } ?: "Friend ${idx + 1}"
        }
        target.startsWith("branch_") -> {
            val idx = target.removePrefix("branch_").toIntOrNull() ?: 0
            branchItems.getOrNull(idx)?.note?.trim()?.takeIf { it.isNotBlank() } ?: "Item ${idx + 1}"
        }
        type == "split" -> "Split total"
        else -> "Total"
    }

    fun toggleCalcFor(target: String) {
        if (showCalcPad && calcTarget == target) {
            showCalcPad = false
        } else {
            calcTarget = target
            showCalcPad = true
            try { focusManager.clearFocus() } catch (ignored: Exception) {}
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun toCleanEntryLineItems(): List<EntryLineItem> = branchItems.mapNotNull { bi ->
        val a = evaluateAmountExpr(bi.amountTxt) ?: 0.0
        val n = bi.note.trim()
        if (a > 0.0 && n.isNotBlank()) {
            EntryLineItem(
                id = bi.id,
                note = n,
                amount = round(a * 100.0) / 100.0,
                category = bi.category,
                subcategory = bi.subcategory,
                categoryId = bi.categoryId ?: CategoryEngine.findIdByDisplay(bi.category, bi.subcategory)
            )
        } else null
    }

    fun submitForm() {
        val activeBranches = if (type == "expense" || type == "split") toCleanEntryLineItems() else emptyList()
        val amt = if (activeBranches.isNotEmpty()) {
            round(activeBranches.sumOf { it.amount } * 100.0) / 100.0
        } else {
            evaluateAmountExpr(amountTxt) ?: 0.0
        }
        if (amt <= 0.0) {
            vm.showMessage("Enter a valid amount")
            return
        }
        val safeDate = if (dateTxt.length == 10) dateTxt else todayIso()
        val id = editing?.id ?: System.currentTimeMillis().toString()

        if (type == "split") {
            val mine = evaluateAmountExpr(myShareTxt) ?: 0.0
            val validFriends = splitPeople.mapNotNull { sp ->
                val pName = sp.name.trim()
                val pAmt = evaluateAmountExpr(sp.amountTxt) ?: 0.0
                if (pName.isNotBlank() && pAmt > 0.0) pName to pAmt else null
            }
            val friendsSum = validFriends.sumOf { it.second }
            if (validFriends.isEmpty() || abs(amt - mine - friendsSum) > 1.5) {
                vm.showMessage("Shares must add up to ${fmtRs(amt)}")
                return
            }
            val baseId = editing?.id?.toLongOrNull() ?: System.currentTimeMillis()
            val groupId = editing?.splitGroupId ?: "sg$baseId"
            val noteFinal = noteTxt.trim().ifBlank { "Split with ${validFriends.joinToString(", ") { it.first }}" }
            val splitList = validFriends.mapIndexed { idx, (pName, pShare) ->
                val baseEntry = Entry(
                    id = if (idx == 0 && editing != null) editing.id else (baseId + idx).toString(),
                    date = safeDate,
                    type = "split",
                    amount = mine,
                    totalAmount = amt,
                    category = category,
                    subcategory = subcategory,
                    account = sourceAcc,
                    person = pName,
                    personShare = pShare,
                    splitGroupId = groupId,
                    note = noteFinal,
                    syncStatus = "PENDING",
                    categoryId = if (manualCategoryOverride) CategoryEngine.findIdByDisplay(category, subcategory) else liveAutoCat?.categoryId,
                    catSource = if (manualCategoryOverride) CatSource.USER.name else liveAutoCat?.source?.name,
                    catSure = if (manualCategoryOverride) true else (liveAutoCat?.sure ?: false),
                    tags = liveAutoCat?.tags.orEmpty(),
                    taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                    isMixed = liveAutoCat?.isMixed ?: false
                )
                if (activeBranches.isNotEmpty() || !editing?.lineItems.isNullOrEmpty()) {
                    ReceiptMath.applyEditedBranches(baseEntry, activeBranches)
                } else baseEntry
            }
            if (splitList.size == 1 && editing != null) {
                vm.saveEntry(splitList.first(), isEdit = true)
            } else {
                vm.saveSplitEntries(splitList)
            }
        } else if (type == "expense" && account == "Lending") {
            val pName = lendPerson.trim()
            if (pName.isBlank()) {
                vm.showMessage("Enter who you lent money to")
                return
            }
            val entry = Entry(
                id = id,
                date = safeDate,
                type = "lending",
                amount = amt,
                account = sourceAcc,
                person = pName,
                category = "Social and fun",
                subcategory = "Outings",
                note = noteTxt.trim().ifBlank { "Lent to $pName" },
                syncStatus = "PENDING"
            )
            vm.saveEntry(entry, isEdit = editing != null)
        } else {
            val isExp = type != "income"
            val baseEntry = Entry(
                id = id,
                date = safeDate,
                type = if (type == "income") "income" else "expense",
                amount = amt,
                category = category,
                subcategory = subcategory,
                account = if (type == "income") "Bank" else account,
                note = noteTxt.trim().ifBlank {
                    if (activeBranches.isNotEmpty()) {
                        if (activeBranches.size == 1) activeBranches.first().note
                        else "${activeBranches.first().note} + ${activeBranches.size - 1} more"
                    } else subcategory
                },
                syncStatus = "PENDING",
                categoryId = if (!isExp) null else if (manualCategoryOverride) CategoryEngine.findIdByDisplay(category, subcategory) else liveAutoCat?.categoryId,
                catSource = if (!isExp) null else if (manualCategoryOverride) CatSource.USER.name else liveAutoCat?.source?.name,
                catSure = if (!isExp) true else if (manualCategoryOverride) true else (liveAutoCat?.sure ?: false),
                tags = if (isExp) liveAutoCat?.tags.orEmpty() else emptyList(),
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                isMixed = if (isExp) (liveAutoCat?.isMixed ?: false) else false
            )
            val entry = if (isExp && (activeBranches.isNotEmpty() || !editing?.lineItems.isNullOrEmpty())) {
                val updated = ReceiptMath.applyEditedBranches(baseEntry, activeBranches)
                if (activeBranches.isNotEmpty() && !updated.category.equals("Unsorted", ignoreCase = true)) {
                    updated.copy(catSource = CatSource.USER.name, catSure = true)
                } else updated
            } else baseEntry
            vm.saveEntry(entry, isEdit = editing != null)
        }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeQuickLog() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TijoriColors.Hairline) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Clean Top Bar: Full-width segmented control + 1 aligned Gallery button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(TijoriColors.Bg)
                        .padding(3.dp)
                ) {
                    listOf("expense" to "Expense", "income" to "Income", "split" to "Split").forEach { (key, lbl) ->
                        val sel = type == key
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) TijoriColors.SegActive else TijoriColors.Bg)
                                .clickable { type = key }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 13.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                            )
                        }
                    }
                }
                if (editing == null) {
                    val voiceView = androidx.compose.ui.platform.LocalView.current
                    val speechLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        if (result.resultCode == Activity.RESULT_OK) {
                            val spoken = result.data
                                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                                ?.firstOrNull()
                                ?.trim()
                                .orEmpty()
                            if (spoken.isNotBlank()) {
                                val numMatch = Regex("""\b\d+(?:\.\d{1,2})?\b""").find(spoken)
                                if (numMatch != null) {
                                    amountTxt = numMatch.value
                                    noteTxt = spoken.replace(numMatch.value, "")
                                        .replace(Regex("""\b(rs|rupees|npr)\b""", RegexOption.IGNORE_CASE), "")
                                        .replace(Regex("""\s+"""), " ")
                                        .trim()
                                        .ifBlank { spoken }
                                } else {
                                    noteTxt = spoken
                                }
                                if (AtmCashEngine.isStandaloneCashDescription(spoken)) {
                                    account = AtmCashEngine.ACCOUNT_ATM_CASH
                                }
                                TijoriHaptics.confirm(voiceView)
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            TijoriHaptics.tick(voiceView)
                            try {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Say e.g. 'chiya 80 cash' or 'momo 250'")
                                }
                                speechLauncher.launch(intent)
                            } catch (ignored: Exception) {
                                vm.showMessage("Voice input unavailable on this device")
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt,
                        modifier = Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp))
                    ) {
                        Box(modifier = Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice quick log", tint = TijoriColors.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    Surface(
                        onClick = { vm.closeQuickLog(); onPickGalleryClick() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt,
                        modifier = Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp))
                    ) {
                        Box(modifier = Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Pick receipt from gallery", tint = TijoriColors.Text, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // 2. Centered Borderless Hero Amount + Inline Math Preview
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(
                        text = "Rs.",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.TextDim,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Box(contentAlignment = Alignment.Center) {
                        val heroFontSize = when {
                            amountTxt.length > 13 -> 26.sp
                            amountTxt.length > 7 -> 34.sp
                            else -> 44.sp
                        }
                        if (amountTxt.isEmpty()) {
                            Text(
                                text = "0",
                                style = TabularNumStyle.copy(fontSize = 44.sp, fontWeight = FontWeight.Bold),
                                color = TijoriColors.TextDim.copy(alpha = 0.42f)
                            )
                        }
                        BasicTextField(
                            value = amountTxt,
                            onValueChange = { raw ->
                                amountTxt = sanitizeAmountExprInput(raw)
                            },
                            singleLine = true,
                            textStyle = TabularNumStyle.copy(
                                fontSize = heroFontSize,
                                fontWeight = FontWeight.Bold,
                                color = TijoriColors.TextBright,
                                textAlign = TextAlign.Start
                            ),
                            cursorBrush = SolidColor(TijoriColors.Accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                            modifier = Modifier
                                .width(IntrinsicSize.Min)
                                .widthIn(min = 32.dp, max = 260.dp)
                                .onFocusChanged { if (it.isFocused) calcTarget = "total" }
                        )
                    }
                }
                if (showMathPreview && amountPreview != null) {
                    Text(
                        text = amountPreview,
                        style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                        color = TijoriColors.Accent
                    )
                }
                Spacer(Modifier.height(8.dp))
                AmountCalcOperatorStrip(
                    currentValue = getCalcTargetValue(if (type != "split" && !calcTarget.startsWith("branch_")) "total" else calcTarget),
                    isPadOpen = showCalcPad && calcTarget == "total",
                    onTogglePad = { toggleCalcFor("total") },
                    onValueChange = { next ->
                        val active = if (type != "split" && !calcTarget.startsWith("branch_")) "total" else calcTarget
                        setCalcTargetValue(active, next)
                    }
                )
                AnimatedVisibility(
                    visible = showCalcPad && calcTarget == "total",
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    AmountCalcKeypad(
                        targetLabel = getCalcTargetLabel("total"),
                        currentValue = amountTxt,
                        onValueChange = { amountTxt = sanitizeAmountExprInput(it) },
                        onClose = { showCalcPad = false },
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                val validBranchCount = branchItems.count { (evaluateAmountExpr(it.amountTxt) ?: 0.0) > 0.0 && it.note.isNotBlank() }
                if ((type == "expense" || type == "split") && validBranchCount > 0) {
                    Text(
                        text = "Main total · sum of $validBranchCount ${if (validBranchCount == 1) "item" else "items"}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.Accent
                    )
                }
                if (type == "split" && (evaluatedAmt ?: 0.0) > 0.0) {
                    val tot = evaluatedAmt ?: 0.0
                    val mineNow = evaluateAmountExpr(myShareTxt) ?: 0.0
                    val friendsNow = splitPeople.sumOf { evaluateAmountExpr(it.amountTxt) ?: 0.0 }
                    val rem = round((tot - mineNow - friendsNow) * 100.0) / 100.0
                    val isBalancedNow = abs(rem) <= 1.0
                    val splitHaptic = LocalHapticFeedback.current
                    LaunchedEffect(isBalancedNow) {
                        if (isBalancedNow) splitHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    val (pillTxt, pillBg, pillCol) = when {
                        abs(rem) <= 1.0 -> Triple("Balanced ✓", TijoriColors.AccentSoft, TijoriColors.Free)
                        rem > 1.0 -> Triple("${fmtRs(rem)} left to assign", TijoriColors.KitchenSoft, TijoriColors.Committed)
                        else -> Triple("Over by ${fmtRs(abs(rem))}", TijoriColors.DueSoft, TijoriColors.Due)
                    }
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(999.dp), color = pillBg) {
                        Text(
                            text = pillTxt,
                            style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = pillCol,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // 3. Edge-to-Edge Auto-Capitalized Habits Row
            if (editing == null && type == "expense" && habits.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(habits) { h ->
                        val niceLabel = h.note.replaceFirstChar { it.uppercase() }
                        Surface(
                            onClick = {
                                amountTxt = h.amount.toInt().toString()
                                val mappedDef = CategoryEngine.defById(CategoryEngine.findIdByDisplay(h.category, h.subcategory))
                                category = mappedDef.group
                                subcategory = mappedDef.sub
                                manualCategoryOverride = false
                                account = if (h.account == "Credit Card") "Credit Card" else "Bank"
                                noteTxt = niceLabel
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.SurfaceAlt
                        ) {
                            Text(
                                text = "$niceLabel · ${h.amount.toInt()}",
                                fontSize = 12.sp,
                                color = TijoriColors.Text,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // 4. Connected Account Bar (Bank | Credit Card | Lending)
            if (type == "expense") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(TijoriColors.Bg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Bank", "Credit Card", "Lending").forEach { acc ->
                        val sel = account == acc
                        val isCc = acc == "Credit Card"
                        val bg = when {
                            sel && isCc -> TijoriColors.DueSoft
                            sel -> TijoriColors.AccentSoft
                            else -> TijoriColors.Bg
                        }
                        val bdr = when {
                            sel && isCc -> TijoriColors.DueBorder
                            sel -> TijoriColors.AccentBorder
                            else -> TijoriColors.Bg
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(bg)
                                .border(if (sel) 1.5.dp else 0.dp, bdr, RoundedCornerShape(11.dp))
                                .clickable { account = acc }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = acc,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                            )
                        }
                    }
                }
            }

            // Lending details
            if (type == "expense" && account == "Lending") {
                Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Bank", "Credit Card").forEach { s ->
                            val sel = sourceAcc == s
                            val isCc = s == "Credit Card"
                            Surface(
                                onClick = { sourceAcc = s },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text("From $s", fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = lendPerson,
                        onValueChange = { lendPerson = it },
                        placeholder = { Text("Who did you lend to?", color = TijoriColors.TextDim) },
                        singleLine = true,
                        shape = RoundedCornerShape(TijoriDimens.PillRadius),
                        colors = tijoriInputColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (knownPeople.isNotEmpty()) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            knownPeople.forEach { p ->
                                Surface(
                                    onClick = { lendPerson = p },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (lendPerson.equals(p, ignoreCase = true)) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt
                                ) {
                                    Text(p, fontSize = 12.sp, color = TijoriColors.Text, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Multi-Person Split Details
            if (type == "split") {
                val totalVal = evaluatedAmt ?: 0.0
                Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Bank", "Credit Card").forEach { s ->
                            val sel = sourceAcc == s
                            val isCc = s == "Credit Card"
                            Surface(
                                onClick = { sourceAcc = s },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text("Paid via $s", fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            onClick = {
                                if (totalVal > 0.0) {
                                    val count = 1 + splitPeople.size
                                    val each = round((totalVal / count) * 100.0) / 100.0
                                    val mine = round((totalVal - each * splitPeople.size) * 100.0) / 100.0
                                    myShareTxt = formatCleanNum(mine)
                                    for (i in splitPeople.indices) {
                                        splitPeople[i] = splitPeople[i].copy(amountTxt = formatCleanNum(each))
                                    }
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.SurfaceAlt
                        ) {
                            Text("Split equally", fontSize = 12.sp, color = TijoriColors.Text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                        Surface(
                            onClick = {
                                val mine = evaluateAmountExpr(myShareTxt) ?: 0.0
                                val filledFriendsSum = splitPeople.sumOf { evaluateAmountExpr(it.amountTxt) ?: 0.0 }
                                val rem = round((totalVal - mine - filledFriendsSum) * 100.0) / 100.0
                                if (rem > 0.5) {
                                    val emptyIndices = splitPeople.indices.filter { (evaluateAmountExpr(splitPeople[it].amountTxt) ?: 0.0) <= 0.0 }
                                    if (emptyIndices.isNotEmpty()) {
                                        val each = round((rem / emptyIndices.size) * 100.0) / 100.0
                                        emptyIndices.forEachIndexed { pos, idx ->
                                            val put = if (pos == emptyIndices.lastIndex) round((rem - each * (emptyIndices.size - 1)) * 100.0) / 100.0 else each
                                            splitPeople[idx] = splitPeople[idx].copy(amountTxt = formatCleanNum(max(0.0, put)))
                                        }
                                    } else {
                                        // All friends filled -> add remaining directly to Your share
                                        myShareTxt = formatCleanNum(round((mine + rem) * 100.0) / 100.0)
                                    }
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.SurfaceAlt
                        ) {
                            Text("Fill remainder", fontSize = 12.sp, color = TijoriColors.Text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                    }

                    val mySharePreview = formatAmountExprPreview(myShareTxt)
                    OutlinedTextField(
                        value = myShareTxt,
                        onValueChange = { myShareTxt = sanitizeAmountExprInput(it) },
                        label = { Text("Your share (Rs.)", fontSize = 11.sp) },
                        singleLine = true,
                        supportingText = if (mySharePreview != null) {
                            { Text(mySharePreview, style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent) }
                        } else null,
                        trailingIcon = {
                            val active = showCalcPad && calcTarget == "mine"
                            IconButton(onClick = { toggleCalcFor("mine") }) {
                                Icon(
                                    Icons.Rounded.Calculate,
                                    contentDescription = "Calculator for your share",
                                    tint = if (active) TijoriColors.Accent else TijoriColors.TextDim,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                        shape = RoundedCornerShape(TijoriDimens.PillRadius),
                        colors = tijoriInputColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) calcTarget = "mine" }
                    )

                    splitPeople.forEachIndexed { idx, sp ->
                        val personTarget = "friend_$idx"
                        val personPreview = formatAmountExprPreview(sp.amountTxt)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = sp.name,
                                    onValueChange = { v -> splitPeople[idx] = sp.copy(name = v) },
                                    placeholder = { Text("Friend ${idx + 1}", color = TijoriColors.TextDim, fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                                    colors = tijoriInputColors(),
                                    modifier = Modifier.weight(1.15f)
                                )
                                OutlinedTextField(
                                    value = sp.amountTxt,
                                    onValueChange = { v -> splitPeople[idx] = sp.copy(amountTxt = sanitizeAmountExprInput(v)) },
                                    placeholder = { Text("Rs.", color = TijoriColors.TextDim, fontSize = 13.sp) },
                                    singleLine = true,
                                    trailingIcon = {
                                        val active = showCalcPad && calcTarget == personTarget
                                        IconButton(onClick = { toggleCalcFor(personTarget) }, modifier = Modifier.size(30.dp)) {
                                            Icon(
                                                Icons.Rounded.Calculate,
                                                contentDescription = "Calculator for ${sp.name.ifBlank { "Friend ${idx + 1}" }}",
                                                tint = if (active) TijoriColors.Accent else TijoriColors.TextDim,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                                    colors = tijoriInputColors(),
                                    modifier = Modifier
                                        .weight(1.05f)
                                        .onFocusChanged { if (it.isFocused) calcTarget = personTarget }
                                )
                                if (splitPeople.size > 1) {
                                    IconButton(
                                        onClick = {
                                            splitPeople.removeAt(idx)
                                            if (calcTarget == personTarget) {
                                                calcTarget = "total"
                                                showCalcPad = false
                                            }
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove person", tint = TijoriColors.TextDim, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                            if (personPreview != null) {
                                Text(
                                    text = personPreview,
                                    style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = TijoriColors.Accent,
                                    modifier = Modifier.align(Alignment.End).padding(end = if (splitPeople.size > 1) 38.dp else 4.dp)
                                )
                            }
                        }
                    }

                    val splitCalcActive = calcTarget == "mine" || calcTarget.startsWith("friend_")
                    AnimatedVisibility(
                        visible = showCalcPad && splitCalcActive,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        AmountCalcKeypad(
                            targetLabel = getCalcTargetLabel(calcTarget),
                            currentValue = getCalcTargetValue(calcTarget),
                            onValueChange = { next -> setCalcTargetValue(calcTarget, next) },
                            onClose = { showCalcPad = false }
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = { splitPeople.add(SplitPersonInput()) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add person", fontSize = 12.5.sp, color = TijoriColors.Accent)
                        }
                        if (knownPeople.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                knownPeople.forEach { p ->
                                    Surface(
                                        onClick = {
                                            val emptyIdx = splitPeople.indexOfFirst { it.name.isBlank() }
                                            if (emptyIdx >= 0) splitPeople[emptyIdx] = splitPeople[emptyIdx].copy(name = p)
                                            else splitPeople.add(SplitPersonInput(name = p))
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TijoriColors.SurfaceAlt
                                    ) {
                                        Text(p, fontSize = 12.sp, color = TijoriColors.Text, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Edge-to-Edge Category Row + Compact Tap-to-Pick Subcategory Row
            if (!(type == "expense" && account == "Lending")) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(catMap.keys.toList()) { c ->
                        val sel = c == category
                        Surface(
                            onClick = {
                                category = c
                                subcategory = catMap[c]?.firstOrNull() ?: "Unsorted"
                                manualCategoryOverride = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                            modifier = if (sel) Modifier.border(1.5.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                        ) {
                            Text(
                                text = if (sel) "✓ $c" else c,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                val subs = catMap[category].orEmpty()
                if (subs.isNotEmpty()) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TijoriColors.SurfaceAlt)
                                .clickable { showSubPicker = !showSubPicker }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Subcategory", fontSize = 12.sp, color = TijoriColors.TextDim)
                                Text("·", fontSize = 12.sp, color = TijoriColors.TextDim)
                                Text(subcategory, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                            }
                            Icon(
                                imageVector = if (showSubPicker) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TijoriColors.TextDim,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        AnimatedVisibility(
                            visible = showSubPicker,
                            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                        ) {
                            FlowRow(
                                modifier = Modifier.padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                subs.forEach { s ->
                                    val sel = s == subcategory
                                    Surface(
                                        onClick = { subcategory = s; manualCategoryOverride = true; showSubPicker = false },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg,
                                        modifier = if (sel) Modifier.border(1.2.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                                    ) {
                                        Text(
                                            text = if (sel) "✓ $s" else s,
                                            fontSize = 12.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. Full-Width Single-Line Note Input
            OutlinedTextField(
                value = noteTxt,
                onValueChange = { noteTxt = it },
                placeholder = { Text("Description (add 'cash' for ATM cash, or 'ATM withdrawal')", color = TijoriColors.TextDim, fontSize = 12.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitForm() }),
                colors = tijoriInputColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )

            // 6b. Optional Main + Branch Item Breakdown Editor
            if ((type == "expense" || type == "split") && !(type == "expense" && account == "Lending")) {
                val expCats = remember { TijoriCategories.EXPENSE.keys.toList() }
                fun syncAmountFromBranches() {
                    val sum = round(branchItems.sumOf { evaluateAmountExpr(it.amountTxt) ?: 0.0 } * 100.0) / 100.0
                    if (sum > 0.0) amountTxt = formatCleanNum(sum)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TijoriColors.SurfaceAlt)
                            .clickable {
                                if (!showBranchesEditor && branchItems.isEmpty()) {
                                    val curAmt = evaluateAmountExpr(amountTxt) ?: 0.0
                                    if (curAmt > 0.0) {
                                        branchItems.add(
                                            EditableBranchInput(
                                                id = "b_${System.currentTimeMillis()}_0",
                                                note = noteTxt.trim().ifBlank { subcategory },
                                                amountTxt = formatCleanNum(curAmt),
                                                category = category,
                                                subcategory = subcategory,
                                                categoryId = CategoryEngine.findIdByDisplay(category, subcategory)
                                            )
                                        )
                                    }
                                    branchItems.add(
                                        EditableBranchInput(
                                            id = "b_${System.currentTimeMillis()}_1",
                                            note = "",
                                            amountTxt = "",
                                            category = category,
                                            subcategory = subcategory,
                                            categoryId = CategoryEngine.findIdByDisplay(category, subcategory)
                                        )
                                    )
                                }
                                showBranchesEditor = !showBranchesEditor
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (branchItems.isEmpty()) "Add item breakdown" else "Item breakdown (${branchItems.size})",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (branchItems.isEmpty()) TijoriColors.Text else TijoriColors.TextBright
                            )
                        }
                        Icon(
                            imageVector = if (showBranchesEditor) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = TijoriColors.TextDim,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = showBranchesEditor,
                        enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            branchItems.forEachIndexed { idx, bi ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(TijoriDimens.RowRadius))
                                        .background(TijoriColors.Bg)
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = bi.note,
                                            onValueChange = { v -> branchItems[idx] = bi.copy(note = v) },
                                            placeholder = { Text("Item name", fontSize = 12.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = tijoriInputColors(),
                                            modifier = Modifier.weight(1.45f)
                                        )
                                        val branchTarget = "branch_$idx"
                                        OutlinedTextField(
                                            value = bi.amountTxt,
                                            onValueChange = { raw ->
                                                val clean = sanitizeAmountExprInput(raw)
                                                branchItems[idx] = bi.copy(amountTxt = clean)
                                                syncAmountFromBranches()
                                            },
                                            placeholder = { Text("Rs.", fontSize = 12.sp) },
                                            trailingIcon = {
                                                val active = showCalcPad && calcTarget == branchTarget
                                                IconButton(onClick = { toggleCalcFor(branchTarget) }, modifier = Modifier.size(28.dp)) {
                                                    Icon(
                                                        Icons.Rounded.Calculate,
                                                        contentDescription = "Calculator for item",
                                                        tint = if (active) TijoriColors.Accent else TijoriColors.TextDim,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = tijoriInputColors(),
                                            modifier = Modifier
                                                .weight(0.95f)
                                                .onFocusChanged { if (it.isFocused) calcTarget = branchTarget }
                                        )
                                        IconButton(
                                            onClick = {
                                                branchItems.removeAt(idx)
                                                if (calcTarget == branchTarget) {
                                                    calcTarget = "total"
                                                    showCalcPad = false
                                                }
                                                if (branchItems.isEmpty()) showBranchesEditor = false
                                                else syncAmountFromBranches()
                                            },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove item", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    formatAmountExprPreview(bi.amountTxt)?.let { bPrev ->
                                        Text(
                                            text = bPrev,
                                            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                            color = TijoriColors.Accent,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        expCats.forEach { c ->
                                            val sel = bi.category == c
                                            Surface(
                                                onClick = {
                                                    val sub = TijoriCategories.EXPENSE[c]?.firstOrNull() ?: "Unsorted"
                                                    branchItems[idx] = bi.copy(
                                                        category = c,
                                                        subcategory = sub,
                                                        categoryId = CategoryEngine.findIdByDisplay(c, sub)
                                                    )
                                                },
                                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Surface
                                            ) {
                                                Text(
                                                    c,
                                                    fontSize = 11.5.sp,
                                                    color = if (sel) TijoriColors.Accent else TijoriColors.TextDim,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        branchItems.add(
                                            EditableBranchInput(
                                                id = "b_${System.currentTimeMillis()}_${branchItems.size}",
                                                note = "",
                                                amountTxt = "",
                                                category = category,
                                                subcategory = subcategory,
                                                categoryId = CategoryEngine.findIdByDisplay(category, subcategory)
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add item", fontSize = 12.5.sp, color = TijoriColors.Accent, fontWeight = FontWeight.SemiBold)
                                }
                                if (branchItems.isNotEmpty()) {
                                    val sumNow = branchItems.sumOf { evaluateAmountExpr(it.amountTxt) ?: 0.0 }
                                    Text(
                                        "Total: ${fmtRs(sumNow, false)}",
                                        style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                        color = TijoriColors.TextDim
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = showCalcPad && calcTarget.startsWith("branch_"),
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                AmountCalcKeypad(
                                    targetLabel = getCalcTargetLabel(calcTarget),
                                    currentValue = getCalcTargetValue(calcTarget),
                                    onValueChange = { next -> setCalcTargetValue(calcTarget, next) },
                                    onClose = { showCalcPad = false }
                                )
                            }
                        }
                    }
                }
            }

            // 7. Quick Date Chips (Today | Yesterday | Pick date) -> Native Material 3 Calendar
            val todayStr = todayIso()
            val yestStr = LocalDate.now().minusDays(1).toString()
            val isCustomDate = dateTxt != todayStr && dateTxt != yestStr
            val customLabel = remember(dateTxt) {
                try {
                    LocalDate.parse(dateTxt).format(DateTimeFormatter.ofPattern("d MMM", Locale.US))
                } catch (ignored: Exception) { dateTxt }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(todayStr, "Today", dateTxt == todayStr),
                    Triple(yestStr, "Yesterday", dateTxt == yestStr)
                ).forEach { (iso, lbl, sel) ->
                    Surface(
                        onClick = { dateTxt = iso },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) TijoriColors.SegActive else TijoriColors.SurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (sel) Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp)) else Modifier)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = lbl,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                            )
                        }
                    }
                }
                Surface(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isCustomDate) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                    modifier = Modifier
                        .weight(1.1f)
                        .then(if (isCustomDate) Modifier.border(1.5.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = if (isCustomDate) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isCustomDate) customLabel else "Pick date",
                            fontSize = 12.5.sp,
                            fontWeight = if (isCustomDate) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCustomDate) TijoriColors.TextBright else TijoriColors.TextDim
                        )
                    }
                }
            }

            // 8. Clean Primary Save Button
            Button(
                onClick = { submitForm() },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TijoriColors.AccentSolid,
                    contentColor = TijoriColors.TextBright
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(52.dp)
            ) {
                Text(
                    text = if (editing != null) "Save changes" else "Save entry",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = remember(dateTxt) {
            try {
                LocalDate.parse(dateTxt).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            } catch (ignored: Exception) {
                System.currentTimeMillis()
            }
        }
        val dpState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dpState.selectedDateMillis?.let { ms ->
                        dateTxt = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showDatePicker = false
                }) {
                    Text("OK", color = TijoriColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = TijoriColors.TextDim)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = TijoriColors.Surface)
        ) {
            DatePicker(
                state = dpState,
                colors = DatePickerDefaults.colors(
                    containerColor = TijoriColors.Surface,
                    selectedDayContainerColor = TijoriColors.AccentSolid,
                    selectedDayContentColor = TijoriColors.TextBright,
                    todayDateBorderColor = TijoriColors.Accent,
                    todayContentColor = TijoriColors.Accent
                )
            )
        }
    }
}

/* ── Scanned Receipt Review Sheet ── */
@Composable
fun ReceiptReviewSheet(
    vm: TijoriViewModel,
    receipt: QueuedReceipt
) {
    val entries by vm.entries.collectAsState()
    val knownPeople = remember(entries) { FinanceEngine.computePeopleSummaries(entries).map { it.name }.take(8) }
    val recentMains = remember(entries) {
        val cutoff = java.time.LocalDate.now().minusDays(14).toString()
        entries.filter { (it.type == "expense" || it.type == "split") && it.date >= cutoff }.take(12)
    }
    val items = remember(receipt.id) { mutableStateListOf<QueuedReceiptItem>().apply { addAll(receipt.items) } }
    var targetMainId by remember(receipt.id) { mutableStateOf<String?>(null) }
    val selectedMain = remember(targetMainId, recentMains) { recentMains.find { it.id == targetMainId } }
    var account by remember(receipt.id) { mutableStateOf("Bank") }
    var extraNote by remember(receipt.id) { mutableStateOf(receipt.vendor) }
    var isSplit by remember(receipt.id) { mutableStateOf(false) }
    var splitPerson by remember(receipt.id) { mutableStateOf("") }
    var yourShareTxt by remember(receipt.id) { mutableStateOf("") }

    val thumbBmp = rememberThumbnailBitmap(receipt.imagePath)
    val liveBranchSum = items.sumOf { it.amount }
    val liveTotal = if (selectedMain != null) selectedMain.amount + liveBranchSum else liveBranchSum
    val expCats = remember { TijoriCategories.EXPENSE.keys.toList() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { vm.closeReceiptReview() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Scanned · ${receipt.modelUsed.ifBlank { "AI" }} · Final prices",
                        fontSize = 11.5.sp,
                        color = TijoriColors.Accent,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        selectedMain?.note?.ifBlank { receipt.vendor } ?: receipt.vendor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.TextBright
                    )
                }
                Surface(shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.AccentSoft) {
                    Text(
                        fmtRs(liveTotal),
                        style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                        color = TijoriColors.TextBright,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (thumbBmp != null) {
                Image(
                    bitmap = thumbBmp,
                    contentDescription = "Receipt photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            // Link to Main Shopping picker (Create New vs Attach to existing recent purchase)
            if (recentMains.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Main shopping", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val newSel = targetMainId == null
                        Surface(
                            onClick = { targetMainId = null },
                            shape = RoundedCornerShape(TijoriDimens.FullPill),
                            color = if (newSel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                            modifier = if (newSel) Modifier.border(1.2.dp, TijoriColors.AccentBorder, RoundedCornerShape(TijoriDimens.FullPill)) else Modifier
                        ) {
                            Text(
                                "+ New Main",
                                fontSize = 12.sp,
                                fontWeight = if (newSel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (newSel) TijoriColors.TextBright else TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                        recentMains.forEach { m ->
                            val sel = targetMainId == m.id
                            Surface(
                                onClick = {
                                    targetMainId = m.id
                                    account = m.account
                                    isSplit = false
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                                modifier = if (sel) Modifier.border(1.2.dp, TijoriColors.AccentBorder, RoundedCornerShape(TijoriDimens.FullPill)) else Modifier
                            ) {
                                Text(
                                    "${m.note.take(18)} · ${fmtRs(m.amount, false)}",
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Account selector sits on MAIN only
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Bank", "Credit Card", AtmCashEngine.ACCOUNT_ATM_CASH).forEach { acc ->
                    val sel = account == acc
                    val isCc = acc == "Credit Card"
                    val label = if (acc == AtmCashEngine.ACCOUNT_ATM_CASH) "Cash" else acc
                    Surface(
                        onClick = { account = acc },
                        shape = RoundedCornerShape(TijoriDimens.FullPill),
                        color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(TijoriDimens.FullPill)) else Modifier)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(label, fontSize = 12.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                        }
                    }
                }
            }

            if (selectedMain == null) {
                OutlinedTextField(
                    value = extraNote,
                    onValueChange = { extraNote = it },
                    label = { Text("Main title / store", fontSize = 11.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(TijoriDimens.PillRadius),
                    colors = tijoriInputColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Branches (${items.size}) · ${fmtRs(liveBranchSum, false)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                Text(
                    "+ Add item",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Accent,
                    modifier = Modifier.clickable {
                        items.add(QueuedReceiptItem(note = "", amount = 0.0, category = receipt.category, subcategory = receipt.subcategory, date = receipt.date))
                    }.padding(4.dp)
                )
            }

            items.forEachIndexed { idx, it ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TijoriDimens.RowRadius))
                        .background(TijoriColors.Bg)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = it.note,
                            onValueChange = { v -> items[idx] = it.copy(note = v) },
                            placeholder = { Text("Item name", fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = tijoriInputColors(),
                            modifier = Modifier.weight(1.45f)
                        )
                        OutlinedTextField(
                            value = if (it.amount == 0.0) "" else formatCleanNum(it.amount),
                            onValueChange = { v -> items[idx] = it.copy(amount = v.toDoubleOrNull() ?: 0.0) },
                            placeholder = { Text("Rs.", fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = tijoriInputColors(),
                            modifier = Modifier.weight(0.75f)
                        )
                        if (items.size > 1) {
                            IconButton(onClick = { items.removeAt(idx) }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        expCats.forEach { c ->
                            val sel = it.category == c
                            Surface(
                                onClick = {
                                    items[idx] = it.copy(
                                        category = c,
                                        subcategory = TijoriCategories.EXPENSE[c]?.firstOrNull() ?: "Unsorted"
                                    )
                                },
                                shape = RoundedCornerShape(TijoriDimens.FullPill),
                                color = if (sel) TijoriColors.AccentSoft else TijoriColors.Surface
                            ) {
                                Text(c, fontSize = 11.5.sp, color = if (sel) TijoriColors.Accent else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }

            if (selectedMain == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Split this bill with someone", fontSize = 13.5.sp, color = TijoriColors.Text)
                    Switch(
                        checked = isSplit,
                        onCheckedChange = {
                            isSplit = it
                            if (it && yourShareTxt.isBlank() && liveBranchSum > 0) {
                                yourShareTxt = formatCleanNum(round((liveBranchSum / 2.0) * 100.0) / 100.0)
                            }
                        }
                    )
                }

                if (isSplit) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (knownPeople.isNotEmpty()) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                knownPeople.forEach { p ->
                                    val sel = splitPerson.equals(p, ignoreCase = true)
                                    Surface(
                                        onClick = { splitPerson = p },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (sel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                                        modifier = if (sel) Modifier.border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                                    ) {
                                        Text(p, fontSize = 12.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                    }
                                }
                            }
                        }
                        val sharePreview = formatAmountExprPreview(yourShareTxt)
                        var showReceiptShareCalc by remember { mutableStateOf(false) }
                        val receiptFocus = LocalFocusManager.current
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = splitPerson,
                                onValueChange = { splitPerson = it },
                                label = { Text("Person", fontSize = 11.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                                colors = tijoriInputColors(),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = yourShareTxt,
                                onValueChange = { yourShareTxt = sanitizeAmountExprInput(it) },
                                label = { Text("Your share", fontSize = 11.5.sp) },
                                supportingText = if (sharePreview != null) {
                                    { Text(sharePreview, style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent) }
                                } else null,
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            showReceiptShareCalc = !showReceiptShareCalc
                                            if (showReceiptShareCalc) try { receiptFocus.clearFocus() } catch (ignored: Exception) {}
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Calculate,
                                            contentDescription = "Calculator for your share",
                                            tint = if (showReceiptShareCalc) TijoriColors.Accent else TijoriColors.TextDim,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                                colors = tijoriInputColors(),
                                modifier = Modifier.weight(1.1f)
                            )
                        }
                        AmountCalcOperatorStrip(
                            currentValue = yourShareTxt,
                            isPadOpen = showReceiptShareCalc,
                            onTogglePad = {
                                showReceiptShareCalc = !showReceiptShareCalc
                                if (showReceiptShareCalc) try { receiptFocus.clearFocus() } catch (ignored: Exception) {}
                            },
                            onValueChange = { yourShareTxt = sanitizeAmountExprInput(it) }
                        )
                        AnimatedVisibility(
                            visible = showReceiptShareCalc,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            AmountCalcKeypad(
                                targetLabel = "Your share",
                                currentValue = yourShareTxt,
                                onValueChange = { yourShareTxt = sanitizeAmountExprInput(it) },
                                onClose = { showReceiptShareCalc = false }
                            )
                        }
                    }
                }
            }

            val receiptView = LocalView.current
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        TijoriHaptics.reject(receiptView)
                        vm.discardReceipt(receipt.id)
                    },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    modifier = Modifier.weight(0.7f).height(50.dp)
                ) {
                    Text("Discard", color = TijoriColors.Due)
                }
                Button(
                    onClick = {
                        TijoriHaptics.confirm(receiptView)
                        val groceryItems = items
                            .filter { it.category == "Home food" || it.category == "Groceries" }
                            .map { it.note to it.amount }
                        val receiptDate = items.firstOrNull()?.date ?: todayIso()
                        vm.commitReceipt(
                            receiptId = receipt.id,
                            items = items.toList(),
                            account = account,
                            extraNote = extraNote,
                            splitPerson = if (selectedMain == null && isSplit) splitPerson.trim() else null,
                            yourShare = if (selectedMain == null && isSplit) evaluateAmountExpr(yourShareTxt) else null,
                            targetMainEntryId = targetMainId
                        )
                        if (groceryItems.isNotEmpty()) {
                            vm.restockFromReceiptItemsWithPrices(groceryItems, date = receiptDate)
                        }
                    },
                    shape = RoundedCornerShape(TijoriDimens.FullPill),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                    modifier = Modifier.weight(1.3f).height(50.dp)
                ) {
                    Text(
                        when {
                            selectedMain != null -> "Add to Main (${items.size})"
                            isSplit -> "Log split"
                            else -> "Save Main (${items.size} item${if (items.size > 1) "s" else ""})"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/* ── Pay Credit Card Bill Sheet ── */
@Composable
fun PayCreditCardSheet(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val summary = remember(entries) { FinanceEngine.computeSummary(entries) }
    val unpaid = remember(entries) { FinanceEngine.computeUnpaidCcItems(entries) }
    var payAmtTxt by remember { mutableStateOf(if (summary.ccDue > 0) summary.ccDue.toInt().toString() else "") }
    var noteTxt by remember { mutableStateOf("Credit card bill payment") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun submitPay() {
        val v = payAmtTxt.toDoubleOrNull() ?: 0.0
        if (v > 0) vm.payCreditCard(v, noteTxt.trim())
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closePayCc() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Settle Credit Card", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
            Text(
                "Current CC due: ${fmtRs(summary.ccDue)} · Bank: ${fmtRs(summary.bank)}",
                fontSize = 12.5.sp,
                color = TijoriColors.TextDim
            )

            val p = max(0.0, payAmtTxt.toDoubleOrNull() ?: 0.0)
            val nextBank = summary.bank - p
            val nextCc = max(0.0, summary.ccDue - p)

            OutlinedTextField(
                value = payAmtTxt,
                onValueChange = { payAmtTxt = it },
                label = { Text("Payment amount (Rs.)", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                colors = tijoriInputColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "After payment → Bank ${fmtRs(nextBank)} · CC due ${fmtRs(nextCc)}",
                fontSize = 12.sp,
                color = TijoriColors.Accent
            )

            OutlinedTextField(
                value = noteTxt,
                onValueChange = { noteTxt = it },
                label = { Text("Note", fontSize = 12.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitPay() }),
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                colors = tijoriInputColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { submitPay() },
                enabled = (payAmtTxt.toDoubleOrNull() ?: 0.0) > 0,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Pay from Bank", fontWeight = FontWeight.SemiBold)
            }

            if (unpaid.isNotEmpty()) {
                HorizontalDivider(color = TijoriColors.Hairline)
                Text("Unpaid CC charges (${unpaid.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Text)
                unpaid.forEach { u ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(u.note, fontSize = 13.sp, color = TijoriColors.Text)
                            Text("${u.date} · ${u.category}", fontSize = 11.sp, color = TijoriColors.TextDim)
                        }
                        Text(fmtRs(u.amount), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Due)
                    }
                }
            }
        }
    }
}

/* ── Reconcile Bank / CC Balance Sheet ── */
@Composable
fun ReconcileSheet(vm: TijoriViewModel) {
    val entries by vm.entries.collectAsState()
    val (bankBal, ccRaw) = remember(entries) { FinanceEngine.computeRawBalances(entries) }
    val ccDue = if (ccRaw < -0.5) abs(ccRaw) else 0.0

    var target by remember { mutableStateOf("Bank") }
    var actualTxt by remember(target) {
        mutableStateOf(if (target == "Bank") bankBal.toInt().toString() else ccDue.toInt().toString())
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun submitRecon() {
        val v = actualTxt.toDoubleOrNull() ?: return
        val diff = if (target == "Bank") v - bankBal else -abs(v) - ccRaw
        if (abs(diff) < 1.0) {
            vm.showMessage("Already matches!")
            vm.closeReconcile()
            return
        }
        vm.reconcileBalance(target, diff, "Balance adjustment ($target)")
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeReconcile() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Adjust balance", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
            Text(
                "Enter your real Bank balance or CC bill due so Tijori stays aligned without affecting spend reports.",
                fontSize = 12.5.sp,
                color = TijoriColors.TextDim
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Bank", "Credit Card").forEach { acc ->
                    val sel = target == acc
                    val isCc = acc == "Credit Card"
                    Surface(
                        onClick = { target = acc },
                        shape = RoundedCornerShape(999.dp),
                        color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Text(acc, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = actualTxt,
                onValueChange = { actualTxt = it },
                label = { Text(if (target == "Bank") "Actual Bank balance (Rs.)" else "Actual CC bill due (Rs.)", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitRecon() }),
                singleLine = true,
                shape = RoundedCornerShape(TijoriDimens.PillRadius),
                colors = tijoriInputColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { submitRecon() },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Apply adjustment", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/* ── AI Natural-Language Log & Chat Sheet ── */
@Composable
fun AiChatSheet(vm: TijoriViewModel) {
    val result by vm.aiChatResult.collectAsState()
    val loading by vm.aiChatLoading.collectAsState()
    val allEntries by vm.entries.collectAsState()
    var q by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun submitQuery() {
        val txt = q.trim()
        if (txt.isNotBlank() && !loading) {
            vm.sendAiCommand(txt)
            q = ""
        }
    }

    ModalBottomSheet(
        onDismissRequest = { vm.closeAiChat() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Tijori AI", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    Text("Type spending to log, or ask any question", fontSize = 12.sp, color = TijoriColors.TextDim)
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
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Text(prompt, fontSize = 12.sp, color = TijoriColors.Text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitQuery() }),
                    colors = tijoriInputColors(),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { submitQuery() },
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
                        r.type == "complete" && r.data != null -> {
                            val d = r.data
                            var chosenAcc by remember(r) { mutableStateOf(if (d.account == "Credit Card") "Credit Card" else "Bank") }
                            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(r.message.ifBlank { "Ready to log" }, fontSize = 13.sp, color = TijoriColors.Text, modifier = Modifier.weight(1f))
                                        if (r.model.isNotBlank()) Text(r.model, fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(d.note.ifBlank { d.category }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                            Text(
                                                buildString {
                                                    append("${d.type.replaceFirstChar { it.uppercase() }} · ${d.category}")
                                                    if (d.person.isNotBlank()) append(" · ${d.person}")
                                                    append(" · ${d.date}")
                                                },
                                                fontSize = 11.5.sp,
                                                color = TijoriColors.TextDim
                                            )
                                        }
                                        Text(fmtRs(d.amount), style = TabularNumStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Accent)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Bank", "Credit Card").forEach { acc ->
                                            val sel = chosenAcc == acc
                                            val isCc = acc == "Credit Card"
                                            Surface(
                                                onClick = { chosenAcc = acc },
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                                            ) {
                                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                    Text(acc, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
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
                                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                            modifier = Modifier.weight(1.4f).height(46.dp)
                                        ) {
                                            Text("Log ${fmtRs(d.amount)}", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        r.type == "multi" && r.entries.isNotEmpty() -> {
                            val multiItems = remember(r) { mutableStateListOf<AiParsedEntry>().apply { addAll(r.entries) } }
                            var chosenAcc by remember(r) {
                                mutableStateOf(if (r.entries.firstOrNull()?.account == "Credit Card") "Credit Card" else "Bank")
                            }
                            val liveTotal = multiItems.sumOf { it.amount }
                            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(r.message.ifBlank { "Review ${multiItems.size} items" }, fontSize = 13.sp, color = TijoriColors.Text)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Bank", "Credit Card").forEach { acc ->
                                            val sel = chosenAcc == acc
                                            val isCc = acc == "Credit Card"
                                            Surface(
                                                onClick = { chosenAcc = acc },
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (sel) (if (isCc) TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(if (sel) Modifier.border(1.5.dp, if (isCc) TijoriColors.DueBorder else TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier)
                                            ) {
                                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                    Text(acc, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                                                }
                                            }
                                        }
                                    }
                                    multiItems.forEachIndexed { idx, item ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedTextField(
                                                value = item.note,
                                                onValueChange = { v -> multiItems[idx] = item.copy(note = v) },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = tijoriInputColors(),
                                                modifier = Modifier.weight(1.4f)
                                            )
                                            OutlinedTextField(
                                                value = formatCleanNum(item.amount),
                                                onValueChange = { v -> multiItems[idx] = item.copy(amount = v.toDoubleOrNull() ?: 0.0) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = tijoriInputColors(),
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
                                        Text(fmtRs(liveTotal), style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.TextBright)
                                    }
                                    Button(
                                        onClick = { vm.logAiParsedEntries(multiItems.toList(), chosenAcc) },
                                        enabled = multiItems.any { it.amount > 0.0 },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text("Log ${multiItems.size} items", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        r.type == "action" && r.action == "delete_last" && r.targetId.isNotBlank() -> {
                            val target = allEntries.find { it.id == r.targetId }
                            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(r.message.ifBlank { "Delete this entry?" }, fontSize = 13.5.sp, color = TijoriColors.Text)
                                    if (target != null) {
                                        Text("${target.note.ifBlank { target.category }} · ${fmtRs(target.amount)} (${target.date})", fontSize = 12.5.sp, color = TijoriColors.TextDim)
                                    }
                                    Button(
                                        onClick = {
                                            vm.deleteEntry(r.targetId)
                                            vm.clearAiResult()
                                            vm.closeAiChat()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.DueSolid, contentColor = TijoriColors.TextBright),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Text("Confirm delete", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        r.type == "clarify" -> {
                            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (r.message.isNotBlank()) Text(r.message, fontSize = 13.5.sp, color = TijoriColors.Text)
                                    if (r.question.isNotBlank()) Text(r.question, fontSize = 13.sp, color = TijoriColors.TextDim)
                                    if (r.suggestions.isNotEmpty()) {
                                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            r.suggestions.forEach { sug ->
                                                Surface(
                                                    onClick = { vm.sendAiCommand(sug) },
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = TijoriColors.AccentSoft,
                                                    modifier = Modifier.border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp))
                                                ) {
                                                    Text(sug, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(r.message.ifBlank { r.question }, fontSize = 13.5.sp, lineHeight = 20.sp, color = TijoriColors.Text)
                                    if (r.model.isNotBlank()) Text("via ${r.model}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ── Security (PIN + Fingerprint) & AI Keys / Auto-Analyst Sheet ── */
@Composable
fun SecurityAndAiSettingsSheet(vm: TijoriViewModel) {
    val sec = vm.repo.security
    var lockEnabled by remember { mutableStateOf(sec.isLockEnabled()) }
    var bioEnabled by remember { mutableStateOf(sec.isBiometricEnabled()) }
    var hasPin by remember { mutableStateOf(sec.hasPin()) }
    var newPinTxt by remember { mutableStateOf("") }

    val apiKeys by vm.apiKeys.collectAsState()
    val isRegen by vm.isRegeneratingInsight.collectAsState()
    val lastAuto = remember { vm.repo.getLastAutoInsightTimestamp() }
    val clipboard = LocalClipboardManager.current
    var showAddKeyDialog by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<ApiKeyEntry?>(null) }
    val revealedIds = remember { mutableStateListOf<String>() }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { vm.closeSettings() },
        sheetState = sheetState,
        containerColor = TijoriColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Security & AI Engine", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)

            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Lock (PIN + Fingerprint)", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text("30s background grace · Widgets stay fast", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                        Switch(
                            checked = lockEnabled,
                            onCheckedChange = { on ->
                                if (on && !hasPin) {
                                    vm.showMessage("Set a 4-digit PIN below first")
                                } else {
                                    lockEnabled = on
                                    sec.setLockEnabled(on)
                                    vm.showMessage(if (on) "App Lock enabled" else "App Lock disabled")
                                }
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newPinTxt,
                            onValueChange = { raw -> newPinTxt = raw.filter { it.isDigit() }.take(4) },
                            placeholder = { Text(if (hasPin) "Change 4-digit PIN" else "Set 4-digit PIN", color = TijoriColors.TextDim, fontSize = 13.sp) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(12.dp),
                            colors = tijoriInputColors(),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (newPinTxt.length == 4) {
                                    sec.setPin(newPinTxt)
                                    hasPin = true
                                    lockEnabled = true
                                    newPinTxt = ""
                                    vm.showMessage("PIN saved & App Lock enabled")
                                }
                            },
                            enabled = newPinTxt.length == 4,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright)
                        ) {
                            Text("Save PIN", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Unlock with Fingerprint / Face", fontSize = 13.sp, color = TijoriColors.Text)
                        Switch(
                            checked = bioEnabled,
                            onCheckedChange = {
                                bioEnabled = it
                                sec.setBiometricEnabled(it)
                            }
                        )
                    }
                }
            }

            // Unified Unlimited API Keys Vault (Firestore-Synced)
            Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                val ctx = LocalContext.current
                val pm = remember { ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager }
                var isUnrestricted by remember { mutableStateOf(pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true) }
                val lastDiag = remember(isRegen) { vm.repo.getLastAiDiagnostic() }
                val kDiag = remember { vm.repo.getLastKitchenDiagnostic() }
                val poolSummary = remember(apiKeys) { AiClient.getUnifiedKeyPoolSummary() }
                val latestPlanModel = remember { vm.kitchen.value.mealPlan?.model.orEmpty() }

                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Unlimited API Keys", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text("Firestore-synced · $poolSummary", fontSize = 11.5.sp, color = TijoriColors.Accent)
                        }
                        Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.KitchenSoft) {
                            Text(
                                "FLAGSHIP ACTIVE",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TijoriColors.KitchenAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        "• Image & audio (Kitchen Chat / Pantry): Gemini only (helium → hydrogen → neon)\n• Text Kitchen plans & Chat: Flagship Gemini → OpenRouter → xAI\n• Routine Finance sorting: Flash-Lite (preserves flagship quota)",
                        fontSize = 11.5.sp,
                        lineHeight = 16.5.sp,
                        color = TijoriColors.TextDim
                    )

                    if (apiKeys.isEmpty()) {
                        Surface(shape = RoundedCornerShape(12.dp), color = TijoriColors.SurfaceAlt, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "No custom keys saved yet — using built-in default fallback. Tap + Add API Key to pool your own keys.",
                                fontSize = 11.5.sp,
                                color = TijoriColors.TextDim,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        apiKeys.forEach { entry ->
                            val isRevealed = entry.id in revealedIds
                            val masked = if (entry.apiKey.length <= 6) "••••••" else "••••••••${entry.apiKey.takeLast(4)}"
                            val provColor = when (entry.provider) {
                                ApiProvider.GEMINI -> TijoriColors.Free
                                ApiProvider.OPENROUTER -> TijoriColors.Owed
                                ApiProvider.XAI -> TijoriColors.KitchenAccent
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = TijoriColors.SurfaceAlt,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (entry.enabled) TijoriColors.Hairline else TijoriColors.Bg,
                                        RoundedCornerShape(14.dp)
                                    )
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Surface(shape = RoundedCornerShape(6.dp), color = provColor.copy(alpha = 0.16f)) {
                                                Text(
                                                    entry.provider.shortTag,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = provColor,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(
                                                entry.label,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (entry.enabled) TijoriColors.TextBright else TijoriColors.TextDim,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Switch(
                                            checked = entry.enabled,
                                            onCheckedChange = { vm.toggleApiKeyEnabled(entry.id) }
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            if (isRevealed) entry.apiKey else masked,
                                            fontSize = 11.5.sp,
                                            color = TijoriColors.TextDim,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            IconButton(
                                                onClick = {
                                                    if (isRevealed) revealedIds.remove(entry.id) else revealedIds.add(entry.id)
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    if (isRevealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "Reveal key",
                                                    tint = TijoriColors.TextDim,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(entry.apiKey))
                                                    vm.showMessage("Copied ${entry.label}")
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy key", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    editingKey = entry
                                                    showAddKeyDialog = true
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = "Edit key", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                            }
                                            IconButton(
                                                onClick = { vm.deleteApiKey(entry.id) },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete key", tint = TijoriColors.Due, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                editingKey = null
                                showAddKeyDialog = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg),
                            modifier = Modifier.weight(1.2f).height(44.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add API Key", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { vm.runAutoInsightCheckNow() },
                            enabled = !isRegen,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(0.8f).height(44.dp)
                        ) {
                            Text(if (isRegen) "Running…" else "Run CA AI", fontSize = 12.sp, color = TijoriColors.Text, maxLines = 1)
                        }
                    }

                    Surface(
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${ctx.packageName}")
                                }
                                ctx.startActivity(intent)
                            } catch (ignored: Exception) {
                                try {
                                    ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                } catch (ignored2: Exception) {}
                            }
                            isUnrestricted = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isUnrestricted) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isUnrestricted) TijoriColors.AccentBorder else TijoriColors.Hairline,
                                RoundedCornerShape(12.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isUnrestricted) "Background auto-run: Unrestricted ✓" else "Allow unrestricted background run",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TijoriColors.TextBright
                                )
                                Text(
                                    text = "8:30 PM daily SMS/CA + Saturday 7:30 PM tally + 27th monthly CC",
                                    fontSize = 11.sp,
                                    color = TijoriColors.TextDim
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (isUnrestricted) TijoriColors.Accent else TijoriColors.TextDim,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (latestPlanModel.isNotBlank()) {
                        Text("Latest Kitchen AI model: $latestPlanModel", fontSize = 11.sp, color = TijoriColors.KitchenAccent)
                    }
                    if (kDiag.isNotBlank()) {
                        Text("Last Kitchen status: $kDiag", fontSize = 10.5.sp, color = TijoriColors.TextDim)
                    }
                    if (lastDiag.isNotBlank()) {
                        Text("Last Finance CA status: $lastDiag", fontSize = 10.5.sp, color = TijoriColors.TextDim)
                    }
                    if (lastAuto.isNotBlank()) {
                        Text("Last auto-analysis: ${lastAuto.take(16).replace("T", " ")} UTC", fontSize = 10.5.sp, color = TijoriColors.TextDim)
                    }
                }
            }
        }
    }

    if (showAddKeyDialog) {
        val init = editingKey
        var labelTxt by remember(init) { mutableStateOf(init?.label.orEmpty()) }
        var provider by remember(init) { mutableStateOf(init?.provider ?: ApiProvider.GEMINI) }
        var keyTxt by remember(init) { mutableStateOf(init?.apiKey.orEmpty()) }
        var showRaw by remember(init) { mutableStateOf(init == null) }

        AlertDialog(
            onDismissRequest = { showAddKeyDialog = false },
            containerColor = TijoriColors.Surface,
            title = { Text(if (init == null) "Add API Key" else "Edit API Key", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        ApiProvider.values().forEach { p ->
                            val selected = provider == p
                            FilterChip(
                                selected = selected,
                                onClick = { provider = p },
                                label = { Text(p.displayName, fontSize = 11.sp, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TijoriColors.AccentSoft,
                                    selectedLabelColor = TijoriColors.Accent
                                )
                            )
                        }
                    }
                    OutlinedTextField(
                        value = labelTxt,
                        onValueChange = { labelTxt = it },
                        label = { Text("Label", fontSize = 11.sp) },
                        placeholder = { Text("e.g. Gemini Personal 1", color = TijoriColors.TextDim, fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = tijoriInputColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keyTxt,
                        onValueChange = { keyTxt = it },
                        label = { Text("API Key", fontSize = 11.sp) },
                        placeholder = {
                            Text(
                                when (provider) {
                                    ApiProvider.GEMINI -> "AIzaSy... or AQ...."
                                    ApiProvider.OPENROUTER -> "sk-or-..."
                                    ApiProvider.XAI -> "xai-..."
                                },
                                color = TijoriColors.TextDim,
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showRaw) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showRaw = !showRaw }) {
                                Icon(
                                    if (showRaw) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Toggle visibility",
                                    tint = TijoriColors.TextDim
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = tijoriInputColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        if (provider == ApiProvider.GEMINI) "Supports text, photo & Nepali-English voice audio."
                        else "Text-only fallback (never used when image/audio is attached).",
                        fontSize = 11.sp,
                        color = TijoriColors.TextDim
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (keyTxt.isNotBlank()) {
                            vm.addOrUpdateApiKey(
                                ApiKeyEntry(
                                    id = init?.id.orEmpty(),
                                    label = labelTxt.trim().ifBlank { "${provider.displayName} ${apiKeys.size + 1}" },
                                    provider = provider,
                                    apiKey = keyTxt.trim(),
                                    enabled = init?.enabled ?: true
                                )
                            )
                            showAddKeyDialog = false
                        }
                    },
                    enabled = keyTxt.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.Free, contentColor = TijoriColors.Bg)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddKeyDialog = false }) {
                    Text("Cancel", color = TijoriColors.TextDim)
                }
            }
        )
    }
}

@Composable
private fun tijoriInputColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = TijoriColors.SurfaceAlt,
    unfocusedContainerColor = TijoriColors.SurfaceAlt,
    focusedBorderColor = TijoriColors.AccentBorder,
    unfocusedBorderColor = TijoriColors.Hairline,
    focusedTextColor = TijoriColors.TextBright,
    unfocusedTextColor = TijoriColors.Text,
    focusedLabelColor = TijoriColors.Accent,
    unfocusedLabelColor = TijoriColors.TextDim
)

private fun formatCleanNum(v: Double): String {
    return if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v)
}
