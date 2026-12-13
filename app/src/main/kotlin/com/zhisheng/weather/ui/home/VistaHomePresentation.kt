package com.zhisheng.weather.ui.home

import com.zhisheng.weather.model.AlertInfo
import com.zhisheng.weather.model.AlertLevel
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.weatherAlertTime
import com.zhisheng.weather.ui.Fmt
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun vistaLocationHeading(cityName: String): Pair<String, String> =
    cityName.substringBefore('·') to cityName.substringAfter('·', "")

internal const val HOME_ALERT_LIMIT = 3

private val alertDisplayPriority = listOf(AlertLevel.RED, AlertLevel.ORANGE, AlertLevel.YELLOW,
    AlertLevel.BLUE, AlertLevel.UNKNOWN)
private val alertSpacing = Regex("\\s+")

internal fun vistaVisibleAlerts(alerts: List<AlertInfo>, utcOffsetSeconds: Int? = null): List<AlertInfo> =
    alerts.filter { it.title.isNotBlank() }
        .map { it to (weatherAlertTime(it.pubTime, utcOffsetSeconds) ?: Long.MIN_VALUE) }
        .sortedWith(compareBy<Pair<AlertInfo, Long>> { alertDisplayPriority.indexOf(it.first.severity) }
            .thenByDescending { it.second })
        .map { it.first }
        .distinctBy { alert ->
            // Equivalent republications share the full title and instructions. Explicit
            // IDs, different issuers, and changes to the instructions keep distinct entries.
            listOf(alert.id.orEmpty().trim(), alert.title.trim().replace(alertSpacing, " "),
                alert.detail.orEmpty().trim().replace(alertSpacing, " "), alert.type.orEmpty().trim(),
                alert.severity.name, alert.effectiveAt?.toString(), alert.expiresAt?.toString(), alert.status)
        }

// Only a complete, recognized release title may be shortened.
internal fun vistaAlertHeading(alert: AlertInfo): String =
    Regex("^.*?发布([^\\n。]+(?:蓝|黄|橙|红)色预警(?:信号)?)$")
        .matchEntire(alert.title)?.groupValues?.get(1) ?: alert.title

internal fun vistaHourlyPrecipLabel(prob: Int?): String = when (prob) {
    null -> ""
    in 0..100 -> "$prob%"
    else -> ""
}

internal fun vistaHourlyShowsPrecip(hourly: List<com.zhisheng.weather.model.HourlyWeather>): Boolean =
    hourly.any { it.precipProb != null && it.precipProb in 0..100 }

internal fun vistaUpdateTime(timestamp: Long, now: Long, utcOffsetSeconds: Int?): String {
    val zone = Fmt.zoneId(utcOffsetSeconds)
    val observed = Instant.ofEpochMilli(timestamp).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val pattern = when {
        observed.toLocalDate() == today -> "HH:mm"
        observed.year == today.year -> "MM-dd HH:mm"
        else -> "yyyy-MM-dd HH:mm"
    }
    return observed.format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))
}

internal data class HomeWeatherUpdateStamp(val timeMillis: Long, val label: String, val code: String)

/** Show the last successful app refresh; source publication is a separate timestamp. */
internal fun homeWeatherUpdateStamp(data: WeatherData?): HomeWeatherUpdateStamp? = when {
    data?.fetchedAt != null -> HomeWeatherUpdateStamp(data.fetchedAt, "更新于", "UPD")
    data?.updateTime != null -> HomeWeatherUpdateStamp(data.updateTime, "数据发布于", "DATA")
    else -> null
}
