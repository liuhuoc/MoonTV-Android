package com.moontv.app.ui.player

import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.moontv.app.core.AppContainer
import com.moontv.app.core.OrientationHelper
import com.moontv.app.core.SettingsRepository
import com.moontv.app.ui.theme.Lumen
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.MediaDetail
import com.moontv.core.PlaybackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerViewModel(
    private val sourceKey: String,
    private val mediaId: String,
    private var lineIndex: Int,
    private var episodeIndex: Int,
) : ViewModel() {
    private val client = AppContainer.client
    private val _playback = MutableStateFlow<PlaybackInfo?>(null)
    val playback: StateFlow<PlaybackInfo?> = _playback.asStateFlow()
    private val _detail = MutableStateFlow<MediaDetail?>(null)
    val detail: StateFlow<MediaDetail?> = _detail.asStateFlow()
    var error by mutableStateOf<String?>(null)
        private set

    var backupIndex = 0
        private set
    var resumePosition = 0L
        private set

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                // 先读续播进度（IO），再解析播放地址
                resumePosition = withContext(Dispatchers.IO) {
                    try { client.getPlayRecord(mediaId, sourceKey)?.positionMs?.toLong() ?: 0L } catch (_: Exception) { 0L }
                }
                val d = client.getDetail(sourceKey, mediaId)
                _detail.value = d
                backupIndex = 0
                val info = client.resolvePlayback(d, lineIndex.toULong(), episodeIndex.toULong())
                _playback.value = info
            } catch (e: Exception) {
                error = e.message ?: "解析播放地址失败"
            }
        }
    }

    /** 主地址失败时切到备用线路 */
    fun useNextBackup(): Boolean {
        val info = _playback.value ?: return false
        val idx = backupIndex
        if (idx >= info.backups.size) return false
        backupIndex = idx + 1
        _playback.value = info.copy(url = info.backups[idx])
        return true
    }

    fun saveProgress(positionMs: Long, durationMs: Long) {
        val info = _playback.value ?: return
        viewModelScope.launch {
            try {
                client.savePlayRecord(
                    com.moontv.core.PlayRecord(
                        mediaId = mediaId,
                        sourceKey = sourceKey,
                        title = info.title,
                        poster = null,
                        episodeLabel = info.episodeLabel,
                        positionMs = positionMs.coerceAtLeast(0).toULong(),
                        durationMs = durationMs.coerceAtLeast(0).toULong(),
                        updatedAt = System.currentTimeMillis() / 1000,
                    ),
                )
            } catch (_: Exception) {
            }
        }
    }

}

