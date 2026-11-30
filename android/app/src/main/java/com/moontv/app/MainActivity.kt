package com.moontv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.moontv.app.core.OrientationHelper
import com.moontv.app.core.ThemeState
import com.moontv.app.ui.navigation.AppNavHost
import com.moontv.app.ui.theme.MoonTVTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeState.refresh()
        OrientationHelper.bind(this)

        setContent {
            val dark = ThemeState.isDark
            // 状态栏图标颜色跟随主题（夜间用浅色图标，日间用深色图标）
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
            }
            MoonTVTheme(isDark = dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNavHost()
                }
            }
        }
    }

    override fun onDestroy() {
        OrientationHelper.unbind(this)
        super.onDestroy()
    }
}
