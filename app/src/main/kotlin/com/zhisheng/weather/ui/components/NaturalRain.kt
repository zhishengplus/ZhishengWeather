package com.zhisheng.weather.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun rainSeed(index: Int, salt: Int): Float {
    var hash = (index + 1) * 374761393 + salt * 668265263
    hash = (hash xor (hash ushr 13)) * 1274126177
    return ((hash xor (hash ushr 16)) and 0xFFFFFF) / 16777216f
}

/** Integer periods preserve both position and velocity across the shared 72-second seam. */
internal fun rainTravel(phase: Double, index: Int): Float {
    val cycles = 48 + (index % 5) * 12
    val value = rainSeed(index, 7) + phase * cycles
    return (value - floor(value)).toFloat()
}

internal data class RainFlight(val progress: Float, val x: Float, val depth: Float, val seconds: Float)
internal const val RAIN_FLIGHT_DP = 680f

/** Speed and motion blur share one depth; a new flight gets a new horizontal position.
 *  Fall speed opens up with intensity: drizzle drifts for seconds, downpour rushes past. */
internal inline fun <T> sampleRainFlight(phase: Double, index: Int, intensity: Float, drizzle: Boolean,
    draw: (progress: Float, x: Float, depth: Float, seconds: Float) -> T): T {
    val depth = rainSeed(index, 11)
    // 周期必须取整才能跨 72 秒接缝无缝衔接；强度只改变这一整数。
    val cycles = ((54f + 10f * depth) * (.76f + .52f * intensity) * if (drizzle) .58f else 1f)
        .roundToInt().coerceAtLeast(1)
    val elapsed = rainSeed(index, 7) + phase * cycles
    val lap = floor(elapsed).toInt()
    val wrappedLap = Math.floorMod(lap, cycles)
    return draw((elapsed - lap).toFloat(), rainSeed(index, 101 + wrappedLap), depth, 72f / cycles)
}

internal fun rainFlight(phase: Double, index: Int, intensity: Float = 0.52f, drizzle: Boolean = false): RainFlight =
    sampleRainFlight(phase, index, intensity, drizzle, ::RainFlight)

internal fun rainSlope(state: NaturalLightState) = state.windAcross * .24f

/** Drizzle has individual short drops. Visible rain shafts develop as the sustained rate rises. */
internal fun rainShaftStrength(state: NaturalLightState): Float =
    if (state.drizzle) 0f else smoothNatural((state.intensity - .28f) / .52f)

/** Light scattered by distant falling water under the cloud base. Two soft, inclined
 * banks leave air between showers and the reading column clear. */
internal fun DrawScope.drawRainShafts(state: NaturalLightState, palette: NaturalLightPalette,
    phase: Double, gain: Float, brush: Brush, terminal: Boolean = false) {
    val strength = rainShaftStrength(state) * gain
    if (strength < .01f) return
    val h = minOf(size.height, 620.dp.toPx())
    val sway = sin(phase * PI * 2).toFloat()
    val tilt = -Math.toDegrees(kotlin.math.atan(rainSlope(state).toDouble())).toFloat()
    val tint = ColorFilter.tint(palette.particle)
    fun shaft(x: Float, y: Float, width: Float, depth: Float, opacity: Float) {
        translate(size.width * x, h * y) { rotate(tilt, Offset.Zero) {
            scale(size.width * width, h * depth, Offset.Zero) {
                drawCircle(brush, 1f, Offset.Zero, alpha = strength * opacity, colorFilter = tint)
            }
        } }
    }
    shaft(.65f + sway * .026f, .36f, .135f, .32f, if (terminal) .13f else .28f)
    shaft(.88f - sway * .018f, .33f, .068f, .25f, if (terminal) .09f else .18f)
}

