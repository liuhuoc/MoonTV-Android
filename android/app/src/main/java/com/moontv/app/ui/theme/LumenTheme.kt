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
    /** 图片上的压暗遮罩，保证白字可读 */
    val Scrim: Color = Color(0xB3000000),
)

/**
 * 夜间：中性深灰底 + 克制的暖金强调。
 *
 * 之前的版本把金色同时用在标题、按钮、描边、角标上，饱和度过高显得廉价。
 * 现在金色只出现在「可操作」与「强调」位置，大面积交给中性色分层。
 */
val LumenNightPalette = LumenPalette(
    Night = Color(0xFF0A0B0F),
    Surface = Color(0xFF14161C),
    SurfaceRaised = Color(0xFF1C1F27),
    Border = Color(0xFF262A34),
    BorderGold = Color(0xFF5C4A2A),
    MoonGold = Color(0xFFF0BE7A),
    MoonGoldBright = Color(0xFFFFE7BE),
    Amber = Color(0xFFE29A5C),
    GoldDeep = Color(0xFF9A7136),
    MoonBlue = Color(0xFF8CA6F5),
    MoonBlueBright = Color(0xFFC2D2FF),
    TextPrimary = Color(0xFFEDEFF4),
    TextSecondary = Color(0xFF9AA2B1),
    TextMuted = Color(0xFF6B7280),
    Success = Color(0xFF5FD4A0),
    Error = Color(0xFFF0837A),
    Scrim = Color(0xB3000000),
)

/** 日间：冷白纸面 + 深金强调，避免整页发黄 */
val LumenDayPalette = LumenPalette(
    Night = Color(0xFFF4F5F7),
    Surface = Color(0xFFFFFFFF),
    SurfaceRaised = Color(0xFFEEF1F5),
    Border = Color(0xFFE1E5EC),
    BorderGold = Color(0xFFD8C08E),
    MoonGold = Color(0xFF9A6A1E),
    MoonGoldBright = Color(0xFF6B4708),
    Amber = Color(0xFFA85E22),
    GoldDeep = Color(0xFF7A5410),
    MoonBlue = Color(0xFF3A5FC8),
    MoonBlueBright = Color(0xFF26408F),
    TextPrimary = Color(0xFF16181D),
    TextSecondary = Color(0xFF565E6C),
    TextMuted = Color(0xFF8A919F),
    Success = Color(0xFF1E8A5F),
    Error = Color(0xFFC2392E),
    Scrim = Color(0x99000000),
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
