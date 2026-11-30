package com.moontv.app.ui.library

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.components.PosterBox
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.Favorite
import com.moontv.core.PlayRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel : ViewModel() {
    private val client = AppContainer.client

    var loading by mutableStateOf(true)
        private set
    var records by mutableStateOf<List<PlayRecord>>(emptyList())
        private set
    var favorites by mutableStateOf<List<Favorite>>(emptyList())
        private set

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            loading = true
            val recs = withContext(Dispatchers.IO) {
                try { client.listPlayRecords(200uL) } catch (_: Exception) { emptyList() }
            }
            val favs = withContext(Dispatchers.IO) {
                try { client.listFavorites() } catch (_: Exception) { emptyList() }
            }
            records = recs
            favorites = favs
            loading = false
        }
    }

    fun removeRecord(rec: PlayRecord) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try { client.deletePlayRecord(rec.mediaId, rec.sourceKey) } catch (_: Exception) {}
            }
            records = records.filterNot { it.mediaId == rec.mediaId && it.sourceKey == rec.sourceKey }
        }
    }

    fun removeFavorite(fav: Favorite) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try { client.removeFavorite(fav.mediaId, fav.sourceKey) } catch (_: Exception) {}
            }
            favorites = favorites.filterNot { it.mediaId == fav.mediaId && it.sourceKey == fav.sourceKey }
        }
    }

    fun clearRecords() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                records.forEach {
                    try { client.deletePlayRecord(it.mediaId, it.sourceKey) } catch (_: Exception) {}
                }
            }
            records = emptyList()
        }
    }
}

@Composable
fun LibraryRoute(onOpenDetail: (String, String) -> Unit) {
    val vm: LibraryViewModel = viewModel()
    val p = LocalPalette.current
    var tab by remember { mutableStateOf(0) } // 0=历史 1=收藏

    Column(modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "片库",
                style = LumenTypography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = p.text,
                modifier = Modifier.weight(1f),
            )
            if (tab == 0 && vm.records.isNotEmpty()) {
                Text(
                    "清空历史",
                    style = LumenTypography.bodyMedium,
                    color = p.textFaint,
                    modifier = Modifier.clickable { vm.clearRecords() },
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // 分段控件
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(p.surface)
                .padding(3.dp),
        ) {
            SegmentTab("观看历史", tab == 0, Modifier.weight(1f)) { tab = 0 }
            SegmentTab("我的收藏", tab == 1, Modifier.weight(1f)) { tab = 1 }
        }

        Spacer(Modifier.height(14.dp))

        when {
            vm.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MoonPhaseLoading("正在整理你的片库...")
                }
            }

            tab == 0 -> {
                if (vm.records.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyProjection(
                            title = "还没有观看记录",
                            subtitle = "随便看一集，这里就会记住你看到哪儿了",
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(vm.records, key = { it.sourceKey + it.mediaId }) { rec ->
                            HistoryRow(
                                rec = rec,
                                onClick = { onOpenDetail(rec.sourceKey, rec.mediaId) },
                                onDelete = { vm.removeRecord(rec) },
                            )
                        }
                    }
                }
            }

            else -> {
                if (vm.favorites.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyProjection(
                            title = "收藏夹是空的",
                            subtitle = "在详情页点一下收藏，想看的片子就不会丢",
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(vm.favorites, key = { it.sourceKey + it.mediaId }) { fav ->
                            Column {
                                Box {
                                    PosterBox(
                                        url = fav.poster,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                                        placeholderText = fav.title,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(p.scrim)
                                            .clickable { vm.removeFavorite(fav) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_lumen_delete),
                                            contentDescription = "取消收藏",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    fav.title,
                                    style = LumenTypography.bodyMedium,
                                    color = p.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        onOpenDetail(fav.sourceKey, fav.mediaId)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentTab(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) p.accentWash else Color.Transparent)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClick() }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = LumenTypography.bodyMedium.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) p.accent else p.textFaint,
        )
    }
}

@Composable
private fun HistoryRow(
    rec: PlayRecord,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    val ratio = if (rec.durationMs > 0uL) {
        (rec.positionMs.toFloat() / rec.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.surface)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(124.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(9.dp))
                .background(p.raised),
        ) {
            if (!rec.poster.isNullOrBlank()) {
                AsyncImage(
                    model = rec.poster,
                    contentDescription = rec.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(3.dp)
                        .background(p.accent),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                rec.title,
                style = LumenTypography.titleSmall,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                rec.episodeLabel.ifEmpty { "上次看到" },
                style = LumenTypography.bodyMedium,
                color = p.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "已看 ${(ratio * 100).toInt()}%",
                style = LumenTypography.labelSmall,
                color = p.accent,
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lumen_delete),
                contentDescription = "删除记录",
                tint = p.textFaint,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
