package com.zhisheng.weather.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.theme.LocalZhishengChrome

internal data class RainLandingSurface(val cityKey: String?, val weather: WeatherData?, val bounds: Rect)

/** Each retained city owns its edge and removes only its own registration. */
internal class RainLandingRegistry {
    private val surfaces = mutableStateMapOf<Any, RainLandingSurface>()
    fun update(owner: Any, cityKey: String?, weather: WeatherData?, bounds: Rect) {
        surfaces[owner] = RainLandingSurface(cityKey, weather, bounds)
    }
    fun updateWeather(owner: Any, cityKey: String?, weather: WeatherData?) {
        surfaces[owner]?.let { surfaces[owner] = it.copy(cityKey = cityKey, weather = weather) }
    }
    fun remove(owner: Any) { surfaces.remove(owner) }
    fun snapshot(): List<RainLandingSurface> = surfaces.values.toList()
}

internal val LocalRainLanding = staticCompositionLocalOf<RainLandingRegistry?> { null }

/** Real module bounds follow both page translation and vertical scrolling. */
@Composable
internal fun RainLandingTarget(enabled: Boolean, cityKey: String? = null, weather: WeatherData? = null,
    content: @Composable () -> Unit) {
    val landing = LocalRainLanding.current
    if (!enabled || landing == null) { content(); return }
    val owner = remember { Any() }
    DisposableEffect(landing, owner) { onDispose { landing.remove(owner) } }
    SideEffect { landing.updateWeather(owner, cityKey, weather) }
    Box(Modifier.onGloballyPositioned { coordinates ->
        val origin = coordinates.positionInRoot()
        landing.update(owner, cityKey, weather, Rect(origin.x, origin.y,
            origin.x + coordinates.size.width, origin.y + coordinates.size.height))
    }) { content() }
}

@Composable
internal fun RainLandingOverlay(state: NaturalLightState, palette: NaturalLightPalette,
    level: AmbienceLevel, clock: State<Double>, landing: RainLandingRegistry,
    root: () -> Offset, parallax: () -> Float, skyFrame: () -> NaturalSkyFrame? = { null },
    terminal: Boolean = false) {
    if (level == AmbienceLevel.OFF) return
    val inset = LocalZhishengChrome.current.pagePadding
    val preview = LocalNaturalPreviewPhase.current
    val quality = LocalSkyRenderQuality.current
    val budget = LocalSkyRenderBudget.current ?: quality
    val pagingFraction = LocalSkyPagingFraction.current
    val pagingActive = LocalSkyPagingActive.current
    val heldPhase = remember { doubleArrayOf(0.0) }
    val fallback = remember(state, palette) { NaturalSkyFrame(state, palette) }
    val gain = when (level) { AmbienceLevel.SUBTLE -> .48f; AmbienceLevel.VIVID -> .76f; else -> 1f }
    Box(Modifier.fillMaxSize().drawWithCache {
        val margin = inset.toPx() + 20.dp.toPx()
        val width = size.width
        val height = size.height
        val minimumTop = 140.dp.toPx()
        val planes by derivedStateOf {
            val origin = root()
            visibleRainLandingPlanes(landing.snapshot().map { surface ->
                RainLandingPlane(surface.cityKey, surface.weather?.current?.condition,
                    surface.bounds.left - origin.x + margin, surface.bounds.right - origin.x - margin,
                    surface.bounds.top - origin.y)
            }, width, height, minimumTop)
        }
        onDrawBehind {
            val frame = skyFrame() ?: fallback
            if (frame.liquidRainWeight < .001f && frame.weatherWeights[NaturalWeather.ICE.ordinal] < .001f) return@onDrawBehind
            val visiblePalette = if (terminal) palette else frame.palette
            val retreat = 1f - smoothNatural(parallax() / density / 440f)
            if (retreat < .01f) return@onDrawBehind
            val contacts = planes
            val visibility = gain * retreat * skyPagingParticleScale(pagingFraction(), pagingActive())
            if (visibility < .01f) return@onDrawBehind
            val phase = preview ?: if (quality == SkyRenderQuality.STATIC) heldPhase[0] else {
                clock.value.also { heldPhase[0] = it }
            }
            contacts.forEach { plane ->
                if (plane.freezing) drawNaturalFrostEdge(visiblePalette, phase, visibility * frame.liquidRainWeight,
                    Offset(plane.left, plane.top), Offset(plane.right, plane.top), inward = Offset(0f, -1f))
            }
            for ((local, weight) in frame.exposures) {
                if (local.weather == NaturalWeather.ICE) {
                    drawHailContacts(contacts.filter { it.condition == WeatherCondition.HAIL }, phase,
                        visibility * weight, visiblePalette, local, terminal)
                    continue
                }
                val liquid = when (local.weather) {
                    NaturalWeather.RAIN, NaturalWeather.STORM -> weight
                    NaturalWeather.MIXED -> weight * .5f
                    else -> 0f
                }
                val opacity = visibility * liquid
                if (opacity < .002f) continue
                drawScreenWater(local, visiblePalette, phase, opacity, terminal)
                if (contacts.isNotEmpty()) drawContactDrops(local, visiblePalette, contacts.filter { hasLiquidRain(it.condition) }, phase,
                    opacity, gain, budget.particleScale, terminal)
            }
        }
    })
}

