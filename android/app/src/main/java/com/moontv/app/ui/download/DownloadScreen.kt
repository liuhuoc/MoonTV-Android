package com.moontv.app.ui.download

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.theme.EmptyProjection
import com.moontv.app.ui.theme.Lumen
import com.moontv.app.ui.theme.LumenTypography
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

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val list = client.listDownloadTasks()
        viewModelScope.launch(Dispatchers.Main) {
            tasks.clear()
            tasks.addAll(list)
        }
    }
}

@Composable
fun DownloadRoute(onBack: () -> Unit) {
    val vm: DownloadViewModel = viewModel()
    Box(modifier = Modifier.fillMaxSize().background(Lumen.Night)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 头部
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Lumen.MoonBlue.copy(alpha = 0.12f), Color.Transparent),
                        ),
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Lumen.Surface),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lumen_back),
                            contentDescription = "返回",
                            tint = Lumen.MoonGold,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "下载管理",
                            style = LumenTypography.headlineMedium,
                            color = Lumen.TextPrimary,
                        )
                        Text(
                            "离线放映队列",
                            style = LumenTypography.labelSmall,
                            color = Lumen.TextMuted,
                        )
                    }
                }
            }

            if (vm.tasks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyProjection(
                        title = "放映队列为空",
                        subtitle = "下载的剧集会保存在这里，随时离线观看",
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    items(vm.tasks, key = { it.id }) { task ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Lumen.Surface)
                                .padding(16.dp),
                        ) {
                            Text(
                                "${task.title} · ${task.episodeLabel}",
                                style = LumenTypography.titleMedium,
                                color = Lumen.TextPrimary,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val statusColor = when (task.status) {
                                    DownloadStatus.COMPLETED -> Lumen.Success
                                    DownloadStatus.FAILED -> Lumen.Error
                                    DownloadStatus.DOWNLOADING -> Lumen.MoonGold
                                    else -> Lumen.TextMuted
                                }
                                Box(
                                    Modifier.size(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(statusColor),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${statusText(task.status)} · ${task.progress.toInt()}%",
                                    style = LumenTypography.labelSmall,
                                    color = Lumen.TextSecondary,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            ShimmerBar(progress = (task.progress / 100.0).toFloat())
                        }
                    }
                }
            }
        }
    }
}

private fun statusText(status: DownloadStatus) = when (status) {
    DownloadStatus.PENDING -> "等待中"
    DownloadStatus.DOWNLOADING -> "放映中"
    DownloadStatus.PAUSED -> "已暂停"
    DownloadStatus.COMPLETED -> "已完成"
    DownloadStatus.FAILED -> "失败"
}
