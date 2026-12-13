package com.zhisheng.weather.ui.home

import kotlin.math.abs
import com.zhisheng.weather.model.GlowAtmosphereHour

/** Coordinates are fractions of the panorama. Terrain stays fixed while light and cloud layers move. */
internal interface GlowLandscapeCanvas {
    fun sky(zenith: Int, middle: Int, horizon: Int)
    fun light(x: Float, y: Float, radiusX: Float, radiusY: Float, color: Int, strength: Float)
    fun sun(x: Float, y: Float, radius: Float, color: Int, strength: Float)
    fun lightCloudBank(left: Float, width: Float, x: Float, y: Float, color: Int, strength: Float)
    fun texture(layer: GlowTexture, left: Float, width: Float, shadow: Int, highlight: Int,
                blackPoint: Int, whitePoint: Int, opacity: Float, airColor: Int = 0, extinction: Float = 0f)
}

internal enum class GlowTexture(val top: Float, val bottom: Float) {
    CIRRUS(0f, .71f), LOW_CEILING(-.04f, .67f), CLOUD_BANKS(.13f, .71f), RIDGES(.39f, 1f)
}

internal fun glowAtmosphereAt(hours: List<GlowAtmosphereHour>?, time: Long): GlowAtmosphereHour? {
    val before = hours?.lastOrNull { it.time <= time }
    val after = hours?.firstOrNull { it.time >= time }
    if (before?.time == time) return before
    if (before == null || after == null || after.time - before.time !in 1..3_600_000L) return null
    val t = (time - before.time).toDouble() / (after.time - before.time)
    fun mix(a: Double, b: Double) = a + (b - a) * t
    return GlowAtmosphereHour(time, mix(before.lowCloud, after.lowCloud), mix(before.midCloud, after.midCloud),
        mix(before.highCloud, after.highCloud), mix(before.visibilityKm, after.visibilityKm), mix(before.rainMm, after.rainMm))
}

private data class GlowExposure(
    val altitude: Float, val zenith: Int, val middle: Int, val horizon: Int, val scatter: Int,
    val cloudShade: Int, val cloudLight: Int, val nearRidge: Int, val farRidge: Int,
)

// High clouds and distant haze retain warm light after the near slopes have fallen into shadow.
private val exposures = listOf(
    GlowExposure(-16f, 0x09142A, 0x172540, 0x35415A, 0x66708B, 0x18233A, 0x35435C, 0x0B1525, 0x29374C),
    GlowExposure(-8f,  0x162744, 0x414767, 0x9B7987, 0xE4A696, 0x35374F, 0xA18A9D, 0x142135, 0x645972),
    GlowExposure(-4f,  0x343454, 0x936383, 0xF1A074, 0xFFB670, 0x64455C, 0xF8A799, 0x22283F, 0xA47881),
    GlowExposure(0f,   0x56567B, 0xC78B9A, 0xF4C494, 0xFFD197, 0x776073, 0xFFD3AE, 0x303449, 0xC69A94),
    GlowExposure(5f,   0x637F9D, 0xB9ADB4, 0xF0D0A7, 0xFFE3AD, 0x8A8193, 0xFFE4C3, 0x424859, 0xBBA5A0),
    GlowExposure(15f,  0x487BA5, 0x90B0C5, 0xD7D7C7, 0xFFEDC6, 0x8498AA, 0xF4F1DC, 0x526577, 0xA8B8BE),
)

