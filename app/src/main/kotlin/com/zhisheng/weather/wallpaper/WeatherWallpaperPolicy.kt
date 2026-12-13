package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.ui.components.NaturalWeather

internal object WeatherWallpaperPolicy {
    const val CACHE_CHECK_MS = 60_000L
    const val MAX_OBSERVATION_AGE_MS = 3 * 60 * 60_000L
    const val FRAME_MS = 100L // At most 10 fps; no sensors, wake locks or network.
    const val SKY_CHECK_MS = 10_000L
    const val WEATHER_REFRESH_MS = 60 * 60_000L

    fun canRun(visible: Boolean, surfaceReady: Boolean, destroyed: Boolean): Boolean =
        visible && surfaceReady && !destroyed

    fun isFresh(savedAt: Long, observedAt: Long?, now: Long): Boolean =
        savedAt > 0 && now >= savedAt && now - savedAt <= MAX_OBSERVATION_AGE_MS &&
            observedAt != null && observedAt > 0 &&
            observedAt <= now + 5 * 60_000L && now - observedAt <= MAX_OBSERVATION_AGE_MS

    fun frameDelay(interactive: Boolean, powerSave: Boolean, hasWeather: Boolean, precipitation: Boolean = false,
        animate: Boolean = true): Long =
        if (!interactive) CACHE_CHECK_MS else if (!animate) SKY_CHECK_MS else if (powerSave || !hasWeather) 1_000L
        else if (precipitation) FRAME_MS else 500L
}

internal fun NaturalWeather?.hasWallpaperPrecipitation() = when (this) {
    NaturalWeather.RAIN, NaturalWeather.STORM, NaturalWeather.SNOW, NaturalWeather.MIXED, NaturalWeather.ICE -> true
    else -> false
}
