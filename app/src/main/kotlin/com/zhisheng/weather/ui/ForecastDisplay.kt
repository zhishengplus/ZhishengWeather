@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.zhisheng.weather.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.components.PhosphorIcon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.theme.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

private val Context.forecastDisplayStore by preferencesDataStore(name = "forecast_display")
private val verticalKey = booleanPreferencesKey("vertical")

@Composable
internal fun rememberForecastVertical(): Pair<Boolean, (Boolean) -> Unit> {
    if (LocalInspectionMode.current) return false to {}
    val context = LocalContext.current.applicationContext
    val flow = remember(context) { context.forecastDisplayStore.data.map { it[verticalKey] ?: false }.catch { if (it is IOException) emit(false) else throw it } }
    val vertical by flow.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    return vertical to { next -> scope.launch {
        try { context.forecastDisplayStore.edit { it[verticalKey] = next } } catch (_: IOException) { }
    }; Unit }
}

@Composable
internal fun ForecastLayoutToggle(vertical: Boolean, onChange: (Boolean) -> Unit) {
    WeatherFeatureTabs(listOf("横向", "纵向"), if (vertical) 1 else 0) { onChange(it == 1) }
}

/** Keep the five-day overview short. The date-specific detail page carries every supplied metric. */
@Composable
internal fun ForecastDaySummary(day: DailyWeather, windUnit: String) {
    val facts = remember(day, windUnit) { vistaForecastFacts(day, windUnit).toMap() }
    if (facts.isEmpty()) return
    val palette = LocalZhishengPalette.current
    val observations = listOfNotNull(
        facts["风向风速"]?.let { Triple(R.drawable.ph_wind, "风", it) },
        facts["空气质量指数"]?.let { Triple(R.drawable.ph_leaf, "AQI", it) },
        facts["降水概率"]?.takeIf { (day.precipProbability ?: 0) >= 30 }?.let { Triple(R.drawable.ph_cloud_rain, "降水概率", it) },
    ).ifEmpty { facts.entries.filterNot { it.key in listOf("日出", "日落", "月出", "月落", "月相") }
        .take(2).map { Triple(0, it.key, it.value) } }
    val hasSun = facts["日出"] != null || facts["日落"] != null
    val hasMoon = facts["月出"] != null || facts["月落"] != null || facts["月相"] != null
    Column(Modifier.fillMaxWidth().background(palette.text.copy(alpha = if (palette.isLight) .045f else .075f),
        RoundedCornerShape(if (isPhosphorVista) 16.dp else 4.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (observations.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            observations.forEach { (icon, label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) {}) {
                    if (icon != 0) PhosphorIcon(icon, null, Modifier.size(15.dp), palette.mint)
                    Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Text(value, style = MaterialTheme.typography.titleSmall, color = palette.text)
                }
            }
        }
        if (observations.isNotEmpty() && (hasSun || hasMoon))
            HorizontalDivider(color = palette.textSecondary.copy(alpha = .16f))
        if (hasSun) ForecastHorizon("日出", facts["日出"], "日落", facts["日落"], R.drawable.ph_sun, null, palette.orange)
        if (hasMoon) ForecastHorizon("月出", facts["月出"], "月落", facts["月落"], R.drawable.ph_moon_stars, facts["月相"], palette.cyan)
    }
}

@Composable
private fun ForecastHorizon(startLabel: String, start: String?, endLabel: String, end: String?, icon: Int,
    phase: String?, accent: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Give the readings separate lines when the user's type leaves no room for the axis.
        if (maxWidth < 140.dp * LocalDensity.current.fontScale) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (start != null) ForecastEvent(startLabel, start)
                if (end != null) ForecastEvent(endLabel, end)
                if (phase != null) ForecastEvent("月相", phase)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (start != null) ForecastEvent(startLabel, start)
                Spacer(Modifier.weight(1f).height(1.dp).background(accent.copy(alpha = .32f)))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PhosphorIcon(icon, if (phase != null) "月相" else null, Modifier.size(17.dp), accent)
                    if (phase != null) Text(phase, style = MaterialTheme.typography.labelSmall, color = ZhishengTextSecondary)
                }
                Spacer(Modifier.weight(1f).height(1.dp).background(accent.copy(alpha = .32f)))
                if (end != null) ForecastEvent(endLabel, end, Alignment.End)
            }
        }
    }
}

