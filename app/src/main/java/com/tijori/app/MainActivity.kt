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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.tijori.app.ui.*
import java.io.File

private enum class CapturePurpose {
    FINANCE_RECEIPT,
    KITCHEN_ZONE_PHOTO,
    KITCHEN_PANTRY_SCAN,
    KITCHEN_MEAL_PLATE,
    KITCHEN_CHAT_PHOTO
}

class MainActivity : FragmentActivity() {
    private val vm: TijoriViewModel by viewModels()
    private var pendingCameraFile: File? = null
    private var pendingPurpose: CapturePurpose = CapturePurpose.FINANCE_RECEIPT
    private var pendingTargetZoneId: String = "z_fridge"
    private var pendingMealHint: String = ""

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
            routeCapturedPhoto(file.absolutePath)
        } else {
            file?.delete()
        }
    }

    private val pickGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            copyUriToPrivateDir(uri, 0)?.let { path ->
                routeCapturedPhoto(path)
            } ?: vm.showMessage("Could not read selected photo")
        }
    }

    private val pickMultipleChatGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val saved = uris.mapIndexedNotNull { idx, uri ->
                copyUriToPrivateDir(uri, idx, forceKitchen = true)
            }
            if (saved.isNotEmpty()) {
                vm.addPendingChatPhotos(saved)
            } else {
                vm.showMessage("Could not read selected photos")
            }
        }
    }

    private val pickStatementsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            vm.importStatementFiles(uris)
        }
    }

    private val pickKitchenJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                }.orEmpty()
                if (text.isNotBlank()) {
                    vm.openKitchenImportExportSheet(text)
                } else {
                    vm.showMessage("Selected file is empty")
                }
            } catch (e: Exception) {
                vm.showMessage("Could not read JSON file: ${e.message}")
            }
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

    private fun routeCapturedPhoto(path: String) {
        when (pendingPurpose) {
            CapturePurpose.FINANCE_RECEIPT -> vm.onReceiptCaptured(path)
            CapturePurpose.KITCHEN_ZONE_PHOTO -> vm.setZonePhoto(pendingTargetZoneId, path)
            CapturePurpose.KITCHEN_PANTRY_SCAN -> vm.scanPantryImageForZone(pendingTargetZoneId, path)
            CapturePurpose.KITCHEN_MEAL_PLATE -> vm.openMealSnapSheet(photoPath = path, hint = pendingMealHint)
            CapturePurpose.KITCHEN_CHAT_PHOTO -> vm.addPendingChatPhotos(listOf(path))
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
                        onSnapBillClick = { startCameraFor(CapturePurpose.FINANCE_RECEIPT) },
                        onPickGalleryClick = { startGalleryFor(CapturePurpose.FINANCE_RECEIPT) },
                        onSnapZonePhoto = { zoneId -> startCameraFor(CapturePurpose.KITCHEN_ZONE_PHOTO, zoneId = zoneId) },
                        onSnapPantryCamera = { zoneId -> startCameraFor(CapturePurpose.KITCHEN_PANTRY_SCAN, zoneId = zoneId) },
                        onPickPantryGallery = { zoneId -> startGalleryFor(CapturePurpose.KITCHEN_PANTRY_SCAN, zoneId = zoneId) },
                        onSnapMealCamera = { hint -> startCameraFor(CapturePurpose.KITCHEN_MEAL_PLATE, mealHint = hint) },
                        onPickMealGallery = { hint -> startGalleryFor(CapturePurpose.KITCHEN_MEAL_PLATE, mealHint = hint) },
                        onSnapChatCamera = { startCameraFor(CapturePurpose.KITCHEN_CHAT_PHOTO) },
                        onPickChatGallery = { startGalleryFor(CapturePurpose.KITCHEN_CHAT_PHOTO) },
                        onSuppressRelock = { suppressNextRelock = true },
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
                        onPickKitchenJsonClick = {
                            suppressNextRelock = true
                            pickKitchenJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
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
            val rootView = window.decorView
            val prompt = BiometricPrompt(
                this,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        TijoriHaptics.confirm(rootView)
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
        // Handle "Share -> Tijori" for Bank PDFs, Wallet Excels, or Nabil CC Images!
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) {
                    vm.switchToSpace(AppSpace.Finance)
                    vm.openTallyScreen()
                    vm.importStatementFiles(listOf(uri), fromShareIntent = true)
                    return
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (!uris.isNullOrEmpty()) {
                    vm.switchToSpace(AppSpace.Finance)
                    vm.openTallyScreen()
                    vm.importStatementFiles(uris, fromShareIntent = true)
                    return
                }
            }
        }
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_QUICK_LOG -> { vm.switchToSpace(AppSpace.Finance); vm.openQuickLog() }
            ACTION_SNAP_BILL -> { vm.switchToSpace(AppSpace.Finance); startCameraFor(CapturePurpose.FINANCE_RECEIPT) }
            ACTION_REVIEW_RECEIPT -> { vm.switchToSpace(AppSpace.Finance); vm.openReceiptReviewById(intent.getStringExtra(EXTRA_RECEIPT_ID)) }
            ACTION_OPEN_RENT -> { vm.switchToSpace(AppSpace.Finance); vm.openRentTab() }
            ACTION_OPEN_PEOPLE -> { vm.switchToSpace(AppSpace.Finance); vm.openPeopleTab() }
            ACTION_OPEN_PAY_CC -> { vm.switchToSpace(AppSpace.Finance); vm.openPayCc() }
            ACTION_OPEN_INSIGHTS -> { vm.switchToSpace(AppSpace.Finance); vm.openInsightsTab() }
            ACTION_OPEN_TALLY -> { vm.switchToSpace(AppSpace.Finance); vm.openTallyScreen() }
            ACTION_OPEN_KITCHEN_TONIGHT,
            ACTION_OPEN_KITCHEN_TODAY -> {
                vm.switchToSpace(AppSpace.Kitchen)
                vm.selectKitchenTab(KitchenTab.Tonight)
            }
            ACTION_OPEN_KITCHEN_CHAT -> {
                vm.openKitchenChat(autoStartVoice = intent.getBooleanExtra(EXTRA_START_VOICE, false))
            }
            ACTION_OPEN_KITCHEN_COOK -> {
                vm.openCookModeForSlot(intent.getStringExtra(EXTRA_MEAL_SLOT))
            }
            ACTION_OPEN_KITCHEN_SAVED,
            ACTION_OPEN_KITCHEN_CHEF -> {
                vm.switchToSpace(AppSpace.Kitchen)
                vm.selectKitchenTab(KitchenTab.Saved)
            }
            ACTION_OPEN_KITCHEN_PANTRY_BUY,
            ACTION_OPEN_KITCHEN_SHOP -> {
                vm.switchToSpace(AppSpace.Kitchen)
                vm.selectPantrySubTab(1)
                vm.selectKitchenTab(KitchenTab.Pantry)
            }
        }
    }

    private fun startCameraFor(purpose: CapturePurpose, zoneId: String = "z_fridge", mealHint: String = "") {
        pendingPurpose = purpose
        pendingTargetZoneId = zoneId
        pendingMealHint = mealHint
        suppressNextRelock = true
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) launchNativeCamera()
        else requestCameraPerm.launch(Manifest.permission.CAMERA)
    }

    private fun launchNativeCamera() {
        try {
            suppressNextRelock = true
            val folder = if (pendingPurpose == CapturePurpose.FINANCE_RECEIPT) "receipts" else "kitchen"
            val dir = File(filesDir, folder).apply { mkdirs() }
            val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = file
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            vm.showMessage("Camera error: ${e.message}")
        }
    }

    private fun startGalleryFor(purpose: CapturePurpose, zoneId: String = "z_fridge", mealHint: String = "") {
        pendingPurpose = purpose
        pendingTargetZoneId = zoneId
        pendingMealHint = mealHint
        suppressNextRelock = true
        if (purpose == CapturePurpose.KITCHEN_CHAT_PHOTO) {
            pickMultipleChatGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            pickGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    private fun copyUriToPrivateDir(uri: Uri, index: Int = 0, forceKitchen: Boolean = false): String? {
        return try {
            val folder = if (!forceKitchen && pendingPurpose == CapturePurpose.FINANCE_RECEIPT) "receipts" else "kitchen"
            val dir = File(filesDir, folder).apply { mkdirs() }
            val outFile = File(dir, "img_${System.currentTimeMillis()}_${index}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (outFile.exists() && outFile.length() > 0) outFile.absolutePath else null
        } catch (ignored: Exception) { null }
    }

    companion object {
        const val EXTRA_ACTION = "tijori_action"
        const val EXTRA_RECEIPT_ID = "tijori_receipt_id"
        const val EXTRA_START_VOICE = "tijori_start_voice"
        const val EXTRA_MEAL_SLOT = "tijori_meal_slot"
        const val ACTION_QUICK_LOG = "quick_log"
        const val ACTION_SNAP_BILL = "snap_bill"
        const val ACTION_REVIEW_RECEIPT = "review_receipt"
        const val ACTION_OPEN_RENT = "open_rent"
        const val ACTION_OPEN_PEOPLE = "open_people"
        const val ACTION_OPEN_PAY_CC = "open_pay_cc"
        const val ACTION_OPEN_INSIGHTS = "open_insights"
        const val ACTION_OPEN_TALLY = "open_tally"
        const val ACTION_OPEN_KITCHEN_TONIGHT = "open_kitchen_tonight"
        const val ACTION_OPEN_KITCHEN_TODAY = "open_kitchen_today"
        const val ACTION_OPEN_KITCHEN_CHAT = "open_kitchen_chat"
        const val ACTION_OPEN_KITCHEN_COOK = "open_kitchen_cook"
        const val ACTION_OPEN_KITCHEN_SAVED = "open_kitchen_saved"
        const val ACTION_OPEN_KITCHEN_CHEF = "open_kitchen_chef"
        const val ACTION_OPEN_KITCHEN_PANTRY_BUY = "open_kitchen_pantry_buy"
        const val ACTION_OPEN_KITCHEN_SHOP = "open_kitchen_shop" // legacy alias -> Pantry Buy List
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TijoriRootScaffold(
    vm: TijoriViewModel,
    onSnapBillClick: () -> Unit,
    onPickGalleryClick: () -> Unit,
    onSnapZonePhoto: (String) -> Unit,
    onSnapPantryCamera: (String) -> Unit,
    onPickPantryGallery: (String) -> Unit,
    onSnapMealCamera: (String) -> Unit,
    onPickMealGallery: (String) -> Unit,
    onSnapChatCamera: () -> Unit,
    onPickChatGallery: () -> Unit,
    onSuppressRelock: () -> Unit,
    onPickStatementsClick: () -> Unit,
    onPickKitchenJsonClick: () -> Unit,
    onRequestSmsPermission: () -> Unit
) {
    val activeSpace by vm.activeSpace.collectAsState()
    val kitchen by vm.kitchen.collectAsState()
    val tab by vm.selectedTab.collectAsState()
    val kitchenTab by vm.kitchenTab.collectAsState()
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
    val pendingPantryScan by vm.pendingPantryScan.collectAsState()
    val manualPantrySheet by vm.manualPantrySheet.collectAsState()
    val mealSnapSheet by vm.mealSnapSheet.collectAsState()
    val kitchenImportSheet by vm.kitchenImportSheet.collectAsState()
    val activeCookMeal by vm.activeCookMeal.collectAsState()
    val toastMsg by vm.toastMessage.collectAsState()
    val lastDeleted by vm.lastDeletedEntry.collectAsState()
    val canUndoKitchen by vm.canUndoKitchen.collectAsState()

    val isKitchenReady = activeSpace == AppSpace.Kitchen && kitchen.profile.mappingCompleted

    BackHandler(enabled = activeSpace == AppSpace.Finance && !showSpendDetail && !showTallyScreen && tab != AppTab.Home) {
        vm.selectTab(AppTab.Home)
    }
    BackHandler(enabled = activeSpace == AppSpace.Finance && showSpendDetail) {
        vm.closeSpendDetail()
    }
    BackHandler(enabled = activeSpace == AppSpace.Finance && showTallyScreen) {
        vm.closeTallyScreen()
    }
    BackHandler(enabled = isKitchenReady && activeCookMeal == null && kitchenTab != KitchenTab.Tonight) {
        vm.selectKitchenTab(KitchenTab.Tonight)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMsg, lastDeleted, canUndoKitchen) {
        val m = toastMsg
        if (!m.isNullOrBlank()) {
            val canUndo = lastDeleted != null || canUndoKitchen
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = TijoriColors.Bg,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = TijoriColors.SurfaceAlt,
                        contentColor = TijoriColors.TextBright,
                        actionColor = if (activeSpace == AppSpace.Kitchen) TijoriColors.KitchenAccent else TijoriColors.Accent
                    )
                }
            },
            floatingActionButton = {
                val showFab = (activeSpace == AppSpace.Finance && !showSpendDetail && !showTallyScreen) ||
                    (isKitchenReady && kitchenTab != KitchenTab.Chat)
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
                    if (activeSpace == AppSpace.Finance) {
                        FloatingActionButton(
                            onClick = { vm.openQuickLog() },
                            shape = CircleShape,
                            containerColor = TijoriColors.AccentSolid,
                            contentColor = TijoriColors.TextBright,
                            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add entry", modifier = Modifier.size(26.dp))
                        }
                    } else {
                        val fabView = LocalView.current
                        Surface(
                            shape = CircleShape,
                            color = TijoriColors.KitchenSolid,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = {
                                        TijoriHaptics.tick(fabView)
                                        vm.openKitchenChat(autoStartVoice = false)
                                    },
                                    onLongClick = {
                                        TijoriHaptics.confirm(fabView)
                                        vm.openKitchenChat(autoStartVoice = true)
                                    }
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Mic,
                                    contentDescription = "Kitchen AI Chat (hold for voice)",
                                    tint = TijoriColors.Bg,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (activeSpace == AppSpace.Finance || isKitchenReady) {
                    val navView = LocalView.current
                    Column(modifier = Modifier.background(TijoriColors.Bg)) {
                        HorizontalDivider(thickness = 1.dp, color = TijoriColors.Hairline)
                        NavigationBar(
                            containerColor = TijoriColors.Bg,
                            tonalElevation = 0.dp
                        ) {
                            if (activeSpace == AppSpace.Finance) {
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
                            } else {
                                val kItems = listOf(
                                    Triple(KitchenTab.Tonight, "Tonight", Icons.Rounded.LocalFireDepartment),
                                    Triple(KitchenTab.Chat, "Chat", Icons.Rounded.ChatBubbleOutline),
                                    Triple(KitchenTab.Saved, "Saved", Icons.Rounded.Bookmark),
                                    Triple(KitchenTab.Pantry, "Pantry", Icons.Rounded.Kitchen)
                                )
                                kItems.forEach { (kTab, label, icon) ->
                                    val selected = kitchenTab == kTab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            TijoriHaptics.tick(navView)
                                            vm.selectKitchenTab(kTab)
                                        },
                                        icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) },
                                        label = { Text(label, fontSize = 11.sp) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = TijoriColors.TextBright,
                                            selectedTextColor = TijoriColors.KitchenAccent,
                                            unselectedIconColor = TijoriColors.TextDim,
                                            unselectedTextColor = TijoriColors.TextDim,
                                            indicatorColor = TijoriColors.KitchenSoft
                                        )
                                    )
                                }
                            }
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
                    targetState = activeSpace,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                    label = "spaceTransition"
                ) { space ->
                    if (space == AppSpace.Finance) {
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
                    } else {
                        if (!kitchen.profile.mappingCompleted) {
                            KitchenMappingScreen(
                                vm = vm,
                                onSnapZonePhoto = onSnapZonePhoto,
                                onSnapPantryCamera = onSnapPantryCamera,
                                onPickPantryGallery = onPickPantryGallery
                            )
                        } else {
                            AnimatedContent(
                                targetState = kitchenTab,
                                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                                label = "kitchenTabTransition"
                            ) { kTab ->
                                when (kTab) {
                                    KitchenTab.Tonight -> KitchenTonightScreen(vm = vm)
                                    KitchenTab.Chat -> KitchenChatScreen(
                                        vm = vm,
                                        onSnapChatCamera = onSnapChatCamera,
                                        onPickChatGallery = onPickChatGallery,
                                        onSuppressRelock = onSuppressRelock
                                    )
                                    KitchenTab.Saved -> KitchenSavedScreen(vm = vm)
                                    KitchenTab.Pantry -> KitchenPantryScreen(
                                        vm = vm,
                                        onSnapPantryCamera = onSnapPantryCamera,
                                        onPickPantryGallery = onPickPantryGallery
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-Screen Cook Mode overlay (above Scaffold, below AppLockOverlay so lock always wins)
        AnimatedVisibility(
            visible = activeCookMeal != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160))
        ) {
            activeCookMeal?.let { meal ->
                KitchenCookModeScreen(
                    vm = vm,
                    meal = meal,
                    onClose = { vm.closeCookMode() },
                    onSuppressRelock = onSuppressRelock
                )
            }
        }
    }

    // Finance Modals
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

    // Kitchen Modals
    pendingPantryScan?.let { (zId, list, photoPath) ->
        PantryScanReviewSheet(vm = vm, zoneId = zId, scanned = list, photoPath = photoPath)
    }
    manualPantrySheet?.let { (zId, dabbaId) ->
        ManualPantryItemSheet(vm = vm, initialZoneId = zId, consumeDabbaId = dabbaId)
    }
    mealSnapSheet?.let { (photoPath, hint) ->
        MealSnapReviewSheet(vm = vm, initialPhotoPath = photoPath, initialHint = hint)
    }
    kitchenImportSheet?.let { rawJson ->
        KitchenImportExportSheet(vm = vm, jsonText = rawJson, onPickJsonFile = onPickKitchenJsonClick)
    }
}
