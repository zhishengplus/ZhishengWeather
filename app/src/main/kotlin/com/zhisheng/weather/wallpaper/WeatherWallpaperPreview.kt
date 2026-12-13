package com.zhisheng.weather.wallpaper

import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.WallpaperComposition
import com.zhisheng.weather.data.WallpaperTextPosition
import com.zhisheng.weather.data.CityRepository
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.data.WeatherCache
import com.zhisheng.weather.data.WeatherRepository
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.ui.skyPreviewMoments
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private data class WallpaperPreviewData(val weather: WeatherData, val city: City)

/**
 * Current weather and the sample gallery are separate. Only appearance preferences are persisted.
 */
@Composable
internal fun WeatherWallpaperSettingsCard(
    ambience: AmbienceLevel,
    showTemperature: Boolean,
    onAmbience: (String) -> Unit,
    onShowTemperature: () -> Unit,
    onApply: () -> Unit,
    metrics: Set<String> = emptySet(),
    onMetric: (String, Boolean) -> Unit = { _, _ -> },
    textPosition: WallpaperTextPosition = WallpaperTextPosition.STANDARD,
    onTextPosition: (WallpaperTextPosition) -> Unit = {},
    composition: WallpaperComposition = WallpaperComposition.LAKE,
    onComposition: (WallpaperComposition) -> Unit = {},
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val unit by SettingsRepository.tempUnit.collectAsState(initial = "c")
    val artwork by produceState<WallpaperArtwork?>(null, context) {
        value = withContext(Dispatchers.IO) { WallpaperArtwork.load(context.resources) }
    }
    val snapshot by produceState<WallpaperPreviewData?>(null, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = withContext(Dispatchers.IO) {
                    try {
                        val city = CityRepository.selectedCity.first() ?: return@withContext null
                        val cached = WeatherCache.load(context.applicationContext, city) ?: return@withContext null
                        val now = System.currentTimeMillis()
                        if (!WeatherWallpaperPolicy.isFresh(cached.savedAtMillis, cached.data.updateTime, now) ||
                            !WeatherRepository.cacheCompatible(cached.data, SettingsRepository.sourcePref.first())) {
                            return@withContext null
                        }
                        WallpaperPreviewData(cached.data, city)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                delay(WeatherWallpaperPolicy.CACHE_CHECK_MS)
            }
        }
    }
    var momentIndex by rememberSaveable { mutableIntStateOf(-1) }
    var sampleName by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val sample = WallpaperSample.entries.firstOrNull { it.name == sampleName }
    val moment = skyPreviewMoments.getOrNull(momentIndex)
    val previewNow by produceState(System.currentTimeMillis(), owner, sample, moment) {
        value = System.currentTimeMillis()
        if (sample == null && moment == null) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = System.currentTimeMillis()
                delay(WeatherWallpaperPolicy.SKY_CHECK_MS)
            }
        }
    }
    val scene = if (sample != null) remember(sample, unit) { sample.scene(unit) }
    else remember(snapshot, moment, if (moment == null) previewNow else null, unit) {
        val data = snapshot
        if (data == null) demoWallpaperScene(moment, unit)
        else buildWallpaperScene(data.weather, data.city, previewNow, unit, moment)
    }
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    val wet = scene.state.weather.hasWallpaperPrecipitation()
    val phase = produceState(0f, owner, ambience, wet) {
        value = 0f
        if (ambience == AmbienceLevel.OFF) return@produceState
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val saving = power.isPowerSaveMode
                value = if (saving) 0f else (SystemClock.elapsedRealtime() % 120_000L) / 120_000f
                delay(WeatherWallpaperPolicy.frameDelay(power.isInteractive, saving, true, wet))
            }
        }
    }
    val renderer = remember(artwork) { WeatherWallpaperRenderer(artwork) }
    val drawPreview: @Composable (Modifier) -> Unit = { modifier ->
        Canvas(modifier) {
            drawIntoCanvas { canvas ->
                renderer.draw(canvas.nativeCanvas, scene, phase.value, ambience, showTemperature,
                    width = size.width, height = size.height, metrics = metrics, textPosition = textPosition,
                    composition = composition)
            }
        }
    }
    val configuration = LocalConfiguration.current
    val ratio = (configuration.screenWidthDp / configuration.screenHeightDp.coerceAtLeast(1).toFloat()).coerceIn(.42f, 2.4f)
    val caption = when {
        sample != null -> "天气样片 · 应用后跟随首页城市"
        snapshot == null -> "示例天空 · 暂无近期天气读数"
        moment != null -> "当前天气 · 时段预览"
        else -> "当前城市 · 实况"
    }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = if (ratio > 1f) 530.dp else 270.dp)
            .fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(18.dp))) {
            if (!expanded) drawPreview(Modifier.matchParentSize())
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(caption, Modifier.weight(1f), color = ZhishengTextSecondary, fontSize = 12.sp)
            TextButton(onClick = { expanded = true }) { Text("全屏预览") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = sample == null, onClick = { sampleName = null }, label = { Text("当地天气") })
            FilterChip(selected = sample != null, onClick = { sampleName = (sample ?: WallpaperSample.ALPENGLOW).name },
                label = { Text("天气样片") })
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sample == null) {
                FilterChip(selected = momentIndex == -1, onClick = { momentIndex = -1 }, label = { Text("现在") })
                skyPreviewMoments.forEachIndexed { index, value ->
                    FilterChip(selected = momentIndex == index, onClick = { momentIndex = index }, label = { Text(value.label) })
                }
            } else WallpaperSample.entries.forEach { value ->
                FilterChip(selected = sample == value, onClick = { sampleName = value.name }, label = { Text(value.label) })
            }
        }
        Text("壁纸构图", color = ZhishengText, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WallpaperComposition.entries.forEach { value ->
                FilterChip(selected = composition == value, onClick = { onComposition(value) },
                    label = { Text(value.label) })
            }
        }
        Text("壁纸文字", color = ZhishengText, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WallpaperTextPosition.entries.forEach { position ->
                FilterChip(selected = textPosition == position, onClick = { onTextPosition(position) },
                    label = { Text(if (position == WallpaperTextPosition.HIDDEN && composition == WallpaperComposition.LAKE) "无文字" else position.label) })
            }
        }
        if (textPosition != WallpaperTextPosition.HIDDEN) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("显示温度", Modifier.weight(1f), color = ZhishengText, style = MaterialTheme.typography.titleSmall)
                Switch(checked = showTemperature, onCheckedChange = { onShowTemperature() })
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("附加天气", color = ZhishengText, style = MaterialTheme.typography.titleSmall)
                listOf("humidity" to "湿度", "precipitation" to "当前小时降水概率", "aqi" to "空气质量", "wind" to "风速").forEach { (key, label) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, modifier = Modifier.weight(1f), color = ZhishengTextSecondary, style = MaterialTheme.typography.bodySmall)
                        Switch(checked = key in metrics, onCheckedChange = { onMetric(key, it) })
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("氛围强度", color = ZhishengText, style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("关闭" to "off", "克制" to "subtle", "明显" to "vivid", "强烈" to "intense")
                    .forEach { (label, key) ->
                        FilterChip(selected = ambience.key == key, onClick = { onAmbience(key) },
                            label = { Text(label) })
                    }
            }
            Text("调节云层、雨雪、星光与水面波纹的动感。",
                color = ZhishengTextSecondary, fontSize = 12.sp)
        }
        Text("跟随首页城市，天光按当地太阳位置连续变化。应用中的壁纸会每小时更新天气，亮屏后补查；省电限制可能延后后台更新。在系统预览中确认后生效。",
            color = ZhishengTextSecondary, fontSize = 12.sp)
        Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) {
            Text("在系统预览中应用")
        }
    }
    if (expanded) Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            drawPreview(Modifier.fillMaxSize())
            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                color = Color(0xA5162231), shape = RoundedCornerShape(24.dp)) {
                TextButton(onClick = { expanded = false }) { Text("关闭预览", color = Color.White) }
            }
        }
    }
}
