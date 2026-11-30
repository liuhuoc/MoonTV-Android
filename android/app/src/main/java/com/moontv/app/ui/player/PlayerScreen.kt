package com.moontv.app.ui.player

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.moontv.app.R
import com.moontv.app.core.AppContainer
import com.moontv.app.core.OrientationHelper
import com.moontv.app.core.SettingsRepository
import com.moontv.app.core.SystemBars
import com.moontv.app.core.findActivity
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.MoonPhaseLoading
import com.moontv.core.AdProbe
import com.moontv.core.MediaDetail
import com.moontv.core.PlaybackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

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

    /** 片头广告探测结果（解析 m3u8 得到；识别不到时 introMs = 0） */
    private val _probe = MutableStateFlow<AdProbe?>(null)
    val probe: StateFlow<AdProbe?> = _probe.asStateFlow()

    var error by mutableStateOf<String?>(null)
        private set
    var resumePosition = 0L
        private set
    private var backupIndex = 0
    private var probing = false

    init {
        load()
    }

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
                if (SettingsRepository.skipAd) ensureProbe()
            } catch (e: Exception) {
                error = e.message ?: "解析播放地址失败"
            }
        }
    }

    /** 需要时才探测，避免无谓的网络请求；同一集只探测一次 */
    fun ensureProbe() {
        if (probing || _probe.value != null) return
        val info = _playback.value ?: return
        probing = true
        viewModelScope.launch {
            _probe.value = try {
                client.probeAd(info.url)
            } catch (_: Exception) {
                null
            }
            probing = false
        }
    }

    /** 主地址失败时切到备用线路 */
    fun useNextBackup(): Boolean {
        val info = _playback.value ?: return false
        val idx = backupIndex
        if (idx >= info.backups.size) return false
        backupIndex = idx + 1
        _playback.value = info.copy(url = info.backups[idx])
        _probe.value = null
        probing = false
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
                        poster = _detail.value?.poster,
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
    dark: Boolean = true,
    onBack: () -> Unit,
    onSwitchEpisode: ((Int, Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()

    val vm: PlayerViewModel = viewModel(
        key = "player-$sourceKey-$mediaId-$lineIndex-$episodeIndex",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                PlayerViewModel(sourceKey, mediaId, lineIndex, episodeIndex) as T
        },
    )
    val playback by vm.playback.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val probe by vm.probe.collectAsStateWithLifecycle()

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    var isLandscape by remember {
        mutableStateOf(configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    var decoder by remember { mutableStateOf(SettingsRepository.decoderMode) }
    var speed by remember { mutableStateOf(SettingsRepository.speed) }
    // 片头片尾按「这部影片」记忆，各剧的片头长度完全不一样
    var skipIntro by remember { mutableStateOf(SettingsRepository.skipIntroFor(sourceKey, mediaId)) }
    var skipOutro by remember { mutableStateOf(SettingsRepository.skipOutroFor(sourceKey, mediaId)) }
    var skipAd by remember { mutableStateOf(SettingsRepository.skipAd) }
    val autoNext = remember { SettingsRepository.autoNext }
    val immersive = remember { SettingsRepository.immersive }
    val gesturesEnabled = remember { SettingsRepository.gestures }

    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var bufferedMs by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    // 双击快进/快退的水波纹方向：1 前进，-1 后退，0 不显示
    var seekFlash by remember { mutableStateOf(0) }
    var introApplied by remember(playback) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    // 手势浮层
    var seekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var gestureHint by remember { mutableStateOf<GestureHint?>(null) }
    var boosting by remember { mutableStateOf(false) }
    var lastTapAt by remember { mutableStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }
    var singleTapJob by remember { mutableStateOf<Job?>(null) }

    var probeIntroMs by remember { mutableStateOf(0L) }
    LaunchedEffect(probe) { probeIntroMs = probe?.introMs?.toLong() ?: 0L }

    // 首次进入自动横屏
    LaunchedEffect(Unit) {
        if (SettingsRepository.autoFullscreen) {
            OrientationHelper.landscape()
            isLandscape = true
        }
        view.keepScreenOn = true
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
                                val line = vm.detail.value?.playLines?.getOrNull(lineIndex)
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

    // 系统栏：控制层隐藏时进入真沉浸（小米的手势小横条一起消失）
    val wantImmersive = immersive && !controlsVisible && !showEpisodes && !showSettings
    LaunchedEffect(wantImmersive, dark) {
        val act = activity ?: return@LaunchedEffect
        if (wantImmersive) SystemBars.immersive(act) else SystemBars.show(act, dark)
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
                bufferedMs = player.bufferedPosition.coerceAtLeast(0)

                // 片头：手动设置的秒数优先；否则用探测到的广告结束点
                val introMs = if (skipIntro > 0) skipIntro * 1000L else if (skipAd) probeIntroMs else 0L
                val ready = player.duration > 0 && player.duration > introMs
                if (!introApplied && introMs > 0 && ready &&
                    player.currentPosition < introMs && vm.resumePosition < introMs
                ) {
                    player.seekTo(introMs)
                    introApplied = true
                    if (skipIntro == 0) {
                        notice = "已智能跳过 ${introMs / 1000} 秒片头广告"
                    }
                } else if (introMs > 0 && player.currentPosition >= introMs) {
                    introApplied = true
                }

                if (skipOutro > 0 && player.duration > 0) {
                    val remain = player.duration - player.currentPosition
                    if (remain in 1..(skipOutro * 1000L)) {
                        if (autoNext && onSwitchEpisode != null) {
                            val line = vm.detail.value?.playLines?.getOrNull(lineIndex)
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

    // 提示条自动消失
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3600)
            notice = null
        }
    }

    // 手势浮层自动消失
    LaunchedEffect(gestureHint) {
        if (gestureHint != null) {
            delay(900)
            gestureHint = null
        }
    }

    // 控制层 4 秒后自动隐藏
    LaunchedEffect(controlsVisible, showEpisodes, showSettings, dragging) {
        if (controlsVisible && !showEpisodes && !showSettings && !dragging) {
            delay(4000)
            controlsVisible = false
        }
    }

    // 双击快进/快退的水波纹自动收起
    LaunchedEffect(seekFlash) {
        if (seekFlash != 0) {
            delay(520)
            seekFlash = 0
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
            view.keepScreenOn = false
            exoPlayer?.let { player ->
                vm.saveProgress(player.currentPosition, player.duration)
                player.release()
            }
            // 恢复系统亮度，避免退出播放页后屏幕一直偏暗
            activity?.window?.let { w ->
                w.attributes = w.attributes.apply { screenBrightness = -1f }
            }
            activity?.let { SystemBars.show(it, dark) }
            OrientationHelper.auto()
        }
    }

    val p = LocalPalette.current
    val introMsForPill = when {
        skipIntro > 0 -> skipIntro * 1000L
        skipAd -> probeIntroMs
        else -> 0L
    }

    /** 单击延时 260ms 等待第二次点击，避免双击时控制层先闪一下 */
    fun handleTap(at: Offset) {
        val now = System.currentTimeMillis()
        if (now - lastTapAt < 260 && abs(at.x - lastTapPos.x) < 140f) {
            singleTapJob?.cancel()
            lastTapAt = 0
            val player = exoPlayer ?: return
            val jump = 10_000L
            if (at.x < view.width / 2f) {
                player.seekTo((player.currentPosition - jump).coerceAtLeast(0))
                seekFlash = -1
            } else {
                player.seekTo(player.currentPosition + jump)
                seekFlash = 1
            }
        } else {
            lastTapAt = now
            lastTapPos = at
            singleTapJob = scope.launch {
                delay(260)
                if (!showEpisodes && !showSettings) controlsVisible = !controlsVisible
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            vm.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(vm.error ?: "播放失败", color = p.error, style = LumenTypography.bodyMedium)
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
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    update = { v -> v.player = exoPlayer },
                    modifier = Modifier.fillMaxSize(),
                )

                // 手势层：单击切控制层 / 双击快进快退 / 左右滑进度 / 上下滑亮度音量 / 长按 3 倍速
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(gesturesEnabled) {
                            if (!gesturesEnabled) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var moved = 0f
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        val d = change.positionChange()
                                        moved += abs(d.x) + abs(d.y)
                                        if (!change.pressed) break
                                    }
                                    if (moved < viewConfiguration.touchSlop * 2) handleTap(down.position)
                                }
                                return@pointerInput
                            }

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                val startTime = System.currentTimeMillis()
                                var dx = 0f
                                var dy = 0f
                                var mode = 0 // 0 未定 1 横向 2 纵向
                                var longPressed = false
                                val startPosMs = exoPlayer?.currentPosition ?: 0L
                                val startBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
                                var seekDeltaMs = 0L

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                    if (!change.pressed) {
                                        change.consume()
                                        if (!longPressed && mode == 0 &&
                                            abs(dx) < viewConfiguration.touchSlop &&
                                            abs(dy) < viewConfiguration.touchSlop
                                        ) {
                                            handleTap(start)
                                        } else if (mode == 1) {
                                            dragging = false
                                            seekPreviewMs = null
                                            exoPlayer?.seekTo((startPosMs + seekDeltaMs).coerceAtLeast(0))
                                        }
                                        if (longPressed) {
                                            boosting = false
                                            exoPlayer?.setPlaybackSpeed(speed)
                                        }
                                        break
                                    }

                                    dx = change.position.x - start.x
                                    dy = change.position.y - start.y

                                    if (mode == 0 && (abs(dx) > viewConfiguration.touchSlop ||
                                                abs(dy) > viewConfiguration.touchSlop)
                                    ) {
                                        mode = if (abs(dx) > abs(dy)) 1 else 2
                                    }

                                    if (mode == 0 && !longPressed &&
                                        System.currentTimeMillis() - startTime > 420
                                    ) {
                                        longPressed = true
                                        boosting = true
                                        exoPlayer?.setPlaybackSpeed(3f)
                                        change.consume()
                                    }

                                    if (mode == 1) {
                                        change.consume()
                                        val dur = exoPlayer?.duration?.takeIf { it > 0 } ?: 90_000L
                                        val span = (size.width * 0.9f).coerceAtLeast(1f)
                                        seekDeltaMs = ((dx / span) * dur).toLong()
                                        dragging = true
                                        seekPreviewMs = (startPosMs + seekDeltaMs).coerceIn(0, dur)
                                    } else if (mode == 2) {
                                        change.consume()
                                        val step = -dy / (size.height * 0.8f)
                                        if (start.x < size.width / 2f) {
                                            val cur = if (startBrightness < 0f) 0.5f else startBrightness
                                            val next = (cur + step).coerceIn(0.02f, 1f)
                                            activity?.window?.let { w ->
                                                w.attributes = w.attributes.apply { screenBrightness = next }
                                            }
                                            gestureHint = GestureHint.Brightness(next)
                                        } else {
                                            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            val next = (cur + step * max).roundToInt().coerceIn(0, max)
                                            if (next != cur) {
                                                am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                            }
                                            gestureHint = GestureHint.Volume(next.toFloat() / max)
                                        }
                                    }
                                }
                            }
                        },
                )

                // 手势 HUD：快进预览 / 亮度音量 / 长按倍速
                AnimatedVisibility(
                    visible = seekPreviewMs != null || gestureHint != null || boosting,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            boosting -> HudBox {
                                Text("3x 倍速中", style = LumenTypography.titleMedium, color = Color.White)
                            }

                            seekPreviewMs != null -> HudBox {
                                Text(
                                    formatTime(seekPreviewMs ?: 0) + " / " + formatTime(durationMs),
                                    style = LumenTypography.titleMedium,
                                    color = Color.White,
                                )
                            }

                            else -> {
                                val hint = gestureHint
                                val label = when (hint) {
                                    is GestureHint.Brightness -> "亮度 ${(hint.value * 100).roundToInt()}%"
                                    is GestureHint.Volume -> "音量 ${(hint.value * 100).roundToInt()}%"
                                    else -> ""
                                }
                                HudBox {
                                    Text(label, style = LumenTypography.titleMedium, color = Color.White)
                                }
                            }
                        }
                    }
                }

                // 广告/快进提示
                AnimatedVisibility(
                    visible = notice != null,
                    enter = fadeIn(tween(160)) + slideInVertically { -it / 3 },
                    exit = fadeOut(tween(200)),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 58.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(notice.orEmpty(), style = LumenTypography.labelMedium, color = Color.White)
                    }
                }

                // 跳过片头：只在回拖到片头范围内时出现
                AnimatedVisibility(
                    visible = introMsForPill > 0 && positionMs < introMsForPill && !dragging,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 108.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.58f))
                            .clickable {
                                exoPlayer?.seekTo(introMsForPill)
                                introApplied = true
                                // 顺手记住这部剧的片头长度，下次进来直接跳
                                val sec = (introMsForPill / 1000).toInt()
                                if (sec > 0 && skipIntro == 0) {
                                    skipIntro = sec
                                    SettingsRepository.setSkipIntroFor(sourceKey, mediaId, sec)
                                    notice = "已记住本剧片头 ${sec} 秒"
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "跳过片头 ${introMsForPill / 1000}s",
                            style = LumenTypography.labelMedium,
                            color = Color.White,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.58f),
                                    0.24f to Color.Transparent,
                                    0.52f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.92f),
                                ),
                            ),
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {

                            // ── 顶部：返回 + 片名 + 当前集/线路
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(start = 6.dp, end = 16.dp, top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlayerIconButton(R.drawable.ic_lumen_back) { onBack() }
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        playback?.title.orEmpty(),
                                        style = LumenTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = listOfNotNull(
                                        playback?.episodeLabel?.takeIf { it.isNotBlank() },
                                        detail?.playLines?.getOrNull(lineIndex)?.name?.takeIf { it.isNotBlank() },
                                    ).joinToString("  ·  ")
                                    if (sub.isNotEmpty()) {
                                        Text(
                                            sub,
                                            style = LumenTypography.labelSmall,
                                            color = Color.White.copy(alpha = 0.62f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            // ── 中央：上一集 / 播放 / 下一集
                            val centerLine = detail?.playLines?.getOrNull(lineIndex)
                            val hasPrev = episodeIndex > 0
                            val hasNext = centerLine != null && episodeIndex + 1 < centerLine.episodes.size
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(
                                    26.dp,
                                    Alignment.CenterHorizontally,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasPrev && onSwitchEpisode != null) {
                                    CenterIcon(R.drawable.ic_lumen_prev) {
                                        onSwitchEpisode(lineIndex, episodeIndex - 1)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(RoundedCornerShape(33.dp))
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(33.dp))
                                        .clickable {
                                            exoPlayer?.let { player ->
                                                when {
                                                    // 播完再点就是重播，不然会卡在最后一帧
                                                    player.playbackState == Player.STATE_ENDED -> {
                                                        player.seekTo(0)
                                                        player.play()
                                                    }
                                                    player.isPlaying -> player.pause()
                                                    else -> player.play()
                                                }
                                            }
                                            controlsVisible = true
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (playing) R.drawable.ic_lumen_pause else R.drawable.ic_lumen_play,
                                        ),
                                        contentDescription = if (playing) "暂停" else "播放",
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                                if (hasNext && onSwitchEpisode != null) {
                                    CenterIcon(R.drawable.ic_lumen_next) {
                                        onSwitchEpisode(lineIndex, episodeIndex + 1)
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            // ── 底部：进度 + 时间 + 快捷操作
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(start = 8.dp, end = 8.dp),
                            ) {
                                LumenSeekBar(
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                    bufferedMs = bufferedMs,
                                    accent = p.accent,
                                    onSeekCommit = { target ->
                                        exoPlayer?.seekTo(target)
                                        positionMs = target
                                    },
                                    onDragStateChange = { isDragging ->
                                        dragging = isDragging
                                        if (isDragging) controlsVisible = true
                                    },
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 2.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formatClock(positionMs),
                                        style = LumenTypography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Color.White,
                                    )
                                    Text(
                                        " / " + formatClock(durationMs),
                                        style = LumenTypography.labelMedium.copy(fontSize = 12.sp),
                                        color = Color.White.copy(alpha = 0.55f),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (detail != null && onSwitchEpisode != null) {
                                        PlayerChip("选集") {
                                            showEpisodes = true
                                            controlsVisible = true
                                        }
                                    }
                                    PlayerChip(if (speed == 1.0f) "倍速" else "${trimSpeed(speed)}x") {
                                        val next = nextSpeed(speed)
                                        speed = next
                                        exoPlayer?.setPlaybackSpeed(next)
                                        SettingsRepository.speed = next
                                    }
                                    PlayerChip("设置") {
                                        showSettings = true
                                        controlsVisible = true
                                    }
                                    Spacer(Modifier.width(2.dp))
                                    PlayerIconButton(
                                        if (isLandscape) R.drawable.ic_lumen_fullscreen_exit
                                        else R.drawable.ic_lumen_fullscreen,
                                    ) {
                                        if (isLandscape) {
                                            OrientationHelper.portrait()
                                            isLandscape = false
                                        } else {
                                            OrientationHelper.landscape()
                                            isLandscape = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 双击快进/快退的瞬时反馈（比顶部提示条更直觉）
                AnimatedVisibility(
                    visible = seekFlash != 0,
                    enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.86f, animationSpec = tween(140)),
                    exit = fadeOut(tween(240)),
                    modifier = Modifier
                        .align(if (seekFlash > 0) Alignment.CenterEnd else Alignment.CenterStart)
                        .padding(horizontal = 48.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(RoundedCornerShape(31.dp))
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "10 秒",
                            style = LumenTypography.labelMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                        )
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
                            if (it > 0) {
                                exoPlayer?.seekTo(it * 1000L)
                                introApplied = true
                            }
                        },
                        onUseCurrentAsIntro = {
                            val sec = ((exoPlayer?.currentPosition ?: 0L) / 1000L).toInt().coerceIn(0, 600)
                            skipIntro = sec
                            SettingsRepository.setSkipIntroFor(sourceKey, mediaId, sec)
                            introApplied = true
                            Toast.makeText(context, "已记住片头 $sec 秒", Toast.LENGTH_SHORT).show()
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
                            if (it) vm.ensureProbe()
                        },
                        probe = probe,
                        probeIntroMs = probeIntroMs,
                        onClose = { showSettings = false },
                    )
                }
            }
        }
    }
}

private sealed class GestureHint {
    data class Brightness(val value: Float) : GestureHint()
    data class Volume(val value: Float) : GestureHint()
}

@Composable
private fun HudBox(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.58f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun CenterIcon(icon: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun PlayerIconButton(icon: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun PlayerChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = LumenTypography.labelMedium.copy(fontSize = 11.5.sp),
            color = Color.White.copy(alpha = 0.95f),
        )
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose() },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(p.surface)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.line),
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选集", style = LumenTypography.titleMedium, color = p.text, modifier = Modifier.weight(1f))
                Text("共 ${episodes.size} 集", style = LumenTypography.labelSmall, color = p.textFaint)
            }

            if (detail.playLines.size > 1) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    detail.playLines.forEachIndexed { idx, l ->
                        val active = idx == line
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) p.accent else p.raised)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) { line = idx }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                l.name,
                                style = LumenTypography.labelMedium,
                                color = if (active) p.onAccent else p.textDim,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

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
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) p.accent else p.raised)
                            .clickable { onSelect(line, idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            episodes[idx].label,
                            style = LumenTypography.bodyMedium.copy(fontSize = 12.sp),
                            color = if (active) p.accent else p.text,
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

/** 播放设置面板：解码 / 倍速 / 片头片尾 / 智能跳过广告，全部中文 */
@Composable
private fun PlayerSettingsSheet(
    decoder: Int,
    onDecoder: (Int) -> Unit,
    speed: Float,
    onSpeed: (Float) -> Unit,
    skipIntro: Int,
    onSkipIntro: (Int) -> Unit,
    onUseCurrentAsIntro: () -> Unit,
    skipOutro: Int,
    onSkipOutro: (Int) -> Unit,
    skipAd: Boolean,
    onSkipAd: (Boolean) -> Unit,
    probe: AdProbe?,
    probeIntroMs: Long,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose() },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(p.surface)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                .navigationBarsPadding()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(p.line),
            )
            Spacer(Modifier.height(12.dp))
            Text("播放设置", style = LumenTypography.titleMedium, color = p.text)
            Text(
                "片头片尾按这部影片单独记忆",
                style = LumenTypography.labelSmall,
                color = p.textFaint,
            )

            Spacer(Modifier.height(16.dp))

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

            Spacer(Modifier.height(16.dp))
            SheetLabel("播放倍速")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                    SheetChip(trimSpeed(s) + "x", speed == s, Modifier.weight(1f)) { onSpeed(s) }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SheetLabel("跳过片头（秒）", Modifier.weight(1f))
                Text(
                    "用当前进度",
                    style = LumenTypography.labelMedium,
                    color = p.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onUseCurrentAsIntro() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 60, 90).forEach { s ->
                    SheetChip(if (s == 0) "不跳" else "$s", skipIntro == s, Modifier.weight(1f)) {
                        onSkipIntro(s)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SheetLabel("跳过片尾（秒）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 60, 90).forEach { s ->
                    SheetChip(if (s == 0) "不跳" else "$s", skipOutro == s, Modifier.weight(1f)) {
                        onSkipOutro(s)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("智能跳过广告", style = LumenTypography.bodyLarge, color = p.text)
                    Text(
                        when {
                            !skipAd -> "开启后解析 m3u8 分片，识别到贴片广告才跳"
                            probe == null -> "正在分析本集播放列表…"
                            probeIntroMs > 0 -> probe.note + "（约 ${probeIntroMs / 1000} 秒）"
                            probe.method == "error" -> probe.note
                            else -> "本集未识别到片头广告，不会乱跳"
                        },
                        style = LumenTypography.labelSmall,
                        color = p.textFaint,
                        lineHeight = 15.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                SheetChip(if (skipAd) "已开启" else "已关闭", skipAd, Modifier.width(80.dp)) {
                    onSkipAd(!skipAd)
                }
            }

            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.raised)
                    .clickable { onClose() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("完成", style = LumenTypography.bodyLarge, color = p.text)
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Text(
        text,
        style = LumenTypography.labelMedium,
        color = p.textFaint,
        modifier = modifier.padding(bottom = 8.dp),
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
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) p.accent else p.raised)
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
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) p.onAccent else p.textDim,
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
    val idx = list.indexOfFirst { abs(it - current) < 0.01f }
    return list[(idx + 1).mod(list.size)]
}
