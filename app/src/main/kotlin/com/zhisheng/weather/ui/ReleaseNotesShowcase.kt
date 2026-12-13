package com.zhisheng.weather.ui

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zhisheng.weather.R
import com.zhisheng.weather.i18n.LocalAppLanguage
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.model.GlowForecast
import com.zhisheng.weather.model.GlowKind
import com.zhisheng.weather.model.PrecipitationPhase
import com.zhisheng.weather.ui.components.LocalCityPageMotionRunning
import com.zhisheng.weather.ui.home.GlowPanorama
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.isPhosphorVista
import kotlin.math.roundToInt

internal enum class ReleaseHighlight(val label: String, val title: String, val detail: String) {
    GLOW("霞光", "日落前后，天色怎么变？", "拖动图中的时间轴试试。在首页打开「霞光时刻」，还能查看当地的观赏时段。"),
    RAIN("降水", "出门时，雨会有多大？", "在图上拨一拨水面。首页的「短时降水」可以逐段查看雨雪强度，水位越高，降水越强。"),
    DESKTOP("桌面", "把未来两天的预报放到桌面", "长按桌面空白处，在小组件列表找到「枳生天气」，添加「时日预报」。上半张看逐时天气，下面两行看逐日预报。"),
}

@Composable
internal fun ReleaseNotesShowcase(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    highlight: ReleaseHighlight,
    onHighlightChange: (ReleaseHighlight) -> Unit,
    wideLayout: Boolean = false,
) {
    val p = LocalZhishengPalette.current
    val motion = rememberShowcaseMotion()
    val play = animate && motion.allowed
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp)) {
            ReleaseHighlight.entries.forEach { item ->
                val selected = item == highlight
                Box(Modifier.weight(1f).selectable(selected = selected, role = Role.Tab, onClick = { onHighlightChange(item) })
                    .heightIn(min = 48.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                    Text(item.label, color = if (selected) p.text else p.textSecondary,
                        fontSize = 15.sp, lineHeight = 22.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    if (selected) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                        .size(width = 18.dp, height = 2.dp).background(p.mint, RoundedCornerShape(2.dp)))
                }
            }
        }
        Crossfade(targetState = highlight, animationSpec = tween(if (play) 180 else 0), label = "releaseGuide") { page ->
            if (wideLayout) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReleaseGuideArt(page, play, motion.foreground, Modifier.weight(1.05f))
                    ReleaseGuideCaption(page, Modifier.weight(1f))
                }
            } else {
                Column {
                    ReleaseGuideArt(page, play, motion.foreground, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                    ReleaseGuideCaption(page, Modifier.padding(start = 20.dp, end = 20.dp, top = 15.dp, bottom = 18.dp))
                }
            }
        }
    }
}

@Composable
private fun ReleaseGuideArt(page: ReleaseHighlight, play: Boolean, foreground: Boolean, modifier: Modifier) {
    val p = LocalZhishengPalette.current
    BoxWithConstraints(modifier
        .clip(RoundedCornerShape(if (isPhosphorVista) 16.dp else 5.dp)).background(p.card)) {
        val view = LocalView.current
        var visible by remember { mutableStateOf(false) }
        val clock = remember { Animatable(0f) }
        LaunchedEffect(page, play, foreground, visible) {
            if (!play) clock.snapTo(1f)
            else if (page != ReleaseHighlight.RAIN && visible && foreground && clock.value < 1f) {
                clock.animateTo(1f, tween((1600 * (1f - clock.value)).roundToInt().coerceAtLeast(1)))
            }
        }
        Box(Modifier.fillMaxWidth().height((maxWidth * .62f).coerceIn(150.dp, 240.dp))
            .onGloballyPositioned {
                val b = it.boundsInWindow()
                visible = b.width > 0 && b.height > 0 && b.left < view.rootView.width &&
                    b.top < view.rootView.height && b.bottom > 0 && b.right > 0
            }) {
            when (page) {
                ReleaseHighlight.GLOW -> GlowReleaseScene { if (play) clock.value else 1f }
                ReleaseHighlight.RAIN -> {
                    val sample = remember { RainReading(8f, PrecipitationPhase.RAIN, "", null, "") }
                    CompositionLocalProvider(LocalCityPageMotionRunning provides play) {
                        RainWaterSurface(sample, immersive = true, modifier = Modifier.fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 6.dp), entryX = .45f, ambientMotion = false)
                    }
                }
                ReleaseHighlight.DESKTOP -> DesktopReleaseScene { if (play) clock.value else 1f }
            }
        }
    }
}

