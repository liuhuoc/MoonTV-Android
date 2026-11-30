package com.moontv.app.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 正版平台直达（会员不浪费）。
 *
 * 定位说明：这里**不登录、不抓流、不代理播放**。
 * 只是把清洗过的片名交给官方 App 的搜索页，会员权益、画质、弹幕、投屏全按官方来。
 *
 * 为什么不做「登录会员账号直接播放」：会员正片是 DRM（Widevine）加密的，
 * 要播就得拿鉴权 token + 申请解密许可，这属于绕过版权保护措施，
 * 违反各平台用户协议，账号有被封风险，分发也构成侵权。所以只做跳转。
 */
object PlatformLinks {

    data class Platform(
        val key: String,
        val name: String,
        val short: String,
        val packageName: String,
        /** 品牌主色，仅用于小方块/圆点，不做大面积铺色 */
        val brand: Long,
        val homeUrl: String,
        val searchUrl: (String) -> String,
    )

    val ALL: List<Platform> = listOf(
        Platform(
            key = "tencent", name = "腾讯视频", short = "腾讯",
            packageName = "com.tencent.qqlive", brand = 0xFF00A2FF,
            homeUrl = "https://v.qq.com",
            searchUrl = { "https://v.qq.com/x/search/?q=" + enc(it) },
        ),
        Platform(
            key = "bilibili", name = "哔哩哔哩", short = "B站",
            packageName = "tv.danmaku.bili", brand = 0xFFFB7299,
            homeUrl = "https://www.bilibili.com",
            searchUrl = { "https://search.bilibili.com/all?keyword=" + enc(it) },
        ),
        Platform(
            key = "iqiyi", name = "爱奇艺", short = "爱奇艺",
            packageName = "com.qiyi.video", brand = 0xFF00BE06,
            homeUrl = "https://www.iqiyi.com",
            searchUrl = { "https://so.iqiyi.com/so/q_" + enc(it) },
        ),
        Platform(
            key = "youku", name = "优酷", short = "优酷",
            packageName = "com.youku.phone", brand = 0xFF1CBAFF,
            homeUrl = "https://www.youku.com",
            searchUrl = { "https://so.youku.com/search_video/q_" + enc(it) },
        ),
        Platform(
            key = "mgtv", name = "芒果 TV", short = "芒果",
            packageName = "com.hunantv.imgo.activity", brand = 0xFFFF6B00,
            homeUrl = "https://www.mgtv.com",
            searchUrl = { "https://so.mgtv.com/so?k=" + enc(it) },
        ),
    )

    fun byKey(key: String): Platform? = ALL.firstOrNull { it.key == key }

    /** 打开某平台的搜索结果；keyword 会先做片名清洗 */
    fun search(context: Context, platform: Platform, keyword: String) {
        val word = cleanTitle(keyword).ifBlank { keyword.trim() }
        launch(context, platform.packageName, platform.searchUrl(word), platform.name)
    }

    /** 打开平台首页 */
    fun openApp(context: Context, platform: Platform) {
        launch(context, platform.packageName, platform.homeUrl, platform.name)
    }

    /**
     * 先尝试直接交给目标 App（指定包名可跳过「用哪个应用打开」的选择框），
     * 没装 App 或该 App 没注册这个域名时，回落到系统默认浏览器。
     */
    private fun launch(context: Context, pkg: String, url: String, label: String) {
        val uri = Uri.parse(url)
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
            return
        } catch (_: ActivityNotFoundException) {
            // 没装该 App —— 走浏览器
        } catch (_: SecurityException) {
            // 厂商限制外部唤起 —— 走浏览器
        }
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
            Toast.makeText(context, "没有能打开「$label」的应用", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enc(raw: String): String = Uri.encode(raw)

    // ---------- 片名清洗 ----------

    /** 括号里是画质/语言/更新进度这类噪声时整段删掉 */
    private val BRACKET_NOISE = Regex(
        "[（(\\[【]\\s*(国语|粤语|英语|双语|中字|中文字幕|高清|超清|蓝光|" +
            "4K|1080P|720P|2160P|完整版|未删减|更新至[^）)\\]】]*)\\s*[）)\\]】]",
        RegexOption.IGNORE_CASE,
    )

    /** 标题尾部挂着的画质/版本标记 */
    private val TAIL_NOISE = Regex(
        "[.·\\-_\\s]*(HD|TC|TS|BD|WEB-?DL|HDR|4K|1080P|720P|2160P|" +
            "国语|粤语|中字|双语|完整版|未删减版?|高清|超清|蓝光|全集)+\\s*$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 聚合源标题常写成「《繁花》HD国语中字」「庆余年 第二季.1080P」，
     * 直接拿去官方平台搜会搜不到，这里先剥掉噪声，但**保留季/集信息**。
     */
    fun cleanTitle(raw: String): String {
        var s = raw.trim()
        s = s.replace("《", "").replace("》", "")
        s = s.replace(BRACKET_NOISE, " ")
        // 尾部噪声可能叠好几层，反复剥到稳定为止
        repeat(3) {
            val next = s.replace(TAIL_NOISE, "")
            if (next == s) return@repeat
            s = next
        }
        s = s.replace(Regex("\\s{2,}"), " ").trim()
        s = s.replace(Regex("[.·\\-_\\s]+$"), "").trim()
        return s.ifBlank { raw.trim() }
    }
}

/**
 * 哪些平台「我已开通会员」。
 * 用 Compose 的 mutableStateOf 存一份内存副本，开关一拨详情页立刻重排；
 * 落盘仍然走 SettingsRepository（SQLite），重启不丢。
 */
object MemberStore {
    private const val KEY = "member_platforms"

    var enabled by mutableStateOf(load())
        private set

    private fun load(): Set<String> =
        SettingsRepository.getString(KEY, "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    fun isEnabled(key: String): Boolean = key in enabled

    fun toggle(key: String, on: Boolean) {
        enabled = if (on) enabled + key else enabled - key
        SettingsRepository.putString(KEY, enabled.joinToString(","))
    }

    /** 已开通的排在前面，其余保持原顺序 */
    fun ordered(): List<PlatformLinks.Platform> =
        PlatformLinks.ALL.sortedByDescending { isEnabled(it.key) }
}
