package com.moontv.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.moontv.app.core.MemberStore
import com.moontv.app.core.PlatformLinks
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.bounceClick

/**
 * 单个平台胶囊：一个品牌色小圆点 + 平台名。
 * 已标记「我开了会员」的用实心圆点 + 主文字色，其余压暗，一眼能分清。
 */
@Composable
fun PlatformChip(
    platform: PlatformLinks.Platform,
    keyword: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val brand = Color(platform.brand)
    val on = MemberStore.isEnabled(platform.key)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(p.raised)
            .bounceClick { PlatformLinks.search(context, platform, keyword) }
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(brand.copy(alpha = if (on) 1f else 0.42f)),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            platform.name,
            style = LumenTypography.labelMedium.copy(
                fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (on) p.text else p.textDim,
            maxLines = 1,
        )
    }
}

/**
 * 一排平台胶囊。已开通的排前面；[onlyEnabled] 用于只想展示会员平台的场景。
 * 片名会先经过 [PlatformLinks.cleanTitle] 清洗，避免「《繁花》HD国语中字」搜不到。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlatformChipWrap(
    keyword: String,
    modifier: Modifier = Modifier,
    onlyEnabled: Boolean = false,
    maxCount: Int = PlatformLinks.ALL.size,
) {
    val enabled = MemberStore.enabled
    val list = remember(keyword, enabled, onlyEnabled, maxCount) {
        val ordered = PlatformLinks.ALL.sortedByDescending { it.key in enabled }
        (if (onlyEnabled) ordered.filter { it.key in enabled } else ordered).take(maxCount)
    }
    if (list.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        list.forEach { platform ->
            PlatformChip(platform = platform, keyword = keyword)
        }
    }
}
