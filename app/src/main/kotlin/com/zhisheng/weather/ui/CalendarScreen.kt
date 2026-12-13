package com.zhisheng.weather.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.lunar.*
import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

internal fun calendarWeek(d: LocalDate) = "星期" + CalendarWeekStart.MONDAY.headers[d.dayOfWeek.value - 1]
internal fun calendarStamp(d: LocalDate) = "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
internal val calendarAccent @Composable get() = if (isPhosphorVista) ZhishengMint else ZhishengOrange

@Composable
internal fun <K, V> calendarValue(key: K, calculate: (K) -> V): V? {
    if (LocalInspectionMode.current) return remember(key) { calculate(key) }
    return key(key) {
        produceState<V?>(null, key) { value = withContext(Dispatchers.Default) { calculate(key) } }.value
    }
}

internal fun calendarTemperatures(day: DailyWeather?, unit: String): String? {
    val low = day?.low?.takeIf(Double::isFinite)?.let { Fmt.temp(it, unit) }
    val high = day?.high?.takeIf(Double::isFinite)?.let { Fmt.temp(it, unit) }
    return when {
        low != null && high != null -> "$low° / $high°"
        low != null -> "最低 $low°"
        high != null -> "最高 $high°"
        else -> null
    }
}

internal fun calendarCondition(day: DailyWeather?) = day?.weatherText?.takeIf(String::isNotBlank)
    ?: day?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }?.label

@Composable
internal fun CalendarEntryCard(date: LocalDate, day: CalendarDay?, forecast: DailyWeather?, unit: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val chrome = LocalZhishengChrome.current
    Column(modifier.fillMaxWidth().padding(horizontal = chrome.pagePadding).zhishengPanel()
        .clickable(role = Role.Button, onClickLabel = "打开万年历", onClick = onClick)
        .padding(chrome.panelPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${date.monthValue}月", style = MaterialTheme.typography.labelLarge, color = calendarAccent)
                Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.headlineLarge, color = ZhishengText,
                    fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CalendarBriefLine(calendarWeek(date), ZhishengText, MaterialTheme.typography.titleLarge)
                val occasion = day?.term?.takeIf(String::isNotBlank) ?: day?.festivals?.firstOrNull()
                    ?: day?.let { "距${it.nextTerm} ${it.daysToTerm} 天" }
                CalendarBriefLine(listOfNotNull(day?.lunarDate, occasion).joinToString(" · "),
                    ZhishengTextSecondary, MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "打开万年历", tint = ZhishengTextSecondary)
        }
        val summary = listOfNotNull(calendarCondition(forecast), calendarTemperatures(forecast, unit)).joinToString("　")
        if (summary.isNotEmpty()) {
            CalendarRule()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                forecast?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }?.let { WeatherIcon(it, Modifier.size(26.dp)) }
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = ZhishengText)
            }
        }
    }
}

@Composable
internal fun CalendarRule() = HorizontalDivider(color = ZhishengCardBorder.copy(alpha = .55f))

@Composable
internal fun CalendarScreen(city: City?, weather: WeatherData?, tempUnit: String, windUnit: String, initialEpochDay: Long? = null,
    weekStart: CalendarWeekStart = CalendarWeekStart.MONDAY, onWeekStartChange: (CalendarWeekStart) -> Unit = {}, onBack: () -> Unit) {
    val now = weatherPresentationTime()
    val today = cityDate(now, weather?.utcOffsetSeconds)
    var picked by rememberSaveable { mutableStateOf(initialEpochDay) }
    val date = (picked?.let(LocalDate::ofEpochDay) ?: today).coerceIn(Almanac.first, Almanac.last)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showWeather by rememberSaveable { mutableStateOf(false) }
    var jump by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    val labels = listOf("月历", "天气", "黄历")
    val forecast = remember(weather, today) {
        weather?.currentAndFutureDaily(now).orEmpty().associateBy { cityDate(it.dateMillis, weather?.utcOffsetSeconds) }
    }
    val select: (LocalDate) -> Unit = { picked = it.toEpochDay() }
    val reset = { picked = null }
    BackHandler(enabled = history) { history = false }
    if (jump) CalendarMonthPicker(YearMonth.from(date), { jump = false }) { month ->
        select(month.atDay(date.dayOfMonth.coerceAtMost(month.lengthOfMonth())))
        jump = false
    }
    Column(Modifier.fillMaxSize().zhishengScreen().statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (history) {
            FeaturePageHeader("天气回看", "WEATHER MEMORY", { history = false })
            HistoryDateRangeScreen(city, today, tempUnit, windUnit, initialDate = date)
            return@Column
        }
        if (isPhosphorVista) WeatherFeatureNavigation("万年历", city?.displayName, onBack, labels, tab) { tab = it }
        else {
            FeaturePageHeader("万年历", "ALMANAC", onBack)
            WeatherFeatureTabs(labels, tab) { tab = it }
        }
        val monthScroll = rememberScrollState()
        val weatherScroll = key(date) { rememberScrollState() }
        val almanacScroll = key(date) { rememberScrollState() }
        Crossfade(tab, animationSpec = tween(175), label = "calendar-section") { page ->
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(when(page) {
                0 -> monthScroll
                1 -> weatherScroll
                else -> almanacScroll
            }).padding(horizontal = LocalZhishengChrome.current.pagePadding).padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (page == 0) {
                    val cells = calendarMonthCells(YearMonth.from(date), weekStart)
                    val selectedCell = cells?.firstOrNull { it?.date == date }
                    CalendarDateBrief(date, today, selectedCell, forecast[date], tempUnit, { tab = 1 }, { tab = 2 })
                    CalendarMonthView(date, cells, today, forecast, showWeather, { showWeather = it }, select, reset,
                        { jump = true }, weekStart, onWeekStartChange)
                    CalendarAgenda(cells) { select(it); tab = 2 }
                } else {
                    CalendarDayNavigation(date, select, reset, { jump = true })
                    if (page == 1) CalendarWeather(date, today, city, weather, forecast[date], tempUnit, windUnit) { history = true }
                    else CalendarTraditions(calendarValue(date, Almanac::day))
                }
            }
        }
    }
}

@Composable
private fun CalendarDayNavigation(date: LocalDate, select: (LocalDate) -> Unit, today: () -> Unit, jump: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "选择年月", onClick = jump).padding(vertical = 6.dp)) {
            Text("${date.year}年 · ${calendarWeek(date)}", style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
            Text("${date.monthValue}月${date.dayOfMonth}日", style = MaterialTheme.typography.headlineMedium, color = ZhishengText)
        }
        CalendarArrow(false, "上一天", date > Almanac.first) { select(date.minusDays(1)) }
        TextButton(onClick = today, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("今天", color = calendarAccent) }
        CalendarArrow(true, "下一天", date < Almanac.last) { select(date.plusDays(1)) }
    }
}

@Composable
internal fun CalendarArrow(forward: Boolean, label: String, enabled: Boolean, click: () -> Unit) {
    IconButton(enabled = enabled, onClick = click) {
        Icon(if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            label, tint = ZhishengTextSecondary.copy(alpha = if (enabled) 1f else .35f))
    }
}

internal fun calendarHours(weather: WeatherData?, date: LocalDate): List<HourlyWeather> =
    weather?.hourly.orEmpty().filter { cityDate(it.timeMillis, weather?.utcOffsetSeconds) == date }
        .distinctBy { it.timeMillis }.sortedBy { it.timeMillis }

