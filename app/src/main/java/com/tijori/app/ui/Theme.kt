package com.tijori.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object TijoriColors {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF161A1E)
    val SurfaceAlt = Color(0xFF1F252C)
    val SegActive = Color(0xFF2B3440)
    val Hairline = Color(0xFF252C35)
    val Text = Color(0xFFE7E4DD)
    val TextBright = Color(0xFFF5F3EE)
    val TextDim = Color(0xFF9399A3)
    val Accent = Color(0xFF52B788)
    val AccentSolid = Color(0xFF3E7C59)
    val AccentSoft = Color(0xFF204231)
    val AccentBorder = Color(0xFF52B788)
    val Due = Color(0xFFE07A55)
    val DueSolid = Color(0xFFC1613D)
    val DueSoft = Color(0xFF3A2018)
    val DueBorder = Color(0xFFE07A55)
    val KitchenAccent = Color(0xFFE5A14B)
    val KitchenSolid = Color(0xFFD48D32)
    val KitchenSoft = Color(0xFF332411)
    val KitchenBorder = Color(0xFFE5A14B)
    val ChartBarMuted = Color(0xFF343B45)
    val GridLine = Color(0x0FFFFFFF)
    // Unified v2.7 tokens (eliminate near-duplicate dark grays and text colors)
    val SurfaceV2 = Surface
    val Ink = TextBright
    val Free = Color(0xFF6FB98F)
    val Committed = Color(0xFFE0A84E)
    val Owed = Color(0xFF7EA6D9)
    // v3 Graphics Revamp tokens
    val Freezer = Color(0xFF64B5F6)
    val FreezerSoft = Color(0xFF132638)
    val CardStroke = Color(0x1FFFFFFF)
    val CardStrokeWarm = Color(0x40E5A14B)
    val CardStrokeMint = Color(0x406FB98F)
    val KitchenGradTop = Color(0xFF211A13)
    val KitchenGradBot = Color(0xFF131519)
    val MoneyGradTop = Color(0xFF151E1B)
    val MoneyGradBot = Color(0xFF121519)
    val FreezerGradTop = Color(0xFF122130)
}

object TijoriDimens {
    val CardRadius = 24.dp
    val RowRadius = 14.dp
    val PillRadius = 14.dp
    val FullPill = 999.dp
    val ScreenPad = 16.dp
    val CardGap = 14.dp
    val BottomNavClearance = 92.dp
}

private val TijoriDarkScheme = darkColorScheme(
    primary = TijoriColors.Accent,
    onPrimary = TijoriColors.Bg,
    secondary = TijoriColors.TextDim,
    background = TijoriColors.Bg,
    onBackground = TijoriColors.Text,
    surface = TijoriColors.Surface,
    onSurface = TijoriColors.Text,
    surfaceVariant = TijoriColors.SurfaceAlt,
    onSurfaceVariant = TijoriColors.TextDim,
    outline = TijoriColors.Hairline,
    error = TijoriColors.Due
)

val TabularNumStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum"
)

object TijoriTypeScale {
    val Hero = 32.sp
    val Title = 20.sp
    val Body = 14.sp
    val Meta = 12.sp
}

private val TijoriTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = TijoriTypeScale.Hero,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum",
        color = TijoriColors.TextBright
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = TijoriTypeScale.Title,
        letterSpacing = (-0.3).sp,
        color = TijoriColors.TextBright
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = TijoriTypeScale.Body,
        color = TijoriColors.Text
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = TijoriTypeScale.Body,
        color = TijoriColors.Text
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = TijoriTypeScale.Meta,
        color = TijoriColors.TextDim
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = TijoriTypeScale.Meta,
        color = TijoriColors.TextDim
    )
)

@Composable
fun TijoriTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TijoriDarkScheme,
        typography = TijoriTypography,
        content = content
    )
}