@Composable
private fun ReleaseGuideCaption(page: ReleaseHighlight, modifier: Modifier) {
    val p = LocalZhishengPalette.current
    Column(modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(page.title, color = p.text, fontSize = 19.sp, lineHeight = 27.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        Text(page.detail, color = p.textSecondary, fontSize = 14.sp, lineHeight = 22.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlowReleaseScene(progress: () -> Float) {
    val example = remember { GlowForecast(GlowKind.DUSK, "可以碰碰运气", 0L, 3_600_000L, emptyList()) }
    var selectedTime by rememberSaveable { mutableStateOf<Float?>(null) }
    val time = selectedTime ?: (.16f + .46f * progress())
    val label = uiText("预览日落前后的天色", LocalAppLanguage.current)
    Box(Modifier.fillMaxSize()) {
        GlowPanorama(example, time, 8f - 15f * time, .28f / 12f, null, Modifier.matchParentSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(
            listOf(Color.Transparent, Color(0xBD1D2430)))).padding(horizontal = 18.dp)) {
            Slider(time, onValueChange = { selectedTime = it }, modifier = Modifier.fillMaxWidth()
                .heightIn(min = 48.dp).semantics { contentDescription = label },
                thumb = {
                    Canvas(Modifier.size(14.dp, 24.dp)) {
                        val a = Offset(center.x, 2.dp.toPx())
                        val b = Offset(center.x, size.height - 2.dp.toPx())
                        drawLine(Color(0xFF403849), a, b, 5.dp.toPx(), StrokeCap.Round)
                        drawLine(Color(0xFFFFE4B5), a, b, 3.dp.toPx(), StrokeCap.Round)
                    }
                }, track = {
                    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                        drawLine(Color.White.copy(alpha = .68f), Offset(0f, center.y),
                            Offset(size.width, center.y), 1.dp.toPx())
                        for (i in 0..20) {
                            val x = i * size.width / 20f
                            val h = (if (i % 5 == 0) 6.dp else 3.dp).toPx()
                            drawLine(Color.White.copy(alpha = .8f), Offset(x, center.y - h), Offset(x, center.y), 1.dp.toPx())
                        }
                    }
                })
        }
    }
}

@Composable
private fun DesktopReleaseScene(progress: () -> Float) {
    val vista = isPhosphorVista
    val colors = if (vista) listOf(Color(0xFFC6D5DA), Color(0xFF92A9B5))
        else listOf(Color(0xFF293330), Color(0xFF0E1715))
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(colors)).padding(10.dp), contentAlignment = Alignment.Center) {
        Image(painterResource(if (vista) R.drawable.widget_preview_vista_combo else R.drawable.widget_preview_classic_combo),
            contentDescription = uiText("时日预报小组件", LocalAppLanguage.current),
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val p = progress()
                scaleX = .94f + .06f * p
                scaleY = scaleX
                translationY = (1f - p) * 7.dp.toPx()
            }, contentScale = ContentScale.Fit)
    }
}

private data class ShowcaseMotion(val allowed: Boolean, val foreground: Boolean)

/** No animation polling; changes in system animation settings, read-aloud navigation or lifecycle are observed. */
@Composable
private fun rememberShowcaseMotion(): ShowcaseMotion {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preview = LocalInspectionMode.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    fun current() = ShowcaseMotion(
        allowed = !preview && runCatching { ValueAnimator.areAnimatorsEnabled() &&
            accessibility?.isTouchExplorationEnabled != true }.getOrDefault(false),
        foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
    )
    var state by remember(context, lifecycle, preview) { mutableStateOf(current()) }
    if (!preview) DisposableEffect(context, lifecycle, accessibility) {
        fun refresh() { state = current() }
        val setting = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { refresh() }
        val life = LifecycleEventObserver { _, _ -> refresh() }
        val registered = runCatching { context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, setting) }.isSuccess
        accessibility?.addTouchExplorationStateChangeListener(touch)
        lifecycle.addObserver(life)
        refresh()
        onDispose {
            lifecycle.removeObserver(life)
            accessibility?.removeTouchExplorationStateChangeListener(touch)
            if (registered) context.contentResolver.unregisterContentObserver(setting)
        }
    }
    return state
}
