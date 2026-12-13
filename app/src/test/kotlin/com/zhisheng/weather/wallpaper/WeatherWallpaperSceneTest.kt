package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.CurrentWeather
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.SkyPreviewMoment
import com.zhisheng.weather.ui.components.NaturalWeather
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class WeatherWallpaperSceneTest {
    private val now = Instant.parse("2026-06-21T12:00:00Z").toEpochMilli()
    private val city = City("测试城市", "测试区域", 0.0, 0.0, "wallpaper-fixture", street = "不可显示的街道123号")
    private val day = SkyPreviewMoment("日间", 35f, 14 * 60)
    private val night = SkyPreviewMoment("夜色", -24f, 22 * 60)
    private fun data(condition: WeatherCondition = WeatherCondition.RAIN, temperature: Double? = -24.0) = WeatherData(
        current = CurrentWeather(temperature = temperature, condition = condition), updateTime = now - 300_000,
        fetchedAt = now, utcOffsetSeconds = 0)

    @Test fun cachedReadingsUseTheChosenUnitAndRejectNonfiniteTemperatures() {
        assertEquals("-24°", buildWallpaperScene(data(), city, now, "c").temperatureText)
        assertEquals("-11°", buildWallpaperScene(data(), city, now, "f").temperatureText)
        for (temperature in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertNull(buildWallpaperScene(data(temperature = temperature), city, now, "c").temperatureText)
        }
    }

    @Test fun scrubbingMovesTheSkyWithoutChangingTheCachedWeather() {
        val daylight = buildWallpaperScene(data(), city, now, "c", day)
        val midnight = buildWallpaperScene(data(), city, now, "c", night)
        assertFalse(daylight.isNight)
        assertTrue(midnight.isNight)
        assertEquals(35f, daylight.solar!!.altitude, 0f)
        assertEquals(-24f, midnight.solar!!.altitude, 0f)
        assertTrue(daylight.state.daylight > midnight.state.daylight)
        assertEquals(NaturalWeather.RAIN, daylight.state.weather)
        assertEquals(daylight.condition, midnight.condition)
        assertEquals(daylight.temperatureText, midnight.temperatureText)
    }

    @Test fun aDemoRespondsToDayAndNightAndRemainsClearlyLabelled() {
        val daylight = demoWallpaperScene(day)
        val midnight = demoWallpaperScene(night)
        assertFalse(daylight.isNight)
        assertTrue(midnight.isNight)
        assertTrue(daylight.state.daylight > midnight.state.daylight)
        assertEquals("23°", midnight.temperatureText)
        assertTrue(daylight.statusLine.contains("示例"))
        assertTrue(midnight.statusLine.contains("示例"))
    }

    @Test fun unknownConditionsStayNeutralEvenWithCoordinatesAndTemperature() {
        for (condition in listOf(null, WeatherCondition.UNKNOWN)) {
            val scene = buildWallpaperScene(data().copy(current = CurrentWeather(temperature = -24.0,
                condition = condition)), city, now, "c", day)
            assertNull(scene.condition)
            assertEquals(NaturalWeather.NEUTRAL, scene.state.weather)
            assertEquals("-24°", scene.temperatureText)
        }
    }

    @Test fun textUsesTheObservationTimeAndNeverContainsTheLocation() {
        val weather = data()
        val scene = buildWallpaperScene(weather, city, now, "c")
        val observed = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(weather.updateTime!!))
        assertTrue(scene.statusLine.contains(observed))
        val text = listOf(scene.statusLine, scene.conditionLabel, scene.temperatureText).joinToString()
        assertFalse(text.contains(city.name))
        assertFalse(text.contains(city.street!!))
    }

    @Test fun missingTimezoneUsesTheRequestedInstantForTheFallbackDaylight() {
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val weather = data(WeatherCondition.CLEAR).copy(utcOffsetSeconds = null,
                daily = listOf(DailyWeather(now, sunrise = "07:00", sunset = "18:00")))
            val scene = buildWallpaperScene(weather, city.copy(latitude = Double.NaN), now, "c")
            assertNull(scene.solar)
            assertEquals(1f, scene.state.daylight, 0.001f)
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }
}
