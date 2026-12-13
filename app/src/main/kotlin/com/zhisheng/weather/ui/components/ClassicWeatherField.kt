package com.zhisheng.weather.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.model.ThermalModifier
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun classicWeatherMarks(state: NaturalLightState, level: AmbienceLevel): Int {
    if (level == AmbienceLevel.OFF ||
        (state.weather == NaturalWeather.NEUTRAL && state.thermal == ThermalModifier.NONE)) return 0
    val base = when (state.weather) {
        NaturalWeather.RAIN, NaturalWeather.STORM -> 36
        NaturalWeather.SNOW, NaturalWeather.MIXED, NaturalWeather.ICE, NaturalWeather.DUST -> 28
        NaturalWeather.CLEAR, NaturalWeather.CLOUDS -> 14
        NaturalWeather.NEUTRAL -> 12
        else -> 18
    }
    val gain = when (level) { AmbienceLevel.OFF -> 0f; AmbienceLevel.SUBTLE -> .5f; AmbienceLevel.VIVID -> .75f; AmbienceLevel.INTENSE -> 1f }
    return (base * gain).toInt().coerceIn(1, 40)
}

/** A phosphor instrument field. Mark position encodes wind or precipitation; the terminal
 * keeps its own ink, square pixels and scope traces throughout a city transition. */
