package com.moontv.app.ui.home

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.MediaPosterCard
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.Category
import com.moontv.core.MediaItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

data class HomeRow(val title: String, val subtitle: String, val items: List<MediaItem>)

class HomeViewModel : ViewModel() {
    private val client = AppContainer.client
    var loading by mutableStateOf(true)
        private set
    var featured by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var rows by mutableStateOf<List<HomeRow>>(emptyList())
        private set
    var categories by mutableStateOf<List<Category>>(emptyList())
        private set

    init { load() }

    fun load() {
        viewModelScope.launch {
            loading = true
            withContext(Dispatchers.IO) {
                // 分类列表
                val cats = try { client.categories() } catch (_: Exception) { emptyList() }
                categories = cats

                // 焦点图 + 若干分类行并发拉取
                val tasks = mutableListOf<kotlinx.coroutines.Deferred<Pair<String, List<MediaItem>>>>()
                tasks.add(async {
                    val r = try { client.discover("", 1uL).items } catch (_: Exception) { emptyList() }
                    "全部" to r
                })
                // 取前 4 个分类作为推荐行
                cats.take(4).forEach { cat ->
                    tasks.add(async {
                        val r = try { client.discover(cat.name, 1uL).items } catch (_: Exception) { emptyList() }
                        cat.name to r
                    })
                }
                val results = tasks.awaitAll()

                featured = results.firstOrNull { it.first == "全部" }?.second?.take(8) ?: emptyList()
                val built = results.filter { it.first != "全部" && it.second.isNotEmpty() }
                    .map { HomeRow(it.first, "热门${it.first} · 为你精选", it.second.take(14)) }
                rows = built
            }
            loading = false
        }
    }
}

@Composable
fun HomeRoute(
    onOpenDetail: (String, String) -> Unit,
    onOpenCategory: (String) -> Unit,
) {
    val vm: HomeViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val p = LocalPalette.current

    Box(modifier = Modifier.fillMaxSize().background(p.Night)) {
        if (vm.loading && vm.rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在铺设光影长廊...")
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    HomeHeader(categories = vm.categories, onOpenCategory = onOpenCategory)
                }
                if (vm.featured.isNotEmpty()) {
                    item {
                        FeaturedCarousel(items = vm.featured, onOpenDetail = onOpenDetail)
                        Spacer(Modifier.height(8.dp))
                    }
                }
                vm.rows.forEach { row ->
                    item {
                        RowSection(row = row, onOpenDetail = onOpenDetail, onMore = { onOpenCategory(row.title) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

@Composable
private fun HomeHeader(categories: List<Category>, onOpenCategory: (String) -> Unit) {
    val p = LocalPalette.current
    Column(modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp)) {
        Text(
            "LUMEN 流光影院",
            style = LumenTypography.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 2.sp),
            color = p.MoonGold,
        )
        Spacer(Modifier.height(2.dp))
        Text("今夜的光影，为你而放", style = LumenTypography.bodyMedium, color = p.TextSecondary)
        Spacer(Modifier.height(16.dp))
        if (categories.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 20.dp),
            ) { items(categories) { cat ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(p.Surface)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { onOpenCategory(cat.name) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(cat.name, style = LumenTypography.labelMedium, color = p.TextPrimary)
                }
            } }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun FeaturedCarousel(items: List<MediaItem>, onOpenDetail: (String, String) -> Unit) {
    if (items.isEmpty()) return
    val p = LocalPalette.current
    var page by remember { mutableStateOf(0) }
    val count = items.size.coerceAtMost(6)
    val item = items[page % count]

    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5000)
            page = (page + 1) % count
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onOpenDetail(item.sourceKey, item.id) },
    ) {
        AsyncImage(
            model = item.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, p.Night.copy(alpha = 0.55f), p.Night),
                ),
            ),
        )
        Column(modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(p.MoonGold)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text("焦点放映", style = LumenTypography.labelSmall, color = p.Night)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                item.title,
                style = LumenTypography.headlineMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(item.year, item.category, item.remarks).joinToString(" · "),
                style = LumenTypography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
            )
        }
        // 分页指示器
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(count) { idx ->
                val width by animateDpAsState(if (idx == page % count) 16.dp else 5.dp)
                Box(
                    Modifier.width(width).height(5.dp).clip(RoundedCornerShape(50))
                        .background(if (idx == page % count) p.MoonGold else Color.White.copy(alpha = 0.4f)),
                )
            }
        }
    }
}

@Composable
private fun RowSection(
    row: HomeRow,
    onOpenDetail: (String, String) -> Unit,
    onMore: () -> Unit,
) {
    val p = LocalPalette.current
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(p.MoonGold))
            Spacer(Modifier.width(8.dp))
            Text(row.title, style = LumenTypography.titleMedium, color = p.TextPrimary)
            Spacer(Modifier.width(8.dp))
            Text(row.subtitle, style = LumenTypography.labelSmall, color = p.TextMuted,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "更多 ›",
                style = LumenTypography.labelMedium,
                color = p.MoonGold,
                modifier = Modifier.clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onMore() },
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
        ) {
            items(row.items) { item ->
                MediaPosterCard(item = item, onClick = { onOpenDetail(item.sourceKey, item.id) })
            }
        }
    }
}
