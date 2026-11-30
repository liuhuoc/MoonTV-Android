package com.moontv.app.ui.download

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.ShimmerBar
import com.moontv.core.DownloadListener
import com.moontv.core.DownloadStatus
import com.moontv.core.DownloadTaskInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadViewModel : ViewModel() {
    private val client = AppContainer.client
    val tasks = mutableStateListOf<DownloadTaskInfo>()
    var filter by mutableStateOf(0) // 0=全部 1=进行中 2=已完成
        private set

    init {
        viewModelScope.launch {
            client.setDownloadListener(object : DownloadListener {
                override fun onProgress(taskId: String, downloaded: ULong, total: ULong) {
                    viewModelScope.launch(Dispatchers.Main) {
                        val index = tasks.indexOfFirst { it.id == taskId }
                        if (index >= 0 && total > 0u) {
                            val old = tasks[index]
                            tasks[index] = old.copy(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                progress = (downloaded.toDouble() / total.toDouble()) * 100.0,
                            )
                        }
                    }
                }
                override fun onStatus(taskId: String, status: DownloadStatus) {
                    viewModelScope.launch(Dispatchers.Main) { refresh() }
                }
            })
            refresh()
        }
    }

    fun updateFilter(value: Int) { filter = value }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val list = try { client.listDownloadTasks() } catch (_: Exception) { emptyList() }
        viewModelScope.launch(Dispatchers.Main) {
            tasks.clear(); tasks.addAll(list)
        }
    }

    fun start(task: DownloadTaskInfo) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.startDownload(task.id) } catch (_: Exception) {} }
            refresh()
        }
    }

    fun cancel(task: DownloadTaskInfo) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.cancelDownload(task.id) } catch (_: Exception) {} }
            refresh()
        }
    }

    fun delete(task: DownloadTaskInfo) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { try { client.deleteDownloadTask(task.id) } catch (_: Exception) {} }
            refresh()
        }
    }
}

@Composable
fun DownloadRoute(onBack: () -> Unit = {}) {
    val vm: DownloadViewModel = viewModel()
    val p = LocalPalette.current

    Column(modifier = Modifier.fillMaxSize().background(p.bg).statusBarsPadding()) {
        // 头部
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_back),
                    contentDescription = "返回",
                    tint = p.text,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column {
                Text(
                    "下载管理",
                    style = LumenTypography.titleLarge,
                    color = p.text,
                )
                Text(
                    "离线放映队列 · 共 ${vm.tasks.size} 项",
                    style = LumenTypography.labelSmall,
                    color = p.textFaint,
                )
            }
        }

        // 筛选
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilterChip("全部", vm.filter == 0, p) { vm.updateFilter(0) }
            FilterChip("进行中", vm.filter == 1, p) { vm.updateFilter(1) }
            FilterChip("已完成", vm.filter == 2, p) { vm.updateFilter(2) }
        }

        val visible = vm.tasks.filter { t ->
            when (vm.filter) {
                1 -> t.status == DownloadStatus.DOWNLOADING || t.status == DownloadStatus.PENDING || t.status == DownloadStatus.PAUSED
                2 -> t.status == DownloadStatus.COMPLETED
                else -> true
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyProjection(
                        title = "放映队列为空",
                        subtitle = "在剧集详情里点「下载」，片集会保存在这里离线观看",
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visible, key = { it.id }) { task -> DownloadCard(task, vm, p) }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, p: com.moontv.app.ui.theme.LumenPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (active) p.accent else p.surface)
            .border(1.dp, if (active) p.accent else p.line, RoundedCornerShape(18.dp))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClick() }
            .padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        Text(label, style = LumenTypography.labelMedium, color = if (active) p.bg else p.text)
    }
}

@Composable
private fun DownloadCard(task: DownloadTaskInfo, vm: DownloadViewModel, p: com.moontv.app.ui.theme.LumenPalette) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${task.title} · ${task.episodeLabel}", style = LumenTypography.titleMedium,
                    color = p.text, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                val statusColor = when (task.status) {
                    DownloadStatus.COMPLETED -> p.success
                    DownloadStatus.FAILED -> p.error
                    DownloadStatus.DOWNLOADING -> p.accent
                    else -> p.textFaint
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(statusColor))
                    Spacer(Modifier.width(6.dp))
                    Text("${statusText(task.status)} · ${task.progress.toInt()}%", style = LumenTypography.labelSmall, color = p.textDim)
                }
            }
            // 操作按钮
            when (task.status) {
                DownloadStatus.COMPLETED -> IconButton(onClick = { vm.delete(task) }) {
                    Icon(painterResource(R.drawable.ic_lumen_delete), contentDescription = "删除", tint = p.error, modifier = Modifier.size(20.dp))
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.PENDING -> IconButton(onClick = { vm.cancel(task) }) {
                    Icon(painterResource(R.drawable.ic_lumen_pause), contentDescription = "取消", tint = p.accent, modifier = Modifier.size(20.dp))
                }
                else -> {
                    IconButton(onClick = { vm.start(task) }) {
                        Icon(painterResource(R.drawable.ic_lumen_play), contentDescription = "开始", tint = p.accent, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { vm.delete(task) }) {
                        Icon(painterResource(R.drawable.ic_lumen_delete), contentDescription = "删除", tint = p.error, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        ShimmerBar(progress = (task.progress / 100.0).toFloat())
        val errorText = task.error
        if (!errorText.isNullOrEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(errorText, style = LumenTypography.labelSmall, color = p.error, maxLines = 2)
        }
        if (task.totalBytes > 0u) {
            Spacer(Modifier.height(6.dp))
            Text("${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}", style = LumenTypography.labelSmall, color = p.textFaint)
        }
    }
}

private fun statusText(status: DownloadStatus) = when (status) {
    DownloadStatus.PENDING -> "等待中"
    DownloadStatus.DOWNLOADING -> "下载中"
    DownloadStatus.PAUSED -> "已暂停"
    DownloadStatus.COMPLETED -> "已完成"
    DownloadStatus.FAILED -> "失败"
}

private fun formatBytes(bytes: ULong): String = when {
    bytes >= 1_073_741_824u -> String.format("%.2f GB", bytes.toDouble() / 1_073_741_824.0)
    bytes >= 1_048_576u -> String.format("%.1f MB", bytes.toDouble() / 1_048_576.0)
    bytes >= 1024u -> String.format("%.0f KB", bytes.toDouble() / 1024.0)
    else -> "$bytes B"
}
