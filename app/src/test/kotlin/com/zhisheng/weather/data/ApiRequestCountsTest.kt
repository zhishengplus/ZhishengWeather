package com.zhisheng.weather.data

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ApiRequestCountsTest {
    private fun instant(value: String) = Instant.parse(value).toEpochMilli()

    @Test fun caiyunKeepsWeatherAndRadarSeparateAndDoesNotResetAtMonthBoundary() {
        val first = instant("2026-11-30T15:59:59Z")
        val counts = ApiRequestCounts(startedAt = first)
            .record(CountedApi.CAIYUN_WEATHER, first)
            .record(CountedApi.CAIYUN_RADAR, first + 1_000)
        assertEquals(2L, counts.caiyunTotal)
        assertEquals(1L, counts.caiyunWeather)
        assertEquals(1L, counts.caiyunRadar)
        assertTrue(counts.qweatherMonths.isEmpty())
    }

    @Test fun qweatherRollsAtChinaMonthBoundaryAndPreservesPreviousMonth() {
        val before = instant("2026-11-30T15:59:59Z")
        val counts = ApiRequestCounts().record(CountedApi.QWEATHER, before)
            .record(CountedApi.QWEATHER, before + 1_000)
        assertEquals(mapOf("2026-11" to 1L, "2026-12" to 1L), counts.qweatherMonths)
        assertEquals(0L, counts.caiyunTotal)
        assertEquals(0L, counts.qweatherMonths["2027-01"] ?: 0L)
    }

    @Test fun eachRetryIsAnotherObservation() {
        val now = instant("2026-11-10T00:00:00Z")
        val counts = ApiRequestCounts().record(CountedApi.QWEATHER, now)
            .record(CountedApi.QWEATHER, now)
        assertEquals(2L, counts.qweatherMonths["2026-11"])
    }

    @Test fun yearRolloverAndLeapDayUseCalendarMonths() {
        assertEquals("2027-01", ApiRequestCounts.monthAt(instant("2026-12-31T16:00:00Z")))
        assertEquals("2028-02", ApiRequestCounts.monthAt(instant("2028-02-29T15:59:59Z")))
        assertEquals("2028-03", ApiRequestCounts.monthAt(instant("2028-02-29T16:00:00Z")))
    }

    @Test fun encodeAndReopenPreservesAllCountersAndIncompleteFlag() {
        val counts = ApiRequestCounts(startedAt = 100L, caiyunWeather = 23, caiyunRadar = 4,
            qweatherMonths = mapOf("2026-10" to 90, "2026-11" to 3), incomplete = true)
        assertEquals(counts, ApiRequestCounts.decode(ApiRequestCounts.encode(counts)))
    }

    @Test fun countersSaturateRatherThanWrapNegative() {
        val counts = ApiRequestCounts(caiyunWeather = Long.MAX_VALUE, caiyunRadar = 1,
            qweatherMonths = mapOf("2026-11" to Long.MAX_VALUE))
            .record(CountedApi.CAIYUN_WEATHER, 0)
            .record(CountedApi.QWEATHER, instant("2026-11-10T00:00:00Z"))
        assertEquals(Long.MAX_VALUE, counts.caiyunTotal)
        assertEquals(Long.MAX_VALUE, counts.caiyunWeather)
        assertEquals(Long.MAX_VALUE, counts.qweatherMonths["2026-11"])
    }

    @Test fun corruptAndUnknownVersionRecordsAreRejected() {
        for (record in listOf("", "version=2", "version=1\nstartedAt=-1\ncaiyunWeather=0\ncaiyunRadar=0\nincomplete=false")) {
            try {
                ApiRequestCounts.decode(record.toByteArray())
                fail("Invalid record accepted")
            } catch (_: IllegalArgumentException) {
                // UI must mark recovery as incomplete instead of claiming an accurate zero.
            }
        }
    }
}
