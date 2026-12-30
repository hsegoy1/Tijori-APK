@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import com.tijori.app.data.*
import com.tijori.app.ui.AppLockOverlay
import com.tijori.app.ui.TabularNumStyle
import com.tijori.app.ui.TijoriColors
import com.tijori.app.ui.TijoriHaptics
import com.tijori.app.ui.TijoriTheme
import kotlinx.coroutines.launch
import java.io.File

class QuickOverlayActivity : FragmentActivity() {
    private lateinit var repo: TijoriRepository
    private var pendingCameraFile: File? = null
    private var spokenPhrase by mutableStateOf<String?>(null)
    private var isLockedState by mutableStateOf(false)
    private var suppressNextRelock = false
    private var pendingAutoVoice = false

    private val requestCameraPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show()
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null && file.exists() && file.length() > 0) {
            repo.enqueueOfflineReceipt(file.absolutePath)
            Toast.makeText(this, "Receipt saved — scanning automatically", Toast.LENGTH_SHORT).show()
            finish()
        } else {
            file?.delete()
        }
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            spokenPhrase = spoken
        }
    }

    private fun startVoiceCapture() {
        try {
            suppressNextRelock = true
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say amount & item (e.g. 250 petrol bank, 180 momo cash)")
            }
            voiceLauncher.launch(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Voice input unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }

    private val pickGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val path = copyUriToReceipts(uri)
            if (path != null) {
                repo.enqueueOfflineReceipt(path)
                Toast.makeText(this, "Receipt queued — scanning automatically", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                Toast.makeText(this, "Could not read photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        repo = TijoriRepository.get(this)
        val initialMode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_ENTRY
        pendingAutoVoice = intent?.getBooleanExtra(EXTRA_AUTO_VOICE, false) == true

        if (repo.security.isLockEnabled() && repo.security.shouldRelockAfterBackground()) {
            isLockedState = true
        }

        setContent {
            TijoriTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!isLockedState) {
                        LaunchedEffect(pendingAutoVoice) {
                            if (pendingAutoVoice) {
                                pendingAutoVoice = false
                                startVoiceCapture()
                            }
                        }
                        FloatingQuickCardRoot(
                            repo = repo,
                            initialMode = initialMode,
                            spokenPhrase = spokenPhrase,
                            onConsumeSpoken = { spokenPhrase = null },
                            onVoiceClick = { startVoiceCapture() },
                            onCameraClick = { startCamera() },
                            onGalleryClick = {
                                suppressNextRelock = true
                                pickGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onDoneAndClose = { msg ->
                                if (msg.isNotBlank()) Toast.makeText(this@QuickOverlayActivity, msg, Toast.LENGTH_SHORT).show()
                                finish()
                            },
                            onDismiss = { finish() }
                        )
                    }

                    AnimatedVisibility(
                        visible = isLockedState,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(180))
                    ) {
                        val bioAvailable = remember { canUseBiometric() && repo.security.isBiometricEnabled() }
                        LaunchedEffect(isLockedState) {
                            if (isLockedState && bioAvailable) {
                                triggerBiometricPrompt()
                            }
                        }
                        AppLockOverlay(
                            showBiometricButton = bioAvailable,
                            onBiometricClick = { triggerBiometricPrompt() },
                            onVerifyPin = { pin -> repo.security.verifyPin(pin) },
                            onUnlocked = {
                                repo.security.recordBackgroundTimestamp()
                                isLockedState = false
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (suppressNextRelock) {
            suppressNextRelock = false
            return
        }
        if (!isLockedState && repo.security.isLockEnabled() && repo.security.shouldRelockAfterBackground()) {
            isLockedState = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (!suppressNextRelock && !isLockedState && repo.security.isLockEnabled()) {
            repo.security.recordBackgroundTimestamp()
        }
    }

    private fun canUseBiometric(): Boolean {
        val mgr = BiometricManager.from(this)
        val res = mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun triggerBiometricPrompt() {
        try {
            val executor = ContextCompat.getMainExecutor(this)
            val rootView = window.decorView
            val prompt = BiometricPrompt(
                this,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        TijoriHaptics.confirm(rootView)
                        repo.security.recordBackgroundTimestamp()
                        isLockedState = false
                    }

                    override fun onAuthenticationFailed() {
                        TijoriHaptics.reject(rootView)
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Tijori")
                .setSubtitle("Use face or fingerprint")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
                )
                .setConfirmationRequired(false)
                .setNegativeButtonText("Use PIN")
                .build()
            prompt.authenticate(info)
        } catch (ignored: Exception) {}
    }

    private fun startCamera() {
        suppressNextRelock = true
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (ok) launchCamera() else requestCameraPerm.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        try {
            suppressNextRelock = true
            val dir = File(filesDir, "receipts").apply { mkdirs() }
            val file = File(dir, "rcpt_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = file
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(this, "Camera error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyUriToReceipts(uri: Uri): String? {
        return try {
            val dir = File(filesDir, "receipts").apply { mkdirs() }
            val outFile = File(dir, "rcpt_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (outFile.exists() && outFile.length() > 0) outFile.absolutePath else null
        } catch (ignored: Exception) { null }
    }

    companion object {
        const val EXTRA_MODE = "overlay_mode"
        const val EXTRA_AUTO_VOICE = "auto_voice"
        const val MODE_ENTRY = "entry"
        const val MODE_AI = "ai"
        const val MODE_SCAN = "scan"
    }
}

@Composable
private fun FloatingQuickCardRoot(
    repo: TijoriRepository,
    initialMode: String,
    spokenPhrase: String?,
    onConsumeSpoken: () -> Unit,
    onVoiceClick: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onDoneAndClose: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(initialMode) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 14.dp, vertical = 18.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = TijoriColors.Surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(TijoriColors.Bg)
                            .padding(3.dp)
                    ) {
                        listOf(
                            QuickOverlayActivity.MODE_ENTRY to "Entry",
                            QuickOverlayActivity.MODE_AI to "AI",
                            QuickOverlayActivity.MODE_SCAN to "Scan"
                        ).forEach { (key, label) ->
                            val sel = mode == key
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (sel) TijoriColors.SegActive else TijoriColors.Bg)
                                    .clickable { mode = key }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.SurfaceAlt
                    ) {
                        Box(modifier = Modifier.padding(8.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                AnimatedContent(
                    targetState = mode,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "overlayMode"
                ) { activeMode ->
                    when (activeMode) {
                        QuickOverlayActivity.MODE_AI -> FloatingAiMode(repo = repo, onDoneAndClose = onDoneAndClose)
                        QuickOverlayActivity.MODE_SCAN -> FloatingScanMode(onCameraClick = onCameraClick, onGalleryClick = onGalleryClick)
                        else -> FloatingEntryMode(repo = repo, spokenPhrase = spokenPhrase, onConsumeSpoken = onConsumeSpoken, onVoiceClick = onVoiceClick, onDoneAndClose = onDoneAndClose)
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingEntryMode(
    repo: TijoriRepository,
    spokenPhrase: String?,
    onConsumeSpoken: () -> Unit,
    onVoiceClick: () -> Unit,
    onDoneAndClose: (String) -> Unit
) {
    var amountTxt by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("Bank") }
    var category by remember { mutableStateOf("Unsorted") }
    var subcategory by remember { mutableStateOf("Unsorted") }
    var manualCatOverride by remember { mutableStateOf(false) }
    var showSubPicker by remember { mutableStateOf(false) }
    var noteTxt by remember { mutableStateOf("") }
    val entryScope = rememberCoroutineScope()
    var multiCandidates by remember { mutableStateOf<List<AiParsedEntry>>(emptyList()) }
    var multiSelected by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var multiParsing by remember { mutableStateOf(false) }

    // Single short item -> instant offline fast-path; multi-item / Nepanglish sentence -> gemini-3.5-flash-lite
    LaunchedEffect(spokenPhrase) {
        val raw = spokenPhrase?.trim() ?: return@LaunchedEffect
        onConsumeSpoken()
        if (AiTakeoverEngine.shouldUseMultiExpenseAi(raw)) {
            multiParsing = true
            entryScope.launch {
                val res = repo.parseMultiExpenseSmart(raw)
                multiParsing = false
                res.onSuccess { list ->
                    if (list.size > 1 || list.any { it.type == "split" || it.account == AtmCashEngine.ACCOUNT_ATM_CASH }) {
                        multiCandidates = list
                        multiSelected = list.indices.toSet()
                        return@onSuccess
                    }
                    list.firstOrNull()?.let { one ->
                        amountTxt = formatAmountExprResult(one.amount)
                        account = one.account
                        category = one.category
                        subcategory = one.subcategory
                        noteTxt = one.note
                    }
                }
                res.onFailure {
                    // Graceful offline single-entry fallback
                    val amtMatch = Regex("(\\d+(?:\\.\\d+)?)").find(raw)
                    if (amtMatch != null) amountTxt = amtMatch.groupValues[1]
                    noteTxt = raw.replace(Regex("\\b(rs\\.?|rupees|npr)\\b", RegexOption.IGNORE_CASE), " ")
                        .replace(Regex("\\b\\d+(?:\\.\\d+)?\\b"), " ")
                        .replace(Regex("\\s+"), " ").trim()
                }
            }
            return@LaunchedEffect
        }
        val amtMatch = Regex("(\\d+(?:\\.\\d+)?)").find(raw)
        if (amtMatch != null) {
            amountTxt = amtMatch.groupValues[1]
        }
        val lower = raw.lowercase()
        if (lower.contains("credit") || lower.contains("card") || lower.contains("cc")) {
            account = "Credit Card"
        } else if (AtmCashEngine.isStandaloneCashDescription(raw)) {
            account = AtmCashEngine.ACCOUNT_ATM_CASH
        } else if (lower.contains("bank")) {
            account = "Bank"
        }
        val cleanedNote = raw
            .replace(Regex("\\b(rs\\.?|rupees|npr)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b\\d+(?:\\.\\d+)?\\b"), " ")
            .replace(Regex("\\b(bank|credit card|card|via|from)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanedNote.isNotBlank()) noteTxt = cleanedNote
    }

    val liveAuto = remember(noteTxt) { repo.previewOfflineClassification(noteTxt) }
    LaunchedEffect(liveAuto, manualCatOverride) {
        if (!manualCatOverride) {
            category = liveAuto.group
            subcategory = liveAuto.sub
        }
    }

    val focusRequester = remember { FocusRequester() }
    val overlayFocus = LocalFocusManager.current
    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (ignored: Exception) {}
    }

    val evaluated = remember(amountTxt) { evaluateAmountExpr(amountTxt) }
    val evaluatedVal = evaluated ?: 0.0
    val amountPreview = remember(amountTxt) { formatAmountExprPreview(amountTxt) }
    val showMathPreview = amountPreview != null

    fun submit() {
        val amt = evaluateAmountExpr(amountTxt) ?: 0.0
        if (amt <= 0.0) return
        repo.addEntryOfflineFirst(
            Entry(
                id = System.currentTimeMillis().toString(),
                date = todayIso(),
                type = "expense",
                amount = amt,
                category = category,
                subcategory = subcategory,
                account = account,
                note = noteTxt.trim().ifBlank { subcategory },
                syncStatus = "PENDING",
                categoryId = if (manualCatOverride) CategoryEngine.findIdByDisplay(category, subcategory) else liveAuto.categoryId,
                catSource = if (manualCatOverride) CatSource.USER.name else liveAuto.source.name,
                catSure = if (manualCatOverride) true else liveAuto.sure,
                tags = liveAuto.tags,
                taxonomyVer = CategoryEngine.TAXONOMY_VERSION,
                isMixed = liveAuto.isMixed
            )
        )
        onDoneAndClose("Logged ${fmtRs(amt)}")
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (multiParsing) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Accent)
                Text("Sorting items with AI…", fontSize = 13.sp, color = TijoriColors.TextDim)
            }
        }
        if (multiCandidates.isNotEmpty()) {
            val picked = multiCandidates.filterIndexed { i, _ -> i in multiSelected }
            val sumAmt = picked.sumOf { it.amount }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TijoriColors.Bg,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Review ${multiCandidates.size} spoken items", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        TextButton(onClick = { multiCandidates = emptyList(); multiSelected = emptySet() }, contentPadding = PaddingValues(0.dp)) {
                            Text("Cancel", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                        }
                    }
                    multiCandidates.forEachIndexed { idx, p ->
                        val checked = idx in multiSelected
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                multiSelected = if (checked) multiSelected - idx else multiSelected + idx
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { c -> multiSelected = if (c) multiSelected + idx else multiSelected - idx },
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.note.ifBlank { p.category }, fontSize = 13.sp, color = TijoriColors.Text)
                                Text(
                                    buildString {
                                        append("${p.account} · ${p.category}")
                                        if (p.type == "split" && p.person.isNotBlank()) append(" · split w/ ${p.person}")
                                    },
                                    fontSize = 11.sp,
                                    color = TijoriColors.TextDim
                                )
                            }
                            Text(fmtRs(p.amount), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent)
                        }
                    }
                    Button(
                        onClick = {
                            val saved = repo.saveMultiEntriesAsAiFinal(picked)
                            multiCandidates = emptyList()
                            multiSelected = emptySet()
                            onDoneAndClose("Saved $saved items (${fmtRs(sumAmt)})")
                        },
                        enabled = picked.isNotEmpty(),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text("Save All (${picked.size}) · ${fmtRs(sumAmt)}", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(
                    text = "Rs.",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(end = 6.dp)
                )
                Box(contentAlignment = Alignment.Center) {
                    val amtFontSize = when {
                        amountTxt.length > 13 -> 24.sp
                        amountTxt.length > 7 -> 31.sp
                        else -> 40.sp
                    }
                    if (amountTxt.isEmpty()) {
                        Text(
                            text = "0",
                            style = TabularNumStyle.copy(fontSize = 40.sp, fontWeight = FontWeight.Bold),
                            color = TijoriColors.TextDim.copy(alpha = 0.45f)
                        )
                    }
                    BasicTextField(
                        value = amountTxt,
                        onValueChange = { raw ->
                            amountTxt = applyLiveAmountExpr(amountTxt, raw)
                        },
                        singleLine = true,
                        textStyle = TabularNumStyle.copy(
                            fontSize = amtFontSize,
                            fontWeight = FontWeight.Bold,
                            color = TijoriColors.TextBright,
                            textAlign = TextAlign.Center
                        ),
                        cursorBrush = SolidColor(TijoriColors.Accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(
                            onNext = { amountTxt = resolveAmountExprOnBlur(amountTxt) },
                            onDone = { amountTxt = resolveAmountExprOnBlur(amountTxt); overlayFocus.clearFocus() }
                        ),
                        modifier = Modifier
                            .widthIn(min = 60.dp, max = 250.dp)
                            .focusRequester(focusRequester)
                            .onFocusChanged { if (!it.isFocused) amountTxt = resolveAmountExprOnBlur(amountTxt) }
                    )
                }
            }
            if (showMathPreview && amountPreview != null) {
                Text(
                    text = amountPreview,
                    style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = TijoriColors.Accent
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(TijoriColors.Bg)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Bank", "Credit Card").forEach { acc ->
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
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = acc,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(TijoriCategories.EXPENSE.keys.toList()) { c ->
                val sel = c == category
                Surface(
                    onClick = {
                        category = c
                        subcategory = TijoriCategories.EXPENSE[c]?.firstOrNull() ?: "Unsorted"
                        manualCatOverride = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = if (sel) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
                    modifier = if (sel) Modifier.border(1.5.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                ) {
                    Text(
                        text = if (sel) "✓ $c" else c,
                        fontSize = 12.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        val subs = TijoriCategories.EXPENSE[category].orEmpty()
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TijoriColors.SurfaceAlt)
                    .clickable { showSubPicker = !showSubPicker }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Subcategory · $subcategory", fontSize = 12.5.sp, color = TijoriColors.Text)
                Icon(
                    imageVector = if (showSubPicker) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TijoriColors.TextDim,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(
                visible = showSubPicker,
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
            ) {
                FlowRow(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    subs.forEach { s ->
                        val sel = s == subcategory
                        Surface(
                            onClick = { subcategory = s; manualCatOverride = true; showSubPicker = false },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.AccentSoft else TijoriColors.Bg,
                            modifier = if (sel) Modifier.border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(999.dp)) else Modifier
                        ) {
                            Text(
                                text = s,
                                fontSize = 11.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = noteTxt,
                onValueChange = { noteTxt = it },
                placeholder = { Text("Note (e.g. Momo, Petrol)", color = TijoriColors.TextDim, fontSize = 13.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TijoriColors.SurfaceAlt,
                    unfocusedContainerColor = TijoriColors.SurfaceAlt,
                    focusedBorderColor = TijoriColors.AccentBorder,
                    unfocusedBorderColor = TijoriColors.Hairline,
                    focusedTextColor = TijoriColors.TextBright,
                    unfocusedTextColor = TijoriColors.Text
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { submit() },
                enabled = evaluatedVal > 0.0,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TijoriColors.AccentSolid,
                    contentColor = TijoriColors.TextBright
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text(
                    text = if (evaluatedVal > 0.0) "Save ${fmtRs(evaluatedVal)}" else "Save entry",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun FloatingAiMode(
    repo: TijoriRepository,
    onDoneAndClose: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiChatActionResult?>(null) }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || loading) return
        scope.launch {
            loading = true
            val res = repo.runAiCommand(clean)
            loading = false
            res.onSuccess { result = it }
            res.onFailure { e -> result = AiChatActionResult(type = "chat", message = e.message ?: "Offline — AI needs internet") }
        }
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("e.g. '250 momo and 120 tea on CC'", color = TijoriColors.TextDim, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val txt = q; q = ""; send(txt)
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TijoriColors.SurfaceAlt,
                    unfocusedContainerColor = TijoriColors.SurfaceAlt,
                    focusedBorderColor = TijoriColors.AccentBorder,
                    unfocusedBorderColor = TijoriColors.Hairline,
                    focusedTextColor = TijoriColors.TextBright,
                    unfocusedTextColor = TijoriColors.Text
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { val txt = q; q = ""; send(txt) },
                enabled = !loading && q.isNotBlank()
            ) {
                if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TijoriColors.Accent)
                else Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = TijoriColors.Accent)
            }
        }

        result?.let { r ->
            when {
                r.type == "complete" && r.data != null -> {
                    val d = r.data
                    var acc by remember(r) { mutableStateOf(if (d.account == "Credit Card") "Credit Card" else "Bank") }
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(d.note.ifBlank { d.category }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                    Text("${d.category} · $acc", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                }
                                Text(fmtRs(d.amount), style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = TijoriColors.Accent)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Bank", "Credit Card").forEach { a ->
                                    val sel = acc == a
                                    Surface(
                                        onClick = { acc = a },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (sel) (if (a == "Credit Card") TijoriColors.DueSoft else TijoriColors.AccentSoft) else TijoriColors.SurfaceAlt,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                            Text(a, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    repo.addEntryOfflineFirst(
                                        Entry(
                                            id = System.currentTimeMillis().toString(),
                                            date = d.date.takeIf { it.length == 10 } ?: todayIso(),
                                            type = d.type,
                                            amount = d.amount,
                                            category = d.category,
                                            subcategory = d.subcategory,
                                            account = acc,
                                            person = d.person,
                                            note = d.note.ifBlank { d.category },
                                            syncStatus = "PENDING"
                                        )
                                    )
                                    onDoneAndClose("Logged ${fmtRs(d.amount)}")
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text("Log ${fmtRs(d.amount)}", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                r.type == "multi" && r.entries.isNotEmpty() -> {
                    val total = r.entries.sumOf { it.amount }
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            r.entries.forEach { it ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(it.note.ifBlank { it.category }, fontSize = 13.sp, color = TijoriColors.Text)
                                        Text(
                                            buildString {
                                                append(it.account)
                                                append(" · ${it.category}")
                                                if (it.person.isNotBlank()) append(" · ${it.person}")
                                            },
                                            fontSize = 11.sp,
                                            color = TijoriColors.TextDim
                                        )
                                    }
                                    Text(fmtRs(it.amount), style = TabularNumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent)
                                }
                            }
                            Button(
                                onClick = {
                                    val savedCount = repo.saveMultiEntriesAsAiFinal(r.entries)
                                    onDoneAndClose("Saved $savedCount items (${fmtRs(total)})")
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.AccentSolid, contentColor = TijoriColors.TextBright),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text("Save All (${r.entries.size}) · ${fmtRs(total)}", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                else -> {
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = r.message.ifBlank { r.question },
                            fontSize = 13.sp,
                            color = TijoriColors.Text,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingScanMode(
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            onClick = onCameraClick,
            shape = RoundedCornerShape(20.dp),
            color = TijoriColors.AccentSoft,
            modifier = Modifier
                .weight(1f)
                .border(1.5.dp, TijoriColors.AccentBorder, RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier.padding(vertical = 22.dp, horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(28.dp))
                Text("Take photo", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                Text("Offline queue", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
        }
        Surface(
            onClick = onGalleryClick,
            shape = RoundedCornerShape(20.dp),
            color = TijoriColors.SurfaceAlt,
            modifier = Modifier
                .weight(1f)
                .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier.padding(vertical = 22.dp, horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = TijoriColors.Text, modifier = Modifier.size(28.dp))
                Text("From gallery", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                Text("Bills & eSewa", fontSize = 11.5.sp, color = TijoriColors.TextDim)
            }
        }
    }
}
