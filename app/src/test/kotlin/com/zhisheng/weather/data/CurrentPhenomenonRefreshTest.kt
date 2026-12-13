package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.home.hourlyDisplaySequence
import org.junit.Assert.*
import org.junit.Test

class CurrentPhenomenonRefreshTest {
    private val observation = 1_800_000_000_000L
    private val unknown = CurrentWeather(temperature = -2.0, condition = WeatherCondition.UNKNOWN, weatherText = "天气现象暂缺")
    private val station = WeatherData(current = unknown, updateTime = observation, dataSource = "NMC")
    private val clear = CurrentWeather(temperature = 0.0, condition = WeatherCondition.CLEAR, weatherText = "晴")

    @Test fun sameObservationSurvivesReopeningAndKeepsItsSupplementAttribution() {
        val old = station.copy(current = clear, blockSources = mapOf("current-supplement" to "OPEN-METEO",
            "current-phenomenon" to "OPEN-METEO"))
        val refreshed = station.retainSameObservation(old)
        assertEquals(-2.0, refreshed.current!!.temperature!!, 0.0)
        assertEquals("晴", refreshed.current!!.weatherText)
        assertEquals("OPEN-METEO", refreshed.blockSources["current-supplement"])
        assertEquals("OPEN-METEO", refreshed.blockSources["current-phenomenon"])
        assertSame(station, station.retainSameObservation(old.copy(updateTime = observation - 60_000)))
        assertSame(station, station.retainSameObservation(old.copy(dataSource = "XIAOMI")))
    }

    @Test fun missingStationPhenomenonUsesContemporaneousCurrentModelWithDayPhase() {
        val model = OpenMeteoCurrent(time = observation / 1000, weather_code = 0, is_day = 0)
        fun merge(current: OpenMeteoCurrent) = WeatherRepository.mergeCurrentSupplement(station, OpenMeteoResult(current = current))
        assertEquals(WeatherCondition.CLEAR_NIGHT, merge(model).current!!.condition)
        assertEquals("OPEN-METEO", merge(model).blockSources["current-phenomenon"])
        assertEquals(-2.0, merge(model).current!!.temperature!!, 0.0)
        assertEquals(WeatherCondition.UNKNOWN, merge(model.copy(time = observation / 1000 - 3_601)).current!!.condition)
        assertEquals(WeatherCondition.UNKNOWN, merge(model.copy(weather_code = null)).current!!.condition)
        assertEquals(clear, WeatherRepository.mergeCurrentSupplement(station.copy(current = clear), OpenMeteoResult(current = model)).current)
    }

    @Test fun containingHourlyForecastIsIdentifiedAndNeverSubstitutesTemperatureOrPrecipitation() {
        val hour = HourlyWeather(observation, temperature = 4.0, condition = WeatherCondition.RAIN, precipProb = 78)
        val now = hourlyDisplaySequence(unknown, listOf(hour), observation + 20 * 60_000).single { it.isNow }
        assertTrue(now.forecastCondition)
        assertEquals(WeatherCondition.RAIN, now.weather.condition)
        assertEquals(-2.0, now.weather.temperature!!, 0.0)
        assertNull(now.weather.precipProb)
        assertNull(unknown.outlookWhenMissing(listOf(hour), observation - 1))
        assertNull(unknown.outlookWhenMissing(listOf(hour), observation + 3_600_000))
        assertNull(clear.outlookWhenMissing(listOf(hour), observation))
    }
}
