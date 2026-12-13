package com.zhisheng.weather.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.lunar.CalendarDay
import com.zhisheng.weather.data.lunar.CalendarCell
import com.zhisheng.weather.data.lunar.CalendarHour
import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun CalendarDateBrief(date: LocalDate, today: LocalDate, day: CalendarCell?, forecast: DailyWeather?, unit: String,
    weatherClick: () -> Unit, almanacClick: () -> Unit) {
    val condition = calendarCondition(forecast)
    val temps = calendarTemperatures(forecast, unit)
    val weatherLabel = condition ?: if (temps != null) "当日天气" else if (date < today) "历史天气" else "暂无预报"
    val occasion = day?.let { listOf(it.term, it.holiday.orEmpty()) + it.festivals }
        .orEmpty().filter(String::isNotBlank).distinct().joinToString(" · ").ifEmpty { day?.year.orEmpty() }
    // The month grid starts immediately below. Keep the same type lines while the
    // selected day, forecast availability and month cache change.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 290.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val dateContent: @Composable () -> Unit = {
            Column(Modifier.clickable(role = Role.Button, onClickLabel = "查看当日黄历", onClick = almanacClick)
                .padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                CalendarBriefLine(day?.lunarDate ?: "农历", ZhishengText,
                    MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold))
                CalendarBriefLine(occasion, calendarAccent, MaterialTheme.typography.labelLarge)
            }
        }
        val weatherContent: @Composable () -> Unit = {
            Row(Modifier.clickable(role = Role.Button, onClickLabel = "查看当日天气", onClick = weatherClick)
                .heightIn(min = 48.dp).padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                forecast?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }?.let { WeatherIcon(it, Modifier.size(if (stacked) 24.dp else 32.dp)) }
                if (stacked) {
                    CalendarBriefLine(listOfNotNull(weatherLabel, temps).joinToString(" · "), ZhishengTextSecondary, MaterialTheme.typography.bodyMedium)
                } else Column {
                    CalendarBriefLine(weatherLabel, ZhishengText, MaterialTheme.typography.bodyMedium)
                    CalendarBriefLine(temps.orEmpty(), ZhishengTextSecondary, MaterialTheme.typography.labelLarge)
                }
            }
        }
        Column {
            CalendarBriefLine(calendarStamp(date) + "　" + calendarWeek(date), ZhishengTextSecondary, MaterialTheme.typography.bodySmall)
            if (stacked) {
                dateContent()
                weatherContent()
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1.25f)) { dateContent() }
                Box(Modifier.weight(.9f), contentAlignment = Alignment.CenterEnd) { weatherContent() }
            }
        }
    }
}

@Composable
internal fun CalendarBriefLine(text: String, color: Color, style: TextStyle) {
    // Empty lines, numerals and CJK fallback fonts have different intrinsic metrics.
    // Size the slot from the scaled type, independent of the string drawn into it.
    val height = with(LocalDensity.current) { maxOf(style.lineHeight.toDp(), style.fontSize.toDp() * 1.5f) }
    Box(Modifier.height(height), contentAlignment = Alignment.CenterStart) {
        Text(text, color = color, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CalendarSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = ZhishengText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth().zhishengPanel().padding(horizontal = 16.dp, vertical = 6.dp), content = content)
    }
}

@Composable
private fun CalendarFacts(facts: List<Pair<String, String>>) {
    facts.forEachIndexed { index, (label, value) ->
        if (index > 0) CalendarRule()
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(label, Modifier.weight(.85f), style = MaterialTheme.typography.bodyMedium, color = ZhishengTextSecondary)
            Text(value, Modifier.weight(1.8f), style = MaterialTheme.typography.bodyMedium, color = ZhishengText)
        }
    }
}

