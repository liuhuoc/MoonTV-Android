package com.moontv.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moontv.app.ui.theme.LumenTypography
import kotlin.math.roundToInt

/**
 * 自绘进度条。
 *
 * 为什么不用 Material Slider：它的可触摸区域受内部 track padding 与最小触摸高度限制，
 * 拇指在两端时拖动会「粘住」，快速滑动时还容易和播放器的滑动手势打架。
 * 这里改成：
 *   · 整条 54dp 高度都能按，按下即定位（不用先瞄准拇指）
 *   · 左右各留 8dp 只是为了让拇指完整可见，映射时按可用宽度归一化，两端没有死区
 *   · 拖动时才放大拇指、拉粗轨道、浮出时间气泡
 *   · 拖动过程中回调 onDragStateChange，外层据此暂停「控制层自动隐藏」
 */
@Composable
fun LumenSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    accent: Color,
    onSeekCommit: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onDragStateChange: (Boolean) -> Unit = {},
    enabled: Boolean = durationMs > 0,
) {
    var dragging by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(0f) }

    val total = durationMs.coerceAtLeast(1L)
    val progress = (positionMs.toFloat() / total).coerceIn(0f, 1f)
    val buffered = (bufferedMs.toFloat() / total).coerceIn(0f, 1f)
    val shown = if (dragging) fraction else progress

    val density = LocalDensity.current
    val bubbleWidthPx = with(density) { 74.dp.toPx() }
    val edgePx = with(density) { 8.dp.toPx() }

    Box(
        modifier = modifier.fillMaxWidth().height(54.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { widthPx = it.width.toFloat() }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val usable = (size.width - edgePx * 2).coerceAtLeast(1f)
                        fun fracOf(x: Float) = ((x - edgePx) / usable).coerceIn(0f, 1f)

                        dragging = true
                        onDragStateChange(true)
                        var last = fracOf(down.position.x)
                        fraction = last
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            last = fracOf(change.position.x)
                            fraction = last
                            change.consume()
                        }

                        dragging = false
                        onDragStateChange(false)
                        onSeekCommit((last * durationMs).toLong())
                    }
                },
        ) {
            val radius = 8.dp.toPx()
            val usable = (size.width - radius * 2).coerceAtLeast(1f)
            // 轨道压在底部，上面留给时间气泡
            val cy = size.height - 15.dp.toPx()
            val trackH = if (dragging) 5.dp.toPx() else 3.dp.toPx()
            fun xOf(f: Float) = radius + f * usable

            // 底轨
            drawLine(
                color = Color.White.copy(alpha = 0.24f),
                start = Offset(radius, cy),
                end = Offset(size.width - radius, cy),
                strokeWidth = trackH,
                cap = StrokeCap.Round,
            )
            // 缓冲进度
            if (buffered > 0.002f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.42f),
                    start = Offset(radius, cy),
                    end = Offset(xOf(buffered), cy),
                    strokeWidth = trackH,
                    cap = StrokeCap.Round,
                )
            }
            // 已播放
            if (shown > 0.0005f) {
                drawLine(
                    color = accent,
                    start = Offset(radius, cy),
                    end = Offset(xOf(shown), cy),
                    strokeWidth = trackH,
                    cap = StrokeCap.Round,
                )
            }
            // 拇指：拖动时多一圈柔光，按住更有实感
            val cx = xOf(shown)
            if (dragging) {
                drawCircle(accent.copy(alpha = 0.22f), radius = 16.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White.copy(alpha = 0.9f), radius = 4.5.dp.toPx(), center = Offset(cx, cy))
            } else {
                drawCircle(Color.White, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
            }
        }

        // 拖动时的时间气泡
        if (dragging) {
            val usable = (widthPx - edgePx * 2).coerceAtLeast(1f)
            val cx = edgePx + fraction * usable
            val x = (cx - bubbleWidthPx / 2).coerceIn(0f, (widthPx - bubbleWidthPx).coerceAtLeast(0f))
            Box(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .width(74.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    formatClock((fraction * durationMs).toLong()),
                    style = LumenTypography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}

internal fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
