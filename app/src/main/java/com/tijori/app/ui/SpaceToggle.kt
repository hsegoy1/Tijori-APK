package com.tijori.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

/**
 * Tactile recessed .socket pill toggle with specular rim glow, sliding illuminated thumb,
 * and subtle bottom status dot — switches cleanly between Finance (pine) and Kitchen (amber).
 */
@Composable
fun TactileSpaceToggle(
    isKitchen: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glowColor by animateColorAsState(
        targetValue = if (isKitchen) TijoriColors.KitchenAccent else TijoriColors.Accent,
        animationSpec = tween(280),
        label = "spaceGlow"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (isKitchen) 30.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "spaceThumbOffset"
    )

    val haptic = LocalHapticFeedback.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
            )
    ) {
        // Outer recessed .socket with specular rim highlight & soft bloom
        Box(
            modifier = Modifier
                .width(66.dp)
                .height(34.dp)
                .drawBehind {
                    // Subtle ambient specular bloom around rim (like CSS box-shadow glow)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor.copy(alpha = 0.32f), Color.Transparent),
                            center = Offset(size.width * (if (isKitchen) 0.72f else 0.28f), size.height * 0.5f),
                            radius = size.width * 0.72f
                        ),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                }
                .clip(RoundedCornerShape(999.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0A0D10),
                            Color(0xFF1A2026)
                        )
                    )
                )
                .border(
                    width = 1.25.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.36f),
                            glowColor.copy(alpha = 0.75f),
                            Color.White.copy(alpha = 0.22f)
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(140f, 80f)
                    ),
                    shape = RoundedCornerShape(999.dp)
                )
                .padding(3.dp)
        ) {
            // Subtle background inactive icons
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountBalanceWallet,
                    contentDescription = "Finance",
                    tint = TijoriColors.TextDim.copy(alpha = 0.45f),
                    modifier = Modifier.size(14.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.Restaurant,
                    contentDescription = "Kitchen",
                    tint = TijoriColors.TextDim.copy(alpha = 0.45f),
                    modifier = Modifier.size(14.dp)
                )
            }

            // Sliding glossy raised thumb pill with specular top highlight
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                if (isKitchen) Color(0xFF473116) else Color(0xFF284F3B),
                                if (isKitchen) Color(0xFF261A0C) else Color(0xFF152B20)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.55f),
                                glowColor.copy(alpha = 0.85f)
                            )
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isKitchen) Icons.Rounded.Restaurant else Icons.Rounded.AccountBalanceWallet,
                    contentDescription = if (isKitchen) "Kitchen mode" else "Finance mode",
                    tint = TijoriColors.TextBright,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        Spacer(Modifier.height(3.dp))
        // Tiny luminous indicator dot beneath the socket (matching screenshot)
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(glowColor.copy(alpha = 0.9f))
        )
    }
}
