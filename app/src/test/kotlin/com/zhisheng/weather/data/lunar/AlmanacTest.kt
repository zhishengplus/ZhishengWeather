package com.zhisheng.weather.data.lunar

import com.zhisheng.weather.data.LunarCalendar
import com.zhisheng.weather.ui.calendarHours
import com.zhisheng.weather.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class AlmanacTest {
    @Test fun lunarAndWidgetAgreeOnSpringFestivalLeapMonthAndNewYearsEve() {
        for ((key, expected) in listOf("2026-02-17" to "正月初一", "2025-07-25" to "闰六月初一",
            "2026-09-25" to "八月十五", "2033-12-22" to "闰冬月初一")) {
            val d = LocalDate.parse(key)
            assertEquals(expected, Almanac.day(d).lunarDate)
            assertEquals(expected, LunarCalendar.dayLabel(d))
        }
        assertTrue("除夕" in Almanac.day(LocalDate.parse("2026-02-16")).festivals)
    }
    @Test fun winterSolsticeAndNextTermUseDifferentCalendarDays() {
        val d = Almanac.day(LocalDate.parse("2026-11-07"))
        assertEquals("立冬",d.term); assertEquals("小雪",d.nextTerm); assertEquals(15L,d.daysToTerm)
        assertEquals("冬至",Almanac.day(LocalDate.parse("2026-12-22")).term)
        assertTrue(d.yi.isNotEmpty()); assertEquals(13,d.hours.size)
        assertTrue(d.hours.first().interval.startsWith("00:00")); assertTrue(d.hours.last().interval.endsWith("23:59"))
        assertTrue(d.hours.all { it.pillar.isNotBlank() && it.deity.isNotBlank() && it.luck.isNotBlank() })
    }
    @Test fun monthSelectionSummaryMatchesDayDetailAcrossNewYearLeapMonthsAndShiftDays() {
        for (iso in listOf("2026-02-16", "2026-02-17", "2025-07-25", "2026-10-10", "2026-11-07")) {
            val date = LocalDate.parse(iso)
            val cell = Almanac.month(YearMonth.from(date)).filterNotNull().first { it.date == date }
            val day = Almanac.day(date)
            assertEquals(day.lunarDate, cell.lunarDate)
            assertEquals(day.year, cell.year)
            assertEquals(day.holiday, cell.holiday)
            assertEquals(day.term, cell.term)
            assertEquals(day.festivals, cell.festivals)
        }
    }
    @Test fun monthStartsMondayHasNoLostDatesEvenAtBoundaries() {
        for (m in listOf(YearMonth.of(2024,2), YearMonth.of(2026,11),YearMonth.of(2021,2),
            YearMonth.from(Almanac.first), YearMonth.from(Almanac.last))) {
            val grid = Almanac.month(m)
            assertEquals(0,grid.size % 7); assertEquals(m.atDay(1).dayOfWeek.value - 1, grid.indexOfFirst { it != null })
            assertEquals((1..m.lengthOfMonth()).map(m::atDay),grid.filterNotNull().map { it.date })
        }
        assertEquals(Almanac.last, Almanac.move(Almanac.last,1)); assertEquals(Almanac.first,Almanac.move(Almanac.first,-1))
        assertEquals(LocalDate.parse("2024-02-29"),Almanac.move(LocalDate.parse("2024-01-31"),1))
    }
    @Test fun publishedHolidayArrangementsAreNotExtrapolated() {
        fun shift(d: String): String? { val date=LocalDate.parse(d);return Almanac.month(YearMonth.from(date)).filterNotNull().first{it.date==date}.shift }
        assertEquals("班",shift("2026-10-10"));assertEquals("休",shift("2026-10-01"))
        assertEquals("班",shift("2027-10-09"));assertNull(shift("2028-10-09"))
    }
    @Test fun changingWeekStartKeepsLunarDatesAndRealWeekdaysTogether() {
        val november = YearMonth.of(2026, 11)
        assertEquals(0, CalendarWeekStart.SUNDAY.leadingDays(november))
        assertEquals(6, CalendarWeekStart.MONDAY.leadingDays(november))
        for (month in listOf(november, YearMonth.of(2024, 2), YearMonth.from(Almanac.first), YearMonth.from(Almanac.last))) {
            val monday = Almanac.month(month)
            val sunday = Almanac.month(month, CalendarWeekStart.SUNDAY)
            assertEquals(monday.filterNotNull(), sunday.filterNotNull())
            assertEquals(0, sunday.size % 7)
            sunday.forEachIndexed { i, cell ->
                if (cell != null) assertEquals(cell.date.dayOfWeek, DayOfWeek.SUNDAY.plus((i % 7).toLong()))
            }
            assertEquals(monday, Almanac.month(month))
        }
    }
    @Test fun weatherIsMatchedUsingCityMidnightNotDeviceDayOrListPosition() {
        val a=Instant.parse("2026-11-07T15:00:00Z").toEpochMilli()
        val h=HourlyWeather(a,6.0); val h2=h.copy(timeMillis=a+3600000)
        val w=WeatherData(utcOffsetSeconds=8*3600,hourly=listOf(h2,h,h2))
        assertEquals(listOf(h),calendarHours(w,LocalDate.parse("2026-11-07")))
        assertEquals(listOf(h2),calendarHours(w,LocalDate.parse("2026-11-08")))
        assertTrue(calendarHours(null,LocalDate.parse("2026-11-07")).isEmpty())
    }
}
