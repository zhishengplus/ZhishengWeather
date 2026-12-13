package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class AutomaticWeatherFetchTest {
    @Test fun laterDatedSourceDoesNotReplaceDisplayedCurrentWithUnknownObservationTime() {
        val unknown = weather(SourcePref.XIAOMI).copy(updateTime = null)
        val dated = weather(SourcePref.NMC, 33.0)
        val result = WeatherQuality.combine(listOf(unknown, dated), city, false,
            System.currentTimeMillis(), preferredCurrentSource = "XIAOMI")
        assertEquals(unknown.current, result.current)
        assertNull(result.updateTime)
    }

    @Test fun dailyCoverageExtendsThroughDayFifteenWithoutReplacingPrimaryValues() {
        val now = System.currentTimeMillis()
        val today = cityDate(now, 28800)
        fun day(offset: Long, high: Double) = DailyWeather(today.plusDays(offset)
            .atStartOfDay(java.time.ZoneOffset.ofHours(8)).toInstant().toEpochMilli(), high = high)
        val base = weather(SourcePref.XIAOMI).copy(daily = listOf(day(0, 18.0), day(1, 19.0)))
        val donor = weather(SourcePref.OPEN_METEO).copy(daily = (-1L..15L).map { day(it, 30.0) })
        val result = completeDailyForecast(base, listOf(donor), now)
        assertEquals(15, result.daily.size)
        assertTrue(hasCompleteDailyForecast(result, now))
        assertEquals(listOf(18.0, 19.0) + List(13) { 30.0 }, result.daily.map { it.high })
        assertEquals("OPEN-METEO", result.blockSources["daily-supplement"])
    }

    @Test fun primaryCalendarUsesDonorLocalDateAndKeepsUnavailableDaysMissing() {
        val now = java.time.Instant.parse("2026-11-18T21:00:00Z").toEpochMilli()
        val today = cityDate(now, 28800)
        fun day(index: Long, hoursEast: Int) = DailyWeather(today.plusDays(index)
            .atStartOfDay(java.time.ZoneOffset.ofHours(hoursEast)).toInstant().toEpochMilli(), high = 19.0)
        val base = weather(SourcePref.XIAOMI).copy(daily = listOf(day(0, 8)))
        val donor = weather(SourcePref.OPEN_METEO).copy(utcOffsetSeconds = 32400, daily = listOf(day(2, 9), day(14, 9)))
        val result = completeDailyForecast(base, listOf(donor), now)
        assertEquals(listOf(day(0, 8), day(2, 8), day(14, 8)), result.daily)
        assertFalse(hasCompleteDailyForecast(result, now))
    }
    private val city = City("北京", "北京市", 39.9, 116.4, "weathercn:101010100", countryCode = "CN")
    private fun weather(source: SourcePref, temperature: Double = 18.0) = WeatherData(
        current = CurrentWeather(temperature), dataSource = source.en, updateTime = System.currentTimeMillis(),
        utcOffsetSeconds = 28800, blockSources = mapOf("current" to source.en))

    @Test fun usableCurrentIsPublishedWithoutWaitingForForecastOrSlowOptionalSources() = runBlocking {
        val first = CompletableDeferred<WeatherData>()
        val release = CompletableDeferred<Unit>()
        val result = async {
            collectAutomaticWeather(city, false, { source ->
                if (source == SourcePref.XIAOMI) weather(source)
                else { release.await(); WeatherData(error = "offline") }
            }, { release.await(); null }, onUpdate = { if (!first.isCompleted) first.complete(it) }, overseasHeadStartMs = 0)
        }
        val shown = withTimeout(1_500) { first.await() }
        assertEquals("XIAOMI", shown.dataSource)
        assertTrue(shown.daily.isEmpty())
        assertFalse(result.isCompleted)
        release.complete(Unit)
        assertEquals(shown.current, result.await().current)
    }

    @Test fun latePreferredProviderCannotChangeAlreadyDisplayedCurrentAndForecastValues() = runBlocking {
        val first = CompletableDeferred<WeatherData>()
        val release = CompletableDeferred<Unit>()
        val hour = HourlyWeather(System.currentTimeMillis() + 3_600_000, temperature = 19.0)
        val result = async {
            collectAutomaticWeather(city, false, { source -> when (source) {
                SourcePref.NMC -> weather(source).copy(hourly = listOf(hour))
                SourcePref.XIAOMI -> { release.await(); weather(source, 33.0).copy(hourly = listOf(hour.copy(temperature = 35.0, windSpeed = 8.0))) }
                else -> WeatherData(error = "offline")
            } }, { null }, onUpdate = { if (!first.isCompleted) first.complete(it) }, overseasHeadStartMs = 0)
        }
        val shown = withTimeout(1_500) { first.await() }
        assertEquals("NMC", shown.dataSource)
        release.complete(Unit)
        val final = result.await()
        assertEquals(shown.current, final.current)
        assertEquals(19.0, final.hourly.single().temperature!!, 0.0)
        assertEquals(8.0, final.hourly.single().windSpeed!!, 0.0)
    }

    @Test fun indexOnlyDonorArrivesAfterWeatherAndCannotReplaceCurrentOrWarnings() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val date = cityDate(System.currentTimeMillis(), 28800).toString()
        val warnings = listOf(AlertInfo("有效预警", expiresAt = System.currentTimeMillis() + 3_600_000))
        val result = async {
            collectAutomaticWeather(city, false, { source ->
                if (source == SourcePref.XIAOMI) weather(source).copy(alerts = warnings)
                else WeatherData(error = "offline")
            }, { release.await(); lifeIndicesData("WEATHERCN", listOf(LifeIndexExtra("运动指数", "wcn:yd", "较适宜", date)), date, "北京") },
                onUpdate = { first.complete(Unit) }, overseasHeadStartMs = 0)
        }
        withTimeout(1_500) { first.await() }
        release.complete(Unit)
        val data = result.await()
        assertEquals("XIAOMI", data.dataSource)
        assertEquals(warnings, data.alerts)
        assertEquals("WEATHERCN", data.moduleEvidence["indices"]?.source)
        assertEquals("较适宜", data.extraIndices.single().category)
    }

    @Test fun overseasWeatherStartsImmediatelyWithoutDomesticIndexOrNmcRequests() = runBlocking {
        val requested = java.util.Collections.synchronizedList(mutableListOf<SourcePref>())
        var indicesCalled = false
        val result = collectAutomaticWeather(city.copy(countryCode = "JP"), false, { source ->
            requested += source
            if (source == SourcePref.OPEN_METEO) weather(source) else WeatherData(error = "offline")
        }, { indicesCalled = true; null }, overseasHeadStartMs = 30_000)
        assertEquals("OPEN-METEO", result.dataSource)
        assertFalse(indicesCalled)
        assertEquals(setOf(SourcePref.OPEN_METEO, SourcePref.XIAOMI), requested.toSet())
    }

    @Test fun changingCityCancelsRemainingRequestsWithoutPublishingLateUpdates() = runBlocking {
        val shown = CompletableDeferred<Unit>()
        val optionalStarted = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var emissions = 0
        val job = launch {
            collectAutomaticWeather(city, false, { source ->
                if (source == SourcePref.XIAOMI) { optionalStarted.await(); weather(source) }
                else { optionalStarted.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) } }
            }, { null }, onUpdate = { emissions++; shown.complete(Unit) }, overseasHeadStartMs = 0)
        }
        withTimeout(1_500) { shown.await() }
        job.cancelAndJoin()
        withTimeout(1_500) { stopped.await() }
        assertEquals(1, emissions)
    }
}
