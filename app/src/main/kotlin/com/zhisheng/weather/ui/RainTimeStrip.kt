package com.zhisheng.weather.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.ui.theme.*
import kotlin.math.abs

@Composable
internal fun HomeRainTrend(past: RainWindow, future: RainWindow) {
    val scale = remember(past, future) { Nowcast.precipChartCeiling(past.samples + future.samples).coerceAtLeast(.05f) }
    val description = uiText("过去两小时与未来两小时降水趋势", LocalAppLanguage.current)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            RainStrip(past, scale, Modifier.weight(1f).height(24.dp))
            RainStrip(future, scale, Modifier.weight(1f).height(24.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (label in listOf("2 小时前", "现在", "2 小时后"))
                Text(label, color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun RainScrubber(window: RainWindow, picked: Long?, offset: Int?, choose: (Long) -> Unit) {
    val samples = window.samples
    val scale = remember(window) { Nowcast.precipChartCeiling(samples).coerceAtLeast(.05f) }
    val stamp = picked ?: window.from
    val selection = picked?.let { window.sampleAt(it) }
    val insertion = samples.binarySearchBy(selection?.timeMillis ?: stamp) { it.timeMillis }
    val language = LocalAppLanguage.current
    val haptic = LocalHapticFeedback.current
    val label = uiText("选择降水时刻", language)
    val state = if (picked == null) label else Fmt.clock(selection?.timeMillis ?: stamp, offset) + " · " +
        (selection?.let { window.reading(it).number + " mm/h" } ?: uiText("强度数据暂缺", language))
    val previous = uiText("上一个时间", language)
    val next = uiText("下一个时间", language)
    fun step(forward: Boolean): Boolean {
        if (samples.isEmpty()) return false
        val index = if (insertion >= 0) insertion + (if (forward) 1 else -1)
            else if (forward) -insertion - 1 else -insertion - 2
        val sample = samples.getOrNull(index) ?: return false
        choose(sample.timeMillis)
        return true
    }
    val currentChoose by rememberUpdatedState(choose)
    // Keep an in-progress drag continuous through the presentation's thirty-second clock tick.
    val liveWindow by rememberUpdatedState(window)
    val controls = if (samples.isEmpty()) Modifier else Modifier.semantics {
        contentDescription = label
        stateDescription = state
        progressBarRangeInfo = ProgressBarRangeInfo(window.fraction(stamp) * 120f, 0f..120f, steps = 119)
        setProgress { value ->
            val t = window.timestamp(value / 120f)
            currentChoose(if (window.bucket == null) window.sampleAt(t, Nowcast.MINUTE_MS / 2)?.timeMillis ?: t else t)
            true
        }
        customActions = listOf(CustomAccessibilityAction(previous) { step(false) }, CustomAccessibilityAction(next) { step(true) })
    }.onKeyEvent {
        it.type == KeyEventType.KeyDown && when (it.key) {
            Key.DirectionLeft -> step(false)
            Key.DirectionRight -> step(true)
            else -> false
        }
    }.focusable().pointerInput(window.history, haptic) {
        fun pick(x: Float): String? {
            val range = liveWindow
            val width = size.width.coerceAtLeast(1)
            val t = range.timestamp(x / width)
            val radius = (PRECIPITATION_WINDOW_MS * (9.dp.toPx() / width)).toLong().coerceAtMost(4 * Nowcast.MINUTE_MS)
            val sample = range.sampleAt(t, radius)
            currentChoose(if (range.bucket == null && sample != null) sample.timeMillis else t)
            return sample?.intensityLabel()
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            var dragging = false
            var lastBand: String? = null
            var lastPulse = 0L
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                val delta = change.position - down.position
                if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(delta.y) >= abs(delta.x)) break
                    dragging = true
                }
                if (dragging || !change.pressed) {
                    change.consume()
                    val band = pick(change.position.x)
                    if ((!dragging || band != lastBand) && change.uptimeMillis - lastPulse > 75) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        lastPulse = change.uptimeMillis
                    }
                    lastBand = band
                }
                if (!change.pressed) break
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (samples.isEmpty()) "此时段缺少降水强度样本" else "滑动查看降水强度",
                Modifier.weight(1f), color = ZhishengTextSecondary, style = MaterialTheme.typography.labelMedium)
            if (samples.isNotEmpty()) Text("0–" + if (scale < 1f) "$scale mm/h" else "${scale.toInt()} mm/h",
                color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        RainStrip(window, scale, Modifier.fillMaxWidth().height(58.dp).then(controls),
            cursor = picked.takeIf { samples.isNotEmpty() })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (t in listOf(window.from, window.from + PRECIPITATION_WINDOW_MS / 2, window.until)) {
                Text(if (t == (if (window.history) window.until else window.from)) "现在" else Fmt.clock(t, offset),
                    color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun RainStrip(window: RainWindow, scale: Float, modifier: Modifier, cursor: Long? = null) {
    val ink = if (window.history) ZhishengTextSecondary else ZhishengCyan
    val rule = ZhishengTextTertiary
    Canvas(modifier.clipToBounds()) {
        val base = size.height - 4.dp.toPx()
        val plot = (base - 5.dp.toPx()).coerceAtLeast(1f)
        var covered = 0f
        val step = window.bucket
        for (sample in window.samples) {
            val stamp = sample.timeMillis
            val left = window.fraction(if (window.history && step != null) stamp - step else stamp) * size.width
            val right = window.fraction(if (!window.history && step != null) stamp + step else stamp) * size.width
            if (left > covered) drawMissing(covered, left, rule)
            val y = base - plot * (sample.precip / scale).coerceIn(0f, 1f)
            if (step == null || right <= left + .5f) drawCircle(ink, 2.4.dp.toPx(), Offset(left, y))
            else {
                val gap = minOf((right - left) * .10f, 1.dp.toPx())
                val width = right - left - gap
                if (base > y) drawRect(ink.copy(alpha = .46f), Offset(left, y), Size(width, base - y))
                drawLine(ink, Offset(left, y), Offset(left + width, y), 1.5.dp.toPx())
            }
            covered = maxOf(covered, right)
        }
        if (covered < size.width) drawMissing(covered, size.width, rule)
        cursor?.let {
            val x = (window.fraction(it) * size.width).coerceIn(1f, size.width.coerceAtLeast(2f) - 1f)
            drawLine(ink, Offset(x, 2.dp.toPx()), Offset(x, base + 2.dp.toPx()), 1.4.dp.toPx(), StrokeCap.Round)
            drawCircle(ink, 2.6.dp.toPx(), Offset(x, 3.dp.toPx()))
        }
    }
}

private fun DrawScope.drawMissing(left: Float, right: Float, color: Color) {
    clipRect(left, 0f, right, size.height) {
        val pitch = 8.dp.toPx()
        var x = left - size.height
        while (x < right) {
            drawLine(color.copy(alpha = .16f), Offset(x, size.height), Offset(x + size.height, 0f), .8.dp.toPx())
            x += pitch
        }
    }
}
