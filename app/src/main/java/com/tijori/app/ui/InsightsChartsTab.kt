package com.tijori.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

object ChartPalette {
    val Violet = Color(0xFF8B6BFF)
    val Emerald = Color(0xFF2CC896)
    val Amber = Color(0xFFF49B42)
    val Sky = Color(0xFF5A9BFF)
    val Rose = Color(0xFFF06292)
    val Coral = Color(0xFFEF6C57)
    val Positive = Emerald
    val Negative = Coral
    val PositiveSoft = Color(0x222CC896)
    val NegativeSoft = Color(0x22EF6C57)
    val GridLine = Color(0x14FFFFFF)
    val Track = Color(0xFF232A33)
    val TooltipBg = Color(0xFF222933)
    val TickMinor = Color(0x28FFFFFF)
    val TickMajor = Color(0x45FFFFFF)
    val HighlightCol = Color(0x18FFFFFF)
    val Series: List<Color> = listOf(Violet, Emerald, Amber, Sky, Rose)

    fun colorAt(idx: Int): Color = Series[((idx % Series.size) + Series.size) % Series.size]
}

private val CAPTION_RS_REGEX = Regex("""Rs\.?\s*[-+]?[0-9][0-9,]*(?:\.[0-9]+)?[KkMm]?""")

private fun maskCaptionIfHidden(text: String, hidden: Boolean): String {
    if (!hidden) return text
    return text.replace(CAPTION_RS_REGEX, "••••")
}

private fun formatRsMasked(amount: Double, hidden: Boolean): String =
    if (hidden) "••••" else fmtRs(amount, masked = false)

private fun formatCompactMasked(amount: Double, hidden: Boolean): String =
    FinanceChartsEngine.formatCompactRs(amount, masked = hidden)

