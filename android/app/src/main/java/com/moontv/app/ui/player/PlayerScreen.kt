package com.moontv.app.ui.player

import android.content.res.Configuration
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.core.OrientationHelper
import com.moontv.app.core.SettingsRepository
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
    var resumePosition = 0L
        private set
    private var backupIndex = 0

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                resumePosition = withContext(Dispatchers.IO) {
                    try {
                        client.getPlayRecord(mediaId, sourceKey)?.positionMs?.toLong() ?: 0L
                    } catch (_: Exception) {
                        0L
                    }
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
    val configuration = LocalConfiguration.current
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
    var controlsVisible by remember { mutableStateOf(true) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    var isLandscape by remember { mutableStateOf(configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) }

    var decoder by remember { mutableStateOf(SettingsRepository.decoderMode) }
    var speed by remember { mutableStateOf(SettingsRepository.speed) }
    // 片头片尾按「这部影片」记忆，各剧的片头长度完全不一样
    var skipIntro by remember { mutableStateOf(SettingsRepository.skipIntroFor(sourceKey, mediaId)) }
    var skipOutro by remember { mutableStateOf(SettingsRepository.skipOutroFor(sourceKey, mediaId)) }
    var skipAd by remember { mutableStateOf(SettingsRepository.skipAd) }
    val autoNext = remember { SettingsRepository.autoNext }

    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var introApplied by remember(playback) { mutableStateOf(false) }

    // 首次进入自动横屏
    LaunchedEffect(Unit) {
        if (SettingsRepository.autoFullscreen) {
            OrientationHelper.landscape()
            isLandscape = true
        }
    }

    // 构建播放器：不使用 PlayerView 自带控制器，所有控件自绘
    LaunchedEffect(playback) {
        val info = playback ?: return@LaunchedEffect
        exoPlayer?.release()
        introApplied = false

        val headers = info.headers.associate { it.name to it.value }
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)

        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(
                when (decoder) {
                    SettingsRepository.DECODER_SOFT -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                    SettingsRepository.DECODER_HARD_ONLY -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                    else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                },
            )
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                playWhenReady = true
                setPlaybackSpeed(speed)
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        if (!vm.useNextBackup()) {
                            Toast.makeText(context, "播放失败：${error.errorCodeName}", Toast.LENGTH_LONG).show()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        playing = isPlaying
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) {
                            durationMs = duration.coerceAtLeast(0)
                        }
                        if (state == Player.STATE_ENDED) {
                            if (autoNext && onSwitchEpisode != null) {
                                val d = vm.detail.value
                                val line = d?.playLines?.getOrNull(lineIndex)
                                val next = episodeIndex + 1
                                if (line != null && next < line.episodes.size) {
                                    onSwitchEpisode(lineIndex, next)
                                    return
                                }
                            }
                            onBack()
                        }
                    }
                })
            }

        exoPlayer = player
        player.setMediaItem(Media3Item.Builder().setUri(info.url).build())
        player.prepare()
        if (vm.resumePosition > 5000L) {
            player.seekTo(vm.resumePosition)
            Toast.makeText(context, "已从上次进度继续播放", Toast.LENGTH_SHORT).show()
        }
    }

    // 进度轮询 + 片头片尾 / 广告跳过
    LaunchedEffect(exoPlayer) {
        while (isActive) {
            val player = exoPlayer
            if (player != null) {
                if (!dragging) {
                    positionMs = player.currentPosition.coerceAtLeast(0)
                }
                if (player.duration > 0) durationMs = player.duration

                val introSeconds = if (skipAd && skipIntro == 0) 45 else skipIntro
                val introMs = introSeconds * 1000L
                if (!introApplied && introMs > 0 && player.currentPosition < introMs && player.duration > introMs) {
                    player.seekTo(introMs)
                    introApplied = true
                } else if (player.currentPosition >= introMs) {
                    introApplied = true
                }

                if (skipOutro > 0 && player.duration > 0) {
                    val remain = player.duration - player.currentPosition
                    if (remain in 1..(skipOutro * 1000L)) {
                        if (autoNext && onSwitchEpisode != null) {
                            val d = vm.detail.value
                            val line = d?.playLines?.getOrNull(lineIndex)
                            val next = episodeIndex + 1
                            if (line != null && next < line.episodes.size) {
                                onSwitchEpisode(lineIndex, next)
                                return@LaunchedEffect
                            }
                        }
                        onBack()
                        return@LaunchedEffect
                    }
                }
            }
            delay(500)
        }
    }

    // 控制层 4 秒后自动隐藏
    LaunchedEffect(controlsVisible) {
        if (controlsVisible && !showEpisodes && !showSettings) {
            delay(4000)
            controlsVisible = false
        }
    }

    // 定时保存进度
    LaunchedEffect(exoPlayer) {
        while (isActive) {
            delay(10_000)
            exoPlayer?.let { vm.saveProgress(it.currentPosition, it.duration) }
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

    val p = LocalPalette.current

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.error ?: "播放失败", color = p.Error, style = LumenTypography.bodyMedium)
            }

            playback == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MoonPhaseLoading("正在对焦放映机...")
            }

            else -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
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

                // 点击画面切换控制层
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) {
                            if (!showEpisodes && !showSettings) controlsVisible = !controlsVisible
                        },
                )

                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.62f),
                                    0.28f to Color.Transparent,
                                    0.66f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.82f),
                                ),
                            ),
                    ) {
                        Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                            // 顶部：返回 + 标题
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lumen_back),
                                    contentDescription = "返回",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { onBack() }
                                        .padding(9.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        playback?.title.orEmpty(),
                                        style = LumenTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val label = playback?.episodeLabel.orEmpty()
                                    if (label.isNotEmpty()) {
                                        Text(label, style = LumenTypography.labelSmall, color = Color.White.copy(alpha = 0.72f))
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            // 中央播放/暂停
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (playing) R.drawable.ic_lumen_pause else R.drawable.ic_lumen_play,
                                    ),
                                    contentDescription = if (playing) "暂停" else "播放",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(32.dp))
                                        .background(Color.Black.copy(alpha = 0.35f))
                                        .clickable {
                                            exoPlayer?.let {
                                                if (it.isPlaying) it.pause() else it.play()
                                            }
                                        }
                                        .padding(18.dp),
                                )
                            }

                            Spacer(Modifier.weight(1f))

                            // 底部控制条
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        formatTime(if (dragging) (dragFraction * durationMs).toLong() else positionMs),
                                        style = LumenTypography.labelSmall.copy(fontSize = 11.sp),
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                    Slider(
                                        value = if (dragging) dragFraction else {
                                            if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                                        },
                                        onValueChange = {
                                            dragging = true
                                            dragFraction = it
                                        },
                                        onValueChangeFinished = {
                                            val target = (dragFraction * durationMs).toLong()
                                            exoPlayer?.seekTo(target)
                                            positionMs = target
                                            dragging = false
                                        },
                                        colors = SliderDefaults.colors(
                                            thumbColor = p.MoonGold,
                                            activeTrackColor = p.MoonGold,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                                        ),
                                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                    )
                                    Text(
                                        formatTime(durationMs),
                                        style = LumenTypography.labelSmall.copy(fontSize = 11.sp),
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PlayerTextButton(
                                        text = if (speed == 1.0f) "倍速" else "${trimSpeed(speed)}x",
                                        onClick = {
                                            val next = nextSpeed(speed)
                                            speed = next
                                            exoPlayer?.setPlaybackSpeed(next)
                                            SettingsRepository.speed = next
                                        },
                                    )
                                    if (detail != null && onSwitchEpisode != null) {
                                        PlayerTextButton("选集") {
                                            showEpisodes = true
                                            controlsVisible = true
                                        }
                                    }
                                    PlayerTextButton("播放设置") {
                                        showSettings = true
                                        controlsVisible = true
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Icon(
                                        painter = painterResource(
                                            if (isLandscape) R.drawable.ic_lumen_fullscreen_exit
                                            else R.drawable.ic_lumen_fullscreen,
                                        ),
                                        contentDescription = "横竖屏切换",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(19.dp))
                                            .clickable {
                                                if (isLandscape) {
                                                    OrientationHelper.portrait()
                                                    isLandscape = false
                                                } else {
                                                    OrientationHelper.landscape()
                                                    isLandscape = true
                                                }
                                            }
                                            .padding(9.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (showEpisodes && detail != null && onSwitchEpisode != null) {
                    EpisodeSheet(
                        detail = detail!!,
                        currentLine = lineIndex,
                        currentEpisode = episodeIndex,
                        onSelect = { l, e ->
                            showEpisodes = false
                            onSwitchEpisode(l, e)
                        },
                        onClose = { showEpisodes = false },
                    )
                }

                if (showSettings) {
                    PlayerSettingsSheet(
                        decoder = decoder,
                        onDecoder = {
                            decoder = it
                            SettingsRepository.decoderMode = it
                            Toast.makeText(context, "解码方式已保存，下一集生效", Toast.LENGTH_SHORT).show()
                        },
                        speed = speed,
                        onSpeed = {
                            speed = it
                            exoPlayer?.setPlaybackSpeed(it)
                            SettingsRepository.speed = it
                        },
                        skipIntro = skipIntro,
                        onSkipIntro = {
                            skipIntro = it
                            SettingsRepository.setSkipIntroFor(sourceKey, mediaId, it)
                            if (it > 0) exoPlayer?.seekTo(it * 1000L)
                        },
                        skipOutro = skipOutro,
                        onSkipOutro = {
                            skipOutro = it
                            SettingsRepository.setSkipOutroFor(sourceKey, mediaId, it)
                        },
                        skipAd = skipAd,
                        onSkipAd = {
                            skipAd = it
                            SettingsRepository.skipAd = it
                        },
                        onClose = { showSettings = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerTextButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.13f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text, style = LumenTypography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = Color.White)
    }
}

/** 选集面板：底部弹出，含线路切换 */
@Composable
private fun EpisodeSheet(
    detail: MediaDetail,
    currentLine: Int,
    currentEpisode: Int,
    onSelect: (Int, Int) -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current
    var line by remember { mutableStateOf(currentLine) }
    val episodes = detail.playLines.getOrNull(line)?.episodes ?: emptyList()

    Box(modifier = Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose() }) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(p.Surface)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选集", style = LumenTypography.titleMedium, color = p.TextPrimary, modifier = Modifier.weight(1f))
                Text(
                    "共 ${episodes.size} 集",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )
            }

            if (detail.playLines.size > 1) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    detail.playLines.forEachIndexed { idx, l ->
                        val active = idx == line
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) p.MoonGold else p.SurfaceRaised)
                                .clickable { line = idx }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                l.name,
                                style = LumenTypography.labelSmall,
                                color = if (active) p.Night else p.TextSecondary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(episodes.size) { idx ->
                    val active = idx == currentEpisode && line == currentLine
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) p.MoonGold else p.SurfaceRaised)
                            .clickable { onSelect(line, idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            episodes[idx].label,
                            style = LumenTypography.bodyMedium.copy(fontSize = 12.sp),
                            color = if (active) p.Night else p.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 播放设置面板：解码 / 倍速 / 片头片尾 / 跳广告，全部中文 */
@Composable
private fun PlayerSettingsSheet(
    decoder: Int,
    onDecoder: (Int) -> Unit,
    speed: Float,
    onSpeed: (Float) -> Unit,
    skipIntro: Int,
    onSkipIntro: (Int) -> Unit,
    skipOutro: Int,
    onSkipOutro: (Int) -> Unit,
    skipAd: Boolean,
    onSkipAd: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current

    Box(modifier = Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose() }) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(p.Surface)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                .padding(16.dp),
        ) {
            Text("播放设置", style = LumenTypography.titleMedium, color = p.TextPrimary)
            Text(
                "片头片尾按这部影片单独记忆",
                style = LumenTypography.labelSmall,
                color = p.TextMuted,
            )

            Spacer(Modifier.height(14.dp))

            SheetLabel("解码方式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetChip("硬解优先", decoder == SettingsRepository.DECODER_HARD, Modifier.weight(1f)) {
                    onDecoder(SettingsRepository.DECODER_HARD)
                }
                SheetChip("软解优先", decoder == SettingsRepository.DECODER_SOFT, Modifier.weight(1f)) {
                    onDecoder(SettingsRepository.DECODER_SOFT)
                }
                SheetChip("仅硬解", decoder == SettingsRepository.DECODER_HARD_ONLY, Modifier.weight(1f)) {
                    onDecoder(SettingsRepository.DECODER_HARD_ONLY)
                }
            }

            Spacer(Modifier.height(14.dp))
            SheetLabel("播放倍速")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                    SheetChip(if (s == 1.0f) "1x" else "${trimSpeed(s)}x", speed == s, Modifier.weight(1f)) {
                        onSpeed(s)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SheetLabel("跳过片头（秒）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 60, 90).forEach { s ->
                    SheetChip(if (s == 0) "不跳过" else "$s", skipIntro == s, Modifier.weight(1f)) {
                        onSkipIntro(s)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SheetLabel("跳过片尾（秒）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 60, 90).forEach { s ->
                    SheetChip(if (s == 0) "不跳过" else "$s", skipOutro == s, Modifier.weight(1f)) {
                        onSkipOutro(s)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("智能跳过广告", style = LumenTypography.bodyLarge, color = p.TextPrimary)
                    Text("片头有广告时自动越过约 45 秒", style = LumenTypography.labelSmall, color = p.TextMuted)
                }
                SheetChip(if (skipAd) "已开启" else "已关闭", skipAd, Modifier.width(76.dp)) {
                    onSkipAd(!skipAd)
                }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.SurfaceRaised)
                    .clickable { onClose() }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("完成", style = LumenTypography.bodyLarge, color = p.TextPrimary)
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    val p = LocalPalette.current
    Text(
        text,
        style = LumenTypography.labelSmall.copy(letterSpacing = 0.5.sp),
        color = p.TextMuted,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun SheetChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) p.MoonGold else p.SurfaceRaised)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = LumenTypography.bodyMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) p.Night else p.TextSecondary,
        )
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format("%d:%02d:%02d", h, m, s)
    } else {
        String.format("%02d:%02d", m, s)
    }
}

private fun trimSpeed(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()

private fun nextSpeed(current: Float): Float {
    val list = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val idx = list.indexOfFirst { kotlin.math.abs(it - current) < 0.01f }
    return list[(idx + 1).mod(list.size)]
}
