package com.zhisheng.weather.ui

import com.zhisheng.weather.data.AppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.MinutePrecip
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.model.PrecipitationPhase
import com.zhisheng.weather.model.WeatherData
import java.util.Locale
import kotlin.math.abs

/** Forecast buckets start at their stamp. Model history buckets end at theirs. */
internal class RainWindow(p: PrecipitationPresentation, val history: Boolean, now: Long) {
    val from = if (history) now - PRECIPITATION_WINDOW_MS else now
    val until = from + PRECIPITATION_WINDOW_MS
    val hourly = !history && p.hourlyFallback
    val minutes = if (history) 15 else p.intervalMinutes
    val bucket = minutes?.takeUnless { hourly }?.times(Nowcast.MINUTE_MS)
    val samples = (if (history) p.history else p.points).filter { sample ->
        val t = sample.timeMillis
        when {
            bucket == null -> t in from..until
            history -> t > from && t - bucket < until
            else -> t <= until && t + bucket > from
        }
    }
    val peak = samples.maxByOrNull { it.precip }
    val opening: MinutePrecip? = if (history) samples.lastOrNull() else {
        val current = sampleAt(now)
        current?.takeIf { it.precip >= Nowcast.WET_THRESHOLD }
            ?: peak?.takeIf { it.precip >= Nowcast.WET_THRESHOLD }
            ?: current ?: samples.firstOrNull()
    }

    fun fraction(stamp: Long): Float =
        ((stamp - from).toDouble() / (until - from)).toFloat().coerceIn(0f, 1f)

    fun timestamp(fraction: Float): Long = from + ((until - from) * fraction.coerceIn(0f, 1f).toDouble()).toLong()

    /** Only isolated point markers have a touch radius. Never snap across a missing native bucket. */
    fun sampleAt(stamp: Long, pointRadius: Long = 0L): MinutePrecip? {
        val index = samples.binarySearchBy(stamp) { it.timeMillis }
        if (index >= 0) return samples[index]
        val next = -index - 1
        val before = samples.getOrNull(next - 1)
        val after = samples.getOrNull(next)
        if (bucket == null) {
            val nearest = if (before != null && (after == null || stamp - before.timeMillis <= after.timeMillis - stamp)) before else after
            return nearest?.takeIf { abs(it.timeMillis - stamp) <= pointRadius }
        }
        return if (history) after?.takeIf { it.timeMillis - stamp < bucket }
        else before?.takeIf { stamp - it.timeMillis < bucket }
    }
}

internal data class RainReading(val rate: Float, val phase: PrecipitationPhase, val provenance: String,
    val stamp: Long?, val kind: String) {
    val number: String get() = String.format(Locale.US, "%.2f", rate)
    fun caption(offset: Int?, language: AppLanguage): String = listOfNotNull(uiText(provenance, language),
        stamp?.let { Fmt.clock(it, offset) }, uiText(kind, language)).joinToString(" · ")
}

internal fun RainWindow.reading(sample: MinutePrecip): RainReading {
    val provenance = when {
        history -> "模型回溯"
        hourly -> "逐时预报"
        sample == peak && sample.precip >= Nowcast.WET_THRESHOLD && sample.timeMillis > from -> "预报峰值"
        else -> "短时预报"
    }
    return RainReading(sample.precip, if (history) PrecipitationPhase.NONE else sample.phase, provenance,
        sample.timeMillis, if (history && sample.precip >= Nowcast.WET_THRESHOLD) "有降水" else sample.intensityLabel())
}

/** A measured intensity can illuminate an otherwise empty vessel, with its own source and time. */
internal fun WeatherData.observedRainReading(): RainReading? {
    val observed = current ?: return null
    val rate = observed.precipMm?.toFloat()?.takeIf { it.isFinite() && it >= Nowcast.WET_THRESHOLD } ?: return null
    return RainReading(rate, observed.profile?.phase ?: PrecipitationPhase.NONE, "实况降水强度",
        moduleEvidence["current"]?.observationTime ?: updateTime, observed.condition?.takeIf { it.isPrecipitation }?.label ?: "有降水")
}
