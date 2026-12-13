package com.zhisheng.weather.ui.home

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.model.SkyPhotographyForecast
import com.zhisheng.weather.model.GlowAtmosphereHour
import com.zhisheng.weather.model.SceneWeatherData
import com.zhisheng.weather.model.WeatherData
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zhisheng.weather.R
import com.zhisheng.weather.data.Astronomy
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.GlowForecast
import com.zhisheng.weather.model.GlowKind
import com.zhisheng.weather.ui.Text
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.zhishengDialogPanel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
internal fun GlowDetailPage(scene: SceneWeatherData?, city: City?, weather: WeatherData?, onRetry: (() -> Unit)?,
    onSelectCity: (() -> Unit)?, onBack: () -> Unit) {
    val sky = scene?.sky
    val glow = sky?.glow
    if (glow != null && glow.endMillis > glow.startMillis && city != null &&
        city.latitude in -90.0..90.0 && city.longitude in -180.0..180.0) {
        GlowHorizon(city, glow, com.zhisheng.weather.ui.weatherPresentationTime(), sky.zoneId, sky, onBack)
    } else GlowPendingHorizon(city, weather, scene, onRetry, onSelectCity, onBack)
}

@Composable
private fun HorizonHeader(city: City?, onBack: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, uiText("返回", LocalAppLanguage.current), tint = Color.White)
        }
        Text("霞光时刻", color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(14.dp))
        city?.let {
            Text(it.name.ifBlank { it.displayName }, Modifier.weight(1f), color = Color(0xFFE1E6ED),
                style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Only controls avoid the cutout and gesture area. Short screens can scroll the whole control stack. */
@Composable
private fun HorizonControls(city: City?, onBack: (() -> Unit)?, skyGesture: Modifier = Modifier,
    controls: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().then(if (onBack != null) Modifier.safeDrawingPadding() else Modifier)) {
        val usable = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = usable)
            .padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp)) {
            HorizonHeader(city, onBack)
            Spacer(Modifier.fillMaxWidth().weight(1f).heightIn(min = 40.dp).then(skyGesture))
            controls()
        }
    }
}

@Composable
internal fun GlowPendingHorizon(city: City?, weather: WeatherData?, scene: SceneWeatherData?,
    onRetry: (() -> Unit)?, onSelectCity: (() -> Unit)?, onBack: () -> Unit) {
    val now = com.zhisheng.weather.ui.weatherPresentationTime()
    val solar = remember(city?.latitude, city?.longitude, now / 60_000) {
        com.zhisheng.weather.ui.components.solarSkyState(city?.latitude, city?.longitude, now)
    }
    val paper = Color(0xFFF1F2F1)
    val subtitle = Color(0xFFD3DDE4)
    val ridges = rememberGlowPlate(R.drawable.glow_dusk_ridges)
    val reliefGain by animateFloatAsState(if (ridges != null) 1f else 0f, tween(240), label = "relief")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        Color(0xFF17273D), Color(0xFF42596D), Color(0xFF687886), Color(0xFF233142))))) {
        Canvas(Modifier.matchParentSize()) {
            val cover = drawContext.canvas.nativeCanvas
            val saved = cover.save()
            try {
                val world = maxOf(size.width, size.height * .93f)
                cover.translate((size.width - world) * .5f, 0f)
                cover.scale(world, size.height)
                val terrain = AndroidGlowCanvas(cover, null, null, ridges)
                terrain.texture(GlowTexture.RIDGES, 0f, 1f, 0x162436, 0x8CA0AF, 0, 255, reliefGain, 0x71889E, .36f)
            } finally { cover.restoreToCount(saved) }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            .34f to Color.Transparent, .75f to Color(0xAA121F31), 1f to Color(0xF4101B29))))
        HorizonControls(city, onBack) {
            Text(if (city == null) "选择观赏地点" else glowAvailabilityText(scene), color = paper,
                fontSize = 25.sp, lineHeight = 34.sp)
            if (city != null) {
                availableGlowSunTimes(weather, now)?.let {
                    Text(it, Modifier.padding(top = 12.dp), color = subtitle, style = MaterialTheme.typography.bodyMedium)
                }
                solar?.let { Text("当前太阳高度  " + atlasNumber(it.altitude.toDouble(), "°"),
                    Modifier.padding(top = 8.dp), color = subtitle, style = MaterialTheme.typography.bodyMedium) }
                if (onRetry != null && scene != null) TextButton(onClick = onRetry) { Text("刷新霞光预报", color = paper) }
            } else if (onSelectCity != null) TextButton(onClick = onSelectCity) { Text("选择城市", color = paper) }
        }
    }
}