@Composable
internal fun ClassicWeatherField(frame: () -> NaturalSkyFrame, level: AmbienceLevel,
    active: Boolean, parallax: () -> Float, particles: State<Double>, clock: State<Double>, stormClock: State<Double>) {
    val chrome = LocalZhishengPalette.current
    val quality = LocalSkyRenderQuality.current
    val budget = LocalSkyRenderBudget.current ?: quality
    val preview = LocalNaturalPreviewPhase.current
    val held = remember { doubleArrayOf(.173, .173) }
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val trace = Path()
        val height = minOf(size.height * .72f, 410.dp.toPx())
        val w = size.width
        val cell = 12.dp.toPx()
        onDrawBehind {
            val scene = frame()
            val scroll = (parallax() / density).coerceAtLeast(0f)
            val strength = when (level) {
                AmbienceLevel.OFF -> 0f
                AmbienceLevel.SUBTLE -> .52f
                AmbienceLevel.VIVID -> .76f
                AmbienceLevel.INTENSE -> 1f
            }
            val gain = strength * (1f - smoothNatural(scroll / 360f))
            if (gain < .002f) return@onDrawBehind
            val running = active && quality != SkyRenderQuality.STATIC
            val time = preview ?: if (running) clock.value.also { held[0] = it } else held[0]
            val fast = scene.exposures.any { it.state.hasFastMotion }
            val fall = preview ?: if (running && fast) particles.value.also { held[1] = it } else held[1]
            val signal = scene.exposures.sumOf {
                if (classicWeatherMarks(it.state, level) > 0) it.opacity.toDouble() else 0.0
            }.toFloat()
            if (signal < .002f) return@onDrawBehind
            // A broken graticule tapers toward the temperature column. Bright ticks are
            // confined to the outside rail; no invented station measurements or readings.
            val rail = w - 8.dp.toPx()
            val top = height * .14f
            val span = height * .67f
            val scopeX = w * .79f
            val scopeY = height * .31f
            val radius = minOf(w * .17f, 62.dp.toPx())
            val bounds = Offset(scopeX - radius, scopeY - radius)
            val diameter = Size(radius * 2, radius * 2)
            for (quadrant in 0..3) drawArc(chrome.cyan.copy(alpha = gain * signal * .21f),
                quadrant * 90f + 18f, 39f, false, bounds, diameter, style = Stroke(.65.dp.toPx()))
            val sweep = (time * 360.0 * 3).toFloat()
            drawArc(chrome.mint.copy(alpha = gain * signal * .43f), sweep, 13f, false,
                bounds, diameter, style = Stroke(1.25.dp.toPx()))
            val rows = (span / cell).toInt()
            for (row in 0..rows) {
                val y = top + row * cell
                val major = row % 4 == 0
                val ink = chrome.cyan.copy(alpha = gain * signal * (if (major) .31f else .16f))
                drawLine(ink, Offset(rail - (if (major) 8.dp else 3.dp).toPx(), y), Offset(rail, y), .8.dp.toPx())
                if (major) {
                    var x = rail - cell * 2
                    while (x > w * .54f) {
                        drawRect(ink.copy(alpha = gain * signal * .13f), Offset(x, y), Size(1.dp.toPx(), 1.dp.toPx()))
                        x -= cell * 2
                    }
                }
            }
            val thunder = presentedThunder(scene)
            if (thunder > .001f && (running || preview != null))
                drawStormDischarge(preview ?: stormClock.value, gain * thunder, chrome.cyan, terminal = true)
            for ((state, opacity) in scene.exposures) {
                val alpha = gain * opacity
                val count = (classicWeatherMarks(state, level) * budget.particleScale).toInt()
                if (count <= 0) continue
                val wet = state.weather == NaturalWeather.RAIN || state.weather == NaturalWeather.STORM ||
                    state.weather == NaturalWeather.MIXED
                if (wet) {
                    val countRain = if (state.weather == NaturalWeather.MIXED) count / 2 else count
                    drawTerminalRain(state, chrome.cyan, chrome.mint, countRain, fall, alpha, scroll)
                }
                if (!wet || state.weather == NaturalWeather.MIXED) {
                    if (state.weather.fastField || state.daylight < .5f) {
                        val local = if (state.weather == NaturalWeather.MIXED) state.copy(weather = NaturalWeather.SNOW) else state
                        if (local.weather == NaturalWeather.SNOW || local.weather == NaturalWeather.ICE)
                            drawWinterPrecipitation(local, scene.palette, if (wet) count / 2 else count,
                                fall, alpha, scroll, compact = false, terminal = true)
                        else drawTerminalScatter(local, chrome.cyan, chrome.orange, if (wet) count / 2 else count,
                            if (local.weather.fastField) fall else time, alpha, scroll)
                    }
                }
                val haze = state.weather == NaturalWeather.FOG || state.weather == NaturalWeather.HAZE ||
                    state.weather == NaturalWeather.DUST
                if (state.cloud > .01f || haze) {
                    val dust = state.weather == NaturalWeather.DUST
                    val fog = state.weather == NaturalWeather.FOG
                    val lineCount = if (haze) 2 + (state.airExtinction * 5f).roundToInt() else 3
                    val hue = if (dust || state.weather == NaturalWeather.HAZE) chrome.orange else chrome.cyan
                    val phase = time * 2 * PI
                    for (line in 0 until lineCount) {
                        trace.rewind()
                        for (i in 0..32) {
                            val t = i / 32f
                            val x = w * (.48f + .495f * t)
                            val envelope = sin(t * PI).toFloat()
                            val wave = sin(t * (if (dust) 12 else 8) - phase * state.windAcross + line * .55).toFloat() +
                                .32f * sin(t * 25.0 - phase + line * .4).toFloat()
                            val baseY = if (haze) .33f + line * (if (fog) .030f else .019f) else .23f + line * .036f
                            val y = height * baseY + wave * envelope *
                                (if (dust) 9f else if (fog) 4f else if (haze) 1.2f else 8f) * density
                            if (i == 0) trace.moveTo(x, y) else trace.lineTo(x, y)
                        }
                        drawPath(trace, hue.copy(alpha = alpha * (if (haze) .14f else .20f)),
                            style = Stroke(.7.dp.toPx()))
                    }
                }
                if (state.weather == NaturalWeather.CLEAR || state.thermal != ThermalModifier.NONE) {
                    val accent = if (state.thermal == ThermalModifier.HOT) chrome.orange else chrome.cyan
                    val y = height * (.22f + (1f - state.daylight) * .23f)
                    drawLine(accent.copy(alpha = alpha * .52f), Offset(rail - 13.dp.toPx(), y),
                        Offset(rail, y), 1.3.dp.toPx())
                    if (state.thermal != ThermalModifier.NONE) {
                        val hot = state.thermal == ThermalModifier.HOT
                        for (i in 0..13) {
                            val t = i / 13f
                            val envelope = sin(t * PI).toFloat()
                            val flicker = if (hot) sin(time * 12 * PI + t * 11).toFloat() else 0f
                            val amplitude = if (hot) .44f + .23f * flicker else .25f + .40f * state.frost
                            val x = rail - (16 + i * 3).dp.toPx()
                            val dy = envelope * amplitude * 15.dp.toPx() * (if (hot) -1f else 1f)
                            drawLine(accent.copy(alpha = alpha * (.20f + .20f * envelope)),
                                Offset(x, y), Offset(x, y + dy), .9.dp.toPx())
                        }
                    }
                }
            }
        }
    })
}

