@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tijori.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun KitchenCookModeScreen(
    vm: TijoriViewModel,
    meal: MealSlotPlan,
    onClose: () -> Unit,
    onSuppressRelock: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val voiceHelper = remember { KitchenVoiceHelper(context) }
    val isRecording by voiceHelper.isRecording.collectAsState()
    val isSpeaking by voiceHelper.isSpeaking.collectAsState()

    var chefAnswer by remember { mutableStateOf("") }
    var isAskingChef by remember { mutableStateOf(false) }

    // Keep screen awake while cooking!
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            voiceHelper.release()
        }
    }

    BackHandler { onClose() }

    val cookTimers by vm.cookTimers.collectAsState()
    val doneSteps = remember(meal.title) { mutableStateListOf<Int>() }
    var nowWallMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var nowElapsedMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    val exactAllowed = remember { com.tijori.app.worker.CookTimerScheduler.canScheduleExact(context) }

    val mealPrefix = remember(meal.title) { "${meal.title.hashCode()}_" }
    val hasActiveMealTimer = cookTimers.values.any { it.key.startsWith(mealPrefix) && it.isRunning }

    // Live wall-clock tick — survives backgrounding and process death!
    LaunchedEffect(hasActiveMealTimer) {
        while (hasActiveMealTimer) {
            nowWallMs = System.currentTimeMillis()
            nowElapsedMs = android.os.SystemClock.elapsedRealtime()
            val finished = cookTimers.values.filter {
                it.key.startsWith(mealPrefix) && it.isRunning && it.endAtWallMs <= nowWallMs
            }
            for (t in finished) {
                TijoriHaptics.confirm(view)
                vm.finishCookTimerSilently(t.key)
                vm.showMessage("Timer done: ${t.stepLabel}")
            }
            delay(500L)
        }
    }

    val speechFallback = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val q = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (q.isNotBlank()) {
                scope.launch {
                    isAskingChef = true
                    val ans = vm.askCookModeChef(meal, q)
                    chefAnswer = ans
                    isAskingChef = false
                    voiceHelper.speak(ans)
                }
            }
        }
    }

    fun triggerVoiceQuestion() {
        if (isRecording) {
            val clip = voiceHelper.stopRecordingToBase64()
            if (clip != null) {
                scope.launch {
                    isAskingChef = true
                    val ans = vm.askCookModeChef(meal, "", clip.first, clip.second)
                    chefAnswer = ans
                    isAskingChef = false
                    voiceHelper.speak(ans)
                }
            }
        } else {
            voiceHelper.stopSpeaking()
            if (voiceHelper.startRecording()) {
                TijoriHaptics.confirm(view)
            } else {
                try {
                    onSuppressRelock()
                    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Chef a question…")
                    }
                    speechFallback.launch(i)
                } catch (ignored: Exception) {
                    vm.showMessage("Mic unavailable")
                }
            }
        }
    }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) triggerVoiceQuestion()
        else vm.showMessage("Allow mic permission for Ask Chef")
    }

    val vessels = remember(meal) { KitchenEngine.resolveVesselsUsed(meal) }

    Surface(
        color = TijoriColors.Bg,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onClose, modifier = Modifier.size(38.dp).clip(CircleShape).background(TijoriColors.Surface)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Cook Mode", tint = TijoriColors.TextBright, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("COOK MODE · ${KitchenEngine.shortSlotLabel(meal.slot).uppercase()} · ${meal.cookMinutes}m", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                        Text(meal.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.AccentSoft) {
                    Text(
                        "${meal.proteinG}g P · ${meal.kcal} kcal",
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Scrollable Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Full Vessels Used (ONLY shown inside Cook Mode!)
                if (vessels.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("VESSELS & GEAR", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                            vessels.forEach { v ->
                                val isWarning = v.contains("serving only", ignoreCase = true) || v.contains("warning", ignoreCase = true)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(
                                        if (isWarning) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircleOutline,
                                        contentDescription = null,
                                        tint = if (isWarning) TijoriColors.Due else TijoriColors.TextDim,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(v, fontSize = 13.sp, fontWeight = if (isWarning) FontWeight.SemiBold else FontWeight.Normal, color = if (isWarning) TijoriColors.Due else TijoriColors.Text)
                                }
                            }
                        }
                    }
                }

                // Solo Eyeball Ingredients
                if (meal.ingredients.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("SOLO PORTIONS (NO SCALE)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent)
                            meal.ingredients.forEach { ing ->
                                Text("• $ing", fontSize = 14.sp, color = TijoriColors.TextBright, lineHeight = 20.sp)
                            }
                        }
                    }
                }

                if (!exactAllowed && hasActiveMealTimer && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    Surface(
                        onClick = {
                            onSuppressRelock()
                            try {
                                val intent = Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                context.startActivity(intent)
                            } catch (ignored: Exception) {}
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = TijoriColors.KitchenSoft,
                        modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(16.dp))
                            Text(
                                "Allow Alarms & Reminders for exact background timer alerts.",
                                fontSize = 11.5.sp,
                                color = TijoriColors.TextBright,
                                modifier = Modifier.weight(1f)
                            )
                            Text("Enable", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                        }
                    }
                }

                // Step-by-step Cards with Checkboxes + Inline Persisted Countdown Timers
                Text("STEPS (${doneSteps.size}/${meal.steps.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextDim)
                meal.steps.forEachIndexed { idx, step ->
                    val checked = idx in doneSteps
                    val timers = remember(step) { KitchenEngine.extractStepTimers(step) }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (checked) TijoriColors.AccentSoft else TijoriColors.Surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (checked) TijoriColors.AccentBorder else TijoriColors.Hairline,
                                RoundedCornerShape(18.dp)
                            )
                            .clickable {
                                TijoriHaptics.tick(view)
                                if (checked) doneSteps.remove(idx) else doneSteps.add(idx)
                            }
                    ) {
                        Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                                Icon(
                                    if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (checked) TijoriColors.Accent else TijoriColors.KitchenAccent,
                                    modifier = Modifier.size(22.dp).padding(top = 2.dp)
                                )
                                Text(
                                    text = "${idx + 1}. $step",
                                    fontSize = 15.5.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = if (checked) FontWeight.Normal else FontWeight.Medium,
                                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (checked) TijoriColors.TextDim else TijoriColors.TextBright,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (timers.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    timers.forEach { secs ->
                                        val key = "${mealPrefix}${idx}_$secs"
                                        val tState = cookTimers[key]
                                        val running = tState?.isRunning == true
                                        val remaining = when {
                                            tState == null -> secs
                                            running -> {
                                                val wallLeft = ((tState.endAtWallMs - nowWallMs).coerceAtLeast(0L) + 999L) / 1000L
                                                val elLeft = if (tState.endAtElapsedMs > 0L) {
                                                    val diff = tState.endAtElapsedMs - nowElapsedMs
                                                    if (diff in -5000L..(secs * 1000L + 60_000L)) ((diff.coerceAtLeast(0L) + 999L) / 1000L) else wallLeft
                                                } else wallLeft
                                                elLeft.toInt().coerceAtLeast(0)
                                            }
                                            tState.pausedRemainingSec > 0 -> tState.pausedRemainingSec
                                            else -> secs
                                        }
                                        val hasPaused = tState != null && !running && tState.pausedRemainingSec > 0
                                        Surface(
                                            onClick = {
                                                TijoriHaptics.tick(view)
                                                if (running) {
                                                    vm.pauseCookTimer(key)
                                                } else {
                                                    vm.startOrResumeCookTimer(
                                                        timerKey = key,
                                                        mealTitle = meal.title,
                                                        stepLabel = step.take(64),
                                                        durationSec = secs
                                                    )
                                                }
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (running) TijoriColors.KitchenSolid else TijoriColors.Bg,
                                            modifier = Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    if (running) Icons.Rounded.Pause else Icons.Rounded.Timer,
                                                    contentDescription = null,
                                                    tint = if (running) TijoriColors.Bg else TijoriColors.KitchenAccent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = when {
                                                        running -> KitchenEngine.formatDurationChip(remaining)
                                                        hasPaused -> "Resume ${KitchenEngine.formatDurationChip(remaining)}"
                                                        else -> "Start ${KitchenEngine.formatDurationChip(secs)}"
                                                    },
                                                    style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                                                    color = if (running) TijoriColors.Bg else TijoriColors.KitchenAccent
                                                )
                                            }
                                        }
                                        if (running || hasPaused) {
                                            IconButton(
                                                onClick = {
                                                    TijoriHaptics.tick(view)
                                                    vm.resetCookTimer(key)
                                                },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Rounded.Replay, contentDescription = "Reset timer", tint = TijoriColors.TextDim, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Spoken Chef Answer Bubble
                AnimatedVisibility(visible = isAskingChef || chefAnswer.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = TijoriColors.KitchenSoft,
                        modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isAskingChef) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.KitchenAccent)
                                Text("Asking Chef…", fontSize = 13.sp, color = TijoriColors.TextBright)
                            } else {
                                Icon(
                                    if (isSpeaking) Icons.Rounded.VolumeUp else Icons.Rounded.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = TijoriColors.KitchenAccent,
                                    modifier = Modifier.size(18.dp).clickable {
                                        if (isSpeaking) voiceHelper.stopSpeaking() else voiceHelper.speak(chefAnswer)
                                    }
                                )
                                Text(chefAnswer, fontSize = 13.sp, color = TijoriColors.TextBright, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }

            // Bottom Action Bar: Ask Chef (Voice) | Done — Log Meal & Update Stock
            Surface(color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (ok) triggerVoiceQuestion() else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(
                            if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = "Ask Chef",
                            tint = if (isRecording) TijoriColors.Due else TijoriColors.KitchenAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(if (isRecording) "Send" else "Ask Chef", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            TijoriHaptics.confirm(view)
                            vm.logTonightMeal(meal, ateOutside = false)
                            onClose()
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Done · Log & Deduct", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}
