package com.moontv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Lumen 流光影院 —— 全新视觉系统
 *
 * 设计语言：月光穿透胶片。深靛夜幕 + 月光金 + 冷月蓝。
 * 与原项目（蓝白亮色 + Lucide 图标）完全独立。
 */
object Lumen {
    // 夜幕底色
    val Night = Color(0xFF0B0E14)
    val Surface = Color(0xFF171C27)
    val SurfaceRaised = Color(0xFF1E2533)
    val Border = Color(0xFF2A3242)
    val BorderGold = Color(0xFF7A6432)

    // 月光金（主强调色）
    val MoonGold = Color(0xFFE8C87A)
    val MoonGoldBright = Color(0xFFFFF3D0)
    val Amber = Color(0xFFF0A868)
    val GoldDeep = Color(0xFFB98B3E)

    // 冷月蓝（次强调色）
    val MoonBlue = Color(0xFF7B9FE8)
    val MoonBlueBright = Color(0xFFB8D0FF)

    // 文字
    val TextPrimary = Color(0xFFF2F4FA)
    val TextSecondary = Color(0xFF8E97A8)
    val TextMuted = Color(0xFF6E7890)

    // 状态
    val Success = Color(0xFF5FD4A0)
    val Error = Color(0xFFF0837A)

    // 渐变（胶片放映光）
    val ProjectionGradient = listOf(MoonGold, Amber, MoonBlue, MoonGold)
}

private val DarkScheme = darkColorScheme(
    primary = Lumen.MoonGold,
    onPrimary = Lumen.Night,
    primaryContainer = Lumen.SurfaceRaised,
    onPrimaryContainer = Lumen.MoonGold,
    secondary = Lumen.MoonBlue,
    onSecondary = Lumen.Night,
    background = Lumen.Night,
    onBackground = Lumen.TextPrimary,
    surface = Lumen.Surface,
    onSurface = Lumen.TextPrimary,
    surfaceVariant = Lumen.SurfaceRaised,
    onSurfaceVariant = Lumen.TextSecondary,
    error = Lumen.Error,
    onError = Lumen.Night,
)

/**
 * Lumen 是深色优先设计，始终使用夜幕体系。
 */
@Composable
fun MoonTVTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = LumenTypography,
        content = content,
    )
}

/** 动效规格 —— 全部动效集中定义，保证全局节奏一致 */
object LumenMotion {
    const val STAGGER_MS = 40
    const val REVEAL_DURATION = 420
}
