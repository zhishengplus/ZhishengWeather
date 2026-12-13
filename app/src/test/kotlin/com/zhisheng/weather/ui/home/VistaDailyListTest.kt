package com.zhisheng.weather.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VistaDailyListTest {
    @Test
    fun onlyLikelyPrecipitationEarnsARowLabel() {
        assertNull(vistaLikelyChance(null))
        assertNull(vistaLikelyChance(0))
        assertNull(vistaLikelyChance(29))
        assertEquals(30, vistaLikelyChance(30))
        assertEquals(100, vistaLikelyChance(100))
        assertNull(vistaLikelyChance(101))
        assertNull(vistaLikelyChance(-5))
    }
}
