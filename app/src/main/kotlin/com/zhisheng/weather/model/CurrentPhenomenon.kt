package com.zhisheng.weather.model

internal val CurrentWeather.needsPhenomenon: Boolean get() =
    (condition == null || condition == WeatherCondition.UNKNOWN) &&
        (weatherText.isNullOrBlank() || weatherText.trim() in missingPhenomenonLabels)

private val missingPhenomenonLabels = setOf("天气现象暂缺", WeatherCondition.UNKNOWN.label, "暂无", "--")

/** Only the condition may come from the containing forecast hour. The live readings keep their origin. */
internal fun CurrentWeather.outlookWhenMissing(hours: List<HourlyWeather>, now: Long): HourlyWeather? {
    if (!needsPhenomenon) return null
    return hours.asSequence().filter { now - it.timeMillis in 0L until 3_600_000L &&
        it.condition != null && it.condition != WeatherCondition.UNKNOWN }.maxByOrNull { it.timeMillis }
}
