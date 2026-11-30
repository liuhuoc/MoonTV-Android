package com.moontv.app.ui.member

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moontv.app.R
import com.moontv.app.core.MemberStore
import com.moontv.app.core.PlatformLinks
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.bounceClick

/**
 * 我的会员：把已开通的平台标记出来，详情页就会把它们排在前面。
 * 点击任意一行直接打开官方 App —— 会员权益、画质、弹幕、投屏全按官方来。
 */
@Composable
fun MemberRoute(onBack: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val enabled = MemberStore.enabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .bounceClick(onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lumen_back),
                    contentDescription = "返回",
                    tint = p.text,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "我的会员",
                style = LumenTypography.headlineMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                color = p.text,
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.surface)
                        .padding(16.dp),
                ) {
                    Text(
                        "开了会员，就别再浪费",
                        style = LumenTypography.titleMedium,
                        color = p.text,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "把已开通的平台标记一下。看到想看的片，一键跳到官方 App 播放——" +
                            "会员价、4K、杜比、弹幕、投屏都不打折。",
                        style = LumenTypography.bodyMedium.copy(lineHeight = 21.sp),
                        color = p.textDim,
                    )
                }
            }

            item {
                Text(
                    "平台",
                    style = LumenTypography.labelMedium,
                    color = p.textFaint,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }

            items(PlatformLinks.ALL, key = { it.key }) { platform ->
                PlatformRow(
                    platform = platform,
                    checked = platform.key in enabled,
                    onCheckedChange = { on -> MemberStore.toggle(platform.key, on) },
                    onOpen = { PlatformLinks.openApp(context, platform) },
                )
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    "为什么不直接在 App 里登录会员看？\n" +
                        "会员正片带 DRM 加密，播放器必须拿到平台签发的解密许可才能出画面。" +
                        "第三方去拿这个许可，本质就是破解版权保护：违反平台协议、账号可能被封，" +
                        "分发还会构成侵权。所以这里只做「找到在哪看」，播放交给官方 App。",
                    style = LumenTypography.labelSmall.copy(lineHeight = 18.sp),
                    color = p.textFaint,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun PlatformRow(
    platform: PlatformLinks.Platform,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val p = LocalPalette.current
    val brand = Color(platform.brand)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.surface)
            .bounceClick(onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(brand.copy(alpha = if (checked) 0.20f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                platform.short.take(1),
                style = LumenTypography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = brand,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                platform.name,
                style = LumenTypography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = p.text,
            )
            Text(
                if (checked) "已标记会员 · 点此打开 App" else "点此打开 App",
                style = LumenTypography.labelSmall,
                color = if (checked) p.accent else p.textFaint,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                checkedBorderColor = p.accent,
                uncheckedThumbColor = p.textFaint,
                uncheckedTrackColor = p.raised,
                uncheckedBorderColor = p.line,
            ),
        )
    }
}
