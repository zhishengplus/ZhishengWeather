package com.zhisheng.weather.ui.components

import com.zhisheng.weather.model.CurrentWeather
import kotlin.math.PI
import kotlin.math.sin

/** Appearance at one endpoint. Interpolating these quantities also covers missing solar data. */
internal data class SkyOptics(
    val cumulus: Float,
    val stratus: Float,
    val sun: Float,
    val sourceX: Float,
    val sourceY: Float,
    val overhead: Float,
    val east: Float,
) {
    val changesWithTime get() = sun > .015f || cumulus > .001f || stratus > .001f

    fun mix(other: SkyOptics, f: Float) = SkyOptics(
        skyLerp(cumulus, other.cumulus, f), skyLerp(stratus, other.stratus, f),
        skyLerp(sun, other.sun, f), skyLerp(sourceX, other.sourceX, f),
        skyLerp(sourceY, other.sourceY, f), skyLerp(overhead, other.overhead, f),
        skyLerp(east, other.east, f))
}

internal fun skyLerp(a: Float, b: Float, fraction: Float) = a + (b - a) * fraction

internal fun skyOptics(state: NaturalLightState): SkyOptics {
    val cloud = state.cloud
    val cloudBanks = when (state.weather) {
        NaturalWeather.CLEAR -> cloud * .75f
        NaturalWeather.CLOUDS, NaturalWeather.WIND -> (.20f + cloud * 1.15f).coerceAtMost(1f)
        NaturalWeather.OVERCAST, NaturalWeather.SNOW -> cloud * .32f
        NaturalWeather.STORM, NaturalWeather.RAIN, NaturalWeather.ICE, NaturalWeather.MIXED -> cloud * .60f
        else -> 0f
    }
    val ceiling = when (state.weather) {
        NaturalWeather.STORM -> .96f
        NaturalWeather.OVERCAST -> .42f + cloud * .55f
        NaturalWeather.RAIN, NaturalWeather.MIXED, NaturalWeather.ICE -> .42f + state.intensity * .47f
        NaturalWeather.SNOW -> .56f + cloud * .29f
        NaturalWeather.CLOUDS, NaturalWeather.WIND -> smoothNatural((cloud - .44f) / .55f) * .58f
        else -> 0f
    }
    val solar = state.solar
    val east = solar?.let { .5f + .5f * sin(it.azimuth / 180.0 * PI).toFloat() } ?: .72f
    val height = solar?.let { smoothNatural((it.altitude + 2f) / 64f) }
        ?: state.daylight * (1f - state.twilight)
    val beam = solarColourVisibility(state) * (1f - .86f * state.airExtinction) *
        (1f - ceiling) * (state.daylight + state.twilight * .62f).coerceAtMost(1f)
    return SkyOptics(cloudBanks, ceiling, beam, .18f + .65f * east,
        .90f - .65f * height, height, east)
}

/** Condensation is an illustration on wet glass. Dry cold or an unknown temperature is insufficient. */
internal fun glassCondensation(current: CurrentWeather?, weather: NaturalWeather): Float {
    if (weather != NaturalWeather.FOG && weather != NaturalWeather.RAIN && weather != NaturalWeather.STORM &&
        weather != NaturalWeather.MIXED && weather != NaturalWeather.SNOW) return 0f
    val temperature = current?.temperature?.takeIf { it.isFinite() } ?: return 0f
    val cool = 1f - smoothNatural(((temperature - 3.0) / 13.0).toFloat())
    val damp = current.dewPoint?.takeIf { it.isFinite() && it <= temperature + 1.0 }?.let {
        1f - smoothNatural(((temperature - it - .5) / 4.5).toFloat())
    } ?: current.humidity?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let {
        smoothNatural(((it - 76.0) / 21.0).toFloat())
    } ?: if (weather == NaturalWeather.FOG) .8f else 0f
    return cool * damp
}

/** Elapsed physical time drives cloud growth and solar scattering. Wind transports the layers
 * independently, even when it points straight into the scene. Each phase wraps seamlessly. */
internal class CloudAdvection {
    var near = 0.0
        private set
    var far = 0.0
        private set
    var formation = 0.0
        private set
    var depth = 0.0
        private set
    private var last: Double? = null

    fun pause() { last = null }

    fun advance(phase: Double, wind: Float, moving: Boolean, cycleSeconds: Double, depthWind: Float = 0f) {
        val previous = last
        last = if (moving && phase.isFinite()) phase else null
        if (!moving || previous == null || !phase.isFinite()) return
        val seconds = ((phase - previous + 1.0) % 1.0 * cycleSeconds).coerceAtMost(.25)
        near = (near + seconds * wind * .0044 + 1.0) % 1.0
        far = (far + seconds * wind * .0021 + 1.0) % 1.0
        formation = (formation + seconds / 64.0) % 1.0
        depth = (depth + seconds * depthWind / 36.0 + 1.0) % 1.0
    }
}