internal fun DrawScope.drawRainStreak(head: Offset, velocity: Offset, depth: Float,
    palette: NaturalLightPalette, alpha: Float, drizzle: Boolean = false, shaft: Float = 0f) {
    val close = depth * depth * shaft
    val exposure = (.013f + .010f * depth + .004f * close) * if (drizzle) .70f else 1f
    val length = (velocity.y * exposure).coerceIn((3f + 3f * depth).dp.toPx(), (16f + 19f * depth + 8f * close).dp.toPx())
    val smear = Offset(velocity.x / velocity.y * length, length)
    val width = ((.43f + depth * .61f + close * .38f) * if (drizzle) .80f else 1f).dp.toPx()
    val ink = palette.particle
    val shoulder = head - smear * .56f
    drawLine(ink.copy(alpha = alpha * (.34f + .12f * close)), head - smear, shoulder, width * .56f, StrokeCap.Round)
    drawLine(ink.copy(alpha = alpha), shoulder, head, width, StrokeCap.Round)
    if (depth > .58f) {
        val glint = Offset(width * .22f, 0f)
        drawLine(palette.cloud.copy(alpha = alpha * (.76f + .20f * close)), head - smear * (.23f + .18f * close) + glint,
            head + glint, width * .47f, StrokeCap.Round)
    }
}

/** A tiny refracting body with a directional sky-coloured highlight. */
internal fun DrawScope.drawNaturalWaterBead(center: Offset, radius: Float,
    palette: NaturalLightPalette, alpha: Float) {
    val opacity = alpha.coerceIn(0f, 1f)
    if (opacity < .002f) return
    val water = lerp(palette.particle, palette.light, .24f)
    val highlight = lerp(palette.light, Color.White, .62f)
    drawCircle(palette.cloudShadow.copy(alpha = opacity * .44f), radius, center + Offset(radius * .12f, radius * .18f))
    drawCircle(water.copy(alpha = opacity * .31f), radius, center)
    val side = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f)
    drawArc(water.copy(alpha = opacity * .82f), 14f, 145f, false,
        center - Offset(radius, radius), side,
        style = androidx.compose.ui.graphics.drawscope.Stroke((radius * .27f).coerceAtLeast(.4f)))
    drawCircle(highlight.copy(alpha = opacity), radius * .36f,
        center + Offset(-radius * .25f, -radius * .30f))
    if (radius > 1.25.dp.toPx()) drawArc(highlight.copy(alpha = opacity * .60f),
        42f, 66f, false, center - Offset(radius * .74f, radius * .70f),
        androidx.compose.ui.geometry.Size(radius * 1.48f, radius * 1.48f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(radius * .17f))
}

/** Distant fine rain and sparse foreground streaks share a consistent wind vector. */
internal fun DrawScope.drawNaturalRain(state: NaturalLightState, palette: NaturalLightPalette,
    count: Int, phase: Double, gain: Float, scroll: Float, compact: Boolean = false) {
    val h = minOf(size.height, 720.dp.toPx())
    val lean = rainSlope(state)
    val shaft = rainShaftStrength(state)
    val bankX = .67f + .034f * sin(phase * PI * 2).toFloat()
    val travelHeight = if (compact) h * 1.16f else RAIN_FLIGHT_DP.dp.toPx()
    repeat(count) { index ->
        sampleRainFlight(phase, index, state.intensity, state.drizzle) { progress, lane, depth, seconds ->
            val y = (progress - .06f) * travelHeight / h
            val x = lane * size.width + lean * (progress - .5f) * travelHeight
            val mask = atmosphereFieldMask(x / size.width, y, scroll, compact)
            val inBank = 1f - smoothNatural(kotlin.math.abs(lane - bankX) / .32f)
            val alpha = (mask * gain * (.43f + depth * .57f) *
                (1f + shaft * (inBank * .48f - .05f))).coerceAtMost(1f)
            if (alpha > .005f) drawRainStreak(Offset(x, y * h),
                Offset(lean * travelHeight, travelHeight) / seconds, depth, palette, alpha, state.drizzle, shaft)
        }
    }
    if (compact) return
    if (state.freezing) drawNaturalFrostEdge(palette, phase, gain * (1f - smoothNatural(scroll / 340f)),
        Offset(size.width, h * .12f), Offset(size.width, h * .62f), inward = Offset(-1f, 0f))
}

