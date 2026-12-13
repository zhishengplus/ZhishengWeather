package com.zhisheng.weather.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.Spring
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.rotate
import com.zhisheng.weather.R
import com.zhisheng.weather.ui.components.PhosphorIcon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.zhisheng.weather.data.AccentTone
import com.zhisheng.weather.data.AppLanguage
import com.zhisheng.weather.data.AppIconManager
import com.zhisheng.weather.data.AppIconStyle
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.WallpaperTextPosition
import com.zhisheng.weather.data.WallpaperComposition
import com.zhisheng.weather.data.CaiyunApi
import com.zhisheng.weather.data.HomeModule
import com.zhisheng.weather.data.HomeBriefingStyle
import com.zhisheng.weather.data.HomeSurfaceStyle
import com.zhisheng.weather.data.LocationSource
import com.zhisheng.weather.data.LifeIndexMetric
import com.zhisheng.weather.data.LandscapeStandbyStyle
import com.zhisheng.weather.data.InterfaceStyle
import com.zhisheng.weather.data.QWeatherApi
import com.zhisheng.weather.data.SecretStore
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.widget.WidgetConfigActivity
import com.zhisheng.weather.widget.WidgetStyle
import com.zhisheng.weather.data.ReleaseFeatures
import com.zhisheng.weather.data.SourcePref
import com.zhisheng.weather.data.TelemetryMetric
import com.zhisheng.weather.data.ThemeMode
import com.zhisheng.weather.i18n.AppLanguageState
import com.zhisheng.weather.i18n.uiText
import com.zhisheng.weather.ui.theme.ZhishengBg
import com.zhisheng.weather.ui.theme.ZhishengCard
import com.zhisheng.weather.ui.theme.ZhishengCardBorder
import com.zhisheng.weather.ui.theme.ZhishengCyan
import com.zhisheng.weather.ui.theme.ZhishengMint
import com.zhisheng.weather.ui.theme.ZhishengOrange
import com.zhisheng.weather.ui.theme.ZhishengRed
import com.zhisheng.weather.ui.theme.ZhishengSurface
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.ZhishengTextTertiary
import com.zhisheng.weather.ui.theme.zhishengPanel
import com.zhisheng.weather.ui.theme.zhishengScreen
import com.zhisheng.weather.ui.theme.zhishengCompactPanel
import com.zhisheng.weather.ui.theme.zhishengOverlayColor
import com.zhisheng.weather.ui.theme.LocalZhishengChrome
import com.zhisheng.weather.ui.theme.LocalHomeSurfaceStyle
import com.zhisheng.weather.ui.theme.glassScrollHeader
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.components.HomeBackdrop
import com.zhisheng.weather.ui.components.LocalHomeBackdrop
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════

