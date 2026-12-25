package com.tijori.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.tijori.app.data.fmtRs

/**
 * Unified tactile feedback helper tuned for crisp One UI / S24 Ultra linear motor feel.
 *  - tick():    light crisp tap (keypad, tabs, filters, SpaceToggle)
 *  - confirm(): satisfying success pulse (save, check-off, restock, biometric unlock)
 *  - reject():  soft warning double-buzz (wrong PIN, delete, failed biometric)
 */
object TijoriHaptics {
    fun tick(view: View?) {
        view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm(view: View?) {
        if (view == null) return
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(code)
    }

    fun reject(view: View?) {
        if (view == null) return
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }
}

/**
 * Displays an amount with Selective Privacy + Press-and-Hold "Quick Peek":
 * when `masked == true`, shows "• • • • •", and pressing & holding reveals the exact figure
 * only while the finger stays down, hiding immediately on release.
 */
@Composable
fun QuickPeekAmount(
    amount: Double,
    masked: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = false
) {
    var peeking by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val effectiveMasked = masked && !peeking

    Text(
        text = if (effectiveMasked) "• • • • •" else "$prefix${fmtRs(amount, masked = false)}",
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        softWrap = softWrap,
        modifier = modifier.then(
            if (masked) {
                Modifier.pointerInput(amount, masked) {
                    detectTapGestures(
                        onPress = {
                            peeking = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            try {
                                tryAwaitRelease()
                            } finally {
                                peeking = false
                            }
                        }
                    )
                }
            } else Modifier
        )
    )
}
