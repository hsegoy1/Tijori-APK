package com.tijori.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AppLockOverlay(
    showBiometricButton: Boolean,
    onBiometricClick: () -> Unit,
    onVerifyPin: (String) -> Boolean,
    onUnlocked: () -> Unit
) {
    val view = LocalView.current
    var digits by remember { mutableStateOf("") }
    var wrongAttempt by remember { mutableStateOf(false) }

    fun pushDigit(d: String) {
        if (digits.length >= 4) return
        wrongAttempt = false
        val next = digits + d
        digits = next
        if (next.length == 4) {
            if (onVerifyPin(next)) {
                TijoriHaptics.confirm(view)
                onUnlocked()
            } else {
                TijoriHaptics.reject(view)
                wrongAttempt = true
                digits = ""
            }
        } else {
            TijoriHaptics.tick(view)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .systemBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(TijoriColors.AccentSoft)
                        .border(1.5.dp, TijoriColors.AccentBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = TijoriColors.Accent, modifier = Modifier.size(26.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tijori", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                    Text(".", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TijoriColors.Accent)
                }
                Text(
                    text = when {
                        wrongAttempt -> "Incorrect PIN — try again"
                        showBiometricButton -> "Face, fingerprint, or 4-digit PIN"
                        else -> "Enter 4-digit PIN"
                    },
                    fontSize = 13.sp,
                    color = if (wrongAttempt) TijoriColors.Due else TijoriColors.TextDim
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(4) { idx ->
                    val filled = idx < digits.length
                    val dotCol by animateColorAsState(
                        targetValue = when {
                            wrongAttempt -> TijoriColors.Due
                            filled -> TijoriColors.Accent
                            else -> TijoriColors.SurfaceAlt
                        },
                        animationSpec = tween(160),
                        label = "pinDot$idx"
                    )
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(dotCol)
                            .border(1.dp, if (filled) TijoriColors.AccentBorder else TijoriColors.Hairline, CircleShape)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("BIO", "0", "DEL")
            )
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        row.forEach { key ->
                            when (key) {
                                "BIO" -> {
                                    if (showBiometricButton) {
                                        Box(
                                            modifier = Modifier
                                                .size(72.dp)
                                                .clip(CircleShape)
                                                .background(TijoriColors.AccentSoft)
                                                .clickable {
                                                    TijoriHaptics.tick(view)
                                                    onBiometricClick()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.Face, contentDescription = "Face unlock", tint = TijoriColors.Accent, modifier = Modifier.size(20.dp))
                                                Icon(Icons.Rounded.Fingerprint, contentDescription = "Fingerprint unlock", tint = TijoriColors.Accent, modifier = Modifier.size(22.dp))
                                            }
                                        }
                                    } else {
                                        Spacer(Modifier.size(72.dp))
                                    }
                                }
                                "DEL" -> {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                if (digits.isNotEmpty()) {
                                                    TijoriHaptics.tick(view)
                                                    digits = digits.dropLast(1)
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Delete", tint = TijoriColors.TextDim, modifier = Modifier.size(24.dp))
                                    }
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(TijoriColors.Surface)
                                            .clickable { pushDigit(key) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = key,
                                            style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
                                            color = TijoriColors.TextBright
                                        )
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