private fun DrawScope.drawContactDrops(visibleState: NaturalLightState, visiblePalette: NaturalLightPalette,
    contacts: List<RainLandingPlane>, phase: Double, visibility: Float, gain: Float, scale: Float, terminal: Boolean) {
    val count = rainLandingParticleBudget(visibleState.intensity, visibleState.drizzle, gain, scale) / 2
    val shaft = rainShaftStrength(visibleState)
    clipRect {
        repeat(count) { i ->
            sampleRainFlight(phase, i + 137, visibleState.intensity, visibleState.drizzle) drops@{ progress, lane, depth, seconds ->
                val x = lane * size.width
                val plane = rainLandingContact(contacts, x) ?: return@drops
                val edge = plane.top
                val top = maxOf(0f, edge - 80.dp.toPx())
                val alpha = visibility * (.20f + depth * depth * .56f)
                if (alpha < .002f) return@drops
                val fallFraction = (1f - RAIN_SPLASH_SECONDS / seconds).coerceAtLeast(.1f)
                val slope = rainSlope(visibleState)
                val speed = RAIN_FLIGHT_DP.dp.toPx() / seconds
                val pathHeight = speed * seconds * fallFraction
                if (progress < fallFraction) {
                    val y = edge - pathHeight * (1f - progress / fallFraction)
                    if (y < top) return@drops
                    val head = Offset(x - (edge - y) * slope, y)
                    val fadeIn = smoothNatural((y - top) / 40.dp.toPx())
                    clipRect(top = top, bottom = minOf(edge, size.height)) {
                        if (terminal) {
                            val tail = (4f + 6f * depth).dp.toPx()
                            drawLine(visiblePalette.particle.copy(alpha = alpha * fadeIn),
                                head - Offset(slope * tail, tail), head, 1.dp.toPx())
                        } else drawRainStreak(head, Offset(slope * speed, speed), depth, visiblePalette,
                            alpha * fadeIn, visibleState.drizzle, shaft)
                    }
                } else if (!plane.freezing && depth > .54f) {
                    val age = (progress - fallFraction) * seconds
                    repeat(if (visibleState.drizzle) 2 else 3) beads@{ bead ->
                        val drop = rainSplashBead(i, bead, age, visibleState.windAcross) ?: return@beads
                        val center = Offset(x + drop.xDp.dp.toPx(), edge + drop.yDp.dp.toPx())
                        if (center.x >= plane.left && center.x < plane.right) {
                            val r = drop.radiusDp.dp.toPx()
                            if (terminal) drawRect(visiblePalette.particle.copy(alpha = alpha * drop.opacity),
                                center - Offset(r, r), Size(2f * r, 2f * r))
                            else drawNaturalWaterBead(center, r, visiblePalette, alpha * drop.opacity)
                        }
                    }
                }
            }
        }
    }
}
