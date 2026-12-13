package com.zhisheng.weather.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zhisheng.weather.data.WeatherModule
import com.zhisheng.weather.data.moduleSource
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.model.WeatherData
import kotlinx.coroutines.delay

/** One source of truth for the summary card and its detail, in either theme. */
@Composable
internal fun rememberPrecipitationPresentation(data: WeatherData): PrecipitationPresentation {
    val previewTime = LocalWeatherPreviewTime.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(data, lifecycle, previewTime) {
      if (previewTime != null) return@LaunchedEffect
      lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
      }
    }
    return remember(data, now, previewTime) { precipitationPresentation(data, previewTime ?: now) }
}

@Composable
fun PrecipitationDetailScreen(data: WeatherData, cityName: String?, onBack: () -> Unit) {
    PrecipitationDetailScreen(data, cityName, null, onBack)
}

@Composable
internal fun PrecipitationDetailScreen(data: WeatherData, cityName: String?, entryX: Float?, onBack: () -> Unit) {
    RainForecastReport(data, cityName, rememberPrecipitationPresentation(data), entryX, onBack)
}

internal fun precipitationCoverageLabel(p: PrecipitationPresentation, offset: Int?): String? {
    val start = p.coverageStart ?: return null
    val end = p.coverageEnd ?: return null
    val crossesDate = Fmt.date(start, offset) != Fmt.date(end, offset)
    return if (start == end) "预报时间 ${Fmt.clock(start, offset)}"
    else if (crossesDate) "预报时段 ${Fmt.stamp(start, offset)}—${Fmt.stamp(end, offset)}"
    else "预报时段 ${Fmt.clock(start, offset)}—${Fmt.clock(end, offset)}"
}

internal fun precipitationForecastSource(data: WeatherData, p: PrecipitationPresentation): String? {
    val sources = if (p.hourlyFallback) listOf(data.blockSources["hourly"] ?: data.dataSource,
        data.blockSources["hourly-precip-supplement"], data.blockSources["hourly-supplement"])
    else listOf(data.moduleSource(WeatherModule.MINUTELY))
    return sources.filterNotNull().flatMap { it.split('+') }.map(String::trim).filter(String::isNotEmpty)
        .distinct().joinToString("、", transform = ::precipitationProviderName).ifBlank { null }
}

private fun precipitationProviderName(code: String): String =
    if (code == "OPEN-METEO") "Open-Meteo" else Nowcast.sourceLabel(code)

internal fun precipitationSourceLabel(data: WeatherData, p: PrecipitationPresentation): String? = buildList {
    val source = precipitationForecastSource(data, p)
    source?.let { add(it) }
    if (p.hourlyFallback) {
        add("小时级预报（分钟数据暂缺）")
        return@buildList
    }
    // A general weather timestamp is not a minutely forecast publication time.
    if (data.rainMinutes.isNotEmpty() || !data.rainNowcast.isNullOrBlank())
        data.rainMeta?.updateTime?.let { add("更新于 ${Fmt.stamp(it, data.utcOffsetSeconds)}") }
}.joinToString(" · ").ifBlank { null }

internal fun precipitationHistoryLabel(data: WeatherData, p: PrecipitationPresentation): String? =
    if (p.history.isEmpty()) null
    else listOfNotNull(data.rainHistorySource?.takeIf(String::isNotBlank)?.let(::precipitationProviderName),
        "模型回溯").joinToString(" · ")
