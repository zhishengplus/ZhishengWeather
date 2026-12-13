package com.zhisheng.weather.wallpaper

import com.zhisheng.weather.ui.components.NaturalWeather
import com.zhisheng.weather.ui.components.smoothNatural
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The same incident light colours the sky, snow line, cloud tops and their reflections. */
internal class WallpaperAtmosphere(
    val colors: IntArray, val light: Int, val lightX: Float, val lightY: Float,
    val direct: Float, val night: Float, val warmth: Float, val veil: Float,
    val rockShadow: Int, val rockLight: Int, val sunlitRock: Int,
    val lakeFar: Int, val lakeNear: Int, val cloudShadow: Int, val cloudLight: Int,
)

private val altitudeStops = floatArrayOf(-24f, -14f, -8f, -4f, 0f, 6f, 18f, 55f)
private val clearSky = arrayOf(
    longArrayOf(0xFF03091C, 0xFF0A1834, 0xFF152E50, 0xFF29435F, 0xFF384F69),
    longArrayOf(0xFF0C163A, 0xFF1B2E56, 0xFF384B72, 0xFF675F80, 0xFF897B91),
    longArrayOf(0xFF182754, 0xFF354E83, 0xFF707DA5, 0xFFB69BB4, 0xFFE3B8B8),
    longArrayOf(0xFF202D59, 0xFF4F6091, 0xFF9785A3, 0xFFDEA1A3, 0xFFFFCCAB),
    longArrayOf(0xFF203F68, 0xFF537799, 0xFFAA9EB0, 0xFFEEAA95, 0xFFFFD3A0),
    longArrayOf(0xFF225681, 0xFF4C83A2, 0xFF8BABB9, 0xFFDFC0A8, 0xFFFFDFAD),
    longArrayOf(0xFF175488, 0xFF428DB5, 0xFF82B9D1, 0xFFB1D2D8, 0xFFDCE8DE),
    longArrayOf(0xFF114981, 0xFF3685B5, 0xFF74B6D7, 0xFFADCFDF, 0xFFD7E7E8),
)