@Composable
internal fun GlowHorizon(city: City, glow: GlowForecast, now: Long, zone: String,
    skyForecast: SkyPhotographyForecast? = null, onBack: (() -> Unit)? = null) {
    val start = glow.startMillis - 90 * 60_000L
    val end = glow.endMillis + 90 * 60_000L
    val points = remember(city.latitude, city.longitude, start, end) { atlasSunPoints(city, start, end) }
    if (points.isEmpty()) return
    val scale = remember(points) {
        minOf(.52 / points.maxOf { it.altitude }.coerceAtLeast(12.0),
            .28 / (-points.minOf { it.altitude }).coerceAtLeast(12.0)).toFloat()
    }
    val focus = if (now in glow.startMillis..glow.endMillis) now else glow.startMillis + (glow.endMillis - glow.startMillis) / 2
    val initial = atlasTimeFraction(focus, start, end)
    var picked by rememberSaveable(city.locationKey, city.latitude, city.longitude, start, end) { mutableFloatStateOf(-1f) }
    var playing by remember(city.locationKey, city.latitude, city.longitude, start, end) { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(1) }
    val progress = if (picked >= 0f) picked else initial
    val stamp = start + ((end - start) * progress.toDouble()).roundToLong()
    val altitude = Astronomy.sunAltitudeDegrees(stamp, city.latitude, city.longitude)
    val time = remember(start, stamp / 60_000L, zone) { atlasTideEndLabel(start, stamp, zone) }
    val angle = remember((altitude * 10).roundToInt()) { atlasNumber(altitude, "°") }
    val language = LocalAppLanguage.current
    val controlLabel = uiText("选择太阳高度时间", language)
    val altitudeLabel = uiText("太阳高度", language)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Only an explicitly playing, visible scene advances. Resume from its own time after a suspension.
    LaunchedEffect(playing, visible, lifecycle, start, end) {
        if (!playing || !visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previous = withFrameNanos { it }
            while (playing) {
                val next = withFrameNanos { it }
                if (!playing) break
                picked = (picked + (next - previous) / 24_000_000_000f).coerceIn(0f, 1f)
                previous = next
                if (picked >= 1f) playing = false
                else delay(24L)
            }
        }
    }
    val scrubScene = rememberDraggableState { distance ->
        playing = false
        picked = ((if (picked >= 0f) picked else initial) + distance / width).coerceIn(0f, 1f)
    }
    val air = remember(glow.atmosphere, stamp / 60_000L) { glowAtmosphereAt(glow.atmosphere, stamp) }
    val accent = Color(0xFFFFCD96)
    val paper = Color(0xFFF7F2EB)
    val secondary = Color(0xFFE1DFE3)
    var conditions by rememberSaveable(city.locationKey, start) { mutableStateOf(false) }
    Box(if (onBack != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(640.dp)) {
        GlowPanorama(glow, progress, altitude.toFloat(), scale, air, Modifier.matchParentSize()
            .onGloballyPositioned {
                width = it.size.width.coerceAtLeast(1)
                visible = !it.boundsInWindow().isEmpty
            })
        Box(Modifier.matchParentSize().drawWithCache {
            val shorter = size.height < 420.dp.toPx() * fontScale.coerceIn(1f, 1.6f)
            val shade = if (shorter) Brush.verticalGradient(0f to Color(0x86122038),
                .20f to Color(0x55121D30), .49f to Color(0xA4141C2A),
                .77f to Color(0xB5101B29), 1f to Color(0xEC09111B))
            else Brush.verticalGradient(0f to Color(0x7D122038), .19f to Color.Transparent,
                .52f to Color.Transparent, .75f to Color(0x9B101B29), 1f to Color(0xEB09111B))
            onDrawBehind { drawRect(shade) }
        })
        HorizonControls(city, onBack, Modifier.draggable(scrubScene, Orientation.Horizontal)) {
            val title = vistaGlowEvent(glow, now, zone)
            Text(title, color = paper, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium)
            val conditionsLabel = uiText("查看观赏条件", language)
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = conditionsLabel) {
                conditions = true
                playing = false
            }.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(vistaGlowOutlook(glow), color = accent, style = MaterialTheme.typography.bodyMedium)
                    Text(vistaGlowWhenLabel(glow, zone), color = secondary, style = MaterialTheme.typography.bodySmall)
                }
                PhosphorIcon(R.drawable.ph_arrow_right, conditionsLabel, Modifier.size(18.dp), paper)
            }
            if (skyForecast?.stale == true) Text("缓存预报", color = accent, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("当地时间", color = secondary, style = MaterialTheme.typography.labelSmall)
                    Text(time, color = paper, style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f)) {
                    Text("太阳高度", color = secondary, style = MaterialTheme.typography.labelSmall)
                    Text(angle, color = paper, style = MaterialTheme.typography.titleLarge)
                }
                TextButton(onClick = {
                    if (!playing) picked = if (progress >= 1f) 0f else progress
                    playing = !playing
                }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    if (playing) Canvas(Modifier.size(16.dp)) {
                        for (x in listOf(.35f, .65f)) drawLine(accent, Offset(size.width * x, size.height * .20f),
                            Offset(size.width * x, size.height * .80f), 2.dp.toPx(), StrokeCap.Round)
                    } else Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = accent)
                    Spacer(Modifier.width(5.dp))
                    Text(if (playing) "暂停" else "播放光影", color = accent, style = MaterialTheme.typography.labelMedium)
                }
            }
            GlowTimeTrack(progress, start, end, zone, glow, accent, controlLabel, "$time · $altitudeLabel $angle") {
                playing = false
                picked = it
            }
        }
    }
    if (conditions) {
        com.zhisheng.weather.ui.components.WeatherOverlayDialog(onDismiss = { conditions = false }) { modifier ->
            Column(modifier.zhishengDialogPanel(glass = true).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("观赏条件", color = ZhishengText, style = MaterialTheme.typography.titleLarge)
                AtlasCaption("$time · 当地预报")
                if (air != null) {
                    AtlasCaption("低云 ${air.lowCloud.roundToInt()}%　中云 ${air.midCloud.roundToInt()}%　高云 ${air.highCloud.roundToInt()}%")
                    AtlasCaption("能见度 ${atlasNumber(air.visibilityKm, " km")}　降水 ${atlasNumber(air.rainMm, " mm")}")
                }
                for (reason in glow.reasons) AtlasCaption(reason)
                AtlasCaption(glow.quality)
                skyForecast?.let { AtlasSource(it.source, it.updatedAtMillis, zone) }
                AtlasCaption("山景为光照示意，地平线遮挡以现场为准。")
                AtlasCaption("示意地形数据 · Mapzen Terrain Tiles / USGS")
                TextButton(onClick = { conditions = false }) { Text("关闭") }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GlowTimeTrack(progress: Float, start: Long, end: Long, zone: String, glow: GlowForecast,
    accent: Color, label: String, selectedTime: String, onSelect: (Float) -> Unit) {
    val first = atlasTimeFraction(glow.startMillis, start, end)
    val last = atlasTimeFraction(glow.endMillis, start, end)
    val ticks = remember(start, end, zone) {
        val local = vistaGlowZone(zone)
        buildList {
            var stamp = Math.floorDiv(start, 60_000L) * 60_000L + 60_000L
            while (stamp < end) {
                val minute = java.time.Instant.ofEpochMilli(stamp).atZone(local).minute
                if (minute % 10 == 0) add(atlasTimeFraction(stamp, start, end) to (minute % 30 == 0))
                stamp += 60_000L
            }
        }
    }
    Slider(value = progress, onValueChange = onSelect,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            contentDescription = label
            stateDescription = selectedTime
        },
        thumb = {
            Canvas(Modifier.size(width = 12.dp, height = 29.dp)) {
                val top = Offset(center.x, 3.dp.toPx())
                val bottom = Offset(center.x, size.height - 3.dp.toPx())
                drawLine(Color(0xFF383039), top, bottom, 4.5.dp.toPx(), StrokeCap.Round)
                drawLine(Color(0xFFFFE4BC), top, bottom, 2.dp.toPx(), StrokeCap.Round)
                drawCircle(Color(0xFFFFE4BC), 2.6.dp.toPx(), top)
            }
        },
        track = {
            Canvas(Modifier.fillMaxWidth().height(32.dp)) {
                val y = center.y
                val startX = first * size.width
                val endX = last * size.width
                val edge = Color(0xFF87909E)
                drawLine(edge.copy(alpha = .78f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                drawLine(Brush.horizontalGradient(listOf(accent.copy(alpha = .70f), Color(0xFFFFDCB1),
                    Color(0xFFEBA684)), startX, endX), Offset(startX, y), Offset(endX, y), 3.dp.toPx(), StrokeCap.Round)
                for ((where, major) in ticks) {
                    val x = where * size.width
                    val height = (if (major) 6.dp else 2.5.dp).toPx()
                    drawLine(if (where in first..last) accent else edge, Offset(x, y - height),
                        Offset(x, y - 1.dp.toPx()), .95.dp.toPx())
                }
            }
        })
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(atlasClock(start, zone), color = Color(0xFFE0E3E7), style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(width = 12.dp, height = 3.dp)) {
                drawLine(accent, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
            }
            Spacer(Modifier.width(5.dp))
            Text("观赏时段", color = accent, style = MaterialTheme.typography.labelSmall)
        }
        Text(atlasTideEndLabel(start, end, zone), color = Color(0xFFE0E3E7), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun GlowPanorama(glow: GlowForecast, progress: Float, altitude: Float, scale: Float, air: GlowAtmosphereHour?, modifier: Modifier) {
    val dawn = glow.kind == GlowKind.DAWN
    val sky = rememberGlowPlate(if (dawn) R.drawable.glow_dawn_sky else R.drawable.glow_dusk_sky)
    val bank = rememberGlowPlate(R.drawable.glow_cloud_banks)
    val ceiling = if (glow.atmosphere?.any { it.lowCloud > 48 } == true)
        rememberGlowPlate(R.drawable.sky_stratus_optics) else null
    val ridges = rememberGlowPlate(if (dawn) R.drawable.glow_dawn_ridges else R.drawable.glow_dusk_ridges)
    val plateGain by animateFloatAsState(if (sky != null && bank != null && ridges != null) 1f else 0f,
        tween(240), label = "horizonRelief")
    val label = uiText("当地晨昏光影，可横向拖动时间", LocalAppLanguage.current)
    val clarity = when (glow.grade) {
        "不建议专程去" -> .38f
        "条件一般" -> .65f
        "可以碰碰运气" -> .83f
        else -> 1f
    }
    Canvas(modifier
        .semantics { contentDescription = label }) {
        val canvas = drawContext.canvas.nativeCanvas
        val saved = canvas.save()
        try {
            val worldWidth = maxOf(size.width, size.height * .93f)
            val sun = (if (dawn) .09f else .45f) + .46f * progress
            val camera = (worldWidth * sun - size.width * (if (dawn) .46f else .58f)).coerceIn(0f, worldWidth - size.width)
            canvas.translate(-camera, 0f)
            canvas.scale(worldWidth, size.height)
            val layers = AndroidGlowCanvas(canvas, sky, bank, ridges, worldWidth / size.height, plateGain, ceiling)
            paintGlowLandscape(layers, dawn, progress, altitude, scale, clarity, air)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}

// Each plate is decoded at most once per visible scene, outside the animation/UI thread.
@Composable
private fun rememberGlowPlate(id: Int): Bitmap? {
    val context = LocalContext.current
    val resources = context.resources
    val preview = LocalInspectionMode.current
    val sample = remember(resources) {
        val metrics = resources.displayMetrics
        val lowMemory = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
        if (lowMemory || maxOf(metrics.widthPixels, metrics.heightPixels) <= 1250) 2 else 1
    }
    fun decode() = BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply {
        inScaled = false
        inSampleSize = sample
    })
    if (preview) return remember(id, sample) { decode() }
    return key(id, sample) {
        produceState<Bitmap?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { decode() } }.value
    }
}

private val glowSkyStops = floatArrayOf(0f, .40f, .70f, 1f)
private val bloomStops = floatArrayOf(0f, .22f, .55f, 1f)
private fun opaque(rgb: Int) = rgb or 0xFF000000.toInt()

private class AndroidGlowCanvas(val canvas: AndroidCanvas, val cirrus: Bitmap?, val banks: Bitmap?, val ridges: Bitmap?,
    val aspect: Float = 1f, val plateGain: Float = 1f, val ceiling: Bitmap? = null) : GlowLandscapeCanvas {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    override fun sky(zenith: Int, middle: Int, horizon: Int) {
        paint.shader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(opaque(zenith), opaque(middle), opaque(horizon), opaque(horizon)),
            glowSkyStops, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1f, 1f, paint)
        paint.shader = null
    }

    override fun light(x: Float, y: Float, radiusX: Float, radiusY: Float, color: Int, strength: Float) {
        if (strength <= .002f) return
        val saved = canvas.save()
        canvas.translate(x, y)
        canvas.scale(radiusX, radiusY)
        paint.shader = RadialGradient(0f, 0f, 1f, intArrayOf(opaque(color), color or 0xBE000000.toInt(),
            color or 0x39000000, color), bloomStops, Shader.TileMode.CLAMP)
        paint.alpha = (strength * 255).roundToInt()
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restoreToCount(saved)
        paint.alpha = 255
        paint.shader = null
    }

    override fun sun(x: Float, y: Float, radius: Float, color: Int, strength: Float) {
        if (strength <= .004f) return
        paint.color = opaque(color)
        paint.alpha = (255 * strength).roundToInt()
        val rx = radius / aspect
        canvas.drawOval(x - rx, y - radius, x + rx, y + radius, paint)
        paint.color = android.graphics.Color.WHITE
    }

    override fun texture(layer: GlowTexture, left: Float, width: Float, shadow: Int, highlight: Int,
                         blackPoint: Int, whitePoint: Int, opacity: Float, airColor: Int, extinction: Float) {
        val bitmap = when (layer) {
            GlowTexture.CIRRUS -> cirrus
            GlowTexture.LOW_CEILING -> ceiling
            GlowTexture.CLOUD_BANKS -> banks
            GlowTexture.RIDGES -> ridges
        } ?: return
        if (opacity * plateGain <= .002f) return
        val coefficients = FloatArray(20)
        for (row in 0..2) {
            val shift = (2 - row) * 8
            val dark = shadow shr shift and 255
            val light = highlight shr shift and 255
            val slope = (light - dark).toFloat() / (whitePoint - blackPoint)
            if (layer == GlowTexture.RIDGES) {
                coefficients[row * 5] = slope
                coefficients[row * 5 + 1] = (((airColor shr shift) and 255) - dark) * extinction / 255f
                coefficients[row * 5 + 2] = -slope * extinction
            } else {
                coefficients[row * 5] = .2126f * slope
                coefficients[row * 5 + 1] = .7152f * slope
                coefficients[row * 5 + 2] = .0722f * slope
            }
            coefficients[row * 5 + 4] = dark - blackPoint * slope
        }
        coefficients[18] = 1f
        paint.colorFilter = ColorMatrixColorFilter(coefficients)
        paint.alpha = (opacity * plateGain * 255).roundToInt()
        canvas.drawBitmap(bitmap, null, RectF(left, layer.top, left + width, layer.bottom), paint)
        paint.colorFilter = null
        paint.alpha = 255
    }

    override fun lightCloudBank(left: Float, width: Float, x: Float, y: Float, color: Int, strength: Float) {
        if (strength <= .002f) return
        val banks = banks ?: return
        if (plateGain <= .002f) return
        val layer = GlowTexture.CLOUD_BANKS
        val cloud = BitmapShader(banks, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(width / banks.width, (layer.bottom - layer.top) / banks.height); postTranslate(left, layer.top) })
        }
        val light = RadialGradient(0f, 0f, 1f, opaque(color), color, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(.42f, .35f); postTranslate(x, y) })
        }
        paint.shader = ComposeShader(cloud, light, PorterDuff.Mode.SRC_IN)
        paint.alpha = (255 * strength * plateGain).roundToInt()
        canvas.drawRect(left, layer.top, left + width, layer.bottom, paint)
        paint.shader = null
        paint.alpha = 255
    }
}
