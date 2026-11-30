package com.moontv.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/**
 * Lumen 2.0 —— 「石墨 + 余烬」配色
 *
 * 上一版把金色铺满标题、描边、按钮，饱和度高、色块多，看起来廉价。
 * 这一版只保留**一个强调色**（余烬橙），其余全部交给中性灰阶分层：
 *   · 大面积：bg / surface / raised 三级中性色
 *   · 分割线：1px 极低对比的 line
 *   · 强调色：只出现在可操作项、进度、评分、选中态，占比 < 10%
 *
 * 深色是「放映厅关灯」的黑，浅色是「纸张」的暖白，两套共用同一套语义令牌，
 * 所以整个 App 在明暗之间切换时，视觉关系完全一致。
 */
data class LumenPalette(
    /** 页面底色 */
    val bg: Color,
    /** 卡片 / 底栏 */
    val surface: Color,
    /** 卡片内的次级块、输入框 */
    val raised: Color,
    /** 分割线、描边 */
    val line: Color,
    /** 更明显的描边（选中态边框） */
    val lineStrong: Color,
    /** 唯一强调色 */
    val accent: Color,
    /** 强调色的高亮变体（文字、图标高光） */
    val accentBright: Color,
    /** 强调色的深色变体（浅色主题下的正文强调） */
    val accentDeep: Color,
    /** 冷色辅助（极少使用，仅用于渐变过渡） */
    val accentAlt: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val success: Color,
    val error: Color,
    /** 强调色块上的文字颜色 */
    val onAccent: Color,
    /** 图片压暗遮罩 */
    val scrim: Color,
) {
    /** 强调色的浅底（选中背景、标签底色） */
    val accentWash: Color get() = accent.copy(alpha = 0.14f)
    /** 卡片悬浮时的描边 */
    val hairline: Color get() = line.copy(alpha = 0.9f)
}

/** 深色：近黑底 + 余烬橙 */
val LumenNightPalette = LumenPalette(
    bg = Color(0xFF0A0B0D),
    surface = Color(0xFF131418),
    raised = Color(0xFF1B1C21),
    line = Color(0xFF24252B),
    lineStrong = Color(0xFF34363E),
    accent = Color(0xFFF08A5D),
    accentBright = Color(0xFFFFB088),
    accentDeep = Color(0xFF7C4326),
    accentAlt = Color(0xFF93A7D9),
    text = Color(0xFFF3F3F5),
    textDim = Color(0xFF9DA1A9),
    textFaint = Color(0xFF6B6F78),
    success = Color(0xFF57C79A),
    error = Color(0xFFF4736B),
    onAccent = Color(0xFF1C0F07),
    scrim = Color(0xCC000000),
)

/** 浅色：暖白纸面 + 砖红 */
val LumenDayPalette = LumenPalette(
    bg = Color(0xFFFAF9F6),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFF2F0EB),
    line = Color(0xFFE8E5DE),
    lineStrong = Color(0xFFD5D1C7),
    accent = Color(0xFFC25526),
    accentBright = Color(0xFFA3431B),
    accentDeep = Color(0xFF7C3210),
    accentAlt = Color(0xFF3B5799),
    text = Color(0xFF17181B),
    textDim = Color(0xFF5B5E66),
    textFaint = Color(0xFF8E929A),
    success = Color(0xFF1E8A61),
    error = Color(0xFFC33A2E),
    onAccent = Color(0xFFFFFFFF),
    scrim = Color(0x99000000),
)

private fun darkScheme(p: LumenPalette) = darkColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    primaryContainer = p.accentWash,
    onPrimaryContainer = p.accentBright,
    secondary = p.textDim,
    onSecondary = p.bg,
    background = p.bg,
    onBackground = p.text,
    surface = p.surface,
    onSurface = p.text,
    surfaceVariant = p.raised,
    onSurfaceVariant = p.textDim,
    outline = p.lineStrong,
    error = p.error,
    onError = p.bg,
)

private fun lightScheme(p: LumenPalette) = lightColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    primaryContainer = p.accentWash,
    onPrimaryContainer = p.accentDeep,
    secondary = p.textDim,
    onSecondary = p.surface,
    background = p.bg,
    onBackground = p.text,
    surface = p.surface,
    onSurface = p.text,
    surfaceVariant = p.raised,
    onSurfaceVariant = p.textDim,
    outline = p.lineStrong,
    error = p.error,
    onError = p.surface,
)

@androidx.compose.runtime.Composable
fun MoonTVTheme(
    isDark: Boolean = true,
    content: @androidx.compose.runtime.Composable () -> Unit,
) {
    val palette = if (isDark) LumenNightPalette else LumenDayPalette
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = if (isDark) darkScheme(palette) else lightScheme(palette),
            typography = LumenTypography,
            content = content,
        )
    }
}

/**
 * 动效规格 —— 全 App 统一节奏。
 *
 * 原则：进场稍慢（可感知），退场更快（不拖沓），位移一律走减速曲线，
 * 避免 Material 默认的「弹一下」带来的廉价感。
 */
object LumenMotion {
    /** 轻量反馈：按压、图标切换 */
    const val FAST = 120
    /** 常规过渡：面板展开、页面淡入 */
    const val BASE = 240
    /** 大块内容进场 */
    const val SLOW = 380
    /** 列表错落延迟 */
    const val STAGGER_MS = 28
    /** 详情页段落进场 */
    const val REVEAL_DURATION = 320
}
