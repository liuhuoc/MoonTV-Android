package com.moontv.app.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.PlatformChipWrap
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenSectionHeader
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.app.ui.theme.bounceClick
import com.moontv.app.ui.theme.staggerDelayMs
import com.moontv.core.MediaDetail
import com.moontv.core.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class DetailViewModel(
    private val sourceKey: String,
    private val mediaId: String,
) : ViewModel() {
    private val client = AppContainer.client
    private val _detail = MutableStateFlow<MediaDetail?>(null)
    val detail: StateFlow<MediaDetail?> = _detail.asStateFlow()

    var error by mutableStateOf<String?>(null)
        private set
    var isFavorite by mutableStateOf(false)
        private set
    var downloadHint by mutableStateOf<String?>(null)
        private set

    /** 同一部片在其他源上的条目 —— 换源用 */
    var alternatives by mutableStateOf<List<MediaItem>>(emptyList())
        private set

    init {
        viewModelScope.launch {
            try {
                val d = client.getDetail(sourceKey, mediaId)
                _detail.value = d
                loadAlternatives(d.title)
            } catch (e: Exception) {
                error = e.message ?: "加载详情失败"
            }
            isFavorite = try { client.isFavorite(mediaId, sourceKey) } catch (_: Exception) { false }
        }
    }

    /** 聚合搜索同名作品，过滤掉当前源 —— 这就是「跨源换源」 */
    private fun loadAlternatives(title: String) {
        viewModelScope.launch {
            val target = normalize(title)
            val found = try {
                client.search(title).items
            } catch (_: Exception) {
                emptyList()
            }
            alternatives = found
                .filter { normalize(it.title) == target && it.sourceKey != sourceKey }
                .distinctBy { it.sourceKey }
                .take(8)
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            val d = _detail.value
            if (isFavorite) {
                try { client.removeFavorite(mediaId, sourceKey) } catch (_: Exception) {}
                isFavorite = false
            } else {
                if (d != null) {
                    try {
                        client.addFavorite(
                            com.moontv.core.Favorite(
                                mediaId,
                                sourceKey,
                                d.title,
                                d.poster,
                                System.currentTimeMillis() / 1000,
                            ),
                        )
                        isFavorite = true
                    } catch (_: Exception) {}
                }
            }
        }
    }

    fun downloadEpisode(lineIndex: Int, episodeIndex: Int) {
        val d = _detail.value ?: return
        val ep = d.playLines.getOrNull(lineIndex)?.episodes?.getOrNull(episodeIndex) ?: return
        viewModelScope.launch {
            try {
                val id = client.createDownloadTask(d.title, ep.label, ep.url)
                client.startDownload(id)
                downloadHint = "已加入下载队列：${ep.label}"
            } catch (e: Exception) {
                downloadHint = "下载失败：${e.message}"
            }
            kotlinx.coroutines.delay(2000)
            downloadHint = null
        }
    }

    private fun normalize(raw: String): String =
        raw.filter { it.isLetterOrDigit() }.lowercase()
}

