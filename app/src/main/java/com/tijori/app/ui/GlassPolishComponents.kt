package com.tijori.app.ui

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.BalancesSummary
import com.tijori.app.data.CurrentWeekBarsData
import com.tijori.app.data.GlassHeroMetrics
import com.tijori.app.data.MonthlySavingsRingData
import com.tijori.app.data.fmtRs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

// ═══════════════════════════════════════════════════════════════════
// SHARED FROSTED SURFACE & ROLLING NUMBER PRIMITIVES
// ═══════════════════════════════════════════════════════════════════

private val GlassRimBrush = Brush.linearGradient(
    colors = listOf(
        Color(0x42FFFFFF),
        Color(0x10FFFFFF),
        Color(0x28FFFFFF)
    )
)

private val MutedAccentBar = Color(0x6652B788)

private const val FROSTED_RIM_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
half4 main(float2 fragCoord) {
    float2 safeSize = max(size, float2(2.0));
    float2 halfSize = safeSize * 0.5;
    float2 p = fragCoord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - (halfSize - float2(r));
    float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    // Very subtle refraction confined strictly to the outer rim; zero center distortion
    float edgeBand = smoothstep(-14.0, 0.0, sdf);
    float2 dir = (length(p) > 0.001) ? normalize(p) : float2(0.0, 0.0);
    float2 samplePos = clamp(fragCoord - dir * edgeBand * 2.0, float2(0.0), safeSize - float2(1.0));
    return content.eval(samplePos);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createRimShaderOrNull(): RuntimeShader? = runCatching {
    RuntimeShader(FROSTED_RIM_AGSL)
}.getOrNull()

@RequiresApi(Build.VERSION_CODES.S)
private fun createBlurOnlyEffect(): ComposeRenderEffect =
    AndroidRenderEffect.createBlurEffect(22f, 22f, Shader.TileMode.CLAMP).asComposeRenderEffect()

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createFrostedRimEffect(
    shader: RuntimeShader?,
    widthPx: Float,
    heightPx: Float,
    radiusPx: Float
): ComposeRenderEffect {
    val blur = AndroidRenderEffect.createBlurEffect(22f, 22f, Shader.TileMode.CLAMP)
    if (shader == null || widthPx <= 2f || heightPx <= 2f) {
        return blur.asComposeRenderEffect()
    }
    return runCatching {
        shader.setFloatUniform("size", widthPx, heightPx)
        shader.setFloatUniform("radius", radiusPx)
        val rim = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
        AndroidRenderEffect.createChainEffect(rim, blur).asComposeRenderEffect()
    }.getOrElse {
        blur.asComposeRenderEffect()
    }
}

private fun frostedTintColor(): Color = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Color(0xB8161A1E)
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> Color(0xC8161A1E)
    else -> Color(0xE8161A1E)
}

@Composable
private fun rememberFrostedRenderEffect(sizePx: IntSize, radiusPx: Float): ComposeRenderEffect? {
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) createRimShaderOrNull() else null
    }
    return remember(sizePx, radiusPx, shader) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                createFrostedRimEffect(shader, sizePx.width.toFloat(), sizePx.height.toFloat(), radiusPx)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                createBlurOnlyEffect()
            else -> null
        }
    }
}

/**
 * Rolling tabular currency text with smooth vertical digit transitions and spring physics.
 * Uses TabularNumStyle (tnum) so changing digits do not cause horizontal jitter.
 */
