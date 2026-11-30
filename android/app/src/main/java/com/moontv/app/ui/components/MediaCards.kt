package com.moontv.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.staggerDelayMs
import com.moontv.core.MediaItem

/**
 * 横向列表卡片（海报在左，信息在右）——用于搜索结果、收藏、历史。
 */
@Composable
fun MediaListCard(
    item: MediaItem,
    index: Int = 0,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(LumenMotion.REVEAL_DURATION)) +
            slideInVertically(
                initialOffsetY = { it / 3 },
                animationSpec = tween(LumenMotion.REVEAL_DURATION, delayMillis = staggerDelayMs(index)),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.Surface)
                .drawBehind {
                    drawRect(
                        brush = Brush.linearGradient(listOf(p.Border, Color.Transparent)),
                        size = Size(1.dp.toPx(), size.height),
                    )
                }
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onClick,
                )
                .padding(12.dp),
        ) {
            PosterBox(item.poster, modifier = Modifier.width(72.dp).aspectRatio(2f / 3f))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f).height(108.dp)) {
                Text(
                    item.title,
                    style = LumenTypography.titleMedium,
                    color = p.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    listOfNotNull(item.year, item.category, item.remarks).joinToString(" · "),
                    style = LumenTypography.bodyMedium,
                    color = p.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(p.MoonGold))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        item.sourceName + if (item.alsoOn.isNotEmpty()) "  +${item.alsoOn.size}源" else "",
                        style = LumenTypography.labelSmall,
                        color = p.MoonGold,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.align(Alignment.CenterVertically)) { trailing() }
            }
        }
    }
}

/**
 * 竖版海报卡片（海报在上，标题在下）——用于首页/分类网格。
 */
@Composable
fun MediaPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    badge: String? = null,
) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(p.Surface)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            ),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            PosterBox(item.poster, modifier = Modifier.fillMaxSize(), radius = 0.dp)
            if (!badge.isNullOrEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.MoonGold),
                ) {
                    Text(
                        badge,
                        style = LumenTypography.labelSmall,
                        color = p.Night,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(
                item.title,
                style = LumenTypography.labelMedium,
                color = p.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                item.remarks ?: item.year ?: "",
                style = LumenTypography.labelSmall,
                color = p.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 海报占位框：无图时用渐变 + 标题首字 */
@Composable
fun PosterBox(
    url: String?,
    modifier: Modifier = Modifier,
    radius: Dp = 10.dp,
    placeholderText: String = "",
) {
    val p = LocalPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(Brush.linearGradient(listOf(p.SurfaceRaised, p.Night))),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (placeholderText.isNotEmpty()) {
            Text(placeholderText.take(1), style = LumenTypography.titleLarge, color = p.MoonGold.copy(alpha = 0.5f))
        }
    }
}