@Composable
fun DetailRoute(
    sourceKey: String,
    mediaId: String,
    onPlay: (Int, Int) -> Unit,
    onBack: () -> Unit,
    onSwitchSource: (String, String) -> Unit = { _, _ -> },
) {
    val vm: DetailViewModel = viewModel(
        key = "detail-$sourceKey-$mediaId",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DetailViewModel(sourceKey, mediaId) as T
        },
    )
    val detail by vm.detail.collectAsStateWithLifecycle()
    val p = LocalPalette.current

    Box(modifier = Modifier.fillMaxSize().background(p.bg)) {
        when {
            vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.error ?: "加载失败", color = p.error, style = LumenTypography.bodyMedium)
            }

            detail == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在冲洗胶片...")
            }

            else -> {
                DetailContent(detail!!, vm, onPlay, onBack, onSwitchSource)
                if (vm.downloadHint != null) {
                    Box(
                        Modifier.fillMaxSize().statusBarsPadding().padding(20.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(p.raised)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                vm.downloadHint.orEmpty(),
                                style = LumenTypography.labelMedium,
                                color = p.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    detail: MediaDetail,
    vm: DetailViewModel,
    onPlay: (Int, Int) -> Unit,
    onBack: () -> Unit,
    onSwitchSource: (String, String) -> Unit,
) {
    var selectedLine by remember(detail.id) { mutableStateOf(0) }
    var descExpanded by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    val line = detail.playLines.getOrNull(selectedLine)

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            // 沉浸头部：海报铺底 + 双向渐变，信息压在底部
            Box(modifier = Modifier.height(360.dp).fillMaxWidth()) {
                AsyncImage(
                    model = detail.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.62f),
                )
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to p.bg.copy(alpha = 0.55f),
                            0.35f to p.bg.copy(alpha = 0.15f),
                            0.75f to p.bg.copy(alpha = 0.85f),
                            1f to p.bg,
                        ),
                    ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(p.bg.copy(alpha = 0.45f))
                            .bounceClick(onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lumen_back),
                            contentDescription = "返回",
                            tint = p.text,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(p.bg.copy(alpha = 0.45f))
                            .bounceClick { vm.toggleFavorite() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lumen_favorite),
                            contentDescription = "收藏",
                            tint = if (vm.isFavorite) p.accent else p.textDim,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                    Text(
                        detail.title,
                        style = LumenTypography.displayLarge.copy(fontSize = 30.sp),
                        color = p.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        listOfNotNull(
                            detail.year,
                            detail.category,
                            detail.playLines.firstOrNull()?.episodes?.size?.let { "$it 集" },
                        ).joinToString("  ·  "),
                        style = LumenTypography.labelMedium,
                        color = p.textDim,
                    )
                }
            }
        }

        // 主操作
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.accent)
                        .bounceClick { onPlay(selectedLine, 0) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lumen_play),
                        contentDescription = null,
                        tint = p.onAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if ((line?.episodes?.size ?: 0) > 1) "从第 1 集开始" else "立即播放",
                        style = LumenTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = p.onAccent,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .height(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.surface)
                        .border(1.dp, p.line, RoundedCornerShape(12.dp))
                        .bounceClick { vm.toggleFavorite() }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (vm.isFavorite) "已收藏" else "收藏",
                        style = LumenTypography.bodyLarge,
                        color = if (vm.isFavorite) p.accent else p.textDim,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // 简介
        item {
            val desc = detail.description
            if (!desc.isNullOrEmpty()) {
                Text(
                    desc,
                    style = LumenTypography.bodyLarge.copy(lineHeight = 23.sp),
                    color = p.textDim,
                    maxLines = if (descExpanded) 40 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .clickable { descExpanded = !descExpanded },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (descExpanded) "收起" else "展开全部",
                    style = LumenTypography.labelMedium,
                    color = p.accent,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .clickable { descExpanded = !descExpanded },
                )
                Spacer(Modifier.height(20.dp))
            }
        }

        // 线路
        item {
            LumenSectionHeader(
                title = "播放线路",
                subtitle = if (detail.playLines.size > 1) "画面不对时换一条线路试试" else null,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                detail.playLines.forEachIndexed { index, playLine ->
                    val active = index == selectedLine
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) p.accentWash else p.surface)
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ) { selectedLine = index }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            playLine.name,
                            style = LumenTypography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (active) p.accent else p.textDim,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "${line?.episodes?.size ?: 0} 集 · 点选集数开始播放",
                style = LumenTypography.labelMedium,
                color = p.textFaint,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(10.dp))
        }

        // 选集网格：每 5 集一行，保留原始索引
        val episodes = line?.episodes ?: emptyList()
        val rows = episodes.withIndex().chunked(5)
        itemsIndexed(rows) { rowIndex, row ->
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(tween(LumenMotion.REVEAL_DURATION)) +
                    slideInVertically(
                        initialOffsetY = { it / 4 },
                        animationSpec = tween(
                            LumenMotion.REVEAL_DURATION,
                            delayMillis = staggerDelayMs(rowIndex),
                        ),
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    row.forEach { (epIndex, ep) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.surface)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) { onPlay(selectedLine, epIndex) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                ep.label,
                                style = LumenTypography.labelMedium.copy(fontSize = 12.sp),
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(22.dp)
                                    .clickable { vm.downloadEpisode(selectedLine, epIndex) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lumen_download),
                                    contentDescription = "下载",
                                    tint = p.textFaint,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 换源：聚合搜索里同一部片在其他源的版本
        item {
            if (vm.alternatives.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                LumenSectionHeader(
                    title = "换源播放",
                    subtitle = "当前源不理想时，试试其他片源",
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    vm.alternatives.forEach { alt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(p.surface)
                                .bounceClick { onSwitchSource(alt.sourceKey, alt.id) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    alt.sourceName,
                                    style = LumenTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.text,
                                )
                                Text(
                                    listOfNotNull(alt.remarks, alt.year).joinToString(" · ")
                                        .ifBlank { "同名片源" },
                                    style = LumenTypography.labelSmall,
                                    color = p.textFaint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text("换源", style = LumenTypography.labelMedium, color = p.accent)
                        }
                    }
                }
            }
        }

        // 正版平台：会员别浪费 —— 直接带着片名跳去官方 App
        item {
            Spacer(Modifier.height(26.dp))
            LumenSectionHeader(
                title = "在正版平台看",
                subtitle = "跳转官方 App，会员画质与音效原样生效",
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            PlatformChipWrap(
                keyword = detail.title,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        item {
            Spacer(Modifier.height(24.dp).navigationBarsPadding())
            Spacer(Modifier.height(24.dp))
        }
    }
}