@Composable
fun RollingAmountText(
    amount: Double,
    masked: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    maskedText: String = "• • • • •",
    maxLines: Int = 1
) {
    val display = remember(amount, masked, prefix, maskedText) {
        if (masked) maskedText else "$prefix${fmtRs(amount, masked = false)}"
    }
    val numericStyle = remember(style) {
        style.copy(fontFeatureSettings = "tnum")
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val chars = display.toList()
        chars.forEachIndexed { idx, ch ->
            // Anchor character keys from the right so commas & place values remain stable across magnitude shifts
            val keyIndex = chars.size - 1 - idx
            AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    val forward = if (targetState.isDigit() && initialState.isDigit()) {
                        targetState >= initialState
                    } else true
                    val dir = if (forward) 1 else -1
                    (slideInVertically(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f)
                    ) { dir * (it * 3 / 4) } + fadeIn(tween(110)))
                        .togetherWith(
                            slideOutVertically(
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f)
                            ) { -dir * (it * 3 / 4) } + fadeOut(tween(90))
                        )
                },
                label = "rollDigit_$keyIndex"
            ) { c ->
                Text(
                    text = c.toString(),
                    style = numericStyle,
                    color = color,
                    maxLines = maxLines,
                    softWrap = false
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════
// FEATURE 1 — FLOATING FROSTED CONFIRMATION PILL
// ═══════════════════════════════════════════════════════════════════

@Composable
fun GlassToastHost(
    event: GlassToastEvent?,
    hidden: Boolean,
    backdropLayer: GraphicsLayer,
    backdropOrigin: Offset,
    onUndo: () -> Unit,
    onDismiss: (Long) -> Unit,
    onRecordingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val visibleState = remember { MutableTransitionState(false) }
    var retainedEvent by remember { mutableStateOf<GlassToastEvent?>(null) }
    val dragOffsetY = remember { Animatable(0f) }

    LaunchedEffect(event?.id, event != null) {
        if (event != null) {
            retainedEvent = event
            dragOffsetY.snapTo(0f)
            visibleState.targetState = true
            TijoriHaptics.confirm(view)
            delay(if (event.canUndo) 4200L else 2600L)
            onDismiss(event.id)
        } else {
            visibleState.targetState = false
        }
    }

    val isRecordingNeeded = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        (visibleState.targetState || visibleState.currentState || event != null)
    LaunchedEffect(isRecordingNeeded) {
        onRecordingChanged(isRecordingNeeded)
    }

    val dismissThresholdPx = with(density) { 42.dp.toPx() }
    val shown = event ?: retainedEvent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 10.dp, start = 18.dp, end = 18.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = slideInVertically(
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                initialOffsetY = { -it - 48 }
            ) + scaleIn(
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                initialScale = 0.88f
            ) + fadeIn(tween(150)),
            exit = slideOutVertically(
                animationSpec = tween(210, easing = FastOutSlowInEasing),
                targetOffsetY = { -it - 48 }
            ) + scaleOut(
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                targetScale = 0.90f
            ) + fadeOut(tween(160))
        ) {
            if (shown != null) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                        .pointerInput(shown.id) {
                            var accumulated = 0f
                            detectVerticalDragGestures(
                                onDragStart = { accumulated = dragOffsetY.value },
                                onVerticalDrag = { change, dragAmount ->
                                    val next = (accumulated + dragAmount).coerceAtMost(10f)
                                    accumulated = next
                                    if (dragAmount < 0f || dragOffsetY.value < 0f) {
                                        change.consume()
                                        scope.launch { dragOffsetY.snapTo(next) }
                                    }
                                },
                                onDragEnd = {
                                    if (accumulated < -dismissThresholdPx) {
                                        onDismiss(shown.id)
                                    } else {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.8f, stiffness = 400f)
                                            )
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        dragOffsetY.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.8f, stiffness = 400f)
                                        )
                                    }
                                }
                            )
                        }
                ) {
                    GlassToastPill(
                        event = shown,
                        hidden = hidden,
                        backdropLayer = backdropLayer,
                        backdropOrigin = backdropOrigin,
                        onUndo = onUndo
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassToastPill(
    event: GlassToastEvent,
    hidden: Boolean,
    backdropLayer: GraphicsLayer,
    backdropOrigin: Offset,
    onUndo: () -> Unit
) {
    val pillShape = RoundedCornerShape(TijoriDimens.FullPill)
    var pillOrigin by remember { mutableStateOf(Offset.Zero) }
    var pillSize by remember { mutableStateOf(IntSize.Zero) }
    val frostedEffect = rememberFrostedRenderEffect(
        sizePx = pillSize,
        radiusPx = pillSize.height / 2f
    )
    val tint = remember { frostedTintColor() }

    Box(
        modifier = Modifier
            .height(58.dp)
            .widthIn(min = 240.dp, max = 356.dp)
            .onGloballyPositioned { coords -> pillOrigin = coords.positionInRoot() }
            .onSizeChanged { pillSize = it }
            .clip(pillShape)
    ) {
        // Background layer ONLY receives the RenderEffect so icon & text stay razor-sharp
        if (frostedEffect != null) {
            Spacer(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = frostedEffect
                        clip = true
                    }
                    .drawWithContent {
                        if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                            translate(
                                left = -(pillOrigin.x - backdropOrigin.x),
                                top = -(pillOrigin.y - backdropOrigin.y)
                            ) {
                                drawLayer(backdropLayer)
                            }
                        }
                    }
            )
        }

        // Restrained Tijori dark Surface tint + crisp 1.dp glass rim
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(tint)
                .border(width = 1.dp, brush = GlassRimBrush, shape = pillShape)
        )

        // Crisp foreground row
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            val badgeBg = if (event.isWarning) TijoriColors.Due else TijoriColors.Accent
            val badgeIcon = if (event.isWarning) Icons.Rounded.DeleteOutline else Icons.Rounded.Check
            val badgeIconTint = if (event.isWarning) TijoriColors.TextBright else TijoriColors.Bg

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = badgeIconTint,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f, fill = true),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = event.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TijoriColors.TextBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (event.subtitle.isNotBlank()) {
                    Text(
                        text = event.subtitle,
                        fontSize = 11.5.sp,
                        color = TijoriColors.TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (event.canUndo) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(TijoriDimens.FullPill))
                        .background(TijoriColors.AccentSoft)
                        .clickable { onUndo() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Undo",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TijoriColors.Accent,
                        maxLines = 1
                    )
                }
            } else if (event.amountRs != null) {
                val amountColor = if (event.isPositive) TijoriColors.Accent else TijoriColors.TextBright
                val formatted = remember(event.amountRs, event.isPositive, hidden) {
                    GlassHeroMetrics.formatGlassToastAmount(event.amountRs, event.isPositive, hidden)
                }
                if (hidden) {
                    Text(
                        text = formatted,
                        style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                        color = amountColor,
                        maxLines = 1
                    )
                } else {
                    RollingAmountText(
                        amount = kotlin.math.abs(event.amountRs),
                        masked = false,
                        prefix = if (event.isPositive) "+" else "",
                        style = TabularNumStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                        color = amountColor
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════
// FEATURE 2 — MORPHING HOME HERO CARD
// ═══════════════════════════════════════════════════════════════════

@Composable
fun MorphingHomeHeroCard(
    summary: BalancesSummary,
    safeSpendPerDay: Double,
    weekBars: CurrentWeekBarsData,
    monthlyRing: MonthlySavingsRingData,
    hidden: Boolean,
    onDetailsClick: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now()
) {
    val view = LocalView.current
    val density = LocalDensity.current
    var mode by remember { mutableIntStateOf(0) }
    var selectedWeekdayIdx by remember { mutableStateOf<Int?>(null) }
    var lastDownAtMs by remember { mutableLongStateOf(0L) }
    var swipeAccum by remember { mutableFloatStateOf(0f) }

    val cardShape = RoundedCornerShape(TijoriDimens.CardRadius)
    val swipeThresholdPx = with(density) { 52.dp.toPx() }

    val topGradColor by animateColorAsState(
        targetValue = if (summary.freeCash < 0) {
            lerp(TijoriColors.Surface, TijoriColors.DueSoft, 0.48f)
        } else {
            TijoriColors.MoneyGradTop
        },
        animationSpec = tween(320),
        label = "heroGradTop"
    )
    val cardBrush = remember(topGradColor) {
        Brush.verticalGradient(colors = listOf(topGradColor, TijoriColors.Surface))
    }

    fun cycleMode(delta: Int) {
        TijoriHaptics.tick(view)
        mode = ((mode + delta) % 3 + 3) % 3
        if (mode != 1) selectedWeekdayIdx = null
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardBrush)
            .border(width = 1.dp, brush = GlassRimBrush, shape = cardShape)
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 280f))
            .pointerInput(hidden, mode) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    lastDownAtMs = System.currentTimeMillis()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount },
                    onDragEnd = {
                        when {
                            swipeAccum < -swipeThresholdPx -> cycleMode(1)
                            swipeAccum > swipeThresholdPx -> cycleMode(-1)
                        }
                        swipeAccum = 0f
                    },
                    onDragCancel = { swipeAccum = 0f }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                val holdMs = System.currentTimeMillis() - lastDownAtMs
                // Holding masked amount in Mode 0 reveals via QuickPeekAmount without flipping card mode
                if (!(mode == 0 && hidden && holdMs > 220L)) {
                    cycleMode(1)
                }
            }
            .padding(horizontal = 18.dp, vertical = 18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    (fadeIn(tween(200)) + scaleIn(
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
                        initialScale = 0.96f
                    )).togetherWith(
                        fadeOut(tween(150)) + scaleOut(
                            animationSpec = tween(150),
                            targetScale = 0.96f
                        )
                    )
                },
                label = "heroMorphMode"
            ) { activeMode ->
                when (activeMode) {
                    0 -> HeroAfterDuesMode(
                        summary = summary,
                        safeSpendPerDay = safeSpendPerDay,
                        hidden = hidden,
                        today = today,
                        onDetailsClick = onDetailsClick
                    )
                    1 -> HeroWeeklyBarsMode(
                        weekBars = weekBars,
                        selectedIdx = selectedWeekdayIdx,
                        hidden = hidden,
                        onToggleBar = { idx ->
                            TijoriHaptics.tick(view)
                            selectedWeekdayIdx = if (selectedWeekdayIdx == idx) null else idx
                        },
                        onDetailsClick = onDetailsClick
                    )
                    else -> HeroMonthlyRingMode(
                        ring = monthlyRing,
                        hidden = hidden,
                        onDetailsClick = onDetailsClick
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Subtle 3-dot mode indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(3) { idx ->
                        val isActive = mode == idx
                        val dotWidth by animateDpAsState(
                            targetValue = if (isActive) 14.dp else 5.dp,
                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                            label = "heroDotW_$idx"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (isActive) TijoriColors.Accent else TijoriColors.Hairline,
                            animationSpec = tween(200),
                            label = "heroDotC_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .width(dotWidth)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroTopHeaderRow(
    label: String,
    onDetailsClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = TijoriColors.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "Details ↗",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TijoriColors.TextDim,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDetailsClick)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun HeroAfterDuesMode(
    summary: BalancesSummary,
    safeSpendPerDay: Double,
    hidden: Boolean,
    today: LocalDate,
    onDetailsClick: () -> Unit
) {
    val animatedHero = remember { Animatable(summary.freeCash.toFloat()) }
    LaunchedEffect(summary.freeCash) {
        animatedHero.animateTo(
            targetValue = summary.freeCash.toFloat(),
            animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f)
        )
    }
    val heroColor by animateColorAsState(
        targetValue = if (summary.freeCash < 0) TijoriColors.Due else TijoriColors.Accent,
        animationSpec = tween(260),
        label = "afterDuesColor"
    )
    val daysInMonth = today.lengthOfMonth()

    Column(modifier = Modifier.fillMaxWidth()) {
        HeroTopHeaderRow(label = "Yours after dues", onDetailsClick = onDetailsClick)

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            QuickPeekAmount(
                amount = animatedHero.value.toDouble(),
                masked = hidden,
                style = TabularNumStyle.copy(
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.9).sp
                ),
                color = heroColor,
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(Modifier.height(16.dp))

        val leftStatus = when {
            hidden -> "Hold number to peek"
            summary.unpaidRent > 0.5 || summary.ccDue > 0.5 -> "After rent & card dues"
            safeSpendPerDay >= 0 -> "Safe: ${fmtRs(safeSpendPerDay, false)}/day"
            else -> "Over budget this month"
        }
        val leftColor = if (!hidden && summary.unpaidRent <= 0.5 && summary.ccDue <= 0.5 && safeSpendPerDay < 0) {
            TijoriColors.Due
        } else {
            TijoriColors.TextDim
        }
        val rightPace = if (!hidden && summary.prevMonthBaselineValid && summary.prevMonthSameDaySpend > 0) {
            val pct = (((summary.monthSpend - summary.prevMonthSameDaySpend) / summary.prevMonthSameDaySpend) * 100.0).roundToInt()
            if (pct > 0) "+$pct% vs last mo" else "$pct% vs last mo"
        } else {
            "Day ${today.dayOfMonth}/$daysInMonth"
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = leftStatus,
                style = TabularNumStyle.copy(fontSize = 12.sp),
                color = leftColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = rightPace,
                style = TabularNumStyle.copy(fontSize = 12.sp),
                color = TijoriColors.TextDim,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HeroWeeklyBarsMode(
    weekBars: CurrentWeekBarsData,
    selectedIdx: Int?,
    hidden: Boolean,
    onToggleBar: (Int) -> Unit,
    onDetailsClick: () -> Unit
) {
    val activeBar = selectedIdx?.let { weekBars.bars.getOrNull(it) }
    val headerLabel = if (activeBar != null) "${activeBar.fullDayName} spend" else "Spent this week"
    val shownAmount = activeBar?.amount ?: weekBars.totalSpend
    val highlightedIdx = selectedIdx ?: weekBars.peakDayIndex

    Column(modifier = Modifier.fillMaxWidth()) {
        HeroTopHeaderRow(label = headerLabel, onDetailsClick = onDetailsClick)

        Spacer(Modifier.height(4.dp))

        RollingAmountText(
            amount = shownAmount,
            masked = hidden,
            style = TabularNumStyle.copy(
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.7).sp
            ),
            color = TijoriColors.TextBright
        )

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            weekBars.bars.forEachIndexed { idx, bar ->
                val isHighlighted = highlightedIdx == idx && bar.amount > 0.005
                val targetHeightDp = if (bar.amount > 0.005) {
                    (18f + bar.fractionOfMax * 78f).dp
                } else {
                    10.dp
                }
                val animHeight by animateDpAsState(
                    targetValue = targetHeightDp,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 320f),
                    label = "weekBarH_$idx"
                )
                val barColor by animateColorAsState(
                    targetValue = when {
                        bar.amount <= 0.005 -> TijoriColors.Hairline
                        isHighlighted -> TijoriColors.Accent
                        else -> MutedAccentBar
                    },
                    animationSpec = tween(220),
                    label = "weekBarC_$idx"
                )
                val labelColor = if (isHighlighted || bar.isToday) TijoriColors.TextBright else TijoriColors.TextDim

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onToggleBar(idx) }
                        .padding(vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .height(96.dp)
                            .width(24.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(animHeight)
                                .clip(RoundedCornerShape(TijoriDimens.FullPill))
                                .background(barColor)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = bar.shortLetter,
                        fontSize = 11.5.sp,
                        fontWeight = if (isHighlighted || bar.isToday) FontWeight.SemiBold else FontWeight.Normal,
                        color = labelColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMonthlyRingMode(
    ring: MonthlySavingsRingData,
    hidden: Boolean,
    onDetailsClick: () -> Unit
) {
    val animRatio by animateFloatAsState(
        targetValue = ring.ratio,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 240f),
        label = "monthlyRingRatio"
    )
    val arcColor by animateColorAsState(
        targetValue = if (ring.isOverspent) TijoriColors.Due else TijoriColors.Accent,
        animationSpec = tween(260),
        label = "monthlyRingColor"
    )
    val subText = if (ring.hasIncome && hidden) {
        "of • • • • • income"
    } else {
        ring.secondaryLabel
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HeroTopHeaderRow(label = "Monthly ring", onDetailsClick = onDetailsClick)

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier.size(164.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 8.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                drawArc(
                    color = TijoriColors.Hairline,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animRatio.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = ring.primaryLabel,
                    fontSize = 11.5.sp,
                    color = TijoriColors.TextDim,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                RollingAmountText(
                    amount = ring.primaryAmount,
                    masked = hidden,
                    style = TabularNumStyle.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    ),
                    color = if (ring.isOverspent && !hidden) TijoriColors.Due else TijoriColors.TextBright
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subText,
                    style = TabularNumStyle.copy(fontSize = 11.sp),
                    color = TijoriColors.TextDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
        }
    }
}
