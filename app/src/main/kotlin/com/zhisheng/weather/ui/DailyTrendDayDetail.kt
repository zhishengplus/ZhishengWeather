package com.zhisheng.weather.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.HourlyWeather
import com.zhisheng.weather.model.cityZone
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.ZhishengCardBorder
import com.zhisheng.weather.ui.theme.ZhishengCyan
import com.zhisheng.weather.ui.theme.ZhishengMint
import com.zhisheng.weather.ui.theme.ZhishengOrange
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.ZhishengTextTertiary
import com.zhisheng.weather.ui.Text
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.drop

// ════════════════════════════════════════════════════════════════════════
// 未来 15 日天气详情（每日信息摘要 + 逐时指标图表）
// 迁移自旧项目「未来15日天气详情」页（DailyTrendDayDetailScreen 及其配套
// DailyForecastDetailChart / ForecastChartStyle / Hourly48Screen 摘要卡），
// 仅抽取「信息摘要」「图表」两块作为 15 日预报页的子章节，样式适配新项目
// （TerminalPanel / FeatureSectionTitle / Zhisheng* 色板）。选日复用页面现有
// 工作台，不再移植旧页的日期分页条与「返回今日」。
// ════════════════════════════════════════════════════════════════════════

// ─────────────────────────── 调色板 ───────────────────────────

// 指标图线色（自上而下、按值升序）
internal val TrendTemperatureColors = listOf(
    Color(0xFF4294FF), Color(0xFF54D368), Color(0xFFFFBF33), Color(0xFFFF504E),
)
internal val TrendWindColors = listOf(
    Color(0xFFAAE7FF), Color(0xFF5FBDFF), Color(0xFF1C70DA),
)
internal val TrendUvColors = listOf(
    Color(0xFF4CD669), Color(0xFFE5DF31), Color(0xFFFFAC23), Color(0xFFFF5457), Color(0xFFE73C91),
)
internal val TrendHumidityColors = listOf(
    Color(0xFF57D380), Color(0xFF32B4BF), Color(0xFF3E83FF),
)
internal val TrendRainColors = listOf(
    Color(0xFF41A4EC), Color(0xFF1769D5),
)
internal val TrendPressureColors = listOf(
    Color(0xFF84CDFF), Color(0xFFB99DFF), Color(0xFFEFADFF),
)
internal val TrendVisibilityColors = listOf(
    Color(0xFF4ACFA9), Color(0xFF53BCEB), Color(0xFF3987FF),
)
internal val TrendAqiStops = listOf(0.0, 50.0, 100.0, 150.0, 200.0, 300.0, 500.0)
internal val TrendAqiColors = listOf(
    Color(0xFF3ED362), Color(0xFF9CD639), Color(0xFFFFCD2E), Color(0xFFFF972F),
    Color(0xFFE25357), Color(0xFF9C4EAE), Color(0xFF7C2B4C),
)

internal fun trendAqiColor(aqi: Double?): Color {
    val v = aqi?.takeIf(Double::isFinite)?.coerceIn(0.0, 500.0) ?: return TrendAqiColors[0]
    for (i in 0 until TrendAqiStops.lastIndex) {
        val lo = TrendAqiStops[i]
        val hi = TrendAqiStops[i + 1]
        if (v <= hi) {
            val f = if (hi > lo) ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) else 0f
            return lerpColor(TrendAqiColors[i], TrendAqiColors[i + 1], f)
        }
    }
    return TrendAqiColors.last()
}

/** 信息卡温度渐变条的五段色（左低右高）。 */
internal val TrendTempRangeColors = listOf(
    Color(0xFF85CFEF), Color(0xFF66CFB1), Color(0xFFE1D35B), Color(0xFFF29D46), Color(0xFFE24F4C),
)

internal fun trendTempRangeColor(progress: Float): Color {
    val p = progress.coerceIn(0f, 1f)
    val pos = p * TrendTempRangeColors.lastIndex
    val lower = pos.toInt().coerceIn(0, TrendTempRangeColors.lastIndex)
    val upper = (lower + 1).coerceAtMost(TrendTempRangeColors.lastIndex)
    return lerpColor(TrendTempRangeColors[lower], TrendTempRangeColors[upper], pos - lower)
}

private fun lerpColor(a: Color, b: Color, f: Float): Color {
    val t = f.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = a.alpha + (b.alpha - a.alpha) * t,
    )
}

/** 指标图调色板（深浅主题）。 */
internal data class TrendChartPalette(
    val temperature: Color,
    val rain: Color,
    val wind: Color,
    val ultraviolet: Color,
    val aqi: Color,
    val grid: Color,
    val barTrack: Color,
) {
    companion object {
        fun forTheme(isLight: Boolean): TrendChartPalette {
            val secondary = if (isLight) Color(0xFF59677C) else Color(0xFFB8C4D3)
            return TrendChartPalette(
                temperature = if (isLight) Color(0xFF293340) else Color(0xFFF4F7FB),
                rain = if (isLight) Color(0xFF1C81D3) else Color(0xFF71CBFF),
                wind = if (isLight) Color(0xFF008479) else Color(0xFF4FD2BA),
                ultraviolet = if (isLight) Color(0xFF8E58CC) else Color(0xFFBA91F4),
                aqi = if (isLight) Color(0xFF30964C) else Color(0xFF72CA62),
                grid = secondary.copy(alpha = if (isLight) 44f / 255f else 66f / 255f),
                barTrack = secondary.copy(alpha = if (isLight) 46f / 255f else 64f / 255f),
            )
        }
    }
}

