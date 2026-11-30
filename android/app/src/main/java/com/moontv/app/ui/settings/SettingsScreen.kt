package com.moontv.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.moontv.core.ApiSite

class SettingsViewModel : ViewModel() {
    private val client = AppContainer.client
    val sites = mutableStateListOf<ApiSite>()

    var isDark by mutableStateOf(ThemeState.isDark)
        private set
    var decoder by mutableStateOf(SettingsRepository.decoderMode)
        private set
    var skipIntro by mutableStateOf(SettingsRepository.skipIntroSec)
        private set
    var skipOutro by mutableStateOf(SettingsRepository.skipOutroSec)
        private set
    var skipAd by mutableStateOf(SettingsRepository.skipAd)
        private set
    var autoFullscreen by mutableStateOf(SettingsRepository.autoFullscreen)
        private set
    var speed by mutableStateOf(SettingsRepository.speed)
        private set

    init { refreshSites() }

    fun refreshSites() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                try { client.allSites() } catch (_: Exception) { emptyList() }
            }
            sites.clear(); sites.addAll(list)
        }
    }

    fun toggleTheme(value: Boolean) { isDark = value; ThemeState.set(value) }

    fun updateDecoder(value: Int) { decoder = value; SettingsRepository.decoderMode = value }

    fun updateSkipIntro(value: Int) { skipIntro = value.coerceIn(0, 180); SettingsRepository.skipIntroSec = skipIntro }

    fun updateSkipOutro(value: Int) { skipOutro = value.coerceIn(0, 180); SettingsRepository.skipOutroSec = skipOutro }

    fun updateSkipAd(value: Boolean) { skipAd = value; SettingsRepository.skipAd = value }

    fun updateAutoFullscreen(value: Boolean) { autoFullscreen = value; SettingsRepository.autoFullscreen = value }

    fun updateSpeed(value: Float) { speed = value; SettingsRepository.speed = value }

    fun toggleSite(site: ApiSite, enabled: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.setSiteEnabled(site.key, enabled) } catch (_: Exception) {} }
            val idx = sites.indexOfFirst { it.key == site.key }
            if (idx >= 0) sites[idx] = sites[idx].copy(enabled = enabled)
        }
    }
}

@Composable
fun SettingsRoute() {
    val vm: SettingsViewModel = viewModel()
    val p = LocalPalette.current

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(p.Night),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
                Text("设置", style = LumenTypography.headlineMedium, color = p.TextPrimary, fontWeight = FontWeight.Bold)
                Text("LUMEN · 流光影院", style = LumenTypography.labelSmall, color = p.MoonGold)
            }
        }

        // 外观
        item {
            SettingsGroup(title = "外观") {
                SwitchRow(
                    title = "夜间模式",
                    subtitle = if (vm.isDark) "当前：月夜深色" else "当前：日出浅色",
                    checked = vm.isDark,
                    icon = if (vm.isDark) R.drawable.ic_lumen_moon_logo else R.drawable.ic_lumen_settings,
                ) { vm.toggleTheme(it) }
            }
        }

        // 播放器
        item {
            SettingsGroup(title = "播放器") {
                ClickRow(title = "解码方式", subtitle = decoderLabel(vm.decoder), icon = R.drawable.ic_lumen_play) {
                    vm.updateDecoder(when (vm.decoder) { 0 -> 1; 1 -> 2; else -> 0 })
                }
                StepperRow(title = "跳过片头", subtitle = "${vm.skipIntro} 秒（0 为关闭）", value = vm.skipIntro) { vm.updateSkipIntro(it) }
                StepperRow(title = "跳过片尾", subtitle = "${vm.skipOutro} 秒（0 为关闭）", value = vm.skipOutro) { vm.updateSkipOutro(it) }
                SwitchRow(
                    title = "智能跳过广告",
                    subtitle = "自动跳过片头广告与重复预告",
                    checked = vm.skipAd,
                    icon = R.drawable.ic_lumen_settings,
                ) { vm.updateSkipAd(it) }
                SwitchRow(
                    title = "播放自动横屏",
                    subtitle = "进入播放时自动切到横屏全屏",
                    checked = vm.autoFullscreen,
                    icon = R.drawable.ic_lumen_settings,
                ) { vm.updateAutoFullscreen(it) }
                ClickRow(title = "默认倍速", subtitle = "${vm.speed}x", icon = R.drawable.ic_lumen_play) {
                    val next = when (vm.speed) {
                        1.0f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2.0f
                        else -> 1.0f
                    }
                    vm.updateSpeed(next)
                }
            }
        }

        // 视频源
        item {
            SettingsGroup(title = "视频源 · ${vm.sites.count { it.enabled }}/${vm.sites.size} 已启用") {
                vm.sites.forEach { site ->
                    SwitchRow(
                        title = site.name,
                        subtitle = site.api,
                        checked = site.enabled,
                        icon = R.drawable.ic_lumen_search,
                    ) { vm.toggleSite(site, it) }
                }
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
                Text("Lumen 流光影院 v0.3.0", style = LumenTypography.labelMedium, color = p.TextSecondary)
                Spacer(Modifier.height(4.dp))
                Text("Rust Core · Compose · Media3", style = LumenTypography.labelSmall, color = p.TextMuted)
            }
        }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

private fun decoderLabel(mode: Int) = when (mode) {
    SettingsRepository.DECODER_SOFT -> "软解优先（兼容性好）"
    SettingsRepository.DECODER_HARD_ONLY -> "仅硬解（省电）"
    else -> "硬解优先（推荐）"
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(p.Surface).border(1.dp, p.Border, RoundedCornerShape(16.dp))
            .padding(vertical = 6.dp),
    ) {
        Text(
            title,
            style = LumenTypography.labelMedium,
            color = p.MoonGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        content()
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, icon: Int, onChecked: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onChecked(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = p.MoonGold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = LumenTypography.titleMedium, color = p.TextPrimary)
            Text(subtitle, style = LumenTypography.labelSmall, color = p.TextMuted, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.Night,
                checkedTrackColor = p.MoonGold,
                uncheckedThumbColor = p.TextMuted,
                uncheckedTrackColor = p.Border,
            ),
        )
    }
}

@Composable
private fun ClickRow(title: String, subtitle: String, icon: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = p.MoonGold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = LumenTypography.titleMedium, color = p.TextPrimary)
            Text(subtitle, style = LumenTypography.labelSmall, color = p.TextMuted)
        }
        Text("›", style = LumenTypography.titleLarge, color = p.TextMuted)
    }
}

@Composable
private fun StepperRow(title: String, subtitle: String, value: Int, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LumenTypography.titleMedium, color = p.TextPrimary)
            Text(subtitle, style = LumenTypography.labelSmall, color = p.TextMuted)
        }
        StepButton("−") { onChange(value - 5) }
        Spacer(Modifier.width(8.dp))
        Text("$value", style = LumenTypography.titleMedium, color = p.MoonGold)
        Spacer(Modifier.width(8.dp))
        StepButton("+") { onChange(value + 5) }
    }
}

@Composable
private fun StepButton(symbol: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(p.SurfaceRaised)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = LumenTypography.titleMedium, color = p.TextPrimary)
    }
}
