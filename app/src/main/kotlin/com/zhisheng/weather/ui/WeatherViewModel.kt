package com.zhisheng.weather.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.CachedWeather
import com.zhisheng.weather.data.CityRepository
import com.zhisheng.weather.data.FavoriteToggleResult
import com.zhisheng.weather.data.HomeModule
import com.zhisheng.weather.data.HomeBriefingStyle
import com.zhisheng.weather.data.HomeSurfaceStyle
import com.zhisheng.weather.data.LocationSource
import com.zhisheng.weather.data.LifeIndexMetric
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.data.SceneWeatherRepository
import com.zhisheng.weather.data.SourcePref
import com.zhisheng.weather.data.TelemetryMetric
import com.zhisheng.weather.data.WeatherCache
import com.zhisheng.weather.data.isUsableOfflineAt
import com.zhisheng.weather.data.WeatherRepository
import com.zhisheng.weather.data.retainSameObservation
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherConsistency
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.SceneWeatherData
import com.zhisheng.weather.widget.WidgetRuntime
import com.zhisheng.weather.widget.WidgetCityEntry
import com.zhisheng.weather.widget.selectWidgetEntryCity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import com.zhisheng.weather.ui.home.citySwitchNeedsRefresh
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DisplayPrefs(
    val showAqi: Boolean = true,
    val showIndices: Boolean = true,
    val showYesterday: Boolean = true,
    val showPrecip: Boolean = true,
    val showTelemetry: Boolean = true,
    val showSpacetime: Boolean = true,
    val showSkyPhotography: Boolean = true,
    val showCoastWeather: Boolean = com.zhisheng.weather.data.ReleaseFeatures.coastalWeather,
    val windUnit: String = "kmh",
    val pressureUnit: String = "hpa",
    val scanlines: Boolean = false,
    val ambience: AmbienceLevel = AmbienceLevel.OFF,
    val bootAnim: Boolean = true,
    val homeBriefingStyle: HomeBriefingStyle = HomeBriefingStyle.TIPS,
    val homeSurfaceStyle: HomeSurfaceStyle = HomeSurfaceStyle.FRAGRANCE_GLASS,
    val moduleOrder: List<HomeModule> = HomeModule.defaultOrder,
    val telemetryMetrics: Set<TelemetryMetric> = TelemetryMetric.defaultSelection,
    val lifeIndexMetrics: Set<LifeIndexMetric> = LifeIndexMetric.defaultSelection,
    val showOutfit: Boolean = true,
    val showCalendar: Boolean = true,
    val homeAlerts: com.zhisheng.weather.model.HomeAlertVisibility = com.zhisheng.weather.model.HomeAlertVisibility(),
    val skyBirdEnabled: Boolean = true,
)

data class HomeUiState(
    val cities: List<City> = emptyList(),
    val selectedCity: City? = null,
    val weather: WeatherData? = null,
    val sceneWeather: SceneWeatherData? = null,
    val loading: Boolean = false,
    val tempUnit: String = "c",
    val showTyphoon: Boolean = com.zhisheng.weather.data.ReleaseFeatures.typhoon,
    val sourcePref: SourcePref = SourcePref.AUTO,
    val prefs: DisplayPrefs = DisplayPrefs(),
    val locating: Boolean = false,
    val locateMessage: String? = null,
    // 非空 = 当前展示的是离线缓存兜底数据，值为缓存年龄（毫秒）
    val staleAgeMillis: Long? = null,
    // false = cities 仍是 stateIn 占位空表，UI 不得据此渲染"未接入城市"空态（0.0.9-debug）
    val citiesLoaded: Boolean = false,
    // 每城最近一次可用天气快照（内存），供相邻页与刷新期间立即显示，避免翻页空白
    val citySnapshots: Map<String, CachedWeather> = emptyMap(),
)

class WeatherViewModel(application: Application) : AndroidViewModel(application) {

    // Non-secret generation: all city previews expire when the provider configuration changes.
    private val _previewRevision = MutableStateFlow(0L)
    val previewRevision: StateFlow<Long> = _previewRevision