/** ChartSelectionMarker：三层同心圆（8dp 光晕 / 6dp 芯 / 3.5dp 数据色）。 */
private fun DrawScope.drawTrendMarker(center: Offset, color: Color, isLight: Boolean, dp: Float) {
    val halo = color.copy(alpha = 92f / 255f)
    drawCircle(halo, 8f * dp, center)
    val core = if (isLight) Color(0xFF1A2433) else Color.White
    drawCircle(core, 6f * dp, center)
    drawCircle(color, 3.5f * dp, center)
}

// ─────────────────────────── 指标枚举 + 渐变图 ───────────────────────────

/** 15 日详情页的指标分页标签（水平滚动胶囊）。 */
internal enum class DailyTrendMetric(val title: String, val colors: List<Color>) {
    TEMPERATURE("温度/体感", TrendTemperatureColors),
    RAIN("降水", TrendRainColors),
    WIND("风力", TrendWindColors),
    UV("紫外线", TrendUvColors),
    HUMIDITY("湿度", TrendHumidityColors),
    PRESSURE("气压", TrendPressureColors),
    VISIBILITY("能见度", TrendVisibilityColors),
    AQI("空气", TrendAqiColors);

    fun value(hour: HourlyWeather): Double? = when (this) {
        TEMPERATURE -> hour.feelsLike
        RAIN -> hour.precipProb?.toDouble()
        WIND -> hour.windSpeed
        UV -> hour.uvIndex?.toDouble()
        HUMIDITY -> hour.humidity
        PRESSURE -> hour.pressure
        VISIBILITY -> hour.visibility
        AQI -> hour.aqi?.toDouble()
    }?.takeIf(Double::isFinite)

    fun secondary(hour: HourlyWeather): Double? = when (this) {
        TEMPERATURE -> hour.temperature
        WIND -> hour.windGust
        else -> null
    }?.takeIf(Double::isFinite)

    fun text(value: Double?, tempUnit: String, windUnit: String): String = when (this) {
        TEMPERATURE -> value?.let { "${Fmt.temp(it, tempUnit) ?: it.roundToInt()}°" } ?: "暂无数据"
        RAIN -> value?.roundToInt()?.let { "$it%" } ?: "暂无数据"
        AQI -> value?.roundToInt()?.let { "$it AQI" } ?: "暂无数据"
        WIND -> value?.let { Fmt.wind(it, windUnit) ?: it.roundToInt().toString() } ?: "暂无数据"
        UV -> value?.roundToInt()?.let { "${it}级" } ?: "暂无数据"
        HUMIDITY -> value?.roundToInt()?.let { "$it%" } ?: "暂无数据"
        PRESSURE -> value?.roundToInt()?.let { "$it hPa" } ?: "暂无数据"
        VISIBILITY -> value?.let { "$it km" } ?: "暂无数据"
    }

    /** 胶囊短标签：长标题在窄屏会被裁切，用两字缩写。 */
    val segment: String get() = when (this) {
        TEMPERATURE -> "温度"
        RAIN -> "降水"
        WIND -> "风力"
        UV -> "紫外"
        HUMIDITY -> "湿度"
        PRESSURE -> "气压"
        VISIBILITY -> "能见"
        AQI -> "空气"
    }
}

private data class TrendAxisRange(val minimum: Double, val maximum: Double) {
    val span: Double get() = (maximum - minimum).coerceAtLeast(0.01)
}

private fun trendAxisRange(metric: DailyTrendMetric, values: List<Double>, secondary: List<Double>): TrendAxisRange {
    val all = values + secondary
    val rawMax = all.maxOrNull() ?: 1.0
    if (metric != DailyTrendMetric.TEMPERATURE && metric != DailyTrendMetric.PRESSURE) {
        val upper = ceil(max(1.0, rawMax * 1.12) / 4.0) * 4.0
        return TrendAxisRange(0.0, upper)
    }
    val rawMin = all.minOrNull() ?: 0.0
    val span = (rawMax - rawMin).coerceAtLeast(if (metric == DailyTrendMetric.PRESSURE) 2.0 else 4.0)
    val padding = max(if (metric == DailyTrendMetric.PRESSURE) 1.0 else 2.0, span * 0.18)
    var lower = floor(rawMin - padding)
    var upper = ceil(rawMax + padding)
    if (upper - lower < 2.0) {
        lower = floor(rawMin) - 1.0
        upper = ceil(rawMax) + 1.0
    }
    val remainder = ((upper - lower).toInt() % 4 + 4) % 4
    if (remainder != 0) upper += 4 - remainder
    return TrendAxisRange(lower, upper)
}

private fun trendAxisText(metric: DailyTrendMetric, value: Double): String = when (metric) {
    DailyTrendMetric.RAIN -> "${value.roundToInt()}%"
    DailyTrendMetric.AQI -> value.roundToInt().toString()
    else -> value.roundToInt().toString()
}

/**
 * 15 日详情渐变图：主值彩线（按值纵向渐变、4dp）、可选灰/浅蓝次级线、
 * 线下渐变面积（上浓下淡）、5 条网格线、右侧轴刻度与底部 HH:mm 时间标签、
 * 点选时刻的竖向引导线 + 三层圆点。点选由 [onSelect] 上报，宿主负责震动。
 */
