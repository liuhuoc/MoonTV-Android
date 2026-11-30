package com.moontv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Lumen 流光影院 —— 全新视觉系统
 *
 * 设计语言：月光穿透胶片。夜幕金 + 冷月蓝； daylight 为月落日出后的暖白胶片色。
 * 与原项目（蓝白亮色 + Lucide 图标）完全独立。
 *
 * 主题通过 LumenTheme(isDark) 切换，颜色令牌 Lumen.* 由 [LumenPalette] 提供，
 * 页面用 LocalPalette 取当前配色，实现全 App 明暗联动。
 */

/** 一套完整配色令牌 */
data class LumenPalette(
    val Night: Color,
    val Surface: Color,
    val SurfaceRaised: Color,
    val Border: Color,
    val BorderGold: Color,
    val MoonGold: Color,
    val MoonGoldBright: Color,
    val Amber: Color,
    val GoldDeep: Color,
    val MoonBlue: Color,
    val MoonBlueBright: Color,
    val TextPrimary: Color,
    val TextSecondary: Color,
    val TextMuted: Color,
    val Success: Color,
    val Error: Color,
)

/** 夜间：深靛夜幕 + 月光金 */
val LumenNightPalette = LumenPalette(
    Night = Color(0xFF0B0E14),
    Surface = Color(0xFF171C27),
    SurfaceRaised = Color(0xFF1E2533),
    Border = Color(0xFF2A3242),
    BorderGold = Color(0xFF7A6432),
    MoonGold = Color(0xFFE8C87A),
    MoonGoldBright = Color(0xFFFFF3D0),
    Amber = Color(0xFFF0A868),
    GoldDeep = Color(0xFFB98B3E),
    MoonBlue = Color(0xFF7B9FE8),
    MoonBlueBright = Color(0xFFB8D0FF),
    TextPrimary = Color(0xFFF2F4FA),
    TextSecondary = Color(0xFF8E97A8),
    TextMuted = Color(0xFF6E7890),
    Success = Color(0xFF5FD4A0),
    Error = Color(0xFFF0837A),
)

/** 日间：暖白胶片 + 晨曦金，保证对比度 */
val LumenDayPalette = LumenPalette(
    Night = Color(0xFFF5F1E8),
    Surface = Color(0xFFFFFFFF),
    SurfaceRaised = Color(0xFFEFEAE0),
    Border = Color(0xFFDED6C6),
    BorderGold = Color(0xFFC9A95F),
    MoonGold = Color(0xFF9A6B12),
    MoonGoldBright = Color(0xFF6E4A05),
    Amber = Color(0xFFB5651D),
    GoldDeep = Color(0xFF7A5408),
    MoonBlue = Color(0xFF3E63B8),
    MoonBlueBright = Color(0xFF2A4A94),
    TextPrimary = Color(0xFF1C1A16),
    TextSecondary = Color(0xFF5F594E),
    TextMuted = Color(0xFF8A8273),
    Success = Color(0xFF1E8A5F),
    Error = Color(0xFFC2392E),
)

/**
 * 兼容旧代码的静态令牌（默认夜间）。
 * 新代码请用 LocalPalette.current，旧代码暂用 Lumen.Night 仍可编译。
 */
object Lumen {
    val Night get() = LumenNightPalette.Night
    val Surface get() = LumenNightPalette.Surface
    val SurfaceRaised get() = LumenNightPalette.SurfaceRaised
    val Border get() = LumenNightPalette.Border
    val BorderGold get() = LumenNightPalette.BorderGold
    val MoonGold get() = LumenNightPalette.MoonGold
    val MoonGoldBright get() = LumenNightPalette.MoonGoldBright
    val Amber get() = LumenNightPalette.Amber
    val GoldDeep get() = LumenNightPalette.GoldDeep
    val MoonBlue get() = LumenNightPalette.MoonBlue
    val MoonBlueBright get() = LumenNightPalette.MoonBlueBright
    val TextPrimary get() = LumenNightPalette.TextPrimary
    val TextSecondary get() = LumenNightPalette.TextSecondary
    val TextMuted get() = LumenNightPalette.TextMuted
    val Success get() = LumenNightPalette.Success
    val Error get() = LumenNightPalette.Error
    val ProjectionGradient get() = listOf(MoonGold, Amber, MoonBlue, MoonGold)
}

private fun darkScheme(p: LumenPalette) = darkColorScheme(
    primary = p.MoonGold,
    onPrimary = p.Night,
    primaryContainer = p.SurfaceRaised,
    onPrimaryContainer = p.MoonGold,
    secondary = p.MoonBlue,
    onSecondary = p.Night,
    background = p.Night,
    onBackground = p.TextPrimary,
    surface = p.Surface,
    onSurface = p.TextPrimary,
    surfaceVariant = p.SurfaceRaised,
    onSurfaceVariant = p.TextSecondary,
    error = p.Error,
    onError = p.Night,
)

private fun lightScheme(p: LumenPalette) = lightColorScheme(
    primary = p.MoonGold,
    onPrimary = Color.White,
    primaryContainer = p.SurfaceRaised,
    onPrimaryContainer = p.MoonGoldBright,
    secondary = p.MoonBlue,
    onSecondary = Color.White,
    background = p.Night,
    onBackground = p.TextPrimary,
    surface = p.Surface,
    onSurface = p.TextPrimary,
    surfaceVariant = p.SurfaceRaised,
    onSurfaceVariant = p.TextSecondary,
    error = p.Error,
    onError = Color.White,
)

/**
 * 应用主题。isDark=true 用夜幕；false 用日间暖白。
 */
@Composable
fun MoonTVTheme(
    isDark: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (isDark) LumenNightPalette else LumenDayPalette
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = if (isDark) darkScheme(palette) else lightScheme(palette),
            typography = LumenTypography,
            content = content,
        )
    }
}

/** 动效规格 —— 全部动效集中定义，保证全局节奏一致 */
object LumenMotion {
    const val STAGGER_MS = 40
    const val REVEAL_DURATION = 420
}
