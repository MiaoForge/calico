package com.calicoledger.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light palette tokens from design/design-tokens.json
val LightCanvas = Color(0xFFFAF6F1)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceMuted = Color(0xFFF3ECE4)
val LightBorderHairline = Color(0xFFEAE0D5)
val LightPrimary = Color(0xFFE87A3E)
val LightPrimaryDark = Color(0xFFC85A24)
val LightHeroStart = Color(0xFFEF8A4C)
val LightHeroMid = Color(0xFFE06D32)
val LightHeroEnd = Color(0xFFC85624)
val LightTextPrimary = Color(0xFF2E231D)
val LightTextSecondary = Color(0xFF7C6A5E)
val LightTextMuted = Color(0xFFA29082)

// Dark palette tokens from design/design-tokens.json
val DarkCanvas = Color(0xFF16110E)
val DarkSurface = Color(0xFF221B17)
val DarkSurfaceMuted = Color(0xFF2E251F)
val DarkBorderHairline = Color(0x14FFFFFF) // rgba(255, 255, 255, 0.08)
val DarkPrimary = Color(0xFFE87A3E)
val DarkPrimaryLight = Color(0xFFF08A4C)
val DarkHeroStart = Color(0xFFB54F1F)
val DarkHeroMid = Color(0xFFCC612D)
val DarkHeroEnd = Color(0xFFDF7840)
val DarkTextPrimary = Color(0xFFFAF4EE)
val DarkTextSecondary = Color(0xFFB5A395)
val DarkTextMuted = Color(0xFF8C7A6C)

// Semantic tokens shared by Light and Dark themes
val SemanticWeChatPay = Color(0xFF07C160)
val SemanticAlipay = Color(0xFF1677FF)
val SemanticIncome = Color(0xFF10B981)
val SemanticAlert = Color(0xFFF43F5E)

@Immutable
data class CalicoColors(
    val canvas: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val borderHairline: Color,
    val primary: Color,
    val primaryAccent: Color,
    val heroGradient: List<Color>,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val wechatPay: Color = SemanticWeChatPay,
    val alipay: Color = SemanticAlipay,
    val income: Color = SemanticIncome,
    val alert: Color = SemanticAlert,
    val isDark: Boolean,
)

val LightCalicoColors = CalicoColors(
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceMuted = LightSurfaceMuted,
    borderHairline = LightBorderHairline,
    primary = LightPrimary,
    primaryAccent = LightPrimaryDark,
    heroGradient = listOf(LightHeroStart, LightHeroMid, LightHeroEnd),
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    isDark = false,
)

val DarkCalicoColors = CalicoColors(
    canvas = DarkCanvas,
    surface = DarkSurface,
    surfaceMuted = DarkSurfaceMuted,
    borderHairline = DarkBorderHairline,
    primary = DarkPrimary,
    primaryAccent = DarkPrimaryLight,
    heroGradient = listOf(DarkHeroStart, DarkHeroMid, DarkHeroEnd),
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    isDark = true,
)
