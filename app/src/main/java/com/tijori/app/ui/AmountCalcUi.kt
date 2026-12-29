package com.tijori.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.applyAmountCalcKey
import com.tijori.app.data.formatAmountExprPreview

/**
 * Compact 1-tap operator bar sitting directly beneath amount / split inputs so
 * space-as-plus, -, ×, ÷, =, and the expandable keypad are always 1 tap away regardless
 * of which Android keyboard layout is shown.
 */
@Composable
fun AmountCalcOperatorStrip(
    currentValue: String,
    isPadOpen: Boolean,
    onTogglePad: () -> Unit,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ops = listOf(
            "SPACE" to "␣ +",
            "-" to "−",
            "*" to "×",
            "/" to "÷",
            "=" to "="
        )
        ops.forEach { (key, label) ->
            val isEq = key == "="
            val isSpacePlus = key == "SPACE"
            Surface(
                onClick = {
                    val next = applyAmountCalcKey(currentValue, key)
                    if (isEq) TijoriHaptics.confirm(view) else TijoriHaptics.tick(view)
                    onValueChange(next)
                },
                shape = RoundedCornerShape(10.dp),
                color = when {
                    isEq -> TijoriColors.AccentSoft
                    isSpacePlus -> TijoriColors.SurfaceAlt
                    else -> TijoriColors.SurfaceAlt
                },
                modifier = Modifier
                    .weight(if (isSpacePlus) 1.25f else 1f)
                    .height(34.dp)
                    .then(
                        if (isEq) Modifier.border(1.dp, TijoriColors.AccentBorder, RoundedCornerShape(10.dp))
                        else Modifier.border(1.dp, TijoriColors.Hairline, RoundedCornerShape(10.dp))
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        style = TabularNumStyle.copy(
                            fontSize = if (isSpacePlus) 12.sp else 16.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (isEq) TijoriColors.Accent else TijoriColors.TextBright,
                        maxLines = 1
                    )
                }
            }
        }
        Surface(
            onClick = {
                TijoriHaptics.tick(view)
                onTogglePad()
            },
            shape = RoundedCornerShape(10.dp),
            color = if (isPadOpen) TijoriColors.AccentSoft else TijoriColors.SurfaceAlt,
            modifier = Modifier
                .width(42.dp)
                .height(34.dp)
                .border(
                    1.dp,
                    if (isPadOpen) TijoriColors.AccentBorder else TijoriColors.Hairline,
                    RoundedCornerShape(10.dp)
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPadOpen) Icons.Rounded.KeyboardHide else Icons.Rounded.Calculate,
                    contentDescription = if (isPadOpen) "Hide calculator" else "Open calculator",
                    tint = if (isPadOpen) TijoriColors.Accent else TijoriColors.TextDim,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Full dark-themed inline calculator keypad targeting whichever amount field is selected
 * (Total, Split Total, Your Share, Friend Share, or Branch Item).
 */
@Composable
fun AmountCalcKeypad(
    targetLabel: String,
    currentValue: String,
    onValueChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val preview = formatAmountExprPreview(currentValue)

    fun press(key: String) {
        val next = applyAmountCalcKey(currentValue, key)
        if (key == "=") TijoriHaptics.confirm(view) else TijoriHaptics.tick(view)
        onValueChange(next)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TijoriColors.Bg)
            .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Header showing active target & live expression preview
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Calc · $targetLabel",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = preview ?: (if (currentValue.isBlank()) "Space adds automatically (e.g. 10 20 = 30)" else currentValue),
                    style = TabularNumStyle.copy(fontSize = 12.sp),
                    color = if (preview != null) TijoriColors.TextBright else TijoriColors.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = {
                    TijoriHaptics.tick(view)
                    onClose()
                },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.SurfaceAlt
            ) {
                Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("Done", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                }
            }
        }

        // Utility row: C, (, ), ⌫
        CalcKeyRow(
            keys = listOf(
                CalcKeySpec("C", "C", bg = TijoriColors.DueSoft, fg = TijoriColors.Due, fontSizeSp = 14),
                CalcKeySpec("(", "(", bg = TijoriColors.SurfaceAlt, fg = TijoriColors.Text, fontSizeSp = 15),
                CalcKeySpec(")", ")", bg = TijoriColors.SurfaceAlt, fg = TijoriColors.Text, fontSizeSp = 15),
                CalcKeySpec("⌫", "⌫", bg = TijoriColors.SurfaceAlt, fg = TijoriColors.TextBright, fontSizeSp = 16)
            ),
            heightDp = 36,
            onPress = ::press
        )

        CalcKeyRow(
            keys = listOf(
                CalcKeySpec("7", "7"),
                CalcKeySpec("8", "8"),
                CalcKeySpec("9", "9"),
                CalcKeySpec("/", "÷", bg = TijoriColors.SegActive, fg = TijoriColors.Accent, fontSizeSp = 20)
            ),
            heightDp = 42,
            onPress = ::press
        )
        CalcKeyRow(
            keys = listOf(
                CalcKeySpec("4", "4"),
                CalcKeySpec("5", "5"),
                CalcKeySpec("6", "6"),
                CalcKeySpec("*", "×", bg = TijoriColors.SegActive, fg = TijoriColors.Accent, fontSizeSp = 20)
            ),
            heightDp = 42,
            onPress = ::press
        )
        CalcKeyRow(
            keys = listOf(
                CalcKeySpec("1", "1"),
                CalcKeySpec("2", "2"),
                CalcKeySpec("3", "3"),
                CalcKeySpec("-", "−", bg = TijoriColors.SegActive, fg = TijoriColors.Accent, fontSizeSp = 20)
            ),
            heightDp = 42,
            onPress = ::press
        )
        CalcKeyRow(
            keys = listOf(
                CalcKeySpec(".", "."),
                CalcKeySpec("0", "0"),
                CalcKeySpec("SPACE", "␣ +", bg = TijoriColors.SegActive, fg = TijoriColors.Accent, fontSizeSp = 14),
                CalcKeySpec("=", "=", bg = TijoriColors.AccentSolid, fg = TijoriColors.TextBright, fontSizeSp = 20)
            ),
            heightDp = 42,
            onPress = ::press
        )
    }
}

private data class CalcKeySpec(
    val key: String,
    val label: String,
    val bg: Color = TijoriColors.Surface,
    val fg: Color = TijoriColors.TextBright,
    val fontSizeSp: Int = 18
)

@Composable
private fun CalcKeyRow(
    keys: List<CalcKeySpec>,
    heightDp: Int,
    onPress: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        keys.forEach { spec ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(heightDp.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(spec.bg)
                    .border(1.dp, TijoriColors.Hairline.copy(alpha = 0.7f), RoundedCornerShape(11.dp))
                    .clickable { onPress(spec.key) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = spec.label,
                    style = TabularNumStyle.copy(
                        fontSize = spec.fontSizeSp.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = spec.fg,
                    maxLines = 1
                )
            }
        }
    }
}
