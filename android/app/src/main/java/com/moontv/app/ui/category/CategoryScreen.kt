package com.moontv.app.ui.category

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.MediaPosterCard
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.Category
import com.moontv.core.MediaItem
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

class CategoryViewModel(initialCategory: String) : ViewModel() {
    private val client = AppContainer.client
    var categories by mutableStateOf<List<Category>>(emptyList())
        private set
    var selected by mutableStateOf(initialCategory)
        private set
    var loading by mutableStateOf(false)
        private set
    var page by mutableStateOf(1)
        private set
    var hasMore by mutableStateOf(true)
        private set
    val items = mutableStateListOf<MediaItem>()

    init {
        viewModelScope.launch {
            categories = withContext(Dispatchers.IO) {
                try { client.categories() } catch (_: Exception) { emptyList() }
            }
            load(reset = true)
        }
    }

    fun select(category: String) {
        if (selected == category) return
        selected = category
        load(reset = true)
    }

    fun loadMore() {
        if (!loading && hasMore) load(reset = false)
    }

    private fun load(reset: Boolean) {
        viewModelScope.launch {
            if (loading) return@launch
            loading = true
            val target = if (reset) 1 else page + 1
            val result = withContext(Dispatchers.IO) {
                try { client.discover(selected, target.toULong()).items } catch (_: Exception) { emptyList() }
            }
            if (reset) {
                items.clear()
                page = 1
            } else {
                page = target
            }
            // 简单按 id 去重追加
            val existing = items.map { "${it.sourceKey}_${it.id}" }.toSet()
            result.forEach { item ->
                if ("${item.sourceKey}_${item.id}" !in existing) items.add(item)
            }
            hasMore = result.size >= 20
            loading = false
        }
    }
}

@Composable
fun CategoryRoute(
    initialCategory: String = "",
    onOpenDetail: (String, String) -> Unit,
) {
    val vm: CategoryViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CategoryViewModel(initialCategory) as T
        },
    )
    val p = LocalPalette.current

    Column(modifier = Modifier.fillMaxSize().background(p.Night)) {
        // 分类 chips
        if (vm.categories.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(vm.categories.size) { idx ->
                    val cat = vm.categories[idx]
                    val active = cat.name == vm.selected
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (active) p.MoonGold else p.Surface)
                            .border(1.dp, if (active) p.MoonGold else p.Border, RoundedCornerShape(20.dp))
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ) { vm.select(cat.name) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            cat.name,
                            style = LumenTypography.labelMedium,
                            color = if (active) p.Night else p.TextPrimary,
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(52.dp))
        }

        Text(
            "${vm.selected.ifEmpty { "全部" }} · 第 ${vm.page} 页",
            style = LumenTypography.labelSmall,
            color = p.TextMuted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                vm.loading && vm.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MoonPhaseLoading("正在整理片单...")
                }
                vm.items.isEmpty() && !vm.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyProjection(title = "这一页还没有片子", subtitle = "换个分类看看，或下拉重试")
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(vm.items) { index, item ->
                            MediaPosterCard(item = item, onClick = { onOpenDetail(item.sourceKey, item.id) })
                            LaunchedEffect(index) {
                                if (index == vm.items.size - 3) vm.loadMore()
                            }
                        }
                    }
                    if (vm.loading) {
                        Box(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                            MoonPhaseLoading("加载更多...")
                        }
                    }
                }
            }
        }
    }
}
