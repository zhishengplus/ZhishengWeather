package com.zhisheng.weather.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.Fmt
import com.zhisheng.weather.ui.weatherPresentationTime
import com.zhisheng.weather.ui.theme.*

/** City strips share the home's optical maps and the list's single clock. The compact
 * painter uses bitmap transforms, without compiling a program for each visible row. */
@Composable
internal fun CityAtmosphere(weather: WeatherData?, level: AmbienceLevel, night: Boolean, modifier: Modifier,
    active: Boolean, city: City, livingSky: Boolean, lowMemory: Boolean, content: @Composable BoxScope.() -> Unit) {
    val now = weatherPresentationTime()
    val light = LocalZhishengPalette.current.isLight
    val frame = remember(weather, city.latitude, city.longitude, night, now / 60_000L, livingSky, level, light) {
        val local = java.time.Instant.ofEpochMilli(now).atZone(Fmt.zoneId(weather?.utcOffsetSeconds))
        val sun = if (livingSky && level != AmbienceLevel.OFF) solarSkyState(city.latitude, city.longitude, now) else null
        val state = naturalLightState(weather, night, local.hour * 60 + local.minute, now, sun)
        NaturalSkyFrame(state, weatherScenePalette(state, light))
    }
    val sky = rememberOpticalSky(level != AmbienceLevel.OFF, lowMemory, compact = true)
    val moving = active && LocalCityPageMotionRunning.current && level != AmbienceLevel.OFF
    val clock = LocalVistaGlowPhase.current
    val surfaceAir = rememberBoundaryAir()
    val travel = remember { CloudAdvection() }
    val held = remember { doubleArrayOf(0.0) }
    val gain = when (level) {
        AmbienceLevel.OFF -> 0f
        AmbienceLevel.SUBTLE -> .52f
        AmbienceLevel.VIVID -> .76f
        AmbienceLevel.INTENSE -> 1f
    }
    val glow = remember { Brush.radialGradient(listOf(Color.White, Color.Transparent), Offset.Zero, 1f) }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val state = frame.state
            if (moving) held[0] = clock.value
            val phase = held[0]
            val gust = if (state.weather == NaturalWeather.WIND || state.weather == NaturalWeather.DUST) state.gust else 0f
            val velocity = gustVelocity(phase, gust)
            travel.advance(phase, state.windAcross * velocity, moving, 72.0, state.windDepth * velocity)
            if (sky == null) drawRect(Brush.verticalGradient(listOf(frame.palette.top, frame.palette.middle, frame.palette.base)))
            else sky.draw(drawContext.canvas.nativeCanvas, frame, size.width, size.height, size.height * .9f,
                gain, 1f, travel, if (state.hasThunder && moving) naturalLightning(phase * 72.0) else 0f, phase)
            if (gain > 0f) {
                drawClearTwilight(state, frame.palette, size.height * .9f, gain, glow)
                if (state.weather.hasSuspendedAir) surfaceAir.value.draw(drawContext.canvas.nativeCanvas, state,
                    frame.palette, phase, gain, size.width, size.height)
                if (state.hasThunder && moving) drawStormDischarge(phase, gain, frame.palette.cloudLit)
                val count = (naturalParticleBudget(state, level) * .64f).toInt()
                drawAtmosphereParticles(state, frame.palette, count, phase, gain, 0f, compact = true)
                if (state.freezing) drawNaturalFrostEdge(frame.palette, phase, gain, Offset(size.width * .65f, size.height),
                    Offset(size.width, size.height), Offset(0f, -1f))
                drawNaturalThermal(state, frame.palette, phase, gain, glow)
            }
        }
        content()
    }
}