private fun blendRgb(a: Int, b: Int, weight: Float): Int {
    fun channel(shift: Int): Int {
        val from = (a shr shift) and 255
        val to = (b shr shift) and 255
        return (from + (to - from) * weight + .5f).toInt()
    }
    return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private fun smooth(low: Float, high: Float, v: Float): Float {
    val t = ((v - low) / (high - low)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun paintGlowLandscape(
    canvas: GlowLandscapeCanvas, dawn: Boolean, progress: Float, altitude: Float, altitudeScale: Float, clarity: Float,
    air: GlowAtmosphereHour? = null,
) {
    val lowCover = air?.let { (it.lowCloud / 100.0).toFloat() }
    val highCover = air?.let { (it.highCloud / 100.0).toFloat() }
    val middleCover = air?.let { (it.midCloud / 100.0).toFloat() }
    val transmission = air?.let {
        (kotlin.math.exp(-2.5 / it.visibilityKm.coerceAtLeast(.15)) *
            (1.0 - .86 * it.lowCloud / 100.0) * kotlin.math.exp(-.44 * it.rainMm.coerceAtMost(12.0))).toFloat()
    } ?: clarity
    val upper = exposures.indexOfFirst { altitude <= it.altitude }.let { if (it < 0) exposures.lastIndex else it.coerceAtLeast(1) }
    val low = exposures[upper - 1]
    val high = exposures[upper]
    val phase = smooth(low.altitude, high.altitude, altitude)
    val coolDawn = if (dawn) .23f * (1f - smooth(4f, 14f, altitude)) else 0f
    fun tone(a: Int, b: Int, morning: Int, cool: Float): Int {
        val base = blendRgb(a, b, phase)
        val red = base shr 16
        val green = base shr 8 and 255
        val blue = base and 255
        val grey = (red * 54 + green * 183 + blue * 19) / 256
        val muted = blendRgb(base, grey * 0x010101, (1f - transmission) * .83f)
        // Tint relative to the original luminance so that morning still reaches full night.
        val tint = blendRgb(0, morning, grey / 255f)
        return blendRgb(muted, tint, coolDawn * cool)
    }
    val zenith = tone(low.zenith, high.zenith, 0xA1D6FF, 1f)
    val middle = tone(low.middle, high.middle, 0xD0DFFE, .78f)
    val edge = tone(low.horizon, high.horizon, 0xFFDFDD, .32f)
    val scatter = tone(low.scatter, high.scatter, 0xFFF0D0, .50f)
    val ceiling = smooth(.48f, .94f, lowCover ?: 0f)
    val cloudShade = blendRgb(tone(low.cloudShade, high.cloudShade, 0xBBD6FA, .85f),
        blendRgb(zenith, middle, .23f), ceiling * .62f)
    val cloudLight = blendRgb(tone(low.cloudLight, high.cloudLight, 0xFFE1DD, .50f),
        blendRgb(zenith, middle, .55f), ceiling * .83f)
    val nearRidge = tone(low.nearRidge, high.nearRidge, 0xA8D8ED, .85f)
    val farRidge = tone(low.farRidge, high.farRidge, 0xD5DAFA, .90f)

    val t = progress.coerceIn(0f, 1f)
    val horizon = .645f
    val sunX = (if (dawn) .09f else .45f) + .46f * t
    val sunY = horizon - altitude * altitudeScale
    val lit = smooth(-12f, -1f, altitude)
    val lowSun = 1f - smooth(2f, 15f, abs(altitude))
    val strength = .10f + .90f * transmission

    canvas.sky(zenith, middle, edge)
    // A sheared high veil and a nearer drifting bank travel at different speeds.
    canvas.texture(GlowTexture.CIRRUS, -.14f + .10f * t, 1.16f,
        blendRgb(zenith, cloudShade, .62f), cloudLight, 92, 200, highCover?.let { .63f * it } ?: .21f)
    canvas.light(sunX, horizon - .038f, .53f, .28f, scatter, (.12f + .58f * lowSun) * lit * strength)
    val direct = smooth(-2.5f, .6f, altitude) * transmission
    // Wide atmospheric scattering, the aureole, then a soft luminous centre, all behind cloud and terrain.
    canvas.light(sunX, sunY, .15f, .16f, scatter, .47f * direct)
    val solarLight = blendRgb(scatter, 0xFFF2CB, .67f)
    canvas.light(sunX, sunY, .042f, .043f, solarLight, .61f * direct)
    canvas.sun(sunX, sunY, .0064f, blendRgb(solarLight, 0xFFFFEC, .78f), direct)
    if (ceiling > 0f) canvas.texture(GlowTexture.LOW_CEILING, -1.26f + .06f * t, 3.45f,
        cloudShade, cloudLight, 25, 220, .96f * ceiling)
    val cloudLeft = -.31f + .295f * t
    val bank = if (lowCover != null && middleCover != null) (.65f * lowCover + .8f * middleCover).coerceIn(0f, 1f) else .94f
    canvas.texture(GlowTexture.CLOUD_BANKS, cloudLeft, 1.34f, cloudShade, cloudLight, 94, 199, bank)
    canvas.lightCloudBank(cloudLeft, 1.34f, sunX, sunY.coerceAtMost(horizon) - .11f,
        blendRgb(scatter, cloudLight, .28f), .62f * lowSun * smooth(-10f, -3f, altitude) * strength * bank)
    canvas.light(sunX, horizon + .016f, .28f, .054f, scatter, .28f * lowSun * lit * strength)
    val aerial = 1f - transmission
    val shadow = blendRgb(nearRidge, middle, .14f * aerial)
    val illuminated = blendRgb(farRidge, edge, .22f + .18f * lit)
    val terrainExtinction = air?.let {
        -Math.expm1(-3.6 / it.visibilityKm.coerceAtLeast(.15) - .26 * it.rainMm.coerceAtMost(12.0)).toFloat()
    } ?: (1f - clarity) * .50f
    canvas.texture(GlowTexture.RIDGES, 0f, 1f, shadow, illuminated, 0, 255, 1f,
        blendRgb(middle, edge, .72f), terrainExtinction)
}
