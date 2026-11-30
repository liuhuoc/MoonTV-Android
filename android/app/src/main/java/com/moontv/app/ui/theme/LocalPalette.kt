package com.moontv.app.ui.theme

import androidx.compose.runtime.compositionLocalOf

/**
 * 当前主题配色令牌。所有页面通过 LocalPalette.current 取色，
 * 从而在明/暗主题切换时全 App 自动联动。
 */
val LocalPalette = compositionLocalOf { LumenNightPalette }
