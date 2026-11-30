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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.core.Favorite
import com.moontv.core.PlayRecord
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LibraryViewModel : ViewModel() {
    private val client = AppContainer.client
    val favorites = mutableStateListOf<Favorite>()
    val history = mutableStateListOf<PlayRecord>()
    var tab by mutableStateOf(0)
        private set

    init { refresh() }

    fun updateTab(value: Int) { tab = value }

    fun refresh() {
        viewModelScope.launch {
            val (favs, recs) = withContext(Dispatchers.IO) {
                val f = try { client.listFavorites() } catch (_: Exception) { emptyList() }
                val r = try { client.listPlayRecords(200u) } catch (_: Exception) { emptyList() }
                f to r
            }
            favorites.clear(); favorites.addAll(favs)
            history.clear(); history.addAll(recs)
        }
    }

    fun removeFavorite(f: Favorite) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.removeFavorite(f.mediaId, f.sourceKey) } catch (_: Exception) {} }
            favorites.remove(f)
        }
    }

    fun removeHistory(r: PlayRecord) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.deletePlayRecord(r.mediaId, r.sourceKey) } catch (_: Exception) {} }
            history.remove(r)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                history.toList().forEach { try { client.deletePlayRecord(it.mediaId, it.sourceKey) } catch (_: Exception) {} }
            }
            history.clear()
        }
    }
}

@Composable
fun LibraryRoute(
    onOpenDetail: (String, String) -> Unit,
) {
    val vm: LibraryViewModel = viewModel()
    val p = LocalPalette.current

    Column(modifier = Modifier.fillMaxSize().background(p.Night)) {
        // 标题 + Tab
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("我的片库", style = LumenTypography.headlineMedium, color = p.TextPrimary)
            Spacer(Modifier.weight(1f))
            if (vm.tab == 1 && vm.history.isNotEmpty()) {
                Text(
                    "清空",
                    style = LumenTypography.labelMedium,
                    color = p.MoonGold,
                    modifier = Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { vm.clearHistory() },
                )
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            LibraryTab("收藏 ${vm.favorites.size}", vm.tab == 0, p) { vm.updateTab(0) }
            LibraryTab("观看历史 ${vm.history.size}", vm.tab == 1, p) { vm.updateTab(1) }
        }
        Spacer(Modifier.height(12.dp))

        val isEmpty = if (vm.tab == 0) vm.favorites.isEmpty() else vm.history.isEmpty()
        if (isEmpty) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyProjection(
                    title = if (vm.tab == 0) "还没有收藏" else "还没有观看记录",
                    subtitle = if (vm.tab == 0) "在详情页点收藏，喜欢的片子留在这里" else "看过的剧集会记录在这里，方便续播",
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (vm.tab == 0) {
                    itemsIndexed(vm.favorites, key = { _, f -> "f_${f.sourceKey}_${f.mediaId}" }) { _, f ->
                        FavoriteCard(f, onClick = { onOpenDetail(f.sourceKey, f.mediaId) }, onDelete = { vm.removeFavorite(f) })
                    }
                } else {
                    itemsIndexed(vm.history, key = { _, r -> "h_${r.sourceKey}_${r.mediaId}" }) { _, r ->
                        HistoryCard(r, onClick = { onOpenDetail(r.sourceKey, r.mediaId) }, onDelete = { vm.removeHistory(r) })
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

@Composable
private fun LibraryTab(label: String, active: Boolean, p: com.moontv.app.ui.theme.LumenPalette, onClick: () -> Unit) {
    Column(
        modifier = Modifier.clickable(
            indication = null,
            interactionSource = remember { MutableInteractionSource() },
            onClick = onClick,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            style = LumenTypography.titleMedium,
            color = if (active) p.MoonGold else p.TextMuted,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(if (active) p.MoonGold else Color.Transparent),
        )
    }
}

@Composable
private fun FavoriteCard(f: Favorite, onClick: () -> Unit, onDelete: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.Surface)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
            .padding(12.dp),
    ) {
        Poster(f.poster)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).height(100.dp)) {
            Text(f.title, style = LumenTypography.titleMedium, color = p.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text("收藏于 ${formatTime(f.createdAt)}", style = LumenTypography.labelSmall, color = p.TextMuted)
            Spacer(Modifier.weight(1f))
            Text(f.sourceKey, style = LumenTypography.labelSmall, color = p.MoonGold)
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(painterResource(R.drawable.ic_lumen_delete), contentDescription = "删除收藏", tint = p.Error, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HistoryCard(r: PlayRecord, onClick: () -> Unit, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val progress = if (r.durationMs > 0u) (r.positionMs.toDouble() / r.durationMs.toDouble()).coerceIn(0.0, 1.0).toFloat() else 0f
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.Surface)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
            .padding(12.dp),
    ) {
        Box {
            Poster(r.poster)
            if (progress > 0.01f) {
                Box(
                    Modifier.align(Alignment.BottomStart).height(3.dp)
                        .fillMaxWidth().background(p.MoonGold.copy(alpha = 0.35f)),
                )
                Box(
                    Modifier.align(Alignment.BottomStart).height(3.dp)
                        .fillMaxWidth(progress).background(p.MoonGold),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).height(100.dp)) {
            Text(r.title, style = LumenTypography.titleMedium, color = p.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text("看到 ${r.episodeLabel}", style = LumenTypography.labelMedium, color = p.TextSecondary)
            Text(formatTime(r.updatedAt), style = LumenTypography.labelSmall, color = p.TextMuted)
            Spacer(Modifier.weight(1f))
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(painterResource(R.drawable.ic_lumen_delete), contentDescription = "删除记录", tint = p.Error, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Poster(url: String?) {
    val p = LocalPalette.current
    Box(
        Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))
            .background(Brush.linearGradient(listOf(p.SurfaceRaised, p.Night))),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("影", style = LumenTypography.titleLarge, color = p.MoonGold.copy(alpha = 0.5f))
        }
    }
}

private fun formatTime(seconds: Long): String {
    val s = if (seconds > 1_000_000_000L) seconds else seconds * 1000
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(s))
}
