package com.moontv.app.core

import androidx.compose.runtime.mutableStateOf

/**
 * 全局主题状态，支持「跟随系统 / 浅色 / 深色」三态。
 * MainActivity 观察 mode 决定实际明暗；设置页切换时写入并持久化。
 */
object ThemeState {
    private val _mode = mutableStateOf(SettingsRepository.themeMode)
    val mode: String get() = _mode.value

    fun set(mode: String) {
        _mode.value = mode
        SettingsRepository.themeMode = mode
    }

    fun refresh() {
        _mode.value = SettingsRepository.themeMode
    }
}
