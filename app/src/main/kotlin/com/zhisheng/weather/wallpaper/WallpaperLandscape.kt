package com.zhisheng.weather.wallpaper

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.components.NaturalWeather
import com.zhisheng.weather.ui.components.smoothNatural
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Shared by the settings preview and any home/lock engines. Decode off the drawing thread. */
internal class WallpaperArtwork(val ridge: Bitmap, val clouds: Bitmap, cirrusPlate: Bitmap, waterPlate: Bitmap) {
    val snowLight = highlightMask(ridge, 55, 192)
    val cirrus = highlightMask(cirrusPlate, 148, 229)
    val waterCrests = highlightMask(waterPlate, 99, 174)

    init {
        // Fade the cropped top and bottom before the bank is stretched across the sky.
        val fade = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, clouds.height.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, .14f, .86f, 1f), Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        Canvas(clouds).drawPaint(fade)
    }
    // Normalized summit height at each longitude, used to occlude the sun's path on the water.
    private val skyline = IntArray(ridge.height).let { column ->
        FloatArray(96) { i ->
            ridge.getPixels(column, 0, 1, i * (ridge.width - 1) / 95, 0, 1, ridge.height)
            val y = column.indexOfFirst { Color.alpha(it) >= 128 }
            if (y < 0) 1f else y / ridge.height.toFloat()
        }
    }

    fun skylineAt(x: Float): Float {
        val t = x.coerceIn(0f, 1f) * skyline.lastIndex
        val i = t.toInt()
        return skyline[i] + (skyline[min(i + 1, skyline.lastIndex)] - skyline[i]) * (t - i)
    }

    companion object {
        private var cached = WeakReference<WallpaperArtwork>(null)

        @Synchronized fun load(resources: Resources): WallpaperArtwork {
            cached.get()?.let { return it }
            val ridge = BitmapFactory.decodeResource(resources, R.drawable.wallpaper_alpine_shore)
            val bank = BitmapFactory.decodeResource(resources, R.drawable.wallpaper_cloud_bank,
                BitmapFactory.Options().apply { inMutable = true })
            return WallpaperArtwork(ridge, bank, BitmapFactory.decodeResource(resources, R.drawable.wallpaper_cirrus),
                BitmapFactory.decodeResource(resources, R.drawable.wallpaper_water_surface)).also { cached = WeakReference(it) }
        }

        /** A one-byte mask lets the same highlights pick up a directional sky colour at draw time. */
        private fun highlightMask(source: Bitmap, low: Int, high: Int): BitmapShader {
            val mask = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ALPHA_8)
            val bytes = ByteBuffer.allocate(mask.rowBytes * mask.height)
            val curve = IntArray(256) { (255 * smoothNatural((it - low).toFloat() / (high - low))).toInt() }
            val row = IntArray(source.width)
            for (y in 0 until source.height) {
                source.getPixels(row, 0, source.width, 0, y, source.width, 1)
                bytes.position(y * mask.rowBytes)
                for (pixel in row) bytes.put((curve[Color.red(pixel)] * Color.alpha(pixel) / 255).toByte())
            }
            bytes.rewind()
            mask.copyPixelsFromBuffer(bytes)
            return BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(1f / mask.width, 1f / mask.height) })
            }
        }
    }
}

/** The source plates are neutral grey. Map black to shadow and white to the incident light. */
internal fun wallpaperTint(shadow: Int, highlight: Int): LightingColorFilter {
    fun gain(shift: Int) = (((highlight ushr shift) and 255) - ((shadow ushr shift) and 255)).coerceAtLeast(0)
    return LightingColorFilter(Color.rgb(gain(16), gain(8), gain(0)), shadow)
}

internal const val WALLPAPER_SHORE = .68f
internal const val WALLPAPER_TURN = 6.2831855f

