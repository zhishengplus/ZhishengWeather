package com.zhisheng.weather.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.model.ThermalModifier
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos

internal fun DrawScope.drawClearTwilight(state: NaturalLightState, palette: NaturalLightPalette,
    horizon: Float, gain: Float, glow: Brush) {
    if (state.weather != NaturalWeather.CLEAR || state.twilight < .01f) return
    val clarity = state.twilight * (1f - state.airExtinction) * (1f - state.cloud) * gain
    val rising = state.solar?.rising
    val tint = if (rising == true) Color(0xFFF3B5B2) else Color(0xFFFFAD87)
    val x = state.solar?.lightX ?: .60f
    translate(size.width * x, horizon * .87f) {
        scale(size.width * .88f, horizon * .19f, Offset.Zero) {
            drawCircle(glow, 1f, Offset.Zero, alpha = .44f * clarity,
                colorFilter = ColorFilter.tint(lerp(palette.light, tint, .72f)))
        }
    }
}

/** Thermal information is an accent over the reported weather, never a guessed sun or snowfall. */
internal fun DrawScope.drawNaturalThermal(state: NaturalLightState, palette: NaturalLightPalette,
    phase: Double, gain: Float, glow: Brush) {
    if (gain <= .001f || state.thermal == ThermalModifier.NONE) return
    val depth = minOf(size.height, 580.dp.toPx())
    val angle = phase * 2 * PI
    val hot = state.thermal == ThermalModifier.HOT
    if (hot) {
        // Oblique sightlines catch drifting refractive layers. Grazing highlights are
        // narrow in height, with independent undulations, even on the Canvas fallback.
        val sunlight = state.daylight * gain
        repeat(6) { i ->
            val x = size.width * (.24f + .68f * rainSeed(i, 150) + .034f * sin(angle * 2 + i).toFloat())
            val y = depth * (.37f + i * .031f + .008f * sin(angle * 9 + i * 1.8).toFloat())
            val ink = if (i % 2 == 0) palette.light else palette.cloudShadow
            translate(x, y) { scale(size.width * (.22f + .20f * rainSeed(i, 153)),
                depth * (.007f + .005f * rainSeed(i, 154)), pivot = Offset.Zero) {
                drawCircle(glow, 1f, Offset.Zero, alpha = sunlight * (.13f + .07f * sin(angle * 3 + i).toFloat()),
                    colorFilter = ColorFilter.tint(ink))
            } }
        }
    } else {
        val ice = lerp(palette.light, Color(0xFFBEDDEA), .72f)
        translate(size.width * .94f, depth * .37f) { scale(size.width * .50f, depth * .33f, Offset.Zero) {
            drawCircle(glow, 1f, Offset.Zero, alpha = gain * .25f, colorFilter = ColorFilter.tint(ice))
        } }
        drawNaturalFrostEdge(palette, phase, gain * state.frost, Offset(size.width, depth * .11f),
            Offset(size.width, depth * .73f), inward = Offset(-1f, 0f))
    }
}

/** Frost adheres to a surface edge. It never becomes falling crystals in freezing rain. */
internal fun DrawScope.drawNaturalFrostEdge(palette: NaturalLightPalette, phase: Double, gain: Float,
    start: Offset, end: Offset, inward: Offset) {
    if (gain <= .001f) return
    val tangent = end - start
    val along = Offset(-inward.y, inward.x)
    repeat(19) { i ->
        val center = start + tangent * rainSeed(i, 81)
        val length = (3f + rainSeed(i, 83) * rainSeed(i, 83) * 30f).dp.toPx()
        val tilt = (rainSeed(i, 82) - .5f) * 1.60f
        val stem = inward * cos(tilt) + along * sin(tilt)
        val normal = Offset(-stem.y, stem.x)
        val glint = .86f + .14f * sin(phase * 2 * PI + i * 1.7).toFloat()
        val ink = lerp(palette.particle, Color(0xFFE1F5FF), .56f).copy(alpha = gain * glint * .63f)
        drawLine(ink, center, center + stem * length, .76.dp.toPx(), StrokeCap.Round)
        for (j in 1..5) {
            val t = j / 6f
            val root = center + stem * (length * t)
            val branch = length * (.11f + .20f * (1f - t)) * (.7f + .3f * rainSeed(j, 83 + i))
            for (side in -1..1 step 2) {
                val tip = root + (stem * .57f + normal * (.82f * side)) * branch
                drawLine(ink, root, tip, .48.dp.toPx(), StrokeCap.Round)
                if (length > 13.dp.toPx()) {
                    val joint = root + (tip - root) * .52f
                    drawLine(ink, joint, joint + stem * (branch * .30f), .36.dp.toPx())
                }
            }
        }
    }
}
