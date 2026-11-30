package com.moontv.app.core

import com.moontv.core.MoonTvClient

/**
 * 设置仓库 —— 封装 Core 的 key-value settings，提供类型安全的读写。
 * 所有设置都持久化到 SQLite，重启后保持。
 */
object SettingsRepository {
    private val client: MoonTvClient get() = AppContainer.client

    private const val KEY_THEME_DARK = "theme_dark"
    private const val KEY_DECODER = "player_decoder"
    private const val KEY_SKIP_INTRO = "skip_intro_sec"
    private const val KEY_SKIP_OUTRO = "skip_outro_sec"
    private const val KEY_SKIP_AD = "skip_ad_enabled"
    private const val KEY_SPEED = "player_speed"
    private const val KEY_FULLSCREEN = "player_fullscreen"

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

    // ---- 具体设置项 ----

    var themeDark: Boolean
        get() = getBool(KEY_THEME_DARK, true)
        set(value) = putBool(KEY_THEME_DARK, value)

    /** 解码模式：0=硬解优先(默认), 1=软解优先, 2=仅硬解 */
    var decoderMode: Int
        get() = getInt(KEY_DECODER, 0)
        set(value) = putInt(KEY_DECODER, value)

    /** 片头跳过秒数，0 表示不跳过 */
    var skipIntroSec: Int
        get() = getInt(KEY_SKIP_INTRO, 0)
        set(value) = putInt(KEY_SKIP_INTRO, value)

    /** 片尾跳过秒数，0 表示不跳过 */
    var skipOutroSec: Int
        get() = getInt(KEY_SKIP_OUTRO, 0)
        set(value) = putInt(KEY_SKIP_OUTRO, value)

    /** 是否开启跳过广告（通过自动跳过开头的广告片段标记） */
    var skipAd: Boolean
        get() = getBool(KEY_SKIP_AD, true)
        set(value) = putBool(KEY_SKIP_AD, value)

    /** 播放倍速（浮点，存字符串） */
    var speed: Float
        get() = getString(KEY_SPEED, "1.0").toFloatOrNull() ?: 1.0f
        set(value) = putString(KEY_SPEED, value.toString())

    /** 进入播放是否自动横屏 */
    var autoFullscreen: Boolean
        get() = getBool(KEY_FULLSCREEN, false)
        set(value) = putBool(KEY_FULLSCREEN, value)

    companion object {
        const val DECODER_HARD = 0
        const val DECODER_SOFT = 1
        const val DECODER_HARD_ONLY = 2
    }
}