/** A single lit shoreline is viewed directly and through a wind-displaced reflection mesh. */
internal class WallpaperLandscape {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val rect = RectF()
    private var lighting: WallpaperAtmosphere? = null
    private var waterHeight = 0f
    private var water: LinearGradient? = null
    private var skyReflection: RadialGradient? = null
    private var waterColor: Shader? = null
    private var sunGlitter: Shader? = null
    private var moonGlitter: Shader? = null
    private var waterArt: WallpaperArtwork? = null
    private var shaded: Bitmap? = null
    private var shadedSource: Bitmap? = null
    private var shadedLight: WallpaperAtmosphere? = null
    private val meshColumns = 10
    private val meshRows = 52
    private val mesh = FloatArray((meshColumns + 1) * (meshRows + 1) * 2)
    private val meshColors = IntArray(mesh.size / 2)
    private val unitRect = RectF(0f, 0f, 1f, 1f)

    fun draw(canvas: Canvas, art: WallpaperArtwork, scene: WallpaperScene, a: WallpaperAtmosphere,
        phase: Float, gain: Float, offset: Float, w: Float, h: Float, sunY: Float) {
        val shore = h * WALLPAPER_SHORE
        val waterDepth = h - shore
        val width = w * 1.10f
        val height = min(width * art.ridge.height / art.ridge.width * 1.08f, h * .43f)
        val left = (w - width) * .5f + (offset - .5f) * w * .038f
        val ridge = lightRidge(art, a)
        val moon = scene.moon?.takeIf { it.altitude > 0f }
        val moonX = moon?.let { .5f - sin(Math.toRadians(it.azimuth.toDouble())).toFloat() * .32f } ?: .5f
        if (lighting !== a || waterHeight != h || waterArt !== art) {
            water = LinearGradient(0f, shore, 0f, h, intArrayOf(a.lakeFar,
                mixWallpaperColor(a.lakeNear, a.lakeFar, .35f), a.lakeNear),
                floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            skyReflection = RadialGradient(a.lightX, -.04f, .74f, a.light, a.light and 0x00FFFFFF, Shader.TileMode.CLAMP)
            waterColor = ComposeShader(LinearGradient(0f, 0f, 0f, 1f, a.colors[3], a.cloudLight, Shader.TileMode.CLAMP),
                art.waterCrests, PorterDuff.Mode.DST_IN)
            sunGlitter = waterGlitter(art.waterCrests, a.lightX, a.light)
            moonGlitter = if (moon == null) null else waterGlitter(art.waterCrests, moonX, 0xFFD9E6FF.toInt())
            lighting = a
            waterArt = art
            waterHeight = h
        }
        paint.color = Color.WHITE
        paint.shader = water
        canvas.drawRect(0f, shore, w, h, paint)
        paint.shader = null
        val rough = when (scene.state.weather) {
            NaturalWeather.STORM -> .94f
            NaturalWeather.RAIN, NaturalWeather.MIXED, NaturalWeather.ICE -> .62f
            else -> scene.state.wind * .75f
        }
        canvas.save()
        canvas.translate(0f, shore)
        canvas.scale(w, waterDepth)
        paint.shader = skyReflection
        paint.alpha = (a.warmth * 111).toInt()
        canvas.drawRect(unitRect, paint)
        canvas.restore()
        paint.shader = null
        paint.alpha = 255
        val reflectionHeight = min(height * .83f, waterDepth * .90f)
        reflect(canvas, ridge, left, shore, width, reflectionHeight, rough, phase, gain)
        val surfaceX = a.lightX * w
        val mountainY = shore - height * (1f - art.skylineAt((surfaceX - left) / width))
        val clearSun = if (scene.solar == null || scene.state.weather == NaturalWeather.NEUTRAL) 0f
            else smoothNatural((mountainY - sunY + h * .008f) / (h * .024f))
        val moonStrength = if (moon == null || scene.state.weather == NaturalWeather.NEUTRAL) 0f else {
            val my = shore - sin(Math.toRadians(moon.altitude.toDouble())).toFloat() * (shore - h * .12f)
            val ridgeY = shore - height * (1f - art.skylineAt((moonX * w - left) / width))
            smoothNatural((ridgeY - my) / (h * .035f)) * a.night * (1f - a.veil) * (1f - scene.state.cloud) * moon.fraction
        }
        drawWaterSurface(canvas, a, rough, phase, gain, shore, w, waterDepth, clearSun, moonStrength)
        // Paint the actual shore last to join it cleanly to the reflection at every scroll offset.
        rect.set(left, shore - height, left + width, shore + .5f)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(ridge, null, rect, bitmapPaint)
        val weatherKnown = scene.state.weather != NaturalWeather.NEUTRAL
        if (gain > 0f && weatherKnown) {
            waterLight(canvas, a, phase, gain, rough, surfaceX, clearSun, w, shore, waterDepth)
            if (scene.state.weather == NaturalWeather.RAIN || scene.state.weather == NaturalWeather.STORM ||
                scene.state.weather == NaturalWeather.MIXED) {
                rainRings(canvas, a, phase, scene.state.intensity * gain, w, shore, waterDepth)
            }
        }
    }

    private fun lightRidge(art: WallpaperArtwork, a: WallpaperAtmosphere): Bitmap {
        val source = art.ridge
        var result = shaded
        if (result == null || shadedSource !== source) {
            result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            shaded = result
            shadedSource = source
            shadedLight = null
        }
        val previous = shadedLight
        if (previous === a || previous != null && previous.rockShadow == a.rockShadow &&
            previous.rockLight == a.rockLight && previous.sunlitRock == a.sunlitRock &&
            abs(previous.warmth - a.warmth) < .006f &&
            (a.warmth < .006f && previous.warmth < .006f || abs(previous.lightX - a.lightX) < .003f)) return result
        val target = Canvas(result)
        result.eraseColor(Color.TRANSPARENT)
        val p = bitmapPaint
        p.alpha = 255
        p.colorFilter = wallpaperTint(a.rockShadow, a.rockLight)
        target.drawBitmap(source, null, RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()), p)
        if (a.warmth > .006f) {
            // Only exposed light rock and snow catch the first rays. Forests stay in blue shadow.
            val light = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            target.scale(source.width.toFloat(), source.height.toFloat())
            val rays = RadialGradient(a.lightX, .13f, .97f,
                intArrayOf(a.sunlitRock, wallpaperAlpha(a.sunlitRock, .86f), a.sunlitRock and 0x00FFFFFF),
                floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            light.shader = ComposeShader(rays, art.snowLight, PorterDuff.Mode.DST_IN)
            light.alpha = (a.warmth * 245).toInt()
            target.drawRect(unitRect, light)
        }
        p.colorFilter = null
        shadedLight = a
        return result
    }

    private fun reflect(canvas: Canvas, ridge: Bitmap, left: Float, shore: Float, width: Float, height: Float,
        rough: Float, phase: Float, gain: Float) {
        val t = phase * WALLPAPER_TURN
        var k = 0
        for (j in 0..meshRows) {
            val depth = 1f - j.toFloat() / meshRows
            val weight = depth * (.0045f + rough * .046f) * gain
            val travelling = sin(depth * 119f - t * 5f)
            for (i in 0..meshColumns) {
                val x = i.toFloat() / meshColumns
                val v = j * (meshColumns + 1) + i
                meshColors[v] = wallpaperAlpha(Color.WHITE, (.83f - depth * .46f) * (1f - rough * depth * .63f))
                mesh[k++] = left + width * (x + weight * (travelling + sin(depth * 81f + x * 8f + t * 3f) * .55f))
                mesh[k++] = shore + height * (depth + weight * sin(depth * 93f + x * 11f - t * 3f) * .58f)
            }
        }
        bitmapPaint.alpha = 225
        canvas.drawBitmapMesh(ridge, meshColumns, meshRows, mesh, 0, meshColors, 0, bitmapPaint)
    }

    private fun waterGlitter(crests: BitmapShader, x: Float, color: Int): Shader {
        val glow = RadialGradient(0f, 0f, 1f, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        glow.setLocalMatrix(Matrix().apply {
            setScale(.15f, .98f)
            postTranslate((x + .025f) / 1.05f, .19f)
        })
        return ComposeShader(glow, crests, PorterDuff.Mode.DST_IN)
    }

    private fun drawWaterSurface(canvas: Canvas, a: WallpaperAtmosphere, rough: Float,
        phase: Float, gain: Float, shore: Float, w: Float, depth: Float, clearSun: Float, moonStrength: Float) {
        val drift = sin(phase * WALLPAPER_TURN) * .012f * gain
        canvas.save()
        canvas.translate(w * (-.025f + drift), shore)
        canvas.scale(w * 1.05f, depth)
        bitmapPaint.shader = waterColor
        bitmapPaint.alpha = ((.085f + rough * .21f + a.warmth * .06f) * 255).toInt()
        canvas.drawRect(unitRect, bitmapPaint)
        val sun = a.direct * clearSun
        if (sun > .015f) {
            bitmapPaint.shader = sunGlitter
            bitmapPaint.alpha = (sun * 218).toInt()
            canvas.drawRect(unitRect, bitmapPaint)
        }
        if (moonStrength > .008f) {
            bitmapPaint.shader = moonGlitter
            bitmapPaint.alpha = (moonStrength * 236).toInt()
            canvas.drawRect(unitRect, bitmapPaint)
        }
        bitmapPaint.shader = null
        bitmapPaint.alpha = 255
        canvas.restore()
    }

    private fun waterLight(canvas: Canvas, a: WallpaperAtmosphere, phase: Float, gain: Float, rough: Float,
        sunX: Float, clearSun: Float, w: Float, shore: Float, depth: Float) {
        val t = phase * WALLPAPER_TURN
        val direct = a.direct * clearSun
        val u = min(w, depth * 2.6f)
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 100) {
            val z = ((i * .7548777f + .03f) % 1f).let { it * it }
            val glitter = i % 3 == 0 && direct > .02f
            val spread = ((i * .618034f + .19f) % 1f) - .5f
            val x = if (glitter) sunX + spread * w * (.045f + z * .28f) else (.5f + spread) * w
            val flicker = .5f + .5f * cos(t * (2 + i % 3) + i * 2.1f)
            val y = shore + depth * (.014f + z * .965f)
            val dx = u * (.003f + z * .022f) * (.5f + flicker)
            paint.strokeWidth = max(.6f, u * (.00075f + z * .00135f))
            val opacity = if (glitter) direct * (.12f + flicker * .48f) * (1f - abs(spread)) else .055f + rough * .045f
            paint.color = wallpaperAlpha(if (glitter) a.light else a.colors[3], gain * opacity)
            canvas.drawLine(x - dx, y, x + dx, y, paint)
        }
    }

    private fun rainRings(canvas: Canvas, a: WallpaperAtmosphere, phase: Float, strength: Float,
        w: Float, shore: Float, waterDepth: Float) {
        paint.style = Paint.Style.STROKE
        for (i in 0 until (8 + strength * 19).toInt()) {
            val age = (phase * (38 + i % 5) + i * .414214f) % 1f
            val z = (i * .69417f + .07f) % 1f
            val x = ((i * .618034f + .18f) % 1f) * w
            val y = shore + (.035f + z * .93f) * waterDepth
            val rx = min(w, waterDepth * 3) * (.004f + z * .026f) * (.18f + age)
            val ry = rx * (.09f + z * .10f)
            paint.strokeWidth = max(.55f, min(w, waterDepth * 3) * .00115f)
            paint.color = wallpaperAlpha(a.colors.last(), strength * .85f * sin(age * PI).toFloat() * (1f - age))
            canvas.drawOval(x - rx, y - ry, x + rx, y + ry, paint)
        }
        paint.style = Paint.Style.FILL
    }

}
