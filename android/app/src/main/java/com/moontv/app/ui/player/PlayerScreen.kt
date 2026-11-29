package com.moontv.app.ui.player

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.moontv.app.core.AppContainer
import com.moontv.app.ui.theme.Lumen
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.PlaybackInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PlayerViewModel(
    private val sourceKey: String,
    private val mediaId: String,
    private val lineIndex: Int,
    private val episodeIndex: Int,
) : ViewModel() {
    private val client = AppContainer.client
    private val _playback = MutableStateFlow<PlaybackInfo?>(null)
    val playback: StateFlow<PlaybackInfo?> = _playback.asStateFlow()
    var error by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            try {
                val detail = client.getDetail(sourceKey, mediaId)
                _playback.value = client.resolvePlayback(
                    detail,
                    lineIndex.toULong(),
                    episodeIndex.toULong(),
                )
            } catch (e: Exception) {
                error = e.message ?: "解析播放地址失败"
            }
        }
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

    // ExoPlayer 在拿到播放信息后创建：把 Core 提供的 headers 注入到数据源工厂
    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    LaunchedEffect(playback) {
        playback?.let { info ->
            val headers = info.headers.associate { it.name to it.value }
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)
            val mediaSourceFactory = DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)

            val player = ExoPlayer.Builder(context)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    playWhenReady = true
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) onBack()
                        }
                    })
                }
            exoPlayer = player
            player.setMediaItem(MediaItem.Builder().setUri(info.url).build())
            player.prepare()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            exoPlayer?.let { player ->
                vm.saveProgress(player.currentPosition, player.duration)
                player.release()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            vm.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(vm.error!!, color = Lumen.Error, style = LumenTypography.bodyMedium)
                }
            }
            playback == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在对焦放映机...")
            }
            else -> AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        setBackgroundColor(android.graphics.Color.BLACK)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { view -> view.player = exoPlayer },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
