package com.zhisheng.weather.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zhisheng.weather.R
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.model.PrecipitationPhase
import com.zhisheng.weather.ui.components.LocalCityPageMotionRunning
import com.zhisheng.weather.ui.components.LocalSkyRenderCapabilities
import com.zhisheng.weather.ui.components.rememberSkyRenderCapabilities
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp

/** Displacement and velocity of a slice of water. Closed ends reflect the travelling wave. */
internal class RainWaterWaves {
    val heights = FloatArray(65)
    private val speeds = FloatArray(heights.size)
    private var finger: Offset? = null
    private var tilt = 0f
    private var settling = 0f
    private var heldSeconds = 0f
    var touched by mutableStateOf(false)
        private set
    var wake by mutableIntStateOf(0)
        private set
    var seconds by mutableFloatStateOf(.79f)
        private set
    var touchX = .5f
        private set
    var rippleAge = 2f
        private set
    val moving get() = touched || settling > 0f

    fun press(at: Offset) {
        finger = at
        touchX = at.x
        rippleAge = 0f
        touched = true
        heldSeconds = 0f
        impulse(at.x, .72f)
        wake++
    }

    fun move(at: Offset) {
        val old = finger ?: return
        val dx = (at.x - old.x).coerceIn(-.12f, .12f)
        tilt = (tilt + dx * .70f).coerceIn(-.20f, .20f)
        touchX = at.x
        finger = at
    }

    fun release() {
        val at = finger ?: return
        impulse(at.x, if (heldSeconds < .12f) .55f else -.86f)
        finger = null
        rippleAge = 0f
        touched = false
        settling = 2.6f
    }

    fun tap(x: Float) {
        touchX = x
        rippleAge = 0f
        impulse(x, 1.35f)
        settling = 2.6f
        wake++
    }

    private fun impulse(x: Float, strength: Float) {
        for (i in speeds.indices) {
            val d = (i.toFloat() / speeds.lastIndex - x) * 9f
            val w = (1f - d * d).coerceAtLeast(0f)
            speeds[i] += strength * w * w
        }
    }

    fun advance(delta: Float) {
        val elapsed = delta.coerceIn(0f, .05f)
        // The finite-difference solver stays stable across display rates and long frames.
        val steps = ceil(elapsed * 120f).toInt().coerceAtLeast(1)
        val dt = elapsed / steps
        val at = finger
        repeat(steps) {
            for (i in heights.indices) {
                val x = i.toFloat() / heights.lastIndex
                val h = heights[i]
                val curvature = heights[(i - 1).coerceAtLeast(0)] + heights[(i + 1).coerceAtMost(heights.lastIndex)] - 2f * h
                var drive = (x - .5f) * -tilt * 55f
                if (at != null) {
                    val d = abs(x - at.x) * 7f
                    val dent = (1f - d * d).coerceAtLeast(0f)
                    val shoulder = (1f - abs(d - 1.25f) * 1.8f).coerceAtLeast(0f)
                    drive += (dent * dent - .46f * shoulder) * (4.8f + 4.6f * at.y)
                }
                speeds[i] += (curvature * 1300f - 16f * h - 3.5f * speeds[i] + drive) * dt
            }
            for (i in heights.indices) heights[i] = (heights[i] + speeds[i] * dt).coerceIn(-.24f, .24f)
            tilt *= 1f - 3.8f * dt
        }
        settling = (settling - elapsed).coerceAtLeast(0f)
        if (touched) heldSeconds += elapsed
        rippleAge = if (touched) (rippleAge + elapsed) % 1.4f else minOf(2f, rippleAge + elapsed)
        seconds = (seconds + elapsed) % 120f
    }
}

@Composable
internal fun RainWaterSurface(reading: RainReading?, immersive: Boolean, modifier: Modifier = Modifier,
    entryX: Float? = null, ambientMotion: Boolean = true) {
    val water = remember { RainWaterWaves() }
    val rate = reading?.rate ?: 0f
    val wet = rate >= Nowcast.WET_THRESHOLD
    val known = reading != null
    val phase = reading?.phase ?: PrecipitationPhase.NONE
    val strength = if (wet) 1f - exp(-rate / 5.5f) else 0f
    val target = if (wet) .21f + .76f * strength else .035f
    val caps = LocalSkyRenderCapabilities.current ?: rememberSkyRenderCapabilities()
    val motion = caps.animationsEnabled && !caps.powerSave
    val fill = animateFloatAsState(target, if (motion) spring(dampingRatio = .78f, stiffness = 105f) else snap(), label = "Water level")
    val light = LocalZhishengPalette.current.isLight
    val glass = remember(light, phase) { RainGlassColors(light, phase) }
    val caustics = ImageBitmap.imageResource(R.drawable.nowcast_water_caustics).asAndroidBitmap()
    var visible by remember { mutableStateOf(false) }
    var entryInGlass by remember(entryX) { mutableStateOf<Float?>(null) }
    val running = motion && LocalCityPageMotionRunning.current && visible && known
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running, entryInGlass) {
        if (running && water.wake == 0) entryInGlass?.let(water::tap)
    }
    LaunchedEffect(water, lifecycle, running, wet, ambientMotion, water.wake, caps.lowMemory) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previous = 0L
            while ((wet && ambientMotion) || water.moving) {
                if (!water.moving || caps.lowMemory) delay(20)
                withFrameNanos { frame ->
                    if (previous != 0L) water.advance((frame - previous) / 1_000_000_000f)
                    previous = frame
                }
            }
        }
    }
    val haptic = LocalHapticFeedback.current
    val touchLabel = uiText("拨动水面", LocalAppLanguage.current)
    fun tapWater() {
        if (motion) water.tap(.5f)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val accessible = if (immersive && known) Modifier.semantics {
        contentDescription = touchLabel
        onClick(label = touchLabel) { tapWater(); true }
    }.onKeyEvent {
        if (it.type == KeyEventType.KeyUp && it.key in listOf(Key.Enter, Key.Spacebar, Key.DirectionCenter)) {
            tapWater(); true
        } else false
    }.focusable() else Modifier
    Box(modifier.then(accessible).onGloballyPositioned {
        val bounds = it.boundsInWindow()
        visible = bounds.width > 1f && bounds.height > 1f
        if (entryX != null && entryInGlass == null && it.size.width > 0) {
            val pageX = entryX * it.findRootCoordinates().size.width
            entryInGlass = ((pageX - it.positionInRoot().x) / it.size.width).coerceIn(0f, 1f)
        }
    }.then(if (!known) Modifier else Modifier.pointerInput(water, immersive, motion, haptic) {
        fun normalized(p: Offset) = Offset((p.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            (p.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (motion) water.press(normalized(down.position))
            var dragging = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                    val delta = change.position - down.position
                    if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                        if (!immersive || abs(delta.y) >= abs(delta.x)) break
                        dragging = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (dragging) change.consume()
                    if (!change.pressed) {
                        if (immersive && !dragging) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        break
                    }
                    if (motion) water.move(normalized(change.position))
                }
            } finally { water.release() }
        }
    }).graphicsLayer().drawWithCache {
        val painter = RainGlassPainter(size, density, glass, immersive, caustics)
        onDrawBehind { with(painter) { drawWater(water, fill.value, strength, known, wet, phase) } }
    })
}
