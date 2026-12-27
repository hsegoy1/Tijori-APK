package com.tijori.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Reusable layered dark-glass & gradient graphic components for Tijori Kitchen & Finance.
 */
@Composable
fun KitchenHeroSurface(
    modifier: Modifier = Modifier,
    topColor: Color = TijoriColors.KitchenGradTop,
    bottomColor: Color = TijoriColors.KitchenGradBot,
    borderColor: Color = TijoriColors.CardStrokeWarm,
    radius: Dp = 22.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(topColor, bottomColor)))
            .border(1.dp, borderColor, shape)
            .padding(15.dp),
        content = content
    )
}

@Composable
fun CulinaryMedallion(
    title: String,
    size: Dp = 38.dp,
    accentOverride: Color? = null
) {
    val l = title.lowercase()
    val (icon, tint, bg) = when {
        l.contains("chicken") || l.contains("sekuwa") || l.contains("grill") || l.contains("air") ->
            Triple(Icons.Rounded.LocalFireDepartment, accentOverride ?: TijoriColors.KitchenAccent, TijoriColors.KitchenSoft)
        l.contains("egg") || l.contains("omelette") || l.contains("anda") ->
            Triple(Icons.Rounded.EggAlt, accentOverride ?: TijoriColors.Committed, Color(0xFF2B2314))
        l.contains("coffee") || l.contains("chiya") || l.contains("shake") || l.contains("sattu") ->
            Triple(Icons.Rounded.LocalCafe, accentOverride ?: TijoriColors.Owed, Color(0xFF152030))
        l.contains("salad") || l.contains("saag") || l.contains("veg") || l.contains("gobhi") ->
            Triple(Icons.Rounded.Eco, accentOverride ?: TijoriColors.Free, TijoriColors.AccentSoft)
        l.contains("frozen") || l.contains("freezer") ->
            Triple(Icons.Rounded.AcUnit, accentOverride ?: TijoriColors.Freezer, TijoriColors.FreezerSoft)
        else ->
            Triple(Icons.Rounded.Restaurant, accentOverride ?: TijoriColors.KitchenAccent, TijoriColors.KitchenSoft)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.32f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.52f))
    }
}

@Composable
fun ZoneBadgeIcon(zoneKind: String, size: Dp = 28.dp) {
    val (icon, tint, bg) = when (zoneKind.uppercase()) {
        "FREEZER" -> Triple(Icons.Rounded.AcUnit, TijoriColors.Freezer, TijoriColors.FreezerSoft)
        "FRIDGE" -> Triple(Icons.Rounded.Kitchen, TijoriColors.Free, TijoriColors.AccentSoft)
        "SPICE" -> Triple(Icons.Rounded.LocalFlorist, TijoriColors.Due, TijoriColors.DueSoft)
        "COUNTER" -> Triple(Icons.Rounded.Countertops, TijoriColors.Text, TijoriColors.SurfaceAlt)
        else -> Triple(Icons.Rounded.Inventory2, TijoriColors.KitchenAccent, TijoriColors.KitchenSoft)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = zoneKind, tint = tint, modifier = Modifier.size(size * 0.58f))
    }
}

@Composable
fun MacroProgressTrack(
    label: String,
    current: Int,
    target: Int,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ratio = if (target > 0) (current.toFloat() / target.toFloat()).coerceIn(0f, 1f) else 0f
    val animRatio by animateFloatAsState(targetValue = ratio, animationSpec = tween(420), label = "macroBar")
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(label, fontSize = 11.sp, color = TijoriColors.TextDim, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "$current",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TijoriColors.TextBright,
                    style = TabularNumStyle
                )
                Text(
                    "/$target$unit",
                    fontSize = 11.sp,
                    color = TijoriColors.TextDim,
                    style = TabularNumStyle,
                    modifier = Modifier.padding(bottom = 1.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF232A33))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animRatio.coerceAtLeast(if (current > 0) 0.04f else 0f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.72f), accent)))
            )
        }
    }
}

@Composable
fun HomeVsOutsideSplitBar(
    homeRs: Double,
    outsideRs: Double,
    budgetRs: Double,
    modifier: Modifier = Modifier
) {
    val total = (homeRs + outsideRs).coerceAtLeast(0.0)
    val homeFrac = if (total > 0.5) (homeRs / total).toFloat().coerceIn(0f, 1f) else 0.5f
    val budgetPct = if (budgetRs > 0.5) (total / budgetRs).toFloat().coerceIn(0f, 1f) else 0f
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Home Rs. ${homeRs.roundToInt()}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TijoriColors.Free,
                maxLines = 1
            )
            Text(
                "Outside Rs. ${outsideRs.roundToInt()}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TijoriColors.Due,
                maxLines = 1
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(TijoriColors.SurfaceAlt),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (total <= 0.5) {
                Box(Modifier.fillMaxSize().background(TijoriColors.ChartBarMuted))
            } else {
                if (homeFrac > 0.02f) {
                    Box(Modifier.weight(homeFrac).fillMaxHeight().background(TijoriColors.Free))
                }
                if (1f - homeFrac > 0.02f) {
                    Box(Modifier.weight(1f - homeFrac).fillMaxHeight().background(TijoriColors.Due))
                }
            }
        }
        Text(
            "MTD Rs. ${total.roundToInt()} / Rs. ${budgetRs.roundToInt()} (${(budgetPct * 100).roundToInt()}%)",
            fontSize = 10.5.sp,
            color = TijoriColors.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StarRatingRow(
    rating: Int,
    onRate: (Int) -> Unit,
    starSize: Dp = 18.dp
) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        for (s in 1..5) {
            Icon(
                imageVector = if (s <= rating) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = "Rate $s stars",
                tint = if (s <= rating) TijoriColors.KitchenAccent else TijoriColors.TextDim.copy(alpha = 0.5f),
                modifier = Modifier
                    .size(starSize)
                    .clickable { onRate(s) }
            )
        }
    }
}

@Composable
fun CompactKcalProteinPill(kcal: Int, proteinG: Int) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = TijoriColors.AccentSoft,
        modifier = Modifier.border(1.dp, TijoriColors.CardStrokeMint, RoundedCornerShape(999.dp))
    ) {
        Text(
            "$kcal · ${proteinG}g P",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TijoriColors.Free,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun QuickIconPillButton(
    label: String,
    icon: ImageVector,
    bgColor: Color,
    contentColor: Color,
    borderColor: Color = Color.Transparent,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        modifier = modifier
            .height(40.dp)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = contentColor, maxLines = 1, softWrap = false)
        }
    }
}
