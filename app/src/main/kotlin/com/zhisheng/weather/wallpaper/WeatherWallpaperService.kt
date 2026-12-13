package com.zhisheng.weather.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.WallpaperTextPosition
import com.zhisheng.weather.data.WallpaperComposition
import com.zhisheng.weather.data.CityRepository
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.data.WeatherCache
import com.zhisheng.weather.data.WeatherRepository
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.widget.WidgetRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The wallpaper shares hourly desktop refreshes; local sunlight keeps moving without a network. */
class WeatherWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = WeatherEngine()

    private inner class WeatherEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        private var loop: Job? = null
        private var nextRead = 0L
        private var nextSky = 0L
        private var offsetDraw: Job? = null
        private var lastDraw = 0L
        private var shown = false
        private var surfaceReady = false
        private var hardwareCanvas = true
        private var destroyed = false
        private var frame = WallpaperFrame()
        private var appearance = WallpaperAppearance()
        private val renderer = WeatherWallpaperRenderer()
        private var xOffset = 0.5f
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { restart() }
        }
        private var receiverRegistered = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            if (!isPreview) WeatherWallpaperUsage.started(this)
            setTouchEventsEnabled(false)
            scope.launch {
                combine(SettingsRepository.wallpaperShowTemperature, SettingsRepository.wallpaperMetrics,
                    SettingsRepository.wallpaperTextPosition, SettingsRepository.wallpaperComposition,
                    SettingsRepository.wallpaperAmbience, ::WallpaperAppearance).collect {
                    val cadenceChanged = appearance.level != it.level
                    appearance = it
                    if (canRun()) {
                        if (cadenceChanged) restart(reload = false) else drawFrame()
                    }
                }
            }
            scope.launch {
                renderer.artwork = withContext(Dispatchers.IO) { WallpaperArtwork.load(resources) }
                if (canRun()) drawFrame()
            }
            // System-only broadcasts: no exported app event or location receiver.
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    registerReceiver(receiver, filter)
                }
                receiverRegistered = true
            } catch (_: SecurityException) {
                // Some vendor hosts restrict dynamic receivers. Visibility callbacks
                // still stop/start the loop, whose every iteration checks screen state.
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            shown = visible
            if (visible && !isPreview) WidgetRefresh.scheduleWeather(applicationContext)
            restart()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            hardwareCanvas = true
            restart()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            restart()
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xOffsetStep: Float,
            yOffsetStep: Float, xPixelOffset: Int, yPixelOffset: Int) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            // The ridge and its reflection move together, behind the nearer clouds.
            if (this.xOffset == xOffset) return
            this.xOffset = xOffset
            if (!canRun() || offsetDraw?.isActive == true || power.isPowerSaveMode) return
            offsetDraw = scope.launch {
                delay((lastDraw + WeatherWallpaperPolicy.FRAME_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                if (canRun()) drawFrame()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            restart()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            destroyed = true
            if (!isPreview) WeatherWallpaperUsage.stopped(this)
            loop?.cancel()
            scope.cancel()
            if (receiverRegistered) {
                try { unregisterReceiver(receiver) }
                catch (_: IllegalArgumentException) { /* Already unregistered by the host. */ }
            }
            receiverRegistered = false
            super.onDestroy()
        }

        private fun canRun() = WeatherWallpaperPolicy.canRun(shown, surfaceReady, destroyed) && power.isInteractive

        private fun restart(reload: Boolean = true) {
            loop?.cancel()
            offsetDraw?.cancel()
            loop = null
            if (!canRun()) return
            if (reload) nextRead = 0L
            // Keep the last frame across surface callbacks; the cache read validates its city next.
            drawFrame()
            loop = scope.launch {
                while (isActive && canRun()) {
                    val elapsed = SystemClock.elapsedRealtime()
                    if (elapsed >= nextRead) {
                        frame = readFrame()
                        nextRead = SystemClock.elapsedRealtime() + WeatherWallpaperPolicy.CACHE_CHECK_MS
                        nextSky = 0L
                    }
                    if (elapsed >= nextSky) {
                        frame.city?.let { city -> frame = frame.copy(scene = buildWallpaperScene(
                            frame.weather ?: WeatherData(), city, System.currentTimeMillis(), frame.unit)) }
                        nextSky = elapsed + WeatherWallpaperPolicy.SKY_CHECK_MS
                    }
                    if (!canRun()) break
                    drawFrame()
                    delay(WeatherWallpaperPolicy.frameDelay(power.isInteractive, power.isPowerSaveMode,
                        frame.scene?.condition != null, frame.scene?.state?.weather.hasWallpaperPrecipitation(),
                        appearance.level != AmbienceLevel.OFF && !power.isPowerSaveMode && frame.scene?.condition != null))
                }
            }
        }

        private suspend fun readFrame(): WallpaperFrame = try {
            withContext(Dispatchers.IO) {
                val city = CityRepository.selectedCity.first()
                    ?: return@withContext WallpaperFrame()
                val cached = WeatherCache.load(applicationContext, city)
                val now = System.currentTimeMillis()
                if (!isPreview && (cached == null || cached.data.fetchedAt?.let {
                        now < it || now - it >= WeatherWallpaperPolicy.WEATHER_REFRESH_MS
                    } != false || !WeatherRepository.cacheCompatible(cached.data, SettingsRepository.sourcePref.first()))) {
                    WidgetRefresh.request(applicationContext)
                }
                if (cached == null || !WeatherWallpaperPolicy.isFresh(cached.savedAtMillis, cached.data.updateTime, now) ||
                    !WeatherRepository.cacheCompatible(cached.data, SettingsRepository.sourcePref.first())) {
                    return@withContext WallpaperFrame(city = city)
                }
                WallpaperFrame(city = city, weather = cached.data, unit = SettingsRepository.tempUnit.first())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            WallpaperFrame()
        }

        private fun drawFrame() {
            if (!canRun() || !surfaceHolder.surface.isValid) return
            var canvas: Canvas? = null
            try {
                canvas = if (hardwareCanvas) {
                    try { surfaceHolder.lockHardwareCanvas() }
                    catch (_: UnsupportedOperationException) {
                        hardwareCanvas = false
                        surfaceHolder.lockCanvas()
                    } catch (_: IllegalStateException) {
                        hardwareCanvas = false
                        surfaceHolder.lockCanvas()
                    }
                } else surfaceHolder.lockCanvas()
                if (canvas == null) return
                render(canvas)
                lastDraw = SystemClock.elapsedRealtime()
            } catch (_: IllegalArgumentException) {
                // Surface teardown can race the compositor. Retry only while visible.
            } catch (_: IllegalStateException) {
                // Surface no longer drawable.
            } finally {
                canvas?.let {
                    try { surfaceHolder.unlockCanvasAndPost(it) }
                    catch (_: IllegalArgumentException) { }
                    catch (_: IllegalStateException) { }
                }
            }
        }

        private fun render(canvas: Canvas) {
            val phase = if (power.isPowerSaveMode) 0f else (SystemClock.elapsedRealtime() % 120_000L) / 120_000f
            val scene = frame.scene
            if (scene == null) {
                renderer.drawIdle(canvas, appearance.composition)
                return
            }
            renderer.draw(canvas, scene, phase, appearance.level, appearance.showTemperature, xOffset,
                metrics = appearance.metrics, textPosition = appearance.position, composition = appearance.composition)
        }
    }
}

private data class WallpaperAppearance(
    val showTemperature: Boolean = false, val metrics: Set<String> = emptySet(),
    val position: WallpaperTextPosition = WallpaperTextPosition.HIDDEN,
    val composition: WallpaperComposition = WallpaperComposition.LAKE, val level: AmbienceLevel = AmbienceLevel.VIVID,
)

private data class WallpaperFrame(
    val scene: WallpaperScene? = null,
    val city: City? = null,
    val weather: WeatherData? = null,
    val unit: String = "c",
)
