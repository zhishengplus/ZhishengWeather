package com.zhisheng.weather.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.zhisheng.weather.ui.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.ui.theme.*
import com.zhisheng.weather.ui.Fmt
import com.zhisheng.weather.ui.weatherPresentationTime
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.components.WeatherIcon
import java.time.Instant
import java.time.LocalDate
import com.zhisheng.weather.data.LifeIndexMetric

internal data class DatedLifeAdvice(val text: String, val source: String? = null)

/** Only a matching supplier date can override advice inferred from that day's weather. */
internal fun datedLifeAdvice(data: WeatherData, english: String, date: LocalDate, day: DailyWeather?): DatedLifeAdvice {
    fun key(raw: String) = LifeIndexMetric.fromEnglish(raw)?.en ?: raw.trim().uppercase()
    val supplied = data.extraIndices.firstOrNull {
        it.date == date.toString() && key(it.en) == key(english) && it.category.isNotBlank()
    }
    if (supplied != null) return DatedLifeAdvice(
        listOf(supplied.category, supplied.detail?.takeIf { it != supplied.category }).filterNotNull().joinToString(" · "),
        when (supplied.source) { "WEATHERCN" -> "中国天气网"; "TENCENT" -> "腾讯天气"
            "CAIYUN" -> "彩云天气"; "QWEATHER" -> "和风天气"; else -> "来源" })
    return DatedLifeAdvice(forecastLifeAdvice(english, day))
}

