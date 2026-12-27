@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tijori.app.data.*
import kotlinx.coroutines.delay

@Composable
fun KitchenChatScreen(
    vm: TijoriViewModel,
    onSnapChatCamera: () -> Unit,
    onPickChatGallery: () -> Unit,
    onSuppressRelock: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val kitchen by vm.kitchen.collectAsState()
    val isSending by vm.isKitchenChatSending.collectAsState()
    val autoStartVoice by vm.kitchenChatAutoVoice.collectAsState()
    val pendingPhotos by vm.pendingChatPhotos.collectAsState()

    val voiceHelper = remember { KitchenVoiceHelper(context) }
    val isRecording by voiceHelper.isRecording.collectAsState()
    val isSpeaking by voiceHelper.isSpeaking.collectAsState()
    DisposableEffect(Unit) {
        onDispose { voiceHelper.release() }
    }

    var inputTxt by remember { mutableStateOf("") }
    var voiceModeOn by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var thinkingSeconds by remember { mutableIntStateOf(0) }
    var pendingSpeechFallback by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val messages = kitchen.chatHistory

    LaunchedEffect(messages.size, isSending) {
        if (messages.isNotEmpty() || isSending) {
            listState.animateScrollToItem((messages.size + if (isSending) 0 else -1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(isSending) {
        if (isSending) {
            thinkingSeconds = 0
            while (true) {
                delay(1000L)
                thinkingSeconds++
            }
        } else {
            thinkingSeconds = 0
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recSeconds = 0
            while (true) {
                delay(1000L)
                recSeconds++
                if (recSeconds >= 45) {
                    val clip = voiceHelper.stopRecordingToBase64()
                    if (clip != null) {
                        val attached = pendingPhotos.toList()
                        vm.sendKitchenChat(
                            userText = inputTxt.trim(),
                            audioB64 = clip.first,
                            audioMimeType = clip.second,
                            imagePaths = attached,
                            onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) }
                        )
                        inputTxt = ""
                    }
                    break
                }
            }
        } else {
            recSeconds = 0
        }
    }

    val speechFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                TijoriHaptics.confirm(view)
                vm.sendKitchenChat(
                    userText = spoken,
                    onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) }
                )
            }
        }
    }

    fun launchSpeechFallback() {
        try {
            onSuppressRelock()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak in Nepali or English…")
            }
            speechFallbackLauncher.launch(intent)
        } catch (ignored: Exception) {
            vm.showMessage("Voice input unavailable on this device")
        }
    }

    fun beginAudioRecording() {
        voiceHelper.stopSpeaking()
        val ok = voiceHelper.startRecording()
        if (ok) {
            TijoriHaptics.confirm(view)
        } else {
            launchSpeechFallback()
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginAudioRecording()
        else {
            pendingSpeechFallback = true
        }
    }

    LaunchedEffect(pendingSpeechFallback) {
        if (pendingSpeechFallback) {
            pendingSpeechFallback = false
            launchSpeechFallback()
        }
    }

    fun toggleRecord() {
        if (isRecording) {
            val clip = voiceHelper.stopRecordingToBase64()
            if (clip != null) {
                TijoriHaptics.confirm(view)
                val attached = pendingPhotos.toList()
                vm.sendKitchenChat(
                    userText = inputTxt.trim(),
                    audioB64 = clip.first,
                    audioMimeType = clip.second,
                    imagePaths = attached,
                    onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) }
                )
                inputTxt = ""
            } else {
                vm.showMessage("Voice note too short — hold or speak a bit longer")
            }
        } else {
            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) beginAudioRecording()
            else audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Handle auto-start voice trigger from Widget / long-press Quick Mic FAB
    LaunchedEffect(autoStartVoice) {
        if (autoStartVoice) {
            vm.consumeKitchenChatAutoVoice()
            voiceModeOn = true
            delay(180L)
            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) beginAudioRecording()
            else audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header with Talk (hands-free TTS) toggle + Clear + Space actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Chat", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    Text(".", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                }
                Text(
                    if (voiceModeOn) "Voice replies ON · Fast Gemini multimodal" else "Fast Gemini · Text + Voice + Multi-Photo",
                    fontSize = 11.sp,
                    color = if (voiceModeOn) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isSpeaking) {
                    Surface(
                        onClick = { voiceHelper.stopSpeaking() },
                        shape = RoundedCornerShape(999.dp),
                        color = TijoriColors.DueSoft
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.VolumeOff, contentDescription = "Stop speaking", tint = TijoriColors.Due, modifier = Modifier.size(15.dp))
                            Text("Stop", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.Due)
                        }
                    }
                }
                Surface(
                    onClick = {
                        voiceModeOn = !voiceModeOn
                        if (!voiceModeOn) voiceHelper.stopSpeaking()
                        TijoriHaptics.tick(view)
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = if (voiceModeOn) TijoriColors.KitchenSoft else TijoriColors.Surface,
                    modifier = if (voiceModeOn) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (voiceModeOn) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VolumeUp,
                            contentDescription = "Voice mode",
                            tint = if (voiceModeOn) TijoriColors.KitchenAccent else TijoriColors.TextDim,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            "Talk",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (voiceModeOn) TijoriColors.KitchenAccent else TijoriColors.TextDim
                        )
                    }
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = { vm.clearKitchenChat() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear chat", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                    }
                }
                TijoriSpaceHeaderActions(vm = vm, isKitchen = true)
            }
        }

        // Chat Messages Area
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = TijoriColors.KitchenSoft,
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(26.dp))
                        }
                    }
                    Text(
                        "Talk, snap, or type anything",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.TextBright
                    )
                    Text(
                        "Say \"chiura + 2 anda khaye\", \"bought chicken & eggs, milk finished\", or snap a plate/receipt. I'll show 1-tap cards to update Today, Pantry & Buy List.",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = TijoriColors.TextDim
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(
                            "Log what I forgot" to "I forgot to log my lunch earlier — help me log it",
                            "Just bought groceries" to "I just bought groceries, help me update pantry",
                            "Too tired — 15m dinner" to "Too tired for pressure cooker, give me a 15 min air fryer dinner",
                            "What's expiring?" to "What's expiring soon in my fridge and what should I cook tonight?"
                        ).forEach { (label, prompt) ->
                            Surface(
                                onClick = {
                                    TijoriHaptics.tick(view)
                                    vm.sendKitchenChat(prompt, onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) })
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = TijoriColors.Surface,
                                modifier = Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(999.dp))
                            ) {
                                Text(
                                    label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TijoriColors.KitchenAccent,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 6.dp,
                                bottomEnd = if (isUser) 6.dp else 18.dp
                            ),
                            color = if (isUser) TijoriColors.KitchenSoft else TijoriColors.Surface,
                            modifier = Modifier
                                .widthIn(max = 310.dp)
                                .then(if (isUser) Modifier.border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.5f), RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)) else Modifier)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val imgs = msg.allImagePaths()
                                if (imgs.size == 1) {
                                    val bmp = rememberThumbnailBitmap(imgs.first())
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = "Chat photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(12.dp))
                                        )
                                    }
                                } else if (imgs.size > 1) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        imgs.forEach { p ->
                                            val bmp = rememberThumbnailBitmap(p)
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp,
                                                    contentDescription = "Chat photo",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(92.dp).clip(RoundedCornerShape(12.dp))
                                                )
                                            }
                                        }
                                    }
                                }
                                if (msg.hasAudio) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Rounded.Mic, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(15.dp))
                                        Text(msg.text, fontSize = 13.sp, color = TijoriColors.TextBright)
                                    }
                                } else {
                                    Text(msg.text, fontSize = 13.5.sp, lineHeight = 19.sp, color = TijoriColors.TextBright)
                                }
                                if (!isUser && msg.modelUsed.isNotBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(msg.modelUsed, fontSize = 10.sp, color = TijoriColors.TextDim)
                                        Icon(
                                            Icons.Rounded.VolumeUp,
                                            contentDescription = "Read aloud",
                                            tint = TijoriColors.KitchenAccent.copy(alpha = 0.8f),
                                            modifier = Modifier.size(15.dp).clickable { voiceHelper.speak(msg.text) }
                                        )
                                    }
                                }
                            }
                        }

                        // Structured 1-Tap Action Cards
                        msg.actions.forEach { act ->
                            val applied = act.id in msg.appliedActionIds
                            val deductPreview = remember(act.id, kitchen.items) {
                                if (act.type == "LOG_MEAL" && !act.ateOutside) {
                                    KitchenEngine.computeAutoDeductions(kitchen, act.mealTitle, act.usesPantryNames)
                                        .map { "${it.pantryItemName} (-${it.portionsUsed})" }
                                } else emptyList()
                            }
                            val unmatchedNames = remember(act.id, kitchen.items) {
                                when (act.type) {
                                    "LOG_MEAL" -> if (!act.ateOutside && act.usesPantryNames.isNotEmpty()) {
                                        KitchenEngine.findUnmatchedPantryNames(kitchen, act.usesPantryNames)
                                    } else emptyList()
                                    "UPDATE_PANTRY" -> {
                                        val checks = act.pantryUpdates
                                            .filter { it.action != "ADD_OR_RESTOCK" }
                                            .map { it.name }
                                        if (checks.isNotEmpty()) KitchenEngine.findUnmatchedPantryNames(kitchen, checks) else emptyList()
                                    }
                                    else -> emptyList()
                                }
                            }
                            KitchenChatActionCard(
                                action = act,
                                applied = applied,
                                deductPreview = deductPreview,
                                unmatchedNames = unmatchedNames,
                                onApply = {
                                    TijoriHaptics.confirm(view)
                                    vm.applyKitchenChatAction(msg.id, act)
                                },
                                onSaveRule = if (act.type == "LOG_MEAL" && act.mealTitle.isNotBlank()) {
                                    {
                                        vm.addPreferenceRule("${act.mealTitle} ≈ ${act.kcal} kcal, ${act.proteinG}g P")
                                    }
                                } else null
                            )
                        }
                    }
                }
                if (isSending) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = TijoriColors.Surface
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = TijoriColors.KitchenAccent)
                                Text(
                                    if (thinkingSeconds > 0) "Thinking… ${thinkingSeconds}s" else "Thinking…",
                                    fontSize = 12.5.sp,
                                    color = TijoriColors.TextDim
                                )
                                Surface(
                                    onClick = {
                                        TijoriHaptics.tick(view)
                                        vm.cancelKitchenChat()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = TijoriColors.DueSoft,
                                    modifier = Modifier.border(1.dp, TijoriColors.DueBorder, RoundedCornerShape(999.dp))
                                ) {
                                    Text(
                                        "Cancel",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TijoriColors.Due,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Staged Multi-Photo Preview Strip (attach 1..6 pics + type your message together!)
        AnimatedVisibility(visible = pendingPhotos.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = TijoriColors.Surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${pendingPhotos.size}/6 photo${if (pendingPhotos.size == 1) "" else "s"} ready — add a note below, then send",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = TijoriColors.KitchenAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Clear",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.TextDim,
                            modifier = Modifier.clickable { vm.clearPendingChatPhotos() }.padding(horizontal = 6.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        pendingPhotos.forEach { path ->
                            val bmp = rememberThumbnailBitmap(path)
                            Box(modifier = Modifier.size(64.dp)) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "Attached photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(12.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(TijoriColors.SurfaceAlt),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Image, contentDescription = null, tint = TijoriColors.TextDim)
                                    }
                                }
                                Surface(
                                    onClick = { vm.removePendingChatPhoto(path) },
                                    shape = CircleShape,
                                    color = TijoriColors.Bg.copy(alpha = 0.88f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove photo", tint = TijoriColors.TextBright, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                        if (pendingPhotos.size < 6) {
                            Surface(
                                onClick = { onPickChatGallery() },
                                shape = RoundedCornerShape(12.dp),
                                color = TijoriColors.SurfaceAlt,
                                modifier = Modifier
                                    .size(64.dp)
                                    .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(12.dp))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Add more photos", tint = TijoriColors.KitchenAccent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recording indicator pill
        AnimatedVisibility(visible = isRecording) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.DueSoft,
                modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.DueBorder, RoundedCornerShape(999.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(TijoriColors.Due))
                        Text("Listening (Nepali / English)… ${recSeconds}s", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                    }
                    Text(
                        "Cancel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TijoriColors.Due,
                        modifier = Modifier.clickable { voiceHelper.cancelRecording() }.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        val canSend = (inputTxt.isNotBlank() || pendingPhotos.isNotEmpty()) && !isSending && !isRecording

        // Composer Bar: Camera | Gallery | Input | Mic | Send
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { onSnapChatCamera() },
                modifier = Modifier.size(40.dp).clip(CircleShape).background(TijoriColors.Surface)
            ) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = "Snap photo", tint = TijoriColors.KitchenAccent, modifier = Modifier.size(19.dp))
            }
            IconButton(
                onClick = { onPickChatGallery() },
                modifier = Modifier.size(40.dp).clip(CircleShape).background(TijoriColors.Surface)
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Pick photos", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
            }
            OutlinedTextField(
                value = inputTxt,
                onValueChange = { inputTxt = it },
                placeholder = {
                    Text(
                        if (pendingPhotos.isNotEmpty()) "Add details about photo(s)…" else "Ask, log meal, or restock…",
                        fontSize = 13.sp,
                        color = TijoriColors.TextDim
                    )
                },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TijoriColors.Surface,
                    unfocusedContainerColor = TijoriColors.Surface,
                    focusedBorderColor = TijoriColors.KitchenBorder,
                    unfocusedBorderColor = TijoriColors.Hairline,
                    focusedTextColor = TijoriColors.TextBright,
                    unfocusedTextColor = TijoriColors.Text
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (canSend) {
                        val txt = inputTxt.trim()
                        val attached = pendingPhotos.toList()
                        inputTxt = ""
                        vm.sendKitchenChat(txt, imagePaths = attached, onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) })
                    }
                }),
                modifier = Modifier.weight(1f)
            )
            // Mic button (always available to send voice note alone OR with staged photos!)
            Surface(
                onClick = { toggleRecord() },
                shape = CircleShape,
                color = if (isRecording) TijoriColors.Due else if (!canSend) TijoriColors.KitchenSolid else TijoriColors.SurfaceAlt,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecording) "Stop & send voice" else "Voice note",
                        tint = if (isRecording) TijoriColors.TextBright else if (!canSend) TijoriColors.Bg else TijoriColors.KitchenAccent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            if (canSend) {
                Surface(
                    onClick = {
                        val txt = inputTxt.trim()
                        val attached = pendingPhotos.toList()
                        inputTxt = ""
                        vm.sendKitchenChat(txt, imagePaths = attached, onReplyReady = { if (voiceModeOn) voiceHelper.speak(it) })
                    },
                    shape = CircleShape,
                    color = TijoriColors.KitchenSolid,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = TijoriColors.Bg, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun KitchenChatActionCard(
    action: KitchenChatAction,
    applied: Boolean,
    deductPreview: List<String> = emptyList(),
    unmatchedNames: List<String> = emptyList(),
    onApply: () -> Unit,
    onSaveRule: (() -> Unit)? = null
) {
    val badgeTitle = when (action.type) {
        "LOG_MEAL" -> "LOG MEAL"
        "UPDATE_PANTRY" -> "UPDATE PANTRY"
        "ADD_SHOP_ITEMS" -> "BUY LIST"
        "SWAP_TONIGHT" -> "SWAP TONIGHT"
        "SWAP_MEAL" -> "SWAP MEAL"
        "SAVE_RULE" -> "MEMORY"
        else -> "ACTION"
    }
    val ctaLabel = when {
        applied -> "Applied ✓"
        action.type == "LOG_MEAL" -> "Log"
        action.type == "UPDATE_PANTRY" -> "Apply"
        action.type == "ADD_SHOP_ITEMS" -> "Add"
        action.type == "SWAP_TONIGHT" || action.type == "SWAP_MEAL" -> "Swap"
        action.type == "SAVE_RULE" -> "Save"
        else -> "Apply"
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (applied) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
        modifier = Modifier
            .widthIn(max = 310.dp)
            .fillMaxWidth()
            .border(
                1.dp,
                if (applied) TijoriColors.AccentBorder else TijoriColors.KitchenBorder.copy(alpha = 0.6f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(badgeTitle, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (applied) TijoriColors.Accent else TijoriColors.KitchenAccent)
                    Text(
                        if (action.type == "SAVE_RULE" && action.ruleText.isNotBlank()) action.ruleText else action.summary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = TijoriColors.TextBright,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (action.type == "LOG_MEAL") {
                        val parts = buildList {
                            add(KitchenEngine.shortSlotLabel(action.mealSlot))
                            if (action.fiberG > 0) add("${action.fiberG}g fiber")
                            if (action.ateOutside) add("Outside")
                        }
                        Text(parts.joinToString(" · "), fontSize = 11.sp, color = TijoriColors.TextDim)
                    }
                    if (!applied && deductPreview.isNotEmpty()) {
                        Text(
                            "Deducts: ${deductPreview.joinToString(", ")}",
                            fontSize = 10.5.sp,
                            color = TijoriColors.KitchenAccent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!applied && unmatchedNames.isNotEmpty()) {
                        Text(
                            "Not matched in pantry: ${unmatchedNames.joinToString(", ")}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = TijoriColors.Due,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Button(
                    onClick = onApply,
                    enabled = !applied,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TijoriColors.KitchenSolid,
                        contentColor = TijoriColors.Bg,
                        disabledContainerColor = TijoriColors.AccentSoft,
                        disabledContentColor = TijoriColors.Accent
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(ctaLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            if (onSaveRule != null) {
                Text(
                    "Save as rule",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.TextDim,
                    modifier = Modifier
                        .clickable { onSaveRule() }
                        .padding(top = 2.dp)
                )
            }
        }
    }
}
