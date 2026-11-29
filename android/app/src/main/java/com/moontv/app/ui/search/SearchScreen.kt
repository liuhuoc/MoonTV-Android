package com.moontv.app.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.Lumen
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.app.ui.theme.ShimmerBar
import com.moontv.app.ui.theme.staggerDelayMs
import com.moontv.core.MediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val summary: String = "",
    val searched: Boolean = false,
)

class SearchViewModel : ViewModel() {
    private val client = AppContainer.client
    var keyword by mutableStateOf("")
        private set
    val results = mutableStateListOf<MediaItem>()
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    fun updateKeyword(value: String) { keyword = value }

    fun search() {
        if (keyword.isBlank()) return
        viewModelScope.launch {
            _uiState.value = SearchUiState(isLoading = true, searched = true)
            // 让月相动画至少展示一瞬，避免快速闪过
            val started = System.currentTimeMillis()
            try {
                val outcome = client.search(keyword)
                val elapsed = System.currentTimeMillis() - started
                if (elapsed < 450) delay(450 - elapsed)
                results.clear()
                results.addAll(outcome.items)
                val ok = outcome.sources.count { it.success }
                _uiState.value = SearchUiState(
                    summary = "${outcome.items.size} 部作品 · $ok/${outcome.sources.size} 源在线 · ${outcome.elapsedMs}ms",
                )
            } catch (e: Exception) {
                _uiState.value = SearchUiState(error = e.message ?: "搜索失败", searched = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchRoute(
    onOpenDetail: (String, String) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val vm: SearchViewModel = viewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = Lumen.Night,
        topBar = { LumenTopBar(onOpenDownloads) },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            // 顶部环境光晕
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Lumen.MoonGold.copy(alpha = 0.07f), Color.Transparent),
                        ),
                    ),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                SearchHeader(
                    keyword = vm.keyword,
                    onKeywordChange = { vm.updateKeyword(it) },
                    onSearch = { vm.search() },
                    enabled = !state.isLoading,
                )

                when {
                    state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MoonPhaseLoading()
                    }
                    state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(state.error!!, color = Lumen.Error, style = LumenTypography.bodyMedium)
                    }
                    else -> ResultsList(vm, state, onOpenDetail)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LumenTopBar(onOpenDownloads: () -> Unit) {
    androidx.compose.material3.TopAppBar(
        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
        ),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_moon_logo),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "LUMEN",
                    style = LumenTypography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                    ),
                    color = Lumen.MoonGold,
                )
            }
        },
        actions = {
            IconButton(onClick = onOpenDownloads) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_download),
                    contentDescription = "下载管理",
                    tint = Lumen.MoonBlue,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchHeader(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    enabled: Boolean,
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(
            "今夜，想看点什么？",
            style = LumenTypography.headlineMedium,
            color = Lumen.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "MOONLIT CINEMA · 全网聚合搜索",
            style = LumenTypography.labelSmall,
            color = Lumen.TextMuted,
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = keyword,
                onValueChange = onKeywordChange,
                placeholder = { Text("输入片名，探索光影...", color = Lumen.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Lumen.Surface,
                    unfocusedContainerColor = Lumen.Surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Lumen.TextPrimary,
                    unfocusedTextColor = Lumen.TextPrimary,
                    cursorColor = Lumen.MoonGold,
                ),
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_lumen_search),
                        contentDescription = null,
                        tint = Lumen.MoonGold,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(listOf(Lumen.MoonGold, Lumen.Amber)),
                    )
                    .clickable(
                        enabled = enabled,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { onSearch() },
                contentAlignment = Alignment.Center,
            ) {
                Text("→", style = LumenTypography.titleLarge, color = Lumen.Night)
            }
        }
        Spacer(Modifier.height(6.dp))
        ShimmerBar(progress = 1f)
    }
}

@Composable
private fun ResultsList(
    vm: SearchViewModel,
    state: SearchUiState,
    onOpenDetail: (String, String) -> Unit,
) {
    if (state.summary.isEmpty() && vm.results.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyProjection(
                title = "放映厅尚未开灯",
                subtitle = "搜索一部作品，让月光为你放映",
            )
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            state.summary,
            style = LumenTypography.labelMedium,
            color = Lumen.TextSecondary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(vm.results, key = { _, item -> "${item.sourceKey}_${item.id}" }) { index, item ->
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(LumenMotion.REVEAL_DURATION)) +
                        slideInVertically(
                            initialOffsetY = { it / 3 },
                            animationSpec = tween(
                                LumenMotion.REVEAL_DURATION,
                                delayMillis = staggerDelayMs(index),
                            ),
                        ),
                ) {
                    MediaCard(item, onClick = { onOpenDetail(item.sourceKey, item.id) })
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

@Composable
private fun MediaCard(item: MediaItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Lumen.Surface)
            .drawBehind {
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Lumen.Border.copy(alpha = 0.6f), Color.Transparent),
                    ),
                    size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height),
                )
            }
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(12.dp),
    ) {
        // 海报框：无图时用自绘月相占位
        Box(
            modifier = Modifier
                .width(72.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Lumen.SurfaceRaised, Lumen.Night),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f).height(108.dp)) {
            Text(
                item.title,
                style = LumenTypography.titleMedium,
                color = Lumen.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                listOfNotNull(item.year, item.category, item.remarks).joinToString(" · "),
                style = LumenTypography.bodyMedium,
                color = Lumen.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Lumen.MoonGold),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    item.sourceName + if (item.alsoOn.isNotEmpty()) "  +${item.alsoOn.size}源" else "",
                    style = LumenTypography.labelSmall,
                    color = Lumen.MoonGold,
                )
            }
        }
    }
}
