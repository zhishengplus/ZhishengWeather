package com.zhisheng.weather.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.WallpaperComposition
import com.zhisheng.weather.data.WallpaperTextPosition
import com.zhisheng.weather.ui.components.NaturalWeather
import com.zhisheng.weather.ui.components.naturalLightning
import com.zhisheng.weather.ui.components.naturalParticleBudget
import com.zhisheng.weather.ui.components.smoothNatural
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The settings card, launcher preview and real wallpaper all draw with this camera. */
internal class WeatherWallpaperRenderer(var artwork: WallpaperArtwork? = null) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val lightTypeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val rect = RectF()
    private val halos = linkedMapOf<Int, RadialGradient>()
    private val landscape = WallpaperLandscape()
    private var previousScene: WallpaperScene? = null
    private lateinit var light: WallpaperAtmosphere
    private var sky: LinearGradient? = null
    private var skyDepth = 0f
    private var cloudFilter: LightingColorFilter? = null
    private var cirrusLight: Shader? = null
    private var previousArt: WallpaperArtwork? = null
    private var moonKey = -1
    private var moon: Bitmap? = null

    fun draw(canvas: Canvas, scene: WallpaperScene, phase: Float, level: AmbienceLevel,
        showTemperature: Boolean, xOffset: Float = .5f,
        width: Float = canvas.width.toFloat(), height: Float = canvas.height.toFloat(),
        metrics: Set<String> = emptySet(), textPosition: WallpaperTextPosition = WallpaperTextPosition.STANDARD,
        composition: WallpaperComposition = WallpaperComposition.LAKE) {
        val w = width
        val h = height
        val u = min(w, h)
        if (u <= 0f) return
        val art = artwork
        val lake = composition == WallpaperComposition.LAKE && art != null
        val depth = if (lake) h * WALLPAPER_SHORE else h
        val horizon = if (lake) depth else h * .91f
        if (previousScene !== scene || previousArt !== art) {
            light = wallpaperAtmosphere(scene)
            cloudFilter = wallpaperTint(light.cloudShadow, light.cloudLight)
            val highLight = LinearGradient(0f, 0f, 1f, 1f,
                intArrayOf(light.cloudLight, mixWallpaperColor(light.cloudLight, light.sunlitRock, light.warmth * .60f),
                    mixWallpaperColor(light.cloudLight, light.light, light.warmth)), null, Shader.TileMode.CLAMP)
            cirrusLight = art?.let { ComposeShader(highLight, it.cirrus, PorterDuff.Mode.DST_IN) }
            previousScene = scene
            previousArt = art
            sky = null
        }
        val a = light
        if (depth != skyDepth || sky == null) {
            sky = LinearGradient(0f, 0f, 0f, depth, a.colors, SKY_STOPS, Shader.TileMode.CLAMP)
            skyDepth = depth
        }
        paint.color = Color.WHITE
        paint.shader = sky
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        val sunY = if (lake) horizon + (a.lightY - .91f) * (horizon - .10f * h) / .73f else a.lightY * h
        val sunX = w * a.lightX
        lobe(canvas, w - sunX, horizon * .62f, w * .87f, depth * .50f, 0xFF596B9C.toInt(), a.warmth * .45f)
        lobe(canvas, sunX, horizon * .84f, w * .67f, depth * .34f,
            if (scene.solar?.rising == false) 0xFFF99568.toInt() else 0xFFF4AB91.toInt(), a.warmth * .59f)
        lobe(canvas, sunX, horizon * .98f, w * .59f, depth * .23f, a.light, a.warmth * .77f)
        lobe(canvas, sunX, sunY, u * .65f, u * .50f, a.light, a.direct * .24f)
        val gain = when (level) {
            AmbienceLevel.OFF -> 0f
            AmbienceLevel.SUBTLE -> .45f
            AmbienceLevel.VIVID -> .78f
            AmbienceLevel.INTENSE -> 1f
        }
        val offset = if (xOffset.isFinite()) xOffset.coerceIn(0f, 1f) else .5f
        val known = scene.state.weather != NaturalWeather.NEUTRAL
        if (known) {
            if (gain > 0f) stars(canvas, scene, a, phase, gain, w, depth, u)
            celestial(canvas, scene, a, sunX, sunY, horizon, h, u, w)
            if (gain > 0f) weatherLayers(canvas, art, scene, a, phase, gain, offset, w, depth)
        }
        if (lake) landscape.draw(canvas, art, scene, a, phase, if (known) gain else 0f, offset, w, h, sunY)
        if (known && gain > 0f) precipitation(canvas, scene, phase, level, gain, w, h, u)
        if (textPosition != WallpaperTextPosition.HIDDEN) {
            overlay(canvas, scene, showTemperature, metrics, textPosition, lake, w, h, u)
        }
    }

    fun drawIdle(canvas: Canvas, composition: WallpaperComposition) {
        val hour = java.time.LocalTime.now().hour
        val scene = if (hour < 6 || hour >= 19) idleNight else idleDay
        draw(canvas, scene, 0f, AmbienceLevel.OFF, false, composition = composition)
    }

    private fun lobe(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, color: Int, alpha: Float) {
        if (alpha < .003f) return
        val shader = halos.getOrPut(color) {
            if (halos.size >= 16) halos.remove(halos.keys.first())
            RadialGradient(0f, 0f, 1f, intArrayOf(color, wallpaperAlpha(color, .35f), color and 0x00FFFFFF),
                HALO_STOPS, Shader.TileMode.CLAMP)
        }
        paint.shader = shader
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
        paint.shader = null
        paint.alpha = 255
    }

    private fun celestial(canvas: Canvas, scene: WallpaperScene, a: WallpaperAtmosphere, sunX: Float,
        sunY: Float, horizon: Float, h: Float, u: Float, w: Float) {
        if ((scene.solar?.altitude ?: -90f) > -.5f && a.direct > .015f) {
            val radius = u * (.014f + .005f * a.warmth)
            lobe(canvas, sunX, sunY, radius * 5.2f, radius * 5.2f, a.light, a.direct * .42f)
            lobe(canvas, sunX, sunY, radius * 2.1f, radius * 2.1f, a.light, a.direct * .60f)
            paint.color = wallpaperAlpha(0xFFFFF4D7.toInt(), smoothNatural(a.direct * 1.55f) * .97f)
            canvas.drawCircle(sunX, sunY, radius, paint)
        }
        val m = scene.moon ?: return
        if (m.altitude <= 0f || m.fraction < .005f || a.night < .06f) return
        val key = (m.fraction * 1000).roundToInt() * 361 + Math.floorMod(m.angle.roundToInt(), 360)
        if (key != moonKey) {
            val side = 72
            val pixels = IntArray(side * side)
            val zLight = (2 * m.fraction - 1).coerceIn(-1f, 1f)
            val edge = sqrt(1 - zLight * zLight)
            val angle = Math.toRadians(m.angle.toDouble())
            val dx = sin(angle).toFloat() * edge
            val dy = -cos(angle).toFloat() * edge
            for (y in 0 until side) for (x in 0 until side) {
                val nx = (2f * x + 1f) / side - 1f
                val ny = (2f * y + 1f) / side - 1f
                val r2 = nx * nx + ny * ny
                if (r2 >= 1f) continue
                val lit = (nx * dx + ny * dy + sqrt(1f - r2) * zLight).coerceAtLeast(0f)
                pixels[y * side + x] = wallpaperAlpha(0xFFF8EFDE.toInt(), .035f + sqrt(lit) * .95f)
            }
            moon = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
            moonKey = key
        }
        val x = w * (.5f - sin(Math.toRadians(m.azimuth.toDouble())).toFloat() * .32f)
        val y = horizon - sin(Math.toRadians(m.altitude.toDouble())).toFloat() * (horizon - h * .12f)
        val visibility = a.night * (1f - scene.state.cloud * .90f) * (1f - a.veil * .76f)
        lobe(canvas, x, y, u * .095f, u * .095f, 0xFFCCDAF3.toInt(), visibility * .18f * m.fraction)
        paint.color = wallpaperAlpha(Color.WHITE, visibility)
        val r = u * .015f
        rect.set(x - r, y - r, x + r, y + r)
        moon?.let { canvas.drawBitmap(it, null, rect, paint) }
        paint.alpha = 255
    }

    private fun stars(canvas: Canvas, scene: WallpaperScene, a: WallpaperAtmosphere, phase: Float,
        gain: Float, w: Float, depth: Float, u: Float) {
        val cloud = 1f - scene.state.cloud
        val moonlight = scene.moon?.takeIf { it.altitude > 0f }?.fraction ?: 0f
        val visibility = a.night * cloud * cloud * gain * (1f - .74f * moonlight) * (1f - a.veil)
        if (visibility < .016f) return
        canvas.save()
        canvas.rotate(-28f, w * .48f, depth * .32f)
        lobe(canvas, w * .48f, depth * .32f, w * .89f, depth * .10f, 0xFF8785BB.toInt(), visibility * .11f)
        canvas.restore()
        for (i in 0 until STAR_COUNT) {
            val k = i * 4
            val x = grains[k] * w
            val y = if (i < 100) grains[k + 1] * .88f else
                .40f - (grains[k] - .5f) * .46f * w / depth + (grains[k + 1] - .5f) * .16f
            if (y < 0f || y > .88f) continue
            val scale = grains[k + 2]
            val twinkle = .84f + .16f * sin(phase * WALLPAPER_TURN * (1 + i % 3) + grains[k + 3] * 20f)
            val strength = visibility * (1f - y * .66f) * twinkle * (.28f + scale * scale * .72f)
            val color = STAR_COLORS[i % STAR_COLORS.size]
            if (scale > .975f) lobe(canvas, x, y * depth, u * .006f, u * .006f, color, strength * .38f)
            paint.color = wallpaperAlpha(color, strength)
            canvas.drawCircle(x, y * depth, max(.52f, u * (.00058f + scale * scale * .00138f)), paint)
        }
    }

    private fun weatherLayers(canvas: Canvas, art: WallpaperArtwork?, scene: WallpaperScene, a: WallpaperAtmosphere,
        phase: Float, gain: Float, offset: Float, w: Float, depth: Float) {
        val state = scene.state
        val t = phase * WALLPAPER_TURN
        when (state.weather) {
            NaturalWeather.FOG, NaturalWeather.HAZE, NaturalWeather.DUST -> {
                val color = if (state.weather == NaturalWeather.DUST) a.light else a.colors.last()
                val drift = sin(t) * w * .09f
                lobe(canvas, w * .26f + drift, depth * .66f, w * .85f, depth * .18f, color, gain * .40f)
                lobe(canvas, w * .73f - drift, depth * .81f, w * .91f, depth * .10f, color, gain * .52f)
                return
            }
            else -> Unit
        }
        if (art == null || state.cloud < .06f) return
        val amount = state.cloud
        val drift = w * (.015f + state.wind * .045f) * sin(t) + (offset - .5f) * w * .048f
        val ceiling = smoothNatural((amount - .36f) / .55f)
        // Ice filaments converge towards the brighter side, above the low weather deck.
        val cirrus = smoothNatural(amount / .29f) * (1f - ceiling) * gain
        if (cirrus > .012f) {
            canvas.save()
            if (a.lightX < .5f) canvas.scale(-1f, 1f, w * .5f, 0f)
            canvas.translate(-w * .08f + drift * .35f, -depth * .14f)
            canvas.scale(w * 1.18f, depth * 1.14f)
            paint.shader = cirrusLight
            paint.alpha = ((.64f + a.warmth * .29f) * cirrus * 255).roundToInt()
            rect.set(0f, 0f, 1f, 1f)
            canvas.drawRect(rect, paint)
            paint.shader = null
            canvas.restore()
        }
        paint.color = Color.WHITE
        paint.colorFilter = cloudFilter
        if (ceiling > .04f) {
            rect.set(-w * .44f + drift, depth * (.22f - ceiling * .52f),
                w * 1.38f + drift, depth * (.53f - ceiling * .05f))
            paint.alpha = (ceiling * gain * 246).roundToInt()
            canvas.drawBitmap(art.clouds, null, rect, paint)
        }
        canvas.save()
        canvas.scale(-1f, 1f, w * .50f, 0f)
        rect.set(-w * .24f + drift * .53f, depth * (.74f - amount * .22f),
            w * 1.37f + drift * .53f, depth * (.87f + amount * .08f))
        paint.alpha = ((.08f + amount * .68f) * gain * 240).roundToInt()
        canvas.drawBitmap(art.clouds, null, rect, paint)
        canvas.restore()
        paint.colorFilter = null
        paint.alpha = 255
        if (state.weather == NaturalWeather.STORM) {
            val flash = naturalLightning(phase * 108.0) * gain
            lobe(canvas, w * .71f, depth * .26f, w * .63f, depth * .24f, 0xFFD8DFF8.toInt(), flash)
        }
    }

    private fun precipitation(canvas: Canvas, scene: WallpaperScene, phase: Float, level: AmbienceLevel,
        gain: Float, w: Float, h: Float, u: Float) {
        val state = scene.state
        val weather = state.weather
        if (weather != NaturalWeather.RAIN && weather != NaturalWeather.STORM && weather != NaturalWeather.SNOW &&
            weather != NaturalWeather.MIXED && weather != NaturalWeather.ICE) return
        paint.strokeCap = Paint.Cap.ROUND
        repeat(naturalParticleBudget(state, level).coerceAtMost(64)) { i ->
            val k = i * 4
            val depth = .26f + grains[k + 2] * .74f
            val flake = weather == NaturalWeather.SNOW || weather == NaturalWeather.MIXED && i % 2 == 0
            val hail = weather == NaturalWeather.ICE
            val speed = if (flake) 6 + (depth * 7).toInt() else 38 + (depth * 37).toInt()
            val age = (grains[k + 1] + phase * speed) % 1f
            val y = age * (h + u * .09f) - u * .045f
            val sway = if (flake) sin(age * WALLPAPER_TURN + i) * .024f * depth else 0f
            val x = ((grains[k] + age * state.windAcross * .32f + sway + 1f) % 1f) * w
            val ice = flake || hail
            paint.color = wallpaperAlpha(if (ice) 0xFFF8F9FC.toInt() else 0xFFD2E7EE.toInt(),
                gain * (.22f + depth * if (ice) .61f else .33f))
            if (ice) {
                val r = max(.65f, u * (.0008f + depth * depth * if (hail) .0018f else .0034f))
                if (flake && depth > .92f) lobe(canvas, x, y, r * 2.5f, r * 2.5f, 0xFFF2F4FF.toInt(), gain * .14f)
                paint.color = wallpaperAlpha(0xFFF4F6FA.toInt(), gain * (.25f + depth * .6f))
                canvas.drawCircle(x, y, r, paint)
            } else {
                val length = u * (.009f + depth * .026f) * if (state.drizzle) .55f else 1f
                paint.strokeWidth = max(.6f, u * (.00055f + depth * .0011f))
                canvas.drawLine(x, y, x + state.windAcross * length * .72f, y + length, paint)
            }
        }
    }

    private fun overlay(canvas: Canvas, scene: WallpaperScene, showTemperature: Boolean, metrics: Set<String>,
        position: WallpaperTextPosition, lake: Boolean, w: Float, h: Float, u: Float) {
        val readings = scene.readings.filter { it.key in metrics }
        val temperature = scene.temperatureText.takeIf { showTemperature }
        if (temperature == null && readings.isEmpty()) return
        val temperatureY = h * if (lake) .795f else .755f
        val readingY = if (temperature == null) temperatureY else temperatureY + u * .083f
        val lastBaseline = if (readings.isEmpty()) temperatureY else
            readingY + (if (readings.size > 3) u * .105f else 0f) + u * .043f
        val offset = if (position == WallpaperTextPosition.LOWER) h * .93f - lastBaseline else min(0f, h * .90f - lastBaseline)
        val backdrop = if (lake) light.lakeNear else light.colors[3]
        val bright = Color.red(backdrop) * .213f + Color.green(backdrop) * .715f + Color.blue(backdrop) * .072f > 153f
        text.color = if (bright) 0xFF152F41.toInt() else 0xFFF5F6F4.toInt()
        text.setShadowLayer(u * .004f, 0f, u * .0015f, if (bright) 0x42FFFFFF else 0x9C08131B.toInt())
        if (temperature != null) {
            text.typeface = lightTypeface
            text.textSize = u * .082f
            text.alpha = 235
            canvas.drawText(temperature, w * .5f, temperatureY + offset, text)
        }
        val columns = if (readings.size > 3) 2 else readings.size
        if (columns > 0) readings.chunked(columns).forEachIndexed { row, items ->
            val cellWidth = min(w * .84f / items.size, u * .33f)
            val y = readingY + offset + row * u * .105f
            items.forEachIndexed { column, item ->
                val x = w * .5f + (column - (items.size - 1) / 2f) * cellWidth
                text.typeface = Typeface.DEFAULT
                text.alpha = 232
                text.textSize = u * .032f
                while (text.measureText(item.value) > cellWidth * .92f && text.textSize > u * .024f) text.textSize *= .95f
                canvas.drawText(item.value, x, y, text)
                text.textSize = u * .024f
                text.alpha = 202
                canvas.drawText(item.label, x, y + u * .043f, text)
            }
        }
        text.clearShadowLayer()
    }

    private companion object {
        val SKY_STOPS = floatArrayOf(0f, .30f, .59f, .81f, 1f)
        val HALO_STOPS = floatArrayOf(0f, .47f, 1f)
        val STAR_COLORS = intArrayOf(0xFFDAE4FF.toInt(), 0xFFE7EFFF.toInt(), 0xFFFFE2BA.toInt())
        const val STAR_COUNT = 172
        val grains = java.util.Random(70423L).let { random -> FloatArray(STAR_COUNT * 4) { random.nextFloat() } }
        val idleDay = idleWallpaperScene(false)
        val idleNight = idleWallpaperScene(true)
    }
}
