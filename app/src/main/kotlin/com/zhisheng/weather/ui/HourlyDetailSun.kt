package com.zhisheng.weather.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.R
import com.zhisheng.weather.data.Astronomy
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.cityZone
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.ZhishengMint
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.ZhishengTextTertiary
import com.zhisheng.weather.ui.theme.zhishengPanel
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

// ═══════════════════════════════════════════════════════════
// 日出日落：全天太阳高度、晨昏时刻与霞光展望
// 移植自旧版「天气详情」第 8 个分类，作为逐时详情页末尾的一张卡。
// ═══════════════════════════════════════════════════════════

internal data class SunTimeline(
    val points: List<Pair<Long, Double>>,
    val sunrise: Long?,
    val sunset: Long?,
    val solarNoon: Long?,
    val blueMorning: Pair<Long, Long>?,
    val blueEvening: Pair<Long, Long>?,
    val goldenMorning: Pair<Long, Long>?,
    val goldenEvening: Pair<Long, Long>?,
    val daylightMinutes: Int?,
    val yesterdayDaylightMinutes: Int?,
    val latitude: Double,
    val longitude: Double,
    val utcOffsetSeconds: Int?,
) {
    val daylightText: String
        get() = daylightMinutes?.let { "${it / 60}小时${it % 60}分" } ?: "--"
}

private const val SUNRISE_ALTITUDE = -0.833
private const val SUN_STEP_MS = 10L * 60_000L

internal fun buildSunTimeline(
    weather: WeatherData?,
    city: City?,
    utcOffsetSeconds: Int? = weather?.utcOffsetSeconds,
    now: Long = System.currentTimeMillis(),
): SunTimeline? {
    if (city == null) return null
    val zone = cityZone(utcOffsetSeconds)
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val points = sunCurve(dayStart, city.latitude, city.longitude)
    val today = weather?.daily?.firstOrNull {
        Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate() == date
    }
    val sunrise = parseClock(today?.sunrise, dayStart, zone)
        ?: crossing(points, SUNRISE_ALTITUDE, rising = true)
    val sunset = parseClock(today?.sunset, dayStart, zone)
        ?: crossing(points, SUNRISE_ALTITUDE, rising = false)
    val yesterdayStart = date.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val yesterdayPoints = sunCurve(yesterdayStart, city.latitude, city.longitude)
    val yesterdayRise = crossing(yesterdayPoints, SUNRISE_ALTITUDE, rising = true)
    val yesterdaySet = crossing(yesterdayPoints, SUNRISE_ALTITUDE, rising = false)
    return SunTimeline(
        points = points,
        sunrise = sunrise,
        sunset = sunset?.takeIf { sunrise == null || it > sunrise },
        solarNoon = points.maxByOrNull { it.second }?.first,
        blueMorning = window(points, -6.0, -4.0, rising = true),
        blueEvening = window(points, -4.0, -6.0, rising = false),
        goldenMorning = window(points, -4.0, 6.0, rising = true),
        goldenEvening = window(points, 6.0, -4.0, rising = false),
        daylightMinutes = if (sunrise != null && sunset != null && sunset > sunrise) {
            ((sunset - sunrise) / 60_000L).toInt()
        } else {
            null
        },
        yesterdayDaylightMinutes = if (yesterdayRise != null && yesterdaySet != null && yesterdaySet > yesterdayRise) {
            ((yesterdaySet - yesterdayRise) / 60_000L).toInt()
        } else {
            null
        },
        latitude = city.latitude,
        longitude = city.longitude,
        utcOffsetSeconds = utcOffsetSeconds,
    )
}

internal fun sunSummary(timeline: SunTimeline): String {
    val sunrise = timeline.sunrise
    val sunset = timeline.sunset
    if (sunrise == null || sunset == null) {
        return "当地可能处于极昼、极夜，或暂无可用的日出日落交点；晨昏时段仍会按本地太阳高度展示。"
    }
    val hours = timeline.daylightMinutes?.div(60) ?: 0
    val minutes = timeline.daylightMinutes?.rem(60) ?: 0
    val change = timeline.yesterdayDaylightMinutes?.let { previous ->
        val delta = (timeline.daylightMinutes ?: previous) - previous
        when {
            abs(delta) <= 1 -> "与昨日昼长基本持平"
            delta > 0 -> "较昨日长约${delta}分钟"
            else -> "较昨日短约${-delta}分钟"
        }
    } ?: "昨日昼长待计算"
    val rise = Fmt.clock(sunrise, timeline.utcOffsetSeconds)
    val set = Fmt.clock(sunset, timeline.utcOffsetSeconds)
    return "日出 $rise，日落 $set，昼长 ${hours}小时${minutes}分钟，$change。"
}

