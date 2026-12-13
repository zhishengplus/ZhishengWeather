package com.zhisheng.weather.data.lunar

import com.nlf.calendar.Lunar
import com.nlf.calendar.Solar
import com.nlf.calendar.util.HolidayUtil
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal data class CalendarCell(val date: LocalDate, val lunar: String, val term: String,
    val festivals: List<String>, val shift: String?, val lunarDate: String, val year: String, val holiday: String?) {
    val caption: String get() = term.ifEmpty { festivals.firstOrNull() ?: lunar }
}
internal data class CalendarHour(val interval: String, val pillar: String, val deity: String, val luck: String)

enum class CalendarWeekStart(val day: DayOfWeek, val headers: String) {
    MONDAY(DayOfWeek.MONDAY, "一二三四五六日"),
    SUNDAY(DayOfWeek.SUNDAY, "日一二三四五六");

    fun leadingDays(month: YearMonth) = (month.atDay(1).dayOfWeek.value - day.value).mod(7)
}

internal data class CalendarDay(val date: LocalDate, val lunarDate: String, val year: String,
    val pillars: List<String>, val term: String, val nextTerm: String, val daysToTerm: Long,
    val festivals: List<String>, val holiday: String?, val yi: List<String>, val ji: List<String>,
    val traditions: List<Pair<String,String>>, val hours: List<CalendarHour>)

internal object Almanac {
    val first: LocalDate = LocalDate.of(1901, 1, 1)
    val last: LocalDate = LocalDate.of(2100, 12, 31)
    private const val SECT = 1
    private fun <K,V> recent(limit: Int) = object : LinkedHashMap<K,V>(limit + 1, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K,V>?) = size > limit
    }
    private val days = recent<LocalDate, CalendarDay>(9)
    private val months = recent<Pair<YearMonth, CalendarWeekStart>, List<CalendarCell?>>(6)
    private fun solar(d: LocalDate) = Solar.fromYmd(d.year, d.monthValue, d.dayOfMonth)
    private fun holiday(date: LocalDate) = if (date.year <= 2027) HolidayUtil.getHoliday(date.toString()) else null
    private fun festivals(s: Solar, l: Lunar) = (l.festivals + s.festivals).distinct()
    private val Lunar.fullLunarDate get() = monthInChinese + "月" + dayInChinese
    private val Lunar.zodiacYear get() = yearInGanZhi + " · " + yearShengXiao + "年"
    private fun holidayLabel(h: com.nlf.calendar.Holiday?) = h?.let { it.name + if (it.isWork) " · 调休上班" else " · 放假" }
    fun move(date: LocalDate, months: Long): LocalDate = date.plusMonths(months).coerceIn(first, last)

    @Synchronized fun month(month: YearMonth, weekStart: CalendarWeekStart = CalendarWeekStart.MONDAY): List<CalendarCell?> {
        require(month.year in first.year..last.year)
        val key = month to weekStart
        months[key]?.let { return it }
        val cells = MutableList<CalendarCell?>(weekStart.leadingDays(month)) { null }
        for (n in 1..month.lengthOfMonth()) {
            val d = month.atDay(n); val s = solar(d); val l = s.lunar
            val h = holiday(d)
            cells += CalendarCell(d, if (l.day == 1) l.monthInChinese + "月" else l.dayInChinese,
                l.jieQi, festivals(s, l), h?.let { if (it.isWork) "班" else "休" }, l.fullLunarDate, l.zodiacYear, holidayLabel(h))
        }
        while (cells.size % 7 != 0) cells += null
        return cells.toList().also { months[key] = it }
    }

    @Synchronized fun day(d: LocalDate): CalendarDay {
        require(d in first..last)
        days[d]?.let { return it }
        val s = solar(d); val l = s.lunar
        // wholeDay excludes the selected day even if the solar term begins later that day.
        val next = l.getNextJieQi(true)
        return CalendarDay(d, l.fullLunarDate, l.zodiacYear,
            listOf(l.yearInGanZhi + "年", l.monthInGanZhi + "月", l.dayInGanZhi + "日"),
            l.jieQi, next.name, ChronoUnit.DAYS.between(d, LocalDate.parse(next.solar.toYmd())),
            festivals(s, l), holidayLabel(holiday(d)),
            l.getDayYi(SECT).toList(), l.getDayJi(SECT).toList(), listOf(
                "值神" to (l.dayTianShen + " · " + l.dayTianShenType),
                "建除" to (l.zhiXing + "日"), "冲煞" to ("冲" + l.dayChongShengXiao + " · 煞" + l.daySha),
                "纳音" to l.dayNaYin, "吉神宜趋" to l.dayJiShen.joinToString("、"),
                "凶煞宜忌" to l.dayXiongSha.joinToString("、"), "彭祖百忌" to (l.pengZuGan + "；" + l.pengZuZhi),
                "方位" to ("喜神 " + l.dayPositionXiDesc + "　财神 " + l.dayPositionCaiDesc + "　福神 " + l.dayPositionFuDesc),
                "星宿" to (l.xiu + "宿 · " + l.gong + "方"), "九星" to l.dayNineStar.toString(),
                "月相" to l.yueXiang, "物候" to (l.hou + " · " + l.wuHou),
                "星座" to (s.xingZuo + "座")) + listOfNotNull(
                    l.shuJiu?.let { "数九" to it.toFullString() }, l.fu?.let { "三伏" to it.toFullString() }),
            // The two midnight segments belong to different days in the traditional reckoning.
            l.times.map { CalendarHour(it.minHm + "–" + it.maxHm, it.ganZhi, it.tianShen, it.tianShenLuck) }).also { days[d] = it }
    }
}
