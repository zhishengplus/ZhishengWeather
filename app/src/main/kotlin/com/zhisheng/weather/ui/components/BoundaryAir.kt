package com.zhisheng.weather.ui.components

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.zhisheng.weather.R
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

internal val NaturalWeather.hasSuspendedAir: Boolean get() =
    this == NaturalWeather.WIND || this == NaturalWeather.FOG || this == NaturalWeather.DUST || this == NaturalWeather.HAZE

// A periodic displacement. Its derivative stays positive through a gust, including at the loop seam.
internal fun airTravel(phase: Double, gust: Float): Double =
    phase + gust * (.030 * sin(phase * 6 * PI) + .008 * sin(phase * 14 * PI))

internal fun gustVelocity(phase: Double, gust: Float): Float = if (gust <= .001f) 1f else
    1f + gust * (.18 * PI * cos(phase * 6 * PI) + .112 * PI * cos(phase * 14 * PI)).toFloat()

@Composable
internal fun rememberBoundaryAir(): Lazy<BoundaryAir> {
    val resources = LocalContext.current.resources
    return remember(resources) { lazy(LazyThreadSafetyMode.NONE) { BoundaryAir(resources) } }
}

/** Depth comes from optical thickness and parallax. The tile carries only density, so
 * fog can scatter ambient light while mineral dust in the same flow absorbs it. */
internal class BoundaryAir(resources: Resources) {
    private val bitmap = requireNotNull(BitmapFactory.decodeResource(resources, R.drawable.sky_surface_air))
    private val density = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { shader = density }
    private val matrix = Matrix()
    private var tint = 0

    fun draw(canvas: Canvas, state: NaturalLightState, palette: NaturalLightPalette, phase: Double,
             gain: Float, width: Float, height: Float) {
        if (width <= 0f || height <= 0f || gain < .002f) return
        val wind = state.weather == NaturalWeather.WIND
        val dust = state.weather == NaturalWeather.DUST
        val haze = state.weather == NaturalWeather.HAZE
        val dark = palette.base.red < .5f
        val color = when {
            dust -> if (dark) Color(0xFFBC905F) else Color(0xFFB2976D)
            haze -> if (dark) Color(0xFF978E87) else Color(0xFFBDAC99)
            wind -> lerp(palette.cloudLit, if (dark) Color(0xFFADC4D2) else Color.White, .68f)
            else -> if (dark) Color(0xFF90A5B1) else Color(0xFFF9FCFC)
        }.toArgb()
        if (tint != color) {
            tint = color
            paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        val flow = airTravel(phase, state.gust)
        val path = state.airExtinction
        val count = if (haze || wind) 2 else 3
        for (layer in 0 until count) {
            val angle = phase * PI * 2 + layer * 2.2
            val centre = when {
                wind -> .29f + .26f * layer
                haze -> .57f + .12f * layer
                dust -> .44f + .14f * layer
                else -> .28f + .17f * layer
            }
            val thickness = when {
                wind -> .115f + .058f * state.gust
                haze -> .22f - .059f * layer
                dust -> .34f + .075f * layer
                else -> .57f + .045f * layer
            }
            val tile = width * (if (haze) 2.9f else if (wind) 1.76f else 1.25f + .30f * layer)
            val cycles = (state.windAcross * (if (wind || dust) 5 + 2 * layer else 1 + layer)).roundToInt()
            val drift = (flow * cycles + layer * .39 + .027 * sin(angle)) % 1.0
            val bob = sin(angle + .6).toFloat() * (if (haze) .004f else .018f) * (1f + state.windDepth)
            val top = height * (centre - thickness * .5f + bob)
            val band = height * thickness
            val opacity = when {
                wind -> (.24f + .24f * state.gust) * (.76f + .24f * sin(angle * 2).toFloat())
                haze -> .20f + .37f * path
                dust -> .32f + .56f * path
                else -> .31f + .55f * path
            }
            matrix.setScale(tile / bitmap.width, band / bitmap.height)
            matrix.postTranslate(drift.toFloat() * tile, top)
            density.setLocalMatrix(matrix)
            paint.alpha = (255 * gain * opacity).roundToInt().coerceIn(0, 255)
            canvas.drawRect(0f, top, width, top + band, paint)
        }
    }
}