/** 选中时刻的太阳位置说明：时间 · 高度 · 方位 · 时段。 */
internal fun sunSelectionText(timeline: SunTimeline, timeMillis: Long, elevation: Double): String {
    val azimuth = sunAzimuth(timeMillis, timeline.latitude, timeline.longitude)
    val phase = when {
        elevation < -18 -> "深夜"
        elevation < -6 -> "天文晨昏"
        elevation < 0 -> "蓝调时刻"
        elevation < 6 -> "金色时刻"
        else -> "白昼"
    }
    return "${Fmt.clock(timeMillis, timeline.utcOffsetSeconds)} · 太阳高度 ${String.format(Locale.CHINA, "%.1f", elevation)}° · 方位 ${azimuth.roundToInt()}° · $phase"
}

internal fun sunAdvice(timeline: SunTimeline, timeMillis: Long, elevation: Double): String {
    val nearRise = timeline.sunrise?.let { abs(timeMillis - it) <= 12L * 60_000L } == true
    val nearSet = timeline.sunset?.let { abs(timeMillis - it) <= 12L * 60_000L } == true
    return when {
        nearRise -> "日出时刻，光线快速增强，注意低角度眩光。"
        nearSet -> "日落时刻，天色转暗，外出请留意照明。"
        elevation < -6 -> "天色较暗，户外活动请留意照明与路况。"
        elevation < 0 -> "处于蓝调时刻，光线变化快，拍摄可适当提高曝光。"
        elevation < 6 -> "处于金色时刻，阳光角度低，注意逆光与眩光。"
        elevation > 45 -> "日照较强，外出可结合紫外线指数做好防晒。"
        else -> "光线平稳，适合按日常安排出行。"
    }
}

internal data class SunGlow(val score: Int, val level: String, val description: String)

/** 本地霞光展望：只看当天天气类型与云量，不冒充接口实况字段。 */
internal fun sunGlow(day: DailyWeather?): SunGlow {
    val condition = day?.condition
    val score = when {
        condition?.isPrecipitation == true || condition == WeatherCondition.THUNDERSTORM -> 16
        condition == WeatherCondition.FOG || condition == WeatherCondition.HAZE ||
            condition == WeatherCondition.SAND -> 24
        condition == WeatherCondition.PARTLY_CLOUDY || condition == WeatherCondition.PARTLY_CLOUDY_NIGHT -> 78
        condition == WeatherCondition.CLOUDY || condition == WeatherCondition.OVERCAST -> 42
        condition == WeatherCondition.CLEAR || condition == WeatherCondition.CLEAR_NIGHT -> 58
        else -> {
            val cloud = day?.cloudCover
            when {
                cloud == null -> 50
                cloud <= 20 -> 58
                cloud <= 50 -> 78
                cloud <= 80 -> 42
                else -> 24
            }
        }
    }
    val level = when {
        score >= 72 -> "较佳"
        score >= 52 -> "一般"
        score >= 32 -> "偏弱"
        else -> "不明显"
    }
    val note = when {
        score <= 16 -> "降水或强对流影响，霞光不易显现"
        score <= 24 -> "能见度受影响，色彩层次会偏弱"
        score >= 72 -> "云量疏密适中，较有机会形成层次"
        score <= 42 -> "云层偏厚，留意云隙透光"
        else -> "晴空为主，通透但云彩层次较少"
    }
    return SunGlow(score, level, note)
}

private fun sunCurve(dayStart: Long, latitude: Double, longitude: Double): List<Pair<Long, Double>> =
    (0..144).map { step ->
        val time = dayStart + step * SUN_STEP_MS
        time to Astronomy.sunAltitudeDegrees(time, latitude, longitude)
    }

