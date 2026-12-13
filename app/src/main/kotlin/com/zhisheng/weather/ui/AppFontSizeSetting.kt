package com.zhisheng.weather.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.ui.theme.*

private val fontStops = listOf(85, 100, 115, 130).map { "$it%" to it.toString() }

@Composable
internal fun AppFontSizeSetting(percent: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = if (isPhosphorVista) 18.dp else 16.dp, vertical = 12.dp)) {
        Text("应用字号", color = ZhishengText, style = MaterialTheme.typography.titleSmall,
            fontSize = 15.sp, fontWeight = FontWeight.Medium)
        val currentScale = percent.coerceIn(85, 130)
        val hint = if (fontStops.any { it.second == currentScale.toString() }) "相对系统字号" else "相对系统字号 · $currentScale%"
        Text(hint, Modifier.padding(top = 4.dp), color = ZhishengTextSecondary,
            style = MaterialTheme.typography.labelSmall, fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val oneRow = maxWidth >= (52f * 4 * LocalDensity.current.fontScale.coerceAtLeast(1f) + 20).dp
            VistaSettingsChoices(fontStops, currentScale.toString(), { onSelect(it.toInt()) },
                singleRow = oneRow, maxColumns = if (oneRow) 4 else 2) { value, selected ->
                val ink = if (selected) ZhishengMint else ZhishengTextSecondary
                // The specimen is relative to the system scale, including while the app is already enlarged.
                val specimen = 20f * value.toInt() / currentScale
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.height((34f * LocalDensity.current.fontScale / (currentScale / 100f)).dp),
                        contentAlignment = Alignment.Center) {
                        Text("字", Modifier.clearAndSetSemantics { }, fontSize = specimen.sp, lineHeight = (specimen * 1.18f).sp,
                            fontWeight = FontWeight.Medium, color = if (selected) ink else ZhishengText)
                    }
                    Text("$value%", color = ink, fontSize = 12.sp, lineHeight = 16.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
