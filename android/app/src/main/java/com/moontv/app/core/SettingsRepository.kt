package com.moontv.app.core

import com.moontv.core.MoonTvClient

/**
 * 设置仓库 —— 封装 Core 的 key-value settings，提供类型安全的读写。
 * 所有设置都持久化到 SQLite，重启后保持。
 */
object SettingsRepository {
    private val client: MoonTvClient get() = AppContainer.client

    const val DECODER_HARD = 0
    const val DECODER_SOFT = 1
    const val DECODER_HARD_ONLY = 2

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_THEME_DARK_LEGACY = "theme_dark"
    private const val KEY_DECODER = "player_decoder"
    private const val KEY_SKIP_INTRO = "skip_intro_sec"
    private const val KEY_SKIP_OUTRO = "skip_outro_sec"
    private const val KEY_SKIP_AD = "skip_ad_enabled"
    private const val KEY_SPEED = "player_speed"
    private const val KEY_FULLSCREEN = "player_fullscreen"
    private const val KEY_AUTO_NEXT = "player_auto_next"
    private const val KEY_IMMERSIVE = "player_immersive"
    private const val KEY_GESTURES = "player_gestures"
    private const val KEY_HAPTICS = "ui_haptics"
    private const val KEY_CACHE_MINUTES = "category_cache_minutes"
    private const val KEY_DL_CONCURRENCY = "download_concurrency"
    private const val KEY_DL_THREADS = "download_threads"

    fun getString(key: String, default: String): String =
        try { client.getSetting(key)?.takeIf { it.isNotEmpty() } ?: default } catch (_: Exception) { default }

    fun putString(key: String, value: String) {
        try { client.setSetting(key, value) } catch (_: Exception) {}
    }

    fun getBool(key: String, default: Boolean): Boolean =
        getString(key, default.toString()).toBooleanStrictOrNull() ?: default

    fun putBool(key: String, value: Boolean) = putString(key, value.toString())

    fun getInt(key: String, default: Int): Int =
        getString(key, default.toString()).toIntOrNull() ?: default

    fun putInt(key: String, value: Int) = putString(key, value.toString())

    // ---- 主题 ----

    /** 主题模式：system / light / dark */
    var themeMode: String
        get() {
            val stored = getString(KEY_THEME_MODE, "")
            if (stored.isNotEmpty()) return stored
            // 兼容早期只有 theme_dark 布尔值的版本
            return if (getBool(KEY_THEME_DARK_LEGACY, true)) THEME_DARK else THEME_LIGHT
        }
        set(value) = putString(KEY_THEME_MODE, value)

    // ---- 播放器 ----

    /** 解码模式：0=硬解优先(默认), 1=软解优先, 2=仅硬解 */
    var decoderMode: Int
        get() = getInt(KEY_DECODER, 0)
        set(value) = putInt(KEY_DECODER, value)

    /** 全局默认片头跳过秒数，0 表示不跳过 */
    var skipIntroSec: Int
        get() = getInt(KEY_SKIP_INTRO, 0)
        set(value) = putInt(KEY_SKIP_INTRO, value)

    /** 全局默认片尾跳过秒数，0 表示不跳过 */
    var skipOutroSec: Int
        get() = getInt(KEY_SKIP_OUTRO, 0)
        set(value) = putInt(KEY_SKIP_OUTRO, value)

    /** 智能跳广告：解析 m3u8，识别到贴片广告边界才跳（默认开启） */
    var skipAd: Boolean
        get() = getBool(KEY_SKIP_AD, true)
        set(value) = putBool(KEY_SKIP_AD, value)

    /** 默认播放倍速 */
    var speed: Float
        get() = getString(KEY_SPEED, "1.0").toFloatOrNull() ?: 1.0f
        set(value) = putString(KEY_SPEED, value.toString())

    /** 进入播放是否自动横屏 */
    var autoFullscreen: Boolean
        get() = getBool(KEY_FULLSCREEN, true)
        set(value) = putBool(KEY_FULLSCREEN, value)

    /** 播完自动下一集 */
    var autoNext: Boolean
        get() = getBool(KEY_AUTO_NEXT, true)
        set(value) = putBool(KEY_AUTO_NEXT, value)

    /** 播放时隐藏状态栏与手势导航条（真沉浸） */
    var immersive: Boolean
        get() = getBool(KEY_IMMERSIVE, true)
        set(value) = putBool(KEY_IMMERSIVE, value)

    /** 播放页手势：左右滑进度、上下滑亮度/音量、长按倍速 */
    var gestures: Boolean
        get() = getBool(KEY_GESTURES, true)
        set(value) = putBool(KEY_GESTURES, value)

    /** 全局轻触反馈（小米的 X 轴线性马达效果明显） */
    var haptics: Boolean
        get() = getBool(KEY_HAPTICS, true)
        set(value) = putBool(KEY_HAPTICS, value)

    // ---- 按影片记忆的片头片尾 ----

    private fun introKey(sourceKey: String, mediaId: String) = "skip_intro:$sourceKey:$mediaId"
    private fun outroKey(sourceKey: String, mediaId: String) = "skip_outro:$sourceKey:$mediaId"

    /** 某部影片的片头跳过秒数，未单独设置时继承全局默认 */
    fun skipIntroFor(sourceKey: String, mediaId: String): Int =
        getInt(introKey(sourceKey, mediaId), skipIntroSec)

    fun setSkipIntroFor(sourceKey: String, mediaId: String, sec: Int) =
        putInt(introKey(sourceKey, mediaId), sec)

    /** 某部影片的片尾跳过秒数，未单独设置时继承全局默认 */
    fun skipOutroFor(sourceKey: String, mediaId: String): Int =
        getInt(outroKey(sourceKey, mediaId), skipOutroSec)

    fun setSkipOutroFor(sourceKey: String, mediaId: String, sec: Int) =
        putInt(outroKey(sourceKey, mediaId), sec)

    // ---- 缓存与下载 ----

    /** 首页/分类缓存时长（分钟），默认 60 */
    var cacheMinutes: Int
        get() = getInt(KEY_CACHE_MINUTES, 60).coerceIn(5, 720)
        set(value) = putInt(KEY_CACHE_MINUTES, value.coerceIn(5, 720))

    /** 同时下载任务数 */
    var downloadConcurrency: Int
        get() = getInt(KEY_DL_CONCURRENCY, 2).coerceIn(1, 5)
        set(value) = putInt(KEY_DL_CONCURRENCY, value.coerceIn(1, 5))

    /** 单个任务分片线程数 */
    var downloadThreads: Int
        get() = getInt(KEY_DL_THREADS, 3).coerceIn(1, 10)
        set(value) = putInt(KEY_DL_THREADS, value.coerceIn(1, 10))
}