private fun crossing(points: List<Pair<Long, Double>>, target: Double, rising: Boolean): Long? {
    for (index in 1 until points.size) {
        val (beforeTime, before) = points[index - 1]
        val (afterTime, after) = points[index]
        val crossesUp = before < target && after >= target
        val crossesDown = before >= target && after < target
        if ((rising && crossesUp) || (!rising && crossesDown)) {
            val fraction = ((target - before) / (after - before)).coerceIn(0.0, 1.0)
            return beforeTime + ((afterTime - beforeTime) * fraction).toLong()
        }
    }
    return null
}

private fun window(
    points: List<Pair<Long, Double>>,
    from: Double,
    to: Double,
    rising: Boolean,
): Pair<Long, Long>? {
    val first = crossing(points, from, rising) ?: return null
    val second = crossing(points, to, rising) ?: return null
    if (second <= first) return null
    return first to second
}

private fun parseClock(value: String?, dayStart: Long, zone: ZoneId): Long? {
    val text = value?.trim().orEmpty()
    if (text.length !in 4..5) return null
    return runCatching {
        val time = LocalTime.parse(if (text.length == 4) "0$text" else text)
        dayStart + time.toSecondOfDay() * 1000L
    }.getOrNull()
}

/** NOAA 近似太阳方位角：正北 0°，顺时针增加。 */
internal fun sunAzimuth(timeMillis: Long, latitude: Double, longitude: Double): Double {
    val instant = Instant.ofEpochMilli(timeMillis)
    val utc = instant.atZone(java.time.ZoneOffset.UTC)
    val day = utc.dayOfYear
    val hour = utc.hour + utc.minute / 60.0
    val gamma = 2.0 * PI / instant.atZone(java.time.ZoneOffset.UTC).toLocalDate().lengthOfYear() *
        (day - 1 + (hour - 12.0) / 24.0)
    val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
        0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
    val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
        0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma) -
        0.002697 * cos(3 * gamma) + 0.00148 * sin(3 * gamma)
    val minutes = hour * 60.0 + eqTime + 4.0 * longitude
    var degrees = minutes / 4.0 - 180.0
    while (degrees < -180.0) degrees += 360.0
    while (degrees > 180.0) degrees -= 360.0
    val hourAngle = degrees * PI / 180.0
    val lat = latitude * PI / 180.0
    return ((atan2(
        sin(hourAngle),
        cos(hourAngle) * sin(lat) - tan(decl) * cos(lat),
    ) * 180.0 / PI + 180.0) + 360.0) % 360.0
}

internal fun nearestSunIndex(times: List<Long>, now: Long): Int =
    if (times.isEmpty()) 0 else times.indices.minByOrNull { abs(times[it] - now) } ?: 0

// ═══════════════════════════════════════════════════════════
// 全天太阳高度曲线
// ═══════════════════════════════════════════════════════════

