package com.moontv.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 加载指示器 —— 一圈「正在走片」的光弧。
 * 自绘、无第三方资源，跟随主题色；节奏固定 1.6s 一圈，避免焦虑感。
 */
@Composable
fun MoonPhaseLoading(
    label: String = "正在准备放映...",
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val transition = rememberInfiniteTransition(label = "lumenLoading")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "spin",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1600, easing = FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "breathe",
    )

    Column(modifier = modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(56.dp)) {
            Canvas(modifier = Modifier.size(56.dp)) {
                val stroke = 2.dp.toPx()
                val inset = stroke / 2
                drawArc(
                    color = p.line,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke),
                )
                rotate(spin) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(Color.Transparent, p.accent.copy(alpha = 0.15f), p.accent),
                        ),
                        startAngle = 0f,
                        sweepAngle = 300f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                drawCircle(
                    color = p.accent,
                    radius = 2.5.dp.toPx(),
                    center = Offset(size.width / 2, size.height / 2),
                    alpha = breathe,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            label,
            style = LumenTypography.labelMedium,
            color = p.textFaint,
            textAlign = TextAlign.Center,
        )
    }
}

/** 进度条 —— 下载进度、观看进度通用 */
@Composable
fun ShimmerBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 3.dp,
) {
    val p = LocalPalette.current
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "shift",
    )
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val h = size.height
        val radius = CornerRadius(h / 2)
        drawRoundRect(color = p.line, size = Size(size.width, h), cornerRadius = radius)
        val w = size.width * progress.coerceIn(0f, 1f)
        if (w > 0f) {
            val start = (shift * size.width).coerceIn(-w, size.width)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(p.accentDeep, p.accent, p.accentBright),
                    startX = start,
                    endX = start + w.coerceAtLeast(1f),
                ),
                size = Size(w, h),
                cornerRadius = radius,
            )
        }
    }
}

/** 空状态 —— 极简的「空画框 + 播放三角」，跟随主题 */
@Composable
fun EmptyProjection(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    Column(modifier = modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(modifier = Modifier.size(96.dp)) {
            val w = size.width
            val h = size.height
            val frameW = w * 0.82f
            val frameH = frameW * 0.66f
            val left = (w - frameW) / 2
            val top = (h - frameH) / 2
            drawRoundRect(
                color = p.line,
                topLeft = Offset(left, top),
                size = Size(frameW, frameH),
                cornerRadius = CornerRadius(12.dp.toPx()),
                style = Stroke(width = 1.4.dp.toPx()),
            )
            // 播放三角
            val cx = w / 2
            val cy = h / 2
            val r = 10.dp.toPx()
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx - r * 0.5f, cy - r)
                lineTo(cx + r, cy)
                lineTo(cx - r * 0.5f, cy + r)
                close()
            }
            drawPath(path, color = p.accent.copy(alpha = 0.85f))
            // 底部胶片孔
            for (i in -1..1) {
                drawCircle(
                    color = p.line,
                    radius = 2.dp.toPx(),
                    center = Offset(cx + i * 16.dp.toPx(), top + frameH * 0.9f),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = LumenTypography.titleMedium, color = p.text)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = LumenTypography.bodyMedium,
            color = p.textFaint,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(240.dp),
        )
    }
}

/**
 * 区块标题：标题 + 可选右侧操作。
 * 不再用彩色竖条（廉价感来源），改用「大标题 + 右上角文字动作」的排版关系。
 */
@Composable
fun LumenSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = LumenTypography.titleMedium, color = p.text)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = LumenTypography.labelSmall, color = p.textFaint)
            }
        }
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onAction,
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    actionLabel,
                    style = LumenTypography.labelMedium,
                    color = p.textDim,
                )
            }
        }
    }
}

/** 小标签 chip（线路、类型、状态） */
@Composable
fun LumenChip(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) p.accentWash else p.raised)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onClick,
                    )
                } else Modifier,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = LumenTypography.labelMedium.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (active) p.accent else p.textDim,
            maxLines = 1,
        )
    }
}

/**
 * 按压反馈：0.97 缩放在 90ms 内完成，松手回弹。
 * 比水波纹更安静，也更符合「精致」的调性；小米的线性马达配触感会更明显。
 */
fun Modifier.bounceClick(onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(LumenMotion.FAST, easing = FastOutSlowInEasing),
        label = "pressScale",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(indication = null, interactionSource = interaction, onClick = onClick)
}

/** 入场动画辅助：给列表项应用的错落延迟（毫秒） */
fun staggerDelayMs(index: Int): Int = (index * LumenMotion.STAGGER_MS).coerceAtMost(320)
