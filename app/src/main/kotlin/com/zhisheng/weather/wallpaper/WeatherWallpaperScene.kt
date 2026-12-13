package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.AqiInfo
import com.zhisheng.weather.model.CurrentWeather
import com.zhisheng.weather.model.HourlyWeather
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.SkyPreviewMoment
import com.zhisheng.weather.ui.components.NaturalLightState
import com.zhisheng.weather.ui.components.NaturalWeather
import com.zhisheng.weather.ui.components.SolarSkyState
import com.zhisheng.weather.ui.components.naturalLightState
import com.zhisheng.weather.ui.components.solarSkyState
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

/** Everything the wallpaper renderer needs for one frame, computed once per cache read. */
internal data class WallpaperScene(
    val state: NaturalLightState,
    val solar: SolarSkyState?,
    val temperatureText: String?,
    val condition: WeatherCondition?,
    val conditionLabel: String,
    val statusLine: String,
    val isNight: Boolean,
    val readings: List<WallpaperReading> = emptyList(),
    val moon: WallpaperMoon? = null,
)

internal data class WallpaperReading(val key: String, val label: String, val value: String)
internal data class WallpaperMoon(val altitude: Float, val azimuth: Float, val fraction: Float, val angle: Float)

/**
 * Build a scene from cached weather. The moment override only moves the sun:
 * same weather, same temperature, seen at another time of day (used by the
 * in-app preview so the user can scrub through the day's sky).
 */
internal fun buildWallpaperScene(
    data: WeatherData,
    city: City,
    now: Long,
    tempUnit: String,
    moment: SkyPreviewMoment? = null,
): WallpaperScene {
    val solar = if (moment != null) {
        SolarSkyState(moment.altitude, if (moment.rising) 95f else 265f, moment.rising)
    } else {
        solarSkyState(city.latitude, city.longitude, now)
    }
    val minutes = if (moment != null) moment.minutes else
        data.utcOffsetSeconds?.let { Math.floorMod(now / 60_000L + it / 60L, 1440L).toInt() }
            ?: Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
    // A night icon in an older observation must not keep the wallpaper dark after sunrise.
    val night = solar?.altitude?.let { it < -4f } ?: (minutes < 360 || minutes >= 1140)
    val state = naturalLightState(data, night, minutes, now, solar)
    val celsius = data.current?.temperature
    val temperatureText = celsius?.takeIf { it.isFinite() }?.let {
        val shown = if (tempUnit == "f") it * 9.0 / 5.0 + 32.0 else it
        "${shown.roundToInt()}°"
    }
    val condition = data.current?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }
    val updated = data.updateTime?.let {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
    }
    val statusLine = if (updated == null) "最近天气 · 应用刷新后同步"
    else "最近天气 · $updated · 应用刷新后同步"
    return WallpaperScene(
        state = state,
        solar = solar,
        temperatureText = temperatureText,
        condition = condition,
        conditionLabel = condition?.label ?: "暂无近期天气",
        statusLine = statusLine,
        isNight = night,
        readings = wallpaperReadings(data, now),
        moon = if (moment != null || solar == null || solar.altitude > 8) null else runCatching {
            val instant = Instant.ofEpochMilli(now)
            val position = org.shredzone.commons.suncalc.MoonPosition.compute().on(instant).at(city.latitude, city.longitude).execute()
            val illumination = org.shredzone.commons.suncalc.MoonIllumination.compute().on(instant).execute()
            WallpaperMoon(position.trueAltitude.toFloat(), position.azimuth.toFloat(), illumination.fraction.toFloat(),
                (illumination.angle - position.parallacticAngle).toFloat())
        }.getOrNull(),
    )
}

/** A demo scene for the in-app preview when no weather cache exists yet. */
internal fun demoWallpaperScene(moment: SkyPreviewMoment? = null, tempUnit: String = "c"): WallpaperScene {
    val solar = moment?.let { SolarSkyState(it.altitude, if (it.rising) 95f else 265f, it.rising) }
        ?: SolarSkyState(35f, 130f, true)
    val night = solar.altitude < -4f
    val state = NaturalLightState(
        weather = NaturalWeather.CLEAR,
        daylight = solar.daylight,
        twilight = solar.warmth,
        intensity = 0.5f,
        cloud = 0.1f,
        wind = 0.1f,
        freezing = false,
        solar = solar,
    )
    return WallpaperScene(
        state = state,
        solar = solar,
        temperatureText = if (tempUnit == "f") "73°" else "23°",
        condition = if (night) WeatherCondition.CLEAR_NIGHT else WeatherCondition.CLEAR,
        conditionLabel = "晴",
        statusLine = "示例预览 · 打开应用刷新后显示真实天气",
        isNight = night,
        readings = listOf(WallpaperReading("humidity", "湿度", "58%"), WallpaperReading("precipitation", "降水概率", "10%"),
            WallpaperReading("aqi", "空气 AQI", "32"), WallpaperReading("wind", "风速", "6 km/h")),
    )
}

