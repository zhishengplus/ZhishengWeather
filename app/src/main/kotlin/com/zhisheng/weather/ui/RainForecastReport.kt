package com.zhisheng.weather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.theme.*
import java.util.Locale

@Composable
internal fun RainForecastReport(data: WeatherData, city: String?, p: PrecipitationPresentation, entryX: Float?, onBack: () -> Unit) {
    val now = p.nowMillis ?: weatherPresentationTime()
    var history by rememberSaveable(city) { mutableStateOf(false) }
    val window = remember(p, history, now) { RainWindow(p, history, now) }
    var selectionTime by rememberSaveable(city, history) { mutableStateOf<Long?>(null) }
    val picked = selectionTime?.takeIf { it in window.from..window.until || window.samples.binarySearchBy(it) { s -> s.timeMillis } >= 0 }
    val observed = if (!history && !p.dry && picked == null) data.observedRainReading() else null
    val sample = when {
        picked != null -> window.sampleAt(picked)
        observed != null -> null
        else -> window.opening
    }
    val reading = observed ?: sample?.let(window::reading)
    val hasReadings = window.samples.isNotEmpty() || reading != null
    val headline = when {
        !history -> p.summary
        window.peak == null -> "暂无降水回溯"
        window.peak.precip >= Nowcast.WET_THRESHOLD -> "回溯时段内有降水"
        else -> "已有回溯样本未显示降水"
    }
    val offset = data.utcOffsetSeconds
    val coverage = when {
        !history -> precipitationCoverageLabel(p, offset)
        window.samples.isEmpty() -> null
        else -> "模型回溯   " + Fmt.clock(window.from, offset) + "—" + Fmt.clock(window.until, offset)
    }
    val language = LocalAppLanguage.current
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val waterColor = if (isPhosphorVista) ZhishengCyan else ZhishengMint
    Box(Modifier.fillMaxSize().zhishengScreen()
        .background(Brush.verticalGradient(listOf(waterColor.copy(alpha = .10f), Color.Transparent)))
        .safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(end = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, uiText("返回", language), tint = ZhishengText) }
                Text("短时降水", Modifier.weight(1f), color = ZhishengText, style = MaterialTheme.typography.titleMedium)
                city?.takeIf(String::isNotBlank)?.let { Text(it, Modifier.widthIn(max = 165.dp), color = ZhishengTextSecondary,
                    style = MaterialTheme.typography.labelMedium) }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .padding(top = if (compact) 2.dp else 10.dp, bottom = 32.dp)) {
                RainPeriodTabs(history, waterColor) { history = it }
                Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
                Text(headline, color = ZhishengText, fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Medium)
                coverage?.let { Text(it, Modifier.padding(top = 3.dp), color = ZhishengTextSecondary,
                    style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(12.dp))
                val caption = reading?.caption(offset, language) ?: (picked?.let { Fmt.clock(it, offset) + " · " }.orEmpty() +
                    uiText("强度数据暂缺", language))
                Text(caption, color = ZhishengTextSecondary, style = MaterialTheme.typography.labelMedium)
                if (hasReadings) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(reading?.number ?: "—", color = ZhishengText, fontSize = if (compact) 32.sp else 40.sp,
                            lineHeight = if (compact) 39.sp else 48.sp, fontWeight = FontWeight.Light)
                        Text("mm/h", color = ZhishengTextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                RainWaterSurface(reading, immersive = true, modifier = Modifier.fillMaxWidth()
                    .height(if (compact) 132.dp else if (hasReadings) 212.dp else 112.dp), entryX = entryX)
                if (hasReadings) Text(if (reading != null) "按住水面，左右拨动" else "此时段缺少降水强度样本",
                    Modifier.align(Alignment.CenterHorizontally),
                    color = ZhishengTextSecondary, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(18.dp))
                RainScrubber(window, picked ?: sample?.timeMillis, offset) { selectionTime = it }
                Spacer(Modifier.height(18.dp))
                RainFacts(data, p, window, offset)
            }
        }
    }
}

@Composable
private fun RainPeriodTabs(history: Boolean, ink: Color, select: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(ZhishengCardBorder.copy(alpha = .23f)).padding(3.dp).selectableGroup()) {
        for (past in listOf(false, true)) {
            val selected = history == past
            Box(Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                .background(if (selected) ink.copy(alpha = .18f) else Color.Transparent)
                .selectable(selected = selected, role = Role.Tab) { select(past) }
                .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(if (past) "过去两小时" else "未来两小时", color = if (selected) ZhishengText else ZhishengTextSecondary,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun RainFacts(data: WeatherData, p: PrecipitationPresentation, window: RainWindow, offset: Int?) {
    val history = window.history
    val total = remember(window) {
        if (window.hourly) null else precipitationWindowTotal(window.samples, window.from, window.until, window.minutes, history)
    }
    total?.let {
        val amount = if (it > 0 && it < .01) "<0.01 mm" else String.format(Locale.US, "%.2f mm", it)
        RainFact(if (history) "两小时回溯降水量" else "两小时预计降水量", amount)
    }
    window.peak?.takeIf { it.precip >= Nowcast.WET_THRESHOLD }?.let {
        RainFact(if (history) "回溯峰值" else "预报峰值", Fmt.clock(it.timeMillis, offset) + "   " + String.format(Locale.US, "%.2f mm/h", it.precip))
    }
    if (window.samples.isNotEmpty()) {
        val resolution = if (window.hourly) "逐时预报" else window.minutes?.let { "$it 分钟" } ?: "随原始样本"
        RainFact("时间分辨率", resolution)
    }
    if (!history) {
        data.current?.precipMm?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            RainFact("实况降水强度", String.format(Locale.US, "%.2f mm/h", it))
        }
        data.rainDistanceKm?.takeIf { it.isFinite() && it >= 0 }?.let {
            RainFact("距最近雨区", String.format(Locale.US, "%.1f km", it))
        }
    }
    val source = if (history) precipitationHistoryLabel(data, p) else precipitationSourceLabel(data, p)
    if (source != null) {
        var expanded by rememberSaveable(history) { mutableStateOf(false) }
        val state = uiText(if (expanded) "已展开" else "已收起", LocalAppLanguage.current)
        val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "Source disclosure")
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
            .semantics { stateDescription = state }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("数据来源", Modifier.weight(1f), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp).rotate(angle), tint = ZhishengTextSecondary)
        }
        AnimatedVisibility(expanded) {
            Text(source, Modifier.padding(bottom = 12.dp), color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun RainFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
        Text(value, color = ZhishengText, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(color = ZhishengCardBorder.copy(alpha = .54f))
}
