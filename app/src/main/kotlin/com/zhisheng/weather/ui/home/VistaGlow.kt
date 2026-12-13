package com.zhisheng.weather.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.model.GlowForecast
import com.zhisheng.weather.model.GlowKind
import com.zhisheng.weather.model.SceneWeatherData
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.weatherClockMinutes
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.theme.ZhishengOrange
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.weatherPresentationTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal fun vistaGlowClock(time: Long, zone: String): String = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    .format(Instant.ofEpochMilli(time).atZone(vistaGlowZone(zone)))

internal fun vistaGlowWindowLabel(start: Long, end: Long, zone: String): String {
    val tz = vistaGlowZone(zone)
    val from = Instant.ofEpochMilli(start).atZone(tz)
    val to = Instant.ofEpochMilli(end).atZone(tz)
    val startClock = vistaGlowClock(start, zone)
    val endClock = vistaGlowClock(end, zone)
    return if (from.toLocalDate() == to.toLocalDate()) "$startClock–$endClock"
    else "${from.monthValue}/${from.dayOfMonth} $startClock–${to.monthValue}/${to.dayOfMonth} $endClock"
}

internal fun vistaGlowZone(zone: String): ZoneId =
    runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.of("UTC"))

internal fun vistaGlowDayPhrase(now: Long, glow: GlowForecast, zone: String): String {
    val tz = vistaGlowZone(zone)
    val nowDate = Instant.ofEpochMilli(now).atZone(tz).toLocalDate()
    val eventDate = Instant.ofEpochMilli((glow.startMillis + glow.endMillis) / 2).atZone(tz).toLocalDate()
    val days = ChronoUnit.DAYS.between(nowDate, eventDate)
    return when (glow.kind) {
        GlowKind.DAWN -> when (days) { 0L -> "今早"; 1L -> "明早"; else -> "朝霞" }
        GlowKind.DUSK -> when (days) { 0L -> "今晚"; 1L -> "明晚"; else -> "晚霞" }
    }
}

internal fun vistaGlowEvent(glow: GlowForecast, now: Long, zone: String): String {
    val day = vistaGlowDayPhrase(now, glow, zone)
    return if (day == glow.kind.label) day else "${day}的${glow.kind.label}"
}

internal fun vistaGlowOutlook(glow: GlowForecast): String =
    if (glow.grade == "不建议专程去") "观赏机会较小" else glow.grade

internal fun vistaGlowHeadline(glow: GlowForecast, now: Long, zone: String): String =
    "${vistaGlowEvent(glow, now, zone)} · ${vistaGlowOutlook(glow)}"

internal fun vistaGlowWhenLabel(glow: GlowForecast, zone: String): String {
    val range = vistaGlowWindowLabel(glow.startMillis, glow.endMillis, zone)
    return if (glow.kind == GlowKind.DUSK) "太阳落下前后 $range" else "太阳升起前后 $range"
}

internal fun vistaGlowNowStatus(now: Long, glow: GlowForecast): String = when {
    now < glow.startMillis -> "现在还早"
    now > glow.endMillis -> "已经过了"
    else -> "就在这会儿"
}

internal fun vistaGlowNowInWindow(now: Long, glow: GlowForecast): Boolean =
    now in glow.startMillis..glow.endMillis

internal fun vistaGlowBriefReason(glow: GlowForecast): String? =
    glow.reasons.firstOrNull(String::isNotBlank)

internal fun availableGlowSunTimes(weather: WeatherData?, now: Long): String? {
    val today = weather?.todayDaily(now)
    val times = listOf("日出" to today?.sunrise, "日落" to today?.sunset).mapNotNull { (label, raw) ->
        weatherClockMinutes(raw)?.let { "%s %02d:%02d".format(Locale.ROOT, label, it / 60, it % 60) }
    }
    return times.takeIf { it.isNotEmpty() }?.joinToString("  ·  ", prefix = "今日 ")
}

internal fun glowAvailabilityText(scene: SceneWeatherData?): String = when {
    scene == null -> "正在获取霞光预报"
    scene.skyError != null -> scene.skyError
    else -> scene.sky?.unavailableReason ?: "暂无可判断朝霞或晚霞的完整预报"
}

@Composable
internal fun GlowAvailability(weather: WeatherData?, scene: SceneWeatherData?) {
    availableGlowSunTimes(weather, weatherPresentationTime())?.let {
        Text(it, color = ZhishengText, style = MaterialTheme.typography.bodyLarge)
    }
    AtlasCaption(glowAvailabilityText(scene))
}

@Composable
internal fun VistaGlowSummary(glow: GlowForecast?, zone: String) {
    if (glow == null) {
        Text("暂无可用的朝晚霞判断", color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val now = weatherPresentationTime()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(vistaGlowHeadline(glow, now, zone), color = if (isPhosphorVista) ZhishengText else ZhishengOrange,
            style = if (isPhosphorVista) MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading)
                else MaterialTheme.typography.titleLarge)
        Text(vistaGlowWhenLabel(glow, zone), color = if (isPhosphorVista) ZhishengTextSecondary else ZhishengText,
            style = if (isPhosphorVista) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
        vistaGlowBriefReason(glow)?.let {
            Text(it, color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
