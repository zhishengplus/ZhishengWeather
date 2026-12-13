package com.zhisheng.weather.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class VistaTemperatureScaleTest {
    @Test
    fun freezingAndWarmAnchorsKeepTheOriginalTemperatureInks() {
        assertColor(Color(0xFF7099AF), vistaTemperatureScale(0.0, light = true))
        assertColor(Color(0xFFD19A62), vistaTemperatureScale(25.0, light = true))
        assertColor(Color(0xFF8EBBD5), vistaTemperatureScale(0.0, light = false))
        assertColor(Color(0xFFE4B678), vistaTemperatureScale(25.0, light = false))
    }

    @Test
    fun extremesClampToTheEndInks() {
        listOf(true, false).forEach { light ->
            assertColor(vistaTemperatureScale(-15.0, light), vistaTemperatureScale(-40.0, light))
            assertColor(vistaTemperatureScale(34.0, light), vistaTemperatureScale(48.0, light))
            assertColor(vistaTemperatureScale(-15.0, light), vistaTemperatureScale(Double.NaN, light))
        }
    }

    @Test
    fun everyInkStaysVisibleOnTheGlassPageField() {
        // Middle stop of the window-sized field that glass panels sample (Surface.kt).
        val lightField = Color(0xFFE2F0F7)
        val darkField = Color(0xFF141F2B)
        (-20..40).forEach { celsius ->
            assertTrue("$celsius °C light ink", contrast(vistaTemperatureScale(celsius.toDouble(), true), lightField) >= 2.0)
            assertTrue("$celsius °C dark ink", contrast(vistaTemperatureScale(celsius.toDouble(), false), darkField) >= 4.5)
        }
    }

    private fun assertColor(expected: Color, actual: Color) {
        assertEquals(expected.red, actual.red, 0.004f)
        assertEquals(expected.green, actual.green, 0.004f)
        assertEquals(expected.blue, actual.blue, 0.004f)
    }

    private fun contrast(first: Color, second: Color): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val component = value.toDouble()
            return if (component <= 0.04045) component / 12.92 else ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
