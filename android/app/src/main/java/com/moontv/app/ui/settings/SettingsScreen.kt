package com.moontv.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.core.MemberStore
import com.moontv.app.core.SettingsRepository
import com.moontv.app.core.ThemeState
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.bounceClick
import com.moontv.core.ApiSite
import com.moontv.core.CacheStat
import com.moontv.core.SourceHealthInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel : ViewModel() {
    private val client = AppContainer.client

    var themeMode by mutableStateOf(ThemeState.mode)
        private set
    var decoder by mutableStateOf(SettingsRepository.decoderMode)
        private set
    var speed by mutableStateOf(SettingsRepository.speed)
        private set
    var autoFullscreen by mutableStateOf(SettingsRepository.autoFullscreen)
        private set
    var autoNext by mutableStateOf(SettingsRepository.autoNext)
        private set
    var skipAd by mutableStateOf(SettingsRepository.skipAd)
        private set
    var immersive by mutableStateOf(SettingsRepository.immersive)
        private set
    var gestures by mutableStateOf(SettingsRepository.gestures)
        private set
    var haptics by mutableStateOf(SettingsRepository.haptics)
        private set
    var cacheMinutes by mutableStateOf(SettingsRepository.cacheMinutes)
        private set
    var downloadConcurrency by mutableStateOf(SettingsRepository.downloadConcurrency)
        private set
    var downloadThreads by mutableStateOf(SettingsRepository.downloadThreads)
        private set

    var sites by mutableStateOf<List<ApiSite>>(emptyList())
        private set
    var health by mutableStateOf<Map<String, SourceHealthInfo>>(emptyMap())
        private set
    var cacheStat by mutableStateOf<CacheStat?>(null)
        private set
    var clearing by mutableStateOf(false)
        private set

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            sites = withContext(Dispatchers.IO) {
                try { client.allSites() } catch (_: Exception) { emptyList() }
            }
            health = withContext(Dispatchers.IO) {
                try { client.healthSnapshot().associateBy { it.key } } catch (_: Exception) { emptyMap() }
            }
            cacheStat = withContext(Dispatchers.IO) {
                try { client.cacheStat() } catch (_: Exception) { null }
            }
        }
    }

    fun setTheme(mode: String) {
        ThemeState.set(mode)
        themeMode = mode
    }

    fun updateDecoder(value: Int) {
        decoder = value
        SettingsRepository.decoderMode = value
    }

    fun updateSpeed(value: Float) {
        speed = value
        SettingsRepository.speed = value
    }

    fun updateAutoFullscreen(value: Boolean) {
        autoFullscreen = value
        SettingsRepository.autoFullscreen = value
    }

    fun updateAutoNext(value: Boolean) {
        autoNext = value
        SettingsRepository.autoNext = value
    }

    fun updateSkipAd(value: Boolean) {
        skipAd = value
        SettingsRepository.skipAd = value
    }

    fun updateImmersive(value: Boolean) {
        immersive = value
        SettingsRepository.immersive = value
    }

    fun updateGestures(value: Boolean) {
        gestures = value
        SettingsRepository.gestures = value
    }

    fun updateHaptics(value: Boolean) {
        haptics = value
        SettingsRepository.haptics = value
    }

    fun updateCacheMinutes(value: Int) {
        cacheMinutes = value
        SettingsRepository.cacheMinutes = value
    }

    fun updateDownloadConcurrency(value: Int) {
        downloadConcurrency = value
        SettingsRepository.downloadConcurrency = value
    }

    fun updateDownloadThreads(value: Int) {
        downloadThreads = value
        SettingsRepository.downloadThreads = value
    }

    fun toggleSite(site: ApiSite, enabled: Boolean) {
        sites = sites.map { if (it.key == site.key) it.copy(enabled = enabled) else it }
        viewModelScope.launch(Dispatchers.IO) {
            try { client.setSiteEnabled(site.key, enabled) } catch (_: Exception) {}
        }
    }

    fun clearCache() {
        if (clearing) return
        clearing = true
        viewModelScope.launch {
            val stat = withContext(Dispatchers.IO) {
                try {
                    client.cacheClear()
                    client.cacheStat()
                } catch (_: Exception) {
                    null
                }
            }
            cacheStat = stat
            clearing = false
        }
    }
}

