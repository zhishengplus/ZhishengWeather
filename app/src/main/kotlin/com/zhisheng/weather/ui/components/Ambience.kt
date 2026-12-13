package com.zhisheng.weather.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.theme.LocalVistaGlowPhase
import com.zhisheng.weather.ui.theme.LocalVistaSoftGlow
import com.zhisheng.weather.ui.theme.rememberVistaGlowPhase

/** Compatibility entry for secondary surfaces. The natural-light renderer is native and shared. */
@Composable
fun WeatherAmbience(
    weather: WeatherData?,
    level: AmbienceLevel,
    modifier: Modifier = Modifier,
    night: Boolean = false,
    parallax: () -> Float = { 0f },
) {
    if (!com.zhisheng.weather.data.ReleaseFeatures.weatherAtmosphere) return
    if (level == AmbienceLevel.OFF) return
    if (!isPhosphorVista) return
    val now = com.zhisheng.weather.ui.weatherPresentationTime()
    val minutes = weather?.utcOffsetSeconds?.let { Math.floorMod(now / 60_000L + it / 60L, 1440L).toInt() }
        ?: java.time.LocalTime.now().let { it.hour * 60 + it.minute }
    val state = naturalLightState(weather, night, minutes, now)
    val skyClock = if (LocalVistaSoftGlow.current) LocalVistaGlowPhase.current else rememberVistaGlowPhase(true)
    CompositionLocalProvider(LocalVistaGlowPhase provides skyClock) {
        NaturalWeatherBackdrop(state, weatherScenePalette(state, com.zhisheng.weather.ui.theme.LocalZhishengPalette.current.isLight),
            level, parallax = parallax, modifier = modifier)
    }
}
