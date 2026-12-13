package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.data.WallpaperComposition

import org.junit.Assert.*
import org.junit.Test

class WeatherWallpaperPolicyTest {
    @Test fun previouslySelectedPureSkySurvivesTheNewCompositionDefault() {
        assertEquals(WallpaperComposition.LAKE, WallpaperComposition.from(null, null))
        assertEquals(WallpaperComposition.SKY, WallpaperComposition.from(null, "hidden"))
        assertEquals(WallpaperComposition.LAKE, WallpaperComposition.from("lake", "hidden"))
        assertEquals(WallpaperComposition.SKY, WallpaperComposition.from("sky", "standard"))
    }
    @Test fun actualEngineRecreationKeepsUsageUntilTheLastEngineStops() {
        val registry = WallpaperEngineRegistry()
        val first = Any(); val replacement = Any()
        assertFalse(registry.active())
        registry.start(first); registry.start(first); registry.start(replacement)
        registry.stop(first); assertTrue(registry.active())
        registry.stop(replacement); assertFalse(registry.active())
        registry.stop(replacement); assertFalse(registry.active())
    }
    private val now = 20_000_000L

    @Test fun everyInactiveLifecycleCombinationStopsWork() {
        for (visible in listOf(false, true)) for (surface in listOf(false, true)) for (destroyed in listOf(false, true)) {
            assertEquals(visible && surface && !destroyed,
                WeatherWallpaperPolicy.canRun(visible, surface, destroyed))
        }
    }

    @Test fun missingOrFutureCacheNeverProducesWeather() {
        assertFalse(WeatherWallpaperPolicy.isFresh(0, now, now))
        assertFalse(WeatherWallpaperPolicy.isFresh(now + 1, now, now))
        assertFalse(WeatherWallpaperPolicy.isFresh(now, null, now))
        assertFalse(WeatherWallpaperPolicy.isFresh(now, now + 300_001, now))
    }

    @Test fun observationAgeCannotBeHiddenByRecentlySavedCache() {
        val boundary = now - WeatherWallpaperPolicy.MAX_OBSERVATION_AGE_MS
        assertTrue(WeatherWallpaperPolicy.isFresh(now, boundary, now))
        assertFalse(WeatherWallpaperPolicy.isFresh(now, boundary - 1, now))
        assertFalse(WeatherWallpaperPolicy.isFresh(boundary - 1, now, now))
    }

    @Test fun quietSkyUsesFewFramesAndKeepsLocalTimeAdvancingInPowerSave() {
        assertEquals(500L, WeatherWallpaperPolicy.frameDelay(true, false, true))
        assertEquals(100L, WeatherWallpaperPolicy.frameDelay(true, false, true, precipitation = true))
        assertEquals(1_000L, WeatherWallpaperPolicy.frameDelay(true, true, true))
        assertEquals(60_000L, WeatherWallpaperPolicy.frameDelay(false, false, true))
        assertEquals(1_000L, WeatherWallpaperPolicy.frameDelay(true, false, false))
    }
}
