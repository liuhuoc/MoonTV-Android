package com.moontv.app.ui.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.moontv.app.ui.theme.LumenSectionHeader
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.bounceClick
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding(),
    ) {
        when {
            vm.loading && vm.rows.isEmpty() -> HomeSkeleton()

            vm.rows.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyProjection(
                            title = "推荐暂时没取到",
                            subtitle = vm.error ?: "检查一下网络，或稍后重试",
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(p.raised)
                                .bounceClick { vm.load(force = true) }
                                .padding(horizontal = 22.dp, vertical = 10.dp),
                        ) {
                            Text("重新加载", style = LumenTypography.bodyMedium, color = p.accent)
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
                            onOpenSearch = { onOpenSearch("") },
                        )
                    }

                    if (vm.continues.isNotEmpty()) {
                        item {
                            LumenSectionHeader(
                                title = "继续观看",
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                items(vm.continues.take(12), key = { it.sourceKey + it.mediaId }) { rec ->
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
                            Spacer(Modifier.height(22.dp))
                        }
                    }

                    items(vm.rows, key = { it.key }) { row ->
                        Column {
                            LumenSectionHeader(title = row.title)
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(11.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                items(row.items, key = { row.key + it.id }) { item ->
                                    DoubanPosterCard(
                                        item = item,
                                        width = 106.dp,
                                        onClick = { onOpenSearch(item.title) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    // 刷新图标转一圈，作为「正在取数」的轻量反馈
    val spin = if (refreshing) {
        val transition = rememberInfiniteTransition(label = "refreshSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900)),
            label = "angle",
        )
        angle
    } else 0f

    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "流光影院",
                    style = LumenTypography.headlineMedium.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = p.text,
                )
                Spacer(Modifier.height(2.dp))
                Text("今晚看点什么", style = LumenTypography.bodyMedium, color = p.textFaint)
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(p.raised)
                    .bounceClick {
                        if (!refreshing) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRefresh()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_refresh),
                    contentDescription = "换一批",
                    tint = if (refreshing) p.accent else p.textDim,
                    modifier = Modifier.size(17.dp).rotate(spin),
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // 搜索入口
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(p.surface)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onOpenSearch,
                )
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lumen_search),
                contentDescription = null,
                tint = p.textFaint,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "搜索电影、剧集、演员",
                style = LumenTypography.bodyMedium,
                color = p.textFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** 骨架屏：比转圈更接近真实布局，加载完成时不会「跳一下」 */
@Composable
private fun HomeSkeleton() {
    val p = LocalPalette.current
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alpha",
    )

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .width(120.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(p.raised.copy(alpha = alpha)),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .width(88.dp)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(p.raised.copy(alpha = alpha * 0.7f)),
        )
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(p.surface.copy(alpha = alpha)),
        )
        Spacer(Modifier.height(24.dp))
        repeat(2) {
            Box(
                Modifier
                    .width(96.dp)
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.raised.copy(alpha = alpha)),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .width(106.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.raised.copy(alpha = alpha)),
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}
