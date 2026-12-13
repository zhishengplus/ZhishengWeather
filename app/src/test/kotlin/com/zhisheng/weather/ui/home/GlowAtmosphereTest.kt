package com.zhisheng.weather.ui.home

import com.zhisheng.weather.model.GlowAtmosphereHour
import org.junit.Assert.*
import org.junit.Test

class GlowAtmosphereTest {
    @Test fun playbackTracksForecastLayersOnlyBetweenValidAdjacentHours() {
        val morning = GlowAtmosphereHour(0, 20.0, 40.0, 70.0, 12.0, 0.0)
        val later = GlowAtmosphereHour(3_600_000, 80.0, 60.0, 10.0, 2.0, 2.0)
        val hours = listOf(morning, later)
        assertEquals(morning, glowAtmosphereAt(hours, 0))
        assertEquals(50.0, glowAtmosphereAt(hours, 1_800_000)!!.lowCloud, .001)
        assertEquals(7.0, glowAtmosphereAt(hours, 1_800_000)!!.visibilityKm, .001)
        assertEquals(1.0, glowAtmosphereAt(hours, 1_800_000)!!.rainMm, .001)
        assertNull(glowAtmosphereAt(hours, -1))
        assertNull(glowAtmosphereAt(hours, 3_600_001))
        assertNull(glowAtmosphereAt(listOf(morning, later.copy(time = 7_200_000)), 3_600_000))
        assertNull(glowAtmosphereAt(null, 0))
    }
}
