package com.zhisheng.weather.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.components.WeatherIcon
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.vistaMarkerHalo
import com.zhisheng.weather.ui.theme.vistaTemperatureScale

/** Only a likely chance is worth a label in a list row; smaller ones stay in the day's details. */
internal fun vistaLikelyChance(probability: Int?): Int? = probability?.takeIf { it in 30..100 }

/**
 * Daily-list weather icon with the likely precipitation chance hanging beneath it. The label is
 * placed in the row's vertical padding and does not take part in measurement, so every icon in
 * a list stays centred on the row's text line.
 */
@Composable
internal fun VistaDailyIcon(condition: WeatherCondition?, precipProbability: Int?, showChance: Boolean = true) {
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        WeatherIcon(condition, Modifier.size(28.dp))
        vistaLikelyChance(precipProbability)?.takeIf { showChance }?.let { chance ->
            Text("$chance%", Modifier.align(Alignment.BottomCenter).wrapContentSize(unbounded = true).offset(y = 14.dp)
                .semantics { contentDescription = "降水概率 $chance%" },
                color = LocalZhishengPalette.current.cyan, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * One day's range on the shared week scale. Position and length come from [tempBarParams];
 * colour encodes the absolute temperature along the bar, so a mild day never reads hot just
 * because the week is cold. [current] marks the live reading and is only passed for today.
 */
@Composable
internal fun VistaTemperatureRangeBar(
    low: Double?,
    high: Double?,
    weekLow: Double,
    weekHigh: Double,
    unit: String,
    modifier: Modifier = Modifier,
    current: Double? = null,
) {
    val palette = LocalZhishengPalette.current
    val halo = vistaMarkerHalo(palette.isLight)
    Canvas(modifier.height(10.dp)) {
        val stroke = 5.dp.toPx()
        val y = center.y
        // Round caps stay inside the canvas so the bar ends line up with the temperature labels.
        val inset = stroke / 2f
        val track = (size.width - stroke).coerceAtLeast(0f)
        drawLine(palette.cardBorder.copy(alpha = 0.35f), Offset(inset, y), Offset(inset + track, y), stroke, StrokeCap.Round)
        if (low == null || high == null || !low.isFinite() || !high.isFinite()) return@Canvas
        val (start, _, width) = tempBarParams(low, high, weekLow, weekHigh, unit)
        val x0 = inset + track * start
        val x1 = inset + track * (start + width)
        val cold = minOf(low, high)
        val warm = maxOf(low, high)
        val brush = if (x1 - x0 < 1f) SolidColor(vistaTemperatureScale(warm, palette.isLight))
        else Brush.horizontalGradient(
            *Array(5) { step ->
                val fraction = step / 4f
                fraction to vistaTemperatureScale(cold + (warm - cold) * fraction, palette.isLight)
            },
            startX = x0, endX = x1,
        )
        drawLine(brush, Offset(x0, y), Offset(x1, y), stroke, StrokeCap.Round)
        val reading = current?.takeIf(Double::isFinite) ?: return@Canvas
        val shown = if (unit == "f") reading * 9.0 / 5.0 + 32.0 else reading
        val fraction = ((shown - weekLow) / (weekHigh - weekLow).coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
        val at = Offset(inset + track * fraction, y)
        drawCircle(halo, 4.dp.toPx(), at)
        drawCircle(palette.text, 2.6.dp.toPx(), at)
    }
}
