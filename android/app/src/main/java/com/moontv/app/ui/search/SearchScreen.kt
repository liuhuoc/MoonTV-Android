package com.moontv.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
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
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.core.MemberStore
import com.moontv.app.core.SettingsRepository
import com.moontv.app.ui.components.MediaListCard
import com.moontv.app.ui.components.PlatformChipWrap
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val summary: String = "",
    val searched: Boolean = false,
)

class SearchViewModel(initialQuery: String) : ViewModel() {
    private val client = AppContainer.client

    var keyword by mutableStateOf(initialQuery)
        private set
    val results = mutableStateListOf<MediaItem>()
    var history by mutableStateOf(loadHistory())
        private set

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        if (initialQuery.isNotBlank()) search()
    }

    fun updateKeyword(value: String) {
        keyword = value
    }

    fun useKeyword(value: String) {
        keyword = value
        search()
    }

    fun search() {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = SearchUiState(isLoading = true, searched = true)
            val outcome = withContext(Dispatchers.IO) {
                try {
                    client.search(kw)
                } catch (e: Exception) {
                    null
                }
            }
            if (outcome == null) {
                _uiState.value = SearchUiState(error = "搜索失败，请检查网络", searched = true)
                return@launch
            }
            results.clear()
            results.addAll(outcome.items)
            val ok = outcome.sources.count { it.success }
            _uiState.value = SearchUiState(
                summary = if (outcome.items.isEmpty()) {
                    "没有找到「$kw」"
                } else {
                    "${outcome.items.size} 部作品 · $ok/${outcome.sources.size} 源在线 · ${outcome.elapsedMs}ms"
                },
            )
        }
    }

    fun clearHistory() {
        SettingsRepository.putString(KEY_HISTORY, "")
        history = emptyList()
    }

    private fun remember(word: String) {
        val next = (listOf(word) + history.filter { it != word }).take(12)
        SettingsRepository.putString(KEY_HISTORY, next.joinToString(SEP))
        // 在 IO 线程里更新 Compose 状态不安全，这里只更新不可变副本，主线程会重组
        history = next
    }

    companion object {
        private const val KEY_HISTORY = "search_history"
        private const val SEP = "\u0001"

        private fun loadHistory(): List<String> {
            val raw = SettingsRepository.getString(KEY_HISTORY, "")
            if (raw.isEmpty()) return emptyList()
            return raw.split(SEP).filter { it.isNotBlank() }
        }
    }
}

@Composable
fun SearchRoute(
    initialQuery: String = "",
    onOpenDetail: (String, String) -> Unit,
) {
    val vm: SearchViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                SearchViewModel(initialQuery) as T
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val p = LocalPalette.current

    Column(modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding().imePadding()) {
        Text(
            "搜索",
            style = LumenTypography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
            color = p.text,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
        )
        Text(
            "全网聚合 · 多源同时检索",
            style = LumenTypography.bodyMedium,
            color = p.textFaint,
            modifier = Modifier.padding(start = 16.dp, top = 2.dp),
        )

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = vm.keyword,
                onValueChange = { vm.updateKeyword(it) },
                placeholder = { Text("输入片名", color = p.textFaint, style = LumenTypography.bodyLarge) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                textStyle = LumenTypography.bodyLarge.copy(fontSize = 15.sp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = p.surface,
                    unfocusedContainerColor = p.surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = p.text,
                    unfocusedTextColor = p.text,
                    cursorColor = p.accent,
                ),
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_lumen_search),
                        contentDescription = null,
                        tint = p.textFaint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.weight(1f).height(50.dp),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.raised)
                    .clickable(
                        enabled = !state.isLoading,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { vm.search() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_search),
                    contentDescription = "搜索",
                    tint = if (state.isLoading) p.textFaint else p.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MoonPhaseLoading("正在搜索所有源...")
                }
            }

            state.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error ?: "", color = p.error, style = LumenTypography.bodyMedium)
                }
            }

            state.searched -> {
                if (vm.results.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.weight(1f))
                        EmptyProjection(
                            title = "聚合源里没有这部片",
                            subtitle = "也许你开通的会员平台正好有，直接过去搜",
                        )
                        Spacer(Modifier.height(8.dp))
                        PlatformChipWrap(
                            keyword = vm.keyword,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            onlyEnabled = MemberStore.enabled.isNotEmpty(),
                        )
                        Spacer(Modifier.weight(1f))
                        Spacer(Modifier.height(60.dp))
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Text(
                            state.summary,
                            style = LumenTypography.labelSmall,
                            color = p.textFaint,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(
                                vm.results,
                                key = { _, item -> item.sourceKey + "_" + item.id },
                            ) { index, item ->
                                MediaListCard(
                                    item = item,
                                    index = index,
                                    onClick = { onOpenDetail(item.sourceKey, item.id) },
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                SearchIdle(vm.history, onPick = { vm.useKeyword(it) }, onClear = { vm.clearHistory() })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchIdle(
    history: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    val p = LocalPalette.current
    if (history.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyProjection(
                title = "想看什么，搜一下",
                subtitle = "支持电影、剧集、综艺、动漫，多个片源同时找",
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "最近搜索",
                style = LumenTypography.titleMedium,
                color = p.text,
                modifier = Modifier.weight(1f),
            )
            Text(
                "清空",
                style = LumenTypography.bodyMedium,
                color = p.textFaint,
                modifier = Modifier.clickable { onClear() },
            )
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { word ->
                Box(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(p.surface)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { onPick(word) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        word,
                        style = LumenTypography.bodyMedium,
                        color = p.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