@Composable
private fun ForecastEvent(label: String, value: String, alignment: Alignment.Horizontal = Alignment.Start) {
    Column(horizontalAlignment = alignment, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = ZhishengText, letterSpacing = 0.sp)
    }
}

/** Full fact set for the vertically expanded forecast page. */
@Composable
internal fun ForecastDayFacts(day: DailyWeather, windUnit: String, modifier: Modifier = Modifier) {
    val facts = vistaForecastFacts(day, windUnit)
    if (facts.isEmpty()) return
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), maxItemsInEachRow = 2) {
        facts.forEach { (label, value) ->
            Column(Modifier.widthIn(min = 110.dp, max = 180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, color = ZhishengTextTertiary, style = MaterialTheme.typography.labelSmall)
                Text(value, color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun ForecastDayList(days: List<DailyWeather>, selectedMillis: Long?, unit: String, windUnit: String,
    offset: Int?, onSelect: (Long) -> Unit) {
    var expandedDate by rememberSaveable { mutableStateOf<Long?>(null) }
    // Vista lines every day up on one shared scale, like the home list. Large type, narrow
    // screens and three-digit Fahrenheit readings keep the stacked high/low column.
    val rangeBars = isPhosphorVista && LocalDensity.current.fontScale <= 1.2f && unit != "f" &&
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 360
    val shownLows = days.mapNotNull { day -> day.low?.takeIf(Double::isFinite)?.let { if (unit == "f") it * 9.0 / 5.0 + 32.0 else it } }
    val shownHighs = days.mapNotNull { day -> day.high?.takeIf(Double::isFinite)?.let { if (unit == "f") it * 9.0 / 5.0 + 32.0 else it } }
    val weekLow = shownLows.minOrNull() ?: 0.0
    val weekHigh = shownHighs.maxOrNull() ?: 1.0
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { day ->
            val selected = day.dateMillis == selectedMillis
            Column(Modifier.fillMaxWidth().zhishengCompactPanel()
                .clickable(role = Role.Button) { expandedDate = if (expandedDate == day.dateMillis) null else day.dateMillis; onSelect(day.dateMillis) }.semantics { this.selected = selected }
                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (rangeBars) 8.dp else 12.dp)) {
                    Column(Modifier.width(if (rangeBars) 52.dp else 62.dp)) {
                        Text(forecastTemporalLabel(day.dateMillis, offset), color = if (selected) ZhishengMint else ZhishengText,
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                        Text(forecastDateLabel(day.dateMillis, offset), color = ZhishengTextTertiary,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    if (rangeBars) com.zhisheng.weather.ui.home.VistaDailyIcon(day.condition, day.precipProbability)
                    else WeatherIcon(day.condition, Modifier.size(28.dp))
                    Text(day.weatherText?.takeIf(String::isNotBlank) ?: day.condition?.label ?: "天气暂缺",
                        Modifier.weight(1f), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
                    if (rangeBars) {
                        Text((Fmt.temp(day.low, unit) ?: "—") + "°", Modifier.width(34.dp), color = ZhishengTextSecondary,
                            style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
                        com.zhisheng.weather.ui.home.VistaTemperatureRangeBar(day.low, day.high, weekLow, weekHigh, unit, Modifier.weight(0.75f))
                        Text((Fmt.temp(day.high, unit) ?: "—") + "°", Modifier.width(34.dp), color = ZhishengText,
                            style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
                    } else Column(horizontalAlignment = Alignment.End) {
                        Text((Fmt.temp(day.high, unit) ?: "—") + "°", color = ZhishengText, style = MaterialTheme.typography.titleMedium)
                        Text((Fmt.temp(day.low, unit) ?: "—") + "°", color = ZhishengTextTertiary, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (expandedDate == day.dateMillis) ForecastDayFacts(day, windUnit)
            }
        }
    }
}
