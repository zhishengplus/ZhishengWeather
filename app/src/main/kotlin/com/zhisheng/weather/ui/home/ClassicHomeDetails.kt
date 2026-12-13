@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.zhisheng.weather.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.MoonCalc
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.ui.Fmt
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.components.clockMinutes
import com.zhisheng.weather.ui.theme.*
import com.zhisheng.weather.ui.weatherPresentationTime

/** Keep the terminal artwork, but give large readings a complete row on compact displays. */
@Composable
internal fun ClassicHeroLayout(
    readings: @Composable (Modifier) -> Unit,
    artwork: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (LocalDensity.current.fontScale > 1.3f || maxWidth < 300.dp) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.align(Alignment.End)) { artwork() }
                readings(Modifier.fillMaxWidth())
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            readings(Modifier.weight(1f))
            artwork()
        }
    }
}

@Composable
internal fun ClassicDailyIcon(condition: WeatherCondition?, probability: Int?) {
    Column(Modifier.width(42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        WeatherIcon(condition, Modifier.size(22.dp))
        vistaLikelyChance(probability)?.let { chance ->
            Text("$chance%", color = ZhishengCyan, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.semantics { contentDescription = "降水概率 $chance%" })
        }
    }
}

/** Same five-day scale and current reading as Vista; square strokes retain the terminal style. */
@Composable
internal fun ClassicTemperatureRangeBar(
    low: Double?, high: Double?, weekLow: Double, weekHigh: Double, unit: String,
    modifier: Modifier = Modifier, current: Double? = null, today: Boolean = false,
) {
    val track = ZhishengTextTertiary.copy(alpha = 0.3f)
    val fill = if (today) ZhishengMint else ZhishengCyan.copy(alpha = 0.68f)
    val marker = ZhishengText
    val halo = ZhishengCard
    val reading = current?.takeIf(Double::isFinite)
    Canvas(modifier.height(10.dp).semantics {
        contentDescription = buildString {
            append("最低 ${Fmt.temp(low, unit) ?: "暂缺"}，最高 ${Fmt.temp(high, unit) ?: "暂缺"}")
            reading?.let { append("，当前温度 ${Fmt.temp(it, unit)}°") }
        }
    }) {
        val height = 4.dp.toPx()
        val inset = 4.dp.toPx()
        val width = (size.width - 2 * inset).coerceAtLeast(0f)
        drawRect(track, Offset(inset, center.y - height / 2), Size(width, height))
        if (low == null || high == null || !low.isFinite() || !high.isFinite()) return@Canvas
        val (start, _, length) = tempBarParams(low, high, weekLow, weekHigh, unit)
        drawRect(fill, Offset(inset + width * start, center.y - height / 2), Size(width * length, height))
        reading?.let {
            val shown = if (unit == "f") it * 1.8 + 32 else it
            val fraction = ((shown - weekLow) / (weekHigh - weekLow).coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
            val position = Offset(inset + width * fraction, center.y)
            drawCircle(halo, 4.dp.toPx(), position)
            drawCircle(marker, 2.6.dp.toPx(), position)
        }
    }
}

@Composable
internal fun ClassicLuminary(today: DailyWeather, utcOffsetSeconds: Int?) {
    val now = weatherPresentationTime()
    val rise = clockMinutes(today.sunrise)
    val set = clockMinutes(today.sunset)
    val daylight = if (rise != null && set != null && set > rise) set - rise else null
    val illumination = (MoonCalc.illuminationFraction(now).coerceIn(0.0, 1.0) * 100).toInt()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            today.sunrise?.let { ClassicAstroReading("日出", it, sun = true) }
            today.sunset?.let { ClassicAstroReading("日落", it, sun = true) }
        }
        Fmt.moonPhaseZh(today.moonPhase)?.let { ClassicAstroReading("月相", it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ClassicAstroReading("月出", today.moonrise ?: "--")
            ClassicAstroReading("月落", today.moonset ?: "--")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("照亮 $illumination%", style = MaterialTheme.typography.labelMedium, color = ZhishengTextSecondary)
            daylight?.let { Text("白昼 ${vistaDurationZh(it)}", style = MaterialTheme.typography.labelMedium, color = ZhishengTextSecondary) }
        }
        vistaSunStatus(vistaNowMinutes(now, utcOffsetSeconds), rise, set)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = ZhishengTextSecondary)
        }
    }
}

@Composable
private fun ClassicAstroReading(label: String, value: String, sun: Boolean = false) {
    Text("$label $value", style = MaterialTheme.typography.titleSmall, color = if (sun) ZhishengOrange else ZhishengCyan)
}
