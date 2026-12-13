@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.zhisheng.weather.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.LocalZhishengChrome
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.theme.zhishengPanel

/** 首页入口：整颗地球、卫星云图与雷达回波，第一步为实况版。 */
@Composable
internal fun GlobeEntryCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val vista = isPhosphorVista
    val palette = LocalZhishengPalette.current
    val chrome = LocalZhishengChrome.current
    Column(
        modifier.fillMaxWidth()
            .padding(horizontal = chrome.pagePadding)
            .clip(chrome.panelShape)
            .zhishengPanel()
            .clickable(role = Role.Button, onClickLabel = "打开地球云图", onClick = onClick)
            .padding(chrome.panelPadding),
        verticalArrangement = Arrangement.spacedBy(if (vista) 14.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlobeEntrySymbol(Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "地球云图",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!vista) Text("EARTH · GLOBE", style = MaterialTheme.typography.labelSmall, color = palette.cyan)
            }
        }
        Text("整颗地球 · 卫星云图与雷达", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("卫星底图", "云图", "雷达回波").forEach { label ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
            }
        }
        HorizontalDivider(color = palette.cardBorder.copy(alpha = if (vista) 0.4f else 0.7f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "打开地球云图",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = palette.cyan,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            PhosphorIcon(R.drawable.ph_arrow_right, null, Modifier.size(20.dp), palette.cyan)
        }
    }
}

/** 一颗简笔地球：外圈 + 子午线 + 赤道 + 一条倾斜的纬线。 */
@Composable
private fun GlobeEntrySymbol(modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 100f, size.height / 100f, pivot = Offset.Zero) {
            val brush = Brush.linearGradient(
                listOf(Color(0xFF75C5F8), Color(0xFF348FEA)),
                Offset(20f, 10f), Offset(80f, 90f),
            )
            drawCircle(brush, radius = 46f, center = Offset(50f, 50f), style = Stroke(3.5f))
            drawOval(brush, topLeft = Offset(30f, 4f), size = Size(40f, 92f), style = Stroke(2.5f))
            drawLine(brush, Offset(4f, 50f), Offset(96f, 50f), strokeWidth = 2.5f)
            rotate(30f, Offset(50f, 50f)) {
                drawOval(brush, topLeft = Offset(30f, 4f), size = Size(40f, 92f), style = Stroke(2f))
            }
        }
    }
}
