package com.moontv.app.ui.home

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.ContinueCard
import com.moontv.app.ui.components.DoubanPosterCard
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.DoubanRow
import com.moontv.core.PlayRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeViewModel : ViewModel() {
    private val client = AppContainer.client

    var loading by mutableStateOf(true)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var rows by mutableStateOf<List<DoubanRow>>(emptyList())
        private set
    var continues by mutableStateOf<List<PlayRecord>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        load(force = false)
    }

    fun load(force: Boolean) {
        viewModelScope.launch {
            if (force) refreshing = true else loading = true
            error = null

            // 本地记录先出，保证首页第一屏立刻有内容
            continues = withContext(Dispatchers.IO) {
                try { client.listPlayRecords(20uL) } catch (_: Exception) { emptyList() }
            }

            val data = withContext(Dispatchers.IO) {
                try { client.doubanHome(force) } catch (_: Exception) { emptyList() }
            }
            rows = data
            if (data.isEmpty()) {
                error = "推荐加载失败，可能被豆瓣限流了，稍后再试"
            }
            loading = false
            refreshing = false
        }
    }
}

@Composable
fun HomeRoute(
    onOpenDetail: (String, String) -> Unit,
    onOpenSearch: (String) -> Unit,
) {
    val vm: HomeViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val p = LocalPalette.current

    Box(modifier = Modifier.fillMaxSize().background(p.Night)) {
        when {
            vm.loading && vm.rows.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MoonPhaseLoading("正在挑选今晚的片子...")
                }
            }

            vm.rows.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyProjection(
                            title = "推荐暂时没取到",
                            subtitle = vm.error ?: "检查一下网络，或稍后重试",
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.SurfaceRaised)
                                .clickable { vm.load(force = true) }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text("重新加载", style = LumenTypography.bodyMedium, color = p.MoonGold)
                        }
                    }
                }
            }

            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        HomeTopBar(
                            refreshing = vm.refreshing,
                            onRefresh = { vm.load(force = true) },
                            onOpenSearch = onOpenSearch,
                        )
                    }

                    if (vm.continues.isNotEmpty()) {
                        item {
                            SectionTitle("继续观看")
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                items(vm.continues, key = { it.sourceKey + it.mediaId }) { rec ->
                                    val ratio = if (rec.durationMs > 0uL) {
                                        rec.positionMs.toFloat() / rec.durationMs.toFloat()
                                    } else 0f
                                    ContinueCard(
                                        title = rec.title,
                                        poster = rec.poster,
                                        episodeLabel = rec.episodeLabel.ifEmpty { "上次看到" },
                                        progress = ratio,
                                        onClick = { onOpenDetail(rec.sourceKey, rec.mediaId) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }

                    items(vm.rows, key = { it.key }) { row ->
                        Column {
                            SectionTitle(row.title)
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                items(row.items, key = { row.key + it.id }) { item ->
                                    DoubanPosterCard(
                                        item = item,
                                        width = 108.dp,
                                        onClick = { onOpenSearch(item.title) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenSearch: (String) -> Unit,
) {
    val p = LocalPalette.current
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "流光",
                        style = LumenTypography.headlineMedium.copy(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold),
                        color = p.TextPrimary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "影院",
                        style = LumenTypography.titleMedium,
                        color = p.MoonGold,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
                Text("今晚看点什么", style = LumenTypography.bodyMedium, color = p.TextMuted)
            }
            Icon(
                painter = painterResource(R.drawable.ic_lumen_refresh),
                contentDescription = "刷新推荐",
                tint = if (refreshing) p.MoonGold else p.TextSecondary,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(p.SurfaceRaised)
                    .clickable(enabled = !refreshing) { onRefresh() }
                    .padding(9.dp),
            )
        }

        Spacer(Modifier.height(16.dp))

        // 搜索入口：点击进入搜索页
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.Surface)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onOpenSearch("") }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lumen_search),
                contentDescription = null,
                tint = p.TextMuted,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "搜索电影、剧集、演员",
                style = LumenTypography.bodyMedium,
                color = p.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun SectionTitle(title: String) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(15.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.verticalGradient(listOf(p.MoonGold, p.Amber)),
                ),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            title,
            style = LumenTypography.titleMedium,
            color = p.TextPrimary,
        )
    }
    Spacer(Modifier.height(10.dp))
}