@Composable
internal fun SunAltitudeChart(
    timeline: SunTimeline,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val dark = !LocalZhishengPalette.current.isLight
    val points = timeline.points

    Canvas(
        modifier
            .fillMaxWidth()
            .height(188.dp)
            .sunSelect(points.size, onSelect)
            .semantics { contentDescription = "全天太阳高度曲线，点按或拖动选择时刻" },
    ) {
        if (points.size < 2) return@Canvas
        val left = 2.dp.toPx()
        val right = size.width - 2.dp.toPx()
        val top = 10.dp.toPx()
        val captionProbe = measurer.measure("00:00", TextStyle(fontSize = 11.sp))
        val captionLine = captionProbe.size.height + 2.dp.toPx()
        val stagger = (captionProbe.size.width + 4.dp.toPx()) * 6f > size.width
        val bottom = size.height - max(26.dp.toPx(), captionLine * (if (stagger) 2 else 1) + 9.dp.toPx())
        if (right <= left || bottom <= top) return@Canvas
        val minValue = min(-20.0, points.minOf { it.second })
        val maxValue = max(50.0, points.maxOf { it.second })
        val span = (maxValue - minValue).coerceAtLeast(1.0)
        val xOf: (Int) -> Float = { index ->
            left + (right - left) * index / (points.size - 1).toFloat()
        }
        val yOf: (Double) -> Float =
            { value -> bottom - (((value - minValue) / span).toFloat() * (bottom - top)) }
        val horizon = yOf(0.0)

        val deepNight = Color(0xFF0A235B)
        val lightNight = Color(0xFF6EB7FF)
        val sunYellow = Color(0xFFFFD347)
        val sunOrange = Color(0xFFFF6943)
        val sky = Color(0xFF48A4FF)

        val horizonColor = if (dark) Color.White.copy(alpha = .45f) else Color(0xFF263241).copy(alpha = .33f)
        drawLine(
            horizonColor, Offset(left, horizon), Offset(right, horizon), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )

        val curve = Path()
        points.forEachIndexed { index, (_, elevation) ->
            val point = Offset(xOf(index), yOf(elevation))
            if (index == 0) curve.moveTo(point.x, point.y) else curve.lineTo(point.x, point.y)
        }
        val daylight = Path()
        var startedDaylight = false
        var lastDaylightX = left
        points.forEachIndexed { index, (_, elevation) ->
            val px = xOf(index)
            if (elevation >= 0.0) {
                if (!startedDaylight) {
                    daylight.moveTo(px, horizon)
                    startedDaylight = true
                }
                daylight.lineTo(px, yOf(elevation))
                lastDaylightX = px
            } else if (startedDaylight) {
                daylight.lineTo(lastDaylightX, horizon)
                daylight.close()
                startedDaylight = false
            }
        }
        if (startedDaylight) {
            daylight.lineTo(lastDaylightX, horizon)
            daylight.close()
        }
        drawPath(
            daylight,
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to sunOrange.copy(alpha = .44f),
                    .55f to sunYellow.copy(alpha = .25f),
                    1f to sky.copy(alpha = .03f),
                ),
                startY = top,
                endY = horizon,
            ),
        )
        val horizonFraction = ((bottom - horizon) / (bottom - top)).coerceIn(.05f, .88f)
        drawPath(
            curve,
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to deepNight,
                    (horizonFraction * .72f) to lightNight,
                    horizonFraction to lightNight,
                    (horizonFraction + .10f).coerceAtMost(.94f) to sunYellow,
                    1f to sunOrange,
                ),
                startY = bottom,
                endY = top,
            ),
            style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        val index = selected.coerceIn(0, points.lastIndex)
        val sx = xOf(index)
        val guide = if (dark) Color.White.copy(alpha = .67f) else Color(0xFF18222C).copy(alpha = .51f)
        drawLine(
            guide, Offset(sx, top), Offset(sx, bottom), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
        drawChartMarker(Offset(sx, yOf(points[index].second)), sunCurveColor(points[index].second), dark)

        val labelColor = if (dark) Color.White.copy(alpha = .75f) else Color(0xFF707780)
        val labelIndices = listOf(0, points.lastIndex / 4, points.lastIndex / 2, points.lastIndex * 3 / 4, points.lastIndex)
            .distinct()
        labelIndices.forEachIndexed { tick, tickIndex ->
            val label = Fmt.clock(points[tickIndex].first, timeline.utcOffsetSeconds)
            val layout = measurer.measure(label, TextStyle(fontSize = 11.sp, color = labelColor))
            val half = (layout.size.width / 2f + 1.dp.toPx()).coerceAtMost(size.width / 2f)
            val offset = if (stagger && tick % 2 == 0) captionLine else 0f
            drawText(
                layout,
                topLeft = Offset(
                    (xOf(tickIndex).coerceIn(half, (size.width - half).coerceAtLeast(half)) - layout.size.width / 2f),
                    size.height - 7.dp.toPx() - layout.size.height - offset,
                ),
            )
        }
    }
}

private fun sunCurveColor(elevation: Double): Color {
    fun blend(start: Color, end: Color, progress: Float): Color = lerp(start, end, progress)
    return if (elevation < 0.0) {
        blend(Color(0xFF0A235B), Color(0xFF6EB7FF), ((elevation + 20.0) / 20.0).toFloat().coerceIn(0f, 1f))
    } else {
        blend(Color(0xFFFFD347), Color(0xFFFF6943), (elevation / 60.0).toFloat().coerceIn(0f, 1f))
    }
}

private fun DrawScope.drawChartMarker(center: Offset, color: Color, dark: Boolean) {
    drawCircle(color.copy(alpha = .36f), 8.dp.toPx(), center)
    drawCircle(if (dark) Color.White else Color(0xFF1A2433), 6.dp.toPx(), center)
    drawCircle(color, 3.5.dp.toPx(), center)
}

