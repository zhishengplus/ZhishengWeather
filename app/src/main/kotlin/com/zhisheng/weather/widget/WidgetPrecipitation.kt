package com.zhisheng.weather.widget

import com.zhisheng.weather.model.MinutePrecip
import com.zhisheng.weather.model.WeatherData

/** No hourly fallback, synthetic zeros, interpolation, or radar claims. */
internal fun widgetMinuteSeries(weather: WeatherData?, now: Long): List<MinutePrecip> {
    if (weather == null) return emptyList()
    val updated = weather.rainMeta?.updateTime ?: weather.fetchedAt ?: return emptyList()
    if (now - updated !in -300_000L..3_600_000L) return emptyList()
    val interval = (weather.rainMeta?.intervalMinutes ?: 1).coerceIn(1, 60) * 60_000L
    return weather.rainMinutes.asSequence()
        .filter { it.precip.isFinite() && it.precip >= 0 && it.timeMillis > now - interval && it.timeMillis <= now + 120 * 60_000L }
        .sortedBy { it.timeMillis }.distinctBy { it.timeMillis }.take(120).toList()
}

/** Shared by the editor and binder. Leave room for the header plus a 38dp rain slot. */
internal fun widgetPrecipitationMinimumHeight(kind: WidgetKind): Int = when (kind) {
    WidgetKind.BAND -> 100
    // WEEK also contains a clock/date or a current-temperature hero.
    WidgetKind.WEEK -> 160
    WidgetKind.SCENE -> 280
    else -> Int.MAX_VALUE
}

internal fun widgetPrecipitationVisible(kind: WidgetKind, enabled: Boolean, heightDp: Int): Boolean =
    enabled && kind in listOf(WidgetKind.BAND, WidgetKind.WEEK, WidgetKind.SCENE) &&
        heightDp >= widgetPrecipitationMinimumHeight(kind)
