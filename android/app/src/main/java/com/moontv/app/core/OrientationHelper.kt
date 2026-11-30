package com.moontv.app.core

import android.app.Activity
import android.content.pm.ActivityInfo
import java.lang.ref.WeakReference

/**
 * 屏幕方向控制。持有当前 Activity 的弱引用，播放器按需切换横竖屏。
 */
object OrientationHelper {
    private var activityRef: WeakReference<Activity>? = null

    fun bind(activity: Activity) { activityRef = WeakReference(activity) }

    fun unbind(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    fun landscape() {
        activityRef?.get()?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun portrait() {
        activityRef?.get()?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    fun auto() {
        activityRef?.get()?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
