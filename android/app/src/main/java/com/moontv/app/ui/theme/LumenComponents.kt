package com.moontv.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 月相加载动画 —— 自绘，无 Lottie / 无第三方资源。
 * 外圈轨道旋转 + 内月盈亏呼吸。
 */
@Composable
fun MoonPhaseLoading(
    label: String = "正在搜索月光...",
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "moonPhase")
    val orbit by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "orbit",
    )
    val phase by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "phase",
    )
    val glow by transition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow",
    )

    Column(modifier = modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(76.dp)) {
            Canvas(modifier = Modifier.size(76.dp)) {
                val c = Offset(size.width / 2, size.height / 2)
                // 轨道环（缺一段）
                rotate(orbit) {
                    drawArc(
                        color = Lumen.MoonGold.copy(alpha = 0.45f),
                        startAngle = 0f,
                        sweepAngle = 280f,
                        useCenter = false,
                        topLeft = Offset(c.x - 34.dp.toPx(), c.y - 34.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(68.dp.toPx(), 68.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                    )
                    // 轨道上的小星
                    val angle = Math.toRadians(0.0)
                    drawCircle(
                        color = Lumen.MoonGoldBright,
                        radius = 2.5.dp.toPx(),
                        center = Offset(c.x + 34.dp.toPx() * cos(angle).toFloat(), c.y + 34.dp.toPx() * sin(angle).toFloat()),
                    )
                }
                // 月体
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Lumen.MoonGoldBright, Lumen.MoonGold, Lumen.GoldDeep),
                        center = Offset(c.x - 5.dp.toPx(), c.y - 5.dp.toPx()),
                    ),
                    radius = 20.dp.toPx(),
                    center = c,
                    alpha = glow,
                )
                // 月面阴影（模拟盈亏）：从右向左的遮蔽圆
                drawCircle(
                    color = Lumen.Night,
                    radius = 20.dp.toPx() * (1.25f - phase),
                    center = Offset(c.x + 10.dp.toPx() * phase, c.y - 2.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            label,
            style = LumenTypography.labelMedium,
            color = Lumen.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** 流光进度条 —— 金银蓝渐变流动 */
@Composable
fun ShimmerBar(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "shift",
    )
    Canvas(modifier = modifier.fillMaxWidth().height(3.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Lumen.MoonGold.copy(alpha = 0.25f),
                    Lumen.MoonGold,
                    Lumen.Amber,
                    Lumen.MoonBlue,
                    Lumen.MoonGold.copy(alpha = 0.25f),
                ),
            ),
            size = androidx.compose.ui.geometry.Size(w * progress.coerceIn(0f, 1f), h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2),
        )
    }
}

/** 空状态插画 —— 自绘「空放映厅」矢量图 */
@Composable
fun EmptyProjection(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(modifier = Modifier.size(140.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            // 银幕
            drawRoundRect(
                color = Lumen.Surface,
                topLeft = Offset(c.x - 52.dp.toPx(), c.y - 40.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(104.dp.toPx(), 70.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
            )
            drawRoundRect(
                color = Lumen.Border,
                topLeft = Offset(c.x - 52.dp.toPx(), c.y - 40.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(104.dp.toPx(), 70.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
            )
            // 银幕中的月牙
            drawCircle(
                color = Lumen.MoonGold.copy(alpha = 0.85f),
                radius = 18.dp.toPx(),
                center = Offset(c.x, c.y - 5.dp.toPx()),
            )
            drawCircle(
                color = Lumen.Surface,
                radius = 14.dp.toPx(),
                center = Offset(c.x + 8.dp.toPx(), c.y - 10.dp.toPx()),
            )
            // 座椅剪影
            for (i in -1..1) {
                drawRoundRect(
                    color = Lumen.SurfaceRaised,
                    topLeft = Offset(c.x + i * 26.dp.toPx() - 8.dp.toPx(), c.y + 42.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(16.dp.toPx(), 20.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                )
            }
            // 放映光束
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(Lumen.MoonGold.copy(alpha = 0.35f), Color.Transparent),
                ),
                start = Offset(c.x, c.y + 60.dp.toPx()),
                end = Offset(c.x, c.y - 15.dp.toPx()),
                strokeWidth = 20.dp.toPx(),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = LumenTypography.titleMedium, color = Lumen.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = LumenTypography.bodyMedium,
            color = Lumen.TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(220.dp),
        )
    }
}

/** 入场动画辅助：给列表项应用的错落延迟（毫秒） */
fun staggerDelayMs(index: Int): Int = (index * LumenMotion.STAGGER_MS).coerceAtMost(400)