private fun DrawScope.drawTerminalScatter(state: NaturalLightState, phosphor: Color, amber: Color,
    count: Int, phase: Double, gain: Float, scroll: Float) {
    val h = minOf(size.height, 650.dp.toPx())
    val w = size.width
    val kind = state.weather
    val stars = kind == NaturalWeather.CLEAR || kind == NaturalWeather.CLOUDS
    val sideways = kind == NaturalWeather.DUST || kind == NaturalWeather.WIND
    if (!stars && !sideways) return
    repeat(count) { i ->
        val depth = rainSeed(i, 19)
        val pos = if (stars) Offset(rainSeed(i, 3), rainSeed(i, 17) * .65f) else airbornePosition(state, i, depth, phase)
        val alpha = gain * naturalParticleMask(pos.x, pos.y, scroll) * (.35f + .46f * depth) *
            if (stars) (1f - state.daylight) * (1f - state.cloud) else 1f
        if (alpha < .005f) return@repeat
        val ink = (if (kind == NaturalWeather.DUST) amber else phosphor).copy(alpha = alpha)
        val p = (.70f + depth * 1.20f).dp.toPx()
        val point = Offset(pos.x * w, pos.y * h)
        drawRect(ink, point, Size(p, p))
        if (sideways) {
            val vector = Offset(state.windAcross + (pos.x - .5f) * state.windDepth * .64f, state.windDepth * .54f)
            val tail = point - vector * p * (if (kind == NaturalWeather.WIND) 18f else 6f)
            drawLine(ink.copy(alpha = alpha * .60f), tail, point, p * .55f)
            if (kind == NaturalWeather.WIND && depth > .48f) {
                val normal = Offset(-vector.y, vector.x)
                drawLine(ink, tail, tail + (normal + vector * .5f) * p * 4f, p * .54f)
            }
        }
    }
}

private fun DrawScope.drawTerminalRain(state: NaturalLightState, tail: Color, head: Color, count: Int,
    phase: Double, gain: Float, scroll: Float) {
    val travel = RAIN_FLIGHT_DP.dp.toPx()
    val height = minOf(size.height, travel).coerceAtLeast(1f)
    val width = size.width
    val pitch = 2.dp.toPx()
    clipRect {
        repeat(count) { i ->
            sampleRainFlight(phase, i, state.intensity, state.drizzle) { progress, lane, depth, _ ->
                val y = progress * travel
                val x = floor((lane * width + rainSlope(state) * (progress - .5f) * travel) / pitch) * pitch
                val opacity = gain * naturalParticleMask(x / width, y / height, scroll) * (.35f + depth * .55f)
                if (opacity > .006f) {
                    val pixel = (.8f + depth * .85f).dp.toPx()
                    for (echo in 1..3) {
                        val offset = echo * pitch * 1.7f
                        drawRect(tail.copy(alpha = opacity * (.32f / echo)),
                            Offset(x - rainSlope(state) * offset, y - offset), Size(pixel, pitch))
                    }
                    drawRect(head.copy(alpha = opacity), Offset(x, y), Size(pixel, pitch))
                }
            }
        }
    }
}