/** Conservative forecast-derived advice; no invented supplier indices or medical predictions. */
internal fun forecastLifeAdvice(english: String, day: DailyWeather?): String {
    if (day == null) return "暂无预报"
    val rain = day.condition?.isPrecipitation == true || (day.precipProbability ?: 0) >= 60 || (day.precipMm ?: 0.0) >= 1.0
    val metric = LifeIndexMetric.fromEnglish(english)?.en ?: when (english.uppercase()) {
        "WCN:CL", "TC:MORNING" -> "SPORTS"
        "WCN:LK", "TC:DRY" -> "TRAFFIC"
        "WCN:YS", "TC:UMBRELLA" -> "UMBRELLA"
        "WCN:WC", "TC:CHILL" -> "CHILL"
        "WCN:GJ", "WCN:NL", "WCN:YH" -> "TRAVEL"
        else -> english.uppercase()
    }
    return when (metric) {
        "DRESS" -> day.high?.let { when { it >= 28 -> "轻薄透气，备好雨具".takeIf { rain } ?: "轻薄透气，避免闷热"
            it >= 22 -> "轻薄衣物，早晚备外套"; it >= 15 -> "长袖配薄外套"; it >= 5 -> "厚外套，注意保暖"; else -> "保暖外套，减少受凉" } } ?: "缺少温度预报"
        "UV", "SPF", "GLASSES" -> day.uvIndex?.let { when { it >= 6 -> "加强遮阳，避开午间曝晒"; it >= 3 -> "户外注意遮阳"; else -> "紫外线较弱" } } ?: "缺少紫外线预报"
        "CAR WASH" -> when { rain -> "预计有降水，建议缓洗"; day.precipProbability != null || day.precipMm != null -> "降水影响较小，可安排洗车"; else -> "缺少降水预报" }
        "SPORTS", "TRAVEL", "FISHING" -> when { rain -> "留意降水，优先安排室内活动"; (day.windSpeed ?: 0.0) >= 30 -> "风力较强，减少空旷处活动"; (day.high ?: 0.0) >= 32 -> "避开高温时段"; day.condition != null -> "结合临近天气安排户外活动"; else -> "缺少天气预报" }
        "DRYING" -> if (rain) "有降水可能，建议室内晾晒" else if (day.precipProbability != null) "关注临近降水，及时收衣" else "缺少降水预报"
        "TRAFFIC" -> if (rain) "雨天路滑，出行预留时间" else "出行前留意当地路况"
        "UMBRELLA" -> when { rain -> "有降水可能，出门备好雨具"; day.condition != null || day.precipProbability != null -> "出门前再看临近降水变化"; else -> "缺少降水预报" }
        "CHILL" -> when { day.low == null -> "缺少温度预报"; day.low < 5 -> "早晚较冷，注意防风保暖"; else -> "早晚按气温调整衣物" }
        "COMFORT" -> when { day.high == null -> "缺少温度预报"; day.high >= 32 -> "午后较热，避开长时间曝晒"; (day.low ?: day.high) < 5 -> "早晚偏冷，户外注意保暖"; else -> "根据当天温差调整衣物" }
        "A/C" -> day.high?.let { if (it >= 30) "高温时适当降温，注意通风" else "按室内实际温度决定是否开启" } ?: "缺少温度预报"
        "MAKEUP" -> day.humidity?.let { if (it < 40) "天气较干，注意保湿" else "按实际湿度调整保湿，户外注意防晒" } ?: "缺少湿度预报"
        else -> "数据源暂未提供该日建议"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LifeAdviceSheet(name: String, english: String, value: String, data: WeatherData, unit: String = "c", period: String? = null, onDismiss: () -> Unit) {
    val zone = Fmt.zoneId(data.utcOffsetSeconds)
    val today = Instant.ofEpochMilli(weatherPresentationTime()).atZone(zone).toLocalDate()
    ScrollableModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberScrollableSheetState(),
        containerColor = zhishengOverlayColor(), tonalElevation = 0.dp) {
        com.zhisheng.weather.ui.HighRefreshDialogContent()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PhosphorIcon(lifeIndexIcon(english), null, Modifier.size(24.dp), ZhishengMint)
                Text("${period ?: "今天"} · $name", style = MaterialTheme.typography.titleMedium, color = ZhishengTextSecondary)
            }
            Text(value, style = MaterialTheme.typography.headlineLarge, color = ZhishengText, fontWeight = FontWeight.Medium)
            HorizontalDivider(color = ZhishengCardBorder.copy(alpha = .35f))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..3).forEach { offset ->
                    val date = today.plusDays(offset.toLong())
                    val day = data.daily.firstOrNull { Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate() == date }
                    val recommendation = datedLifeAdvice(data, english, date, day)
                    val advice = recommendation.text
                    val unavailable = day == null || advice.startsWith("缺少") || advice.startsWith("数据源暂未")
                    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.width(88.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(when(offset) { 1 -> "明天"; 2 -> "后天"; else -> "${date.monthValue}月${date.dayOfMonth}日" },
                                style = MaterialTheme.typography.titleSmall, color = ZhishengText)
                            val high = Fmt.temp(day?.high, unit)?.let { "$it°" } ?: "—"
                            val low = Fmt.temp(day?.low, unit)?.let { "$it°" } ?: "—"
                            Text(if (day == null) "—" else "$high / $low", style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
                        }
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (day?.condition != null && day.condition != WeatherCondition.UNKNOWN) {
                                WeatherIcon(day.condition, Modifier.fillMaxSize())
                            } else {
                                Text("—", style = MaterialTheme.typography.bodyMedium, color = ZhishengTextTertiary)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(advice, style = MaterialTheme.typography.bodyMedium,
                                color = if (unavailable && recommendation.source == null) ZhishengTextSecondary else ZhishengText)
                            recommendation.source?.let { Text("$it · 逐日指数",
                                style = MaterialTheme.typography.bodySmall, color = ZhishengTextTertiary) }
                        }
                    }
                    if (offset < 3) HorizontalDivider(color = ZhishengCardBorder.copy(alpha = .18f))
                }
            }
            Text("未来三天优先显示来源提供的逐日指数，其余建议根据当天的逐日天气预报生成。", style = MaterialTheme.typography.bodySmall, color = ZhishengTextTertiary)
        }
    }
}
