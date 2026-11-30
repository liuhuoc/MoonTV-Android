package com.moontv.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.core.DoubanItem
import com.moontv.core.MediaItem

/**
 * 竖版海报卡片（海报在上，标题在下）。
 *
 * 这版刻意去掉外框与彩色描边：靠图片本身和留白建立层次，
 * 卡片底色只在图片加载前可见，视觉上更接近主流流媒体应用。
 */
@Composable
fun MediaPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 112.dp,
    badge: String? = null,
) {
    PosterTile(
        title = item.title,
        poster = item.poster,
        rate = null,
        subtitle = item.remarks ?: item.year,
        badge = badge,
        width = width,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 豆瓣榜单卡片：右上角显示评分 */
@Composable
fun DoubanPosterCard(
    item: DoubanItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 112.dp,
) {
    PosterTile(
        title = item.title,
        poster = item.poster,
        rate = item.rate,
        subtitle = item.year,
        badge = null,
        width = width,
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * 统一海报瓦片：海报 2:3 + 两行标题 + 一行副标题。
 */
@Composable
fun PosterTile(
    title: String,
    poster: String?,
    rate: String?,
    subtitle: String?,
    badge: String?,
    width: Dp?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val widthModifier = if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()
    Column(
        modifier = modifier
            .then(widthModifier)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(p.SurfaceRaised),
        ) {
            if (!poster.isNullOrBlank()) {
                AsyncImage(
                    model = poster,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        title.take(1),
                        style = LumenTypography.headlineMedium,
                        color = p.TextMuted,
                    )
                }
            }

            // 底部压暗，让角标文字在任何海报上都可读
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, p.Scrim.copy(alpha = 0.75f)),
                        ),
                    ),
            )

            if (!rate.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.Amber),
                ) {
                    Text(
                        rate,
                        style = LumenTypography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFF1A1208),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }

            if (!badge.isNullOrEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(p.Scrim),
                ) {
                    Text(
                        badge,
                        style = LumenTypography.labelSmall.copy(fontSize = 9.sp),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(7.dp))
        Text(
            title,
            style = LumenTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = p.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = LumenTypography.labelSmall,
                color = p.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 横向列表卡片（海报在左，信息在右）——用于搜索结果、收藏、历史。
 */
@Composable
fun MediaListCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.Surface)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterBox(
            item.poster,
            modifier = Modifier.width(64.dp).aspectRatio(2f / 3f),
            placeholderText = item.title,
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.title,
                style = LumenTypography.titleSmall,
                color = p.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            val meta = listOfNotNull(item.year, item.category, item.remarks).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    style = LumenTypography.labelSmall,
                    color = p.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.Success),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    item.sourceName + if (item.alsoOn.isNotEmpty()) " · 另有${item.alsoOn.size}个源" else "",
                    style = LumenTypography.labelSmall,
                    color = p.TextMuted,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** 继续观看卡片：宽幅海报 + 进度条 */
@Composable
fun ContinueCard(
    title: String,
    poster: String?,
    episodeLabel: String,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    Column(
        modifier = modifier
            .width(168.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(p.SurfaceRaised),
        ) {
            if (!poster.isNullOrBlank()) {
                AsyncImage(
                    model = poster,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, p.Scrim.copy(alpha = 0.8f)),
                        ),
                    ),
            )
            Text(
                episodeLabel,
                style = LumenTypography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
            // 观看进度
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.22f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(p.MoonGold),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = LumenTypography.bodyMedium,
            color = p.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 海报占位框：无图时用底色 + 标题首字 */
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
            .background(p.SurfaceRaised),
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
            Text(placeholderText.take(1), style = LumenTypography.titleLarge, color = p.TextMuted)
        }
    }
}
