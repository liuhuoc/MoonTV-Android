package com.moontv.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import com.moontv.app.core.OrientationHelper
import com.moontv.app.core.SettingsRepository
import com.moontv.app.core.SystemBars
import com.moontv.app.core.ThemeState
import com.moontv.app.ui.navigation.AppNavHost
import com.moontv.app.ui.theme.MoonTVTheme

class MainActivity : ComponentActivity() {

    /** 读取当前应使用的明暗，供 onCreate 阶段（Compose 之前）决定系统栏图标 */
    private fun resolveDark(): Boolean {
        val systemNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return when (ThemeState.mode) {
            SettingsRepository.THEME_LIGHT -> false
            SettingsRepository.THEME_DARK -> true
            else -> systemNight
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeState.refresh()
        OrientationHelper.bind(this)

        // 必须在 setContent 之前设置，否则首帧会先按系统默认布局画一次，
        // 在小米上表现为顶部/底部闪一下黑边。
        SystemBars.edgeToEdge(this, resolveDark())

        setContent {
            val mode = ThemeState.mode
            val systemDark = isSystemInDarkTheme()
            val dark = when (mode) {
                SettingsRepository.THEME_LIGHT -> false
                SettingsRepository.THEME_DARK -> true
                else -> systemDark
            }

            // 只更新图标明暗；重复调用 enableEdgeToEdge 会让 MIUI 的导航栏反复重建
            SideEffect { SystemBars.updateAppearance(this, dark) }

            MoonTVTheme(isDark = dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNavHost(dark = dark)
                }
            }
        }
    }

    override fun onDestroy() {
        OrientationHelper.unbind(this)
        super.onDestroy()
    }
}