@Composable
internal fun CalendarWeather(date: LocalDate, today: LocalDate, city: City?, weather: WeatherData?, daily: DailyWeather?,
    unit: String, windUnit: String, history: () -> Unit) {
    val hours = remember(date, weather) { calendarHours(weather, date) }
    if (date < today || (daily == null && hours.isEmpty())) {
        val canLookBack = city != null && date < today && date.year >= 1940
        CalendarSection(if (date < today) "历史天气" else "当日天气") {
            if (canLookBack) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = history).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("查看这一天的历史天气", color = calendarAccent, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(city?.displayName, calendarStamp(date)).joinToString(" · "),
                            color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("→", color = calendarAccent)
                }
            } else Text(when {
                city == null -> "选定城市后可查看天气"
                date.year < 1940 -> "该日期超出历史天气可查范围"
                else -> "当前天气源还没有这一天的预报"
            }, Modifier.padding(vertical = 12.dp), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    if (daily != null) {
        Row(Modifier.fillMaxWidth().zhishengPanel().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            daily.condition?.takeUnless { it == WeatherCondition.UNKNOWN }?.let { WeatherIcon(it, Modifier.size(56.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(calendarCondition(daily) ?: "当日预报", color = ZhishengText, style = MaterialTheme.typography.titleLarge)
                calendarTemperatures(daily, unit)?.let {
                    Text(it, color = calendarAccent, style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
    }
    if (hours.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().zhishengPanel().padding(16.dp)) {
            ForecastHourlyTemperature(hours, unit, weather?.utcOffsetSeconds, showConditions = true)
        }
    }
    val facts = daily?.let { vistaForecastFacts(it, windUnit) }.orEmpty()
    if (facts.isNotEmpty()) CalendarSection("天气详情") { CalendarFacts(facts) }
    val sources = listOfNotNull(
        daily?.let { weather?.blockSources?.get("daily") ?: weather?.dataSource }?.takeIf(String::isNotBlank)?.let { "逐日 · $it" },
        if (hours.isNotEmpty()) (weather?.blockSources?.get("hourly") ?: weather?.dataSource)?.takeIf(String::isNotBlank)?.let { "逐时 · $it" } else null,
        weather?.fetchedAt?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(cityZone(weather.utcOffsetSeconds))
            .format(DateTimeFormatter.ofPattern("M月d日 HH:mm")) + " 获取" })
    if (sources.isNotEmpty()) Text(sources.joinToString("　"), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalendarTraditions(day: CalendarDay?) {
    var detail by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    if (day == null) {
        Text("正在读取农历", color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
        return
    }
    Column(Modifier.fillMaxWidth().zhishengPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(day.lunarDate, Modifier.alignByBaseline(), color = ZhishengText,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(day.year.substringAfter(" · "), Modifier.alignByBaseline(), color = calendarAccent, style = MaterialTheme.typography.titleSmall)
        }
        val notes = (listOf(day.term, day.holiday.orEmpty()) + day.festivals).filter(String::isNotBlank).distinct()
        if (notes.isNotEmpty()) Text(notes.joinToString(" · "), color = calendarAccent, style = MaterialTheme.typography.bodyMedium)
        CalendarRule()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("年柱", "月柱", "日柱").zip(day.pillars).forEach { (label, pillar) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(label, color = ZhishengTextSecondary, style = MaterialTheme.typography.labelMedium)
                    Text(pillar.dropLast(1), color = ZhishengText, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        CalendarRule()
        Text("距${day.nextTerm} ${day.daysToTerm} 天", color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
    CalendarSection("当日宜忌") {
        listOf("宜" to day.yi, "忌" to day.ji).forEachIndexed { i, (label, activities) ->
            if (i > 0) CalendarRule()
            val ink = if (i == 0) ZhishengMint else ZhishengOrange
            Row(Modifier.padding(vertical = 12.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, Modifier.background(ink.copy(alpha = .12f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                    color = ink, style = MaterialTheme.typography.titleMedium)
                FlowRow(Modifier.weight(1f).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activities.forEach { Text(it, color = ZhishengText, style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
    AlmanacDetails(day, detail) { detail = it }
    Text("宜忌与时辰为传统民俗。休班按中国内地节假日安排。", color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun AlmanacDetails(day: CalendarDay, detail: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().zhishengPanel().padding(vertical = 6.dp)) {
        WeatherFeatureTabs(listOf("传统历注", "十二时辰"), detail, onSelect)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val stacked = maxWidth < 240.dp * LocalDensity.current.fontScale
            Column {
                if (detail == 0) day.traditions.forEach { (label, value) ->
                    CalendarRule()
                    if (stacked) Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(label, color = calendarAccent, style = MaterialTheme.typography.labelMedium)
                        Text(value, color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
                    } else Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label, Modifier.width(70.dp * LocalDensity.current.fontScale), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
                        Text(value, Modifier.weight(1f), color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
                    }
                } else day.hours.forEach { hour ->
                    CalendarRule()
                    AlmanacHourRow(hour, stacked)
                }
            }
        }
    }
}

@Composable
private fun AlmanacHourRow(hour: CalendarHour, stacked: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1.35f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(hour.pillar + "时", color = ZhishengText, style = MaterialTheme.typography.titleSmall)
            Text(hour.interval, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        val luckColor = if (hour.luck == "吉") ZhishengMint else ZhishengOrange
        if (stacked) Column(horizontalAlignment = Alignment.End) {
            Text(hour.deity, color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
            Text(hour.luck, color = luckColor, style = MaterialTheme.typography.labelLarge)
        } else {
            Text(hour.deity, Modifier.weight(1f), color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
            Text(hour.luck, color = luckColor, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
