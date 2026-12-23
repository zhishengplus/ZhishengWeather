package com.zhisheng.weather.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.LocalZhishengChrome
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.theme.zhishengPanel

/** 特色功能入口卡：卫星辐射 / 洪水风险 / 预报扩展字段 / 海拔（点击进入独立页）。 */
@Composable
internal fun FeatureHubEntryCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val vista = isPhosphorVista
    val palette = LocalZhishengPalette.current
    val chrome = LocalZhishengChrome.current
    Column(
        modifier.fillMaxWidth()
            .padding(horizontal = chrome.pagePadding)
            .clip(chrome.panelShape)
            .zhishengPanel()
            .clickable(role = Role.Button, onClickLabel = "打开特色功能", onClick = onClick)
            .padding(chrome.panelPadding),
        verticalArrangement = Arrangement.spacedBy(if (vista) 14.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhosphorIcon(R.drawable.ph_sparkle, null, Modifier.size(34.dp), palette.orange)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "特色功能",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!vista) Text("OPEN-METEO EXTENSIONS", style = MaterialTheme.typography.labelSmall, color = palette.orange)
            }
        }
        Text("卫星辐射 · 洪水风险 · 气候对比 · 季节趋势 · 预报扩展字段 · 海拔",
            style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        HorizontalDivider(color = palette.cardBorder.copy(alpha = if (vista) 0.4f else 0.7f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "查看特色功能",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = palette.mint,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            PhosphorIcon(R.drawable.ph_arrow_right, null, Modifier.size(20.dp), palette.mint)
        }
    }
}