@Composable
fun InsightsChartsTab(
    vm: TijoriViewModel,
    entries: List<Entry>,
    rentLedger: RentLedger?,
    hidden: Boolean
) {
    val view = LocalView.current
    val timeframe by vm.chartTimeframe.collectAsState()
    val monthlySavingsGoal by vm.monthlySavingsGoal.collectAsState()
    val chartAnnMap by vm.chartAnnotations.collectAsState()
    val chartAiLoading by vm.chartAiLoading.collectAsState()

    val data = remember(entries, rentLedger, timeframe, monthlySavingsGoal) {
        FinanceChartsEngine.buildDashboardData(
            entries = entries,
            rentLedger = rentLedger,
            timeframe = timeframe,
            monthlySavingsGoal = monthlySavingsGoal
        )
    }

    LaunchedEffect(data.dataHash, timeframe) {
        vm.loadChartAnnotationsIfNeeded(data, forceRefresh = false)
    }

    val offlineFallback = remember(data.dataHash) { FinanceChartsEngine.buildOfflineChartCaptions(data) }
    val activeAnn = chartAnnMap[timeframe.key]?.takeIf { it.dataHash == data.dataHash } ?: offlineFallback
    val statusText = when {
        chartAiLoading -> "Updating AI…"
        !activeAnn.isOfflineFallback -> "AI captions · Live"
        else -> "Local math · Offline"
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        // Global Timeframe Filter Row + AI Refresh status
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChartTimeframe.values().forEach { tf ->
                    val selected = tf == timeframe
                    val bg by animateColorAsState(
                        if (selected) TijoriColors.SegActive else TijoriColors.Surface,
                        tween(180),
                        label = "tf_${tf.key}"
                    )
                    Surface(
                        onClick = {
                            if (!selected) {
                                TijoriHaptics.tick(view)
                                vm.setChartTimeframe(tf)
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selected) TijoriColors.CardStroke else TijoriColors.Hairline
                        )
                    ) {
                        Text(
                            text = tf.label,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) TijoriColors.TextBright else TijoriColors.TextDim,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                    }
                }
            }
            Surface(
                onClick = {
                    if (!chartAiLoading) {
                        TijoriHaptics.tick(view)
                        vm.loadChartAnnotationsIfNeeded(data, forceRefresh = true)
                    }
                },
                shape = RoundedCornerShape(999.dp),
                color = TijoriColors.Surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, TijoriColors.CardStroke)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (chartAiLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.6.dp, color = TijoriColors.Accent)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh AI captions", tint = TijoriColors.Accent, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = if (chartAiLoading) "AI…" else "AI",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.TextBright,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Sleek AI Spotlight Banner
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = TijoriColors.Surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, TijoriColors.CardStrokeMint),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = TijoriColors.Accent,
                    modifier = Modifier.size(16.dp).padding(top = 2.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = maskCaptionIfHidden(activeAnn.spotlight, hidden),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 18.sp,
                        color = TijoriColors.TextBright,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        fontSize = 10.5.sp,
                        color = if (!activeAnn.isOfflineFallback) TijoriColors.Accent else TijoriColors.TextDim
                    )
                }
            }
        }

        // Chart 1: Spending Mix (Segmented Radial Donut + 60 Watch-Dial Ticks)
        SpendingMixDonutCard(
            data = data.spendingMix,
            caption = maskCaptionIfHidden(activeAnn.captions["mix"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 2: Monthly Targets & Pace (Concentric Multi-Ring Activity Gauge)
        MonthlyRingsCard(
            data = data.monthlyRings,
            caption = maskCaptionIfHidden(activeAnn.captions["rings"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 3: Income vs. Spend Trend (Dual Smooth Spline Line | Area + Live Split Bar)
        CashflowTrendCard(
            data = data.cashflowTrend,
            caption = maskCaptionIfHidden(activeAnn.captions["trend"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 4: Spending Rhythm (Grouped | Stacked | 100% Morphing Bar Chart)
        SpendingRhythmBarCard(
            data = data.weekdayRhythm,
            caption = maskCaptionIfHidden(activeAnn.captions["rhythm"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 5: Where Your Income Went (Cascading Waterfall Chart)
        IncomeWaterfallCard(
            data = data.waterfall,
            caption = maskCaptionIfHidden(activeAnn.captions["waterfall"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 6: Daily Balance Pulse + Spend Volume (Dual-Pane Scrubber)
        CashPulseDualPaneCard(
            data = data.cashPulse,
            caption = maskCaptionIfHidden(activeAnn.captions["pulse"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 7a: Monthly Budget Target 270° Arc
        BudgetPaceArcCard(
            data = data.budgetArc,
            caption = maskCaptionIfHidden(activeAnn.captions["budget"].orEmpty(), hidden),
            hidden = hidden
        )

        // Chart 7b: Daily Spend Intensity Heatmap Calendar
        DailySpendHeatmapCard(
            data = data.spendHeatmap,
            highlightDate = activeAnn.highlightDate,
            caption = maskCaptionIfHidden(activeAnn.captions["heatmap"].orEmpty(), hidden),
            hidden = hidden
        )
    }
}

// ═══════════════════════════════════════════════════════════════
// SHARED PRIMITIVES: ChartCard, SegmentedToggle, DeltaPill,
// AnimatedOdometerText, ChartFloatingTooltip
// ═══════════════════════════════════════════════════════════════

@Composable
private fun ChartCard(
    title: String,
    caption: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = TijoriColors.Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, TijoriColors.CardStroke),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.TextBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                trailing?.invoke()
            }
            content()
            if (caption.isNotBlank()) {
                HorizontalDivider(color = TijoriColors.Hairline, thickness = 1.dp)
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = TijoriColors.Accent,
                        modifier = Modifier.size(13.dp).padding(top = 2.dp)
                    )
                    Text(
                        text = caption,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactModeToggle(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = TijoriColors.SurfaceAlt
    ) {
        Row(modifier = Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { idx, lbl ->
                val active = idx == selectedIndex
                val bg by animateColorAsState(
                    targetValue = if (active) TijoriColors.SegActive else Color.Transparent,
                    animationSpec = tween(180),
                    label = "toggle_$lbl"
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg)
                        .clickable {
                            if (!active) {
                                TijoriHaptics.tick(view)
                                onSelect(idx)
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = lbl,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) TijoriColors.TextBright else TijoriColors.TextDim,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun DeltaPill(text: String, isPositive: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isPositive) ChartPalette.PositiveSoft else ChartPalette.NegativeSoft
    ) {
        Text(
            text = text,
            style = TabularNumStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = if (isPositive) ChartPalette.Positive else ChartPalette.Negative,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun AnimatedOdometerText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        val len = text.length
        for (i in 0 until len) {
            val ch = text[i]
            val slotKey = len - 1 - i
            key(slotKey) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val up = targetState >= initialState
                        (slideInVertically(
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f)
                        ) { h -> if (up) h / 2 else -h / 2 } + fadeIn(tween(140)))
                            .togetherWith(
                                slideOutVertically(
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f)
                                ) { h -> if (up) -h / 2 else h / 2 } + fadeOut(tween(100))
                            )
                    },
                    label = "odo_$slotKey"
                ) { c ->
                    Text(
                        text = c.toString(),
                        style = style.merge(TabularNumStyle),
                        color = color,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

private data class TooltipRow(val color: Color, val label: String, val value: String)

@Composable
private fun ChartFloatingTooltip(
    header: String,
    rows: List<TooltipRow>,
    anchorX: Float,
    anchorY: Float,
    containerWidthPx: Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var tipSize by remember { mutableStateOf(IntSize.Zero) }
    val padPx = with(density) { 8.dp.toPx() }
    val targetX = if (tipSize.width > 0) {
        val tryRight = anchorX + padPx * 1.5f
        if (tryRight + tipSize.width <= containerWidthPx - padPx) tryRight
        else (anchorX - tipSize.width - padPx * 1.5f).coerceAtLeast(padPx)
    } else anchorX.coerceAtLeast(padPx)
    val targetY = (anchorY - tipSize.height - padPx).coerceAtLeast(0f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ChartPalette.TooltipBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, TijoriColors.CardStroke),
        modifier = modifier
            .offset { IntOffset(targetX.roundToInt(), targetY.roundToInt()) }
            .shadow(8.dp, RoundedCornerShape(14.dp))
            .onSizeChanged { tipSize = it }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = header,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = TijoriColors.TextDim,
                maxLines = 1
            )
            rows.forEach { r ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(r.color)
                    )
                    Text(
                        text = r.label,
                        fontSize = 11.sp,
                        color = TijoriColors.Text,
                        maxLines = 1
                    )
                    Text(
                        text = r.value,
                        style = TabularNumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawDashedHLine(color: Color, y: Float, startX: Float = 0f, endX: Float = size.width) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
    drawLine(
        color = color,
        start = Offset(startX, y),
        end = Offset(endX, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dash
    )
}

private fun DrawScope.drawDashedVLine(color: Color, x: Float, startY: Float = 0f, endY: Float = size.height) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
    drawLine(
        color = color,
        start = Offset(x, startY),
        end = Offset(x, endY),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dash
    )
}

// ═══════════════════════════════════════════════════════════════
// CHART 1: SPENDING MIX (Segmented Donut + 60 Watch-Dial Ticks)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun SpendingMixDonutCard(
    data: SpendingMixData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var selectedIdx by remember(data.totalSpend) { mutableStateOf<Int?>(null) }
    val activeSlice = selectedIdx?.let { data.slices.getOrNull(it) }

    val centerLabel = activeSlice?.label ?: "Total spend"
    val centerAmt = activeSlice?.amount ?: data.totalSpend
    val sweepAnim by animateFloatAsState(
        targetValue = if (data.slices.isEmpty()) 0f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 170f),
        label = "donutSweep"
    )

    // Pre-allocate slice animation states (max 5 slices)
    val arcAlphas = (0 until 5).map { idx ->
        animateFloatAsState(
            targetValue = if (selectedIdx == null || selectedIdx == idx) 1f else 0.22f,
            animationSpec = tween(220),
            label = "arcAlpha$idx"
        ).value
    }
    val arcWidths = (0 until 5).map { idx ->
        animateDpAsState(
            targetValue = if (selectedIdx == idx) 21.dp else 18.dp,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 280f),
            label = "arcWidth$idx"
        ).value
    }

    // Angle ranges for tap hit-testing
    val angleRanges = remember(data.slices) {
        val gap = if (data.slices.size <= 1) 0f else 7f
        val totalGap = gap * data.slices.size
        val usable = (360f - totalGap).coerceAtLeast(60f)
        var start = -90f
        data.slices.map { s ->
            val share = if (data.totalSpend > 0.01) (s.amount / data.totalSpend).toFloat() else 0f
            val sweep = (share * usable).coerceAtLeast(if (data.slices.size == 1) 360f else 4f)
            val range = start to (start + sweep)
            start += sweep + gap
            range
        }
    }

    ChartCard(title = "Spending mix", caption = caption) {
        if (data.slices.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text("No expenses logged for this range yet.", fontSize = 13.sp, color = TijoriColors.TextDim)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(212.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .size(204.dp)
                        .pointerInput(data.slices, angleRanges) {
                            detectTapGestures { pos ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dx = pos.x - cx
                                val dy = pos.y - cy
                                val dist = hypot(dx, dy)
                                val outerR = min(size.width, size.height) / 2f
                                if (dist < outerR * 0.56f) {
                                    if (selectedIdx != null) {
                                        TijoriHaptics.tick(view)
                                        selectedIdx = null
                                    }
                                    return@detectTapGestures
                                }
                                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                if (deg < -90f) deg += 360f
                                val hit = angleRanges.indexOfFirst { (s, e) -> deg in s..e }
                                if (hit >= 0) {
                                    TijoriHaptics.tick(view)
                                    selectedIdx = if (selectedIdx == hit) null else hit
                                }
                            }
                        }
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val ringRadius = (min(size.width, size.height) / 2f) - 14.dp.toPx()

                    // Empty subtle track
                    drawCircle(
                        color = ChartPalette.Track.copy(alpha = 0.55f),
                        radius = ringRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 18.dp.toPx())
                    )

                    // Inner 60 Watch-Dial Tick Ruler
                    val tickOuter = ringRadius - 15.dp.toPx()
                    for (t in 0 until 60) {
                        val angleRad = Math.toRadians((t * 6.0) - 90.0)
                        val isMajor = t % 5 == 0
                        val len = if (isMajor) 7.dp.toPx() else 4.dp.toPx()
                        val innerR = tickOuter - len
                        drawLine(
                            color = if (isMajor) ChartPalette.TickMajor else ChartPalette.TickMinor,
                            start = Offset(cx + cos(angleRad).toFloat() * innerR, cy + sin(angleRad).toFloat() * innerR),
                            end = Offset(cx + cos(angleRad).toFloat() * tickOuter, cy + sin(angleRad).toFloat() * tickOuter),
                            strokeWidth = if (isMajor) 1.4.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Capsule arcs with crisp angular gaps
                    data.slices.forEachIndexed { idx, slice ->
                        val (rawStart, rawEnd) = angleRanges[idx]
                        val sweep = (rawEnd - rawStart) * sweepAnim
                        if (sweep <= 0.5f) return@forEachIndexed
                        val sw = arcWidths[idx].toPx()
                        drawArc(
                            color = ChartPalette.colorAt(slice.colorIndex).copy(alpha = arcAlphas[idx]),
                            startAngle = rawStart,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(cx - ringRadius, cy - ringRadius),
                            size = Size(ringRadius * 2f, ringRadius * 2f),
                            style = Stroke(width = sw, cap = StrokeCap.Round)
                        )
                    }
                }

                // Center readout
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AnimatedContent(
                        targetState = centerLabel,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "donutLbl"
                    ) { lbl ->
                        Text(
                            text = lbl,
                            fontSize = 11.5.sp,
                            color = TijoriColors.TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AnimatedOdometerText(
                        text = formatRsMasked(centerAmt, hidden),
                        style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright
                    )
                }
            }

            // Interactive Legend Table
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                data.slices.forEachIndexed { idx, slice ->
                    val isSel = selectedIdx == idx
                    val rowBg by animateColorAsState(
                        if (isSel) TijoriColors.SurfaceAlt else Color.Transparent,
                        tween(160),
                        label = "mixRow$idx"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(rowBg)
                            .clickable {
                                TijoriHaptics.tick(view)
                                selectedIdx = if (isSel) null else idx
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(ChartPalette.colorAt(slice.colorIndex))
                        )
                        Text(
                            text = slice.label,
                            fontSize = 12.5.sp,
                            color = if (selectedIdx == null || isSel) TijoriColors.Text else TijoriColors.TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatRsMasked(slice.amount, hidden),
                            style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                            color = TijoriColors.TextBright,
                            maxLines = 1
                        )
                        Text(
                            text = "${slice.pct}%",
                            style = TabularNumStyle.copy(fontSize = 11.5.sp),
                            color = TijoriColors.TextDim,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(34.dp)
                        )
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 2: MONTHLY RINGS (Concentric Multi-Ring Activity Gauge)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun MonthlyRingsCard(
    data: MonthlyRingsData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var modeIdx by remember { mutableIntStateOf(1) } // 0 = Last Mo, 1 = This Mo
    var isolatedIdx by remember { mutableStateOf<Int?>(null) }
    val snapshot = if (modeIdx == 0) data.lastMonth else data.thisMonth
    val activeRing = isolatedIdx?.let { snapshot.rings.getOrNull(it) }

    val animProgress = (0 until 4).map { idx ->
        animateFloatAsState(
            targetValue = snapshot.rings.getOrNull(idx)?.progress ?: 0f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 200f),
            label = "ringProg$idx"
        ).value
    }
    val ringAlphas = (0 until 4).map { idx ->
        animateFloatAsState(
            targetValue = if (isolatedIdx == null || isolatedIdx == idx) 1f else 0.20f,
            animationSpec = tween(220),
            label = "ringAlpha$idx"
        ).value
    }

    ChartCard(
        title = "Monthly rings",
        caption = caption,
        trailing = {
            CompactModeToggle(
                options = listOf("Last Mo", "This Mo"),
                selectedIndex = modeIdx,
                onSelect = { modeIdx = it; isolatedIdx = null }
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().height(198.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .size(192.dp)
                        .pointerInput(snapshot) {
                            detectTapGestures { pos ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dist = hypot(pos.x - cx, pos.y - cy)
                                val outerR = (min(size.width, size.height) / 2f) - 8.dp.toPx()
                                val step = 14.dp.toPx()
                                val hit = (0 until 4).firstOrNull { i ->
                                    val r = outerR - i * step
                                    abs(dist - r) <= 8.dp.toPx()
                                }
                                TijoriHaptics.tick(view)
                                isolatedIdx = if (hit == null || isolatedIdx == hit) null else hit
                            }
                        }
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerR = (min(size.width, size.height) / 2f) - 8.dp.toPx()
                    val strokePx = 10.dp.toPx()
                    val stepPx = 14.dp.toPx()

                    snapshot.rings.forEachIndexed { idx, ring ->
                        val r = outerR - idx * stepPx
                        val col = ChartPalette.colorAt(ring.colorIndex)
                        drawCircle(
                            color = ChartPalette.Track.copy(alpha = if (isolatedIdx == null || isolatedIdx == idx) 1f else 0.35f),
                            radius = r,
                            center = Offset(cx, cy),
                            style = Stroke(width = strokePx)
                        )
                        val sweep = 360f * animProgress[idx]
                        if (sweep > 0.5f) {
                            drawArc(
                                color = col.copy(alpha = ringAlphas[idx]),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(cx - r, cy - r),
                                size = Size(r * 2f, r * 2f),
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = activeRing?.label?.substringBefore(" ") ?: "Spent",
                        fontSize = 10.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1
                    )
                    AnimatedOdometerText(
                        text = if (activeRing != null) "${activeRing.pct}%" else formatCompactMasked(snapshot.centerSpend, hidden),
                        style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                snapshot.rings.forEachIndexed { idx, ring ->
                    val isSel = isolatedIdx == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) TijoriColors.SurfaceAlt else Color.Transparent)
                            .clickable {
                                TijoriHaptics.tick(view)
                                isolatedIdx = if (isSel) null else idx
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(ChartPalette.colorAt(ring.colorIndex))
                        )
                        Text(
                            text = ring.label,
                            fontSize = 12.5.sp,
                            color = if (isolatedIdx == null || isSel) TijoriColors.Text else TijoriColors.TextDim,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        AnimatedOdometerText(
                            text = formatRsMasked(ring.valueRs, hidden),
                            style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                            color = TijoriColors.TextBright
                        )
                        Text(
                            text = "${ring.pct}%",
                            style = TabularNumStyle.copy(fontSize = 11.5.sp),
                            color = TijoriColors.TextDim,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(38.dp)
                        )
                    }
                }
                Text(
                    text = "Full ring = monthly benchmark (${snapshot.monthLabel})",
                    fontSize = 11.sp,
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 3: INCOME VS. SPEND TREND (Line | Area + Live Split Bar)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun CashflowTrendCard(
    data: CashflowTrendData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var modeIdx by remember { mutableIntStateOf(1) } // 0 = Line, 1 = Area
    var scrubIdx by remember { mutableStateOf<Int?>(null) }
    var canvasWidthPx by remember { mutableFloatStateOf(0f) }

    val areaAlpha by animateFloatAsState(
        targetValue = if (modeIdx == 1) 1f else 0f,
        animationSpec = tween(260),
        label = "areaAlpha"
    )

    val activePt = scrubIdx?.let { data.points.getOrNull(it) }
    val footerIncome = activePt?.income ?: data.totalIncome
    val footerSpend = activePt?.spend ?: data.totalSpend
    val footerSum = footerIncome + footerSpend
    val footerIncPct = if (footerSum > 0.01) round((footerIncome / footerSum) * 100.0).toInt() else 50
    val footerSpdPct = (100 - footerIncPct).coerceAtLeast(0)
    val animatedIncRatio by animateFloatAsState(
        targetValue = if (footerSum > 0.01) (footerIncome / footerSum).toFloat().coerceIn(0.05f, 0.95f) else 0.5f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 300f),
        label = "splitRatio"
    )

    val heroText = if (data.totalIncome > 0.5) {
        "Saved ${String.format(Locale.US, "%.1f", data.savingsRatePct)}%"
    } else {
        formatCompactMasked(data.totalSpend, hidden)
    }

    ChartCard(
        title = "Cashflow trend",
        caption = caption,
        trailing = {
            CompactModeToggle(
                options = listOf("Line", "Area"),
                selectedIndex = modeIdx,
                onSelect = { modeIdx = it }
            )
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (data.totalIncome <= 0.5 && hidden) "••••" else heroText,
                style = TabularNumStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = TijoriColors.TextBright
            )
            data.deltaPtsVsPrior?.let { dp ->
                DeltaPill(
                    text = "${FinanceChartsEngine.formatSignedPctDelta(dp, " pts")} vs prior",
                    isPositive = dp >= 0.0
                )
            }
        }

        val maxVal = max(
            1000.0,
            max(data.points.maxOfOrNull { it.income } ?: 0.0, data.points.maxOfOrNull { it.spend } ?: 0.0) * 1.15
        )
        val density = LocalDensity.current

        Box(modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(modifier = Modifier.fillMaxWidth().height(172.dp)) {
                    // Left Y-axis compact labels
                    Column(
                        modifier = Modifier.width(38.dp).fillMaxHeight().padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        for (lvl in 3 downTo 0) {
                            Text(
                                text = FinanceChartsEngine.formatAxisCompact(maxVal * (lvl / 3.0), masked = hidden),
                                style = TabularNumStyle.copy(fontSize = 10.sp),
                                color = TijoriColors.TextDim,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onSizeChanged { canvasWidthPx = it.width.toFloat() }
                            .pointerInput(data.points) {
                                detectTapGestures(
                                    onTap = { pos ->
                                        if (data.points.isEmpty()) return@detectTapGestures
                                        val step = size.width.toFloat() / max(1, data.points.size - 1)
                                        val idx = (pos.x / step).roundToInt().coerceIn(0, data.points.lastIndex)
                                        TijoriHaptics.tick(view)
                                        scrubIdx = if (scrubIdx == idx) null else idx
                                    }
                                )
                            }
                            .pointerInput(data.points) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { scrubIdx = null },
                                    onDragCancel = { scrubIdx = null },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        if (data.points.isEmpty()) return@detectHorizontalDragGestures
                                        val step = size.width.toFloat() / max(1, data.points.size - 1)
                                        val idx = (change.position.x / step).roundToInt().coerceIn(0, data.points.lastIndex)
                                        if (idx != scrubIdx) {
                                            TijoriHaptics.tick(view)
                                            scrubIdx = idx
                                        }
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 8.dp)) {
                            val n = data.points.size
                            if (n == 0) return@Canvas
                            for (lvl in 0..3) {
                                val y = size.height * (lvl / 3f)
                                drawDashedHLine(ChartPalette.GridLine, y)
                            }
                            val stepX = if (n > 1) size.width / (n - 1) else 0f
                            fun yFor(v: Double): Float = size.height - ((v / maxVal).toFloat().coerceIn(0f, 1f) * size.height)

                            val incPts = data.points.mapIndexed { i, p -> Offset(i * stepX, yFor(p.income)) }
                            val spdPts = data.points.mapIndexed { i, p -> Offset(i * stepX, yFor(p.spend)) }

                            fun buildSmoothPath(pts: List<Offset>): Path {
                                val path = Path()
                                if (pts.isEmpty()) return path
                                path.moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) {
                                    val prev = pts[i - 1]
                                    val cur = pts[i]
                                    val midX = (prev.x + cur.x) / 2f
                                    path.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                                }
                                return path
                            }

                            val incPath = buildSmoothPath(incPts)
                            val spdPath = buildSmoothPath(spdPts)

                            if (areaAlpha > 0.01f && n > 1) {
                                val incFill = Path().apply {
                                    addPath(incPath)
                                    lineTo(incPts.last().x, size.height)
                                    lineTo(incPts.first().x, size.height)
                                    close()
                                }
                                val spdFill = Path().apply {
                                    addPath(spdPath)
                                    lineTo(spdPts.last().x, size.height)
                                    lineTo(spdPts.first().x, size.height)
                                    close()
                                }
                                drawPath(
                                    incFill,
                                    brush = Brush.verticalGradient(
                                        listOf(ChartPalette.Emerald.copy(alpha = 0.28f * areaAlpha), Color.Transparent)
                                    )
                                )
                                drawPath(
                                    spdFill,
                                    brush = Brush.verticalGradient(
                                        listOf(ChartPalette.Violet.copy(alpha = 0.28f * areaAlpha), Color.Transparent)
                                    )
                                )
                            }

                            drawPath(incPath, color = ChartPalette.Emerald, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                            drawPath(spdPath, color = ChartPalette.Violet, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))

                            scrubIdx?.let { idx ->
                                val x = incPts[idx].x
                                drawDashedVLine(Color(0x55FFFFFF), x)
                            }

                            // Hollow circular nodes + glowing active halo
                            for (i in 0 until n) {
                                val isAct = scrubIdx == i
                                val r = if (isAct) 6.dp.toPx() else 4.dp.toPx()
                                if (isAct) {
                                    drawCircle(ChartPalette.Emerald.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = incPts[i])
                                    drawCircle(ChartPalette.Violet.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = spdPts[i])
                                }
                                drawCircle(TijoriColors.Surface, radius = r, center = incPts[i])
                                drawCircle(ChartPalette.Emerald, radius = r, center = incPts[i], style = Stroke(2.dp.toPx()))
                                drawCircle(TijoriColors.Surface, radius = r, center = spdPts[i])
                                drawCircle(ChartPalette.Violet, radius = r, center = spdPts[i], style = Stroke(2.dp.toPx()))
                            }
                        }

                        // Floating Scrub Tooltip
                        scrubIdx?.let { idx ->
                            val pt = data.points[idx]
                            val step = if (data.points.size > 1) canvasWidthPx / (data.points.size - 1) else 0f
                            val anchorX = idx * step
                            val anchorY = with(density) { 42.dp.toPx() }
                            ChartFloatingTooltip(
                                header = pt.shortLabel,
                                rows = listOf(
                                    TooltipRow(ChartPalette.Emerald, "Income", formatRsMasked(pt.income, hidden)),
                                    TooltipRow(ChartPalette.Violet, "Spend", formatRsMasked(pt.spend, hidden))
                                ),
                                anchorX = anchorX,
                                anchorY = anchorY,
                                containerWidthPx = canvasWidthPx
                            )
                        }
                    }
                }

                // Bottom X-axis month labels (active label inside high-contrast pill!)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 44.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    data.points.forEachIndexed { idx, pt ->
                        val isAct = scrubIdx == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isAct) TijoriColors.SegActive else Color.Transparent)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = pt.shortLabel,
                                fontSize = 10.5.sp,
                                fontWeight = if (isAct) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isAct) TijoriColors.TextBright else TijoriColors.TextDim
                            )
                        }
                    }
                }
            }
        }

        // Bottom Live Proportional Split Bar & Summary Footer
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Income · $footerIncPct%", fontSize = 11.5.sp, color = ChartPalette.Emerald, fontWeight = FontWeight.Medium)
                    AnimatedOdometerText(
                        text = formatRsMasked(footerIncome, hidden),
                        style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$footerSpdPct% · Spend", fontSize = 11.5.sp, color = ChartPalette.Violet, fontWeight = FontWeight.Medium)
                    AnimatedOdometerText(
                        text = formatRsMasked(footerSpend, hidden),
                        style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                        color = TijoriColors.TextBright
                    )
                }
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
                val gap = 3.dp.toPx()
                val usable = (size.width - gap).coerceAtLeast(1f)
                val leftW = (usable * animatedIncRatio).coerceAtLeast(4.dp.toPx())
                val rightW = (usable - leftW).coerceAtLeast(4.dp.toPx())
                val cr = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(ChartPalette.Emerald, Offset.Zero, Size(leftW, size.height), cr)
                drawRoundRect(ChartPalette.Violet, Offset(leftW + gap, 0f), Size(rightW, size.height), cr)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 4: SPENDING RHYTHM (Grouped | Stacked | 100% Morph)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun SpendingRhythmBarCard(
    data: WeekdayRhythmData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var modeIdx by remember { mutableIntStateOf(1) } // 0 = Grouped, 1 = Stacked, 2 = 100%
    var scrubIdx by remember { mutableStateOf<Int?>(null) }
    var canvasWidthPx by remember { mutableFloatStateOf(0f) }

    val groupedWeight by animateFloatAsState(if (modeIdx == 0) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 260f), label = "gw")
    val pctWeight by animateFloatAsState(if (modeIdx == 2) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 260f), label = "pw")

    val maxStacked = max(500.0, (data.days.maxOfOrNull { it.total } ?: 0.0) * 1.15)
    val maxGrouped = max(
        500.0,
        (data.days.maxOfOrNull { maxOf(it.everyday, it.eatingOut, it.fixedOther) } ?: 0.0) * 1.15
    )
    val yMax = when (modeIdx) {
        0 -> maxGrouped
        2 -> 100.0
        else -> maxStacked
    }

    val activeDay = scrubIdx?.let { data.days.getOrNull(it) }
    val density = LocalDensity.current

    ChartCard(
        title = "Spending rhythm",
        caption = caption,
        trailing = {
            CompactModeToggle(
                options = listOf("Grouped", "Stacked", "100%"),
                selectedIndex = modeIdx,
                onSelect = { modeIdx = it }
            )
        }
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(168.dp)) {
            Column(
                modifier = Modifier.width(38.dp).fillMaxHeight().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                for (lvl in 4 downTo 1) {
                    val v = yMax * (lvl / 4.0)
                    val lbl = if (modeIdx == 2) "${(lvl * 25)}%" else FinanceChartsEngine.formatAxisCompact(v, masked = hidden)
                    Text(lbl, style = TabularNumStyle.copy(fontSize = 10.sp), color = TijoriColors.TextDim, maxLines = 1)
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onSizeChanged { canvasWidthPx = it.width.toFloat() }
                    .pointerInput(data.days) {
                        detectTapGestures { pos ->
                            val colW = size.width.toFloat() / 7f
                            val idx = (pos.x / colW).toInt().coerceIn(0, 6)
                            TijoriHaptics.tick(view)
                            scrubIdx = if (scrubIdx == idx) null else idx
                        }
                    }
                    .pointerInput(data.days) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scrubIdx = null },
                            onDragCancel = { scrubIdx = null },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val colW = size.width.toFloat() / 7f
                                val idx = (change.position.x / colW).toInt().coerceIn(0, 6)
                                if (idx != scrubIdx) {
                                    TijoriHaptics.tick(view)
                                    scrubIdx = idx
                                }
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                    for (lvl in 0..3) {
                        drawDashedHLine(ChartPalette.GridLine, size.height * (lvl / 4f))
                    }
                    val colW = size.width / 7f
                    val gapPx = 2.dp.toPx()
                    val cr = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                    data.days.forEachIndexed { idx, d ->
                        val isAct = scrubIdx == idx
                        val alpha = if (scrubIdx == null || isAct) 1f else 0.35f
                        val xStart = idx * colW

                        if (isAct) {
                            drawRoundRect(
                                color = ChartPalette.HighlightCol,
                                topLeft = Offset(xStart + 2.dp.toPx(), 0f),
                                size = Size(colW - 4.dp.toPx(), size.height),
                                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                            )
                        }

                        val vals = listOf(d.everyday, d.eatingOut, d.fixedOther)
                        val cols = listOf(ChartPalette.Violet, ChartPalette.Emerald, ChartPalette.Amber)

                        // Compute stacked vs 100% heights
                        val denom100 = max(1.0, d.total)
                        val hStacked = vals.map { ((it / maxStacked).toFloat().coerceIn(0f, 1f) * size.height) }
                        val hPct = vals.map { if (d.total > 0.01) (it / denom100).toFloat() * size.height else 0f }
                        val hGrouped = vals.map { ((it / maxGrouped).toFloat().coerceIn(0f, 1f) * size.height) }

                        if (groupedWeight >= 0.5f) {
                            val innerPad = colW * 0.14f
                            val barW = ((colW - innerPad * 2f - gapPx * 2f) / 3f).coerceAtLeast(3.dp.toPx())
                            vals.indices.forEach { s ->
                                val h = hGrouped[s] * groupedWeight
                                if (h > 1f) {
                                    drawRoundRect(
                                        color = cols[s].copy(alpha = alpha),
                                        topLeft = Offset(xStart + innerPad + s * (barW + gapPx), size.height - h),
                                        size = Size(barW, h),
                                        cornerRadius = cr
                                    )
                                }
                            }
                        } else {
                            val barW = (colW * 0.54f).coerceAtLeast(10.dp.toPx())
                            val barX = xStart + (colW - barW) / 2f
                            var bottomY = size.height
                            vals.indices.forEach { s ->
                                val rawH = hStacked[s] * (1f - pctWeight) + hPct[s] * pctWeight
                                val drawH = (rawH - gapPx).coerceAtLeast(0f)
                                if (drawH > 1.5f) {
                                    drawRoundRect(
                                        color = cols[s].copy(alpha = alpha),
                                        topLeft = Offset(barX, (bottomY - drawH).coerceAtLeast(0f)),
                                        size = Size(barW, drawH),
                                        cornerRadius = cr
                                    )
                                    bottomY -= (drawH + gapPx)
                                }
                            }
                        }
                    }
                }

                scrubIdx?.let { idx ->
                    val d = data.days[idx]
                    val colW = canvasWidthPx / 7f
                    ChartFloatingTooltip(
                        header = d.dayFull,
                        rows = listOf(
                            TooltipRow(ChartPalette.Violet, "Everyday", formatRsMasked(d.everyday, hidden)),
                            TooltipRow(ChartPalette.Emerald, "Eating Out", formatRsMasked(d.eatingOut, hidden)),
                            TooltipRow(ChartPalette.Amber, "Fixed/Other", formatRsMasked(d.fixedOther, hidden))
                        ),
                        anchorX = idx * colW + colW / 2f,
                        anchorY = with(density) { 46.dp.toPx() },
                        containerWidthPx = canvasWidthPx
                    )
                }
            }
        }

        // X-axis weekday labels
        Row(modifier = Modifier.fillMaxWidth().padding(start = 44.dp)) {
            data.days.forEachIndexed { idx, d ->
                val isAct = scrubIdx == idx
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = d.dayLabel.take(3),
                        fontSize = 10.5.sp,
                        fontWeight = if (isAct) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isAct) TijoriColors.TextBright else TijoriColors.TextDim
                    )
                }
            }
        }

        // Bottom 3-Column Live Odometer Legend
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RhythmLegendCell(ChartPalette.Violet, "Everyday", activeDay?.everyday ?: data.totalEveryday, hidden, Modifier.weight(1f))
            RhythmLegendCell(ChartPalette.Emerald, "Eating Out", activeDay?.eatingOut ?: data.totalEatingOut, hidden, Modifier.weight(1f))
            RhythmLegendCell(ChartPalette.Amber, "Fixed/Other", activeDay?.fixedOther ?: data.totalFixedOther, hidden, Modifier.weight(1f))
        }
    }
}

@Composable
private fun RhythmLegendCell(color: Color, label: String, amount: Double, hidden: Boolean, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Text(label, fontSize = 10.5.sp, color = TijoriColors.TextDim, maxLines = 1)
        }
        AnimatedOdometerText(
            text = formatCompactMasked(amount, hidden),
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = TijoriColors.TextBright
        )
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 5: INCOME TO LEFTOVER (Cascading Waterfall Chart)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun IncomeWaterfallCard(
    data: WaterfallData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var selectedIdx by remember { mutableStateOf<Int?>(null) }
    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    val maxAbs = max(
        1000.0,
        data.steps.maxOfOrNull { max(abs(it.startY), abs(it.endY)) } ?: 1000.0
    ) * 1.18
    val minY = min(0.0, data.steps.minOfOrNull { min(it.startY, it.endY) } ?: 0.0)
    val span = max(1000.0, maxAbs - minY)

    ChartCard(
        title = "Income to leftover",
        caption = caption,
        trailing = {
            Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceAlt) {
                Text(
                    text = data.monthLabel,
                    fontSize = 11.sp,
                    color = TijoriColors.TextDim,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .onSizeChanged { canvasWidthPx = it.width.toFloat() }
                .pointerInput(data.steps) {
                    detectTapGestures { pos ->
                        val colW = size.width.toFloat() / max(1, data.steps.size)
                        val idx = (pos.x / colW).toInt().coerceIn(0, data.steps.lastIndex)
                        TijoriHaptics.tick(view)
                        selectedIdx = if (selectedIdx == idx) null else idx
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(top = 18.dp, bottom = 6.dp)) {
                val n = data.steps.size
                if (n == 0) return@Canvas
                val colW = size.width / n
                val barW = (colW * 0.56f).coerceAtLeast(16.dp.toPx())
                val cr = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                fun yFor(v: Double): Float = size.height - (((v - minY) / span).toFloat().coerceIn(0f, 1f) * size.height)
                val zeroY = yFor(0.0)
                drawDashedHLine(ChartPalette.GridLine, zeroY)

                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
                data.steps.forEachIndexed { idx, step ->
                    val alpha = if (selectedIdx == null || selectedIdx == idx) 1f else 0.35f
                    val x = idx * colW + (colW - barW) / 2f
                    val yTop = min(yFor(step.startY), yFor(step.endY))
                    val yBot = max(yFor(step.startY), yFor(step.endY))
                    val h = (yBot - yTop).coerceAtLeast(3.dp.toPx())
                    val color = when {
                        step.isPositiveTotal -> ChartPalette.Emerald
                        step.isFinalNet -> if (step.endY >= 0.0) ChartPalette.Emerald else ChartPalette.Coral
                        else -> ChartPalette.Coral
                    }
                    drawRoundRect(
                        color = color.copy(alpha = alpha),
                        topLeft = Offset(x, yTop),
                        size = Size(barW, h),
                        cornerRadius = cr
                    )
                    if (idx < n - 1) {
                        val connectorY = yFor(step.endY)
                        val nextX = (idx + 1) * colW + (colW - barW) / 2f
                        drawLine(
                            color = Color(0x45FFFFFF),
                            start = Offset(x + barW, connectorY),
                            end = Offset(nextX, connectorY),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dash
                        )
                    }
                }
            }

            selectedIdx?.let { idx ->
                val s = data.steps[idx]
                val colW = canvasWidthPx / max(1, data.steps.size)
                val c = if (s.isPositiveTotal || (s.isFinalNet && s.endY >= 0.0)) ChartPalette.Emerald else ChartPalette.Coral
                ChartFloatingTooltip(
                    header = "${s.label} · ${s.pctOfBase}% of base",
                    rows = listOf(TooltipRow(c, if (s.isPositiveTotal || s.isFinalNet) "Total" else "Spent", formatRsMasked(s.amount, hidden))),
                    anchorX = idx * colW + colW / 2f,
                    anchorY = with(density) { 52.dp.toPx() },
                    containerWidthPx = canvasWidthPx
                )
            }
        }

        // Compact labels + values below each bar
        Row(modifier = Modifier.fillMaxWidth()) {
            data.steps.forEachIndexed { idx, s ->
                val prefix = when {
                    s.isPositiveTotal -> "+"
                    s.isFinalNet -> if (s.endY >= 0.0) "" else "−"
                    else -> "−"
                }
                val vCol = when {
                    s.isPositiveTotal -> ChartPalette.Emerald
                    s.isFinalNet -> if (s.endY >= 0.0) ChartPalette.Emerald else ChartPalette.Coral
                    else -> ChartPalette.Coral
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (hidden) "••••" else "$prefix${FinanceChartsEngine.formatAxisCompact(abs(s.amount))}",
                        style = TabularNumStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = vCol,
                        maxLines = 1
                    )
                    Text(
                        text = s.label.substringBefore(" "),
                        fontSize = 10.sp,
                        color = if (selectedIdx == idx) TijoriColors.TextBright else TijoriColors.TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 6: DAILY CASH PULSE + SPEND VOLUME (Dual-Pane Scrubber)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun CashPulseDualPaneCard(
    data: CashPulseData,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var scrubIdx by remember { mutableStateOf<Int?>(null) }
    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    val activePt = scrubIdx?.let { data.points.getOrNull(it) }
    val heroBal = activePt?.balance ?: data.currentBalance
    val isUp = data.deltaRs >= -0.5

    ChartCard(title = "Cash pulse", caption = caption) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimatedOdometerText(
                text = formatRsMasked(heroBal, hidden),
                style = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Bold),
                color = TijoriColors.TextBright
            )
            DeltaPill(
                text = FinanceChartsEngine.formatSignedDeltaRs(data.deltaRs, masked = hidden),
                isPositive = isUp
            )
        }

        // 4-Stat Micro Strip: Start · High · Low · Now
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PulseStatCell("Start", data.startBalance, hidden)
            PulseStatCell("High", data.highBalance, hidden)
            PulseStatCell("Low", data.lowBalance, hidden)
            PulseStatCell("Now", data.currentBalance, hidden)
        }

        if (data.points.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text("No balance history yet.", fontSize = 13.sp, color = TijoriColors.TextDim)
            }
        } else {
            val minBal = data.points.minOf { min(it.balance, it.ma7) }
            val maxBal = data.points.maxOf { max(it.balance, it.ma7) }
            val pad = max(500.0, (maxBal - minBal) * 0.14)
            val lo = minBal - pad
            val hi = maxBal + pad
            val balSpan = max(1000.0, hi - lo)
            val maxSpend = max(100.0, data.points.maxOf { it.daySpend } * 1.15)
            val refBal = activePt?.balance ?: data.currentBalance
            val refFrac = ((refBal - lo) / balSpan).toFloat().coerceIn(0.05f, 0.95f)

            Box(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().height(210.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onSizeChanged { canvasWidthPx = it.width.toFloat() }
                            .pointerInput(data.points) {
                                detectTapGestures { pos ->
                                    val step = size.width.toFloat() / max(1, data.points.size - 1)
                                    val idx = (pos.x / step).roundToInt().coerceIn(0, data.points.lastIndex)
                                    TijoriHaptics.tick(view)
                                    scrubIdx = if (scrubIdx == idx) null else idx
                                }
                            }
                            .pointerInput(data.points) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { scrubIdx = null },
                                    onDragCancel = { scrubIdx = null },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val step = size.width.toFloat() / max(1, data.points.size - 1)
                                        val idx = (change.position.x / step).roundToInt().coerceIn(0, data.points.lastIndex)
                                        if (idx != scrubIdx) {
                                            TijoriHaptics.tick(view)
                                            scrubIdx = idx
                                        }
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val n = data.points.size
                            val upperH = size.height * 0.64f
                            val gapH = 12.dp.toPx()
                            val lowerTop = upperH + gapH
                            val lowerH = (size.height - lowerTop).coerceAtLeast(10f)
                            val stepX = if (n > 1) size.width / (n - 1) else 0f

                            fun balY(v: Double): Float = upperH - (((v - lo) / balSpan).toFloat().coerceIn(0f, 1f) * upperH)

                            // Gridlines upper pane
                            for (lvl in 0..2) drawDashedHLine(ChartPalette.GridLine, upperH * (lvl / 2f))

                            // Horizontal dashed reference line at active/latest balance
                            val refY = balY(refBal)
                            drawDashedHLine(Color(0x55FFFFFF), refY)

                            // Smooth running balance curve + 7-day moving average dashed line
                            val balPts = data.points.mapIndexed { i, p -> Offset(i * stepX, balY(p.balance)) }
                            val maPts = data.points.mapIndexed { i, p -> Offset(i * stepX, balY(p.ma7)) }

                            val balPath = Path().apply {
                                moveTo(balPts.first().x, balPts.first().y)
                                for (i in 1 until balPts.size) {
                                    val prev = balPts[i - 1]; val cur = balPts[i]
                                    val mid = (prev.x + cur.x) / 2f
                                    cubicTo(mid, prev.y, mid, cur.y, cur.x, cur.y)
                                }
                            }
                            val maPath = Path().apply {
                                moveTo(maPts.first().x, maPts.first().y)
                                for (i in 1 until maPts.size) lineTo(maPts[i].x, maPts[i].y)
                            }
                            val lineColor = if (isUp) ChartPalette.Emerald else ChartPalette.Coral
                            drawPath(balPath, color = lineColor, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
                            drawPath(
                                maPath,
                                color = ChartPalette.Sky,
                                style = Stroke(
                                    width = 1.4.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                                )
                            )

                            // Divider line between panes
                            drawLine(TijoriColors.Hairline, Offset(0f, upperH + gapH * 0.5f), Offset(size.width, upperH + gapH * 0.5f), 1.dp.toPx())

                            // Lower Pane: Aligned Daily Spend Volume Bars
                            val barW = ((size.width / max(n, 7).toFloat()) * 0.62f).coerceIn(2.dp.toPx(), 10.dp.toPx())
                            data.points.forEachIndexed { i, p ->
                                val x = i * stepX - barW / 2f
                                val h = ((p.daySpend / maxSpend).toFloat().coerceIn(0f, 1f) * lowerH)
                                if (h > 1f) {
                                    val c = if (p.isAboveAvgSpend) ChartPalette.Coral else ChartPalette.Emerald
                                    drawRoundRect(
                                        color = c.copy(alpha = if (scrubIdx == null || scrubIdx == i) 0.85f else 0.30f),
                                        topLeft = Offset(x.coerceIn(0f, size.width - barW), lowerTop + lowerH - h),
                                        size = Size(barW, h),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                    )
                                }
                            }

                            // Shared Vertical Crosshair + Active Node Glow
                            scrubIdx?.let { idx ->
                                val x = balPts[idx].x
                                drawDashedVLine(Color(0x70FFFFFF), x)
                                drawCircle(lineColor.copy(alpha = 0.28f), radius = 10.dp.toPx(), center = balPts[idx])
                                drawCircle(lineColor, radius = 4.5.dp.toPx(), center = balPts[idx])
                            }
                        }

                        // MA(7) Legend tag
                        Text(
                            text = "MA (7)",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ChartPalette.Sky,
                            modifier = Modifier.align(Alignment.TopStart).padding(top = 2.dp, start = 2.dp)
                        )

                        scrubIdx?.let { idx ->
                            val p = data.points[idx]
                            val step = if (data.points.size > 1) canvasWidthPx / (data.points.size - 1) else 0f
                            val tipRows = buildList {
                                add(TooltipRow(if (isUp) ChartPalette.Emerald else ChartPalette.Coral, "Balance", formatRsMasked(p.balance, hidden)))
                                add(TooltipRow(if (p.isAboveAvgSpend) ChartPalette.Coral else ChartPalette.Emerald, "Spent", formatRsMasked(p.daySpend, hidden)))
                                if (p.topExpenseNote.isNotBlank() && !hidden) {
                                    add(TooltipRow(ChartPalette.Amber, "Top", p.topExpenseNote.take(18)))
                                }
                            }
                            ChartFloatingTooltip(
                                header = p.shortLabel,
                                rows = tipRows,
                                anchorX = idx * step,
                                anchorY = with(density) { 46.dp.toPx() },
                                containerWidthPx = canvasWidthPx
                            )
                        }
                    }

                    // Right Y-axis active reference pill tag
                    Box(modifier = Modifier.width(54.dp).fillMaxHeight()) {
                        val topBias = (1f - refFrac) * 0.64f
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp)
                                .offset(y = (topBias * 188f).dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isUp) ChartPalette.Emerald else ChartPalette.Coral)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = FinanceChartsEngine.formatAxisCompact(refBal, masked = hidden),
                                style = TabularNumStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = TijoriColors.Bg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Bottom X-axis Date Row with Active Date Pill
            Row(modifier = Modifier.fillMaxWidth().padding(end = 54.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(data.points.first().shortLabel, fontSize = 10.sp, color = TijoriColors.TextDim)
                if (activePt != null) {
                    Surface(shape = RoundedCornerShape(999.dp), color = TijoriColors.SegActive) {
                        Text(
                            text = activePt.shortLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.TextBright,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Text("Drag to scrub", fontSize = 10.sp, color = TijoriColors.TextDim)
                }
                Text(data.points.last().shortLabel, fontSize = 10.sp, color = TijoriColors.TextDim)
            }
        }
    }
}

@Composable
private fun PulseStatCell(label: String, value: Double, hidden: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, fontSize = 10.5.sp, color = TijoriColors.TextDim)
        Text(
            text = formatCompactMasked(value, hidden),
            style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = TijoriColors.TextBright,
            maxLines = 1
        )
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 7a: MONTH PACE (270° Budget Arc + Today's Pace Marker)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun BudgetPaceArcCard(
    data: BudgetArcData,
    caption: String,
    hidden: Boolean
) {
    val sweepAnim by animateFloatAsState(
        targetValue = data.ratio.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 170f),
        label = "budgetArc"
    )
    val arcColor = when (data.status) {
        "OVER" -> ChartPalette.Coral
        "WARN" -> ChartPalette.Amber
        else -> ChartPalette.Emerald
    }

    ChartCard(
        title = "Month pace",
        caption = caption,
        trailing = {
            val statusTxt = when (data.status) {
                "OVER" -> "Over pace"
                "WARN" -> "Tight"
                else -> "On pace"
            }
            DeltaPill(text = statusTxt, isPositive = data.status == "GOOD")
        }
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(186.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(182.dp)) {
                val strokePx = 18.dp.toPx()
                val r = (min(size.width, size.height) / 2f) - strokePx / 2f - 6.dp.toPx()
                val cx = size.width / 2f
                val cy = size.height / 2f + 10.dp.toPx()
                val topLeft = Offset(cx - r, cy - r)
                val arcSize = Size(r * 2f, r * 2f)

                drawArc(
                    color = ChartPalette.Track,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                drawArc(
                    color = arcColor,
                    startAngle = 135f,
                    sweepAngle = 270f * sweepAnim,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                // Today's Pace Marker Notch (crisp white radial tick!)
                val markerDeg = 135.0 + (data.paceMarkerRatio.coerceIn(0f, 1f) * 270.0)
                val rad = Math.toRadians(markerDeg)
                val inner = r - strokePx * 0.65f
                val outer = r + strokePx * 0.65f
                drawLine(
                    color = Color.White,
                    start = Offset(cx + cos(rad).toFloat() * inner, cy + sin(rad).toFloat() * inner),
                    end = Offset(cx + cos(rad).toFloat() * outer, cy + sin(rad).toFloat() * outer),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(top = 18.dp)
            ) {
                AnimatedOdometerText(
                    text = formatRsMasked(data.spent, hidden),
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = TijoriColors.TextBright
                )
                Text(
                    text = "of ${formatCompactMasked(data.budget, hidden)} · ${data.daysLeft}d left",
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// CHART 7b: DAILY SPEND MAP (Calendar Intensity Heatmap)
// ═══════════════════════════════════════════════════════════════

@Composable
private fun DailySpendHeatmapCard(
    data: SpendHeatmapData,
    highlightDate: String?,
    caption: String,
    hidden: Boolean
) {
    val view = LocalView.current
    var selectedCell by remember(data.yearMonth) { mutableStateOf<HeatmapDayCell?>(null) }

    fun cellColor(cell: HeatmapDayCell): Color = when {
        cell.isFuture -> TijoriColors.Bg.copy(alpha = 0.5f)
        cell.intensity == 0 -> TijoriColors.SurfaceAlt.copy(alpha = 0.65f)
        cell.intensity == 1 -> ChartPalette.Sky.copy(alpha = 0.35f)
        cell.intensity == 2 -> ChartPalette.Emerald.copy(alpha = 0.55f)
        cell.intensity == 3 -> ChartPalette.Amber.copy(alpha = 0.72f)
        else -> ChartPalette.Coral.copy(alpha = 0.90f)
    }

    ChartCard(
        title = "Daily spend map",
        caption = caption,
        trailing = {
            DeltaPill(text = "${data.noSpendDays} no-spend days", isPositive = true)
        }
    ) {
        // M T W T F S S header
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                Text(
                    text = d,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = TijoriColors.TextDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        val padded = List<HeatmapDayCell?>(data.leadingBlankDays) { null } + data.days
        val rows = padded.chunked(7)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { week ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 7) {
                        val cell = week.getOrNull(col)
                        if (cell == null) {
                            Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val isSel = selectedCell?.dateIso == cell.dateIso
                            val isHighlight = highlightDate == cell.dateIso && !cell.isFuture
                            val isNoSpend = !cell.isFuture && cell.intensity == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(cellColor(cell))
                                    .border(
                                        width = if (isSel || isHighlight) 1.5.dp else if (isNoSpend) 0.7.dp else 0.dp,
                                        color = when {
                                            isSel -> TijoriColors.TextBright
                                            isHighlight -> ChartPalette.Amber
                                            isNoSpend -> ChartPalette.Emerald.copy(alpha = 0.28f)
                                            else -> Color.Transparent
                                        },
                                        shape = RoundedCornerShape(5.dp)
                                    )
                                    .clickable(enabled = !cell.isFuture) {
                                        TijoriHaptics.tick(view)
                                        selectedCell = if (isSel) null else cell
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cell.dayOfMonth.toString(),
                                    style = TabularNumStyle.copy(fontSize = 10.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal),
                                    color = if (cell.isFuture) TijoriColors.TextDim.copy(alpha = 0.35f) else TijoriColors.TextBright.copy(alpha = if (cell.intensity >= 3) 1f else 0.8f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Inline selected day detail pill (clean, never clips off card)
        AnimatedVisibility(visible = selectedCell != null, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
            selectedCell?.let { c ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ChartPalette.TooltipBg,
                    border = androidx.compose.foundation.BorderStroke(1.dp, TijoriColors.CardStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${data.monthLabel.substringBefore(" ")} ${c.dayOfMonth}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text(
                                text = when {
                                    c.intensity == 0 -> "Zero-spend day ✓"
                                    c.topNote.isNotBlank() && !hidden -> "Top: ${c.topNote}"
                                    else -> "Spending logged"
                                },
                                fontSize = 11.sp,
                                color = if (c.intensity == 0) ChartPalette.Emerald else TijoriColors.TextDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = formatRsMasked(c.spend, hidden),
                            style = TabularNumStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                            color = if (c.intensity == 0) ChartPalette.Emerald else TijoriColors.TextBright
                        )
                    }
                }
            }
        }

        // Intensity legend row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            Text("Less ", fontSize = 10.sp, color = TijoriColors.TextDim)
            listOf(
                TijoriColors.SurfaceAlt.copy(alpha = 0.65f),
                ChartPalette.Sky.copy(alpha = 0.35f),
                ChartPalette.Emerald.copy(alpha = 0.55f),
                ChartPalette.Amber.copy(alpha = 0.72f),
                ChartPalette.Coral.copy(alpha = 0.90f)
            ).forEach { col ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(col)
                )
            }
            Text(" More", fontSize = 10.sp, color = TijoriColors.TextDim)
        }
    }
}
