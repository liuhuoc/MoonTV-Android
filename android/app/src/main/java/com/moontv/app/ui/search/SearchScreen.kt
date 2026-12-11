package com.moontv.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.moontv.app.core.SettingsRepository
import com.moontv.app.ui.components.MediaListCard
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.MediaItem
import com.moontv.core.SourceProbe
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

    var probes by mutableStateOf<List<SourceProbe>>(emptyList())
        private set
    var diagnosing by mutableStateOf(false)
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
            remember(kw) // 记录搜索历史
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

    /** 逐个探测源站，把真实耗时和错误原文摆出来 */
    fun diagnose() {
        if (diagnosing) return
        viewModelScope.launch {
            diagnosing = true
            probes = withContext(Dispatchers.IO) {
                try { client.probeSources() } catch (_: Exception) { emptyList() }
            }
            diagnosing = false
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
    var showDiag by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    // 输入法回车键触发搜索，并收起软键盘
    val submitSearch = {
        keyboard?.hide()
        vm.search()
        Unit
    }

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
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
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
                    ) { submitSearch() },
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
                            title = "没找到这部片",
                            subtitle = "换个关键词，或者少写几个字试试",
                        )
                        if (state.summary.isNotBlank()) {
                            Text(
                                state.summary,
                                style = LumenTypography.labelSmall,
                                color = p.textFaint,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.raised)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) { showDiag = true; vm.diagnose() }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "看看源站为什么没响应",
                                style = LumenTypography.bodyMedium,
                                color = p.accent,
                            )
                        }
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

    if (showDiag) {
        SourceDiagnosticsSheet(
            probes = vm.probes,
            loading = vm.diagnosing,
            onRetry = { vm.diagnose() },
            onClose = { showDiag = false },
        )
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

/**
 * 源站诊断：把每个源的真实耗时、条数、错误原文摆出来。
 * 搜索搜不到东西时，这张表能直接看出是「源挂了」「网络不通」还是「关键词确实没有」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceDiagnosticsSheet(
    probes: List<SourceProbe>,
    loading: Boolean,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current
    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = p.surface,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.line),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        ) {
            Text("源站诊断", style = LumenTypography.titleMedium, color = p.text)
            Spacer(Modifier.height(4.dp))
            Text(
                "聚合结果来自下面这些片源，任何一个没响应都会让结果变少",
                style = LumenTypography.labelSmall,
                color = p.textFaint,
            )
            Spacer(Modifier.height(14.dp))

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    MoonPhaseLoading("正在逐个测试...")
                }
            } else if (probes.isEmpty()) {
                Text("没能拿到诊断结果", style = LumenTypography.bodyMedium, color = p.error)
            } else {
                probes.forEach { probe ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (probe.ok) p.success else p.error),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                probe.name,
                                style = LumenTypography.bodyMedium,
                                color = p.text,
                            )
                            Text(
                                if (probe.ok) {
                                    "${probe.elapsedMs} ms · ${probe.itemCount} 条结果"
                                } else {
                                    probe.error.take(120)
                                },
                                style = LumenTypography.labelSmall,
                                color = if (probe.ok) p.textFaint else p.error.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.raised)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { onRetry() }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("重新检测", style = LumenTypography.bodyMedium, color = p.accent)
            }
        }
    }
}
