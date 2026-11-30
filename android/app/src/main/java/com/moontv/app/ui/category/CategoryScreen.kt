package com.moontv.app.ui.category

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.DoubanPosterCard
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.DoubanItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 分类页的一个「栏目」：电影 / 剧集 / 综艺 / 动漫 */
data class CategoryTab(val key: String, val label: String, val chips: List<CategoryChip>)

/** 栏目下的二级筛选：一个豆瓣榜单或近期热门类型 */
data class CategoryChip(val label: String, val source: String)

/**
 * 分类页的数据源全部来自豆瓣榜单，好处是：
 *  · 有海报、有评分、有年份，排在一起好看且信息完整
 *  · 每个榜单都能无限翻页（豆瓣给了 total）
 *  · 跟首页推荐同源，风格一致
 * 点开某部片后回到聚合搜索去找能播的源 —— 和原版一致的路径。
 */
internal val CATEGORY_TABS = listOf(
    CategoryTab(
        key = "movie", label = "电影",
        chips = listOf(
            CategoryChip("热门", "col:movie_hot_gaia"),
            CategoryChip("正在上映", "col:movie_showing"),
            CategoryChip("即将上映", "col:movie_soon"),
            CategoryChip("TOP 250", "col:movie_top250"),
        ),
    ),
    CategoryTab(
        key = "tv", label = "剧集",
        chips = listOf(
            CategoryChip("热门", "col:tv_hot"),
            CategoryChip("华语口碑", "col:tv_chinese_best_weekly"),
            CategoryChip("国产", "hot:tv_domestic"),
            CategoryChip("欧美", "hot:tv_american"),
            CategoryChip("日剧", "hot:tv_japanese"),
            CategoryChip("韩剧", "hot:tv_korean"),
            CategoryChip("纪录片", "hot:tv_documentary"),
        ),
    ),
    CategoryTab(
        key = "show", label = "综艺",
        chips = listOf(
            CategoryChip("热门", "col:tv_variety_show"),
            CategoryChip("国内", "hot:show_domestic"),
            CategoryChip("国外", "hot:show_foreign"),
        ),
    ),
    CategoryTab(
        key = "animation", label = "动漫",
        chips = listOf(
            CategoryChip("热门", "col:tv_animation"),
        ),
    ),
)

class CategoryViewModel(initialTab: String) : ViewModel() {
    private val client = AppContainer.client

    var tabIndex by mutableStateOf(
        CATEGORY_TABS.indexOfFirst { it.key == initialTab || it.label == initialTab }.coerceAtLeast(0),
    )
        private set
    var chipIndex by mutableStateOf(0)
        private set

    val items = mutableStateListOf<DoubanItem>()
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var total by mutableStateOf(0)
        private set

    /** 切回来时先给缓存，避免每次都空白一下 */
    private val cache = mutableStateMapOf<String, List<DoubanItem>>()
    private var currentSource: String = CATEGORY_TABS[0].chips[0].source

    init {
        reload()
    }

    val tab: CategoryTab get() = CATEGORY_TABS[tabIndex]
    val chip: CategoryChip get() = tab.chips[chipIndex.coerceAtMost(tab.chips.size - 1)]

    fun selectTab(index: Int) {
        if (index == tabIndex) return
        tabIndex = index
        chipIndex = 0
        reload()
    }

    fun selectChip(index: Int) {
        if (index == chipIndex) return
        chipIndex = index
        reload()
    }

    fun retry() = reload()

    private fun reload() {
        val source = chip.source
        currentSource = source
        val cached = cache[source]
        if (cached != null) {
            items.clear()
            items.addAll(cached)
            hasMore = cached.isNotEmpty()
            error = null
            // 缓存只用于首屏，后台静默补一页最新的仍然走网络（豆瓣侧已做 30 分钟缓存）
            if (cached.isEmpty()) fetch(reset = true) 
            return
        }
        items.clear()
        hasMore = true
        error = null
        fetch(reset = true)
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore || items.isEmpty()) return
        fetch(reset = false)
    }

    private fun fetch(reset: Boolean) {
        val source = currentSource
        viewModelScope.launch {
            if (reset) loading = true else loadingMore = true
            error = null

            val page = withContext(Dispatchers.IO) {
                try {
                    client.doubanExplore(source, items.size.toUInt())
                } catch (e: Exception) {
                    null
                }
            }

            if (currentSource != source) return@launch // 期间又切了栏目，丢弃旧结果

            if (page == null) {
                if (items.isEmpty()) error = "豆瓣这会儿没响应，稍后再试"
                loading = false
                loadingMore = false
                return@launch
            }

            if (reset) items.clear()
            val seen = items.map { it.id }.toHashSet()
            page.items.forEach { if (seen.add(it.id)) items.add(it) }
            hasMore = page.hasMore
            total = page.total.toInt()
            if (items.isEmpty() && reset) error = "这个榜单暂时没有内容"
            cache[source] = items.toList()

            loading = false
            loadingMore = false
        }
    }
}

@Composable
fun CategoryRoute(
    initialCategory: String = "",
    onOpenSearch: (String) -> Unit,
) {
    val vm: CategoryViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CategoryViewModel(initialCategory) as T
        },
    )
    val p = LocalPalette.current

    Column(modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                "分类",
                style = LumenTypography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = p.text,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (vm.total > 0) "共 ${vm.total} 部" else "按榜单挑片",
                style = LumenTypography.labelSmall,
                color = p.textFaint,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        // 一级栏目：文字 + 下划线，比一排圆角块更安静
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CATEGORY_TABS.forEachIndexed { index, t ->
                val active = index == vm.tabIndex
                val color by animateColorAsState(
                    targetValue = if (active) p.text else p.textFaint,
                    animationSpec = tween(LumenMotion.FAST),
                    label = "tabColor",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { vm.selectTab(index) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        t.label,
                        style = LumenTypography.bodyLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = color,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(if (active) 18.dp else 0.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(p.accent),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // 二级筛选
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(vm.tab.chips) { c ->
                val active = c.label == vm.chip.label
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) p.accentWash else p.surface)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { vm.selectChip(vm.tab.chips.indexOf(c)) }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        c.label,
                        style = LumenTypography.labelMedium.copy(
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (active) p.accent else p.textDim,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                vm.loading && vm.items.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { MoonPhaseLoading("正在调取榜单...") }

                vm.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyProjection(title = "这一栏是空的", subtitle = vm.error ?: "换个榜单试试")
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.raised)
                                .clickable { vm.retry() }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) {
                            Text("重试", style = LumenTypography.bodyMedium, color = p.accent)
                        }
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(items = vm.items, key = { _, item -> item.id }) { index, item ->
                        DoubanPosterCard(
                            item = item,
                            width = null,
                            onClick = { onOpenSearch(item.title) },
                        )
                        if (index >= vm.items.size - 6) {
                            LaunchedEffect(vm.items.size, vm.chip.source) { vm.loadMore() }
                        }
                    }

                    if (vm.loadingMore || !vm.hasMore) {
                        item(span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (vm.loadingMore) {
                                    MoonPhaseLoading("加载更多...")
                                } else {
                                    Text(
                                        "已经到底了",
                                        style = LumenTypography.labelSmall,
                                        color = p.textFaint,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