private fun Modifier.sunSelect(count: Int, onSelect: (Int) -> Unit): Modifier = pointerInput(count) {
    if (count <= 0) return@pointerInput
    awaitEachGesture {
        fun pick(x: Float) {
            if (count <= 1) {
                onSelect(0)
            } else {
                onSelect(((x / size.width) * (count - 1)).roundToInt().coerceIn(0, count - 1))
            }
        }
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        pick(down.position.x)
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                break
            }
            change.consume()
            pick(change.position.x)
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 日出日落卡片（逐时详情页末尾）
// ═══════════════════════════════════════════════════════════

@Composable
internal fun HourlySunCard(
    weather: WeatherData?,
    city: City?,
    modifier: Modifier = Modifier,
) {
    val now = weatherPresentationTime()
    val timeline = remember(weather, city, now) {
        buildSunTimeline(weather, city, weather?.utcOffsetSeconds, now)
    }
    Column(modifier.fillMaxWidth().zhishengPanel().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhosphorIcon(R.drawable.ph_sun, null, Modifier.size(17.dp), ZhishengMint)
            Text("日出日落", color = ZhishengText, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
        }
        if (timeline == null) {
            Spacer(Modifier.height(6.dp))
            Text("日出日落数据暂缺，请稍后刷新。", color = ZhishengTextSecondary,
                style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        var selected by remember(timeline) {
            mutableIntStateOf(nearestSunIndex(timeline.points.map { it.first }, now))
        }
        val index = selected.coerceIn(0, timeline.points.lastIndex)
        val point = timeline.points[index]
        val glow = remember(weather, now) { weather?.todayDaily(now) }
        val glowForecast = remember(glow) { sunGlow(glow) }
        val morning = timeline.blueMorning
        val evening = timeline.blueEvening
        val morningWindow = timeline.goldenMorning
        val eveningWindow = timeline.goldenEvening

        Spacer(Modifier.height(6.dp))
        Text(sunSummary(timeline), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        SunAltitudeChart(timeline, index, onSelect = { selected = it })
        Spacer(Modifier.height(6.dp))
        Text(
            sunSelectionText(timeline, point.first, point.second),
            color = ZhishengText, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(2.dp))
        Text(sunAdvice(timeline, point.first, point.second), color = ZhishengTextSecondary,
            style = MaterialTheme.typography.bodySmall)

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            SunStatColumn("太阳正午",
                timeline.solarNoon?.let { Fmt.clock(it, timeline.utcOffsetSeconds) } ?: "--:--",
                Modifier.weight(1f))
            SunStatColumn("今日昼长", timeline.daylightText, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            SunStatColumn("蓝调时刻",
                sunPeriodText(morning, evening, timeline.utcOffsetSeconds), Modifier.weight(1f))
            SunStatColumn("金色时刻",
                sunPeriodText(morningWindow, eveningWindow, timeline.utcOffsetSeconds), Modifier.weight(1f))
        }

        Spacer(Modifier.height(12.dp))
        Text("霞光预报", color = ZhishengText, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text("早霞", color = ZhishengText, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(2.dp))
                Text("${sunWindowText(morningWindow, timeline.utcOffsetSeconds)} · ${glowForecast.level} ${glowForecast.score}%",
                    color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(2.dp))
                Text("日出前后，${glowForecast.description}", color = ZhishengTextTertiary,
                    style = MaterialTheme.typography.labelSmall)
            }
            Column(Modifier.weight(1f)) {
                Text("晚霞", color = ZhishengText, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(2.dp))
                Text("${sunWindowText(eveningWindow, timeline.utcOffsetSeconds)} · ${glowForecast.level} ${glowForecast.score}%",
                    color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(2.dp))
                Text("日落前后，${glowForecast.description}", color = ZhishengTextTertiary,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun SunStatColumn(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(2.dp))
        Text(value, color = ZhishengText, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold)
    }
}

private fun sunWindowText(window: Pair<Long, Long>?, utcOffsetSeconds: Int?): String =
    if (window == null) {
        "当地无此时段"
    } else {
        "${Fmt.clock(window.first, utcOffsetSeconds)}–${Fmt.clock(window.second, utcOffsetSeconds)}"
    }

private fun sunPeriodText(
    morning: Pair<Long, Long>?,
    evening: Pair<Long, Long>?,
    utcOffsetSeconds: Int?,
): String = "早晨 ${sunWindowText(morning, utcOffsetSeconds)}\n傍晚 ${sunWindowText(evening, utcOffsetSeconds)}"