/** Moisture accumulates at the edges of cold, damp glass. The central reading stays clear. */
internal fun DrawScope.drawGlassMist(frame: NaturalSkyFrame, gain: Float, brush: Brush) {
    val opacity = frame.state.condensation * gain
    if (opacity < .005f) return
    val tint = ColorFilter.tint(lerp(frame.palette.middle, Color.White, .58f))
    val h = minOf(size.height, 620.dp.toPx())
    fun mist(x: Float, y: Float, rx: Float, ry: Float, strength: Float) {
        translate(size.width * x, h * y) {
            scale(size.width * rx, h * ry, Offset.Zero) {
                drawCircle(brush, 1f, Offset.Zero, alpha = opacity * strength, colorFilter = tint)
            }
        }
    }
    mist(1.01f, .37f, .26f, .45f, .31f)
    mist(-.04f, .63f, .20f, .20f, .18f)
}

/** A drop pins to glass, gathers a smaller bead, slips under gravity and leaves a fading track. */
internal fun DrawScope.drawScreenWater(state: NaturalLightState, palette: NaturalLightPalette,
    phase: Double, gain: Float, terminal: Boolean) {
    if (state.freezing || gain < .003f) return
    val h = minOf(size.height, 720.dp.toPx())
    val count = 5 + (state.intensity * 7).toInt()
    repeat(count) { i ->
        val cycles = 5 + i % 5
        val elapsed = rainSeed(i, 33) + phase * cycles
        val time = (elapsed - floor(elapsed)).toFloat()
        val track = Math.floorMod(floor(elapsed).toInt(), cycles)
        val homeX = (rainSeed(i, 31 + track * 19) * .96f + .02f) * size.width
        val startY = (.08f + rainSeed(i, 36) * .44f) * h
        val length = (.19f + rainSeed(i, 39) * .29f) * h
        val release = .26f + .17f * rainSeed(i, 41)
        val slip = ((time - release) / (.97f - release)).coerceIn(0f, 1f)
        // Adhesion briefly catches the droplet between two slips along the same wet track.
        val travel = .42f * smoothNatural(slip / .40f) + .58f * smoothNatural((slip - .43f) / .57f)
        val y = startY + travel * length
        val bend = sin(travel * PI * 2 + i * 1.72).toFloat() * 2.1f * travel * density
        val x = homeX + bend
        val readMask = .19f + .81f * smoothNatural((x / size.width - .24f) / .47f)
        val fade = smoothNatural(time / .12f) * (1f - smoothNatural((time - .85f) / .15f))
        val alpha = gain * fade * readMask * (.52f + state.intensity * .28f)
        if (alpha < .006f) return@repeat
        val radius = (1.25f + rainSeed(i, 38) * 1.9f) * (.55f + .45f * smoothNatural(time / release)) * density
        val head = Offset(x, y)
        val tail = minOf(travel * length, radius * (3f + 12f * slip))
        val ink = palette.particle
        if (tail > .5f) {
            for (part in 0..3) {
                val q = part / 4f
                drawLine(ink.copy(alpha = alpha * (.24f - q * .22f)),
                    Offset(x - bend * q, y - tail * q), Offset(x - bend * (q + .25f), y - tail * (q + .25f)),
                    radius * (.65f - q * .47f), if (terminal) StrokeCap.Butt else StrokeCap.Round)
            }
        }
        if (terminal) {
            drawRect(ink.copy(alpha = alpha * .80f), head, androidx.compose.ui.geometry.Size(radius * 1.2f, radius * 1.8f))
        } else {
            scale(1f, 1f + slip * .48f, head) { drawNaturalWaterBead(head, radius, palette, alpha) }
            val merge = smoothNatural((time / release - .50f) * 2f)
            if (time < release) drawNaturalWaterBead(head + Offset(radius * 1.7f, -radius * 2.8f) * (1f - merge),
                radius * .44f, palette, alpha * (1f - merge))
        }
    }
}
