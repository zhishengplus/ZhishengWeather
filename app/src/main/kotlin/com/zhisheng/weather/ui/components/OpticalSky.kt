package com.zhisheng.weather.ui.components

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.zhisheng.weather.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class CloudMaps(val cumulus: Bitmap, val stratus: Bitmap)

private object CloudMapCache {
    @Volatile var maps: CloudMaps? = null
        private set

    @Synchronized fun load(resources: Resources, lowMemory: Boolean): CloudMaps = maps ?: run {
        val options = BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (lowMemory) 2 else 1 }
        fun decode(id: Int) = requireNotNull(BitmapFactory.decodeResource(resources, id, options))
        CloudMaps(decode(R.drawable.sky_cumulus_optics), decode(R.drawable.sky_stratus_optics)).also { maps = it }
    }
}

@Composable
internal fun rememberOpticalSky(enabled: Boolean, lowMemory: Boolean, compact: Boolean = false): OpticalSky? {
    if (!enabled) return null
    val resources = LocalContext.current.resources
    val preview = LocalInspectionMode.current
    val maps by produceState(CloudMapCache.maps, resources) {
        if (value == null) value = withContext(Dispatchers.Default) { CloudMapCache.load(resources, lowMemory) }
    }
    return remember(resources, maps, preview, compact) {
        val loaded = maps ?: if (preview) CloudMapCache.load(resources, lowMemory) else null
        loaded?.let { OpticalSky(resources, it.cumulus, it.stratus, compact) }
    }
}

/** The same two irregular shafts pass through the solar halo on all rendering paths.
 * Both rotate about the sun; its position still comes only from the weather frame. */
private class SunShafts {
    val axes = FloatArray(4)
    fun update(o: SkyOptics, time: Float) {
        val aim = (PI * .5).toFloat() + (o.sourceX - .5f) * (1.25f + 3.6f * (1f - o.overhead))
        val main = aim + .23f * sin(2f * time + .45f) + .09f * sin(time)
        val fill = aim - .36f + .18f * cos(2f * time - .6f)
        axes[0] = cos(main); axes[1] = sin(main)
        axes[2] = cos(fill); axes[3] = sin(fill)
    }
}

/** Draw the angular map through a small, reusable texture mesh on the Canvas path.
 * Older hardware canvases support a projective BitmapShader and use the same four corner rays. */
private class CloudMesh {
    private val columns = 9
    private val rows = 6
    private val xy = FloatArray((columns + 1) * (rows + 1) * 2)
    private val uv = FloatArray(xy.size)
    private val indices = ShortArray(columns * rows * 6).also { array ->
        var index = 0
        for (y in 0 until rows) for (x in 0 until columns) {
            val a = y * (columns + 1) + x
            val b = a + columns + 1
            array[index++] = a.toShort(); array[index++] = b.toShort(); array[index++] = (a + 1).toShort()
            array[index++] = (a + 1).toShort(); array[index++] = b.toShort(); array[index++] = (b + 1).toShort()
        }
    }
    private val corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    private val matrix = Matrix()

    fun draw(canvas: Canvas, paint: Paint, texture: BitmapShader, width: Float, horizon: Float,
             mapWidth: Float, mapHeight: Float, layer: Float, centre: Float, travel: Double,
             shape: Float, depth: Float) {
        val legacy = canvas.isHardwareAccelerated && Build.VERSION.SDK_INT < 29
        val count = if (legacy) 4 else xy.size / 2
        for (i in 0 until count) {
            val x = if (legacy) corners[i * 2] else (i % (columns + 1)).toFloat() / columns
            val v = if (legacy) corners[i * 2 + 1] else (i / (columns + 1)).toFloat() / rows
            val yaw = (x - .5f) * width / horizon * .227f
            val high = 1f - v
            val cells = yaw * 17f + v * 4.4f + layer * 2.3f
            val billow = sin(cells + shape * (2f - layer)) - sin(cells)
            val cross = yaw * 24f - v * 5.2f
            val shear = sin(shape + cross) - sin(cross)
            val front = v * 6.4f + yaw * 4f + layer
            val rolling = sin(front + depth) - sin(front)
            xy[i * 2] = x * width
            xy[i * 2 + 1] = v * horizon
            uv[i * 2] = (centre + yaw - travel.toFloat() + high * (.0032f * shear + yaw * .095f * rolling)) * mapWidth
            uv[i * 2 + 1] = (v + high * (.72f + v * .28f) *
                ((.035f - .018f * layer) * billow + .010f * shear + .068f * rolling)) * mapHeight
        }
        paint.shader = texture
        if (legacy) {
            if (matrix.setPolyToPoly(uv, 0, xy, 0, 4)) {
                texture.setLocalMatrix(matrix)
                canvas.drawRect(0f, 0f, width, horizon, paint)
                texture.setLocalMatrix(null)
            }
        } else {
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, xy.size, xy, 0, uv, 0, null, 0,
                indices, 0, indices.size, paint)
        }
    }
}

