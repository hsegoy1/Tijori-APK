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
import androidx.compose.ui.Modifier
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
            copyUriToPrivateReceipts(uri)?.let { path ->
                vm.onReceiptCaptured(path)
            } ?: vm.showMessage("Could not read selected photo")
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
                        onSnapBillClick = { startCameraCapture() },
                        onPickGalleryClick = { startGalleryPick() }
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
                            onUnlocked = { isLockedState = false }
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
            val prompt = BiometricPrompt(
                this,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        isLockedState = false
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Tijori")
                .setSubtitle("Use fingerprint or tap Use PIN")
                .setNegativeButtonText("Use PIN")
                .build()
            prompt.authenticate(info)
        } catch (ignored: Exception) {}
    }

    private fun handleDeepLink(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_QUICK_LOG -> vm.openQuickLog()
            ACTION_SNAP_BILL -> startCameraCapture()
            ACTION_REVIEW_RECEIPT -> vm.openReceiptReviewById(intent.getStringExtra(EXTRA_RECEIPT_ID))
            ACTION_OPEN_RENT -> vm.openRentTab()
            ACTION_OPEN_PEOPLE -> vm.openPeopleTab()
            ACTION_OPEN_PAY_CC -> vm.openPayCc()
            ACTION_OPEN_INSIGHTS -> vm.openInsightsTab()
        }
    }

    private fun startCameraCapture() {
        suppressNextRelock = true
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) launchNativeCamera()
        else requestCameraPerm.launch(Manifest.permission.CAMERA)
    }

    private fun launchNativeCamera() {
        try {
            suppressNextRelock = true
            val dir = File(filesDir, "receipts").apply { mkdirs() }
            val file = File(dir, "rcpt_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = file
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            vm.showMessage("Camera error: ${e.message}")
        }
    }

    private fun startGalleryPick() {
        suppressNextRelock = true
        pickGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun copyUriToPrivateReceipts(uri: Uri): String? {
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
        const val EXTRA_ACTION = "tijori_action"
        const val EXTRA_RECEIPT_ID = "tijori_receipt_id"
        const val ACTION_QUICK_LOG = "quick_log"
        const val ACTION_SNAP_BILL = "snap_bill"
        const val ACTION_REVIEW_RECEIPT = "review_receipt"
        const val ACTION_OPEN_RENT = "open_rent"
        const val ACTION_OPEN_PEOPLE = "open_people"
        const val ACTION_OPEN_PAY_CC = "open_pay_cc"
        const val ACTION_OPEN_INSIGHTS = "open_insights"
    }
}

@Composable
private fun TijoriRootScaffold(
    vm: TijoriViewModel,
    onSnapBillClick: () -> Unit,
    onPickGalleryClick: () -> Unit
) {
    val tab by vm.selectedTab.collectAsState()
    val showSpendDetail by vm.showSpendDetail.collectAsState()
    val showQuickLog by vm.showQuickLogSheet.collectAsState()
    val editingEntry by vm.editingEntry.collectAsState()
    val prefillEntry by vm.prefillEntry.collectAsState()
    val showPayCc by vm.showPayCcSheet.collectAsState()
    val showReconcile by vm.showReconcileSheet.collectAsState()
    val showAiChat by vm.showAiChatSheet.collectAsState()
    val showSettings by vm.showSettingsSheet.collectAsState()
    val reviewingReceipt by vm.reviewingReceipt.collectAsState()
    val toastMsg by vm.toastMessage.collectAsState()
    val lastDeleted by vm.lastDeletedEntry.collectAsState()

    BackHandler(enabled = !showSpendDetail && tab != AppTab.Home) {
        vm.selectTab(AppTab.Home)
    }
    BackHandler(enabled = showSpendDetail) {
        vm.closeSpendDetail()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMsg, lastDeleted) {
        val m = toastMsg
        if (!m.isNullOrBlank()) {
            val canUndo = lastDeleted != null
            val res = snackbarHostState.showSnackbar(
                message = m,
                actionLabel = if (canUndo) "Undo" else null,
                duration = if (canUndo) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed && canUndo) {
                vm.undoDelete()
            } else {
                vm.clearUndoBuffer()
            }
            vm.clearToast()
        }
    }

    Scaffold(
        containerColor = TijoriColors.Bg,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = TijoriColors.SurfaceAlt,
                    contentColor = TijoriColors.TextBright,
                    actionColor = TijoriColors.Accent
                )
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !showSpendDetail,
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
                        val selected = tab == itemTab && !showSpendDetail
                        NavigationBarItem(
                            selected = selected,
                            onClick = { vm.selectTab(itemTab) },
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
                targetState = showSpendDetail,
                transitionSpec = {
                    if (targetState) {
                        (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 4 } +
                            fadeIn(tween(240)))
                            .togetherWith(
                                slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { -it / 6 } +
                                    fadeOut(tween(180))
                            )
                    } else {
                        (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 6 } +
                            fadeIn(tween(220)))
                            .togetherWith(
                                slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { it / 4 } +
                                    fadeOut(tween(180))
                            )
                    }
                },
                label = "detailTransition"
            ) { inDetail ->
                if (inDetail) {
                    SpendDetailScreen(vm)
                } else {
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                            (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { dir * (it / 10) } +
                                fadeIn(tween(220)))
                                .togetherWith(
                                    slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -dir * (it / 12) } +
                                        fadeOut(tween(150))
                                )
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

    if (showQuickLog) {
        QuickEntrySheet(
            vm = vm,
            editing = editingEntry,
            prefill = prefillEntry,
            onSnapBillClick = onSnapBillClick,
            onPickGalleryClick = onPickGalleryClick
        )
    }
    reviewingReceipt?.let { rcpt ->
        ReceiptReviewSheet(vm = vm, receipt = rcpt)
    }
    if (showPayCc) {
        PayCreditCardSheet(vm = vm)
    }
    if (showReconcile) {
        ReconcileSheet(vm = vm)
    }
    if (showAiChat) {
        AiChatSheet(vm = vm)
    }
    if (showSettings) {
        SecurityAndAiSettingsSheet(vm = vm)
    }
}
