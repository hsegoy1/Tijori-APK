package com.tijori.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.tijori.app.ui.*
import java.io.File

class MainActivity : FragmentActivity() {
    private val vm: TijoriViewModel by viewModels()
    private var pendingCameraFile: File? = null

    private var isLockedState by mutableStateOf(false)
    private var suppressNextRelock = false

    private val requestNotifPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    private val requestCameraPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchNativeCamera()
        else vm.showMessage("Camera permission denied — use Gallery instead")
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null && file.exists() && file.length() > 0) {
            vm.onReceiptCaptured(file.absolutePath)
        } else {
            file?.delete()
        }
    }

    private val pickGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            copyUriToReceiptsDir(uri)?.let { path ->
                vm.onReceiptCaptured(path)
            } ?: vm.showMessage("Could not read selected photo")
        }
    }

    private val pickStatementsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            vm.importStatementFiles(uris)
        }
    }

    private val requestSmsPermsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val ok = results[Manifest.permission.READ_SMS] == true
        if (ok) {
            vm.setSmsRadarEnabled(true)
            vm.scanSmsInbox(14)
        } else {
            vm.showMessage("Open App Info → ⋮ → Allow restricted settings, then retry")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK)
        )
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (vm.repo.security.isLockEnabled()) {
            isLockedState = true
        }

        handleDeepLink(intent)

        setContent {
            TijoriTheme {
                Box(modifier = Modifier.fillMaxSize().background(TijoriColors.Bg)) {
                    TijoriRootScaffold(
                        vm = vm,
                        onSnapBillClick = { startReceiptCamera() },
                        onPickGalleryClick = { startReceiptGallery() },
                        onPickStatementsClick = {
                            suppressNextRelock = true
                            pickStatementsLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.ms-excel",
                                    "image/*",
                                    "*/*"
                                )
                            )
                        },
                        onRequestSmsPermission = {
                            suppressNextRelock = true
                            requestSmsPermsLauncher.launch(
                                arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                            )
                        }
                    )

                    AnimatedVisibility(
                        visible = isLockedState,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(180))
                    ) {
                        val bioAvailable = remember { canUseBiometric() && vm.repo.security.isBiometricEnabled() }
                        LaunchedEffect(isLockedState) {
                            if (isLockedState && bioAvailable) {
                                triggerBiometricPrompt()
                            }
                        }
                        AppLockOverlay(
                            showBiometricButton = bioAvailable,
                            onBiometricClick = { triggerBiometricPrompt() },
                            onVerifyPin = { pin -> vm.repo.security.verifyPin(pin) },
                            onUnlocked = {
                                vm.repo.security.recordBackgroundTimestamp()
                                isLockedState = false
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!suppressNextRelock && !isLockedState && vm.repo.security.isLockEnabled()) {
            vm.repo.security.recordBackgroundTimestamp()
        }
    }

    override fun onStart() {
        super.onStart()
        if (suppressNextRelock) {
            suppressNextRelock = false
            return
        }
        if (!isLockedState && vm.repo.security.shouldRelockAfterBackground()) {
            isLockedState = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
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
                        vm.repo.security.recordBackgroundTimestamp()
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

    private fun handleDeepLink(intent: Intent?) {
        // Handle "Share -> Tijori": route PDFs/XLSX/statements to Tally and payment screenshots to 1-tap confirm
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) {
                    val mime = intent.type.orEmpty()
                    if (vm.repo.isStatementUri(uri, mime)) {
                        vm.openTallyScreen()
                        vm.importStatementFiles(listOf(uri), fromShareIntent = true)
                    } else if (mime.startsWith("image/") || uri.toString().lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp") }) {
                        vm.onSharedImagesReceived(listOf(uri))
                    } else {
                        vm.openTallyScreen()
                        vm.importStatementFiles(listOf(uri), fromShareIntent = true)
                    }
                    return
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (!uris.isNullOrEmpty()) {
                    val mime = intent.type.orEmpty()
                    val (stmts, imgs) = uris.partition { vm.repo.isStatementUri(it, mime) }
                    if (stmts.isNotEmpty()) {
                        vm.openTallyScreen()
                        vm.importStatementFiles(stmts, fromShareIntent = true)
                    }
                    if (imgs.isNotEmpty()) {
                        vm.onSharedImagesReceived(imgs)
                    }
                    return
                }
            }
        }
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_QUICK_LOG -> vm.openQuickLog()
            ACTION_SNAP_BILL -> startReceiptCamera()
            ACTION_REVIEW_RECEIPT -> vm.openReceiptReviewById(intent.getStringExtra(EXTRA_RECEIPT_ID))
            ACTION_OPEN_RENT -> vm.openRentTab()
            ACTION_OPEN_PEOPLE -> vm.openPeopleTab()
            ACTION_OPEN_PAY_CC -> vm.openPayCc()
            ACTION_OPEN_INSIGHTS -> vm.openInsightsTab()
            ACTION_OPEN_TALLY -> vm.openTallyScreen()
        }
    }

    private fun startReceiptCamera() {
        suppressNextRelock = true
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) launchNativeCamera()
        else requestCameraPerm.launch(Manifest.permission.CAMERA)
    }

    private fun launchNativeCamera() {
        try {
            suppressNextRelock = true
            val dir = File(filesDir, "receipts").apply { mkdirs() }
            val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = file
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            vm.showMessage("Camera error: ${e.message}")
        }
    }

    private fun startReceiptGallery() {
        suppressNextRelock = true
        pickGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun copyUriToReceiptsDir(uri: Uri): String? {
        return try {
            val dir = File(filesDir, "receipts").apply { mkdirs() }
            val outFile = File(dir, "img_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (outFile.exists() && outFile.length() > 0) outFile.absolutePath else null
        } catch (ignored: Exception) { null }
    }

    companion object {
        const val EXTRA_ACTION = "tijori_action"
        const val EXTRA_RECEIPT_ID = "tijori_receipt_id"
        const val ACTION_QUICK_LOG = "quick_log"
        const val ACTION_SNAP_BILL = "snap_bill"
        const val ACTION_REVIEW_RECEIPT = "review_receipt"
        const val ACTION_OPEN_RENT = "open_rent"
        const val ACTION_OPEN_PEOPLE = "open_people"
        const val ACTION_OPEN_PAY_CC = "open_pay_cc"
        const val ACTION_OPEN_INSIGHTS = "open_insights"
        const val ACTION_OPEN_TALLY = "open_tally"
    }
}

@Composable
private fun TijoriRootScaffold(
    vm: TijoriViewModel,
    onSnapBillClick: () -> Unit,
    onPickGalleryClick: () -> Unit,
    onPickStatementsClick: () -> Unit,
    onRequestSmsPermission: () -> Unit
) {
    val tab by vm.selectedTab.collectAsState()
    val showSpendDetail by vm.showSpendDetail.collectAsState()
    val showTallyScreen by vm.showTallyScreen.collectAsState()
    val showQuickLog by vm.showQuickLogSheet.collectAsState()
    val editingEntry by vm.editingEntry.collectAsState()
    val prefillEntry by vm.prefillEntry.collectAsState()
    val showPayCc by vm.showPayCcSheet.collectAsState()
    val showReconcile by vm.showReconcileSheet.collectAsState()
    val showAiChat by vm.showAiChatSheet.collectAsState()
    val showSettings by vm.showSettingsSheet.collectAsState()
    val reviewingReceipt by vm.reviewingReceipt.collectAsState()
    val sharedScreenshots by vm.sharedScreenshots.collectAsState()
    val glassToast by vm.glassToast.collectAsState()
    val privacyHidden by vm.privacyHidden.collectAsState()

    BackHandler(enabled = !showSpendDetail && !showTallyScreen && tab != AppTab.Home) {
        vm.selectTab(AppTab.Home)
    }
    BackHandler(enabled = showSpendDetail) {
        vm.closeSpendDetail()
    }
    BackHandler(enabled = showTallyScreen) {
        vm.closeTallyScreen()
    }

    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    var pillRecordingActive by remember { mutableStateOf(false) }
    val recordBackdrop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (pillRecordingActive || glassToast != null)

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords -> backdropOrigin = coords.positionInRoot() }
                .drawWithContent {
                    if (recordBackdrop) {
                        backdropLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(backdropLayer)
                    } else {
                        drawContent()
                    }
                },
            containerColor = TijoriColors.Bg,
            floatingActionButton = {
                val showFab = !showSpendDetail && !showTallyScreen
                AnimatedVisibility(
                    visible = showFab,
                    enter = scaleIn(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        initialScale = 0.78f
                    ) + fadeIn(tween(180)),
                    exit = scaleOut(tween(150), targetScale = 0.78f) + fadeOut(tween(130))
                ) {
                    FloatingActionButton(
                        onClick = { vm.openQuickLog() },
                        shape = CircleShape,
                        containerColor = TijoriColors.AccentSolid,
                        contentColor = TijoriColors.TextBright,
                        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add entry", modifier = Modifier.size(26.dp))
                    }
                }
            },
            bottomBar = {
                val navView = LocalView.current
                Column(modifier = Modifier.background(TijoriColors.Bg)) {
                    HorizontalDivider(thickness = 1.dp, color = TijoriColors.Hairline)
                    NavigationBar(
                        containerColor = TijoriColors.Bg,
                        tonalElevation = 0.dp
                    ) {
                        val items = listOf(
                            Triple(AppTab.Home, "Home", Icons.Rounded.Home),
                            Triple(AppTab.Ledger, "Ledger", Icons.Rounded.ReceiptLong),
                            Triple(AppTab.RentPeople, "Rent", Icons.Rounded.CalendarMonth),
                            Triple(AppTab.Insights, "Insights", Icons.Rounded.AutoAwesome)
                        )
                        items.forEach { (itemTab, label, icon) ->
                            val selected = tab == itemTab && !showSpendDetail && !showTallyScreen
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    TijoriHaptics.tick(navView)
                                    vm.selectTab(itemTab)
                                },
                                icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) },
                                label = { Text(label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = TijoriColors.TextBright,
                                    selectedTextColor = TijoriColors.Accent,
                                    unselectedIconColor = TijoriColors.TextDim,
                                    unselectedTextColor = TijoriColors.TextDim,
                                    indicatorColor = TijoriColors.AccentSoft
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TijoriColors.Bg)
                    .padding(innerPadding)
            ) {
                AnimatedContent(
                    targetState = showSpendDetail to showTallyScreen,
                    transitionSpec = {
                        if (targetState.first || targetState.second) {
                            (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(240)))
                                .togetherWith(slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { -it / 6 } + fadeOut(tween(180)))
                        } else {
                            (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 6 } + fadeIn(tween(220)))
                                .togetherWith(slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(180)))
                        }
                    },
                    label = "detailTransition"
                ) { (inDetail, inTally) ->
                    if (inDetail) {
                        SpendDetailScreen(vm)
                    } else if (inTally) {
                        TallyScreen(
                            vm = vm,
                            onPickStatementsClick = onPickStatementsClick,
                            onRequestSmsPermission = onRequestSmsPermission
                        )
                    } else {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { dir * (it / 10) } + fadeIn(tween(220)))
                                    .togetherWith(slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -dir * (it / 12) } + fadeOut(tween(150)))
                            },
                            label = "tabTransition"
                        ) { activeTab ->
                            when (activeTab) {
                                AppTab.Home -> HomeScreen(vm, onSnapBillClick = onSnapBillClick)
                                AppTab.Ledger -> LedgerScreen(vm)
                                AppTab.RentPeople -> RentPeopleScreen(vm)
                                AppTab.Insights -> InsightsScreen(vm)
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Frosted Confirmation Pill (above Scaffold, below AppLockOverlay)
        GlassToastHost(
            event = glassToast,
            hidden = privacyHidden,
            backdropLayer = backdropLayer,
            backdropOrigin = backdropOrigin,
            onUndo = { vm.undoDelete() },
            onDismiss = { eventId ->
                if (vm.glassToast.value?.id == eventId) {
                    val wasUndo = vm.glassToast.value?.canUndo == true
                    vm.clearGlassToast(eventId)
                    if (wasUndo) vm.clearUndoBuffer()
                }
            },
            onRecordingChanged = { active -> pillRecordingActive = active },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    if (showQuickLog) {
        QuickEntrySheet(
            vm = vm,
            editing = editingEntry,
            prefill = prefillEntry,
            onSnapBillClick = onSnapBillClick,
            onPickGalleryClick = onPickGalleryClick
        )
    }
    reviewingReceipt?.let { rcpt -> ReceiptReviewSheet(vm = vm, receipt = rcpt) }
    if (showPayCc) PayCreditCardSheet(vm = vm)
    if (showReconcile) ReconcileSheet(vm = vm)
    if (showAiChat) AiChatSheet(vm = vm)
    if (showSettings) SecurityAndAiSettingsSheet(vm = vm)
    if (sharedScreenshots.isNotEmpty()) {
        SharedScreenshotConfirmSheet(vm = vm, items = sharedScreenshots)
    }
}
