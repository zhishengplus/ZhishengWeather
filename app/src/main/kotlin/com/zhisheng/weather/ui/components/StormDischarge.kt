package com.zhisheng.weather.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.floor

internal fun presentedThunder(frame: NaturalSkyFrame): Float =
    frame.exposures.sumOf { if (it.state.hasThunder) it.opacity.toDouble() else 0.0 }.toFloat().coerceIn(0f, 1f)

internal fun stormScenePhase(source: Double, entry: Double): Double {
    val delta = source - entry
    return delta - floor(delta)
}

private val stormStrikes = doubleArrayOf(.82, 9.44, 18.7, 25.4, 34.32, 41.88, 53.18, 61.30, 69.44)

internal fun stormStrikeIndex(seconds: Double): Int {
    val inCycle = ((seconds % 72.0) + 72.0) % 72.0
    return stormStrikes.indexOfLast { it <= inCycle }
}

internal fun stormStrikeAge(seconds: Double, index: Int): Float =
    ((((seconds % 72.0) + 72.0) % 72.0) - stormStrikes[index]).toFloat()

internal fun stormLight(age: Float): Float {
    if (age !in 0f..1.28f) return 0f
    return smoothNatural(age / .12f) * exp(-3.5f * (age - .12f).coerceAtLeast(0f)) * (1f - smoothNatural((age - .82f) / .46f))
}

internal fun DrawScope.drawStormDischarge(phase: Double, gain: Float, cloud: Color, terminal: Boolean = false) {
    val seconds = phase * 72.0
    val strike = stormStrikeIndex(seconds)
    if (strike < 0) return
    val age = stormStrikeAge(seconds, strike)
    val light = stormLight(age) * gain
    if (light < .008f) return
    val w = size.width
    val h = minOf(size.height, 470.dp.toPx())
    val lateral = strike % 3 == 1
    val sourceX = .39f + .39f * rainSeed(strike, 502)
    val reach = if (sourceX > .58f) -1f else 1f
    val start = Offset(w * sourceX, h * (.15f + .10f * rainSeed(strike, 508)))
    val end = start + Offset(w * reach * (if (lateral) .32f else .08f + .13f * rainSeed(strike, 519)),
        h * (if (lateral) .10f else .34f + .14f * rainSeed(strike, 520)))
    val tint = if (terminal) cloud else lerp(Color(0xFFBCCBF8), Color.White, .67f)
    val halo = if (terminal) tint else lerp(cloud, Color(0xFFD1D5FF), .77f)
    val radius = minOf(w * .54f, h * .54f)
    val glow = Brush.radialGradient(listOf(halo.copy(alpha = light * .61f), halo.copy(alpha = light * .23f),
        halo.copy(alpha = 0f)), start, radius)
    drawCircle(glow, radius, start)
    // Some discharges stay behind the cloud. The afterglow outlives the ionised channel.
    if (strike % 5 == 3) return
    val filament = light * (1f - smoothNatural((age - .31f) / .52f))
    if (filament < .008f) return
    var a = start
    val steps = 17
    for (i in 1..steps) {
        val t = i.toFloat() / steps
        val kink = (rainSeed(i, 611 + strike) - .5f) * w * .049f * (1f - .46f * t)
        val b = start + (end - start) * t + Offset(kink, if (lateral) kink * .61f else 0f)
        val taper = (1f - .55f * t)
        drawLine(halo.copy(alpha = .22f * filament), a, b, (5.1f * taper).dp.toPx(), StrokeCap.Round)
        drawLine(tint.copy(alpha = filament * taper), a, b, (1.70f * taper).dp.toPx(), StrokeCap.Round)
        if (i == 4 || i == 8 || i == 11) {
            val side = if (i == 8) -reach else reach
            var fork = a
            for (j in 1..5) {
                val tip = fork + Offset(w * side * (.010f + .024f * rainSeed(i + j, 628 + strike)),
                    h * (.007f + .024f * rainSeed(j, 640 + i)))
                drawLine(tint.copy(alpha = filament * (.72f - j * .09f)), fork, tip,
                    (.91f - j * .09f).dp.toPx(), StrokeCap.Round)
                fork = tip
            }
        }
        a = b
    }
}
