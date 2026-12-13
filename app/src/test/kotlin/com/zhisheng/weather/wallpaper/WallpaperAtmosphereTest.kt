package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.SkyPreviewMoment
import com.zhisheng.weather.ui.components.NaturalWeather
import org.junit.Assert.*
import org.junit.Test

class WallpaperAtmosphereTest {
    private fun scene(altitude: Float) = demoWallpaperScene(SkyPreviewMoment("fixture", altitude, 420, rising = true))
    private fun brightness(color: Int) = ((color ushr 16) and 255) + ((color ushr 8) and 255) + (color and 255)

    @Test fun horizonRemainsLighterThanZenithAndNightCloudsNeverUseDaytimeGrey() {
        for (altitude in listOf(-24f, -14f, -8f, -4f, 0f, 6f, 18f, 55f)) {
            val sky = wallpaperAtmosphere(scene(altitude))
            assertTrue(brightness(sky.colors.last()) > brightness(sky.colors.first()))
            assertTrue(sky.colors.all { it ushr 24 == 255 })
        }
        fun fog(altitude: Float) = scene(altitude).let {
            wallpaperAtmosphere(it.copy(state = it.state.copy(weather = NaturalWeather.FOG, cloud = 1f)))
        }
        assertTrue(brightness(fog(-24f).colors.last()) < brightness(fog(35f).colors.first()))
    }

    @Test fun sunlightMovesAcrossTheSkyAndShortTimeStepsKeepTheColourContinuous() {
        val dawn = wallpaperAtmosphere(scene(0f))
        val duskScene = scene(0f).let { it.copy(solar = it.solar!!.copy(azimuth = 265f, rising = false)) }
        assertTrue(dawn.lightX < wallpaperAtmosphere(duskScene).lightX)
        for (altitude in listOf(-14f, -8f, -4f, 0f, 6f, 18f, 35f)) {
            val a = wallpaperAtmosphere(scene(altitude)).colors
            val b = wallpaperAtmosphere(scene(altitude + .01f)).colors
            for (i in a.indices) for (shift in listOf(0, 8, 16)) {
                assertTrue(kotlin.math.abs(((a[i] ushr shift) and 255) - ((b[i] ushr shift) and 255)) <= 2)
            }
        }
    }

    @Test fun optionalReadingsKeepMissingValuesMissingAndDoNotInventRainProbability() {
        val now = 1_800_000_000_000L
        val weather = WeatherData(current = CurrentWeather(humidity = 58.0, windSpeed = 6.0, precipMm = 0.0),
            hourly = listOf(HourlyWeather(now - 7_200_000, precipProb = 90), HourlyWeather(now + 600_000, precipProb = 20)),
            aqi = AqiInfo(42, level = "优", standard = "中国", estimated = true))
        val readings = wallpaperReadings(weather, now)
        assertEquals("20%", readings.single { it.key == "precipitation" }.value)
        assertTrue(readings.single { it.key == "aqi" }.label.contains("估算"))
        assertFalse(wallpaperReadings(weather.copy(hourly = emptyList()), now).any { it.key == "precipitation" })
        assertTrue(wallpaperReadings(WeatherData(current = CurrentWeather(humidity = Double.NaN)), now).isEmpty())
    }

    @Test fun oldNightObservationDoesNotOverrideTheSunAtTheRequestedLocation() {
        val now = java.time.Instant.parse("2026-06-21T12:00:00Z").toEpochMilli()
        val result = buildWallpaperScene(WeatherData(current = CurrentWeather(condition = WeatherCondition.CLEAR_NIGHT)),
            City("测试", "", 0.0, 0.0, "fixture"), now, "c")
        assertFalse(result.isNight)
        assertTrue(result.solar!!.altitude > 0)
    }
}