@Composable
fun SettingsRoute(
    onOpenDownloads: () -> Unit,
    onOpenMembers: () -> Unit = {},
) {
    val vm: SettingsViewModel = viewModel()
    val p = LocalPalette.current

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) {
                Text(
                    "设置",
                    style = LumenTypography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    color = p.text,
                )
                Spacer(Modifier.height(2.dp))
                Text("按自己的习惯调教这个影院", style = LumenTypography.bodyMedium, color = p.textFaint)
            }
        }

        item {
            SectionCard("外观") {
                SettingLabel("主题")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("跟随系统", vm.themeMode == SettingsRepository.THEME_SYSTEM, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_SYSTEM)
                    }
                    ChoiceChip("浅色", vm.themeMode == SettingsRepository.THEME_LIGHT, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_LIGHT)
                    }
                    ChoiceChip("深色", vm.themeMode == SettingsRepository.THEME_DARK, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_DARK)
                    }
                }
                Hint("整个 App（含播放页、搜索页）共用一套配色，切换后立即生效")
            }
        }

        item {
            SectionCard("播放") {
                SettingLabel("解码方式")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("硬解优先", vm.decoder == SettingsRepository.DECODER_HARD, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_HARD)
                    }
                    ChoiceChip("软解优先", vm.decoder == SettingsRepository.DECODER_SOFT, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_SOFT)
                    }
                    ChoiceChip("仅硬解", vm.decoder == SettingsRepository.DECODER_HARD_ONLY, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_HARD_ONLY)
                    }
                }
                Hint("花屏、黑屏或有声无画时，换成「软解优先」；软解更吃电但兼容性最好")

                Divider()

                SettingLabel("默认倍速")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                        ChoiceChip(speedLabel(s), vm.speed == s, Modifier.weight(1f)) { vm.updateSpeed(s) }
                    }
                }

                Divider()

                SwitchRow(
                    title = "进入播放自动横屏",
                    subtitle = "横屏观看 + 自动隐藏系统栏",
                    checked = vm.autoFullscreen,
                    onChange = { vm.updateAutoFullscreen(it) },
                )
                SwitchRow(
                    title = "沉浸式播放",
                    subtitle = "隐藏状态栏和底部小横条，从边缘上滑可临时呼出",
                    checked = vm.immersive,
                    onChange = { vm.updateImmersive(it) },
                )
                SwitchRow(
                    title = "播放手势",
                    subtitle = "左右滑调进度 · 上下滑调亮度/音量 · 长按 3 倍速",
                    checked = vm.gestures,
                    onChange = { vm.updateGestures(it) },
                )
                SwitchRow(
                    title = "播完自动下一集",
                    subtitle = "连续追剧不用手动点",
                    checked = vm.autoNext,
                    onChange = { vm.updateAutoNext(it) },
                )
                SwitchRow(
                    title = "智能跳过广告",
                    subtitle = "解析 m3u8 分片，识别到贴片广告才跳，识别不到不乱跳",
                    checked = vm.skipAd,
                    onChange = { vm.updateSkipAd(it) },
                )
                Hint("片头/片尾时长每部剧都不一样，具体秒数在播放页「播放设置」里按影片调整")
            }
        }

        item {
            SectionCard("缓存") {
                SettingLabel("推荐与分类缓存时长")
                Hint("缓存能显著减少请求，豆瓣对频繁访问会限流")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 180, 360).forEach { m ->
                        ChoiceChip(
                            label = if (m < 60) "${m}分钟" else "${m / 60}小时",
                            active = vm.cacheMinutes == m,
                            modifier = Modifier.weight(1f),
                        ) { vm.updateCacheMinutes(m) }
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("已缓存数据", style = LumenTypography.bodyLarge, color = p.text)
                        Text(
                            formatCache(vm.cacheStat),
                            style = LumenTypography.labelSmall,
                            color = p.textFaint,
                        )
                    }
                    PillButton(if (vm.clearing) "清理中..." else "清空缓存") { vm.clearCache() }
                }
            }
        }

        item {
            SectionCard("会员平台") {
                val marked = MemberStore.enabled.size
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("我的会员", style = LumenTypography.bodyLarge, color = p.text)
                        Text(
                            if (marked == 0) {
                                "标记已开通的平台，详情页一键跳去官方 App 看"
                            } else {
                                "已标记 $marked 个平台，详情页会排在最前面"
                            },
                            style = LumenTypography.labelSmall,
                            color = p.textFaint,
                        )
                    }
                    PillButton("管理") { onOpenMembers() }
                }
            }
        }

        item {
            SectionCard("内容源") {
                Hint("关闭不稳定的源可以加快搜索；健康度低于 50 会被自动降权")
                Spacer(Modifier.height(4.dp))
                vm.sites.forEachIndexed { index, site ->
                    if (index > 0) Divider()
                    val h = vm.health[site.key]
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    when {
                                        !site.enabled -> p.textFaint.copy(alpha = 0.5f)
                                        h == null -> p.textFaint
                                        h.circuitOpen -> p.error
                                        h.score >= 70 -> p.success
                                        else -> p.accent
                                    },
                                ),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(site.name, style = LumenTypography.bodyMedium, color = p.text)
                            if (h != null) {
                                Text(
                                    "健康度 ${h.score.toInt()} · 成功 ${h.success} / 失败 ${h.failures}" +
                                        if (h.circuitOpen) " · 已熔断" else "",
                                    style = LumenTypography.labelSmall,
                                    color = p.textFaint,
                                )
                            }
                        }
                        Switch(
                            checked = site.enabled,
                            onCheckedChange = { vm.toggleSite(site, it) },
                            colors = switchColors(),
                        )
                    }
                }
            }
        }

        item {
            SectionCard("下载") {
                SettingLabel("同时下载任务数")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { n ->
                        ChoiceChip("$n", vm.downloadConcurrency == n, Modifier.weight(1f)) {
                            vm.updateDownloadConcurrency(n)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SettingLabel("单任务分片线程数")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4, 6).forEach { n ->
                        ChoiceChip("$n", vm.downloadThreads == n, Modifier.weight(1f)) {
                            vm.updateDownloadThreads(n)
                        }
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("下载管理", style = LumenTypography.bodyLarge, color = p.text)
                        Text("查看进度、暂停或删除任务", style = LumenTypography.labelSmall, color = p.textFaint)
                    }
                    PillButton("打开") { onOpenDownloads() }
                }
            }
        }

        item {
            SectionCard("关于") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lumen_moon_logo),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(34.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("流光影院 Lumen", style = LumenTypography.bodyLarge, color = p.text)
                        Text(
                            "v0.6.0 · Rust 核心 + Compose · 已适配小米 14 Pro",
                            style = LumenTypography.labelSmall,
                            color = p.textFaint,
                        )
                    }
                }
            }
        }
    }
}