// 设置（v0.1.0）
// 数据与位置 → 首页内容 → 外观与设备 → 关于枳生
// ═══════════════════════════════════════════════════════════

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLocate: () -> Unit,
    locating: Boolean,
    locateMessage: String?,
    onClearLocateMessage: () -> Unit,
    activeSource: String?,
    activeSupplementSources: List<String>,
    activeCityName: String?,
    sourceLoading: Boolean,
    onAtmosphereLab: () -> Unit,
    onShowWhatsNew: () -> Unit,
    initialSection: Int = 0,
    activeWeather: com.zhisheng.weather.model.WeatherData? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var statsExpanded by rememberSaveable { mutableStateOf(false) }
    var unitsExpanded by rememberSaveable { mutableStateOf(false) }
    var effectsExpanded by rememberSaveable { mutableStateOf(false) }
    var wallpaperExpanded by rememberSaveable { mutableStateOf(false) }
    var automationExpanded by rememberSaveable { mutableStateOf(false) }
    var showLivingSkyPreview by rememberSaveable { mutableStateOf(false) }

    val tempUnit by SettingsRepository.tempUnit.collectAsState(initial = "c")
    val windUnit by SettingsRepository.windUnit.collectAsState(initial = "kmh")
    val pressureUnit by SettingsRepository.pressureUnit.collectAsState(initial = "hpa")
    val showTyphoon by SettingsRepository.showTyphoon.collectAsState(initial = true)
    val source by SettingsRepository.sourcePref.collectAsState(initial = SourcePref.AUTO)
    val developerMode by SettingsRepository.developerMode.collectAsState(initial = false)
    val ambience by SettingsRepository.ambience.collectAsState(initial = AmbienceLevel.INTENSE)
    val wallpaperAmbience by SettingsRepository.wallpaperAmbience.collectAsState(initial = AmbienceLevel.VIVID)
    val wallpaperShowTemperature by SettingsRepository.wallpaperShowTemperature.collectAsState(initial = true)
    val wallpaperTextPosition by SettingsRepository.wallpaperTextPosition.collectAsState(initial = WallpaperTextPosition.STANDARD)
    val wallpaperComposition by SettingsRepository.wallpaperComposition.collectAsState(initial = WallpaperComposition.LAKE)
    val wallpaperMetrics by SettingsRepository.wallpaperMetrics.collectAsState(initial = emptySet())
    val livingSky by SettingsRepository.livingSky.collectAsState(initial = true)
    val scanlines by SettingsRepository.scanlines.collectAsState(initial = true)
    // 三个开关的 DataStore 缺省均为 true；initial 与缺省一致，否则进页首帧闪“关”再跳变。
    val softGlow by SettingsRepository.softGlow.collectAsState(initial = true)
    val softGlowLevel by SettingsRepository.softGlowLevel.collectAsState(initial = com.zhisheng.weather.data.SoftGlowLevel.FLOWING)
    var showServicePrivacy by remember { mutableStateOf(false) }
    if (showServicePrivacy) ServicePrivacyDialog { showServicePrivacy = false }
    val locationEnabled by SettingsRepository.locationEnabled.collectAsState(initial = false)
    val preciseLocationEnabled by SettingsRepository.preciseLocationEnabled.collectAsState(initial = false)
    val preciseLocationPermissionAsked by SettingsRepository.preciseLocationPermissionAsked.collectAsState(initial = false)
    val showAqi by SettingsRepository.showAqi.collectAsState(initial = true)
    val showIndices by SettingsRepository.showIndices.collectAsState(initial = true)
    val showCalendar by SettingsRepository.showCalendar.collectAsState(initial = true)
    val homeAlerts by SettingsRepository.homeAlerts.collectAsState(initial = com.zhisheng.weather.model.HomeAlertVisibility())
    val showOutfit by SettingsRepository.showOutfit.collectAsState(initial = true)
    val showYesterday by SettingsRepository.showYesterday.collectAsState(initial = true)
    val showPrecip by SettingsRepository.showPrecip.collectAsState(initial = true)
    val skyBirdEnabled by SettingsRepository.skyBirdEnabled.collectAsState(initial = true)
    val showTelemetry by SettingsRepository.showTelemetry.collectAsState(initial = true)
    val showSpacetime by SettingsRepository.showSpacetime.collectAsState(initial = true)
    val showSkyPhotography by SettingsRepository.showSkyPhotography.collectAsState(initial = true)
    val showCoastWeather by SettingsRepository.showCoastWeather.collectAsState(initial = true)
    val keepScreenOn by SettingsRepository.keepScreenOn.collectAsState(initial = false)
    val standbyBurnInProtection by SettingsRepository.standbyBurnInProtection.collectAsState(initial = true)
    val landscapeStandby by SettingsRepository.landscapeStandby.collectAsState(initial = true)
    val landscapeStandbyStyle by SettingsRepository.landscapeStandbyStyle.collectAsState(
        initial = LandscapeStandbyStyle.WEATHER_CORE,
    )
    val telemetryMetrics by SettingsRepository.telemetryMetrics.collectAsState(initial = TelemetryMetric.defaultSelection)
    val lifeIndexMetrics by SettingsRepository.lifeIndexMetrics.collectAsState(initial = LifeIndexMetric.defaultSelection)
    val themeMode by SettingsRepository.themeMode.collectAsState(initial = ThemeMode.LIGHT)
    val appTextPercent by SettingsRepository.appTextPercent.collectAsState(initial = 100)
    val interfaceStyle by SettingsRepository.interfaceStyle.collectAsState(initial = InterfaceStyle.PHOSPHOR_VISTA)
    val accentTone by SettingsRepository.accentTone.collectAsState(initial = AccentTone.STANDARD)
    val appIconStyle by SettingsRepository.appIconStyle.collectAsState(initial = AppIconStyle.DEFAULT)
    val homeBriefingStyle by SettingsRepository.homeBriefingStyle.collectAsState(
        initial = HomeBriefingStyle.TIPS,
    )
    val homeSurfaceStyle by SettingsRepository.homeSurfaceStyle.collectAsState(initial = HomeSurfaceStyle.FRAGRANCE_GLASS)
    val appLanguage by SettingsRepository.appLanguage.collectAsState(initial = AppLanguage.CHINESE)
    val moduleOrder by SettingsRepository.moduleOrder.collectAsState(initial = HomeModule.defaultOrder)
    val qwRt by SecretStore.qwRuntimeFlow.collectAsState(initial = SecretStore.qwRuntime)
    val caiyunRt by SecretStore.caiyunRuntimeFlow.collectAsState(initial = SecretStore.caiyunRuntime)
    val amapRt by SecretStore.amapRuntimeFlow.collectAsState(initial = SecretStore.amapRuntime)
    val baiduRt by SecretStore.baiduRuntimeFlow.collectAsState(initial = SecretStore.baiduRuntime)
    val seniverseRt by SecretStore.seniverseRuntimeFlow.collectAsState(initial = SecretStore.seniverseRuntime)
    val mojiRt by SecretStore.mojiRuntimeFlow.collectAsState(initial = SecretStore.mojiRuntime)

    var permDenied by remember { mutableStateOf(false) }
    var gpsPermissionDenied by remember { mutableStateOf(false) }
    // 0.0.9-debug 修复：原为普通 remember，Activity 配置变更重建时向导弹窗
    // 静默消失，而保留的 ProviderSetupViewModel 仍停在中间步骤——重开后旧步骤
    // 残留、验证态悬空。saveable 让弹窗随重建恢复，配合向导内的 DisposableEffect
    // 取消验证与 FocusRequester 步进守卫，重建路径闭环。
    var wizard by rememberSaveable { mutableStateOf<ProviderWizardKind?>(null) }
    var developerToolsExpanded by rememberSaveable { mutableStateOf(false) }
    var showSourceManager by rememberSaveable { mutableStateOf(false) }
    var sourceManagerModules by rememberSaveable { mutableStateOf(false) }
    var showSourceComparison by remember { mutableStateOf(false) }
    val comparisonCity by com.zhisheng.weather.data.CityRepository.selectedCity.collectAsState(initial = null)
    var moduleOrderExpanded by rememberSaveable { mutableStateOf(false) }
    var telemetryItemsExpanded by rememberSaveable { mutableStateOf(false) }
    var lifeIndexItemsExpanded by rememberSaveable { mutableStateOf(false) }
    val dataScrollState = rememberScrollState()
    val homeScrollState = rememberScrollState()
    val appearanceScrollState = rememberScrollState()
    val aboutScrollState = rememberScrollState()
    val configuration = LocalConfiguration.current
    val landscapeLayout = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val chrome = LocalZhishengChrome.current
    var landscapeSection by rememberSaveable { mutableIntStateOf(initialSection.coerceIn(0, 3)) }
    // 两主题都使用四页分栏：经典终端此前是单页长滚动，与新版设置岛相比
    // 找不到内容、也拿不到底部切换；现在统一分页，外观按主题各自适配。
    val scrollState = when (landscapeSection) {
        0 -> dataScrollState
        1 -> homeScrollState
        2 -> appearanceScrollState
        else -> aboutScrollState
    }

    // 权限申请器：只在用户点「定位当前城市」时触发，App 启动/刷新绝不调用
    val gpsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        gpsPermissionDenied = !LocationSource.hasPrecisePermission(context)
        if (!gpsPermissionDenied) { onClearLocateMessage(); onLocate() }
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        scope.launch {
            if (preciseLocationEnabled) SettingsRepository.setPreciseLocationPermissionAsked()
            if (LocationSource.hasPermission(context)) {
                permDenied = false
                onLocate()
            } else {
                permDenied = true
            }
        }
    }

    val isFloatingGlass = isPhosphorVista && !landscapeLayout
    val glassHeader = isFloatingGlass && LocalHomeSurfaceStyle.current == HomeSurfaceStyle.FRAGRANCE_GLASS
    val glassBlendDistance = with(LocalDensity.current) { 48.dp.toPx() }
    val sampleSettingsBackground = isPhosphorVista && LocalHomeSurfaceStyle.current == HomeSurfaceStyle.FRAGRANCE_GLASS
    val floatingContentInset = maxOf(112.dp,
        82.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    // Discard retained sampled pixels when the theme changes.
    val glassTheme = com.zhisheng.weather.ui.theme.LocalZhishengPalette.current.isLight
    val glassSource = androidx.compose.runtime.key(glassTheme) { rememberGraphicsLayer() }
    val settingsBackground = androidx.compose.runtime.key(glassTheme) { rememberGraphicsLayer() }
    var glassOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { glassOrigin = it.positionInRoot() }) {
    if (sampleSettingsBackground) Box(Modifier.fillMaxSize()
        .drawWithContent {
            settingsBackground.record { this@drawWithContent.drawContent() }
            drawLayer(settingsBackground)
        }.zhishengScreen())
    CompositionLocalProvider(LocalHomeBackdrop provides if (sampleSettingsBackground)
        HomeBackdrop(settingsBackground, glassOrigin, androidx.compose.ui.platform.LocalView.current) else null) {
    Column(
        modifier = Modifier.fillMaxSize().drawWithContent {
                if (isFloatingGlass) {
                    glassSource.record { this@drawWithContent.drawContent() }
                    drawLayer(glassSource)
                } else drawContent()
            }.zhishengScreen()
            .statusBarsPadding()
            .then(if (!landscapeLayout) Modifier else Modifier.navigationBarsPadding()),
    ) {
        if (!landscapeLayout && !glassHeader) SettingsTopBar(onBack)

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.Center,
        ) {
            if (landscapeLayout) {
                Column(
                    modifier = Modifier.fillMaxHeight().width(190.dp)
                        .background(ZhishengSurface.copy(alpha = 0.72f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(if (isPhosphorVista) 48.dp else 40.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = uiText("返回"),
                                tint = ZhishengText,
                            )
                        }
                        Text(
                            "设置",
                            style = MaterialTheme.typography.titleSmall,
                            color = ZhishengOrange,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    LandscapeSettingsRail(
                        selected = landscapeSection,
                        onSelected = { landscapeSection = it },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
                Box(Modifier.fillMaxHeight().width(1.dp).background(ZhishengCardBorder))
            }
            Column(
                modifier = (when {
                    landscapeLayout -> Modifier.weight(1f)
                    isPhosphorVista -> Modifier.widthIn(max = chrome.contentMaxWidth).fillMaxWidth()
                    else -> Modifier.fillMaxWidth()
                })
                    .fillMaxHeight()
                    .verticalScroll(scrollState)
                    .padding(horizontal = if (landscapeLayout) 24.dp else chrome.pagePadding)
                    .padding(bottom = if (isFloatingGlass) floatingContentInset else 24.dp),
            ) {
            if (glassHeader) Spacer(Modifier.height(64.dp))
            if (landscapeSection == 0) {
            SectionTitle(
                1,
                "数据与位置",
                "DATA / LOCATION",
                if (isPhosphorVista) "天气来源、定位方式与数据接入。" else sourceHint(source, activeSource, activeSupplementSources, activeCityName, sourceLoading),
            )
            CardBox {
                InfoRow("天气来源", if (source == SourcePref.AUTO) "自动选择" else source.cn,
                    onClick = { sourceManagerModules = false; showSourceManager = true })
                Text("${if (sourceLoading) "天气更新中" else sourceName(activeSource)?.let { "本次实况 · $it" } ?: "等待天气数据"} · 可按模块设置",
                    fontSize = 12.sp, lineHeight = 18.sp, color = ZhishengTextSecondary,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
            }

            InlineGroupLabel("位置服务")
            CardBox {
                ToggleRow(
                    "自动跟随所在城市",
                    "查看定位城市时自动更新位置，手动选择的城市仍由你切换",
                    locationEnabled,
                ) {
                    scope.launch {
                        SettingsRepository.setLocationEnabled(!locationEnabled)
                        if (locationEnabled) onClearLocateMessage()
                    }
                }
                if (locationEnabled) {
                    SettingsDivider()
                    ToggleRow(
                        "街道级精确定位",
                        if (preciseLocationEnabled) {
                            "精度足够时显示街道，以及地图识别到的小区或园区"
                        } else {
                            "当前显示城市或区县。开启后可识别街道、小区或园区。"
                        },
                        preciseLocationEnabled,
                    ) {
                        onClearLocateMessage()
                        permDenied = false
                        scope.launch { SettingsRepository.setPreciseLocationEnabled(!preciseLocationEnabled) }
                    }
                    SettingsDivider()
                    ActionRow(
                        label = if (locating) "定位中 ..." else "⌖ 立即重新定位",
                        enabled = !locating,
                        color = ZhishengMint,
                    ) {
                        onClearLocateMessage()
                        val permissionReady = if (preciseLocationEnabled) {
                            LocationSource.hasPrecisePermission(context) ||
                                (LocationSource.hasPermission(context) && preciseLocationPermissionAsked)
                        } else {
                            LocationSource.hasPermission(context)
                        }
                        if (permissionReady) onLocate()
                        else permLauncher.launch(LocationSource.requestedPermissions(preciseLocationEnabled))
                    }
                    locateMessage?.let { msg ->
                        SettingsDivider()
                        Text(
                            "> $msg",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (msg.startsWith("已")) {
                                ZhishengMint
                            } else {
                                ZhishengOrange
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                        if (!locating && !msg.startsWith("已") && !LocationSource.hasPrecisePermission(context)) {
                            ActionRow(label = if (gpsPermissionDenied) "打开精确位置权限设置" else "允许 GPS 定位后重试", enabled = true, color = ZhishengMint) {
                                if (gpsPermissionDenied) context.startActivity(android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", context.packageName, null)))
                                else gpsPermissionLauncher.launch(LocationSource.requestedPermissions(precise = true))
                            }
                        }
                    }
                    if (permDenied) {
                        SettingsDivider()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                "> 已拒绝位置权限，定位不可用（手动搜索城市不受影响）",
                                style = MaterialTheme.typography.labelMedium,
                                color = ZhishengOrange,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "[ 去系统设置授权 ]",
                                style = MaterialTheme.typography.labelMedium,
                                color = ZhishengCyan,
                                modifier = Modifier
                                    .clickable(role = Role.Button) { openAppSettings(context) }
                                    .padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            val windUnits = listOf("km/h" to "kmh", "m/s" to "ms", "级" to "bft")
            val pressureUnits = listOf("hPa" to "hpa", "mmHg" to "mmhg", "inHg" to "inhg")
            val unitSummary = listOfNotNull(Fmt.unitSuffix(tempUnit), windUnits.find { it.second == windUnit }?.first,
                pressureUnits.find { it.second == pressureUnit }?.first).joinToString("  ·  ")
            Spacer(Modifier.height(16.dp))
            CardBox {
                SettingsDisclosure("单位", unitSummary, R.drawable.ph_thermometer,
                    unitsExpanded, { unitsExpanded = !unitsExpanded }) {
                    SegmentRow(
                        "温度", listOf("摄氏 °C" to "c", "华氏 °F" to "f"), tempUnit,
                        compact = true,
                    ) { scope.launch { SettingsRepository.setTempUnit(it) } }
                    SettingsDivider()
                    SegmentRow(
                        "风速", windUnits, windUnit,
                        compact = true,
                    ) { scope.launch { SettingsRepository.setWindUnit(it) } }
                    SettingsDivider()
                    SegmentRow(
                        "气压", pressureUnits, pressureUnit,
                        compact = true,
                    ) { scope.launch { SettingsRepository.setPressureUnit(it) } }
                }
                SettingsDivider()
                SettingsDisclosure("API 请求统计", "查看本机的彩云、和风请求次数", R.drawable.ph_gauge,
                    statsExpanded, { statsExpanded = !statsExpanded }) {
                    val apiCounts by com.zhisheng.weather.data.ApiRequestStatistics.counts.collectAsState()
                    var apiStatsNow by remember { mutableStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            apiStatsNow = System.currentTimeMillis()
                            kotlinx.coroutines.delay(60_000L)
                        }
                    }
                    InfoRow("彩云 · 本机累计", "${apiCounts.caiyunTotal} 次")
                    SettingsDivider()
                    InfoRow("彩云请求明细", "天气 ${apiCounts.caiyunWeather} 次 · 雷达接口 ${apiCounts.caiyunRadar} 次")
                    SettingsDivider()
                    val month = com.zhisheng.weather.data.ApiRequestCounts.monthAt(apiStatsNow)
                    InfoRow("和风 · $month", "${apiCounts.qweatherMonths[month] ?: 0L} 次 · 北京时间自然月")
                    SettingsDivider()
                    val since = if (apiCounts.startedAt > 0L) {
                        com.zhisheng.weather.data.ApiRequestCounts.dateAt(apiCounts.startedAt)
                    } else "本次启用"
                    Text("自 $since 起统计本机直连请求，包含验证、失败和重试。缓存命中、雷达图片和共享服务不计入。更换凭据会保留计数，清除应用数据后重新统计。额度与账单以服务商为准。",
                        style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                    if (apiCounts.incomplete) {
                        SettingsDivider()
                        InfoRow("记录可能不完整", "本机统计曾无法读取或保存，仅供参考。")
                    }
                }
            }
            InlineGroupLabel("数据接入", "自有服务凭据保存在本机")
            CardBox {
                // 高级选项只在启用时展开，常用设置保持在前。
                ToggleRow(
                    "开发者模式",
                    if (developerMode) "已开启 · 管理个人天气与地理服务" else "配置自有天气与地理服务凭据",
                    developerMode,
                ) {
                    if (developerMode) developerToolsExpanded = false
                    scope.launch { SettingsRepository.setDeveloperMode(!developerMode) }
                }
                if (developerMode) {
                SettingsDivider()
                ActionRow(
                    label = if (developerToolsExpanded) {
                        "> 收起接入管理"
                    } else {
                        "> 管理自有服务接入"
                    },
                    enabled = developerMode,
                    color = ZhishengCyan,
                ) { developerToolsExpanded = !developerToolsExpanded }
                if (developerToolsExpanded) {
                    SettingsDivider()
                    InlineGroupLabel("接入管理", "凭据只保存在本机")
                    SettingsDivider()
                    ActionRow(
                        label = if (caiyunRt.ready) "> 彩云天气 · 已配置 · 重新配置" else "> 彩云天气 · 接入",
                        enabled = true,
                        color = ZhishengCyan,
                    ) { wizard = ProviderWizardKind.CAIYUN }
                    SettingsDivider()
                    ActionRow(
                        label = "> 清除本机彩云 Token",
                        enabled = caiyunRt.ready,
                        color = ZhishengOrange,
                    ) { scope.launch { SecretStore.clearCaiyun() } }
                    SettingsDivider()
                    ActionRow(
                        label = if (qwRt.ready) "> 和风天气 · 已配置 · 重新配置" else "> 和风天气 · 接入",
                        enabled = true,
                        color = ZhishengCyan,
                    ) { wizard = ProviderWizardKind.QWEATHER }
                    SettingsDivider()
                    ActionRow(
                        label = "> 清除本机和风凭据",
                        enabled = qwRt.ready,
                        color = ZhishengOrange,
                    ) { scope.launch { SecretStore.clearQw() } }
                    SettingsDivider()
                    ActionRow(
                        label = if (amapRt.ready) "> 高德服务 · 已配置 · 重新配置" else "> 高德服务 · 接入",
                        enabled = true,
                        color = ZhishengCyan,
                    ) { wizard = ProviderWizardKind.AMAP }
                    SettingsDivider()
                    ActionRow(
                        label = "> 清除本机高德 Key",
                        enabled = amapRt.ready,
                        color = ZhishengOrange,
                    ) { scope.launch { SecretStore.clearAmap() } }
                    SettingsDivider()
                    ActionRow(
                        label = if (baiduRt.ready) "> 百度服务 · 已配置 · 重新配置" else "> 百度服务 · 接入",
                        enabled = true,
                        color = ZhishengCyan,
                    ) { wizard = ProviderWizardKind.BAIDU }
                    SettingsDivider()
                    ActionRow(
                        label = "> 清除本机百度 AK",
                        enabled = baiduRt.ready,
                        color = ZhishengOrange,
                    ) { scope.launch { SecretStore.clearBaidu() } }
                    SettingsDivider()
                    ActionRow(if (seniverseRt.ready) "> 心知天气 · 已配置 · 重新配置" else "> 心知天气 · 个人免费版接入", true, ZhishengCyan) { wizard = ProviderWizardKind.SENIVERSE }
                    SettingsDivider()
                    ActionRow("> 清除本机心知 Key", seniverseRt.ready, ZhishengOrange) { scope.launch { SecretStore.clearSeniverse() } }
                    SettingsDivider()
                    ActionRow(if (mojiRt.ready) "> 墨迹天气 · 已配置 · 重新配置" else "> 墨迹天气 · 个人订阅接入", true, ZhishengCyan) { wizard = ProviderWizardKind.MOJI }
                    SettingsDivider()
                    ActionRow("> 清除本机墨迹凭据", mojiRt.ready, ZhishengOrange) { scope.launch { SecretStore.clearMoji() } }


                }
                }
            }

            }
            if (landscapeSection == 1) {
            SectionTitle(2, "首页内容", "HOME CONTENT", "选择首页卡片，调整显示顺序。")
            CardBox {
                ActionRow(
                    label = if (moduleOrderExpanded) "> 收起模块排序" else "> 调整主页模块顺序",
                    enabled = true,
                    color = ZhishengCyan,
                ) { moduleOrderExpanded = !moduleOrderExpanded }
                if (moduleOrderExpanded) {
                    SettingsDivider()
                    ActionRow(
                        label = "> 恢复默认顺序",
                        enabled = moduleOrder != HomeModule.defaultOrder,
                        color = ZhishengOrange,
                    ) {
                        scope.launch { SettingsRepository.setModuleOrder(HomeModule.defaultOrder) }
                    }
                    SettingsDivider()
                    ModuleOrderEditor(moduleOrder) { from, to ->
                        val next = moduleOrder.toMutableList().apply {
                            add(to, removeAt(from))
                        }
                        scope.launch { SettingsRepository.setModuleOrder(next) }
                    }
                }
            }

            InlineGroupLabel("气象视界")
            CardBox {
                ToggleRow(if (ReleaseFeatures.starPhotography) "气象视界 · 天空" else "霞光时刻", if (ReleaseFeatures.starPhotography) "查看霞光和星空拍摄时段" else "在首页显示朝晚霞预报。独立入口在首页左上角菜单。", showSkyPhotography) {
                    scope.launch { SettingsRepository.setShowSkyPhotography(!showSkyPhotography) }
                }
                SettingsDivider()
                if (ReleaseFeatures.coastalWeather) {
                    ToggleRow("气象视界 · 海岸", "潮位、海浪与海温预览；开启后把地点坐标发送给 Open-Meteo", showCoastWeather) {
                    scope.launch { SettingsRepository.setShowCoastWeather(!showCoastWeather) }
                }
                SettingsDivider()
                }
                ToggleRow(if (ReleaseFeatures.radar) "气象视界 · 回看与雷达" else "天气回看", if (ReleaseFeatures.radar) "查看过去天气和降雨变化" else "查看历史天气与往年同期", showSpacetime) {
                    scope.launch { SettingsRepository.setShowSpacetime(!showSpacetime) }
                }
            }
            InlineGroupLabel("天气与预报")
            CardBox {
                ToggleRow("短时降水", "未来两小时开始、停止与强度趋势", showPrecip) {
                    scope.launch { SettingsRepository.setShowPrecip(!showPrecip) }
                }
                if (showPrecip) {
                    SettingsDivider()
                    ToggleRow("云间小鸟", "无降水时显示游戏入口；关闭后直接查看降水详情", skyBirdEnabled) {
                        scope.launch { SettingsRepository.setSkyBirdEnabled(!skyBirdEnabled) }
                    }
                }
                SettingsDivider()
                ToggleRow("遥测数据", "湿度/风/气压/能见度等", showTelemetry) {
                    scope.launch { SettingsRepository.setShowTelemetry(!showTelemetry) }
                }
                SettingsDivider()
                ToggleRow("空气质量", "AQI 与六项污染物", showAqi) {
                    scope.launch { SettingsRepository.setShowAqi(!showAqi) }
                }
                SettingsDivider()
                ToggleRow("昨日复盘", "昨日高低温与温差", showYesterday) {
                    scope.launch { SettingsRepository.setShowYesterday(!showYesterday) }
                }
                if (ReleaseFeatures.typhoon) {
                    SettingsDivider()
                    ToggleRow("台风路径", "实况路径、强度变化与中央气象台预报", showTyphoon) {
                        scope.launch { SettingsRepository.setShowTyphoon(!showTyphoon) }
                    }
                }
            }
            InlineGroupLabel("日历与生活")
            CardBox {
                ToggleRow("万年历", "在首页查看农历、节气和当日天气", showCalendar) {
                    scope.launch { SettingsRepository.setShowCalendar(!showCalendar) }
                }
                SettingsDivider()
                ToggleRow("穿搭", "按天气搭配衣物，直观看出门怎么穿", showOutfit) {
                    scope.launch { SettingsRepository.setShowOutfit(!showOutfit) }
                }
                SettingsDivider()
                ToggleRow("生活指数", "当天指数与未来三天建议，项目随数据源而定", showIndices) {
                    scope.launch { SettingsRepository.setShowIndices(!showIndices) }
                }
            }

            InlineGroupLabel("播报与预警")
            CardBox {
                SegmentRow(
                    "播报样式",
                    listOf("天气娘" to "weather_girl", (if (isPhosphorVista) "文字提示" else "简洁 Tips") to "tips", "关闭" to "off"),
                    homeBriefingStyle.key,
                    hint = "天气娘与文字提示内容一致；关闭后主界面会完整收起播报区域",
                ) { value ->
                    scope.launch {
                        SettingsRepository.setHomeBriefingStyle(HomeBriefingStyle.from(value))
                    }
                }
                SettingsDivider()
                ToggleRow("允许隐藏已读预警", "展开后可逐条隐藏。新预警或有更新会再次显示；关闭开关可恢复已隐藏的预警。", homeAlerts.allowHiding) {
                    scope.launch { SettingsRepository.setAllowHideHomeAlerts(!homeAlerts.allowHiding) }
                }
            }

            if (developerMode) {
                InlineGroupLabel("遥测项目", "开发者模式 · 自由选择显示内容")
                CardBox {
                    ActionRow(
                        label = if (telemetryItemsExpanded) {
                            "> 收起遥测项目 · ${telemetryMetrics.size}/${TelemetryMetric.entries.size}"
                        } else {
                            "> 选择遥测项目 · ${telemetryMetrics.size}/${TelemetryMetric.entries.size}"
                        },
                        enabled = showTelemetry,
                        color = ZhishengCyan,
                    ) { telemetryItemsExpanded = !telemetryItemsExpanded }
                    if (telemetryItemsExpanded && showTelemetry) {
                        SettingsDivider()
                        Row(Modifier.fillMaxWidth()) {
                            ActionRow(
                                label = "> 全选",
                                enabled = telemetryMetrics.size != TelemetryMetric.entries.size,
                                color = ZhishengMint,
                                modifier = Modifier.weight(1f),
                            ) { scope.launch { SettingsRepository.setTelemetryMetrics(TelemetryMetric.defaultSelection) } }
                            ActionRow(
                                label = "> 清空",
                                enabled = telemetryMetrics.isNotEmpty(),
                                color = ZhishengOrange,
                                modifier = Modifier.weight(1f),
                            ) { scope.launch { SettingsRepository.setTelemetryMetrics(emptySet()) } }
                        }
                        TelemetryMetric.entries.forEach { metric ->
                            SettingsDivider()
                            ToggleRow(metric.cn, if (isPhosphorVista) "" else metric.en, metric in telemetryMetrics) {
                                val next = telemetryMetrics.toMutableSet().apply {
                                    if (!add(metric)) remove(metric)
                                }
                                scope.launch { SettingsRepository.setTelemetryMetrics(next) }
                            }
                        }
                    }
                }

                InlineGroupLabel("生活指数项目", "开发者模式 · 自由选择显示内容")
                CardBox {
                    ActionRow(
                        label = if (lifeIndexItemsExpanded) {
                            "> 收起生活指数项目 · ${lifeIndexMetrics.size}/${LifeIndexMetric.entries.size}"
                        } else {
                            "> 选择生活指数项目 · ${lifeIndexMetrics.size}/${LifeIndexMetric.entries.size}"
                        },
                        enabled = showIndices,
                        color = ZhishengCyan,
                    ) { lifeIndexItemsExpanded = !lifeIndexItemsExpanded }
                    if (lifeIndexItemsExpanded && showIndices) {
                        SettingsDivider()
                        Row(Modifier.fillMaxWidth()) {
                            ActionRow(
                                label = "> 全选",
                                enabled = lifeIndexMetrics.size != LifeIndexMetric.entries.size,
                                color = ZhishengMint,
                                modifier = Modifier.weight(1f),
                            ) { scope.launch { SettingsRepository.setLifeIndexMetrics(LifeIndexMetric.defaultSelection) } }
                            ActionRow(
                                label = "> 清空",
                                enabled = lifeIndexMetrics.isNotEmpty(),
                                color = ZhishengOrange,
                                modifier = Modifier.weight(1f),
                            ) { scope.launch { SettingsRepository.setLifeIndexMetrics(emptySet()) } }
                        }
                        LifeIndexMetric.entries.forEach { metric ->
                            SettingsDivider()
                            ToggleRow(metric.cn, if (isPhosphorVista) "" else metric.en, metric in lifeIndexMetrics) {
                                val next = lifeIndexMetrics.toMutableSet().apply {
                                    if (!add(metric)) remove(metric)
                                }
                                scope.launch { SettingsRepository.setLifeIndexMetrics(next) }
                            }
                        }
                    }
                }
            }

            }
            if (landscapeSection == 2) {
            SectionTitle(3, "外观与设备", "DISPLAY / DEVICE", "主题、桌面组件、壁纸与通知。")
            InlineGroupLabel("界面与语言")
            CardBox {
                if (ReleaseFeatures.classicTheme) {
                    SegmentRow(
                        "界面主题",
                        listOf("澄空终端" to "phosphor_vista", "经典终端" to "classic_terminal"),
                        interfaceStyle.key,
                        hint = if (interfaceStyle == InterfaceStyle.PHOSPHOR_VISTA) {
                            "柔和天光与卡片布局"
                        } else {
                            "高对比配色与终端排版"
                        },
                    ) { value -> scope.launch { SettingsRepository.setInterfaceStyle(InterfaceStyle.from(value)) } }
                    SettingsDivider()
                }
                SegmentRow(
                    "主题模式",
                    listOf("深色" to "dark", "浅色" to "light", "跟随系统" to "system"),
                    themeMode.key,
                ) { v -> scope.launch { SettingsRepository.setThemeMode(ThemeMode.from(v)) } }
                SettingsDivider()
                AppFontSizeSetting(appTextPercent) { value -> scope.launch { SettingsRepository.setAppTextPercent(value) } }
                SettingsDivider()
                SegmentRow(
                    "显示语言",
                    listOf("简体中文" to "zh", "日本語" to "ja"),
                    appLanguage.key,
                ) { value ->
                    scope.launch {
                        val selected = AppLanguage.from(value)
                        SettingsRepository.setAppLanguage(selected)
                        AppLanguageState.current = selected
                    }
                }
                if (isPhosphorVista) {
                    SettingsDivider()
                    SegmentRow(
                        "模块外观",
                        HomeSurfaceStyle.entries.map { it.cn to it.key },
                        homeSurfaceStyle.key,
                        hint = "切换首页与设置页的玻璃质感；天气文字和图标保持清晰",
                    ) { value -> scope.launch { SettingsRepository.setHomeSurfaceStyle(HomeSurfaceStyle.from(value)) } }
                }
            }
            InlineGroupLabel("小组件与通知栏")
            CardBox {
                ActionRow(
                    label = if (isPhosphorVista) "澄空小组件" else "> 澄空小组件",
                    enabled = true,
                    color = if (isPhosphorVista) ZhishengCyan else ZhishengMint,
                ) {
                    context.startActivity(Intent(context, WidgetConfigActivity::class.java).putExtra("widget_style", WidgetStyle.VISTA.key))
                }
                SettingsDivider()
                ActionRow(
                    label = if (isPhosphorVista) "经典小组件" else "> 经典小组件",
                    enabled = true,
                    color = if (isPhosphorVista) ZhishengCyan else ZhishengOrange,
                ) {
                    context.startActivity(Intent(context, WidgetConfigActivity::class.java).putExtra("widget_style", WidgetStyle.CLASSIC.key))
                }
                SettingsDivider()
                ActionRow(
                    label = if (isPhosphorVista) "通知栏天气" else "> 通知栏天气",
                    enabled = true,
                    color = if (isPhosphorVista) ZhishengCyan else ZhishengMint,
                ) {
                    context.startActivity(Intent(context, WidgetConfigActivity::class.java).putExtra("notification_settings", true))
                }
            }
            Spacer(Modifier.height(16.dp))
            CardBox {
                SettingsDisclosure("天气动态壁纸", uiText(wallpaperComposition.label), R.drawable.ph_sun,
                    wallpaperExpanded, { wallpaperExpanded = !wallpaperExpanded }) {
                    com.zhisheng.weather.wallpaper.WeatherWallpaperSettingsCard(
                        ambience = wallpaperAmbience,
                        composition = wallpaperComposition,
                        onComposition = { scope.launch { SettingsRepository.setWallpaperComposition(it) } },
                        showTemperature = wallpaperShowTemperature,
                        textPosition = wallpaperTextPosition,
                        onTextPosition = { scope.launch { SettingsRepository.setWallpaperTextPosition(it) } },
                        metrics = wallpaperMetrics,
                        onMetric = { key, enabled -> scope.launch { SettingsRepository.setWallpaperMetric(key, enabled) } },
                        onAmbience = { v -> scope.launch { SettingsRepository.setWallpaperAmbience(AmbienceLevel.from(v)) } },
                        onShowTemperature = { scope.launch { SettingsRepository.setWallpaperShowTemperature(!wallpaperShowTemperature) } },
                        onApply = { com.zhisheng.weather.wallpaper.WeatherWallpaperLauncher.open(context) },
                    )
                }
                SettingsDivider()
                SettingsDisclosure("刷新与天气提醒", "更新频率、定时提醒", R.drawable.ph_clock,
                    automationExpanded, { automationExpanded = !automationExpanded }) {
                    AutomationSettingsPanel(showHeader = false)
                }
                SettingsDivider()
                SettingsDisclosure("天光与动效", ambience.cn, R.drawable.ph_sparkle,
                    effectsExpanded, { effectsExpanded = !effectsExpanded }) {
                    SegmentRow(
                        "强调色亮度",
                        listOf("标准" to "standard", "柔和" to "soft"),
                        accentTone.key,
                        hint = "调整界面强调色的亮度",
                    ) { v -> scope.launch { SettingsRepository.setAccentTone(AccentTone.from(v)) } }
                    if (isPhosphorVista) {
                        SettingsDivider()
                        ToggleRow("柔雾辉光", "柔和色泽缓慢流动，贯穿所有页面", softGlow) {
                            scope.launch { SettingsRepository.setSoftGlow(!softGlow) }
                        }
                        if (softGlow) SegmentRow(
                            "辉光变化",
                            com.zhisheng.weather.data.SoftGlowLevel.entries.map { it.cn to it.key },
                            softGlowLevel.key,
                            hint = "柔和档轻缓流动；流光档色彩聚散和移动更明显",
                        ) { value -> scope.launch { SettingsRepository.setSoftGlowLevel(com.zhisheng.weather.data.SoftGlowLevel.from(value)) } }
                    }
                    if (ReleaseFeatures.weatherAtmosphere) {
                    SettingsDivider()
                    SegmentRow(
                        if (isPhosphorVista) "自然天光" else "天气氛围层",
                        listOf("关闭" to "off", "克制" to "subtle", "明显" to "vivid", "强烈" to "intense"),
                        ambience.key,
                        hint = if (isPhosphorVista) "天光、云雾与雨雪随天气变化，向下阅读时渐隐；省电模式下静止显示" else "强度调节雨雪密度和磷光亮度，雨雪的速度随天气变化",
                        singleRow = true,
                    ) { v -> scope.launch { SettingsRepository.setAmbience(AmbienceLevel.from(v)) } }
                    if (isPhosphorVista) {
                        SettingsDivider()
                        ToggleRow("随时间变化的天空",
                            if (ambience == AmbienceLevel.OFF) "打开自然天光后生效；关闭此开关恢复原来的天空"
                            else "主页与澄空小组件跟随城市日照变化；关闭恢复原来的天空", livingSky) {
                            scope.launch { SettingsRepository.setLivingSky(!livingSky) }
                        }
                        ActionRow(label = "预览一天的天空", enabled = true, color = ZhishengCyan) {
                            showLivingSkyPreview = true
                        }
                    }
                    if (developerMode) {
                        SettingsDivider()
                        ActionRow(label = "天气效果预览", enabled = true, color = ZhishengCyan) { onAtmosphereLab() }
                    }
                    if (!isPhosphorVista) {
                        SettingsDivider()
                        ToggleRow("CRT 扫描线", "整屏细横纹，终端质感", scanlines) {
                            scope.launch { SettingsRepository.setScanlines(!scanlines) }
                        }
                    }
                    }
                }
            }
            InlineGroupLabel("横屏待机")
            CardBox {
                ToggleRow("横屏待机界面", "横屏时显示天气时钟；屏幕旋转跟随系统设置", landscapeStandby) {
                    scope.launch { SettingsRepository.setLandscapeStandby(!landscapeStandby) }
                }
                if (landscapeStandby) {
                    SettingsDivider()
                    ToggleRow("防烧屏保护", "横屏内容每 15 秒轻移 1 个像素，减少固定位置长期显示；只能降低烧屏风险", standbyBurnInProtection) {
                        scope.launch { SettingsRepository.setStandbyBurnInProtection(!standbyBurnInProtection) }
                    }
                    if (ReleaseFeatures.classicTheme) {
                        SettingsDivider()
                        SegmentRow(
                            "横屏样式",
                            listOf("经典终端" to "classic", "气象中枢" to "weather_core"),
                            landscapeStandbyStyle.key,
                            hint = "气象中枢同时显示天气趋势和日照轨迹",
                        ) { value ->
                            scope.launch {
                                SettingsRepository.setLandscapeStandbyStyle(LandscapeStandbyStyle.from(value))
                            }
                        }
                    }
                }
            }
            InlineGroupLabel("图标与屏幕")
            CardBox {
                val iconOptions = AppIconStyle.entries.map { it.cn to it.key }
                val selectIcon: (String) -> Unit = { value ->
                    val selected = AppIconStyle.from(value)
                    scope.launch {
                        if (AppIconManager.apply(context, selected)) {
                            SettingsRepository.setAppIconStyle(selected)
                        }
                    }
                }
                val iconHint = "默认与天气娘图标均独立于主题"
                if (isPhosphorVista) {
                    SettingsChoiceRow("应用图标", iconOptions, appIconStyle.key, iconHint, selectIcon)
                } else {
                    SegmentRow("应用图标", iconOptions, appIconStyle.key, iconHint, onPick = selectIcon)
                }
                SettingsDivider()
                ToggleRow("常亮屏幕", "看天气时不自动息屏", keepScreenOn) {
                    scope.launch { SettingsRepository.setKeepScreenOn(!keepScreenOn) }
                }
            }

            }
            if (landscapeSection == 3) {
            SectionTitle(4, "关于枳生", "ABOUT", "历史版本与应用说明。")
            CardBox {
                InfoRow(
                    "版本",
                    "v${com.zhisheng.weather.BuildConfig.VERSION_NAME} · 更新说明",
                    onClick = onShowWhatsNew,
                )
                SettingsDivider()
                InfoRow("历史源码版", "不包含收藏徽章和在线活动，不接收官方安装包更新。")
            }
            InlineGroupLabel("帮助与诊断")
            CardBox { Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) { WeatherDiagnosticsButton() } }
            InlineGroupLabel("隐私与权限")
            CardBox {
                InfoRow("隐私说明", "了解信息使用与管理方式", onClick = { showServicePrivacy = true })
                SettingsDivider()
                InfoRow("权限", "网络；位置可选")
                SettingsDivider()
                InfoRow("位置与搜索", "使用系统定位和自行配置的服务。", onClick = { showServicePrivacy = true })
            }
            Spacer(Modifier.height(20.dp))
            Text(
                if (isPhosphorVista) "枳生天气" else "枳生天气 · 数据终端",
                style = MaterialTheme.typography.labelSmall,
                color = ZhishengTextTertiary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Text(
                "数据来源：和风 / 彩云 / 心知 / 墨迹（个人接入） / 小米（需配置） / 中央气象台 / 腾讯天气 / 中国天气网 / Open-Meteo / RainViewer / GeoNames（地名，CC BY 4.0） / 枳生天气源（多源融合）",
                style = MaterialTheme.typography.labelSmall,
                color = ZhishengTextTertiary.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 12.dp),
            )
            }
            }
        }
        if (!landscapeLayout && !isPhosphorVista) {
            ClassicSettingsBar(selected = landscapeSection, onSelected = { landscapeSection = it },
                modifier = Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
    if (glassHeader) {
        SettingsTopBar(onBack, Modifier.align(Alignment.TopCenter)
            .glassScrollHeader(glassSource, { glassOrigin },
                underlay = settingsBackground, underlayOrigin = glassOrigin,
                strength = { scrollState.value / glassBlendDistance })
            .statusBarsPadding())
    }
    if (isFloatingGlass) {
        VistaSettingsIsland(selected = landscapeSection, onSelected = { landscapeSection = it },
            backdrop = glassSource, backdropOrigin = glassOrigin,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, bottom = 12.dp))
    }
    }
    }

    if (showSourceManager) WeatherSourceManager(
        primary = source, weather = activeWeather, comparisonAvailable = comparisonCity != null,
        initialModules = sourceManagerModules,
        onDismiss = { showSourceManager = false },
        onPrimarySelected = { selected -> SettingsRepository.setSourcePref(selected) },
        onCompare = { if (comparisonCity != null) { sourceManagerModules = true; showSourceManager = false; showSourceComparison = true } },
        onManageProviders = {
            showSourceManager = false
            developerToolsExpanded = true
            scope.launch {
                repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                // Data access is the last group. Wait for its expanded layout, then
                // reveal the actual management actions instead of an already-visible label.
                dataScrollState.animateScrollTo(dataScrollState.maxValue)
            }
        },
    )
    if (showLivingSkyPreview) LivingSkyPreviewDialog { showLivingSkyPreview = false }
    if (showSourceComparison) comparisonCity?.let { city ->
        WeatherSourceComparison(city = city, onDismiss = { showSourceComparison = false; showSourceManager = true })
    }
    wizard?.let { kind ->
        ProviderWizard(kind = kind, onClose = { wizard = null })
    }
}

@Composable
private fun SettingsTopBar(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = uiText("返回"), tint = ZhishengText)
        }
        Column {
            Text("设置", style = MaterialTheme.typography.titleMedium,
                color = if (isPhosphorVista) ZhishengTextSecondary else ZhishengOrange,
                fontWeight = if (isPhosphorVista) FontWeight.Medium else FontWeight.Bold)
            if (!isPhosphorVista) Text("SYSTEM CONFIG", style = MaterialTheme.typography.labelSmall,
                color = ZhishengTextTertiary, letterSpacing = 1.5.sp)
        }
    }
}

/** 经典终端的底部分页条：与新主题设置岛同一职责（四页切换），保持方角与终端编号。 */
@Composable
private fun ClassicSettingsBar(
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = listOf("数据" to "数据与位置", "首页" to "首页内容", "外观" to "外观与设备", "关于" to "关于枳生")
    Row(
        modifier = modifier.fillMaxWidth()
            .background(ZhishengSurface.copy(alpha = 0.94f))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sections.forEachIndexed { index, (short, full) ->
            val active = selected == index
            Column(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .zhishengCompactPanel(
                        containerColor = if (active) ZhishengCard else Color.Transparent,
                        borderColor = if (active) ZhishengOrange else ZhishengCardBorder,
                    )
                    .clickable(role = Role.Tab, onClickLabel = full) { onSelected(index) }
                    .semantics { this.selected = active }
                    .padding(vertical = 7.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "%02d//".format(index + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) ZhishengOrange else ZhishengTextTertiary,
                )
                Text(
                    short,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) ZhishengText else ZhishengTextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 横屏专用索引：常规横屏完整露出四类，极矮窗口仍可滚动访问，右侧只滚当前类别。 */
@Composable
private fun LandscapeSettingsRail(
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = listOf(
        Triple("01//", "数据与位置", "DATA / LOCATION"),
        Triple("02//", "首页内容", "HOME CONTENT"),
        Triple("03//", "外观与设备", "DISPLAY / DEVICE"),
        Triple("04//", "关于枳生", "ABOUT"),
    )
    LazyColumn(
        modifier = modifier.background(ZhishengSurface.copy(alpha = 0.72f)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(sections) { index, (number, title, english) ->
            val active = selected == index
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .zhishengCompactPanel(
                        containerColor = if (active) ZhishengCard else Color.Transparent,
                        borderColor = if (active) ZhishengOrange else ZhishengCardBorder,
                    )
                    .clickable(role = Role.Tab) { onSelected(index) }
                    .semantics { this.selected = active }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    number,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) ZhishengOrange else ZhishengTextTertiary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) ZhishengText else ZhishengTextSecondary,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                    )
                    if (!isPhosphorVista) Text(
                        english,
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhishengTextTertiary,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun sourceHint(
    selected: SourcePref,
    activeSource: String?,
    supplementSources: List<String>,
    cityName: String?,
    loading: Boolean,
): String {
    val city = cityName ?: "当前城市"
    if (loading) return "正在为 $city 连接 ${selected.cn}，完成后这里会显示实际返回数据的来源。"
    val active = sourceName(activeSource)
        ?: return "$city 还没有成功返回天气数据；选择数据源后可直接看到连接结果。"
    val supplements = supplementSources.mapNotNull(::sourceName).filter { it != active }.distinct()
    return "$city · 实况 $active" +
        (if (supplements.isEmpty()) "" else " · 其他分项 ${supplements.joinToString("、")}") +
        " · 主源设置 ${selected.cn}"
}

private fun sourceDescription(p: SourcePref): String = when (p) {
    SourcePref.AUTO -> "小米为主；实况与短时冲突时按完整区块优选"
    SourcePref.ZHISHENG -> "自研·多源共识（配置和风/彩云后自动加入）"
    SourcePref.NMC -> "免配置·中央气象台官方预报"
    SourcePref.QWEATHER -> if (QWeatherApi.enabled) "凭据已配置·完整数据" else "在下方接入"
    SourcePref.CAIYUN -> if (CaiyunApi.enabled) "Token 已配置·本机接入" else "在下方填写 Token"
    SourcePref.XIAOMI -> "需配置可用授权"
    SourcePref.OPEN_METEO -> "免配置·全球覆盖"
    SourcePref.AMAP -> "自有 Web 服务 Key · 区县实况与每日预报"
    SourcePref.BAIDU -> "自有 AK 与天气权限 · 区县天气，字段依权限"
    SourcePref.TENCENT -> "免配置 · 城市天气与日预报，网站通道"
    SourcePref.WEATHERCN -> "免配置 · 城市实况与当日预报"
    SourcePref.SENIVERSE -> "个人免费 Key · 城市实况、3天预报与基础指数"
    SourcePref.MOJI -> "个人 AppCode · 按订阅返回实况与日预报"
}

private fun sourceStatus(
    pref: SourcePref,
    selected: Boolean,
    activeSource: String?,
    loading: Boolean,
): Pair<String, Boolean> {
    if (selected && loading) return "连接中" to true
    if (pref != SourcePref.AUTO && sourceMatches(pref, activeSource)) return "使用中" to true
    return when (pref) {
        SourcePref.AUTO -> if (selected && activeSource != null) "使用中" to true else "可用" to true
        SourcePref.ZHISHENG -> "可用" to true
        SourcePref.NMC -> "可用" to true
        SourcePref.QWEATHER -> if (QWeatherApi.enabled) "已配置" to true else "未配置" to false
        SourcePref.CAIYUN -> if (CaiyunApi.enabled) "已配置" to true else "未配置" to false
        SourcePref.XIAOMI -> if (com.zhisheng.weather.data.XiaomiApi.configured) "可用" to true else "未配置" to false
        SourcePref.OPEN_METEO -> "可用" to true
        SourcePref.AMAP -> if (SecretStore.amapRuntime.ready) "已配置" to true else "未配置" to false
        SourcePref.BAIDU -> if (SecretStore.baiduRuntime.ready) "已配置" to true else "未配置" to false
        SourcePref.TENCENT, SourcePref.WEATHERCN -> "可用" to true
        SourcePref.SENIVERSE -> if (SecretStore.seniverseRuntime.ready) "已配置" to true else "未配置" to false
        SourcePref.MOJI -> if (SecretStore.mojiRuntime.ready) "已配置" to true else "未配置" to false
    }
}

private fun sourceMatches(pref: SourcePref, activeSource: String?): Boolean = when (pref) {
    SourcePref.QWEATHER -> activeSource == "QWEATHER"
    SourcePref.CAIYUN -> activeSource == "CAIYUN"
    SourcePref.XIAOMI -> activeSource == "XIAOMI"
    SourcePref.NMC -> activeSource == "NMC"
    SourcePref.OPEN_METEO -> activeSource == "OPEN-METEO"
    SourcePref.ZHISHENG -> activeSource == "ZHISHENG"
    SourcePref.AUTO -> false
    SourcePref.AMAP -> activeSource == "AMAP"
    SourcePref.BAIDU -> activeSource == "BAIDU"
    SourcePref.TENCENT -> activeSource == "TENCENT"
    SourcePref.WEATHERCN -> activeSource == "WEATHERCN"
    SourcePref.SENIVERSE -> activeSource == "SENIVERSE"
    SourcePref.MOJI -> activeSource == "MOJI"
}

private fun sourceName(activeSource: String?): String? = when (activeSource) {
    "QWEATHER" -> "和风天气"
    "CAIYUN" -> "彩云天气"
    "XIAOMI" -> "小米（需配置）"
    "OPEN-METEO" -> "Open-Meteo"
    "NMC" -> "中央气象台"
    "ZHISHENG" -> "枳生天气源"
    "AMAP" -> "高德天气"
    "BAIDU" -> "百度天气"
    "TENCENT" -> "腾讯天气"
    "WEATHERCN" -> "中国天气网"
    "SENIVERSE" -> "心知天气"
    "MOJI" -> "墨迹天气"
    else -> activeSource
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
private fun SectionTitle(index: Int, title: String, en: String, description: String) {
    if (isPhosphorVista) {
        Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 23.sp, lineHeight = 30.sp, color = ZhishengText, fontWeight = FontWeight.Medium)
            Text(description, fontSize = 13.sp, lineHeight = 20.sp, color = ZhishengTextSecondary)
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(start = 2.dp, top = 24.dp, bottom = 8.dp, end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "%02d//".format(index),
                style = MaterialTheme.typography.titleSmall,
                color = ZhishengOrange,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = ZhishengTextSecondary,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.width(8.dp))
            Text(en, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary, letterSpacing = 1.5.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(description, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
    }
}

@Composable
private fun InlineGroupLabel(label: String, detail: String? = null) {
    if (isPhosphorVista) {
        Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = ZhishengTextSecondary)
            if (!detail.isNullOrBlank()) Text(detail, fontSize = 11.sp, lineHeight = 16.sp, color = ZhishengTextTertiary)
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = ZhishengOrange, fontWeight = FontWeight.Bold)
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.weight(1f))
            Text(detail, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
        }
    }
}

@Composable
private fun SettingsDisclosure(title: String, summary: String, icon: Int,
    expanded: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val accent = if (isPhosphorVista) ZhishengCyan else ZhishengOrange
    val state = uiText(if (expanded) "已展开" else "已收起")
    val angle by animateFloatAsState(if (expanded) 90f else 0f, tween(200), label = "disclosure-arrow")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle)
        .semantics { stateDescription = state }.heightIn(min = 60.dp)
        .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PhosphorIcon(icon, null, Modifier.size(20.dp), accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = ZhishengText)
            if (!expanded) Text(summary, style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
        }
        PhosphorIcon(R.drawable.ph_arrow_right, null, Modifier.size(16.dp).rotate(angle), ZhishengTextSecondary)
    }
    AnimatedVisibility(expanded, enter = expandVertically(tween(220), expandFrom = Alignment.Top),
        exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top)) {
        Column(Modifier.fillMaxWidth()) {
            SettingsDivider()
            content()
        }
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    if (isPhosphorVista) {
        VistaSettingsCard(content)
        return
    }
    Column(
        Modifier.fillMaxWidth()
            .zhishengPanel(),
    ) {
        content()
    }
}

@Composable
private fun SourceRow(
    pref: SourcePref,
    description: String,
    selected: Boolean,
    status: Pair<String, Boolean>,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    if (isPhosphorVista) {
        VistaSettingSource(pref, description, selected, status, enabled, onClick)
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.RadioButton) { onClick() }
            // v0.0.4：TalkBack 播报选中状态
            .semantics {
                this.selected = selected
                if (!enabled) disabled()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 3.dp, height = 22.dp)
                .background(if (selected && enabled) ZhishengMint else ZhishengCardBorder)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pref.cn,
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        !enabled -> ZhishengTextTertiary
                        selected -> ZhishengMint
                        else -> ZhishengText
                    },
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
                Spacer(Modifier.width(8.dp))
                if (!isPhosphorVista) Text(pref.en, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary, letterSpacing = 1.sp)
            }
            Text(description, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
        }
        Text(
            status.first,
            style = MaterialTheme.typography.labelMedium,
            color = if (!enabled) ZhishengTextTertiary else if (status.second) ZhishengCyan else ZhishengOrange,
        )
        if (selected && enabled) {
            Spacer(Modifier.width(8.dp))
            Text(if (isPhosphorVista) "已选" else "[OK]", style = MaterialTheme.typography.labelMedium, color = ZhishengMint)
        }
    }
}

// 分段选择器：一行内 2-3 个互斥选项
@Composable
private fun SegmentRow(
    label: String,
    options: List<Pair<String, String>>,
    current: String,
    hint: String? = null,
    compact: Boolean = false,
    singleRow: Boolean = false,
    onPick: (String) -> Unit,
) {
    if (compact && hint.isNullOrBlank()) {
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = if (isPhosphorVista) 18.dp else 16.dp,
                vertical = if (isPhosphorVista) 8.dp else 7.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                label,
                modifier = Modifier.width(52.dp),
                style = MaterialTheme.typography.titleSmall,
                fontSize = if (isPhosphorVista) 15.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                fontWeight = if (isPhosphorVista) FontWeight.Medium else FontWeight.Normal,
                color = ZhishengText,
                maxLines = 1,
            )
            SegmentOptions(options, current, true, onPick, Modifier.weight(1f))
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (isPhosphorVista) 18.dp else 16.dp, vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, fontSize = if (isPhosphorVista) 15.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            fontWeight = if (isPhosphorVista) FontWeight.Medium else FontWeight.Normal, color = ZhishengText)
        // 分档选项也该有一句说明：开关行一直有，分档行原来没有，
        // 用户只能靠猜「克制」和「明显」差在哪（v0.0.9）。
        if (hint != null) {
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.labelSmall,
                fontSize = if (isPhosphorVista) 12.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                lineHeight = if (isPhosphorVista) 18.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                color = ZhishengTextTertiary, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        SegmentOptions(options, current, singleRow, onPick)
    }
}

@Composable
private fun SegmentOptions(
    options: List<Pair<String, String>>,
    current: String,
    singleRow: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        if (isPhosphorVista) VistaSettingsChoices(options, current, onPick, singleRow) else Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            // v0.0.4：互斥选项组语义，TalkBack 正确播报单选关系
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { (text, value) ->
                val on = current == value
                Box(
                    Modifier.weight(1f)
                        .zhishengCompactPanel(
                            selected = on,
                            containerColor = if (on) ZhishengMint.copy(alpha = 0.14f) else ZhishengSurface,
                            borderColor = if (on) ZhishengMint else ZhishengCardBorder,
                        )
                        .clickable(role = Role.RadioButton) { onPick(value) }
                        .semantics { this.selected = on }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (on) ZhishengMint else ZhishengTextSecondary,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, hint: String, checked: Boolean, onInfo: (() -> Unit)? = null, onToggle: () -> Unit) {
    if (isPhosphorVista) {
        VistaSettingToggle(label, hint, checked, onInfo, onToggle)
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            // 单一 toggleable 事件源：Switch 只负责绘制，避免父子点击同时触发。
            .toggleable(value = checked, role = Role.Switch) { onToggle() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = ZhishengText)
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
        }
        if (onInfo != null) IconButton(onClick = onInfo, modifier = Modifier.size(40.dp)) {
            com.zhisheng.weather.ui.components.PhosphorIcon(com.zhisheng.weather.R.drawable.ph_info, "查看${label}说明",
                Modifier.size(17.dp), ZhishengTextTertiary)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ZhishengBg,
                checkedTrackColor = ZhishengMint,
                uncheckedThumbColor = ZhishengTextTertiary,
                uncheckedTrackColor = ZhishengCardBorder,
                uncheckedBorderColor = ZhishengCardBorder,
            ),
        )
    }
}

@Composable
private fun ModuleOrderEditor(
    order: List<HomeModule>,
    onMove: (from: Int, to: Int) -> Unit,
) {
    val vista = isPhosphorVista
    val movable = order.withIndex().filterNot {
        (!ReleaseFeatures.typhoon && it.value == HomeModule.TYPHOON) || (!ReleaseFeatures.globe && it.value == HomeModule.GLOBE)
    }
    if (vista) Text("点箭头调整顺序", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = ZhishengTextSecondary)
    movable.forEachIndexed { displayIndex, entry ->
        val index = entry.index
        val module = entry.value
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "%02d".format(displayIndex + 1),
                style = MaterialTheme.typography.labelSmall,
                color = ZhishengOrange,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(module.cn, style = MaterialTheme.typography.titleSmall, color = ZhishengText)
                if (!isPhosphorVista) Text(module.en, style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary, letterSpacing = 1.sp)
            }
            Text(
                "[↑]",
                style = MaterialTheme.typography.titleSmall,
                color = if (displayIndex > 0) ZhishengCyan else ZhishengCardBorder,
                modifier = Modifier
                    .clickable(enabled = displayIndex > 0, role = Role.Button, onClickLabel = "${module.cn}上移") {
                        onMove(index, movable[displayIndex - 1].index)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
            Text(
                "[↓]",
                style = MaterialTheme.typography.titleSmall,
                color = if (displayIndex < movable.lastIndex) ZhishengMint else ZhishengCardBorder,
                modifier = Modifier
                    .clickable(enabled = displayIndex < movable.lastIndex, role = Role.Button, onClickLabel = "${module.cn}下移") {
                        onMove(index, movable[displayIndex + 1].index)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (displayIndex < movable.lastIndex) SettingsDivider()
    }
}

@Composable
private fun ActionRow(
    label: String,
    enabled: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (isPhosphorVista) {
        Box(modifier) { VistaSettingAction(label, enabled, color, onClick) }
        return
    }
    Row(
        modifier = modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (isPhosphorVista) settingsActionLabel(label) else label,
            style = MaterialTheme.typography.titleSmall,
            color = if (enabled) color else ZhishengTextTertiary,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (isPhosphorVista) 0.sp else 1.sp,
            maxLines = if (isPhosphorVista) 3 else 1,
            modifier = Modifier.weight(1f),
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        if (isPhosphorVista) {
            Spacer(Modifier.width(12.dp))
            com.zhisheng.weather.ui.components.PhosphorIcon(com.zhisheng.weather.R.drawable.ph_arrow_right,
                null, Modifier.size(18.dp), if (enabled) ZhishengTextSecondary else ZhishengTextTertiary)
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    attention: Boolean = false,
) {
    if (isPhosphorVista) {
        VistaSettingInfo(label, value, onClick, attention)
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (attention) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(ZhishengRed, CircleShape),
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (attention) ZhishengRed else ZhishengTextSecondary,
            fontWeight = if (attention) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            color = if (attention) ZhishengRed else ZhishengText,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

// 可点击外链行：跳浏览器打开 URL（v0.0.5 GitHub 引流入口）
@Composable
private fun LinkRow(
    label: String,
    sub: String,
    accent: Color? = null,
    forceSingleLine: Boolean = false,
    onClick: () -> Unit,
) {
    if (isPhosphorVista) {
        VistaSettingInfo(label, sub, onClick, false, accent, forceSingleLine)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.titleSmall, color = accent ?: ZhishengCyan, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = accent?.copy(alpha = 0.82f) ?: ZhishengTextTertiary, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        Text("↗", style = MaterialTheme.typography.titleMedium, color = accent ?: ZhishengCyan)
    }
}




@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = if (isPhosphorVista) Modifier.padding(horizontal = 18.dp) else Modifier,
        thickness = if (isPhosphorVista) 0.5.dp else 1.dp,
        color = ZhishengCardBorder.copy(alpha = if (isPhosphorVista) 0.32f else 1f),
    )
}