    /** Disk-only neighbour preview. Does not select a city, refresh widgets or spend API quota. */
    suspend fun loadCityPreview(city: City): com.zhisheng.weather.data.CachedWeather? =
        kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            try {
                val revision = _previewRevision.value
                val source = SettingsRepository.sourcePref.first()
                val cached = listOfNotNull(_citySnapshots.value[city.locationKey], WeatherCache.load(getApplication(), city))
                    .filter { it.isUsableOfflineAt(System.currentTimeMillis()) && com.zhisheng.weather.data.weatherCoordinatesMatch(city, it.data) }
                    .sortedByDescending { it.savedAtMillis }.firstOrNull { WeatherRepository.cacheCompatible(it.data, source) }
                    ?: return@withTimeoutOrNull null
                val compatible = WeatherRepository.cacheCompatible(cached.data, source)
                if (revision != _previewRevision.value || source != SettingsRepository.sourcePref.first())
                    return@withTimeoutOrNull null
                com.zhisheng.weather.ui.home.usableCityWeatherCache(cached, source,
                    System.currentTimeMillis(), configurationCompatible = compatible, city = city)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A preview is optional; storage/configuration failure leaves a truthful empty page.
                null
            }
        }

    private val _weather = MutableStateFlow<WeatherData?>(null)
    private val _weatherCityKey = MutableStateFlow<String?>(null)
    // 邻页与刷新期间先展示最近一次可用数据，再决定是否需要重新拉取。
    private val _citySnapshots = MutableStateFlow<Map<String, CachedWeather>>(emptyMap())
    val citySnapshots: StateFlow<Map<String, CachedWeather>> = _citySnapshots

    private fun publishCitySnapshot(key: String, entry: CachedWeather) {
        _citySnapshots.value = _citySnapshots.value + (key to entry)
    }

    private fun seedCitySnapshots(cities: List<City>) {
        viewModelScope.launch {
            val revision = _previewRevision.value
            val loaded = withContext(Dispatchers.IO) {
                val map = mutableMapOf<String, CachedWeather>()
                for (city in cities) {
                    val entry = loadCityPreview(city)
                    if (entry != null) map[city.locationKey] = entry
                }
                map
            }
            if (revision != _previewRevision.value) return@launch
            val keys = cities.map { it.locationKey }.toSet()
            val merged = _citySnapshots.value.filterKeys { it in keys }.toMutableMap()
            loaded.forEach { (key, entry) ->
                val current = merged[key]
                if (current == null || entry.savedAtMillis > current.savedAtMillis) merged[key] = entry
            }
            _citySnapshots.value = merged
        }
    }

    private val _loading = MutableStateFlow(false)
    private val _locating = MutableStateFlow(false)
    private val _locateMessage = MutableStateFlow<String?>(null)
    private val _staleAge = MutableStateFlow<Long?>(null)

    private var lastFetchedKey: String? = null
    private var lastFetchKey: String? = null
    private val refreshGate = com.zhisheng.weather.data.RefreshGate()

    // 同一时间只保留一次抓取：换城市立即取消旧任务，
    // 避免新旧城市结果乱序覆盖（v0.0.1：切城市偶发数据错乱的修复）
    private var fetchJob: kotlinx.coroutines.Job? = null
    private val cityFetchJobs = linkedMapOf<String, kotlinx.coroutines.Job>()
    private val cityFetchPoints = mutableMapOf<String, City>()
    private var sceneJob: kotlinx.coroutines.Job? = null
    private val glowDetailVisible = MutableStateFlow(false)
    private val cityInitializationJob = viewModelScope.launch { CityRepository.ensureDefaultCity() }

    // citiesLoaded：DataStore 异步首发前 cities 的占位空表会被 UI 误判为
    // 「用户删光了城市」，已存城市的用户冷启动闪一屏"未接入城市"再淡出（0.0.9-debug 修复）。
    // 首个真实值发出后置 true，UI 据此把占位期渲染成 loading 而非空态。
    private val _citiesLoaded = MutableStateFlow(false)
    val citiesLoaded: StateFlow<Boolean> = _citiesLoaded

    val cities: StateFlow<List<City>> = CityRepository.cities
        .onEach { _citiesLoaded.value = true }
        .catch { e ->
            // 文件级读取异常（区别于键级解码失败，键级已在 CityRepository 兜底）：
            // 保持 citiesLoaded=false 让 UI 停在加载态并留日志，绝不发空表把已存城市的用户误判成"未接入城市"。
            android.util.Log.e("ZhishengWeather", "城市数据流读取失败", e)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedCity: StateFlow<City?> = CityRepository.selectedCity
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // 数据源偏好单独暴露：refresh 时要读当前值（combine 的 6 元上限已满）
    val sourcePref: StateFlow<SourcePref> = SettingsRepository.sourcePref
        .stateIn(viewModelScope, SharingStarted.Eagerly, SourcePref.AUTO)

    // combine 只到 5 元，第二组偏好得单独并一次。原来并成 List<Any> 再按下标强转，
    // 顺序错一位编译期不报错、运行期才炸；换成具名字段，编译器替我们盯着（0.0.9）。
    private data class VisualPrefs(
        val windUnit: String,
        val pressureUnit: String,
        val scanlines: Boolean,
        val ambience: AmbienceLevel,
        val bootAnim: Boolean,
    )

    private val displayPrefs: StateFlow<DisplayPrefs> = combine(
        SettingsRepository.showAqi,
        SettingsRepository.showIndices,
        SettingsRepository.showYesterday,
        SettingsRepository.showPrecip,
        SettingsRepository.showTelemetry,
    ) { aqi, ix, y, p, tele ->
        DisplayPrefs(showAqi = aqi, showIndices = ix, showYesterday = y, showPrecip = p, showTelemetry = tele)
    }.combine(SettingsRepository.showCalendar) { prefs, show ->
        prefs.copy(showCalendar = show)
    }.combine(SettingsRepository.homeAlerts) { prefs, alerts ->
        prefs.copy(homeAlerts = alerts)
    }.combine(SettingsRepository.skyBirdEnabled) { prefs, enabled ->
        prefs.copy(skyBirdEnabled = enabled)
    }.combine(SettingsRepository.showOutfit) { prefs, show ->
        prefs.copy(showOutfit = show)
    }.combine(SettingsRepository.showSpacetime) { prefs, show ->
        prefs.copy(showSpacetime = show)
    }.combine(SettingsRepository.showSkyPhotography) { prefs, show ->
        prefs.copy(showSkyPhotography = show)
    }.combine(SettingsRepository.showCoastWeather) { prefs, show ->
        prefs.copy(showCoastWeather = show)
    }.combine(
        combine(
            SettingsRepository.windUnit,
            SettingsRepository.pressureUnit,
            SettingsRepository.scanlines,
            SettingsRepository.ambience,
            SettingsRepository.bootAnim,
        ) { w, pr, sl, amb, boot -> VisualPrefs(w, pr, sl, amb, boot) }
    ) { base, extra ->
        base.copy(
            windUnit = extra.windUnit,
            pressureUnit = extra.pressureUnit,
            scanlines = extra.scanlines,
            ambience = extra.ambience,
            bootAnim = extra.bootAnim,
        )
    }.combine(SettingsRepository.moduleOrder) { prefs, order ->
        prefs.copy(moduleOrder = order)
    }.combine(SettingsRepository.homeBriefingStyle) { prefs, style ->
        prefs.copy(homeBriefingStyle = style)
    }.combine(SettingsRepository.homeSurfaceStyle) { prefs, style ->
        prefs.copy(homeSurfaceStyle = style)
    }.combine(SettingsRepository.telemetryMetrics) { prefs, metrics ->
        prefs.copy(telemetryMetrics = metrics)
    }.combine(SettingsRepository.lifeIndexMetrics) { prefs, metrics ->
        prefs.copy(lifeIndexMetrics = metrics)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DisplayPrefs())

    private data class WeatherCore(
        val cities: List<City>,
        val selected: City?,
        val weather: WeatherData?,
        val weatherCityKey: String?,
        val loading: Boolean,
    )

    private val weatherCore = combine(cities, selectedCity, _weather, _weatherCityKey, _loading) {
            cityList, selected, weather, weatherCityKey, loading ->
        WeatherCore(cityList, selected, weather, weatherCityKey, loading)
    }

    private data class SceneRequest(val city: City, val sky: Boolean, val coast: Boolean) {
        fun matchesCity(other: City?): Boolean = other != null && city.locationKey == other.locationKey &&
            city.latitude == other.latitude && city.longitude == other.longitude && city.isPreciseLocation == other.isPreciseLocation
    }
    private data class SceneCore(val request: SceneRequest? = null, val data: SceneWeatherData? = null)
    private val sceneCore = MutableStateFlow(SceneCore())

    private val baseState: StateFlow<HomeUiState> = combine(
        weatherCore,
        sceneCore,
        SettingsRepository.tempUnit,
        SettingsRepository.showTyphoon,
    ) { core, scene, tempUnit, showTyphoon ->
        HomeUiState(
            cities = core.cities,
            selectedCity = core.selected,
            weather = core.weather.takeIf { core.weatherCityKey == core.selected?.locationKey },
            sceneWeather = scene.data.takeIf { scene.request?.matchesCity(core.selected) == true },
            loading = core.loading,
            tempUnit = tempUnit,
            showTyphoon = showTyphoon,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    // combine 的 6 元没有具名 lambda 重载，与 baseState 一样用 Array 风格
    val uiState: StateFlow<HomeUiState> = combine(
        baseState, displayPrefs, sourcePref, _locating, _locateMessage, _staleAge, _citiesLoaded, _citySnapshots,
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        (arr[0] as HomeUiState).copy(
            prefs = arr[1] as DisplayPrefs,
            sourcePref = arr[2] as SourcePref,
            locating = arr[3] as Boolean,
            locateMessage = arr[4] as String?,
            staleAgeMillis = arr[5] as Long?,
            citiesLoaded = arr[6] as Boolean,
            citySnapshots = arr[7] as Map<String, CachedWeather>,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    init {
        viewModelScope.launch {
            var initialSelection = true
            selectedCity.distinctUntilChangedBy { it?.locationKey }.collectLatest { city ->
                if (city != null) {
                    val opening = initialSelection
                    initialSelection = false
                    lastFetchedKey = city.locationKey
                    fetchJob = cityFetchJobs[city.locationKey]
                    lastFetchKey = city.locationKey
                    _loading.value = false
                    val preview = loadCityPreview(city)
                    val source = SettingsRepository.sourcePref.first()
                    val cached = listOfNotNull(preview, _citySnapshots.value[city.locationKey])
                        .filter { it.isUsableOfflineAt(System.currentTimeMillis()) && WeatherRepository.cacheCompatible(it.data, source) &&
                            com.zhisheng.weather.data.weatherCoordinatesMatch(city, it.data) }
                        .maxByOrNull { it.savedAtMillis }
                    if (selectedCity.value?.locationKey != city.locationKey) return@collectLatest
                    if (cached != null) publishCitySnapshot(city.locationKey, cached)
                    _weather.value = cached?.data
                    _weatherCityKey.value = city.locationKey
                    _staleAge.value = cached?.let { System.currentTimeMillis() - it.savedAtMillis }
                    // A request follows its city, so returning to a page reuses it.
                    cityFetchJobs[city.locationKey]?.takeIf { it.isActive }?.let {
                        fetchJob = it
                        _loading.value = cached == null
                        return@collectLatest
                    }
                    val interval = com.zhisheng.weather.data.AutomationSettingsRepository.read(getApplication())
                        .foregroundMinutes * 60_000L
                    if (citySwitchNeedsRefresh(cached?.savedAtMillis, System.currentTimeMillis(), opening, interval)) {
                        if (!opening) kotlinx.coroutines.delay(250)
                        if (selectedCity.value?.locationKey != city.locationKey) return@collectLatest
                        refresh(city, force = false)
                    }
                }
            }
        }
        // 城市列表就绪/变化时，把每城磁盘缓存提升为内存快照，翻页第一帧即可显示。
        viewModelScope.launch {
            cities.collect { list -> seedCitySnapshots(list) }
        }
        // 数据源改了就立即重拉当前城市，不用等用户手动下拉（v0.0.2）
        viewModelScope.launch {
            var first = true
            combine(sourcePref, com.zhisheng.weather.data.SecretStore.qwRuntimeFlow,
                com.zhisheng.weather.data.SecretStore.caiyunRuntimeFlow,
                com.zhisheng.weather.data.SecretStore.amapRuntimeFlow,
                com.zhisheng.weather.data.SecretStore.baiduRuntimeFlow) { pref, qw, caiyun, amap, baidu ->
                listOf(pref, qw, caiyun, amap, baidu)
            }.combine(com.zhisheng.weather.data.SecretStore.seniverseRuntimeFlow) { credentials, seniverse -> credentials + seniverse }
                .combine(com.zhisheng.weather.data.SecretStore.mojiRuntimeFlow) { credentials, moji -> credentials + moji }
                .combine(SettingsRepository.moduleSources) { credentials, modules -> credentials to modules }
                .combine(SettingsRepository.sourcePriority) { setup, priority -> setup to priority }
                .combine(SettingsRepository.developerMode) { setup, mode -> setup to mode }
                .distinctUntilChanged().collect {
                if (first) { first = false; return@collect }
                _previewRevision.value++
                cityFetchJobs.values.toList().forEach { it.cancel() }
                cityFetchJobs.clear()
                cityFetchPoints.clear()
                refreshGate.clear()
                _citySnapshots.value = emptyMap()
                seedCitySnapshots(cities.value)
                refresh()
            }
        }
        viewModelScope.launch {
            SettingsRepository.purgeRetiredProviderData()
        }
        viewModelScope.launch {
            combine(selectedCity, SettingsRepository.showSkyPhotography, SettingsRepository.showCoastWeather, glowDetailVisible) {
                city, homeSky, homeCoast, detail ->
                val sky = homeSky || detail
                val coast = homeCoast && com.zhisheng.weather.data.ReleaseFeatures.coastalWeather
                if (city != null && (sky || coast)) SceneRequest(city, sky, coast) else null
            }.collect { request ->
                val previous = sceneCore.value.request
                if (previous == null && request == null) return@collect
                val samePlace = previous?.matchesCity(request?.city) == true
                if (samePlace && previous?.sky == request?.sky && previous?.coast == request?.coast) return@collect
                sceneJob?.cancel()
                sceneJob = null
                sceneCore.value = SceneCore(request, sceneCore.value.data.takeIf { samePlace })
                refreshSceneIfNeeded()
            }
        }
    }

    // Each city owns its bounded request and freshness; switching pages never restarts it.
    fun refresh(city: City? = null, force: Boolean = true, intervalElapsed: Boolean = false) {
        val target = city ?: selectedCity.value ?: return
        val now = System.currentTimeMillis()
        val interval = com.zhisheng.weather.data.AutomationSettingsRepository.read(getApplication()).foregroundMinutes * 60_000L
        val existingJob = cityFetchJobs[target.locationKey]?.takeIf { it.isActive }
        val pointChanged = cityFetchPoints[target.locationKey]?.let { it.latitude != target.latitude || it.longitude != target.longitude } == true ||
            _citySnapshots.value[target.locationKey]?.let { !com.zhisheng.weather.data.weatherCoordinatesMatch(target, it.data) } == true
        if (!force && existingJob != null && !pointChanged) {
            if (selectedCity.value?.locationKey == target.locationKey) { fetchJob = existingJob; lastFetchKey = target.locationKey }
            return
        }
        if (!force && !pointChanged && !refreshGate.shouldFetch(target.locationKey, now, interval, null, intervalElapsed)) return
        if (sceneCore.value.request?.matchesCity(target) == true) refreshSceneIfNeeded(force)
        lastFetchedKey = target.locationKey
        lastFetchKey = target.locationKey
        cityFetchJobs.remove(target.locationKey)?.cancel()
        while (cityFetchJobs.size >= 3) {
            val eldest = cityFetchJobs.keys.first()
            cityFetchJobs.remove(eldest)?.cancel()
            cityFetchPoints.remove(eldest)
        }
        val knownSnapshot = _citySnapshots.value[target.locationKey]
            ?.takeIf { it.data.current != null && it.data.error == null && it.isUsableOfflineAt(now) &&
                com.zhisheng.weather.data.weatherCoordinatesMatch(target, it.data) }
        if (_weatherCityKey.value != target.locationKey ||
            _weather.value?.let { !com.zhisheng.weather.data.weatherCoordinatesMatch(target, it) } == true) {
            _weather.value = knownSnapshot?.data
            _staleAge.value = knownSnapshot?.let { now - it.savedAtMillis }
        }
        _weatherCityKey.value = target.locationKey
        var job: kotlinx.coroutines.Job? = null
        fun ownsRequest() = cityFetchJobs[target.locationKey] === job
        fun selected() = ownsRequest() && selectedCity.value?.locationKey == target.locationKey
        job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (selected()) _loading.value = force || _weather.value == null
            try {
                val requestedSource = SettingsRepository.sourcePref.first()
                val compatibleSnapshot = knownSnapshot?.takeIf { WeatherRepository.cacheCompatible(it.data, requestedSource) }
                var lastObservation = compatibleSnapshot?.data
                if (selected() && _weather.value?.let { !WeatherRepository.cacheCompatible(it, requestedSource) } == true) {
                    _weather.value = compatibleSnapshot?.data
                    _staleAge.value = compatibleSnapshot?.let { System.currentTimeMillis() - it.savedAtMillis }
                }
                var result = try {
                    kotlinx.coroutines.withTimeout(FETCH_TIMEOUT_MS) {
                        WeatherRepository.fetchWeather(target, requestedSource) { partial ->
                            withContext(Dispatchers.Main.immediate) {
                                val compatible = SettingsRepository.sourcePref.first() == requestedSource &&
                                    WeatherRepository.cacheCompatible(partial, requestedSource)
                                if (ownsRequest() && compatible) {
                                    val shown = partial.retainSameObservation(lastObservation)
                                    lastObservation = shown
                                    publishCitySnapshot(target.locationKey, CachedWeather(shown, System.currentTimeMillis()))
                                    if (selected()) {
                                        _weather.value = shown
                                        _weatherCityKey.value = target.locationKey
                                        _staleAge.value = null
                                        _loading.value = false
                                    }
                                }
                            }
                        }
                    }
                } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                    WeatherData(error = "请求超时")
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("ZhishengWeather", "天气抓取异常", error)
                    WeatherData(error = WeatherRepository.userFacingFetchError("天气数据"))
                }
                if (!ownsRequest() || SettingsRepository.sourcePref.first() != requestedSource) return@launch
                var stale: Long? = null
                if (result.current == null || result.error != null) {
                    refreshGate.failure(target.locationKey, System.currentTimeMillis())
                    val cacheNow = System.currentTimeMillis()
                    val cached = listOfNotNull(_citySnapshots.value[target.locationKey], WeatherCache.load(getApplication(), target))
                        .filter { WeatherRepository.cacheCompatible(it.data, requestedSource) && it.isUsableOfflineAt(cacheNow) &&
                            com.zhisheng.weather.data.weatherCoordinatesMatch(target, it.data) }
                        .maxByOrNull { it.savedAtMillis }
                    if (cached != null) {
                        publishCitySnapshot(target.locationKey, cached)
                        result = WeatherConsistency.align(cached.data)
                        stale = cacheNow - cached.savedAtMillis
                    }
                } else {
                    if (!WeatherRepository.cacheCompatible(result, requestedSource)) return@launch
                    result = result.retainSameObservation(lastObservation)
                    refreshGate.success(target.locationKey, System.currentTimeMillis())
                    publishCitySnapshot(target.locationKey, CachedWeather(result, System.currentTimeMillis()))
                    completeWeatherRefresh(
                        persist = { WeatherCache.save(getApplication(), target.locationKey, result) },
                        renderWidgets = { WidgetRuntime.publishAndRender(getApplication(), target, result) },
                        scheduleReminders = { com.zhisheng.weather.data.WeatherReminderSchedule.schedule(getApplication()) },
                    )
                }
                if (selected() && SettingsRepository.sourcePref.first() == requestedSource && selected()) {
                    _weather.value = result
                    _weatherCityKey.value = target.locationKey
                    _staleAge.value = stale
                }
            } finally {
                if (fetchJob === job && selectedCity.value?.locationKey == target.locationKey) _loading.value = false
                if (ownsRequest()) { cityFetchJobs.remove(target.locationKey); cityFetchPoints.remove(target.locationKey) }
            }
        }
        cityFetchPoints[target.locationKey] = target
        cityFetchJobs[target.locationKey] = requireNotNull(job)
        fetchJob = job
        job.start()
    }

    fun setGlowDetailVisible(visible: Boolean) {
        glowDetailVisible.value = visible
    }

    fun refreshSceneIfNeeded(force: Boolean = false) {
        val current = sceneCore.value
        val request = current.request ?: return
        if (sceneJob?.isActive == true || !request.matchesCity(selectedCity.value)) return
        if (force && current.data?.sky?.glow == null) sceneCore.value = current.copy(data = null)
        sceneJob = viewModelScope.launch {
            val result = try {
                kotlinx.coroutines.withTimeout(35_000L) {
                    SceneWeatherRepository.fetch(request.city, request.sky, request.coast, force)
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                current.data?.copy(
                    sky = current.data.sky?.copy(stale = true), coast = current.data.coast?.copy(stale = true),
                    stale = true,
                ) ?: SceneWeatherData(skyError = "霞光预报请求超时", coastError = "海岸数据请求超时，下拉可重试")
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
                SceneWeatherData(skyError = "暂时无法取得霞光预报", coastError = "海岸数据暂不可用，下拉可重试")
            }
            if (sceneCore.value.request === request && request.matchesCity(selectedCity.value)) {
                sceneCore.value = SceneCore(request, result)
            }
        }
    }

    fun selectCity(locationKey: String) {
        cancelLocateForSelection()
        _locateMessage.value = null
        // Per-city snapshots remain available to the pager throughout selection.
        viewModelScope.launch { CityRepository.selectCity(locationKey) }
    }

    private var widgetEntrySelection: kotlinx.coroutines.Job? = null

    internal fun preserveWidgetCityOnEntry(entry: WidgetCityEntry?) {
        cancelLocateForSelection()
        _locateMessage.value = null
        if (entry != null) widgetEntrySelection = viewModelScope.launch(Dispatchers.IO) {
            try {
                selectWidgetEntryCity(getApplication(), entry)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("DesktopWeather", "Widget city unavailable", error)
            }
        }
    }

    private val _pendingSearchCityKey = MutableStateFlow<String?>(null)
    val pendingSearchCityKey: StateFlow<String?> = _pendingSearchCityKey
    private val _citySelectionError = MutableStateFlow<String?>(null)
    val citySelectionError: StateFlow<String?> = _citySelectionError
    private var citySelectionJob: kotlinx.coroutines.Job? = null

    fun addCityAndSelect(city: City) {
        cancelLocateForSelection()
        val revision = selectionRevision
        _locateMessage.value = null
        _citySelectionError.value = null
        citySelectionJob = viewModelScope.launch {
            try {
                val savedCity = CityRepository.addCity(city)
                if (selectionRevision != revision) return@launch
                lastFetchedKey = savedCity.locationKey
                refresh(savedCity)
                // Wait only for local selection publication, never for the network forecast.
                kotlinx.coroutines.withTimeout(5_000L) {
                    uiState.first { it.selectedCity?.locationKey == savedCity.locationKey &&
                        it.cities.any { saved -> saved.locationKey == savedCity.locationKey } }
                }
                if (selectionRevision == revision) _pendingSearchCityKey.value = savedCity.locationKey
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (selectionRevision == revision) _citySelectionError.value = "暂时没能切换城市，请再点一次"
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (selectionRevision == revision) _citySelectionError.value = "暂时没能切换城市，请再点一次"
            }
        }
    }

    fun completeSearchSelection(key: String) {
        if (_pendingSearchCityKey.value == key) _pendingSearchCityKey.value = null
    }

    fun cancelSearchSelection() {
        if (citySelectionJob?.isActive == true || _pendingSearchCityKey.value != null) cancelLocateForSelection()
    }
    fun clearCitySelectionError() { _citySelectionError.value = null }

    fun hideHomeAlert(cityKey: String, alert: com.zhisheng.weather.model.AlertInfo) {
        viewModelScope.launch { SettingsRepository.hideHomeAlert(cityKey, alert) }
    }

    fun removeCity(locationKey: String) {
        if (selectedCity.value?.locationKey == locationKey) cancelLocateForSelection()
        viewModelScope.launch {
            CityRepository.removeCity(locationKey)
        }
    }

    fun toggleCityFavorite(locationKey: String) {
        // Pin the displayed address before an in-flight fix can replace the location slot.
        cancelLocateForSelection()
        viewModelScope.launch {
            when (CityRepository.toggleFavorite(locationKey)) {
                FavoriteToggleResult.LIMIT_REACHED -> {
                    _locateMessage.value = "最多收藏 6 个城市，请先取消一个收藏"
                }
                FavoriteToggleResult.FAVORITED,
                FavoriteToggleResult.UNFAVORITED -> {
                    if (_locateMessage.value?.startsWith("最多收藏") == true) _locateMessage.value = null
                }
                FavoriteToggleResult.NOT_FOUND -> Unit
            }
        }
    }

    // —— 定位（v0.0.2）——
    // 手动触发时总是优先取新位置；权限申请由 UI 层负责，这里假定已授权。
    fun locateCurrentCity() {
        cancelLocateForSelection()
        beginLocate(automatic = false)
    }

    /** The ViewModel owns locating and its success commit across Activity recreation. */
    private val initialLocationRequest = RetainedLocationRequest(viewModelScope)

    suspend fun locateInitialCity(): Boolean = initialLocationRequest.run {
        cancelLocateForSelection(cancelInitial = false)
        val revision = selectionRevision
        _locateMessage.value = null
        cityInitializationJob.join()
        if (selectionRevision != revision) return@run false
        // The user explicitly chose location. Enable it before taking the request's
        // configuration snapshot, so completing setup does not invalidate refinement.
        val previouslyEnabled = SettingsRepository.locationEnabled.first()
        if (!previouslyEnabled) SettingsRepository.setLocationEnabled(true)
        val enabledRevision = com.zhisheng.weather.data.PlaceConfigurationRevision.current()
        val firstCoordinates = kotlinx.coroutines.CompletableDeferred<Boolean>()
        try {
            beginLocate(automatic = false, firstCoordinates = firstCoordinates)
            if (!firstCoordinates.await()) return@run false
            // The signal is emitted only after the guarded DataStore commit. A
            // second GPS commit may already have changed its key: do not race two
            // separate preference reads against that legitimate refinement.
            selectionRevision == revision && lastAppliedLocationRevision == revision
        } finally {
            if (!previouslyEnabled && lastAppliedLocationRevision != revision &&
                com.zhisheng.weather.data.PlaceConfigurationRevision.current() == enabledRevision) {
                withContext(kotlinx.coroutines.NonCancellable) { SettingsRepository.setLocationEnabled(false) }
            }
        }
    }

    suspend fun resumeInitialLocation(): Boolean = initialLocationRequest.awaitResult()

    fun cancelLocationRequest() {
        cancelLocateForSelection()
        _locateMessage.value = null
    }

    fun stopForegroundLocationRequest() {
        // Do not cancel a pending manual/search city selection when no location
        // refinement is running. Only location work belongs to this lifecycle gate.
        if (_locating.value) cancelLocationRequest()
    }

    // 定位开关开启且已授权后，回到前台最多每 30 分钟复核一次城市；
    // 不申请后台位置，也不会在 App 未打开时持续跟踪。
    // 1B：自动定位闸门持久化（上次自动定位时间落盘，进程重启不归零）
    private var lastLocateAttemptAt = 0L
    private var locateJob: kotlinx.coroutines.Job? = null
    private var autoLocateJob: kotlinx.coroutines.Job? = null
    private var selectionRevision = 0L
    private var lastAppliedLocationRevision = -1L

    private fun cancelLocateForSelection(cancelInitial: Boolean = true) {
        if (cancelInitial) initialLocationRequest.cancel()
        selectionRevision++
        widgetEntrySelection?.cancel()
        widgetEntrySelection = null
        citySelectionJob?.cancel()
        citySelectionJob = null
        _pendingSearchCityKey.value = null
        autoLocateJob?.cancel()
        autoLocateJob = null
        locateJob?.cancel()
        locateJob = null
        _locating.value = false
    }

    /** Refreshing a saved city must never switch the user back to their GPS city. */
    fun refreshFromUser() {
        val target = selectedCity.value ?: return
        val revision = selectionRevision
        viewModelScope.launch {
            val followsLocation = CityRepository.locatedCityKey.first() == target.locationKey
            if (selectionRevision != revision || selectedCity.value?.locationKey != target.locationKey) return@launch
            if (followsLocation && SettingsRepository.locationEnabled.first() &&
                LocationSource.hasPermission(getApplication())) {
                refresh(target)
                beginLocate(automatic = false, refreshTarget = target)
            } else {
                refresh(target)
            }
        }
    }

    fun autoLocateIfEnabled() {
        if (_locating.value || autoLocateJob?.isActive == true) return
        val revision = selectionRevision
        autoLocateJob = viewModelScope.launch {
            try {
                if (!SettingsRepository.locationEnabled.first()) return@launch
                if (!LocationSource.hasPermission(getApplication())) return@launch
                // Wait for persisted selection and first-install seeding, rather than
                // using stateIn's temporary null as the location request's starting city.
                cityInitializationJob.join()
                val storedSelection = CityRepository.selectedCity.first()
                val locatedKey = CityRepository.locatedCityKey.first()
                if (selectionRevision != revision ||
                    !com.zhisheng.weather.data.shouldAutoFollowLocation(storedSelection?.locationKey, locatedKey)) return@launch
                selectedCity.first { it?.locationKey == storedSelection?.locationKey }
                if (selectionRevision != revision) return@launch

                // Repair a missing selection or keep the already selected location.
                // Foreground timers and resume must preserve manually viewed cities.
                val restored = CityRepository.restoreLocatedCity(storedSelection?.locationKey)
                if (selectionRevision != revision) return@launch
                if (restored != null) {
                    selectedCity.first { it?.locationKey == restored.locationKey }
                }
                if (selectionRevision != revision) return@launch

                val last = SettingsRepository.lastAutoLocateAt.first()
                val now = System.currentTimeMillis()
                if (now - last in 0 until AUTO_LOCATE_INTERVAL_MS) return@launch
                if (now - lastLocateAttemptAt in 0 until 60_000L) return@launch
                if (!SettingsRepository.locationEnabled.first()) return@launch
                if (!LocationSource.hasPermission(getApplication())) return@launch
                if (selectionRevision != revision) return@launch
                beginLocate(automatic = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("ZhishengWeather", "自动恢复定位地区失败，保留当前城市", error)
            }
        }
    }

    private fun beginLocate(automatic: Boolean, refreshTarget: City? = null,
        firstCoordinates: kotlinx.coroutines.CompletableDeferred<Boolean>? = null) {
        if (_locating.value) { firstCoordinates?.complete(false); return }
        val revision = selectionRevision
        _locating.value = true
        lastLocateAttemptAt = System.currentTimeMillis()
        var job: kotlinx.coroutines.Job? = null
        job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (!automatic) _locateMessage.value = null
            var appliedFix: City? = null
            try {
                val startedKey = CityRepository.selectedCity.first()?.locationKey
                if (selectionRevision != revision || (refreshTarget != null && refreshTarget.locationKey != startedKey)) return@launch
                if (automatic && !com.zhisheng.weather.data.shouldAutoFollowLocation(startedKey, CityRepository.locatedCityKey.first())) return@launch
                when (val r = LocationSource.locate(getApplication(), minimumSharedSampleTime = CityRepository.locatedSampleTime(), onCityLabel = { preliminary ->
                    val active = appliedFix
                    if (active != null && selectionRevision == revision) {
                        val enriched = preliminary.city.copy(locationKey = active.locationKey)
                        CityRepository.updateLocatedLabel(enriched, preliminary.configurationRevision)?.let {
                            _locateMessage.value = preliminary.addressMessage ?: "已识别${it.name}，正在提高定位精度…"
                        }
                    }
                }) { initial ->
                    val expectedKey = appliedFix?.locationKey ?: startedKey
                    // A fine fix can follow the first callback before stateIn has
                    // observed its DataStore commit. Read the committed selection.
                    val currentKey = CityRepository.selectedCity.first()?.locationKey
                    if (selectionRevision != revision ||
                        !com.zhisheng.weather.data.shouldApplyLocation(expectedKey, currentKey) ||
                        (appliedFix == null && refreshTarget != null && currentKey != refreshTarget.locationKey)) {
                        false
                    } else {
                        val located = CityRepository.addOrUpdateLocatedCity(initial.city, expectedKey, initial.configurationRevision, orderedMeasurement = initial.orderedMeasurement) {
                            lastFetchedKey = it.locationKey
                        }
                        if (located == null || selectionRevision != revision) false
                        else {
                            if (appliedFix == null) SettingsRepository.setLastAutoLocateAt(0L)
                            appliedFix = located
                            lastAppliedLocationRevision = revision
                            _locateMessage.value = if (initial.usingRecentApproximateFix)
                                "已取得最近大致位置，正在识别地址…"
                                else if (initial.streetStatus == LocationSource.StreetStatus.INSUFFICIENT_ACCURACY)
                                    "已取得当前位置，正在提高定位精度…"
                                else "已取得当前位置，正在识别地址…"
                            // An address refinement at the same weather point must not restart the forecast.
                            if (refreshTarget == null || located.locationKey != refreshTarget.locationKey || !com.zhisheng.weather.data.weatherCoordinatesMatch(located,
                                    _citySnapshots.value[refreshTarget.locationKey]?.data ?: WeatherData())) refresh(located, force = false)
                            firstCoordinates?.complete(true)
                            true
                        }
                    }
                }) {
                    is LocationSource.Result.Ok -> {
                        val initial = appliedFix ?: return@launch
                        if (selectionRevision != revision) return@launch
                        val enriched = r.city.copy(locationKey = initial.locationKey)
                        val locatedCity = CityRepository.updateLocatedLabel(enriched, r.configurationRevision) ?: return@launch
                        if (locatedCity.addressSource != null && r.confirmation == null)
                            SettingsRepository.setLastAutoLocateAt(System.currentTimeMillis())
                        val prefix = if (r.usingRecentApproximateFix) "最近大致位置" else if (automatic) "已自动更新定位" else "已定位"
                        val suffix = when (r.streetStatus) {
                            LocationSource.StreetStatus.NOT_REQUESTED -> "（城市级，可在定位设置开启街道级定位）"
                            LocationSource.StreetStatus.APPROXIMATE_PERMISSION -> "（系统仅授予大致位置）"
                            LocationSource.StreetStatus.INSUFFICIENT_ACCURACY -> "（精度不足，未显示街道）"
                            LocationSource.StreetStatus.UNAVAILABLE -> "（地址服务暂未识别到街道或园区）"
                            else -> ""
                        }
                        val accuracy = r.accuracyMeters?.takeIf { it > 0f }?.let { "约${it.toInt().coerceAtLeast(1)}米" } ?: "精度未知"
                        val addressMessage = r.addressMessage?.let { " · $it" }.orEmpty()
                        _locateMessage.value = "$prefix：${locatedCity.displayName}$suffix · $accuracy · ${r.fixAgeSeconds}秒前的位置$addressMessage"
                    }
                    is LocationSource.Result.Failed -> {
                        if (selectionRevision != revision) return@launch
                        if (!automatic) _locateMessage.value = if (appliedFix != null) "已保留取得的坐标，地址暂不可用" else r.message
                        if (appliedFix == null && refreshTarget != null && selectedCity.value?.locationKey == refreshTarget.locationKey) refresh(refreshTarget)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (selectionRevision != revision) return@launch
                if (!automatic) _locateMessage.value = if (appliedFix != null) "已保留取得的坐标，地址暂不可用" else "暂时无法更新位置，已保留原地点"
                if (appliedFix == null && refreshTarget != null && selectedCity.value?.locationKey == refreshTarget.locationKey) refresh(refreshTarget)
            } finally {
                firstCoordinates?.complete(false)
                if (locateJob === job) _locating.value = false
            }
        }
        locateJob = job
        job.start()
    }

    fun clearLocateMessage() {
        _locateMessage.value = null
    }

    private companion object {
        const val AUTO_LOCATE_INTERVAL_MS = 30 * 60_000L
        const val FETCH_TIMEOUT_MS = 25_000L
    }
}
