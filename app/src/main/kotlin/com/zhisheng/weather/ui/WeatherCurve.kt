package com.zhisheng.weather.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path

/** Monotone Hermite interpolation: preserves samples and cannot invent rainfall extrema. */
internal fun weatherCurveTangents(points: List<Offset>): FloatArray {
    if (points.size < 2) return FloatArray(points.size)
    val slopes = FloatArray(points.lastIndex) { i ->
        (points[i + 1].y - points[i].y) / (points[i + 1].x - points[i].x).coerceAtLeast(0.001f)
    }
    return FloatArray(points.size) { i ->
        when (i) {
            0 -> slopes.first()
            points.lastIndex -> slopes.last()
            else -> {
                val a = slopes[i - 1]
                val b = slopes[i]
                if (a * b <= 0f) 0f else {
                    val left = points[i].x - points[i - 1].x
                    val right = points[i + 1].x - points[i].x
                    val w1 = 2f * right + left
                    val w2 = right + 2f * left
                    (w1 + w2) / (w1 / a + w2 / b)
                }
            }
        }
    }
}

internal fun weatherCurve(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points.first().x, points.first().y)
    weatherCurveSegments(points).forEach { cubicTo(it.control1.x, it.control1.y, it.control2.x, it.control2.y, it.end.x, it.end.y) }
}

internal data class WeatherCurveSegment(val start: Offset, val control1: Offset, val control2: Offset, val end: Offset) {
    /** The same curve traversed end to start, for closing a band along a second series. */
    fun reversed() = WeatherCurveSegment(end, control2, control1, start)
}

/** Points must be ordered by increasing x; tangents are undefined for a reversed series. */
internal fun weatherCurveSegments(points: List<Offset>): List<WeatherCurveSegment> {
    if (points.size < 2) return emptyList()
    val slopes = weatherCurveTangents(points)
    return (0 until points.lastIndex).map { i ->
        val a = points[i]
        val b = points[i + 1]
        val step = (b.x - a.x) / 3f
        WeatherCurveSegment(a, Offset(a.x + step, a.y + slopes[i] * step),
            Offset(b.x - step, b.y - slopes[i + 1] * step), b)
    }
}

/** Area between an upper and a lower series sampled at the same x positions. */
internal fun weatherCurveBand(upper: List<Offset>, lower: List<Offset>): Path = Path().apply {
    if (upper.size < 2 || upper.size != lower.size) return@apply
    moveTo(upper.first().x, upper.first().y)
    weatherCurveSegments(upper).forEach { cubicTo(it.control1.x, it.control1.y, it.control2.x, it.control2.y, it.end.x, it.end.y) }
    lineTo(lower.last().x, lower.last().y)
    weatherCurveSegments(lower).asReversed().map { it.reversed() }
        .forEach { cubicTo(it.control1.x, it.control1.y, it.control2.x, it.control2.y, it.end.x, it.end.y) }
    close()
}
