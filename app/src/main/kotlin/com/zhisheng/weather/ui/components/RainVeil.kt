package com.zhisheng.weather.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

/** Screen-rain math adapted from the supplied rain_screen vertex/fragment shaders.
 * Atmospheric scattering beneath the cloud base. Individual drops use the common flight clock. */
@RequiresApi(33)
internal class RainVeil {
    private val shader = RuntimeShader(RAIN_VEIL).apply {
        setInputShader("noiseTexture", BitmapShader(RainVeilNoise.bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        })
    }
    private val paint = Paint().apply { shader = this@RainVeil.shader }
    private val clock = AtmosphereEffectClock()
    private var previousSeconds = 100.0
    private var travel = 298.0
    private data class Frame(val size: IntSize, val time: Long, val intensity: Float, val slope: Float,
        val weight: Float, val tint: androidx.compose.ui.graphics.Color, val budget: SkyRenderQuality)
    private var recorded: Frame? = null
    private var disabled = false

    fun drawCached(scope: DrawScope, layer: GraphicsLayer, frame: NaturalSkyFrame, phase: Double,
        gain: Float, height: Float, budget: SkyRenderQuality, moving: Boolean): Boolean {
        if (disabled) return false
        val rain = frame.liquidRainWeight
        if (rain < .001f || gain < .001f) { clock.seconds(0.0, false); return true }
        val seconds = clock.seconds(phase, moving)
        val speed = .12f + kotlin.math.abs(frame.state.windAcross) * .35f
        travel += (seconds - previousSeconds) * speed
        previousSeconds = seconds
        val target = IntSize(ceil(scope.size.width * budget.resolutionScale).toInt().coerceAtLeast(1),
            ceil(height * budget.resolutionScale).toInt().coerceAtLeast(1))
        val next = Frame(target, atmosphereTimeTick(seconds, budget), rainVeilIntensity(frame.state.intensity),
            rainSlope(frame.state), rain.coerceIn(0f, 1f), frame.palette.particle, budget)
        return runCatching {
            layer.alpha = gain.coerceIn(0f, 1f)
            layer.blendMode = BlendMode.SrcOver
            layer.compositingStrategy = CompositingStrategy.Offscreen
            with(scope) {
                if (recorded != next || layer.size != target) {
                    shader.setFloatUniform("resolution", target.width.toFloat(), target.height.toFloat())
                    shader.setFloatUniform("time", travel.toFloat())
                    shader.setFloatUniform("intensity", next.intensity)
                    shader.setFloatUniform("slope", next.slope)
                    shader.setFloatUniform("opacity", next.weight * .85f)
                    // The source's negative filter excludes the closest layer (4/1 distant layers).
                    shader.setFloatUniform("layers", if (budget == SkyRenderQuality.HIGH) 4f else 1f)
                    shader.setFloatUniform("tint", next.tint.red, next.tint.green, next.tint.blue)
                    layer.record(size = target) {
                        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
                    }
                    recorded = next
                }
                scale(size.width / target.width, height / target.height, pivot = Offset.Zero) { drawLayer(layer) }
            }
            true
        }.getOrElse {
            disabled = true
            android.util.Log.w("RainVeil", "Distant rain unavailable; retaining original Canvas rain", it)
            false
        }
    }
}

private object RainVeilNoise {
    val bitmap: Bitmap by lazy {
        fun channel(index: Int, salt: Int): Int {
            var n = index * 374761393 + salt * 668265263
            n = (n xor (n ushr 13)) * 1274126177
            return (n xor (n ushr 16)) and 255
        }
        Bitmap.createBitmap(IntArray(256 * 256) { i ->
            (255 shl 24) or (channel(i, 1) shl 16) or (channel(i, 2) shl 8) or channel(i, 3)
        }, 256, 256, Bitmap.Config.ARGB_8888)
    }
}

// Vertex-stage constants from the supplied shader are evaluated here, so this is one AGSL pass.
// Noise is locally generated; no extracted ASTC/MGL texture decoder is needed.
private const val RAIN_VEIL = """
uniform float2 resolution;
uniform float time;
uniform float intensity;
uniform float slope;
uniform float opacity;
uniform float layers;
uniform float3 tint;
uniform shader noiseTexture;

half4 main(float2 xy) {
    float2 uv = xy / resolution;
    float across = uv.x - slope * uv.y * resolution.y / resolution.x;
    float drift = .006 * time;
    float n = noiseTexture.eval(float2(across * 5.4 - drift, 72.0 + uv.y * .8)).r;
    float fine = noiseTexture.eval(float2(across * 12.0 - drift, 120.0 + uv.y)).g;
    float curtain = smoothstep(.13,.86,mix(n,fine,.13 * layers / 4.0));
    float top = smoothstep(.11,.30,uv.y);
    float floorFade = 1.0 - smoothstep(.42,.87,uv.y);
    float density = smoothstep(2.45,5.0,intensity);
    float alpha = opacity * density * curtain * top * floorFade * (.04+.12*smoothstep(.15,.75,uv.x));
    return half4(half3(tint * alpha), half(alpha));
}
"""
