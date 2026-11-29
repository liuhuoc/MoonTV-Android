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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import com.moontv.app.ui.theme.Lumen
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.app.ui.theme.staggerDelayMs
import com.moontv.core.MediaDetail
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

    init {
        viewModelScope.launch {
            try {
                _detail.value = client.getDetail(sourceKey, mediaId)
            } catch (e: Exception) {
                error = e.message ?: "加载详情失败"
            }
        }
    }
}

@Composable
fun DetailRoute(
    sourceKey: String,
    mediaId: String,
    onPlay: (Int, Int) -> Unit,
    onBack: () -> Unit,
) {
    val vm: DetailViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DetailViewModel(sourceKey, mediaId) as T
        },
    )
    val detail by vm.detail.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize().background(Lumen.Night)) {
        when {
            vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.error!!, color = Lumen.Error, style = LumenTypography.bodyMedium)
            }
            detail == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在冲洗胶片...")
            }
            else -> DetailContent(detail!!, onPlay, onBack)
        }
    }
}

@Composable
private fun DetailContent(
    detail: MediaDetail,
    onPlay: (Int, Int) -> Unit,
    onBack: () -> Unit,
) {
    var selectedLine by remember { mutableStateOf(0) }
    val line = detail.playLines.getOrNull(selectedLine)

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            // 沉浸头部：海报 + 渐变蒙层
            Box(modifier = Modifier.height(320.dp).fillMaxWidth()) {
                AsyncImage(
                    model = detail.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.55f),
                )
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Lumen.Night.copy(alpha = 0.5f),
                                Lumen.Night,
                            ),
                        ),
                    ),
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.padding(16.dp).size(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Lumen.Night.copy(alpha = 0.6f)),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lumen_back),
                        contentDescription = "返回",
                        tint = Lumen.MoonGold,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(20.dp),
                ) {
                    Text(
                        detail.title,
                        style = LumenTypography.displayLarge.copy(fontSize = 32.sp),
                        color = Lumen.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        listOfNotNull(detail.year, detail.category).joinToString("  ·  "),
                        style = LumenTypography.labelMedium,
                        color = Lumen.MoonGold,
                    )
                }
            }
        }
        item {
            val desc = detail.description
            if (!desc.isNullOrEmpty()) {
                Text(
                    desc,
                    style = LumenTypography.bodyLarge,
                    color = Lumen.TextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
        item {
            // 线路切换 chips
            Text(
                "播放线路",
                style = LumenTypography.titleMedium,
                color = Lumen.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                detail.playLines.forEachIndexed { index, playLine ->
                    val active = index == selectedLine
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Lumen.MoonGold else Lumen.Surface)
                            .border(
                                1.dp,
                                if (active) Lumen.MoonGold else Lumen.Border,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ) { selectedLine = index }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            playLine.name,
                            style = LumenTypography.labelMedium,
                            color = if (active) Lumen.Night else Lumen.TextSecondary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "${line?.episodes?.size ?: 0} 集 · 选择开始放映",
                style = LumenTypography.labelMedium,
                color = Lumen.TextMuted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(12.dp))
        }
        // 选集网格：每 5 集一行，保留原始索引避免重复剧集导致 indexOf 误判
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { (epIndex, ep) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Lumen.Surface)
                                .border(1.dp, Lumen.Border, RoundedCornerShape(10.dp))
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) { onPlay(selectedLine, epIndex) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                ep.label,
                                style = LumenTypography.labelMedium,
                                color = Lumen.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(60.dp)) }
    }
}
