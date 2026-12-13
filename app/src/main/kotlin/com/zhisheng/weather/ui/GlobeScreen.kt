package com.zhisheng.weather.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.*
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.zhisheng.weather.R
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val GLOBE_URL = "https://appassets.androidplatform.net/assets/globe/index.html"
private val globeBackground = Color(0xFF050810)
private val globePanel = Color(0xE60A0F1E)
private val globeAccent = Color(0xFF75C5F8)
private val globeMuted = Color(0xFFB2BCCA)

private class GlobeRenderView(context: Context) : WebView(context) {
    var released = false
        private set
    fun releaseRenderer() {
        if (released) return
        released = true
        stopLoading(); removeJavascriptInterface("AndroidGlobe"); destroy()
    }
}

/** Bridge callbacks are bounded and become inert as soon as their WebView is released. */
private class GlobeBridge(
    val ready: () -> Unit, val error: (String) -> Unit,
    val radar: (List<GlobeRadarFrame>) -> Unit, val cloud: (String) -> Unit,
    val status: (Pair<String, String>) -> Unit, val stage: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var open = true
    private fun post(action: () -> Unit) { if (open) handler.post { if (open) action() } }
    fun close() { open = false; handler.removeCallbacksAndMessages(null) }
    @JavascriptInterface fun onReady() = post(ready)
    @JavascriptInterface fun onError(message: String) = post { error(message.take(180)) }
    @JavascriptInterface fun onRadarFrames(raw: String) = post { radar(globeRadarFrames(raw)) }
    @JavascriptInterface fun onCloudDate(date: String) = post {
        if (date == "" || date == "pending" || date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) cloud(date)
    }
    @JavascriptInterface fun onLayerStatus(raw: String) = post { globeLayerStatus(raw)?.let(status) }
    @JavascriptInterface fun onStage(text: String) = post { android.util.Log.i("GlobeDiag", text); stage(text.take(120)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlobeScreen(onBack: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val controlsMaxHeight = (LocalConfiguration.current.screenHeightDp * 0.48f).dp
    var topHeight by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var cloudOn by rememberSaveable { mutableStateOf(true) }
    var radarOn by rememberSaveable { mutableStateOf(true) }
    var cloudDate by remember { mutableStateOf("pending") }
    var frames by remember { mutableStateOf(emptyList<GlobeRadarFrame>()) }
    var frameIndex by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var statuses by remember { mutableStateOf(emptyMap<String, String>()) }
    var diag by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    fun eval(script: String) { if (ready && (webView as? GlobeRenderView)?.released == false)
        webView?.evaluateJavascript("window.Globe && ($script)", null) }
    fun reload() {
        playing = false; ready = false; error = null; frames = emptyList(); frameIndex = 0
        cloudDate = "pending"; statuses = emptyMap(); diag = ""; webView = null; generation++
    }
    BackHandler(onBack = onBack)
    DisposableEffect(lifecycleOwner, webView) {
        val view = webView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { foreground = true; if ((view as? GlobeRenderView)?.released == false) view?.onResume(); eval("Globe.setActive(true)") }
                Lifecycle.Event.ON_PAUSE -> { foreground = false; eval("Globe.setActive(false)"); if ((view as? GlobeRenderView)?.released == false) view?.onPause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (!foreground) view?.onPause()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // The page marks <body class="ready"> itself before it calls the bridge, so polling keeps the screen
    // usable even when the JavaScript interface never delivers onReady.
    LaunchedEffect(generation) {
        var waited = 0L
        while (waited < 30_000L) {
            delay(1000); waited += 1000
            if (ready || error != null) return@LaunchedEffect
            val view = webView as? GlobeRenderView ?: continue
            if (view.released) return@LaunchedEffect
            if (waited % 5000L == 0L) android.util.Log.i("GlobeDiag", "view=" + view.width + "x" + view.height + " measured=" + view.measuredWidth + "x" + view.measuredHeight)
            view.evaluateJavascript("(function(){return (document.body && document.body.className) || ''})()") { value ->
                if (!ready && value?.contains("ready") == true) ready = true
            }
        }
        if (!ready && error == null) error = "地球页面启动超时，请重新加载"
    }
    LaunchedEffect(ready, foreground, cloudOn, radarOn, frameIndex, frames, topHeight) {
        if (ready) {
            eval("Globe.setCreditTop(${topHeight / density})")
            eval("Globe.setActive($foreground)")
            eval("Globe.setCloudVisible($cloudOn)")
            eval("Globe.setRadarVisible($radarOn)")
            if (frames.isNotEmpty()) eval("Globe.setRadarFrame(${frameIndex.coerceIn(frames.indices)})")
        }
    }
    LaunchedEffect(playing, radarOn, frames, foreground, ready) {
        if (!playing || !radarOn || frames.size < 2 || !foreground || !ready) return@LaunchedEffect
        while (true) { delay(900); frameIndex = (frameIndex + 1) % frames.size }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(globeBackground)) {
        // A WebView created while the overlay transition still reports zero height keeps a zero-height
        // layout viewport, so Cesium never renders a frame; wait for a real size before hosting it.
        if (maxWidth > 0.dp && maxHeight > 0.dp) key(generation) {
            GlobeWebView(
                bridge = remember { GlobeBridge(
                    ready = { ready = true; error = null }, error = { error = it; ready = false; playing = false },
                    radar = { frames = it; frameIndex = (it.size - 1).coerceAtLeast(0); playing = false },
                    cloud = { cloudDate = it }, status = { statuses = statuses + it }, stage = { diag = it }) },
                onCreated = { webView = it }, modifier = Modifier.fillMaxSize(),
            )
        }
        if (!ready || error != null) {
            Column(Modifier.align(Alignment.Center).padding(horizontal = 28.dp, vertical = 80.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error == null) CircularProgressIndicator(color = globeAccent)
                Text(error ?: "正在启动地球…", color = Color.White, style = MaterialTheme.typography.titleMedium)
                if (error == null && diag.isNotBlank()) Text(diag, color = globeMuted, style = MaterialTheme.typography.labelSmall)
                if (error != null) TextButton(onClick = ::reload) { Text("重新加载", color = globeAccent) }
            }
        }
        // Back and retry remain available during loading, offline failures and GPU errors.
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { topHeight = it.height }.statusBarsPadding().padding(12.dp)
            .clip(RoundedCornerShape(16.dp)).background(globePanel).padding(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text("地球云图", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("逐日卫星合成 · 雷达历史", color = globeMuted, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = ::reload) { Text("刷新", color = globeAccent) }
            }
            if (ready) TextButton(onClick = { eval("Globe.flyHome()") }, modifier = Modifier.align(Alignment.End)) {
                Text("回到中国", color = globeAccent)
            }
        }
        if (ready && error == null) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp)
                .clip(RoundedCornerShape(16.dp)).background(globePanel).heightIn(max = controlsMaxHeight)
                .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = cloudOn, onClick = { cloudOn = !cloudOn }, enabled = cloudDate != "",
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Transparent, selectedContainerColor = Color(0xFF255676)),
                        label = { Text("卫星图", color = if (cloudDate == "") globeMuted else Color.White) })
                    FilterChip(selected = radarOn, onClick = { radarOn = !radarOn }, enabled = frames.isNotEmpty(),
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Transparent, selectedContainerColor = Color(0xFF255676)),
                        label = { Text("雷达", color = Color.White) })
                }
                Text(when (cloudDate) { "pending" -> "正在确认卫星影像日期…"; "" -> "卫星合成图暂不可用";
                    else -> "卫星合成：$cloudDate（UTC日期）" }, color = globeMuted, style = MaterialTheme.typography.bodySmall)
                statuses.filterKeys { it != "radar" }.values.forEach { Text(it, color = globeMuted, style = MaterialTheme.typography.bodySmall) }
                if (radarOn && frames.isNotEmpty()) {
                    Text("雷达帧：${frames[frameIndex.coerceIn(frames.indices)].label()}（手机时区）", color = Color.White,
                        style = MaterialTheme.typography.bodyMedium)
                    if (frames.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { playing = !playing }) {
                            if (playing) Icon(painterResource(R.drawable.ic_globe_pause), "暂停", tint = Color.White)
                            else Icon(Icons.Filled.PlayArrow, "播放", tint = Color.White)
                        }
                        Slider(value = frameIndex.toFloat(), onValueChange = { playing = false; frameIndex = it.roundToInt().coerceIn(frames.indices) },
                            valueRange = 0f..frames.lastIndex.toFloat(), steps = (frames.size - 2).coerceAtLeast(0), modifier = Modifier.weight(1f))
                    }
                }
                Text(statuses["radar"] ?: "正在读取雷达历史帧…", color = globeMuted, style = MaterialTheme.typography.bodySmall)
                Text("底图 © Esri · 卫星图 © NASA GIBS · 雷达 © RainViewer", color = globeMuted,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GlobeWebView(bridge: GlobeBridge, onCreated: (WebView) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val loader = remember { WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build() }
    DisposableEffect(bridge) { onDispose { bridge.close() } }
    AndroidView(modifier = modifier, factory = {
        GlobeRenderView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true)
            setBackgroundColor(android.graphics.Color.rgb(5, 8, 16))
            addJavascriptInterface(bridge, "AndroidGlobe")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.toString() == GLOBE_URL) return false
                    if (request.hasGesture() && globeAttributionLink(request.url.toString())) runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                    }
                    return true
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) bridge.onError("地球页面加载失败，请重新加载")
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    (view.parent as? ViewGroup)?.removeView(view)
                    (view as GlobeRenderView).releaseRenderer()
                    bridge.onError("地球图形进程已中断，请重新加载"); return true
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    if (request.isForMainFrame) bridge.onError("地球页面加载失败（HTTP " + errorResponse.statusCode + "）")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    android.util.Log.i("GlobeDiag", "console " + message.messageLevel() + ": " + message.message())
                    if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) bridge.onStage("脚本错误：" + message.message().take(110))
                    return true
                }
            }
            onCreated(this); loadUrl(GLOBE_URL)
        }
    }, onRelease = { view ->
        bridge.close(); (view as GlobeRenderView).releaseRenderer()
    })
}