internal fun idleWallpaperScene(night: Boolean) = WallpaperScene(
    state = NaturalLightState(NaturalWeather.NEUTRAL, if (night) 0f else 1f, 0f, 0f, 0f, 0f, false),
    solar = null, temperatureText = null, condition = null, conditionLabel = "", statusLine = "", isNight = night,
)

/** Authored preview moments. These are only constructed by the gallery, never by the service. */
internal enum class WallpaperSample(val label: String, private val condition: WeatherCondition,
    private val moment: SkyPreviewMoment, private val celsius: Double, private val humidity: Double,
    private val cloud: Double, private val wind: Double, private val probability: Int) {
    ALPENGLOW("日照金山", WeatherCondition.PARTLY_CLOUDY, SkyPreviewMoment("晨曦", 3f, 385, true), 7.0, 51.0, 30.0, 5.0, 5),
    CLOUD("云隙晴光", WeatherCondition.PARTLY_CLOUDY, SkyPreviewMoment("日间", 37f, 810), 22.0, 57.0, 54.0, 12.0, 15),
    RAIN("湖上听雨", WeatherCondition.RAIN, SkyPreviewMoment("雨", 14f, 960), 11.0, 92.0, 95.0, 23.0, 90),
    SNOW("雪落群山", WeatherCondition.SNOW, SkyPreviewMoment("雪", 12f, 590, true), -4.0, 82.0, 88.0, 8.0, 80),
    MIST("山间晨雾", WeatherCondition.FOG, SkyPreviewMoment("雾", 6f, 425, true), 4.0, 98.0, 70.0, 2.0, 10),
    DUSK("晚霞映湖", WeatherCondition.PARTLY_CLOUDY, SkyPreviewMoment("晚霞", 7f, 1090), 16.0, 55.0, 43.0, 6.0, 10),
    NIGHT("月下星湖", WeatherCondition.CLEAR_NIGHT, SkyPreviewMoment("夜色", -26f, 1390), 2.0, 63.0, 0.0, 3.0, 0);

    fun scene(tempUnit: String): WallpaperScene {
        val data = WeatherData(current = CurrentWeather(temperature = celsius, condition = condition, humidity = humidity,
            cloudCover = cloud, windSpeed = wind, windDirectionDeg = 265.0),
            hourly = listOf(HourlyWeather(0L, precipProb = probability)), aqi = AqiInfo(32))
        val sample = buildWallpaperScene(data, City("", "", 0.0, 0.0, "wallpaper-sample"), 0L, tempUnit, moment)
        val sun = if (this == DUSK) sample.solar?.copy(azimuth = 200f) else sample.solar
        return sample.copy(state = sample.state.copy(solar = sun), solar = sun, statusLine = "示例预览",
            moon = if (this == NIGHT) WallpaperMoon(32f, 228f, .24f, -68f) else null)
    }
}

internal fun wallpaperReadings(data: WeatherData, now: Long): List<WallpaperReading> = buildList {
    data.current?.humidity?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let {
        add(WallpaperReading("humidity", "湿度", "${it.roundToInt()}%"))
    }
    data.hourly.filter { it.timeMillis in (now - 3_600_000L)..(now + 3_600_000L) }
        .minByOrNull { kotlin.math.abs(it.timeMillis - now) }?.precipProb?.takeIf { it in 0..100 }?.let {
            add(WallpaperReading("precipitation", "降水概率", "$it%"))
        }
    data.aqi?.let { aqi -> aqi.value?.takeIf { it >= 0 }?.let {
        val label = if (aqi.estimated) "估算 AQI" else com.zhisheng.weather.ui.Fmt.aqiStandardLabel(aqi.standard)?.let { "$it AQI" } ?: "空气 AQI"
        add(WallpaperReading("aqi", label, listOfNotNull("$it", aqi.level?.takeIf(String::isNotBlank)).joinToString(" · ")))
    } }
    data.current?.windSpeed?.takeIf { it.isFinite() && it >= 0 }?.let {
        add(WallpaperReading("wind", "风速", "${it.roundToInt()} km/h"))
    }
}
