package com.zhisheng.weather.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A flake flutters in the moving air. Ice keeps its inertia and rebounds only on a visible surface. */
internal fun DrawScope.drawWinterPrecipitation(state: NaturalLightState, palette: NaturalLightPalette, count: Int,
    phase: Double, gain: Float, scroll: Float, compact: Boolean, terminal: Boolean = false) {
    val hail = state.weather == NaturalWeather.ICE
    val field = if (compact) size.height else minOf(size.height, 680.dp.toPx())
    val wind = state.windAcross
    val air = phase * 2.0 * PI
    val white = lerp(palette.light, Color(0xFFF5FAFF), if (terminal) .20f else .80f)
    val shade = lerp(palette.cloudShadow, Color(0xFF435D79), .55f)
    repeat(count) { i ->
        val depth = rainSeed(i, 231)
        val cycles = if (hail) 62 + (12 * depth).toInt() else 6 + (11 * depth).toInt()
        val elapsed = rainSeed(i, 247) + phase * cycles
        val lap = floor(elapsed).toInt()
        val t = (elapsed - lap).toFloat()
        val lane = rainSeed(i, 303 + Math.floorMod(lap, cycles))
        val y = if (hail) (t * (.82f + .18f * t)) * 1.12f - .06f else t * 1.10f - .05f
        val gust = sin(air * 4 + 2.6 * y).toFloat()
        val flutter = sin(air * (11 + i % 6) + i * .87 + 3.2 * y).toFloat()
        val side = if (hail) y * wind * .15f else
            y * wind * .32f + (gust * .014f + flutter * .019f) * (.34f + depth)
        val x = lane + side
        val mask = atmosphereFieldMask(x, if (compact) y else y * .84f, scroll, compact)
        val alpha = gain * sqrt(mask) * (.52f + depth * .46f)
        if (alpha < .004f) return@repeat
        val c = Offset(x * size.width, y * field)
        if (hail) {
            val r = (1.0f + depth * depth * 2.85f).dp.toPx()
            val tail = Offset(wind * r * .62f, r * (1.6f + depth * 1.40f))
            drawLine(shade.copy(alpha = .35f * alpha), c - tail, c, r * 1.05f, StrokeCap.Round)
            drawIcePellet(c, r, depth, alpha, white, shade, terminal)
        } else {
            val r = (.65f + depth * depth * (2.75f + state.intensity * 1.70f)).dp.toPx()
            val turn = cos(air * (18 + i % 16) + i * 2.1).toFloat()
            val breadth = r * (.42f + .58f * abs(turn))
            if (terminal) {
                val pitch = maxOf(.75.dp.toPx(), r * .68f)
                drawRect(white.copy(alpha = alpha), c, Size(pitch, pitch))
                if (depth > .6f) drawLine(white.copy(alpha = .64f * alpha), c - Offset(breadth, r), c + Offset(breadth, r), pitch)
            } else rotate(40f * flutter + 78f * turn, c) {
                drawOval(shade.copy(alpha = alpha * .39f), c - Offset(r, breadth) + Offset(.20f * r, .33f * r), Size(2f*r, 2f*breadth))
                drawOval(white.copy(alpha = alpha * .94f), c - Offset(r, breadth), Size(2*r, 2*breadth))
                if (depth > .55f) {
                    drawCircle(white.copy(alpha = .62f * alpha), r * .49f, c - Offset(r * .59f, breadth * .44f))
                    drawCircle(white.copy(alpha = .45f * alpha), r * .35f, c + Offset(r * .75f, breadth * .42f))
                }
            }
        }
    }
}

private fun DrawScope.drawIcePellet(c: Offset, r: Float, depth: Float, alpha: Float, ice: Color, shadow: Color, terminal: Boolean) {
    if (terminal) {
        val square = Size(r * 1.55f, r * 1.55f)
        rotate(32f, c) { drawRect(ice.copy(alpha = alpha), c - Offset(r * .78f, r * .78f), square) }
        return
    }
    val width = r * (1f + .22f * depth)
    drawOval(shadow.copy(alpha = alpha * .84f), c - Offset(width, r), Size(2f * width, 2f * r))
    drawOval(ice.copy(alpha = alpha * .85f), c - Offset(width * .84f, r), Size(width * 1.60f, r * 1.55f))
    if (depth > .45f) drawLine(shadow.copy(alpha = alpha * .58f), c + Offset(width * .12f, -r * .44f),
        c + Offset(width * .50f, r * .32f), r * .23f, StrokeCap.Round)
    drawCircle(Color.White.copy(alpha = alpha * .88f), r * .31f, c - Offset(.33f * r, .5f * r))
}

internal fun DrawScope.drawHailContacts(planes: List<RainLandingPlane>, phase: Double, gain: Float,
    palette: NaturalLightPalette, state: NaturalLightState, terminal: Boolean) {
    repeat(18) { i ->
        val cycles = 42 + i % 6
        val elapsed = rainSeed(i, 90) + phase * cycles
        val lap = floor(elapsed).toInt()
        val t = (elapsed - lap).toFloat()
        val x = rainSeed(i, 451 + Math.floorMod(lap, cycles)) * size.width
        val plane = rainLandingContact(planes, x) ?: return@repeat
        val near = rainSeed(i, 437)
        val speed = (515f + 80f * near).dp.toPx()
        val age = (t - .62f) * (72f / cycles)
        val kick = (36f + 54f * near).dp.toPx()
        val bounce = if (age <= 0) speed * age else -kick * age + 235.dp.toPx() * age * age
        if (bounce > 0f || bounce < -62.dp.toPx()) return@repeat
        val side = if (age < 0f) bounce * state.windAcross * .15f else age * (near - .5f) * 130.dp.toPx()
        val opacity = gain * (.38f + .53f * near) * smoothNatural(1f + bounce / 62.dp.toPx())
        if (x + side !in plane.left..plane.right) return@repeat
        drawIcePellet(Offset(x + side, plane.top + bounce - 1.dp.toPx()), (1.05f + near * 1.4f).dp.toPx(),
            near, opacity, palette.particle, palette.cloudShadow, terminal)
    }
}
