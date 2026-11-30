package com.moontv.app.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 系统栏控制 —— 小米 14 Pro 这类手势导航机型的关键适配。
 *
 * 之前的问题：底部的「小横条」（手势导航条）所在的导航栏是不透明的系统底色，
 * 页面滚到那里会露出一条突兀的色带，而且播放页也不会自动隐藏。
 *
 * 现在的做法：
 *  1. 全 App 强制 edge-to-edge（decorFitsSystemWindows = false），内容画到屏幕边缘；
 *  2. 导航栏 / 状态栏都设成全透明，并关闭系统强制对比度遮罩
 *     （MIUI / HyperOS 默认会给导航栏加一层半透明底，这就是那条灰带的来源）；
 *  3. 刘海 / 挖孔屏用 shortEdges 模式，避免小米 14 Pro 的挖孔把状态栏内容顶下去；
 *  4. 播放页调用 [immersive] 真正隐藏状态栏与导航栏，小横条随之消失，
 *     从边缘上滑可临时唤出（BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE）。
 */
object SystemBars {

    fun edgeToEdge(activity: Activity, dark: Boolean) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)

        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // 关键：不画系统兜底遮罩，导航栏才是真正的透明
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    /** 只更新图标明暗，不动布局 —— 主题切换时调用，避免 MIUI 上导航栏闪一下 */
    fun updateAppearance(activity: Activity, dark: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    /** 沉浸模式：状态栏 + 导航栏（含小横条）一起隐藏 */
    fun immersive(activity: Activity) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** 退出沉浸模式 */
    fun show(activity: Activity, dark: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
}

/** 从任意 Context 找到宿主 Activity */
fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
