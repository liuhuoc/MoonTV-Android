package com.moontv.app.core

import androidx.compose.runtime.mutableStateOf

/**
 * 全局主题状态。MainActivity 观察 isDark 重组 MoonTVTheme；
 * 设置页切换时调用 set()，并持久化到 Core settings。
 */
object ThemeState {
    private val _isDark = mutableStateOf(SettingsRepository.themeDark)
    val isDark get() = _isDark.value

    fun set(value: Boolean) {
        _isDark.value = value
        SettingsRepository.themeDark = value
    }

    fun refresh() {
        _isDark.value = SettingsRepository.themeDark
    }
}