private fun speedLabel(s: Float): String =
    if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            title,
            style = LumenTypography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 1.4.sp),
            color = p.textFaint,
        )
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun SettingLabel(text: String) {
    val p = LocalPalette.current
    Text(text, style = LumenTypography.bodyLarge, color = p.text)
    Spacer(Modifier.height(9.dp))
}

@Composable
private fun Hint(text: String) {
    val p = LocalPalette.current
    Spacer(Modifier.height(8.dp))
    Text(text, style = LumenTypography.labelSmall, color = p.textFaint, lineHeight = 16.sp)
}

@Composable
private fun ChoiceChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) p.accentWash else p.raised)
            .bounceClick {
                if (SettingsRepository.haptics) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = LumenTypography.bodyMedium.copy(
                fontSize = 12.5.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) p.accent else p.textDim,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) {
                if (SettingsRepository.haptics) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onChange(!checked)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = LumenTypography.bodyLarge, color = p.text)
            Text(subtitle, style = LumenTypography.labelSmall, color = p.textFaint, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = switchColors(),
        )
    }
}

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = LocalPalette.current.onAccent,
    checkedTrackColor = LocalPalette.current.accent,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = LocalPalette.current.textFaint,
    uncheckedTrackColor = LocalPalette.current.raised,
    uncheckedBorderColor = Color.Transparent,
)

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(p.raised)
            .bounceClick(onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, style = LumenTypography.bodyMedium, color = p.accent)
    }
}

@Composable
private fun Divider() {
    val p = LocalPalette.current
    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
    Spacer(Modifier.height(14.dp))
}

private fun formatCache(stat: CacheStat?): String {
    if (stat == null) return "暂无数据"
    val kb = stat.bytes.toDouble() / 1024.0
    val size = if (kb < 1024) String.format("%.0f KB", kb) else String.format("%.1f MB", kb / 1024)
    return "${stat.entries} 项 · $size"
}
