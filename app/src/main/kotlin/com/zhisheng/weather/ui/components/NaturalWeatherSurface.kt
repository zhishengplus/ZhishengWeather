package com.zhisheng.weather.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.weatherPresentationTime
import com.zhisheng.weather.ui.theme.*
import kotlinx.coroutines.flow.collectLatest

internal val LocalNaturalLight = staticCompositionLocalOf<NaturalLightPalette?> { null }
internal val LocalNaturalPreviewPhase = staticCompositionLocalOf<Double?> { null }
internal val LocalSolarSkyPreview = staticCompositionLocalOf<SolarSkyState?> { null }
internal data class HomeBackdrop(val layer: GraphicsLayer, val origin: Offset, val owner: android.view.View,
    val isUniform: () -> Boolean = { false })
internal val LocalHomeBackdrop = compositionLocalOf<HomeBackdrop?> { null }

/** Sibling draw layers subscribe to the same interpolated frame, including a dry-to-wet
 * gesture that has no precipitation clock subscription at its starting endpoint. */
internal class PresentedSky {
    var read: () -> NaturalSkyFrame? = { null }
}

/** One native atmospheric field behind the complete page; content gets its own display list. */
@Composable
internal fun NaturalWeatherSurface(
    weather: WeatherData?, level: AmbienceLevel, night: Boolean,
    modifier: Modifier = Modifier, active: Boolean = true, parallax: () -> Float = { 0f },
    city: City? = null, livingSkyOverride: Boolean? = null,
    pagingTransition: SkyPagingTransition? = null,
    pagingFraction: () -> Float = { 0f }, pagingActive: () -> Boolean = { false },
    content: @Composable BoxScope.() -> Unit,
) {
    val terminal = !isPhosphorVista
    val now = weatherPresentationTime()
    val minutes = weather?.utcOffsetSeconds?.let { Math.floorMod(now / 60_000L + it / 60L, 1440L).toInt() }
        ?: java.time.LocalTime.now().let { it.hour * 60 + it.minute }
    val livingSky = !terminal && (livingSkyOverride ?: if (LocalInspectionMode.current) false else
        SettingsRepository.livingSky.collectAsState(initial = false).value)
    val calculatedSolar = remember(livingSky, level, city?.latitude, city?.longitude, now / 60_000L) {
        if (livingSky && level != AmbienceLevel.OFF) solarSkyState(city?.latitude, city?.longitude, now) else null
    }
    val solar = if (livingSky && level != AmbienceLevel.OFF) LocalSolarSkyPreview.current ?: calculatedSolar else null
    val state = naturalLightState(weather, night, minutes, now, solar)
    val colors = weatherScenePalette(state, LocalZhishengPalette.current.isLight)
    val capabilities = rememberSkyRenderCapabilities()
    val quality = skyRenderQuality(capabilities, active, level != AmbienceLevel.OFF)
    val budget = rememberSkyRenderBudget(quality, capabilities)
    val light = LocalZhishengPalette.current.isLight
    val pagingFrames = remember(pagingTransition, livingSky, level, light, now / 60_000L) {
        pagingTransition?.let { endpoints ->
            fun frame(endpoint: SkyCityFrame): NaturalSkyFrame {
                val localMinutes = endpoint.weather.utcOffsetSeconds?.let { Math.floorMod(now / 60_000L + it / 60L, 1440L).toInt() }
                    ?: minutes
                val localSolar = if (livingSky && level != AmbienceLevel.OFF)
                    solarSkyState(endpoint.city?.latitude, endpoint.city?.longitude, now) else null
                val localState = naturalLightState(endpoint.weather, endpoint.night, localMinutes, now, localSolar)
                return NaturalSkyFrame(localState, weatherScenePalette(localState, light), identity = endpoint.city?.locationKey)
            }
            frame(endpoints.from) to frame(endpoints.to)
        }
    }
    val existingClock = LocalVistaGlowPhase.current
    val ownClock = if (!LocalVistaSoftGlow.current) rememberVistaGlowPhase(quality != SkyRenderQuality.STATIC) else existingClock
    val phaseMemory = remember(ownClock) { SkyPhaseClock(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { ownClock.value }) }
    val clockRunning by rememberUpdatedState(active && quality != SkyRenderQuality.STATIC)
    SideEffect { if (!clockRunning) phaseMemory.pause() }
    // Keep the same cloud/particle phase on pause and resume, even if the app's shared clock moves.
    val clock = remember(ownClock, phaseMemory) {
        object : State<Double> {
            override val value: Double get() = phaseMemory.sample(
                if (clockRunning) ownClock.value else 0.0, clockRunning)
        }
    }
    val landing = remember { RainLandingRegistry() }
    val pixelsPerDp = LocalDensity.current.density
    val scrollPosition by rememberUpdatedState(parallax)
    val nearTop by remember(pixelsPerDp) { derivedStateOf { scrollPosition() < 440f * pixelsPerDp } }
    val movingField = state.hasFastMotion || (pagingActive() && pagingFrames?.let {
        it.first.state.hasFastMotion || it.second.state.hasFastMotion } == true)
    var fadingPrecipitation by remember { mutableStateOf(movingField) }
    LaunchedEffect(movingField) {
        if (!movingField && fadingPrecipitation) kotlinx.coroutines.delay(1000)
        fadingPrecipitation = movingField
    }
    val precipitationClock = rememberVistaGlowPhase((movingField || fadingPrecipitation) && nearTop && quality != SkyRenderQuality.STATIC,
        followDisplay = budget == SkyRenderQuality.HIGH)
    val presented = remember { PresentedSky() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    if (terminal) {
        val chrome = LocalZhishengPalette.current
        val phosphor = remember(chrome) {
            NaturalLightPalette(chrome.bg, chrome.bg, chrome.bg, chrome.mint, chrome.cyan, chrome.mint)
        }
        CompositionLocalProvider(LocalVistaGlowPhase provides clock, LocalSkyRenderCapabilities provides capabilities,
            LocalRainLanding provides landing, LocalSkyPagingFraction provides pagingFraction, LocalSkyPagingActive provides pagingActive,
            LocalSkyRenderQuality provides quality, LocalSkyRenderBudget provides budget) {
            Box(modifier.zhishengScreen().onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
                NaturalWeatherBackdrop(state, colors, level, active, parallax, pagingFrames = pagingFrames,
                    pagingFraction = pagingFraction, pagingActive = pagingActive, identity = city?.locationKey,
                    particleClock = precipitationClock, terminal = true, presented = presented)
                Box(Modifier.fillMaxSize().graphicsLayer(), content = content)
                RainLandingOverlay(state, phosphor, level, precipitationClock, landing, { rootOrigin }, parallax,
                    skyFrame = { presented.read() }, terminal = true)
            }
        }
        return
    }
    val backdropLayer = rememberGraphicsLayer()
    CompositionLocalProvider(LocalRainLanding provides landing, LocalNaturalLight provides colors, LocalVistaGlowPhase provides clock,
        LocalSkyRenderQuality provides quality, LocalSkyRenderBudget provides budget,
        LocalSkyPagingFraction provides pagingFraction, LocalSkyPagingActive provides pagingActive,
        LocalSkyRenderCapabilities provides capabilities,
        LocalWeatherGlassEnvironment provides WeatherGlassEnvironment(
            frame = { presented.read() ?: NaturalSkyFrame(state, colors) }, phase = precipitationClock, active = active,
            quality = quality, budget = budget, level = level, paging = pagingActive),
        LocalHomeBackdrop provides HomeBackdrop(backdropLayer, rootOrigin, androidx.compose.ui.platform.LocalView.current,
            isUniform = { !nearTop })) {
        Box(modifier.onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
            NaturalWeatherBackdrop(state, colors, level, active, parallax,
                pagingFrames = pagingFrames, pagingFraction = pagingFraction, pagingActive = pagingActive,
                identity = city?.locationKey, particleClock = precipitationClock,
                presented = presented,
                skyModifier = Modifier.drawWithContent {
                    backdropLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(backdropLayer)
                })
            Box(Modifier.fillMaxSize().graphicsLayer(), content = content)
            RainLandingOverlay(state, colors, level, precipitationClock, landing, { rootOrigin }, parallax, skyFrame = { presented.read() })
        }
    }
}

private typealias NaturalFrame = NaturalSkyFrame

/** Draw memory is deliberately not Snapshot state: sampling never requests another frame. */
private class SkyDisplayMemory {
    var frame: NaturalFrame? = null
    var paging = false
    var expectedEndpoint: NaturalFrame? = null
    var dragAnchor: NaturalFrame? = null
    var dragAnchorKey: String? = null
    val path = SkyDragPath()
}

@Composable
internal fun NaturalWeatherBackdrop(
    state: NaturalLightState, colors: NaturalLightPalette, level: AmbienceLevel,
    active: Boolean = true, parallax: () -> Float = { 0f }, modifier: Modifier = Modifier,
    pagingFrames: Pair<NaturalSkyFrame, NaturalSkyFrame>? = null,
    pagingFraction: () -> Float = { 0f }, pagingActive: () -> Boolean = { false },
    onFrame: (NaturalSkyFrame) -> Unit = {},
    identity: String? = null, particleClock: State<Double>? = null, skyModifier: Modifier = Modifier,
    terminal: Boolean = false, presented: PresentedSky? = null,
) {
    val clock = LocalVistaGlowPhase.current
    val sourcePeriod = if (LocalVistaSoftGlow.current) LocalVistaGlowLevel.current.cycleSeconds else 72.0
    val previewPhase = LocalNaturalPreviewPhase.current
    val preview = LocalInspectionMode.current
    val capabilities = LocalSkyRenderCapabilities.current ?: rememberSkyRenderCapabilities()
    val enabled = level != AmbienceLevel.OFF
    val sky = rememberOpticalSky(enabled && !terminal, capabilities.lowMemory)
    val quality = skyRenderQuality(capabilities, active, enabled)
    val budget = LocalSkyRenderBudget.current ?: rememberSkyRenderBudget(quality, capabilities)
    val surfaceAir = rememberBoundaryAir()
    val rainVeil = remember(preview, capabilities.apiLevel >= 33) {
        lazy(LazyThreadSafetyMode.NONE) {
            if (!preview && capabilities.apiLevel >= 33 && android.os.Build.VERSION.SDK_INT >= 33)
                runCatching { RainVeil() }.onFailure {
                    android.util.Log.w("RainVeil", "Distant rain shader unavailable; retaining original Canvas weather", it)
                }.getOrNull() else null
        }
    }
    val target = remember(state, colors, identity) { NaturalFrame(state, colors, identity = identity) }
    val particles = particleClock ?: rememberVistaGlowPhase(state.hasFastMotion && quality != SkyRenderQuality.STATIC,
        followDisplay = budget == SkyRenderQuality.HIGH)
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val transition = remember { Animatable(1f) }
    val displayed = remember { SkyDisplayMemory() }
    val currentTarget by rememberUpdatedState(target)
    val currentPaging by rememberUpdatedState(pagingActive)
    LaunchedEffect(active, quality) {
        snapshotFlow { currentTarget to currentPaging() }.collectLatest { (next, paging) ->
            if (!active || paging) return@collectLatest
            if (quality == SkyRenderQuality.STATIC && next == to && displayed.frame != null) {
                // Pausing midway through a weather blend keeps exactly that image. A subsequent
                // explicit weather update can replace it once; resuming continues toward its target.
                from = displayed.frame!!
                to = displayed.frame!!
                transition.snapTo(1f)
                return@collectLatest
            }
            // Pager settlement can precede selected-city delivery. Retain its exact last sky meanwhile.
            val waitingForSelection = displayed.paging && displayed.expectedEndpoint?.identity?.let { it != next.identity } == true
            val destination = if (waitingForSelection) displayed.frame ?: next else next
            if (destination != to || displayed.paging) {
                from = displayed.frame ?: from.mix(to, transition.value)
                to = destination
                transition.snapTo(0f)
            }
            if (!waitingForSelection) {
                displayed.paging = false
                displayed.expectedEndpoint = null
                displayed.path.reset()
            }
            if (preview || quality == SkyRenderQuality.STATIC || from == to) transition.snapTo(1f)
            else if (transition.value < 1f) transition.animateTo(1f, tween(960,
                easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    val levelGain = when (level) { AmbienceLevel.OFF -> 0f; AmbienceLevel.SUBTLE -> 0.52f; AmbienceLevel.VIVID -> 0.76f; AmbienceLevel.INTENSE -> 1f }
    val heldPhase = remember { doubleArrayOf(Double.NaN) }
    val heldRainPhase = remember { doubleArrayOf(.173) }
    val travel = remember { CloudAdvection() }
    val rainLayer = rememberGraphicsLayer()
    // Both draw passes read the same interpolated state in the same frame. Publishing from
    // one draw pass to the other via mutableState would leave particles one frame behind.
    val frameState = remember(active, target, pagingFrames, pagingActive, pagingFraction) {
        derivedStateOf {
            val paging = pagingActive()
            val anchor = if (displayed.paging) displayed.dragAnchor else displayed.frame
            val anchorKey = if (displayed.paging) displayed.dragAnchorKey else target.identity
            fun endpoint(frame: NaturalFrame) = if (anchorKey != null && frame.identity == anchorKey)
                anchor?.copy(identity = frame.identity) ?: frame else frame
            when {
                !active -> displayed.frame ?: from.mix(to, transition.value)
                paging && pagingFrames == null -> {
                    displayed.path.hold()
                    displayed.frame ?: from.mix(to, transition.value)
                }
                paging && pagingFrames != null -> displayed.path.sample(endpoint(pagingFrames.first),
                    endpoint(pagingFrames.second), pagingFraction(), displayed.frame)
                displayed.paging -> displayed.frame ?: target
                else -> from.mix(to, transition.value)
            }
        }
    }
    val renderedFrame by frameState
    SideEffect { presented?.read = { renderedFrame } }
    fun sampleSky(): NaturalFrame {
        val paging = pagingActive()
        val fraction = pagingFraction().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (paging && !displayed.paging) {
            displayed.dragAnchor = displayed.frame
            displayed.dragAnchorKey = target.identity
        }
        val frame = renderedFrame
        displayed.frame = frame
        onFrame(frame)
        if (paging) {
            displayed.paging = true
            displayed.expectedEndpoint = if (pagingFrames == null) null else when {
                fraction < .001f -> pagingFrames.first
                fraction > .999f -> pagingFrames.second
                else -> null
            }
        }
        return frame
    }
    val thunderVisible by remember(frameState) { derivedStateOf { presentedThunder(renderedFrame) > .001f } }
    val epoch = remember(thunderVisible, particles) {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { particles.value }
    }
    val stormClock = remember(particles, epoch) { derivedStateOf { stormScenePhase(particles.value, epoch) } }
    if (terminal) {
        ClassicWeatherField(::sampleSky, level, active, parallax, particles, clock, stormClock)
        return
    }
    val materialGain by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (sky == null) 0f else 1f,
        animationSpec = if (quality == SkyRenderQuality.STATIC || preview) androidx.compose.animation.core.snap()
            else tween(320),
        label = "skyMaterials")
    Box(modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().then(skyModifier).graphicsLayer().drawWithCache {
            val cloudBrush = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = .38f), Color.Transparent),
                center = Offset.Zero, radius = 1f)
            val glowBrush = Brush.radialGradient(listOf(Color.White, Color.Transparent), center = Offset.Zero, radius = 1f)
            onDrawBehind {
                val frame = sampleSky()
                val scroll = (parallax() / density).coerceAtLeast(0f)
                val retreat = 1f - smoothNatural(scroll / 440f)
                if (retreat == 0f) {
                    travel.pause()
                    drawRect(frame.palette.base)
                    return@onDrawBehind
                }
                val gain = levelGain * retreat
                val horizon = minOf(size.height * .80f, size.width.coerceIn(300.dp.toPx(), 460.dp.toPx())) -
                    scroll.coerceAtMost(440f).dp.toPx() * .07f
                val thunder = presentedThunder(frame)
                val changesWithTime = frame.optics.changesWithTime || thunder > .001f || frame.liquidRainWeight > .001f ||
                    frame.exposures.any { it.state.weather.hasSuspendedAir || it.state.thermal != com.zhisheng.weather.model.ThermalModifier.NONE }
                val moving = changesWithTime && active && quality != SkyRenderQuality.STATIC
                val phase = previewPhase ?: if (preview) .173 else {
                    if (moving) heldPhase[0] = clock.value
                    heldPhase[0].takeIf { it.isFinite() } ?: .173
                }
                // Let slow sky passes sample the physical gust without subscribing to display frames.
                val windPhase = previewPhase ?: androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { particles.value }
                val windWeight = frame.weatherWeights[NaturalWeather.WIND.ordinal] + frame.weatherWeights[NaturalWeather.DUST.ordinal]
                val gust = gustVelocity(windPhase, frame.state.gust * windWeight)
                travel.advance(phase, frame.state.windAcross * gust, moving && !preview, sourcePeriod,
                    frame.state.windDepth * gust)
                if (sky != null) {
                    sky.draw(drawContext.canvas.nativeCanvas, frame, size.width, size.height, horizon.coerceAtLeast(1f),
                        levelGain * materialGain, retreat, travel,
                        if (thunder > .001f && (moving || previewPhase != null)) thunder * naturalLightning(
                            (previewPhase ?: androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { stormClock.value }) * 72.0
                        ) else 0f, phase)
                } else {
                    val p = frame.palette
                    drawRect(Brush.verticalGradient(0f to androidx.compose.ui.graphics.lerp(p.base, p.top, retreat),
                        .62f to androidx.compose.ui.graphics.lerp(p.base, p.middle, retreat), 1f to p.base,
                        endY = (horizon * 1.62f).coerceAtLeast(1f)))
                }
                if (gain > .001f) {
                    if (android.os.Build.VERSION.SDK_INT >= 33 && (frame.liquidRainWeight > .001f || rainVeil.isInitialized())) {
                        // Sample falling time at the distant layer's own cadence, without subscribing
                        // the volumetric sky to foreground display frames or to the glow speed setting.
                        val rainPhase = previewPhase ?: androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { particles.value }
                        rainVeil.value?.drawCached(this, rainLayer, frame, rainPhase, gain,
                            minOf(size.height, 1120.dp.toPx()), budget,
                            moving = active && quality != SkyRenderQuality.STATIC && !pagingActive())
                    }
                    for ((local, opacity) in frame.exposures) {
                        drawClearTwilight(local, frame.palette, horizon, gain * opacity, glowBrush)
                        if (local.weather.hasSuspendedAir) surfaceAir.value.draw(drawContext.canvas.nativeCanvas, local,
                            frame.palette, if (local.weather.fastField) windPhase else phase, gain * opacity, size.width,
                            minOf(size.height, 565.dp.toPx()))
                        drawNaturalThermal(local, frame.palette, phase, gain * opacity, glowBrush)
                        if (local.weather == NaturalWeather.RAIN || local.weather == NaturalWeather.STORM || local.weather == NaturalWeather.MIXED)
                            drawRainShafts(local, frame.palette, phase, gain * opacity, cloudBrush)
                    }
                    drawGlassMist(frame, gain, cloudBrush)
                }
            }
        })
        // A new display frame only invalidates this display list, not cloud shading, glass or page content.
        Box(Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val scroll = (parallax() / density).coerceAtLeast(0f)
            val gain = levelGain * (1f - smoothNatural(scroll / 440f))
            if (gain < .002f) return@drawBehind
            val frame = renderedFrame
            val dragGain = skyPagingParticleScale(pagingFraction(), pagingActive())
            val thunder = presentedThunder(frame)
            if (thunder > .001f && (previewPhase != null || active && quality != SkyRenderQuality.STATIC))
                drawStormDischarge(previewPhase ?: stormClock.value, gain * thunder * dragGain, frame.palette.cloudLit)
            frame.exposures.forEach { (local, weight) ->
                val count = (naturalParticleBudget(local, level) * budget.particleScale).toInt()
                if (count > 0) {
                    val phase = previewPhase ?: when {
                        preview -> .173
                        local.hasFastMotion -> if (quality == SkyRenderQuality.STATIC) heldRainPhase[0]
                            else particles.value.also { heldRainPhase[0] = it }
                        quality == SkyRenderQuality.STATIC -> heldPhase[0].takeIf { it.isFinite() } ?: 0.0
                        else -> clock.value
                    }
                    drawAtmosphereParticles(local, frame.palette, count, phase, gain * weight * dragGain, scroll)
                }
            }
        })
    }
}
