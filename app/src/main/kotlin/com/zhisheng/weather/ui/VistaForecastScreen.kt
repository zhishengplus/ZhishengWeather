@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.zhisheng.weather.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.theme.*
import java.util.Locale

@Composable
internal fun VistaForecastScreen(
    city: City?, days: List<DailyWeather>, yesterday: YesterdayInfo?,
    tempUnit: String, windUnit: String, utcOffsetSeconds: Int?, onBack: () -> Unit,
    hourly: List<HourlyWeather> = emptyList(),
    vertical: Boolean = false, onVertical: (Boolean) -> Unit = {},
    initialDate: Long? = null,
) {
    val chrome = LocalZhishengChrome.current
    val nowMillis = weatherPresentationTime()
    val track = (listOfNotNull(yesterdayForecastDay(yesterday, utcOffsetSeconds, nowMillis)) + days)
        .distinctBy { it.dateMillis }.sortedBy { it.dateMillis }
    var selectedDate by rememberSaveable(city?.locationKey, initialDate) {
        mutableStateOf(initialDate ?: days.firstOrNull()?.dateMillis ?: track.firstOrNull()?.dateMillis)
    }
    val selected = track.firstOrNull { it.dateMillis == selectedDate } ?: days.firstOrNull() ?: track.firstOrNull()
    Column(Modifier.fillMaxSize().zhishengScreen().statusBarsPadding().navigationBarsPadding()) {
        FeaturePageHeader(if (days.isEmpty()) "多天天气" else "${days.size}日天气预报", "", onBack)
        ForecastLayoutToggle(vertical, onVertical)
        LazyColumn(Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = chrome.pagePadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            item {
                city?.displayName?.let { Text(it, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium) }
            }
            if (selected == null) {
                item { Text("暂无逐日预报，返回主页刷新后再试", color = ZhishengTextSecondary) }
            } else {
                item {
                    if (vertical) ForecastDayList(track, selected.dateMillis, tempUnit, windUnit, utcOffsetSeconds) { selectedDate = it }
                    else ForecastDateTrack(track, selected.dateMillis, tempUnit, utcOffsetSeconds) { selectedDate = it }
                }
                item {
                    val hours = remember(hourly, selected.dateMillis, utcOffsetSeconds) {
                        forecastHoursForDate(hourly, selected.dateMillis, utcOffsetSeconds)
                    }
                    ForecastHourlyTemperature(hours, tempUnit, utcOffsetSeconds)
                }
                item {
                    val visual = forecastDayNightVisual(selected)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${forecastTemporalLabel(selected.dateMillis, utcOffsetSeconds)} · ${forecastDateLabel(selected.dateMillis, utcOffsetSeconds)}",
                                    color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
                                Text(selected.weatherText ?: selected.condition?.label ?: "天气预报",
                                    color = ZhishengText, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                            }
                            WeatherIcon(visual.dayCondition, Modifier.size(72.dp))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Fmt.temp(selected.low, tempUnit)?.let { Text("最低 $it°", color = ZhishengText, style = MaterialTheme.typography.titleLarge) }
                            Fmt.temp(selected.high, tempUnit)?.let { Text("最高 $it°", color = ZhishengText, style = MaterialTheme.typography.titleLarge) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            ForecastPhase("白天", visual.dayLabel, visual.dayCondition, Modifier.weight(1f))
                            ForecastPhase("夜间", visual.nightLabel, visual.nightCondition, Modifier.weight(1f))
                        }
                    }
                }
                if (vistaForecastFacts(selected, windUnit).isNotEmpty()) item {
                    Column(Modifier.fillMaxWidth().zhishengPanel().padding(chrome.panelPadding),
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Text("当日详情", color = ZhishengText, fontWeight = FontWeight.SemiBold)
                        val details = vistaForecastFacts(selected, windUnit)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp), maxItemsInEachRow = 2) {
                            details.forEach { (label, value) ->
                                Column(Modifier.widthIn(min = 120.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(label, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
                                    Text(value, color = ZhishengText, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
                if (days.isNotEmpty()) item {
                    val digest = buildForecastDigest(days, tempUnit, utcOffsetSeconds, city?.locationKey.orEmpty(), nowMillis)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("天气娘简报", color = ZhishengTextSecondary, style = MaterialTheme.typography.labelLarge)
                        Text(digest.headline, color = ZhishengText, style = MaterialTheme.typography.bodyLarge)
                        Text(digest.overview, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ForecastHourlyTemperature(hours: List<HourlyWeather>, unit: String, offset: Int?, showConditions: Boolean = false) {
    val palette = LocalZhishengPalette.current
    val vista = isPhosphorVista
    val values = hours.mapNotNull { it.temperature?.takeIf(Double::isFinite) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (showConditions) "逐时天气" else "当日逐小时温度", color = palette.text, fontWeight = FontWeight.SemiBold)
        if (values.isEmpty() && (!showConditions || hours.none { it.condition != null && it.condition != WeatherCondition.UNKNOWN })) {
            Text("数据源未提供这一天的小时温度", color = palette.textSecondary,
                style = MaterialTheme.typography.bodyMedium)
        } else {
            if (!showConditions) Text("仅显示数据源实际提供的小时；缺失处不连线", color = palette.textTertiary,
                style = MaterialTheme.typography.labelSmall)
            val column = 64.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            // A new date starts at its first available hour instead of inheriting another day's scroll.
            androidx.compose.runtime.key(hours.firstOrNull()?.timeMillis) {
                Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    if (values.isNotEmpty()) Canvas(Modifier.width(column * hours.size).height(if (showConditions) 76.dp else 110.dp)) {
                        val min = values.min() - 2.0
                        val max = values.max() + 2.0
                        fun point(i: Int, t: Double) = Offset(column.toPx() * (i + .5f),
                            size.height - 8.dp.toPx() - ((t - min) / (max - min)).toFloat() * (size.height - 16.dp.toPx()))
                        if (vista) {
                            // Same break rule as the polyline below: a missing hour or a gap over 90 minutes ends the curve.
                            val runs = mutableListOf<MutableList<Offset>>()
                            var open = false
                            hours.forEachIndexed { i, hour ->
                                val value = hour.temperature?.takeIf(Double::isFinite)
                                if (value == null) { open = false; return@forEachIndexed }
                                if (i > 0 && hour.timeMillis - hours[i - 1].timeMillis > 90 * 60_000L) open = false
                                if (!open) { runs += mutableListOf<Offset>(); open = true }
                                runs.last() += point(i, value)
                            }
                            runs.forEach { run ->
                                if (run.size > 1) {
                                    val curve = weatherCurve(run)
                                    val wash = Path().apply { addPath(curve); lineTo(run.last().x, size.height); lineTo(run.first().x, size.height); close() }
                                    drawPath(wash, Brush.verticalGradient(listOf(palette.mint.copy(alpha = 0.14f), Color.Transparent),
                                        run.minOf { it.y }, size.height))
                                    drawPath(curve, palette.mint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                run.forEach { drawCircle(palette.mint, 2.4.dp.toPx(), it) }
                            }
                            return@Canvas
                        }
                        var previous: Offset? = null
                        hours.forEachIndexed { i, hour ->
                            val value = hour.temperature?.takeIf(Double::isFinite)
                            if (value == null) previous = null else {
                                val p = point(i, value)
                                if (i > 0 && hour.timeMillis - hours[i - 1].timeMillis > 90 * 60_000L) previous = null
                                previous?.let { drawLine(palette.mint, it, p, 2.dp.toPx()) }
                                drawCircle(palette.mint, 3.dp.toPx(), p)
                                previous = p
                            }
                        }
                    }
                    Row {
                        hours.forEach { hour ->
                            Column(Modifier.width(column).padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(Fmt.hour(hour.timeMillis, offset), color = palette.textSecondary,
                                    style = MaterialTheme.typography.labelSmall)
                                if (showConditions) WeatherIcon(hour.condition, Modifier.size(24.dp))
                                Text(Fmt.temp(hour.temperature?.takeIf(Double::isFinite), unit)?.let { "$it°" } ?: "—",
                                    color = palette.text, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastPhase(label: String, description: String, condition: WeatherCondition, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WeatherIcon(condition, Modifier.size(30.dp))
        Column {
            Text(label, color = ZhishengTextTertiary, style = MaterialTheme.typography.labelSmall)
            Text(description, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Every date stays selectable. Sparse/missing temperatures break the curve, never bridge it. */
@Composable
private fun ForecastDateTrack(days: List<DailyWeather>, selected: Long, unit: String, offset: Int?, onSelect: (Long) -> Unit) {
    val palette = LocalZhishengPalette.current
    val halo = vistaMarkerHalo(palette.isLight)
    val column = 68.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val scroll = rememberScrollState()
    val values = days.flatMap { listOfNotNull(it.low, it.high) }.filter(Double::isFinite)
    val min = (values.minOrNull() ?: 0.0) - 2
    val max = (values.maxOrNull() ?: min + 1) + 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("温度变化", color = ZhishengText, fontWeight = FontWeight.SemiBold)
            Text("最高 / 最低", color = ZhishengTextSecondary, style = MaterialTheme.typography.labelMedium)
        }
        Column(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
            Canvas(Modifier.width(column * days.size).height(100.dp)) {
                val inset = 8.dp.toPx()
                fun x(index: Int) = column.toPx() * (index + 0.5f)
                fun y(value: Double) = size.height - inset - ((value - min) / (max - min)).toFloat() * (size.height - inset * 2)
                val active = days.indexOfFirst { it.dateMillis == selected }
                if (active >= 0) drawLine(palette.textTertiary.copy(alpha = 0.22f),
                    Offset(x(active), 0f), Offset(x(active), size.height), 1.dp.toPx())
                val high = { day: DailyWeather -> day.high?.takeIf(Double::isFinite) }
                val low = { day: DailyWeather -> day.low?.takeIf(Double::isFinite) }
                // The band spans only days that report both readings, so it never bridges a gap.
                // Warm and cool each fade to clear before meeting: blending the two hues directly turns grey.
                forecastRuns(days) { high(it) != null && low(it) != null }.filter { it.count() > 1 }.forEach { run ->
                    val upper = run.map { Offset(x(it), y(high(days[it])!!)) }
                    val lower = run.map { Offset(x(it), y(low(days[it])!!)) }
                    drawPath(weatherCurveBand(upper, lower), Brush.verticalGradient(
                        0f to palette.orange.copy(alpha = 0.16f), 0.5f to palette.orange.copy(alpha = 0f),
                        0.5f to palette.cyan.copy(alpha = 0f), 1f to palette.cyan.copy(alpha = 0.12f),
                        startY = upper.minOf { it.y }, endY = lower.maxOf { it.y }))
                }
                val line = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val glow = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                listOf(high to palette.orange, low to palette.cyan).forEach { (valueOf, color) ->
                    forecastRuns(days) { valueOf(it) != null }.forEach { run ->
                        val points = run.map { Offset(x(it), y(valueOf(days[it])!!)) }
                        if (points.size > 1) {
                            val curve = weatherCurve(points)
                            drawPath(curve, color.copy(alpha = 0.12f), style = glow)
                            drawPath(curve, color, style = line)
                        }
                        run.forEachIndexed { position, index ->
                            if (index == active) {
                                drawCircle(halo, 5.5.dp.toPx(), points[position])
                                drawCircle(color, 3.5.dp.toPx(), points[position])
                            } else drawCircle(color, 2.dp.toPx(), points[position])
                        }
                    }
                }
            }
            Row(Modifier.selectableGroup()) {
                days.forEach { day ->
                    val active = day.dateMillis == selected
                    Column(Modifier.width(column).selectable(active, role = Role.Tab, onClick = { onSelect(day.dateMillis) })
                        .padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(forecastTemporalLabel(day.dateMillis, offset), color = if (active) palette.mint else palette.textSecondary,
                            style = MaterialTheme.typography.labelLarge)
                        Text(forecastDateLabel(day.dateMillis, offset), color = palette.textTertiary,
                            style = MaterialTheme.typography.labelSmall)
                        WeatherIcon(forecastDayNightVisual(day).dayCondition, Modifier.size(28.dp))
                        Text(day.weatherText?.takeIf { it.isNotBlank() } ?: day.condition?.label ?: "暂无天气",
                            color = palette.textSecondary, style = MaterialTheme.typography.labelSmall,
                            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("${Fmt.temp(day.high, unit) ?: "—"}°", color = palette.orange,
                            style = MaterialTheme.typography.titleSmall)
                        Text("${Fmt.temp(day.low, unit) ?: "—"}°", color = palette.cyan,
                            style = MaterialTheme.typography.titleSmall)
                        Box(Modifier.width(20.dp).height(2.dp).background(if (active) palette.mint else androidx.compose.ui.graphics.Color.Transparent))
                    }
                }
            }
        }
    }
}

/** Consecutive indices for which [include] holds; each run is drawn as one uninterrupted curve. */
private fun <T> forecastRuns(items: List<T>, include: (T) -> Boolean): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    var start = -1
    items.forEachIndexed { index, item ->
        if (include(item)) {
            if (start < 0) start = index
        } else if (start >= 0) {
            runs += start until index
            start = -1
        }
    }
    if (start >= 0) runs += start..items.lastIndex
    return runs
}

internal fun vistaForecastFacts(day: DailyWeather, windUnit: String): List<Pair<String, String>> = buildList {
    val wind = listOfNotNull(com.zhisheng.weather.data.WeatherRepository.windDirection(day.windDirectionDeg),
        day.windSpeed?.takeIf { it.isFinite() && it >= 0 }?.let { Fmt.wind(it, windUnit) })
    if (wind.isNotEmpty()) add("风向风速" to wind.joinToString(" · "))
    day.windGust?.takeIf { it.isFinite() && it >= 0 }?.let { Fmt.wind(it, windUnit) }?.let { add("阵风" to it) }
    day.precipProbability?.takeIf { it in 0..100 }?.let { add("降水概率" to "$it%") }
    day.precipMm?.takeIf { it.isFinite() && it >= 0 }?.let { add("降水量" to String.format(Locale.US, "%.1f mm", it)) }
    day.aqi?.takeIf { it in 0..1000 }?.let { add("空气质量指数" to it.toString()) }
    day.humidity?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { add("湿度" to "${it.toInt()}%") }
    day.cloudCover?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { add("云量" to "${it.toInt()}%") }
    day.uvIndex?.takeIf { it >= 0 }?.let { add("紫外线指数" to it.toString()) }
    day.sunrise?.takeIf(String::isNotBlank)?.let { add("日出" to it) }
    day.sunset?.takeIf(String::isNotBlank)?.let { add("日落" to it) }
    Fmt.moonPhaseZh(day.moonPhase)?.let { add("月相" to it) }
    day.moonrise?.takeIf(String::isNotBlank)?.let { add("月出" to it) }
    day.moonset?.takeIf(String::isNotBlank)?.let { add("月落" to it) }
}