@Composable
internal fun DailyTrendGradientChart(
    hours: List<HourlyWeather>,
    metric: DailyTrendMetric,
    tempUnit: String,
    windUnit: String,
    isLight: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val secondaryColor = if (isLight) Color(0xFF505E70) else Color(0xFFD6EBF6)
    val gridColor = if (isLight) Color(0xFF222433).copy(alpha = 34f / 255f) else Color.White.copy(alpha = 42f / 255f)
    val guideColor = if (isLight) Color(0xFF1A2433).copy(alpha = 76f / 255f) else Color.White.copy(alpha = 70f / 255f)
    val selGuideColor = if (isLight) Color(0xFF1A2433).copy(alpha = 132f / 255f) else Color.White.copy(alpha = 145f / 255f)
    val axisColor = if (isLight) Color(0xFF2A394A).copy(alpha = 178f / 255f) else Color.White.copy(alpha = 174f / 255f)
    val captionColor = if (isLight) Color(0xFF2A394A).copy(alpha = 185f / 255f) else Color.White.copy(alpha = 178f / 255f)

    val values = hours.map { metric.value(it) ?: Double.NaN }
    val second = hours.map { metric.secondary(it) ?: Double.NaN }
    val axis = trendAxisRange(metric, values.filter { !it.isNaN() }, second.filter { !it.isNaN() })
    val latestOnSelect by rememberUpdatedState(onSelect)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(260.dp)
            .pointerInput(hours, metric) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun indexFor(x: Float): Int {
                        if (hours.size <= 1) return 0
                        val left = 2.dp.toPx()
                        val right = (size.width - 2.dp.toPx()).coerceAtLeast(left + 1f)
                        return ((x - left) / (right - left) * (hours.size - 1)).roundToInt()
                            .coerceIn(0, hours.size - 1)
                    }
                    latestOnSelect(indexFor(down.position.x))
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.pressed } ?: break
                        latestOnSelect(indexFor(change.position.x))
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val n = values.size
        if (n < 2) return@Canvas
        val left = 2.dp.toPx()
        val right = size.width - 2.dp.toPx()
        val top = 8.dp.toPx() + 3.dp.toPx()
        val bottom = size.height - 30.dp.toPx()
        if (bottom - top <= 0f) return@Canvas
        fun xOf(i: Int): Float = left + (right - left) * i / (n - 1)
        fun yOf(v: Double): Float = (bottom - ((v - axis.minimum) / axis.span) * (bottom - top)).toFloat()

        // 5 条网格线 + 轴刻度
        repeat(5) { step ->
            val f = step / 4f
            val y = bottom - (bottom - top) * f
            drawLine(gridColor, Offset(left, y), Offset(right, y), 1.dp.toPx())
            val v = axis.minimum + axis.span * f
            drawBaselineTrendText(measurer, trendAxisText(metric, v), right - 3.dp.toPx(), y + 3.dp.toPx(), 10f, axisColor, false, align = Align.RIGHT)
        }
        // 时间标签 + 竖向引导线（每 6 小时 + 末列）
        val labelIndices = (values.indices.filter { it % 6 == 0 } + (n - 1)).distinct()
        labelIndices.forEach { idx ->
            drawLine(guideColor, Offset(xOf(idx), top), Offset(xOf(idx), bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            val caption = trendTimeLabel(hours[idx].timeMillis)
            drawBaselineTrendText(measurer, caption, xOf(idx), size.height - 8.dp.toPx(), 11f, captionColor, false, align = Align.CENTER)
        }

        // 次级线（气温 / 阵风）
        val secondaryRuns = trendCurveRuns(second, ::xOf, ::yOf)
        if (metric == DailyTrendMetric.WIND) {
            drawTrendRuns(secondaryRuns, Color(0xFFBEE6FF), 2.5f, 1.dp.toPx())
        } else {
            drawTrendRuns(secondaryRuns, secondaryColor, 2.5f, 1.dp.toPx())
        }

        // 主值线 + 渐变面积
        val primaryRuns = trendCurveRuns(values, ::xOf, ::yOf)
        val fillAlpha = if (metric == DailyTrendMetric.WIND) 0.55f else 0.36f
        val fillStops = metric.colors.mapIndexed { i, c ->
            val base = if (metric.colors.size > 1) i / (metric.colors.size - 1f) else 0f
            base to c.copy(alpha = fillAlpha * base)
        }
        primaryRuns.forEach { run ->
            val path = Path().apply {
                run.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            }
            if (run.isNotEmpty()) {
                path.lineTo(run.last().x, bottom)
                path.lineTo(run.first().x, bottom)
                path.close()
                drawPath(
                    path,
                    brush = Brush.verticalGradient(*fillStops.toTypedArray(), startY = bottom, endY = top),
                )
            }
        }
        drawTrendRuns(primaryRuns, Color.White, 4f, 1.dp.toPx(), brush = Brush.verticalGradient(metric.colors, startY = bottom, endY = top))

        // 选中引导线 + 标记
        if (selected in values.indices) {
            val sx = xOf(selected)
            drawLine(selGuideColor, Offset(sx, top), Offset(sx, bottom), 1.dp.toPx())
            val v = values[selected]
            if (!v.isNaN()) {
                val markerColor = trendColorAt(metric.colors, yOf(v).toFloat(), top, bottom)
                drawTrendMarker(Offset(sx, yOf(v)), markerColor, isLight, 1.dp.toPx())
            }
            val s = second[selected]
            if (!s.isNaN() && metric == DailyTrendMetric.WIND) {
                drawTrendMarker(Offset(sx, yOf(s)), Color(0xFFBEE6FF), isLight, 1.dp.toPx())
            }
        }
    }
}

