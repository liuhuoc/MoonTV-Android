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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.core.SettingsRepository
import com.moontv.app.core.ThemeState
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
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
fun SettingsRoute(onOpenDownloads: () -> Unit) {
    val vm: SettingsViewModel = viewModel()
    val p = LocalPalette.current

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(p.Night),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(top = 18.dp, bottom = 2.dp)) {
                Text(
                    "设置",
                    style = LumenTypography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = p.TextPrimary,
                )
                Text("按自己的习惯调教这个影院", style = LumenTypography.bodyMedium, color = p.TextMuted)
            }
        }

        // 外观
        item {
            SectionCard("外观") {
                Text("主题", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeChip("跟随系统", vm.themeMode == SettingsRepository.THEME_SYSTEM, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_SYSTEM)
                    }
                    ThemeChip("浅色", vm.themeMode == SettingsRepository.THEME_LIGHT, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_LIGHT)
                    }
                    ThemeChip("深色", vm.themeMode == SettingsRepository.THEME_DARK, Modifier.weight(1f)) {
                        vm.setTheme(SettingsRepository.THEME_DARK)
                    }
                }
            }
        }

        // 播放
        item {
            SectionCard("播放") {
                Text("解码方式", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeChip("硬解优先", vm.decoder == SettingsRepository.DECODER_HARD, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_HARD)
                    }
                    ThemeChip("软解优先", vm.decoder == SettingsRepository.DECODER_SOFT, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_SOFT)
                    }
                    ThemeChip("仅硬解", vm.decoder == SettingsRepository.DECODER_HARD_ONLY, Modifier.weight(1f)) {
                        vm.updateDecoder(SettingsRepository.DECODER_HARD_ONLY)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "花屏、黑屏时优先尝试「软解优先」",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )

                Divider()

                Text("默认倍速", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                        ThemeChip(
                            label = if (s == 1.0f) "1x" else "${s}x".replace(".0x", "x"),
                            active = vm.speed == s,
                            modifier = Modifier.weight(1f),
                        ) { vm.updateSpeed(s) }
                    }
                }

                Divider()

                SwitchRow(
                    title = "进入播放自动横屏",
                    subtitle = "全屏观看体验更好",
                    checked = vm.autoFullscreen,
                    onChange = { vm.updateAutoFullscreen(it) },
                )
                SwitchRow(
                    title = "播完自动下一集",
                    subtitle = "连续追剧不用手动点",
                    checked = vm.autoNext,
                    onChange = { vm.updateAutoNext(it) },
                )
                SwitchRow(
                    title = "智能跳过广告",
                    subtitle = "片头检测到广告段时自动越过",
                    checked = vm.skipAd,
                    onChange = { vm.updateSkipAd(it) },
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "片头片尾跳过按每部影片单独设置，在播放页的「播放设置」里调",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )
            }
        }

        // 缓存
        item {
            SectionCard("缓存") {
                Text("推荐与分类缓存时长", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "缓存能显著减少请求，豆瓣对频繁访问会限流",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 180, 360).forEach { m ->
                        ThemeChip(
                            label = if (m < 60) "${m}分钟" else "${m / 60}小时",
                            active = vm.cacheMinutes == m,
                            modifier = Modifier.weight(1f),
                        ) { vm.updateCacheMinutes(m) }
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("已缓存数据", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                        Text(
                            formatCache(vm.cacheStat),
                            style = LumenTypography.labelSmall,
                            color = p.TextMuted,
                        )
                    }
                    PillButton(if (vm.clearing) "清理中..." else "清空缓存") { vm.clearCache() }
                }
            }
        }

        // 内容源
        item {
            SectionCard("内容源") {
                Text(
                    "关闭不稳定的源可以加快搜索",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )
                Spacer(Modifier.height(6.dp))
                vm.sites.forEachIndexed { index, site ->
                    if (index > 0) Divider()
                    val h = vm.health[site.key]
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when {
                                        h == null -> p.TextMuted
                                        h.circuitOpen -> p.Error
                                        h.score >= 70 -> p.Success
                                        else -> p.Amber
                                    },
                                ),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                site.name,
                                style = LumenTypography.bodyMedium,
                                color = p.TextPrimary,
                            )
                            if (h != null) {
                                Text(
                                    "健康度 ${h.score.toInt()} · 成功 ${h.success} / 失败 ${h.failures}",
                                    style = LumenTypography.labelSmall,
                                    color = p.TextMuted,
                                )
                            }
                        }
                        Switch(
                            checked = site.enabled,
                            onCheckedChange = { vm.toggleSite(site, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = p.Night,
                                checkedTrackColor = p.MoonGold,
                                uncheckedThumbColor = p.TextMuted,
                                uncheckedTrackColor = p.SurfaceRaised,
                            ),
                        )
                    }
                }
            }
        }

        // 下载
        item {
            SectionCard("下载") {
                Text("同时下载任务数", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { n ->
                        ThemeChip(
                            label = "$n",
                            active = vm.downloadConcurrency == n,
                            modifier = Modifier.weight(1f),
                        ) { vm.updateDownloadConcurrency(n) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("单任务分片线程数", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4, 6).forEach { n ->
                        ThemeChip(
                            label = "$n",
                            active = vm.downloadThreads == n,
                            modifier = Modifier.weight(1f),
                        ) { vm.updateDownloadThreads(n) }
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("下载管理", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                        Text("查看进度、暂停或删除任务", style = LumenTypography.labelSmall, color = p.TextMuted)
                    }
                    PillButton("打开") { onOpenDownloads() }
                }
            }
        }

        // 关于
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
                        Text("流光影院 Lumen", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                        Text("v0.4.0 · Rust 核心 + Compose", style = LumenTypography.labelSmall, color = p.TextMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.Surface)
            .padding(14.dp),
    ) {
        Text(
            title,
            style = LumenTypography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 1.sp),
            color = p.MoonGold,
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ThemeChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) p.MoonGold else p.SurfaceRaised)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClick() }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = LumenTypography.bodyMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) p.Night else p.TextSecondary,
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
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = LumenTypography.bodyLarge, color = p.TextPrimary)
            Text(subtitle, style = LumenTypography.labelSmall, color = p.TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.Night,
                checkedTrackColor = p.MoonGold,
                uncheckedThumbColor = p.TextMuted,
                uncheckedTrackColor = p.SurfaceRaised,
            ),
        )
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(p.SurfaceRaised)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, style = LumenTypography.bodyMedium, color = p.MoonGold)
    }
}

@Composable
private fun Divider() {
    val p = LocalPalette.current
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.Border.copy(alpha = 0.6f)))
    Spacer(Modifier.height(12.dp))
}

private fun formatCache(stat: CacheStat?): String {
    if (stat == null) return "暂无数据"
    val kb = stat.bytes.toDouble() / 1024.0
    val size = if (kb < 1024) String.format("%.0f KB", kb) else String.format("%.1f MB", kb / 1024)
    return "${stat.entries} 项 · $size"
}
