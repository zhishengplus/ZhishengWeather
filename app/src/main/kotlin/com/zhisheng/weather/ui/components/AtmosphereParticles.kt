package com.zhisheng.weather.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Only these fields need to follow display frames. Cloud light and glass have separate budgets. */
internal val NaturalWeather.fastField: Boolean get() = when (this) {
    NaturalWeather.RAIN, NaturalWeather.STORM, NaturalWeather.SNOW, NaturalWeather.MIXED,
    NaturalWeather.ICE, NaturalWeather.WIND, NaturalWeather.DUST -> true
    else -> false
}

internal fun atmosphereFieldMask(x: Float, y: Float, scroll: Float, compact: Boolean): Float {
    if (!compact) return naturalParticleMask(x, y, scroll)
    return smoothNatural(y / .09f) * (1f - smoothNatural((y - .85f) / .15f)) *
        smoothNatural(x / .06f) * (1f - smoothNatural((x - .94f) / .06f)) *
        (.4f + .6f * smoothNatural((x - .18f) / .42f))
}

private fun wrap(value: Double) = (value - floor(value)).toFloat()

/** Same advection for natural and instrument views. Head-on wind opens outward across
 * the field, while wind from the side transports particles horizontally. */
internal fun airbornePosition(state: NaturalLightState, i: Int, depth: Float, phase: Double): Offset {
    val x0 = rainSeed(i, 3)
    val y0 = rainSeed(i, 17)
    val flow = airTravel(phase, state.gust)
    val wave = phase * 2 * PI * (2 + i % 3) + y0 * 13
    val sideways = state.windAcross + (x0 - .5f) * state.windDepth * .64f
    val x = wrap(x0 + (sideways * (7 + 12 * depth)).roundToInt() * flow +
        sin(wave) * (.008 + .016 * state.gust))
    val lift = (.5f - .5f * kotlin.math.cos(wave).toFloat()) * (.020f + .052f * depth)
    val y = if (state.weather == NaturalWeather.DUST) .30f + y0 * .46f - lift
        else .07f + .66f * wrap(y0 + flow * (state.windDepth * (2 + 4 * depth)).roundToInt() + lift)
    return Offset(x, y)
}

/** Screen-space motion samples the same periodic field on the home, terminal and compact city cards. */
internal fun DrawScope.drawAtmosphereParticles(state: NaturalLightState, palette: NaturalLightPalette,
    count: Int, phase: Double, gain: Float, scroll: Float, compact: Boolean = false) {
    if (gain < .002f) return
    val kind = state.weather
    if (count == 0) return
    val mixed = kind == NaturalWeather.MIXED
    if (kind == NaturalWeather.RAIN || kind == NaturalWeather.STORM || mixed) {
        drawNaturalRain(state, palette, if (mixed) count / 2 else count, phase, gain, scroll, compact)
        if (!mixed) return
    }
    if (mixed || kind == NaturalWeather.SNOW || kind == NaturalWeather.ICE) {
        drawWinterPrecipitation(state, palette, if (mixed) (count + 1) / 2 else count, phase, gain, scroll, compact)
        return
    }
    val width = size.width
    val height = minOf(size.height, 690.dp.toPx())
    val stars = kind == NaturalWeather.CLEAR || kind == NaturalWeather.CLOUDS
    if (!stars && kind != NaturalWeather.WIND && kind != NaturalWeather.DUST) return
    val starLight = if (stars) (state.solar?.let { 1f - smoothNatural((it.altitude + 14f) / 8f) }
        ?: (1f - state.daylight)) * (1f - state.cloud) * (1f - state.airExtinction * .74f) else 0f
    val angle = phase * 2 * PI
    val paletteDark = palette.base.red < .5f
    repeat(count) { i ->
        val depth = rainSeed(i, 19)
        val pos = if (stars) Offset(rainSeed(i, 3), rainSeed(i, 17) * .69f) else airbornePosition(state, i, depth, phase)
        val alpha = gain * atmosphereFieldMask(pos.x, pos.y, scroll, compact) * (.40f + .48f * depth)
        if (alpha < .006f) return@repeat
        val at = Offset(pos.x * width, pos.y * height)
        val tumble = sin(angle * (4 + i % 5) + i * 2.3).toFloat()
        if (stars) {
            val warm = rainSeed(i, 132) > .72f
            val starlight = lerp(palette.particle, if (warm) Color(0xFFFFDDAC) else Color(0xFFDAE9FF), .44f)
            val twinkle = .87f + .13f * tumble * (.32f + pos.y)
            val radius = (.45f + depth * depth * 1.06f).dp.toPx()
            drawCircle(starlight.copy(alpha = alpha * starLight * twinkle), radius, at)
            if (depth > .85f) drawCircle(starlight.copy(alpha = alpha * starLight * .14f), radius * 2.0f, at)
        } else if (kind == NaturalWeather.WIND) {
            // Edges turn bright/dark as a few light airborne specks tumble through the gust.
            val long = (.85f + depth * depth * 2.75f).dp.toPx()
            val short = long * (.13f + .24f * kotlin.math.abs(tumble))
            val fleck = if (tumble < 0f) palette.cloudShadow else if (paletteDark) Color(0xFFD0D4B6) else Color(0xFF817D65)
            rotate((angle * (2 + i % 4) * 180 / PI + i * 43).toFloat(), at) {
                drawOval(fleck.copy(alpha = alpha * .68f), at - Offset(long, short), Size(2 * long, 2 * short))
            }
        } else {
            val radius = (.42f + depth * depth * 1.12f).dp.toPx()
            val ochre = if (paletteDark) Color(0xFFD5B184) else Color(0xFF927C5F)
            drawOval(ochre.copy(alpha = alpha * .85f), at, Size(radius * 1.75f, radius))
            if (depth > .78f) drawLine(ochre.copy(alpha = alpha * .23f),
                at - Offset(radius * state.windAcross * 4f, -radius * tumble), at, radius * .68f, StrokeCap.Round)
        }
    }
}
