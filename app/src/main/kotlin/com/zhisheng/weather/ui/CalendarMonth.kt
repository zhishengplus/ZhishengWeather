package com.zhisheng.weather.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.data.lunar.*
import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.components.WeatherOverlayDialog
import com.zhisheng.weather.ui.theme.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private val firstMonth = YearMonth.from(Almanac.first)
private val lastMonth = YearMonth.from(Almanac.last)
private fun indexOf(month: YearMonth) = firstMonth.until(month, ChronoUnit.MONTHS).toInt()

@Composable
internal fun calendarMonthCells(month: YearMonth, weekStart: CalendarWeekStart) =
    calendarValue(month to weekStart) { (m, start) -> Almanac.month(m, start) }

@Composable
internal fun CalendarMonthView(date: LocalDate, cells: List<CalendarCell?>?, today: LocalDate, forecast: Map<LocalDate, DailyWeather>, weatherMode: Boolean,
    mode: (Boolean) -> Unit, select: (LocalDate) -> Unit, reset: () -> Unit, jump: () -> Unit,
    weekStart: CalendarWeekStart, changeWeekStart: (CalendarWeekStart) -> Unit) {
    val month = YearMonth.from(date)
    val pager = rememberPagerState(initialPage = indexOf(month)) { indexOf(lastMonth) + 1 }
    val scope = rememberCoroutineScope()
    val latestDate by rememberUpdatedState(date)
    val latestSelect by rememberUpdatedState(select)
    // External selections (today, picker) jump directly. A finger swipe commits once it settles.
    LaunchedEffect(month) { if (pager.settledPage != indexOf(month)) pager.scrollToPage(indexOf(month)) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            val to = firstMonth.plusMonths(page.toLong())
            if (to != YearMonth.from(latestDate)) latestSelect(to.atDay(latestDate.dayOfMonth.coerceAtMost(to.lengthOfMonth())))
        }
    }
    val displayed = firstMonth.plusMonths(pager.currentPage.toLong())
    Column(Modifier.fillMaxWidth().zhishengPanel().padding(vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = "选择年月", role = Role.Button, onClick = jump)
                .padding(start = 6.dp, top = 3.dp, bottom = 3.dp)) {
                Text("${displayed.year} 年", color = ZhishengTextSecondary, style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${displayed.monthValue}月", color = ZhishengText, style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Default.ArrowDropDown, "选择年月", Modifier.size(20.dp), tint = ZhishengTextSecondary)
                }
            }
            CalendarArrow(false, "上个月", displayed > firstMonth) {
                scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }
            }
            TextButton(onClick = reset, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("今天", color = calendarAccent) }
            CalendarArrow(true, "下个月", displayed < lastMonth) {
                scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(indexOf(lastMonth))) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            weekStart.headers.forEach { day ->
                Text(day.toString(), Modifier.weight(1f), color = ZhishengTextSecondary,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(6.dp))
        HorizontalPager(state = pager, verticalAlignment = Alignment.Top, key = { it }) { page ->
            val pageMonth = firstMonth.plusMonths(page.toLong())
            val pageCells = if (pageMonth == month) cells else calendarMonthCells(pageMonth, weekStart)
            CalendarGrid(pageMonth, pageCells, date, today, forecast, weatherMode, select, weekStart)
        }
        if (weatherMode && forecast.keys.none { YearMonth.from(it) == displayed }) {
            Text("本月暂无逐日预报", Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
        }
        CalendarRule()
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("日期下显示", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
            Row(Modifier.selectableGroup()) {
                listOf("农历", "天气").forEachIndexed { index, label ->
                    val active = weatherMode == (index == 1)
                    val action = "显示${label}"
                    Box(Modifier.padding(vertical = 4.dp).then(if (active) Modifier.zhishengCompactPanel() else Modifier)
                        .selectable(active, role = Role.RadioButton) { mode(index == 1) }
                        .semantics { contentDescription = action }
                        .heightIn(min = 44.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (active) calendarAccent else ZhishengTextSecondary,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        CalendarRule()
        val sundayFirst = weekStart == CalendarWeekStart.SUNDAY
        Row(Modifier.fillMaxWidth().toggleable(sundayFirst, role = Role.Switch) { enabled ->
            changeWeekStart(if (enabled) CalendarWeekStart.SUNDAY else CalendarWeekStart.MONDAY)
        }.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("周日作为一周的第一天", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ZhishengText)
            Switch(checked = sundayFirst, onCheckedChange = null)
        }
    }
}

@Composable
private fun CalendarGrid(month: YearMonth, grid: List<CalendarCell?>?, date: LocalDate, today: LocalDate, forecast: Map<LocalDate, DailyWeather>,
    weatherMode: Boolean, select: (LocalDate) -> Unit, weekStart: CalendarWeekStart) {
    val leading = weekStart.leadingDays(month)
    val accent = calendarAccent
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val density = LocalDensity.current
        val cellWidth = with(density) { (maxWidth / 7).toPx() }
        // Keep useful two-character lunar dates; longer festival names are shown in full in the agenda.
        val maxChars = with(density) { ((cellWidth - 7.dp.toPx()) / 11.sp.toPx()).toInt().coerceIn(0, 4) }
        val shape = RoundedCornerShape(if (isPhosphorVista) 12.dp else 3.dp)
        Column {
            repeat(6) { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    for (c in 0..6) {
                        val i = r * 7 + c
                        val n = i - leading + 1
                        val d = month.atDay(1).plusDays((n - 1).toLong())
                        if (d !in Almanac.first..Almanac.last) { Spacer(Modifier.weight(1f)); continue }
                        val inside = d.monthValue == month.monthValue
                        val cell = grid?.getOrNull(i)
                        val active = d == date
                        val fill = if (active) accent else Color.Transparent
                        val ink = when {
                            active -> ZhishengBg
                            today == d -> accent
                            inside -> ZhishengText
                            else -> ZhishengTextSecondary.copy(alpha = .68f)
                        }
                        val secondary = if (active) ink else if (cell?.term?.isNotEmpty() == true || cell?.shift != null) accent else ZhishengTextSecondary
                        val condition = forecast[d]?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }
                        val caption = cell?.let { it.shift ?: it.caption }.orEmpty()
                        val label = listOfNotNull(calendarStamp(d), calendarWeek(d), if (d == today) "今天" else null,
                            cell?.lunar, cell?.term?.takeIf(String::isNotBlank), cell?.festivals?.joinToString("、")?.takeIf(String::isNotBlank),
                            cell?.shift, if (weatherMode) calendarCondition(forecast[d]) else null).joinToString("，")
                        Column(Modifier.weight(1f).padding(vertical = 2.dp, horizontal = 1.dp).clip(shape).background(fill)
                            .then(if (today == d && !active) Modifier.border(1.dp, accent, shape) else Modifier)
                            .clickable(role = Role.Button) { select(d) }.semantics { contentDescription = label; selected = active }
                            .heightIn(min = 48.dp).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(d.dayOfMonth.toString(), color = ink, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                            if (weatherMode && condition != null) WeatherIcon(condition, Modifier.size(21.dp))
                            else {
                                val line = when {
                                    weatherMode -> if (forecast[d] != null) "预报" else ""
                                    caption.length <= maxChars -> caption
                                    maxChars < 2 -> if (cell != null && (cell.term.isNotBlank() || cell.festivals.isNotEmpty())) "节" else ""
                                    else -> cell?.lunar.orEmpty().takeIf { it.length <= maxChars }.orEmpty()
                                }
                                Text(line, color = secondary, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalendarAgenda(grid: List<CalendarCell?>?, select: (LocalDate) -> Unit) {
    val events = grid.orEmpty().filterNotNull().filter { it.term.isNotBlank() || it.festivals.isNotEmpty() }
    if (events.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("本月节气与节日", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ZhishengText)
        Column(Modifier.fillMaxWidth().zhishengPanel().padding(horizontal = 16.dp)) {
            events.forEachIndexed { i, event ->
                if (i != 0) CalendarRule()
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { select(event.date) }
                    .heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${event.date.dayOfMonth}日", Modifier.widthIn(min = 42.dp), style = MaterialTheme.typography.labelLarge, color = calendarAccent)
                    Text((listOf(event.term) + event.festivals).filter(String::isNotBlank).distinct().joinToString(" · "),
                        Modifier.weight(1f), color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
                    Text(calendarWeek(event.date), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun CalendarMonthPicker(initial: YearMonth, dismiss: () -> Unit, choose: (YearMonth) -> Unit) {
    var year by rememberSaveable { mutableIntStateOf(initial.year) }
    var pickYear by rememberSaveable { mutableStateOf(false) }
    WeatherOverlayDialog(dismiss) { modifier ->
        Column(modifier.zhishengDialogPanel().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (pickYear) "选择年份" else "选择年月", Modifier.weight(1f), color = ZhishengText,
                    style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = dismiss) { Text("取消", color = ZhishengTextSecondary) }
            }
            if (pickYear) {
                val years = (Almanac.first.year..Almanac.last.year).toList()
                val state = rememberLazyListState(initialFirstVisibleItemIndex = (year - Almanac.first.year - 2).coerceAtLeast(0))
                LazyColumn(Modifier.heightIn(max = 300.dp), state = state) {
                    items(years, key = { it }) { y ->
                        TextButton(onClick = { year = y; pickYear = false }, modifier = Modifier.fillMaxWidth()) {
                            Text("${y}年", color = if (y == year) calendarAccent else ZhishengText)
                        }
                    }
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        CalendarArrow(false, "上一年", year > Almanac.first.year) { year-- }
                        TextButton(onClick = { pickYear = true }) {
                            Text("${year}年", color = calendarAccent, style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.Default.ArrowDropDown, "选择年份", tint = calendarAccent)
                        }
                        CalendarArrow(true, "下一年", year < Almanac.last.year) { year++ }
                    }
                    CalendarRule()
                    repeat(4) { row ->
                        Row { repeat(3) { col ->
                            val month = YearMonth.of(year, row * 3 + col + 1)
                            TextButton(onClick = { choose(month) }, modifier = Modifier.weight(1f)) {
                                Text("${month.monthValue}月", color = if (month == initial) calendarAccent else ZhishengText)
                            }
                        } }
                    }
                }
            }
        }
    }
}