private enum class Align { LEFT, CENTER, RIGHT }

private fun DrawScope.drawBaselineTrendText(
    measurer: TextMeasurer,
    text: String,
    x: Float,
    baseline: Float,
    fontSize: Float,
    color: Color,
    bold: Boolean,
    align: Align,
) {
    val layout = measurer.measure(
        text,
        TextStyle(fontSize = fontSize.sp, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
    )
    val drawX = when (align) {
        Align.LEFT -> x
        Align.CENTER -> x - layout.size.width / 2f
        Align.RIGHT -> x - layout.size.width
    }
    drawText(layout, topLeft = Offset(drawX, baseline - layout.getLineBaseline(0)))
}

/** 二次贝塞尔中线折线段（NaN 断开）。 */
private fun trendCurveRuns(values: List<Double>, xOf: (Int) -> Float, yOf: (Double) -> Float): List<List<Offset>> {
    val runs = mutableListOf<List<Offset>>()
    var current = mutableListOf<Offset>()
    values.forEachIndexed { i, v ->
        if (v.isNaN()) {
            if (current.size >= 2) runs.add(current)
            current = mutableListOf()
        } else {
            current.add(Offset(xOf(i), yOf(v)))
        }
    }
    if (current.size >= 2) runs.add(current)
    return runs
}

private fun DrawScope.drawTrendRuns(
    runs: List<List<Offset>>,
    color: Color,
    width: Float,
    dp: Float,
    brush: Brush? = null,
) {
    runs.forEach { run ->
        val path = Path()
        run.forEachIndexed { i, p ->
            if (i == 0) {
                path.moveTo(p.x, p.y)
            } else {
                val prev = run[i - 1]
                val midX = (prev.x + p.x) / 2f
                val midY = (prev.y + p.y) / 2f
                if (i == run.lastIndex) path.quadraticTo(prev.x, prev.y, p.x, p.y)
                else path.quadraticTo(prev.x, prev.y, midX, midY)
            }
        }
        if (brush != null) drawPath(path, brush = brush, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        else drawPath(path, color = color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun trendColorAt(colors: List<Color>, y: Float, top: Float, bottom: Float): Color {
    if (colors.size <= 1) return colors.firstOrNull() ?: Color.White
    val t = if (bottom > top) ((y - top) / (bottom - top)).coerceIn(0f, 1f) else 0f
    val idx = (t * (colors.size - 1)).toInt().coerceIn(0, colors.size - 2)
    return lerpColor(colors[idx], colors[idx + 1], t * (colors.size - 1) - idx)
}

private val trendDayTimeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

internal fun trendTimeLabel(timeMillis: Long): String =
    Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()).format(trendDayTimeFmt)

/** 读数行：当前选中时刻的指标读数与说明。 */
internal fun dailyTrendReading(metric: DailyTrendMetric, hour: HourlyWeather, tempUnit: String, windUnit: String): String = when (metric) {
    DailyTrendMetric.TEMPERATURE -> {
        val feels = metric.value(hour)
        val actual = metric.secondary(hour)
        "体感 ${metric.text(feels, tempUnit, windUnit)}  气温 ${metric.text(actual, tempUnit, windUnit)}"
    }
    else -> "${metric.title} ${metric.text(metric.value(hour), tempUnit, windUnit)}"
}

// ─────────────────────────── 信息摘要 ───────────────────────────

internal data class TrendSummaryMetric(
    val kind: TrendSummaryKind,
    val label: String,
    val value: String,
    val detail: String,
    val advice: String,
    val progress: Float,
    val color: Color,
    val currentValue: String? = null,
    val currentProgress: Float? = null,
)

internal enum class TrendSummaryKind { TEMPERATURE, RAIN, WIND, UV, AQI }

internal fun buildDailyTrendSummaryMetrics(
    day: DailyWeather,
    hours: List<HourlyWeather>,
    tempUnit: String,
    windUnit: String,
    nowMillis: Long,
    palette: TrendChartPalette,
): List<TrendSummaryMetric> {
    val low = day.low?.takeIf(Double::isFinite)
    val high = day.high?.takeIf(Double::isFinite)
    val temperatureValue = if (low != null && high != null) "${degreeText(low, tempUnit)}–${degreeText(high, tempUnit)}" else "—"
    val tempSpread = ((high ?: 0.0) - (low ?: 0.0)).coerceAtLeast(0.0)
    val tempProgress = (tempSpread / 14.0).toFloat().coerceIn(0f, 1f)
    val isToday = isDailyToday(day.dateMillis)
    val currentTemp = hours.firstOrNull { it.timeMillis >= nowMillis }?.temperature ?: hours.firstOrNull()?.temperature
    val currentProgress = if (low != null && high != null && high - low > 0.5) {
        ((currentTemp ?: low) - low) / (high - low)
    } else 0.5
    val detail = "${day.condition?.label ?: "天气"} · 当日温差${tempSpread.roundToInt()}°".trim(' ', '·')
    val advice = when {
        (high ?: 0.0) >= 33 -> "天气炎热，轻薄着装并及时补水"
        (low ?: 0.0) <= 5 -> "早晚寒冷，外出注意添衣保暖"
        tempSpread >= 8 -> "昼夜温差较大，建议分层穿衣"
        (high ?: 0.0) < 18 -> "天气偏凉，建议备一件外套"
        else -> "温度较舒适，按需增减衣物"
    }

    val rainPercent = day.precipProbability
    val rainValue = when {
        rainPercent == null -> "—"
        rainPercent == 0 -> "无雨"
        else -> "$rainPercent%"
    }
    val rainAdvice = when {
        rainPercent == null -> "以已提供的数据为准"
        rainPercent <= 0 -> "今日无需备伞"
        else -> trendRainAdvice(rainPercent)
    }

    val winds = hours.mapNotNull { it.windSpeed?.takeIf(Double::isFinite) }
    val windLow = winds.minOrNull() ?: 0.0
    val windHigh = winds.maxOrNull() ?: 0.0
    val windValue = "${windLow.roundToInt()}–${windHigh.roundToInt()}${windUnitLabel(windUnit)}"

    val uvPeak = hours.maxByOrNull { it.uvIndex ?: 0 }?.uvIndex
    val uvValue = uvPeak?.let { "${it}级" } ?: "—"
    val uvDetail = uvPeak?.let { "${trendUvSemantic(it)} · ${trendCompactTime(hours.maxByOrNull { h -> h.uvIndex ?: 0 }?.timeMillis ?: day.dateMillis, nowMillis)}" } ?: "当日数据暂缺"

    val aqiVals = hours.mapNotNull { it.aqi?.toDouble()?.takeIf(Double::isFinite) }
    val aqiBest = aqiVals.minOrNull()
    val aqiWorst = aqiVals.maxOrNull()
    val aqiValue = if (aqiBest != null && aqiWorst != null) "AQI ${aqiBest.roundToInt()}–${aqiWorst.roundToInt()}" else "—"
    val aqiDetail = if (aqiBest != null && aqiWorst != null) trendAirRangeSummary(aqiBest, aqiWorst) else "当日数据暂缺"

    return listOf(
        TrendSummaryMetric(TrendSummaryKind.TEMPERATURE, "气温范围", temperatureValue, detail, advice, tempProgress, palette.temperature,
            currentValue = if (isToday) currentTemp?.let { degreeText(it, tempUnit) } else null,
            currentProgress = if (isToday) currentProgress.toFloat() else null),
        TrendSummaryMetric(TrendSummaryKind.RAIN, "降水概率", rainValue, "当日", rainAdvice, (rainPercent ?: 0) / 100f, palette.rain),
        TrendSummaryMetric(TrendSummaryKind.WIND, "风力范围", windValue, "当日", trendWindAdvice(windHigh), (windHigh / 45.0).toFloat().coerceIn(0f, 1f), palette.wind),
        TrendSummaryMetric(TrendSummaryKind.UV, "紫外线峰值", uvValue, uvDetail, (uvPeak ?: 0).let { trendUvAdvice(it.toDouble()) }, ((uvPeak ?: 0) / 11f).coerceIn(0f, 1f), palette.ultraviolet),
        TrendSummaryMetric(TrendSummaryKind.AQI, "空气质量", aqiValue, aqiDetail, aqiWorst?.let { trendAirAdvice(it) } ?: "以已提供的数据为准", ((aqiWorst ?: 0.0) / 200.0).toFloat().coerceIn(0f, 1f), palette.aqi),
    ).map { if (it.value == "—") it.copy(detail = "当日数据暂缺", advice = "以已提供的数据为准") else it }
}

// ─────────────────────────── 文案建议 ───────────────────────────

internal fun trendRainAdvice(value: Int): String = when {
    value <= 0 -> "今日无需备伞"
    value <= 10 -> "降水机会小，轻装出行"
    value < 30 -> "或有零星降水，备折叠伞"
    value < 60 -> "有雨可能，出门带伞"
    value < 80 -> "降水可能较大，备好雨具"
    else -> "降水概率高，注意避雨"
}

internal fun trendWindAdvice(maximum: Double): String = when {
    maximum < 6 -> "微风轻拂，适宜户外"
    maximum < 12 -> "风力轻柔，适合出行"
    maximum < 25 -> "风力适中，骑行防风"
    maximum < 40 -> "风力较强，避开高处"
    else -> "大风天气，减少外出"
}

internal fun trendUvAdvice(maximum: Double): String = when {
    maximum <= 1 -> "今日无需额外防晒"
    maximum <= 2 -> "紫外线较弱，适宜户外"
    maximum <= 5 -> "紫外线适中，建议防晒"
    maximum <= 7 -> "紫外线较强，做好防晒"
    maximum <= 10 -> "紫外线很强，避开午间"
    else -> "紫外线极强，减少暴晒"
}

internal fun trendAirAdvice(maximum: Double): String = when {
    maximum <= 50 -> "空气优，适宜户外"
    maximum <= 100 -> "空气良好，适宜出行"
    maximum <= 150 -> "敏感人群减少户外"
    maximum <= 200 -> "污染较重，减少户外"
    maximum <= 300 -> "空气污染重，尽量少外出"
    else -> "严重污染，尽量留在室内"
}

internal fun degreeText(value: Double?, tempUnit: String): String =
    value?.takeIf(Double::isFinite)?.let { "${Fmt.temp(it, tempUnit) ?: it.roundToInt()}°" } ?: "--"

internal fun windUnitLabel(windUnit: String): String = when (windUnit) {
    "ms" -> "m/s"
    "bft" -> "级"
    else -> "km/h"
}

internal fun trendUvSemantic(value: Int): String = when {
    value <= 2 -> "很弱"
    value <= 5 -> "中等"
    value <= 7 -> "较强"
    value <= 10 -> "很强"
    else -> "极强"
}

internal fun trendAirRangeSummary(best: Double, worst: Double): String {
    val bestL = trendAirLevel(best)
    val worstL = trendAirLevel(worst)
    return if (bestL == worstL) "整体$bestL" else "整体$bestL，短时$worstL"
}

internal fun trendAirLevel(aqi: Double): String = when {
    aqi <= 50 -> "优"
    aqi <= 100 -> "良好"
    aqi <= 150 -> "轻度污染"
    aqi <= 200 -> "中度污染"
    aqi <= 300 -> "重度污染"
    else -> "严重污染"
}

internal fun trendCompactTime(timeMillis: Long, now: Long): String {
    val prefix = trendDayPrefix(timeMillis, now)
    val h = Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()).hour
    return "${prefix}${h}点"
}

private fun trendDayPrefix(timeMillis: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val target = Instant.ofEpochMilli(timeMillis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val offset = java.time.temporal.ChronoUnit.DAYS.between(today, target)
    return when (offset) {
        0L -> "今天"
        1L -> "明天"
        2L -> "后天"
        else -> "${target.monthValue}月${target.dayOfMonth}日"
    }
}

private fun isDailyToday(dateMillis: Long): Boolean {
    val zone = ZoneId.systemDefault()
    val today = Instant.now().atZone(zone).toLocalDate()
    return Instant.ofEpochMilli(dateMillis).atZone(zone).toLocalDate() == today
}

// ─────────────────────────── 16 天逐时补齐 ───────────────────────────

/**
 * 逐日详情页专用逐时：主源逐时仅约 24h，未来日缺逐时会「无数据」。此 helper
 * 单独拉 open-meteo 16 天逐时补缺（omToHourly 过滤历史段），失败回退主源逐时；
 * 只作用于本页，不得影响其它页面的主源逐时。返回已合并、按时间升序的列表。
 */
@Composable
internal fun rememberDailyTrendHourly(
    city: com.zhisheng.weather.model.City?,
    hourly: List<HourlyWeather>,
): List<HourlyWeather> {
    var omHourly by remember(city?.locationKey) { androidx.compose.runtime.mutableStateOf<List<HourlyWeather>?>(null) }
    androidx.compose.runtime.LaunchedEffect(city?.locationKey, city?.latitude, city?.longitude, city?.isPreciseLocation) {
        val c = city ?: return@LaunchedEffect
        omHourly = com.zhisheng.weather.data.OpenMeteoApi.fetchHourlyFull(c.latitude, c.longitude, c.isPreciseLocation)
            ?.let { com.zhisheng.weather.data.WeatherRepository.omToHourly(it) }
    }
    return remember(hourly, omHourly) {
        val om = omHourly
        if (om.isNullOrEmpty()) hourly
        else {
            val primaryByTime = hourly.associateBy { it.timeMillis }
            val merged = primaryByTime.values.toMutableList()
            om.forEach { omHour -> if (omHour.timeMillis !in primaryByTime) merged += omHour }
            merged.sortedBy { it.timeMillis }
        }
    }
}

// ─────────────────────────── 对外章节 composable ───────────────────────────

/**
 * 「信息摘要」章节：气温范围渐变条 + 当前标记 + 降水/风力/紫外线/空气质量四格。
 * [compact] 为 true 时用 Vista 变体的窄面板样式，[index] 用于经典分支的章节编号。
 */
@Composable
internal fun DailyTrendSummarySection(
    day: DailyWeather,
    hours: List<HourlyWeather>,
    tempUnit: String,
    windUnit: String,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    val isLight = LocalZhishengPalette.current.isLight
    val palette = remember(isLight) { TrendChartPalette.forTheme(isLight) }
    val metrics = remember(day.dateMillis, hours, tempUnit, windUnit, nowMillis) {
        buildDailyTrendSummaryMetrics(day, hours, tempUnit, windUnit, nowMillis, palette)
    }
    val temperature = metrics.first { it.kind == TrendSummaryKind.TEMPERATURE }
    val others = metrics.filter { it.kind != TrendSummaryKind.TEMPERATURE }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("气温范围", style = MaterialTheme.typography.labelMedium, color = ZhishengTextTertiary)
        Text(
            temperature.value,
            style = MaterialTheme.typography.headlineSmall,
            color = temperature.color,
            fontWeight = FontWeight.Bold,
        )
        DailyTrendTempTrack(
            progress = temperature.currentProgress,
            showCurrent = temperature.currentValue != null,
            currentLabel = temperature.currentValue,
            isLight = isLight,
        )
        Text(
            temperature.detail,
            style = MaterialTheme.typography.bodySmall,
            color = ZhishengTextSecondary,
        )
        Text(
            temperature.advice,
            style = MaterialTheme.typography.bodySmall,
            color = ZhishengTextSecondary,
        )
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            others.take(2).forEach { m -> DailyTrendSummaryQuadCell(m, Modifier.weight(1f)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            others.drop(2).forEach { m -> DailyTrendSummaryQuadCell(m, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun DailyTrendTempTrack(
    progress: Float?,
    showCurrent: Boolean,
    currentLabel: String?,
    isLight: Boolean,
) {
    Column {
        if (showCurrent) {
            Text(
                "当前 $currentLabel",
                style = MaterialTheme.typography.labelMedium,
                color = ZhishengText,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val y = size.height / 2f
            drawLine(
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 4.dp.toPx(),
                brush = Brush.horizontalGradient(TrendTempRangeColors),
                cap = StrokeCap.Round,
            )
            if (progress != null) {
                val x = size.width * progress.coerceIn(0f, 1f)
                drawTrendMarker(Offset(x, y), trendTempRangeColor(progress), isLight, 1.dp.toPx())
            }
        }
    }
}

@Composable
private fun DailyTrendSummaryQuadCell(metric: TrendSummaryMetric, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        TrendMetricRing(metric.kind, metric.color, metric.progress)
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(metric.label, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
            Text(
                metric.value,
                style = MaterialTheme.typography.titleMedium,
                color = metric.color,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "${metric.detail} · ${metric.advice}",
                style = MaterialTheme.typography.labelSmall,
                color = ZhishengTextSecondary,
            )
        }
    }
}

/** 指标环形图标：进度弧 + 中心符号（雨滴 / 风 / 太阳 / 三点）。 */
@Composable
private fun TrendMetricRing(kind: TrendSummaryKind, color: Color, progress: Float) {
    Canvas(Modifier.size(30.dp)) {
        val r = 13.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color.copy(alpha = 48f / 255f), r, c, style = Stroke(2.5.dp.toPx()))
        if (progress > 0f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(c.x - r, c.y - r),
                size = Size(r * 2, r * 2),
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        when (kind) {
            TrendSummaryKind.RAIN -> drawDrop(c, r, color)
            TrendSummaryKind.WIND -> drawWind(c, r, color)
            TrendSummaryKind.UV -> drawSun(c, r, color)
            TrendSummaryKind.AQI -> drawAqiDots(c, r, color)
            else -> {}
        }
    }
}

private fun DrawScope.drawDrop(c: Offset, r: Float, color: Color) {
    val s = r * 0.36f
    val p = Path().apply {
        moveTo(c.x, c.y - s)
        cubicTo(c.x + s * 0.9f, c.y, c.x + s * 0.6f, c.y + s, c.x, c.y + s)
        cubicTo(c.x - s * 0.6f, c.y + s, c.x - s * 0.9f, c.y, c.x, c.y - s)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.drawWind(c: Offset, r: Float, color: Color) {
    val w = r * 0.52f
    val stroke = 1.7.dp.toPx()
    for (i in 0..2) {
        val y = c.y - r * 0.26f + i * r * 0.26f
        drawLine(color, Offset(c.x - w, y), Offset(c.x + w * 0.5f, y), stroke, StrokeCap.Round)
        drawLine(color, Offset(c.x + w * 0.5f, y), Offset(c.x + w, y - r * 0.13f), stroke, StrokeCap.Round)
    }
}

private fun DrawScope.drawSun(c: Offset, r: Float, color: Color) {
    drawCircle(color, r * 0.34f, c)
    val inner = r * 0.45f
    val outer = r * 0.78f
    for (i in 0 until 8) {
        val angle = Math.toRadians(i * 45.0)
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(color, Offset(c.x + dx * inner, c.y + dy * inner), Offset(c.x + dx * outer, c.y + dy * outer), 1.4.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.drawAqiDots(c: Offset, r: Float, color: Color) {
    val dotR = r * 0.34f
    for (i in -1..1) drawCircle(color, dotR, Offset(c.x + i * r * 0.44f, c.y))
}

// ─────────────────────────── 图表章节 ───────────────────────────

/**
 * 「图表」章节：8 指标胶囊标签行 + 读数 + 渐变图。选日由宿主驱动，
 * 点选图表时刻通过 [onSelectHour] 上报（宿主负责震动）。
 */
@Composable
internal fun DailyTrendChartSection(
    day: DailyWeather,
    hours: List<HourlyWeather>,
    tempUnit: String,
    windUnit: String,
    modifier: Modifier = Modifier,
) {
    var metric by rememberSaveable(day.dateMillis) { androidx.compose.runtime.mutableStateOf(DailyTrendMetric.TEMPERATURE) }
    val isLight = LocalZhishengPalette.current.isLight
    val nowMillis = weatherPresentationTime()
    var selected by remember(hours, day.dateMillis) {
        mutableIntStateOf(hours.indices.minByOrNull { abs(hours[it].timeMillis - nowMillis) }?.coerceAtLeast(0) ?: 0)
    }
    val haptic = LocalHapticFeedback.current
    androidx.compose.runtime.LaunchedEffect(day.dateMillis, haptic) {
        androidx.compose.runtime.snapshotFlow { selected }.drop(1).collect {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DailyTrendMetricTabs(metric) { metric = it }
        val safeIndex = selected.coerceIn(0, (hours.size - 1).coerceAtLeast(0))
        val hour = hours.getOrNull(safeIndex)
        val value = hour?.let { metric.value(it) }
        val second = hour?.let { metric.secondary(it) }
        val reading = if (hour != null) dailyTrendReading(metric, hour, tempUnit, windUnit) else "暂无记录"
        Text(
            reading,
            style = MaterialTheme.typography.titleMedium,
            color = ZhishengText,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "${trendTimeLabel(hour?.timeMillis ?: day.dateMillis)} · ${dailyTrendMeta(metric, value, second, tempUnit, windUnit)}",
            style = MaterialTheme.typography.bodySmall,
            color = ZhishengTextSecondary,
        )
        DailyTrendGradientChart(
            hours = hours,
            metric = metric,
            tempUnit = tempUnit,
            windUnit = windUnit,
            isLight = isLight,
            selected = safeIndex,
            onSelect = { selected = it },
        )
        val count = hours.count { metric.value(it) != null || metric.secondary(it) != null }
        Text(
            if (count == 0) "当前天气源未提供当日${metric.title}数据"
            else if (isDailyToday(day.dateMillis)) "历史时段为本机保存的同源预报 · 已有$count/${hours.size}小时"
            else "当日已有$count/${hours.size}小时 · 空缺时段不作推算",
            style = MaterialTheme.typography.labelSmall,
            color = ZhishengTextTertiary,
        )
    }
}

/** 8 指标胶囊标签行（自写，替代旧页 mochi 分段控件）。 */
@Composable
private fun DailyTrendMetricTabs(
    current: DailyTrendMetric,
    onSelect: (DailyTrendMetric) -> Unit,
) {
    val isLight = LocalZhishengPalette.current.isLight
    val selectedBg = if (isLight) Color(0xFFF8FAFC) else Color.White.copy(alpha = 0x48 / 255f)
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DailyTrendMetric.entries.forEach { m ->
            val selected = m == current
            Text(
                m.segment,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) ZhishengText else ZhishengTextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(
                        color = if (selected) selectedBg else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable { onSelect(m) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

private fun dailyTrendMeta(
    metric: DailyTrendMetric,
    value: Double?,
    second: Double?,
    tempUnit: String,
    windUnit: String,
): String = when (metric) {
    DailyTrendMetric.TEMPERATURE -> {
        val cmp = when {
            value == null -> "体感数据暂无，暂不能计算温差"
            second == null -> "气温数据暂无，暂不能计算温差"
            else -> {
                val delta = ((value - second) * if (tempUnit == "f") 1.8 else 1.0).roundToInt()
                when {
                    delta == 0 -> "与实际温度相同（温差 0${if (tempUnit == "f") "°F" else "°C"}）"
                    delta > 0 -> "较实际温度高 $delta${if (tempUnit == "f") "°F" else "°C"}"
                    else -> "较实际温度低 ${-delta}${if (tempUnit == "f") "°F" else "°C"}"
                }
            }
        }
        "$cmp · ${trendFeelsLevel(value)}"
    }
    DailyTrendMetric.RAIN -> value?.roundToInt()?.let(::trendRainAdvice) ?: "该时段暂无记录"
    DailyTrendMetric.WIND -> trendMetricAdvice(metric, value)
    DailyTrendMetric.UV -> trendMetricAdvice(metric, value)
    DailyTrendMetric.HUMIDITY -> trendMetricAdvice(metric, value)
    DailyTrendMetric.PRESSURE -> trendMetricAdvice(metric, value)
    DailyTrendMetric.VISIBILITY -> trendMetricAdvice(metric, value)
    DailyTrendMetric.AQI -> value?.let(::trendAirAdvice) ?: "该时段暂无记录"
}

private fun trendFeelsLevel(value: Double?): String = when {
    value == null -> "暂无"
    value >= 33 -> "炎热"
    value >= 28 -> "较热"
    value >= 24 -> "舒适"
    value >= 18 -> "凉爽"
    value >= 10 -> "较冷"
    else -> "寒冷"
}

/** 逐时指标建议（yunsong 口径）：风 / 紫外线 / 湿度 / 气压 / 能见度。 */
private fun trendMetricAdvice(metric: DailyTrendMetric, value: Double?): String {
    if (value == null || value.isNaN()) return "暂未获取到该时段预测，请稍后刷新。"
    return when (metric) {
        DailyTrendMetric.WIND -> when {
            value >= 39 -> "风力较强，远离临时搭建物和高空坠物。"
            value >= 20 -> "风感明显，骑行和高空活动请注意安全。"
            else -> "风力平稳，适合正常安排出行。"
        }
        DailyTrendMetric.UV -> when {
            value >= 8 -> "防晒强度拉满，避开长时间直晒。"
            value >= 5 -> "外出做好防晒，午间尽量走阴凉处。"
            value >= 3 -> "日常防晒即可，别忘了补涂。"
            else -> "紫外线较弱，按需进行日常防护。"
        }
        DailyTrendMetric.HUMIDITY -> when {
            value >= 80 -> "空气偏潮湿，注意通风与衣物干燥。"
            value <= 30 -> "空气较干燥，建议及时补水保湿。"
            else -> "湿度适宜，体感相对舒适。"
        }
        DailyTrendMetric.PRESSURE -> "气压变化较快时，敏感人群可适当放慢活动节奏。"
        DailyTrendMetric.VISIBILITY -> when {
            value < 1 -> "能见度较低，驾车请减速并开启灯光。"
            value < 5 -> "视野一般，出行请留意道路情况。"
            else -> "视野良好，可正常安排出行。"
        }
        else -> ""
    }
}
