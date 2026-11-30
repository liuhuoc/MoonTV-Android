package com.moontv.app.ui.category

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CategoryViewModel(initialCategory: String) : ViewModel() {
    private val client = AppContainer.client

    var categories by mutableStateOf<List<Category>>(emptyList())
        private set
    var selected by mutableStateOf(initialCategory)
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(true)
        private set
    var page by mutableStateOf(1)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val items = mutableStateListOf<MediaItem>()

    init {
        bootstrap()
    }

    private fun bootstrap() {
        viewModelScope.launch {
            loading = true
            val cats = withContext(Dispatchers.IO) {
                try { client.categories() } catch (_: Exception) { emptyList() }
            }
            categories = cats
            if (selected.isBlank()) {
                selected = cats.firstOrNull()?.name.orEmpty()
            }
            load(reset = true)
        }
    }

    fun select(name: String) {
        if (name == selected) return
        selected = name
        load(reset = true)
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        load(reset = false)
    }

    fun retry() {
        if (categories.isEmpty()) bootstrap() else load(reset = true)
    }

    private fun load(reset: Boolean) {
        viewModelScope.launch {
            if (reset) loading = true else loadingMore = true
            error = null
            val target = if (reset) 1 else page + 1

            val result = withContext(Dispatchers.IO) {
                try {
                    client.discover(selected, target.toULong()).items
                } catch (e: Exception) {
                    emptyList()
                }
            }

            if (reset) {
                items.clear()
                page = 1
            } else {
                page = target
            }

            val seen = items.map { it.sourceKey + "_" + it.id }.toHashSet()
            var added = 0
            result.forEach { item ->
                val key = item.sourceKey + "_" + item.id
                if (seen.add(key)) {
                    items.add(item)
                    added++
                }
            }
            hasMore = result.size >= 20
            if (result.isEmpty() && reset) {
                error = "这个分类暂时没有内容"
            }
            loading = false
            loadingMore = false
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

    Column(modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "分类",
                style = LumenTypography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = p.text,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "按类型挑片",
                style = LumenTypography.bodyMedium,
                color = p.textFaint,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Spacer(Modifier.height(12.dp))

        if (vm.categories.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(vm.categories, key = { it.id + it.name }) { cat ->
                    val active = cat.name == vm.selected
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) p.accentWash else p.surface)
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ) { vm.select(cat.name) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            cat.name,
                            style = LumenTypography.bodyMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 13.sp,
                            ),
                            color = if (active) p.accent else p.textDim,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                vm.loading && vm.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MoonPhaseLoading("正在翻找片库...")
                    }
                }

                vm.items.isEmpty() && !vm.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyProjection(
                                title = "这一栏是空的",
                                subtitle = vm.error ?: "换个分类试试",
                            )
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
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = vm.items,
                            key = { _, item -> item.sourceKey + "_" + item.id },
                        ) { index, item ->
                            MediaPosterCard(
                                item = item,
                                width = null,
                                onClick = { onOpenDetail(item.sourceKey, item.id) },
                            )
                            if (index >= vm.items.size - 5) {
                                LaunchedEffect(vm.items.size) { vm.loadMore() }
                            }
                        }
                    }

                    if (vm.loadingMore) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 18.dp),
                        ) {
                            MoonPhaseLoading("加载更多...")
                        }
                    }
                }
            }
        }
    }
}