/** Front-to-back cloud extinction and three directions of illumination are baked offline.
 * Every API uses the same panoramas; each visible surface owns its transforms and paint. */
internal class OpticalSky(resources: Resources, cumulus: Bitmap, stratus: Bitmap, compact: Boolean) {
    private val bank = BitmapShader(cumulus, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
    private val deck = BitmapShader(stratus, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
    private val mapWidth = cumulus.width.toFloat()
    private val mapHeight = cumulus.height.toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val cloudMesh = CloudMesh()
    private val shafts = SunShafts()
    private val lightMatrix = Matrix()
    private var shaftColor = 0
    private var shaftBrush: RadialGradient? = null
    private var gpu = if (!compact && Build.VERSION.SDK_INT >= 33) runCatching {
        CloudProgram(resources, cumulus, stratus)
    }.getOrNull() else null
    private var filter: ColorMatrixColorFilter? = null
    private var filterFrame: NaturalSkyFrame? = null

    fun draw(canvas: Canvas, frame: NaturalSkyFrame, width: Float, height: Float, horizon: Float,
             gain: Float, retreat: Float, travel: CloudAdvection, flash: Float, phase: Double = 0.0) {
        if (width <= 0f || height <= 0f || horizon <= 0f) return
        val shape = (travel.formation * 2.0 * PI).toFloat()
        val depth = (travel.depth * 2.0 * PI).toFloat()
        if (frame.optics.sun > .015f) shafts.update(frame.optics, shape)
        if (Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated) {
            val program = gpu
            if (program != null) {
                try {
                    program.draw(canvas, frame, width, height, horizon, gain, retreat, travel, flash, phase, shape, depth, shafts)
                    return
                } catch (failure: RuntimeException) {
                    android.util.Log.w("OpticalSky", "Using Canvas cloud optics", failure)
                    gpu = null
                }
            }
        }
        val p = frame.palette
        val o = frame.optics
        fun faded(color: Color) = lerp(p.base, color, retreat).toArgb()
        paint.shader = LinearGradient(0f, 0f, 0f, horizon * 1.62f,
            intArrayOf(faded(p.top), faded(lerp(p.top, p.middle, .25f)), faded(p.middle), p.base.toArgb()),
            floatArrayOf(0f, .36f, .62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width, height, paint)
        paint.shader = null
        if (gain * retreat < .002f) return
        val halo = o.sun * .36f * gain * retreat
        if (halo > .002f) {
            paint.shader = RadialGradient(width * o.sourceX, horizon * o.sourceY, horizon * .67f,
                p.light.copy(alpha = halo).toArgb(), p.light.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, horizon * 1.4f, paint)
        }
        if (o.sun > .015f) {
            val argb = p.light.toArgb()
            if (shaftBrush == null || shaftColor != argb) {
                shaftColor = argb
                shaftBrush = RadialGradient(0f, 0f, 1f, intArrayOf(argb, argb and 0xffffff or (128 shl 24),
                    argb and 0xffffff), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            }
            fun shaft(i: Int, span: Float, breadth: Float, strength: Float) {
                val x = shafts.axes[i]
                val y = shafts.axes[i + 1]
                lightMatrix.setScale(horizon * span, horizon * breadth)
                lightMatrix.postRotate((kotlin.math.atan2(y, x) * 180f / PI).toFloat())
                lightMatrix.postTranslate(width * o.sourceX + x * horizon * .32f, horizon * (o.sourceY + y * .32f))
                shaftBrush?.setLocalMatrix(lightMatrix)
                paint.shader = shaftBrush
                paint.alpha = (255 * strength * o.sun * o.sun * gain * retreat).roundToInt()
                canvas.drawRect(0f, 0f, width, horizon * 1.4f, paint)
            }
            shaft(0, .58f, .113f, .43f)
            shaft(2, .67f, .155f, .24f)
            paint.alpha = 255
        }
        if (filterFrame !== frame) {
            val coefficients = FloatArray(20)
            val dark = p.cloudShadow.toArgb()
            val bright = p.cloudLit.toArgb()
            for (row in 0..2) {
                val shift = 16 - row * 8
                val low = dark ushr shift and 255
                val range = ((bright ushr shift and 255) - low) / 255f
                coefficients[row * 5] = range * o.overhead
                coefficients[row * 5 + 1] = range * (1f - o.overhead) * (1f - o.east)
                coefficients[row * 5 + 2] = range * (1f - o.overhead) * o.east
                coefficients[row * 5 + 4] = low.toFloat()
            }
            coefficients[18] = 1f
            filter = ColorMatrixColorFilter(coefficients)
            filterFrame = frame
        }
        paint.colorFilter = filter
        fun cloud(texture: BitmapShader, layer: Float, centre: Float, motion: Double, opacity: Float) {
            if (opacity < .002f) return
            paint.alpha = (255 * opacity * gain * retreat * (1f - frame.state.airExtinction * .58f)).roundToInt()
            cloudMesh.draw(canvas, paint, texture, width, horizon, mapWidth, mapHeight, layer, centre, motion, shape, depth)
        }
        cloud(bank, 0f, .728f, travel.far, o.cumulus)
        cloud(deck, 1f, .545f, travel.near, o.stratus)
        paint.colorFilter = null
        paint.alpha = 255
        // Aerial perspective unites the bottom edge of both maps with the same horizon.
        paint.shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(faded(p.middle) and 0xFFFFFF,
            p.middle.copy(alpha = (.12f + frame.state.airExtinction * .34f) * gain * retreat).toArgb(),
            faded(p.middle)), floatArrayOf(0f, .76f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width, horizon, paint)
        paint.shader = null
        if (flash > .001f) {
            paint.shader = RadialGradient(width * o.sourceX, horizon * .36f, horizon * .48f,
                p.cloudLit.copy(alpha = flash * gain * retreat).toArgb(), p.cloudLit.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width, horizon, paint)
            paint.shader = null
        }
    }
}

@RequiresApi(33)
private class CloudProgram(resources: Resources, cumulus: Bitmap, stratus: Bitmap) {
    private val shader = RuntimeShader(resources.openRawResource(R.raw.sky_cloud_optics).bufferedReader().use { it.readText() })
    private val paint = Paint(Paint.DITHER_FLAG).apply { shader = this@CloudProgram.shader }
    private var previous: NaturalSkyFrame? = null
    private var heated = 0f

    init {
        fun input(name: String, bitmap: Bitmap) {
            val map = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            map.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            shader.setInputBuffer(name, map)
        }
        input("cumulusMap", cumulus)
        input("stratusMap", stratus)
        shader.setFloatUniform("mapSize", cumulus.width.toFloat(), cumulus.height.toFloat())
    }

    fun draw(canvas: Canvas, frame: NaturalSkyFrame, width: Float, height: Float, horizon: Float,
             gain: Float, retreat: Float, travel: CloudAdvection, flash: Float, phase: Double,
             shape: Float, depth: Float, shafts: SunShafts) {
        if (previous !== frame) {
            val p = frame.palette
            val o = frame.optics
            shader.setFloatUniform("layers", o.cumulus, o.stratus)
            shader.setFloatUniform("illumination", o.overhead, (1f - o.overhead) * (1f - o.east), (1f - o.overhead) * o.east)
            shader.setFloatUniform("source", o.sourceX, o.sourceY, o.sun)
            shader.setColorUniform("zenith", p.top.toArgb())
            shader.setColorUniform("airlight", p.middle.toArgb())
            shader.setColorUniform("paper", p.base.toArgb())
            shader.setColorUniform("beam", p.light.toArgb())
            shader.setColorUniform("shadow", p.cloudShadow.toArgb())
            shader.setColorUniform("silver", p.cloudLit.toArgb())
            heated = frame.exposures.sumOf { if (it.state.thermal == com.zhisheng.weather.model.ThermalModifier.HOT)
                (it.opacity * it.state.daylight).toDouble() else 0.0 }.toFloat()
            if (heated == 0f) shader.setFloatUniform("heatedAir", 0f, 0f)
            previous = frame
        }
        shader.setFloatUniform("viewport", width, height)
        shader.setFloatUniform("horizon", horizon)
        shader.setFloatUniform("travel", travel.far.toFloat(), travel.near.toFloat())
        shader.setFloatUniform("cloudPhase", shape, depth)
        shader.setFloatUniform("sunAxes", shafts.axes)
        if (heated > 0f) shader.setFloatUniform("heatedAir", heated * gain * retreat, (phase * 2.0 * Math.PI).toFloat())
        shader.setFloatUniform("air", frame.state.airExtinction, flash, gain, retreat)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}