internal fun wallpaperAtmosphere(scene: WallpaperScene): WallpaperAtmosphere {
    val altitude = scene.solar?.altitude ?: if (scene.isNight) -24f else 32f
    val hi = altitudeStops.indexOfFirst { it >= altitude }.let { if (it < 0) altitudeStops.lastIndex else it }
    val lo = (hi - 1).coerceAtLeast(0)
    val mix = if (lo == hi) 0f else smoothNatural((altitude - altitudeStops[lo]) / (altitudeStops[hi] - altitudeStops[lo]))
    val day = smoothNatural((altitude + 11f) / 25f)
    val state = scene.state
    val veil = when (state.weather) {
        NaturalWeather.FOG -> .94f
        NaturalWeather.HAZE -> .72f
        NaturalWeather.DUST -> .86f
        NaturalWeather.STORM -> .98f
        NaturalWeather.OVERCAST, NaturalWeather.RAIN, NaturalWeather.MIXED, NaturalWeather.ICE -> .42f + state.cloud * .54f
        NaturalWeather.SNOW -> .86f
        NaturalWeather.CLOUDS -> state.cloud * .27f
        else -> 0f
    }
    val (ceiling, horizon) = when (state.weather) {
        NaturalWeather.STORM -> 0xFF1E3143 to 0xFF8FABB0
        NaturalWeather.RAIN, NaturalWeather.MIXED, NaturalWeather.ICE -> 0xFF314E60 to 0xFFB1C7C6
        NaturalWeather.SNOW -> 0xFF8496AE to 0xFFE4E7EC
        NaturalWeather.FOG -> 0xFF849BA8 to 0xFFD7DCD8
        NaturalWeather.DUST -> 0xFF89796C to 0xFFDDC49A
        NaturalWeather.HAZE -> 0xFF87949D to 0xFFDDD2BC
        else -> 0xFF506B84 to 0xFFCBD8D7
    }
    val top = mixWallpaperColor(0xFF091220.toInt(), ceiling.toInt(), day)
    val bottom = mixWallpaperColor(0xFF243345.toInt(), horizon.toInt(), day)
    val warmth = (scene.solar?.warmth ?: 0f) * (1f - veil * .9f)
    val dusk = scene.solar?.rising == false
    val colors = IntArray(5) { i ->
        val base = mixWallpaperColor(clearSky[lo][i].toInt(), clearSky[hi][i].toInt(), mix)
        val rim = (i / 4f).let { it * it } * warmth * if (dusk) .54f else .26f
        val warmSky = mixWallpaperColor(base, if (dusk) 0xFFFF915F.toInt() else 0xFFFFBEBE.toInt(), rim)
        mixWallpaperColor(warmSky, mixWallpaperColor(top, bottom, i / 4f), veil)
    }
    val azimuth = Math.toRadians((scene.solar?.azimuth ?: 140f).toDouble())
    val direct = smoothNatural((altitude + 1.5f) / 4.5f) * (1f - state.cloud * .73f) * (1f - veil)
    val light = mixWallpaperColor(0xFFFFF6D9.toInt(), if (dusk) 0xFFFFB26E.toInt() else 0xFFFFCCC0.toInt(), warmth)
    val stone = mixWallpaperColor(0xFF738FA9.toInt(), 0xFFD5E4E5.toInt(), day)
    val shadow = mixWallpaperColor(0xFF080F22.toInt(), 0xFF17363F.toInt(), day)
    // The air between the viewer and the shore also lifts the darkest parts of the rock.
    val rockShadow = mixWallpaperColor(shadow, colors.last(), veil * if (state.weather == NaturalWeather.FOG) .63f else .12f)
    val rockLight = mixWallpaperColor(mixWallpaperColor(mixWallpaperColor(0xFF384E70.toInt(), stone, day),
        0xFF7182AD.toInt(), warmth * .59f), colors.last(), veil * .54f)
    val sunlit = if (dusk) 0xFFFFA575.toInt() else 0xFFFFCE8D.toInt()
    val lakeFar = mixWallpaperColor(rockShadow, colors.last(), .36f + veil * .20f)
    val lakeNear = mixWallpaperColor(mixWallpaperColor(0xFF071224.toInt(), 0xFF17414D.toInt(), day), rockShadow, veil * .42f)
    val night = 1f - smoothNatural((altitude + 15f) / 12f)
    val cloudShadow = mixWallpaperColor(mixWallpaperColor(0xFF0C172E.toInt(), 0xFF354D67.toInt(), day), 0xFF855C77.toInt(), warmth * .48f)
    val openLight = mixWallpaperColor(mixWallpaperColor(colors[2], 0xFFFAF7EA.toInt(), day * .97f), sunlit, warmth * .93f)
    val cloudLight = mixWallpaperColor(openLight, colors[3], veil * .77f)
    return WallpaperAtmosphere(colors, light, .5f - sin(azimuth).toFloat() * .32f,
        .91f - sin(Math.toRadians(altitude.coerceIn(-12f, 90f).toDouble())).toFloat() * .73f,
        direct, night, warmth, veil, rockShadow, rockLight, sunlit, lakeFar, lakeNear, cloudShadow, cloudLight)
}

private val linear = DoubleArray(256) { (it / 255.0).pow(2.2) }

/** Linear-light interpolation keeps short twilight transitions free of grey bands. */
internal fun mixWallpaperColor(a: Int, b: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val x = linear[(a ushr shift) and 255]
        val y = linear[(b ushr shift) and 255]
        return ((x + (y - x) * f).coerceAtLeast(0.0).pow(1 / 2.2) * 255).roundToInt().coerceIn(0, 255)
    }
    return (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

internal fun wallpaperAlpha(color: Int, opacity: Float): Int =
    (color and 0x00FFFFFF) or ((opacity.coerceIn(0f, 1f) * 255).roundToInt() shl 24)