@Composable
fun PlayerRoute(
    sourceKey: String,
    mediaId: String,
    lineIndex: Int,
    episodeIndex: Int,
    onBack: () -> Unit,
    onSwitchEpisode: ((Int, Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val vm: PlayerViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PlayerViewModel(sourceKey, mediaId, lineIndex, episodeIndex) as T
        },
    )
    val playback by vm.playback.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var isLandscape by remember { mutableStateOf(false) }

    // 读取设置
    val skipIntroSec = remember { SettingsRepository.skipIntroSec }
    val skipOutroSec = remember { SettingsRepository.skipOutroSec }
    val skipAd = remember { SettingsRepository.skipAd }
    val decoderMode = remember { SettingsRepository.decoderMode }
    val defaultSpeed = remember { SettingsRepository.speed }
    val autoFullscreen = remember { SettingsRepository.autoFullscreen }

    // 首次进入自动横屏
    LaunchedEffect(Unit) {
        if (autoFullscreen) {
            OrientationHelper.landscape()
            isLandscape = true
        }
    }

    // 构建播放器
    LaunchedEffect(playback) {
        playback?.let { info ->
            exoPlayer?.release()
            val headers = info.headers.associate { it.name to it.value }
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)

            val renderersFactory = DefaultRenderersFactory(context).apply {
                setExtensionRendererMode(
                    when (decoderMode) {
                        SettingsRepository.DECODER_SOFT -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                        SettingsRepository.DECODER_HARD_ONLY -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                        else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    }
                )
            }
            val mediaSourceFactory = DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)

            val player = ExoPlayer.Builder(context, renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    playWhenReady = true
                    setPlaybackSpeed(defaultSpeed)
                    addListener(object : Player.Listener {
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            // 主线路失败，自动尝试备用
                            val switched = vm.useNextBackup()
                            if (!switched) {
                                Toast.makeText(context, "播放失败：${error.message}", Toast.LENGTH_SHORT).show()
                            }
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) onBack()
                        }
                    })
                }
            exoPlayer = player
            player.setMediaItem(MediaItem.Builder().setUri(info.url).build())
            player.prepare()
            if (vm.resumePosition > 5000L) {
                player.seekTo(vm.resumePosition)
                Toast.makeText(context, "已从上次进度继续播放", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 片头片尾自动跳过 + 广告跳过监听
    LaunchedEffect(exoPlayer) {
        while (isActive) {
            val player = exoPlayer
            if (player != null && player.isPlaying && player.duration > 0) {
                val pos = player.currentPosition
                val duration = player.duration
                // 跳过片头 / 片头广告
                val introTarget = if (skipAd && skipIntroSec == 0) 30L else skipIntroSec * 1000L
                if (introTarget > 0 && pos < introTarget) {
                    player.seekTo(introTarget)
                }
                // 跳过片尾
                if (skipOutroSec > 0 && duration - pos <= skipOutroSec * 1000L && duration - pos > 0) {
                    onBack()
                }
            }
            delay(1000)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            exoPlayer?.let { player ->
                vm.saveProgress(player.currentPosition, player.duration)
                player.release()
            }
            OrientationHelper.auto()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.error!!, color = Lumen.Error, style = LumenTypography.bodyMedium)
            }
            playback == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在对焦放映机...")
            }
            else -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = true
                            setBackgroundColor(android.graphics.Color.BLACK)
                            controllerShowTimeoutMs = 3000
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            // 横竖屏切换按钮
                            setFullscreenButtonClickListener { }
                        }
                    },
                    update = { view -> view.player = exoPlayer },
                    modifier = Modifier.fillMaxSize(),
                )

                // 右上角横竖屏切换 + 选集入口
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                ) {
                    Row {
                        Button(onClick = {
                            if (isLandscape) { OrientationHelper.portrait(); isLandscape = false }
                            else { OrientationHelper.landscape(); isLandscape = true }
                        }) {
                            Text(if (isLandscape) "竖屏" else "横屏")
                        }
                    }
                }

                // 选集浮层
                if (detail != null && onSwitchEpisode != null) {
                    EpisodePanel(
                        detail = detail!!,
                        currentLine = lineIndex,
                        currentEpisode = episodeIndex,
                        onSelect = { l, e -> onSwitchEpisode(l, e) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodePanel(
    detail: MediaDetail,
    currentLine: Int,
    currentEpisode: Int,
    onSelect: (Int, Int) -> Unit,
) {
    val p = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize()) {
        FloatingActionButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            containerColor = p.MoonGold,
            contentColor = p.Night,
        ) {
            Text("选集")
        }
        if (expanded) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
                    .background(p.Surface.copy(alpha = 0.95f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                LazyEpisodeGrid(detail, currentLine, currentEpisode, onSelect)
            }
        }
    }
}

@Composable
private fun LazyEpisodeGrid(
    detail: MediaDetail,
    currentLine: Int,
    currentEpisode: Int,
    onSelect: (Int, Int) -> Unit,
) {
    val p = LocalPalette.current
    val line = detail.playLines.getOrNull(currentLine)
    val episodes = line?.episodes ?: emptyList()
    LazyColumn(
        modifier = Modifier.height(200.dp).width(240.dp),
    ) {
        item {
            Text("${line?.name ?: "线路"} · ${episodes.size}集", style = LumenTypography.labelMedium, color = p.MoonGold)
        }
        items(episodes.size) { idx ->
            val active = idx == currentEpisode
            Text(
                episodes[idx].label,
                style = LumenTypography.labelMedium,
                color = if (active) p.MoonGold else p.TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { onSelect(currentLine, idx) }
                    .padding(vertical = 6.dp),
            )
        }
    }
}
