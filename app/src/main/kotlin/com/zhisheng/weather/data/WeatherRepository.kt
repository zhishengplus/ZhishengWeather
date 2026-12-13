package com.zhisheng.weather.data

import com.zhisheng.weather.model.AqiInfo
import com.zhisheng.weather.model.AlertInfo
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.CurrentWeather
import com.zhisheng.weather.model.DailyWeather
import com.zhisheng.weather.model.HourlyWeather
import com.zhisheng.weather.model.LifeIndexExtra
import com.zhisheng.weather.model.MinutePrecip
import com.zhisheng.weather.model.PrecipitationPhase
import com.zhisheng.weather.model.RainMeta
import com.zhisheng.weather.model.TyphoonInfo
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.WeatherData
import com.zhisheng.weather.model.WeatherLocationMatch
import com.zhisheng.weather.model.YesterdayInfo
import com.zhisheng.weather.model.Nowcast
import com.zhisheng.weather.model.WeatherConsistency
import com.zhisheng.weather.model.alertLevelOf
import com.zhisheng.weather.model.cityDate
import com.zhisheng.weather.model.cityZone
import com.zhisheng.weather.model.PlaceRegion
import com.zhisheng.weather.model.placeRegion
import com.zhisheng.weather.model.wmoProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.coroutineContext

// 天气仓储：默认小米为主源，中央气象台/Open-Meteo 兜底；未单独指定模块时保留主源行为。
// beta10.4 恢复用户 Key/AK 下的高德、百度区县天气，按实际能力与授权返回字段。
object WeatherRepository {
    private data class Configuration(
        val policy: ModuleSourcePolicy,
        val fingerprint: String,
        val available: Set<SourcePref>,
        val credentialsEmpty: Boolean,
        val priority: List<SourcePref>,
    )

    private suspend fun configuration(primary: SourcePref): Configuration {
        val policy = SettingsRepository.moduleSources.first()
        val priority = SettingsRepository.sourcePriority.first()
        val developer = SettingsRepository.developerMode.first()
        val qw = SecretStore.currentQw()
        val cy = SecretStore.currentCaiyun()
        val amap = SecretStore.currentAmap()
        val baidu = SecretStore.currentBaidu()
        val seniverse = SecretStore.currentSeniverse()
        val moji = SecretStore.currentMoji()
        val credentials = listOf(qw.host, qw.projectId, qw.kid, qw.privateKey, qw.apiKey,
            cy.token, amap.webServiceKey, baidu.webServiceAk, seniverse.apiKey, moji.appCode,
            moji.currentEndpoint, moji.currentToken, moji.dailyEndpoint, moji.dailyToken)
        val available = SourcePref.visible(false).toMutableSet()
        if (!XiaomiApi.configured) available.remove(SourcePref.XIAOMI)
        if (developer) {
            if (QWeatherApi.enabled) available += SourcePref.QWEATHER
            if (cy.ready) available += SourcePref.CAIYUN
            if (amap.ready) available += SourcePref.AMAP
            if (baidu.ready) available += SourcePref.BAIDU
            if (seniverse.ready) available += SourcePref.SENIVERSE
            if (moji.ready) available += SourcePref.MOJI
        }
        return Configuration(policy, weatherConfigurationFingerprint(primary, policy, developer,
            if (priority.isEmpty()) credentials else credentials + ("priority-fields-v2:" + priority.joinToString(",") { it.key })),
            available, credentials.all(String::isBlank), priority)
    }

    /** Configuration-aware replacement for SourcePref.matches at cache read sites. */
    suspend fun cacheCompatible(data: WeatherData, source: SourcePref): Boolean {
        val config = configuration(source)
        return cacheMatchesConfiguration(data, source, config.policy, config.fingerprint, config.credentialsEmpty)
    }

    internal data class SourceSettings(val available: Set<SourcePref>, val fingerprint: String)

    internal suspend fun sourceSettings(primary: SourcePref): SourceSettings =
        configuration(primary).let { SourceSettings(it.available, it.fingerprint) }

    suspend fun fetchWeather(city: City, pref: SourcePref = SourcePref.AUTO,
        onUpdate: (suspend (WeatherData) -> Unit)? = null): WeatherData = withContext(Dispatchers.IO) {
        val config = configuration(pref)
        val startedAt = System.currentTimeMillis()
        val requested = config.policy.selections.values.filter { it != pref && it in config.available }.distinct()
        // One fetch per chosen source, even when several modules use it. The bounded batch owns
        // cancellation, so a slow/failed optional provider cannot hold the primary weather open.
        val eligible = requested.filter { source -> config.policy.selections.any { (module, selected) ->
            selected == source && WeatherSourceCapabilities.supports(source, module)
        } }
        val caiyunMinutesOnly = config.policy[WeatherModule.MINUTELY] == SourcePref.CAIYUN &&
            config.priority.none { it == SourcePref.CAIYUN } &&
            config.policy.selections.none { (module, source) -> module != WeatherModule.MINUTELY && source == SourcePref.CAIYUN }
        val batch = if (eligible.isEmpty()) null else WeatherFetchBatch(
            eligible.map { source -> suspend {
                stampModules(fetchPrimaryWeather(city, source, includeHistory = false,
                    minutelyOnly = source == SourcePref.CAIYUN && caiyunMinutesOnly), city)
            } },
            coroutineContext.job,
        )
        try {
        // A preview must not bypass explicitly selected module providers or fallback preferences.
        val preview: (suspend (WeatherData) -> Unit)? = onUpdate?.takeIf {
            config.policy.followsPrimary && config.priority.isEmpty()
        }?.let { publish -> { partial ->
            publish(markSuccessfulFetch(stampModules(WeatherQuality.prepare(partial.copy(
                configurationFingerprint = config.fingerprint)), city), System.currentTimeMillis()))
        } }
        var result = stampModules(fetchPrimaryWeather(city, pref, onUpdate = preview), city)
        // The primary and selected providers started together. A fast primary must not
        // cut an explicitly requested provider's 14-second transport budget to 8 seconds.
        val completed = batch?.collect(timeoutMs = (startedAt + 22_000 - System.currentTimeMillis()).coerceIn(0, 14_000)) ?: emptyList()
        val donors = eligible.zip(completed).toMap()
        val failures = mutableMapOf<String, String>()
        config.policy.selections.forEach { (module, selected) ->
            when {
                selected == pref -> Unit
                selected !in config.available -> failures[module.key] = "${selected.cn}未配置，或开发者模式已关闭"
                !WeatherSourceCapabilities.supports(selected, module) -> failures[module.key] = "${selected.cn}不提供${module.cn}"
                else -> {
                    val donor = donors[selected]
                    if (donor != null && donor.error == null && modulePresent(donor, module)) {
                        result = replaceModule(result, donor, module)
                        result = result.copy(sourceDiagnostics = result.sourceDiagnostics - module.key +
                            donor.sourceDiagnostics.filterKeys { it == module.key })
                    } else failures[module.key] = when {
                        donor == null -> "本次未取得${selected.cn}的响应"
                        selected == SourcePref.CAIYUN && donor.sourceDiagnostics[module.key] != null ->
                            donor.sourceDiagnostics.getValue(module.key)
                        selected == SourcePref.CAIYUN && donor.error != null -> donor.error
                        donor.error != null -> "${selected.cn}请求未成功"
                        selected == SourcePref.CAIYUN && module == WeatherModule.MINUTELY ->
                            "彩云未返回可用的分钟预报，可检查此 Token 的分钟级权限"
                        else -> "${selected.cn}未返回可用的${module.cn}数据"
                    }
                }
            }
        }
        // Opt-in fallback fills missing blocks and aligned fields; existing values win.
        val fallbackSources = config.priority.filter { it != pref && it in config.available }
        val forecastCheckTime = System.currentTimeMillis()
        for (source in fallbackSources) {
            if (!weatherNeedsSupplement(result) && hasCompleteDailyForecast(result, forecastCheckTime)) break
            val remaining = (startedAt + 22_000 - System.currentTimeMillis()).coerceIn(0, 6_000)
            if (remaining <= 0) break
            val donor = donors[source] ?: try {
                kotlinx.coroutines.withTimeoutOrNull(remaining) {
                    stampModules(fetchPrimaryWeather(city, source, includeHistory = false), city)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { null }
            if (donor != null) result = completeDailyForecast(fillMissingWeather(result, donor), listOf(donor), forecastCheckTime)
        }
        markSuccessfulFetch(WeatherQuality.prepare(result.copy(configurationFingerprint = config.fingerprint,
            sourceDiagnostics = result.sourceDiagnostics + failures)), System.currentTimeMillis())
        } finally { batch?.close() }
    }

    data class SourceComparison(val source: SourcePref, val data: WeatherData?, val requestedAt: Long, val diagnostic: String? = null)

    suspend fun fetchComparison(city: City): List<SourceComparison> = withContext(Dispatchers.IO) {
        val config = configuration(SourcePref.AUTO)
        // Automatic products combine modules; comparisons use their individual providers.
        val sources = SourcePref.entries.filter { it in config.available && it != SourcePref.AUTO && it != SourcePref.ZHISHENG &&
            it != SourcePref.SENIVERSE && it != SourcePref.MOJI }
        val startedAt = System.currentTimeMillis()
        val values = WeatherFetchBatch(sources.map { source -> suspend {
            try { stampModules(fetchPrimaryWeather(city, source, includeHistory = false), city) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        } }, coroutineContext.job).collect(timeoutMs = 12_000)
        sources.zip(values).map { (source, data) -> SourceComparison(source,
            data?.takeIf { it.error == null }, startedAt,
            if (data == null || data.error != null) "暂未取得有效天气，请检查网络、服务覆盖和本机凭据授权" else null)
        }
    }

    internal val CHINA_POLLUTANT_UNITS = mapOf(
        "pm2p5" to "μg/m³",
        "pm10" to "μg/m³",
        "o3" to "μg/m³",
        "no2" to "μg/m³",
        "so2" to "μg/m³",
        "co" to "mg/m³",
    )

    // AUTO 与枳生天气源允许公共源补缺；其余手动锁定源保持完全纯源，
    // 让设置名称与实际数据严格一致。
    private suspend fun fetchPrimaryWeather(city: City, pref: SourcePref, includeHistory: Boolean = true,
        onUpdate: (suspend (WeatherData) -> Unit)? = null, minutelyOnly: Boolean = false): WeatherData = withContext(Dispatchers.IO) {
        val history = if (includeHistory) WeatherFetchBatch(listOf<suspend () -> List<MinutePrecip>?>(
            { PrecipitationHistorySource.fetch(city) },
        ), coroutineContext.job) else null
        try {
            val data = kotlinx.coroutines.withTimeoutOrNull(14_000L) { when (pref) {
                SourcePref.QWEATHER -> {
                    SecretStore.currentQw()
                    if (QWeatherApi.enabled) {
                        fetchQWeather(city) ?: WeatherData(error = "和风天气请求失败（检查凭据与网络）")
                    } else {
                        WeatherData(error = "还没有配置和风天气：请在设置中打开开发者模式后接入")
                    }
                }
                SourcePref.CAIYUN -> {
                    SecretStore.currentCaiyun()
                    CaiyunSource.fetch(city, minutelyOnly)
                }
                SourcePref.XIAOMI -> if (XiaomiApi.configured) fetchXiaomi(city) else WeatherData(error = "此构建未配置小米天气授权")
                SourcePref.NMC -> NmcSource.fetch(city)
                SourcePref.OPEN_METEO -> OpenMeteoSource.fetch(city)
                SourcePref.AMAP -> MapWeatherSource.fetchAmap(city)
                SourcePref.BAIDU -> MapWeatherSource.fetchBaidu(city)
                SourcePref.TENCENT -> DomesticWeatherSource.fetchTencent(city)
                SourcePref.WEATHERCN -> DomesticWeatherSource.fetchWeatherCn(city)
                SourcePref.SENIVERSE -> DomesticWeatherSource.fetchSeniverse(city)
                SourcePref.MOJI -> DomesticWeatherSource.fetchMoji(city)
                SourcePref.ZHISHENG -> fetchAutomaticWeather(city, branded = true, onUpdate)
                SourcePref.AUTO -> fetchAutomaticWeather(city, branded = false, onUpdate)
            } } ?: WeatherData(error = "天气来源响应超时，请重试或换用自动优选")
            // Only a completed provider fetch can confirm its warning list. Preserve
            // donor/cache timestamps instead of renewing them with the main weather.
            val alertCheckedAt = data.moduleEvidence["alerts"]?.fetchedAt ?: data.fetchedAt ?: System.currentTimeMillis()
            val verified = data.copy(alerts = data.alerts.map { if (it.verifiedAt == null) it.copy(verifiedAt = alertCheckedAt) else it })
            val result = markSuccessfulFetch(WeatherQuality.prepare(verified), System.currentTimeMillis())
            // 历史是可选模型回溯；仅收下已完成的结果，不能让它阻塞有效的当前天气。
            val historyPoints = history?.collect(timeoutMs = 0)?.firstOrNull().orEmpty()
            if (result.current == null || result.error != null) result else result.copy(
                rainHistory = historyPoints,
                rainHistorySource = if (historyPoints.isNotEmpty()) "OPEN-METEO" else null,
            )
            } finally { history?.close() }
    }

    private suspend fun supplementWithinBudget(data: WeatherData, city: City): WeatherData {
        if (data.current == null || data.error != null) return data
        val extras = WeatherFetchBatch(listOf<suspend () -> WeatherData?>(
            { backfillDaily(data, city) },
            { backfillHourly(data, city) },
            { backfillCurrent(data, city) },
        ), coroutineContext.job).collect(timeoutMs = 1_200)
        return mergeCompletedSupplements(data, extras[0], extras[1], extras[2])
    }

    internal fun mergeCompletedSupplements(
        data: WeatherData,
        daily: WeatherData?,
        hourly: WeatherData?,
        current: WeatherData?,
    ): WeatherData = data.copy(
        daily = daily?.daily ?: data.daily,
        hourly = hourly?.hourly ?: data.hourly,
        current = current?.current ?: data.current,
        blockSources = data.blockSources + listOfNotNull(daily, hourly, current)
            .flatMap { extra -> extra.blockSources.filter { (key, value) -> data.blockSources[key] != value }.toList() },
    )

    /**
     * 把“下载完成时间”和气象源自己的观测时间分开。
     * 失败结果不更新时间，避免用户误以为错误页拿到了新天气。
     */
    internal fun markSuccessfulFetch(data: WeatherData, fetchedAt: Long): WeatherData =
        if (data.current != null && data.error == null) data.copy(fetchedAt = fetchedAt,
            moduleEvidence = data.moduleEvidence.mapValues { (_, evidence) ->
                if (evidence.fetchedAt == null) evidence.copy(fetchedAt = fetchedAt) else evidence
            }) else data

    internal fun shouldSupplementWithOpenMeteo(pref: SourcePref): Boolean =
        pref == SourcePref.AUTO || pref == SourcePref.ZHISHENG

    internal fun shouldFillMissingHourlyPrecip(pref: SourcePref): Boolean =
        pref == SourcePref.AUTO || pref == SourcePref.ZHISHENG

    private suspend fun fetchAutomaticWeather(city: City, branded: Boolean,
        onUpdate: (suspend (WeatherData) -> Unit)? = null): WeatherData = collectAutomaticWeather(
        city, branded,
        fetchSource = { source ->
            val health = source.key
            if (SourceHealth.isDown(health)) WeatherData(error = "该来源暂时不可用，正在使用其他来源")
            else {
                val globalBudget = source == SourcePref.OPEN_METEO && city.placeRegion() == PlaceRegion.OVERSEAS
                val data = kotlinx.coroutines.withTimeoutOrNull(if (source == SourcePref.OPEN_METEO && !globalBudget) 4_500L else 10_000L) {
                    fetchPrimaryWeather(city, source, includeHistory = false)
                }
                if (data == null) SourceHealth.recordFailure(health)
                else if (WeatherQuality.usableCurrent(data)) SourceHealth.recordSuccess(health)
                // Lack of city coverage is not a network failure for all the user's other cities.
                data ?: WeatherData(error = "来源响应超时")
            }
        },
        fetchIndices = { AutomaticLifeIndices.fetch(city) }, onUpdate = onUpdate,
        xiaomiEnabled = XiaomiApi.configured,
    )

    /**
     * 逐时完整性兜底：融合、单源直通与降级自动出口都可能缺整列逐时字段。
     * 紫外线：OM best_match 逐时序列回填；仍缺的时段按当日 UV 峰值 × 日出日落太阳弧线推导（夜间为 0）。
     * 空气：仅六项浓度齐全且时戳相符时按 HJ633—2026 公式回填，并标为模型估算。
     * 体感：融合同款本地公式（风冷/酷热指数）；阵风：缺阵风降级为风速（与融合引擎一致）。
     * 月相/月升月落：MoonCalc 本地天文补齐——非融合路径缺它，日月宽卡会只剩太阳一张。
     */
    private fun backfillHourlyCompleteness(
        data: WeatherData,
        city: City,
        omAir: OmAirQuality?,
        supplements: OmSupplements?,
    ): WeatherData {
        var result = data
        if (result.hourly.isEmpty()) return result
        if (supplements != null && result.hourly.none { it.uvIndex != null }) {
            val filled = FusionEngine.fillHourlyCompleteness(result.hourly, supplements)
            if (filled.any { it.uvIndex != null }) result = result.copy(hourly = filled)
        }
        if (result.hourly.any { it.uvIndex == null } && result.daily.any {
                it.uvIndex != null && it.sunrise != null && it.sunset != null
            }) {
            val dayByBucket = HashMap<Long, DailyWeather>()
            result.daily.forEach { d ->
                if (d.uvIndex != null && d.sunrise != null && d.sunset != null) {
                    (0 until 24).forEach { k -> dayByBucket[d.dateMillis + k * 3_600_000L] = d }
                }
            }
            if (dayByBucket.isNotEmpty()) {
                result = result.copy(hourly = result.hourly.map { h ->
                    if (h.uvIndex != null) return@map h
                    val day = dayByBucket[FusionEngine.hourBucket(h.timeMillis, result.utcOffsetSeconds)] ?: return@map h
                    val rise = day.sunrise?.sunMinute() ?: return@map h
                    val set = day.sunset?.sunMinute() ?: return@map h
                    if (set <= rise) return@map h
                    val frac = ((h.timeMillis - day.dateMillis) / 60_000.0 - rise) / (set - rise)
                    val peak = day.uvIndex ?: return@map h
                    h.copy(uvIndex = if (frac <= 0.0 || frac >= 1.0) 0
                    else Math.round(peak * kotlin.math.sin(kotlin.math.PI * frac)).toInt().coerceIn(0, peak))
                })
            }
        }
        if (omAir != null) {
            result = result.copy(hourly = result.hourly.map { h ->
                if (h.aqi != null) h
                else FusionEngine.gbAqiAt(omAir, h.timeMillis)?.first
                    ?.let { h.copy(aqi = it, aqiEstimated = true) } ?: h
            })
        }
        result = result.copy(hourly = result.hourly.map { h ->
            h.copy(
                feelsLike = h.feelsLike
                    ?: FusionEngine.localFeelsLike(h.temperature, h.humidity, h.windSpeed),
                windGust = h.windGust ?: h.windSpeed,
            )
        })
        result = result.copy(daily = result.daily.map {
            MoonCalc.enrich(it, city.latitude, city.longitude)
        })
        return result
    }

    /** "06:52" → 412 分钟。 */
    private fun String.sunMinute(): Int? {
        val parts = split(':')
        val hour = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
        return hour * 60 + minute
    }

    /** 单腿取数：超时与异常全部收在 async 内部，失败即 null（腿间互不波及）。 */
    private suspend fun <T : Any> leg(sourceId: String?, timeoutMs: Long, block: suspend () -> T?): T? =
        try {
            val result = kotlinx.coroutines.withTimeout(timeoutMs) { block() }
            if (sourceId != null) {
                if (result != null) SourceHealth.recordSuccess(sourceId) else SourceHealth.recordFailure(sourceId)
            }
            result
        } catch (te: kotlinx.coroutines.TimeoutCancellationException) {
            sourceId?.let { SourceHealth.recordFailure(it) }
            null
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            sourceId?.let { SourceHealth.recordFailure(it) }
            null
        }

    /** 本轮小米/NMC 已尝试过；只给尚未请求的完整 OM 接口一次有界机会，不重跑失败链。 */
    private suspend fun fusionFallback(city: City): WeatherData {
        val fb = WeatherFetchBatch(listOf<suspend () -> WeatherData?>(
            { OpenMeteoSource.fetch(city) },
        ), coroutineContext.job).collect(4_000).firstOrNull()
            ?: return WeatherData(error = "天气源暂不可用，请稍后刷新")
        return if (fb.current != null) {
            fb.copy(dataSource = "ZHISHENG", fusionSources = listOfNotNull(fb.dataSource))
        } else fb
    }

    /** 腾讯天气按省市两级查询；affiliation 缺失时不可用（返回 null 即缺席）。 */
    private fun tencentArea(city: City): Pair<String, String>? {
        val aff = city.affiliation?.trim().orEmpty()
        if (aff.isEmpty()) return null
        val province = Regex("^(.+?(?:省|自治区|特别行政区|市))").find(aff)?.groupValues?.get(1)
            ?: return null
        val rest = aff.removePrefix(province).trim().trimStart('·', ',', '，', ' ')
        val cityPart = Regex("^(.+?(?:市|州|盟|地区))").find(rest)?.groupValues?.get(1)
            ?: rest.takeIf { it.isNotBlank() }
            ?: province // 直辖市：city 参数即省名
        return province to cityPart
    }

    // 小米实况经常不返回露点、云量和阵风。0.1.0 重构时保留了补充接口，
    // 却漏掉了这段调用，导致遥测区从八九项缩水成四项。
    private suspend fun backfillCurrent(data: WeatherData, city: City): WeatherData {
        val current = data.current ?: return data
        if (data.error != null) return data
        val needsSupplement = current.visibility == null || current.dewPoint == null ||
            current.cloudCover == null || current.windGust == null ||
            current.condition == null || current.condition == WeatherCondition.UNKNOWN
        if (!needsSupplement) return data
        val supplement = OpenMeteoApi.fetch(
            city.latitude,
            city.longitude,
            preciseGps = city.isPreciseLocation,
        ) ?: return data
        return mergeCurrentSupplement(data, supplement)
    }

    internal fun mergeCurrentSupplement(data: WeatherData, supplement: OpenMeteoResult): WeatherData {
        val current = data.current ?: return data
        val extra = supplement.current ?: return data
        val observedAt = data.moduleEvidence["current"]?.observationTime ?: data.updateTime
        val modelAt = extra.time?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
        val profile = if (observedAt != null && modelAt != null && (extra.is_day == 0 || extra.is_day == 1) && kotlin.math.abs(observedAt - modelAt) <= 3_600_000L)
            wmoProfile(extra.weather_code, extra.is_day != 0) else null
        val observed = profile?.let { current.withObservedPhenomenon(CurrentWeather(condition = it.condition, profile = it)) } ?: current
        val merged = observed.copy(
            visibility = current.visibility ?: extra.visibility?.let { it / 1000.0 },
            dewPoint = current.dewPoint ?: extra.dew_point_2m,
            cloudCover = current.cloudCover ?: extra.cloud_cover,
            windGust = current.windGust ?: extra.wind_gusts_10m,
        )
        if (merged == current) return data
        val sources = data.blockSources.toMutableMap()
        sources["current-supplement"] = combinedSources(sources["current-supplement"], "OPEN-METEO")
        if (observed !== current) sources["current-phenomenon"] = "OPEN-METEO"
        return data.copy(current = merged, blockSources = sources)
    }

    // —— 和风天气主路径 ——
    // 每路请求带 1 次重试：手机网络下偶发超时/连接抖动若无重试，
    // 对应区块会静默消失（v0.0.1 修复：平舆丢月相即 daily 单发失败所致）
    // v0.0.1：透传 CancellationException（城市切换取消）；4xx 不重试（海外 minutely 400 等确定性失败）
    private suspend fun <T> qwRetry(times: Int = 2, block: suspend () -> T?): T? {
        repeat(times) { i ->
            try {
                val r = block()
                if (r != null) return r
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (he: retrofit2.HttpException) {
                if (he.code() < 500) return null
            } catch (_: Exception) {
            }
            if (i < times - 1) kotlinx.coroutines.delay(350L)
        }
        return null
    }

    private suspend fun fetchQWeather(city: City): WeatherData? = try {
        coroutineScope {
            val lat = QWeatherApi.lat(city.latitude)
            val lon = QWeatherApi.lat(city.longitude)
            val svc = QWeatherApi.service

            val now = async { qwRetry { svc.current(lat, lon) } }
            val daily = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                qwRetry { svc.daily(lat, lon, 10) }
                    ?: qwRetry { svc.daily(lat, lon, 7) }
                    ?: qwRetry { svc.daily(lat, lon, 3) }
            } }
            val hourly = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                // 新版接口最多 240 小时。高档套餐先取完整时效；若凭据权限只覆盖
                // 较短时效，按档回退，不能让免费用户因为一次 4xx 丢掉整个逐时区。
                qwRetry { svc.hourly(lat, lon, 240) }
                    ?: qwRetry { svc.hourly(lat, lon, 168) }
                    ?: qwRetry { svc.hourly(lat, lon, 72) }
                    ?: qwRetry { svc.hourly(lat, lon, 24) }
            } }
            val alerts = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) { qwRetry { svc.alerts(lat, lon) } } }
            val air = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) { qwRetry { svc.air(lat, lon) } } }
            val minutely = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) { qwRetry { svc.minutely(QWeatherApi.lonLat(city)) } } }
            val indices = async { kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                // type=0 表示套餐允许的全部生活指数；不支持时退回基础四项。
                qwRetry { svc.indices(QWeatherApi.lonLat(city), "0") }
                    ?: qwRetry { svc.indices(QWeatherApi.lonLat(city), "1,2,3,9") }
            } }
            // 小米源补：昨日复盘 + 台风 + 逐日扩展（按城市名反查小米 key，取距离最近命中，
            // 防同名异地串台——v0.0.1 修复：金川区(金昌)显示四川金川县预警）
            val cur = now.await() ?: return@coroutineScope null
            val d = daily.await()
            val h = hourly.await()
            val w = alerts.await()
            val a = air.await()
            val m = minutely.await()
            val ix = indices.await()
            // QWEATHER 手动锁源保持纯净，不混入小米数据（昨日/台风/逐日补齐由 1B/重做路径负责）。
            val utcOffsetSeconds = offsetSeconds(
                h?.hours?.firstOrNull()?.forecastTime ?: d?.days?.firstOrNull()?.forecastStartTime,
            )

            // v0.0.1：单路失败留痕，logcat 可查（此前区块静默消失无从定位）
            val missing = buildList {
                if (d == null) add("daily")
                if (h == null) add("hourly")
                if (w == null) add("alerts")
                if (a == null) add("air")
                if (m == null) add("minutely")
                if (ix == null) add("indices")
            }
            if (missing.isNotEmpty()) {
                android.util.Log.w(
                    "ZhishengWeather",
                    "QWeather 城市=${city.name} 缺失路: $missing（对应区块由备源/本地兜底）",
                )
            }

            val idxLevel = { type: String ->
                ix?.daily?.firstOrNull { it.type == type }?.level?.toIntOrNull()
            }

            // 逐日 = 和风(≤10天) + 小米续接；月相缺失的行用本地 Meeus 计算补上
            // （小米源 moonPhase 恒空，和风 daily 单路失败时月相不再整行消失）
            val dailyList = buildList {
                d?.days?.mapNotNull { dd ->
                    val t = parseTimeMillis(dd.forecastStartTime)
                    if (t == 0L) null else {
                        val dayCode = dd.daytime?.condition?.code
                        val nightCode = dd.nighttime?.condition?.code
                        val dayCondition = WeatherCondition.fromQwCode(dayCode)
                        val nightCondition = WeatherCondition.fromQwCode(nightCode)
                        val condition = qweatherDailyCondition(dd)
                        val profileCode = if (condition == nightCondition && nightCondition != dayCondition) {
                            nightCode
                        } else {
                            dayCode ?: nightCode
                        }
                        DailyWeather(
                            dateMillis = t,
                            high = dd.temperatureMax?.value,
                            low = dd.temperatureMin?.value,
                            average = dd.temperatureAvg?.value,
                            condition = condition,
                            profile = WeatherCondition.qwProfile(profileCode, null),
                            weatherText = qweatherDailyText(dd),
                            windSpeed = listOfNotNull(
                                speedKmh(dd.daytime?.wind?.speed),
                                speedKmh(dd.nighttime?.wind?.speed),
                            ).maxOrNull(),
                            windDirectionDeg = dd.daytime?.wind?.direction?.degree
                                ?: dd.nighttime?.wind?.direction?.degree,
                            windGust = listOfNotNull(
                                speedKmh(dd.daytime?.windGustMax),
                                speedKmh(dd.nighttime?.windGustMax),
                            ).maxOrNull(),
                            precipProbability = qweatherDailyProbability(dd),
                            precipMm = qweatherDailyPrecipMm(dd),
                            humidity = listOfNotNull(
                                pct(dd.daytime?.humidity),
                                pct(dd.nighttime?.humidity),
                            ).takeIf { it.isNotEmpty() }?.average(),
                            cloudCover = listOfNotNull(
                                pct(dd.daytime?.cloudCover),
                                pct(dd.nighttime?.cloudCover),
                            ).takeIf { it.isNotEmpty() }?.average(),
                            uvIndex = dd.uvIndexMax,
                            sunrise = formatClock(dd.astro?.sunrise),
                            sunset = formatClock(dd.astro?.sunset),
                            moonrise = formatClock(dd.astro?.moonrise),
                            moonset = formatClock(dd.astro?.moonset),
                            moonPhase = dd.astro?.moonPhase,
                        )
                    }
                }?.let { addAll(it) }
            }.map { dd -> MoonCalc.enrich(dd, city.latitude, city.longitude) }

            val minuteList = qweatherMinuteSeries(m)

            WeatherData(
                current = CurrentWeather(
                    temperature = cur.temperature?.value,
                    feelsLike = cur.feelsLike?.value,
                    condition = WeatherCondition.fromQw(cur.condition?.icon, cur.condition?.code),
                    profile = WeatherCondition.qwProfile(cur.condition?.icon, cur.condition?.code),
                    weatherText = cur.condition?.text,
                    humidity = pct(cur.humidity),
                    windSpeed = speedKmh(cur.wind?.speed),
                    windDirectionDeg = cur.wind?.direction?.degree,
                    pressure = pressureHpa(cur.pressure),
                    uvIndex = cur.uvIndex,
                    visibility = distKm(cur.visibility),
                    dewPoint = cur.dewPoint?.value,
                    cloudCover = pct(cur.cloudCover),
                    windGust = speedKmh(cur.windGust),
                    // 遥测与氛围层使用雨强；amount 是过去一小时累计量，不等同于此刻雨势。
                    precipMm = qweatherCurrentPrecipRate(cur.precipitation),
                ),
                hourly = h?.hours?.mapNotNull { hh ->
                    val t = parseTimeMillis(hh.forecastTime)
                    if (t == 0L) null else HourlyWeather(
                        timeMillis = t,
                        temperature = hh.temperature?.value,
                        feelsLike = hh.feelsLike?.value,
                        condition = WeatherCondition.fromQw(hh.condition?.icon, hh.condition?.code),
                        profile = WeatherCondition.qwProfile(hh.condition?.icon, hh.condition?.code),
                        windSpeed = speedKmh(hh.wind?.speed),
                        windDirectionDeg = hh.wind?.direction?.degree,
                        windGust = speedKmh(hh.windGust),
                        precipProb = normalizeQwProbability(hh.precipitation?.probability),
                        precipMm = precipToMm(hh.precipitation?.amount),
                        humidity = pct(hh.humidity),
                        pressure = pressureHpa(hh.pressure),
                        visibility = distKm(hh.visibility),
                        dewPoint = hh.dewPoint?.value,
                        cloudCover = pct(hh.cloudCover),
                        uvIndex = hh.uvIndex,
                    )
                } ?: emptyList(),
                daily = dailyList,
                aqi = a?.let { air ->
                    preferredAirIndex(air.indexes)?.let { idx ->
                        AqiInfo(
                            value = idx.aqi?.let { Math.round(it).toInt() },
                            level = idx.category ?: idx.level,
                            standard = qweatherAqiStandard(idx.code),
                            primary = idx.primaryPollutant?.name,
                            pm25 = pollutant(air, "pm2p5"),
                            pm10 = pollutant(air, "pm10"),
                            o3 = pollutant(air, "o3"),
                            no2 = pollutant(air, "no2"),
                            so2 = pollutant(air, "so2"),
                            co = pollutant(air, "co"),
                            pollutantUnits = qweatherPollutantUnits(air),
                        )
                    }
                },
                alerts = buildList {
                    w?.alerts?.forEach { al ->
                        add(
                            AlertInfo(
                                title = al.headline ?: al.eventType?.name ?: "天气预警",
                                detail = al.description,
                                level = al.severity,
                                pubTime = al.issuedTime,
                                // 优先官方预警色 color.code（blue/yellow/orange/red），无颜色习惯时按 severity 英文枚举兜底
                                severity = alertLevelOf(al.color?.code ?: al.severity),
                                id = al.id,
                                expiresAt = parseTimeMillis(al.expireTime).takeIf { it > 0 },
                                effectiveAt = parseTimeMillis(al.effectiveTime).takeIf { it > 0 },
                                status = if (al.urgency == "past") "past" else al.messageType?.code ?: "active",
                                supersedes = al.messageType?.supersedes.orEmpty(),
                            )
                        )
                    }
                },
                updateTime = null, // Current v1 response has no observation timestamp in our model.
                rainNowcast = m?.summary?.takeIf { m.code == "200" },
                rainMinutes = minuteList,
                rainMeta = minuteList.takeIf { it.isNotEmpty() }?.let {
                    RainMeta("QWEATHER", 5, parseTimeMillis(m?.updateTime).takeIf { t -> t != 0L })
                },
                carWashOk = idxLevel("2")?.let { it <= 2 },
                sportsOk = idxLevel("1")?.let { it <= 2 },
                extraIndices = qweatherLifeIndices(ix),
                typhoons = emptyList(),
                dataSource = "QWEATHER",
                blockSources = buildMap {
                    put("current", "QWEATHER")
                    if (w != null) put("alerts", "QWEATHER")
                    if (!h?.hours.isNullOrEmpty()) put("hourly", "QWEATHER")
                    if (dailyList.isNotEmpty()) put("daily", "QWEATHER")
                    if (minuteList.isNotEmpty()) put("minutely", "QWEATHER")
                },
                locationMatch = WeatherLocationMatch(
                    requestedLatitude = city.latitude,
                    requestedLongitude = city.longitude,
                    providerLatitude = lat.toDouble(),
                    providerLongitude = lon.toDouble(),
                    preciseGps = city.isPreciseLocation,
                ),
                utcOffsetSeconds = utcOffsetSeconds,
            )
        }
    } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
    } catch (e: Exception) {
        android.util.Log.w("ZhishengWeather", "QWeather 主路径整体失败", e)
        null
    }

    private fun pollutant(air: QwAir, code: String): String? =
        air.pollutants.firstOrNull { it.code == code }
            ?.concentration?.value
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { if (it == it.toInt().toDouble()) it.toInt().toString() else it.toString() }

    internal fun qweatherPollutantUnits(air: QwAir): Map<String, String> =
        air.pollutants.mapNotNull { pollutant ->
            val code = pollutant.code?.lowercase()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val unit = displayPollutantUnit(pollutant.concentration?.unit) ?: return@mapNotNull null
            code to unit
        }.toMap()

    internal fun displayPollutantUnit(raw: String?): String? = when (
        raw?.trim()?.lowercase()?.replace(" ", "")
    ) {
        "μg/m3", "µg/m3", "ug/m3", "μg/m³", "µg/m³", "ug/m³" -> "μg/m³"
        "mg/m3", "mg/m³" -> "mg/m³"
        "ppb" -> "ppb"
        "ppm" -> "ppm"
        else -> raw?.trim()?.takeIf { it.isNotEmpty() }
    }

    internal fun qweatherAqiStandard(code: String?): String? = when (code?.lowercase()) {
        "cn-mee", "cn-mee-1h" -> "中国"
        "us-epa" -> "美国"
        "eu-eea" -> "欧洲"
        "jp-moe" -> "日本"
        "qaqi" -> "QWeather"
        null, "" -> null
        else -> code.uppercase()
    }

    internal fun qweatherLifeIndices(indices: QwIndices?): List<LifeIndexExtra> =
        indices?.daily.orEmpty().mapNotNull { item ->
            val type = item.type ?: return@mapNotNull null
            val indexDate = lifeIndexDate(item.date)
            if (!item.date.isNullOrBlank() && indexDate == null) return@mapNotNull null
            // 运动和洗车在上方已有专门的适宜/不适宜卡片，避免重复展示。
            if ((type == "1" || type == "2") && (indexDate == null ||
                    indexDate == com.zhisheng.weather.model.cityDate(System.currentTimeMillis(), 28800).toString())) return@mapNotNull null
            val named = qweatherIndexName(type, item.name)
            val category = item.category?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            // 接口原名可能长达“空气污染扩散条件指数”，双列卡会被撑成竖排。
            // 首页统一使用稳定短名，详情值仍忠实保留接口返回。
            LifeIndexExtra(named.first, named.second, category, indexDate, item.text, "QWEATHER")
        }.distinctBy { it.en to it.date }

    internal fun qweatherIndexName(type: String, apiName: String? = null): Pair<String, String> = when (type) {
        "1" -> "运动" to "SPORTS"
        "2" -> "洗车" to "CAR WASH"
        "3" -> "穿衣" to "DRESS"
        "4" -> "钓鱼" to "FISHING"
        "5" -> "紫外线" to "UV"
        "6" -> "旅游" to "TRAVEL"
        "7" -> "过敏" to "ALLERGY"
        "8" -> "舒适度" to "COMFORT"
        "9" -> "感冒" to "COLD"
        "10" -> "空气扩散" to "AIR"
        "11" -> "空调" to "A/C"
        "12" -> "太阳镜" to "GLASSES"
        "13" -> "化妆" to "MAKEUP"
        "14" -> "晾晒" to "DRYING"
        "15" -> "交通" to "TRAFFIC"
        "16" -> "防晒" to "SPF"
        else -> {
            val short = apiName?.trim()
                ?.removeSuffix("指数")
                ?.takeIf { it.isNotEmpty() }
            (short ?: "生活指数") to "INDEX $type"
        }
    }

    // 和风新版单位换算：优先用 API 返回的 unit 字段判定（v0.0.1：启发式会把大雾
    // 能见度 500m 误显示成 500km），unit 缺失时才退回启发式
    internal fun speedKmh(v: QwVal?): Double? = v?.value?.takeIf(Double::isFinite)?.let {
        when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "km/h", "kmh", "kph" -> it
            "mph", "mi/h" -> it * 1.609344
            "kn", "kt", "knot", "knots" -> it * 1.852
            "m/s", "mps", "meter/s", "metre/s", null, "" -> it * 3.6
            else -> null
        }
    }

    /** 内部气压一律使用 hPa，避免 Pa/kPa/inHg 被直接当成 hPa 显示。 */
    internal fun pressureHpa(v: QwVal?): Double? = v?.value?.takeIf(Double::isFinite)?.let {
        when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "pa", "pascal", "pascals" -> it / 100.0
            "kpa" -> it * 10.0
            "inhg" -> it * 33.8638866667
            "hpa", "mb", "mbar", null, "" -> it
            else -> null
        }
    }

    private fun distKm(v: QwVal?): Double? = v?.value?.let {
        when (v.unit?.lowercase()) {
            "km" -> it
            "m" -> it / 1000.0
            else -> if (it > 1000.0) it / 1000.0 else it
        }
    }

    private fun pct(v: Double?): Double? = v?.let { if (it <= 1.0) it * 100.0 else it }

    internal fun normalizeQwProbability(v: Double?): Int? {
        val raw = v?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val percent = if (raw <= 1.0) raw * 100.0 else raw
        if (percent > 100.0) return null
        return Math.round(percent).toInt()
    }

    // —— 小米源兜底路径（原有逻辑） ——
    private suspend fun fetchXiaomi(city: City): WeatherData = try {
        // 兜底链路同样带重试：此前单次请求一抖就整屏红字，比主链路还脆弱（v0.0.1）
        val resolvedKey = resolveXiaomiKey(city)
            ?: return WeatherData(error = "小米源未找到与 ${city.name} 坐标匹配的城市")
        val result = qwRetry(times = 2) {
            XiaomiApi.instance.getWeather(
                latitude = city.latitude,
                longitude = city.longitude,
                isLocated = city.isPreciseLocation,
                locationKey = resolvedKey,
                days = 15,
            )
        } ?: throw java.io.IOException("小米源请求失败")
        // 请求和映射必须使用同一个 key；accu:18 是雨，weathercn:18 是雾。
        val data = mapXiaomiToWeatherData(result, resolvedKey).copy(
            locationMatch = WeatherLocationMatch(
                requestedLatitude = city.latitude,
                requestedLongitude = city.longitude,
                providerLatitude = city.latitude,
                providerLongitude = city.longitude,
                preciseGps = city.isPreciseLocation,
            ),
        )
        // 小米源 moonPhase 恒空：本地计算补上，日月卡月相行不再整行消失
        val withMoon = data.copy(
            daily = data.daily.map { dd -> MoonCalc.enrich(dd, city.latitude, city.longitude) }
        )
        withMoon
    } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
    } catch (e: Exception) {
        WeatherData(error = userFacingFetchError("小米天气"))
    }

    // 小米 key 形如 "weathercn:xxx"/"accu:xxx"；和风搜索存下的是和风 id（纯数字），
    // 直接拿去调小米接口会返回全空（v0.0.1 修复：和风整体失败时和风搜索的城市整屏空白）
    private suspend fun resolveXiaomiKey(city: City): String? {
        if (!XiaomiApi.configured) return null
        val sourceKey = city.weatherLocationKey ?: city.locationKey
        if (sourceKey.startsWith("weathercn:", true) || sourceKey.startsWith("accu:", true)) {
            return sourceKey
        }
        if (city.isPreciseLocation) {
            val cacheKey = "coordinate|${city.latitude}|${city.longitude}"
            xiaomiKeyCache[cacheKey]?.let { return it }
            val key = try {
                kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                    coordinateXiaomiKey(XiaomiApi.instance.geoCity(city.latitude, city.longitude), city.latitude, city.longitude)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (key != null) {
                if (xiaomiKeyCache.size >= 128) xiaomiKeyCache.clear()
                xiaomiKeyCache[cacheKey] = key
                return key
            }
        }
        return nearestXiaomiKey(city.name, city.latitude, city.longitude)
    }

    // 按城市名反查小米 key：同名异地（金川区/金川县、朝阳…）必须取距离最近的命中，
    // 且超过 150km 视为无匹配，宁可缺数据也不串城市（v0.0.1）。
    // v0.0.4：结果做会话级缓存——此前每次和风刷新都附带一次 searchCity 往返（15s 超时风险）
    private val xiaomiKeyCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private suspend fun nearestXiaomiKey(name: String, lat: Double, lon: Double): String? {
        val cacheKey = "$name|$lat|$lon"
        xiaomiKeyCache[cacheKey]?.let { return it }
        val hit = try {
            coordinateXiaomiKey(XiaomiApi.instance.searchCity(name), lat, lon)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        if (hit != null) {
            if (xiaomiKeyCache.size >= 128) xiaomiKeyCache.clear()
            xiaomiKeyCache[cacheKey] = hit
        }
        return hit
    }

    // —— Open-Meteo 逐日补齐（全球 16 天免 key）——
    // 和风逐日上限 10 天、小米海外城市仅约 5 天 → 东京等城市凑不满 15 天，
    // 用 Open-Meteo 把尾部补齐
    private suspend fun backfillDaily(data: WeatherData, city: City): WeatherData {
        if (data.error != null || data.daily.size >= 15) return data
        val response = OpenMeteoApi.fetchDaily(
            city.latitude,
            city.longitude,
            preciseGps = city.isPreciseLocation,
        ) ?: return data
        val om = response.daily ?: return data
        // v0.0.9-debug 修复：小米逐日日期基于 pubTime 时刻（实测 22:00/07:00 等，非当天 0 点），
        // Open-Meteo 为城市本地 0 点。原实现按精确毫秒过滤 + distinctBy 去重，
        // 两源的「同一天」毫秒值对不上：海外城市补齐后同一天会出现两行（一行 22:00 一行 00:00），
        // 且顺序按「主源在前、补齐在后」拼接而非时间序。改为按手机本地日历日去重（与
        // 逐日行的星期标签同一口径），合并后按时间排序。
        // 去重分桶跟随主源时区；补充源只负责生成自己的日期，不能反过来改写主源日界线。
        val bucketOffsetSeconds = data.utcOffsetSeconds ?: response.utc_offset_seconds
        val offsetMs = bucketOffsetSeconds * 1000L
        fun epochDay(ms: Long): Long =
            java.time.Instant.ofEpochMilli(ms + offsetMs)
                .atZone(java.time.ZoneOffset.UTC).toLocalDate().toEpochDay()
        val existing = data.daily.map { epochDay(it.dateMillis) }.toSet()
        val extra = omToDaily(om, city, response.utc_offset_seconds)
            .filter { epochDay(it.dateMillis) !in existing }
            .take(15 - data.daily.size)
        if (extra.isEmpty()) return data
        val merged = (data.daily + extra)
            .distinctBy { epochDay(it.dateMillis) }
            .sortedBy { it.dateMillis }
            .map { dd -> MoonCalc.enrich(dd, city.latitude, city.longitude) }
        return data.copy(
            daily = merged,
            blockSources = data.blockSources + ("daily-supplement" to "OPEN-METEO"),
        )
    }

    private fun omToDaily(om: OpenMeteoDaily, city: City, utcOffsetSeconds: Int): List<DailyWeather> {
        val times = om.time ?: return emptyList()
        return times.mapIndexedNotNull { i, day ->
            val t = try {
                java.time.LocalDate.parse(day)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toInstant().toEpochMilli() - utcOffsetSeconds * 1000L
            } catch (_: Exception) {
                0L
            }
            if (t == 0L) null else {
                val profile = wmoProfile(om.weather_code?.getOrNull(i), true)
                MoonCalc.enrich(
                DailyWeather(
                    dateMillis = t,
                    high = om.temperature_2m_max?.getOrNull(i),
                    low = om.temperature_2m_min?.getOrNull(i),
                    condition = profile.condition,
                    weatherText = profile.condition.label,
                    windSpeed = om.wind_speed_10m_max?.getOrNull(i),
                    windDirectionDeg = om.wind_direction_10m_dominant?.getOrNull(i),
                    windGust = om.wind_gusts_10m_max?.getOrNull(i),
                    precipProbability = om.precipitation_probability_max?.getOrNull(i)?.let { Math.round(it).toInt() },
                    precipMm = om.precipitation_sum?.getOrNull(i),
                    humidity = om.relative_humidity_2m_mean?.getOrNull(i),
                    cloudCover = om.cloud_cover_mean?.getOrNull(i),
                    sunrise = formatLocalClock(om.sunrise?.getOrNull(i)),
                    sunset = formatLocalClock(om.sunset?.getOrNull(i)),
                    profile = profile,
                ),
                city.latitude,
                city.longitude,
            )
            }
        }
    }

    // 逐时补齐：和风/小米逐时缺失（海外 4xx 落空等）时用 Open-Meteo 取 24 小时；
    // 小米 hourly 本身没有降水概率，AUTO 链还要把这一项补进已有逐时，避免澄空画出一排「—」。
    // OM 时间为城市本地墙上时间，用 utc_offset_seconds 折回真实 epoch，保证跨时区显示正确。
    // At least eight distinct upcoming hourly slots and an eight-hour horizon are needed.
    // A few near-expiry entries must not suppress the public fallback.
    internal fun hasUsefulHourlyForecast(hourly: List<HourlyWeather>, nowMillis: Long): Boolean {
        val hourMs = 3_600_000L
        val upcoming = hourly.filter { it.timeMillis in (nowMillis - hourMs)..(nowMillis + 24 * hourMs) }
        return upcoming.map { it.timeMillis / hourMs }.distinct().size >= 8 &&
            (upcoming.maxOfOrNull { it.timeMillis } ?: 0L) >= nowMillis + 8 * hourMs
    }

    private suspend fun backfillHourly(data: WeatherData, city: City): WeatherData {
        if (data.error != null) return data
        val hoursOk = hasUsefulHourlyForecast(data.hourly, System.currentTimeMillis())
        val needsPrecip = data.hourly.any { it.precipProb == null }
        if (hoursOk && !needsPrecip) return data
        val om = OpenMeteoApi.fetchHourly(
            city.latitude,
            city.longitude,
            preciseGps = city.isPreciseLocation,
        ) ?: return data
        val list = omToHourly(om)
        if (hoursOk) return applyHourlyPrecipSupplement(data, list)
        return if (list.size >= 2) data.copy(
            hourly = list.take(24),
            blockSources = data.blockSources + ("hourly" to "OPEN-METEO"),
        ) else data
    }

    private suspend fun backfillHourlyPrecipOnly(data: WeatherData, city: City, pref: SourcePref): WeatherData {
        if (!shouldFillMissingHourlyPrecip(pref)) return data
        if (data.error != null || data.hourly.size < 2) return data
        if (data.hourly.none { it.precipProb == null }) return data
        val om = OpenMeteoApi.fetchHourly(
            city.latitude,
            city.longitude,
            preciseGps = city.isPreciseLocation,
        ) ?: return data
        return applyHourlyPrecipSupplement(data, omToHourly(om))
    }

    private fun applyHourlyPrecipSupplement(data: WeatherData, supplement: List<HourlyWeather>): WeatherData {
        val filled = mergeHourlyPrecipSupplement(data.hourly, supplement)
        return if (filled === data.hourly) data else data.copy(
            hourly = filled,
            blockSources = data.blockSources + ("hourly-precip-supplement" to "OPEN-METEO"),
        )
    }

    internal fun omToHourly(om: OpenMeteoHourlyResponse): List<HourlyWeather> {
        val h = om.hourly ?: return emptyList()
        val offsetMs = om.utc_offset_seconds * 1000L
        val now = System.currentTimeMillis()
        val times = h.time.orEmpty().map { text ->
            runCatching { java.time.LocalDateTime.parse(text).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() - offsetMs }.getOrNull()
        }
        return times.mapIndexedNotNull { i, time ->
            if (time == null || time < now - 3_600_000L) null
            else {
                val end = omPrecipEndIndex(times, i)
                val profile = wmoProfile(
                    h.weather_code?.getOrNull(i),
                    ((time + offsetMs) / 3_600_000L % 24L).toInt() in 6..18,
                )
                HourlyWeather(
                    timeMillis = time,
                    temperature = h.temperature_2m?.getOrNull(i),
                    feelsLike = h.apparent_temperature?.getOrNull(i),
                    condition = profile.condition,
                    windSpeed = h.wind_speed_10m?.getOrNull(i),
                    windDirectionDeg = h.wind_direction_10m?.getOrNull(i),
                    windGust = h.wind_gusts_10m?.getOrNull(i),
                    precipProb = hourlyPrecipPercent(h.precipitation_probability?.getOrNull(end)),
                    precipMm = h.precipitation?.getOrNull(end),
                    humidity = h.relative_humidity_2m?.getOrNull(i),
                    pressure = h.surface_pressure?.getOrNull(i),
                    visibility = h.visibility?.getOrNull(i)?.div(1_000.0),
                    dewPoint = h.dew_point_2m?.getOrNull(i),
                    cloudCover = h.cloud_cover?.getOrNull(i),
                    uvIndex = h.uv_index?.getOrNull(i)?.let { u -> Math.round(u).toInt() },
                    profile = profile,
                )
            }
        }
    }

    internal fun mergeHourlyPrecipSupplement(
        hourly: List<HourlyWeather>,
        supplement: List<HourlyWeather>,
    ): List<HourlyWeather> {
        if (hourly.isEmpty() || hourly.none { it.precipProb == null }) return hourly
        val byTime = supplement.groupBy { it.timeMillis }
        if (byTime.isEmpty()) return hourly
        var changed = false
        val filled = hourly.map { hour ->
            if (hour.precipProb != null) hour
            else {
                val prob = byTime[hour.timeMillis]?.singleOrNull()?.precipProb?.takeIf { it in 0..100 } ?: return@map hour
                changed = true
                hour.copy(precipProb = prob)
            }
        }
        return if (changed) filled else hourly
    }

    // WMO 映射已收敛到 model.WmoMaps.wmoToCondition（v0.0.4，原 fromWmoCode 与 OpenMeteoSource.wmo 双份重复）

    // Open-Meteo 时间为无时区本地格式（2026-08-07T04:53）
    private fun formatLocalClock(s: String?): String? {
        if (s.isNullOrEmpty()) return null
        return try {
            java.time.LocalDateTime.parse(s).format(clockFmt)
        } catch (_: Exception) {
            null
        }
    }

    // 小米源逐日映射（15 天）
    private fun mapXiaomiDaily(
        r: XiaomiForecastResult,
        locationKey: String? = null,
        utcOffsetSeconds: Int? = null,
    ): List<DailyWeather> {
        val dailyAqi = r.forecastDaily?.aqi?.value
        val dailyWindDirection = r.forecastDaily?.wind?.direction?.value
        val dailyWindSpeed = r.forecastDaily?.wind?.speed?.value
        val dailyPrecip = r.forecastDaily?.precipitationProbability?.value
        val dailySun = r.forecastDaily?.sunRiseSet?.value
        val dailyMoon = r.forecastDaily?.moonPhase?.value
        return buildList {
            val highs = r.forecastDaily?.temperature?.value
            val codes = r.forecastDaily?.weather?.value
            val publication = parseTimeMillis(r.forecastDaily?.pubTime).takeIf { it > 0L }
            val offset = offsetSeconds(r.forecastDaily?.pubTime) ?: utcOffsetSeconds
            val publicationDay = publication?.let { cityDate(it, offset) }
            // Use the provider's explicit dates when they agree on the common array origin.
            val datedOrigin = dailySun.orEmpty().take(DAILY_FORECAST_DAYS).flatMapIndexed { index, sun ->
                listOf(sun.from, sun.to).mapNotNull { raw ->
                    parseTimeMillis(raw).takeIf { it > 0L }?.let { cityDate(it, offset).minusDays(index.toLong()) }
                }
            }.distinct().singleOrNull()?.takeIf { date ->
                publicationDay == null || date in publicationDay.minusDays(1)..publicationDay.plusDays(1)
            }
            val baseDay = datedOrigin ?: publicationDay ?: return@buildList
            val start = baseDay.atStartOfDay(cityZone(offset)).toInstant().toEpochMilli()
            val n = maxOf(highs.orEmpty().size, codes.orEmpty().size, dailyPrecip.orEmpty().size,
                dailyWindSpeed.orEmpty().size, dailyAqi.orEmpty().size).coerceAtMost(DAILY_FORECAST_DAYS)
            for (i in 0 until n) {
                val t = highs?.getOrNull(i)
                val w = codes?.getOrNull(i)
                val sun = dailySun?.getOrNull(i)
                // from/to 哪个是高温不固定（小米各城市返回顺序不一致），按数值大小定
                // 而不是按字段名，否则逐日行会出现「低 31° / 高 22°」的倒挂（v0.0.2）
                val a = t?.from?.toDoubleOrNull()
                val b = t?.to?.toDoubleOrNull()
                val hiT = if (a != null && b != null) maxOf(a, b) else null
                val loT = if (a != null && b != null) minOf(a, b) else null
                add(
                    DailyWeather(
                        dateMillis = xiaomiDailyDateMillis(start, i, offset),
                        high = hiT,
                        low = loT,
                        condition = WeatherCondition.moreSignificant(
                            WeatherCondition.fromXiaomi(w?.from, locationKey),
                            WeatherCondition.fromXiaomi(w?.to, locationKey),
                        ),
                        profile = listOf(
                            WeatherCondition.xiaomiProfile(w?.from, locationKey),
                            WeatherCondition.xiaomiProfile(w?.to, locationKey),
                        ).maxByOrNull { profile -> profile.condition.significanceRank },
                        weatherText = WeatherCondition.turnPhrase(w?.from, w?.to, locationKey),
                        windSpeed = listOfNotNull(
                            dailyWindSpeed?.getOrNull(i)?.from?.toDoubleOrNull(),
                            dailyWindSpeed?.getOrNull(i)?.to?.toDoubleOrNull(),
                        ).maxOrNull(),
                        windDirectionDeg = meanDirectionDeg(
                            dailyWindDirection?.getOrNull(i)?.from,
                            dailyWindDirection?.getOrNull(i)?.to,
                        ),
                        precipProbability = normalizeProviderProbability(dailyPrecip?.getOrNull(i)),
                        sunrise = formatClock(sun?.from),
                        sunset = formatClock(sun?.to),
                        moonPhase = dailyMoon?.getOrNull(i),
                        aqi = dailyAqi?.getOrNull(i),
                    )
                )
            }
        }
    }

    internal fun mapXiaomiToWeatherData(
        r: XiaomiForecastResult,
        locationKey: String? = null,
    ): WeatherData {
        val currentCodeKey = r.weatherCodeKey("current", locationKey)
        val hourlyCodeKey = r.weatherCodeKey("hourly", locationKey)
        val dailyCodeKey = r.weatherCodeKey("daily", locationKey)
        val yesterdayCodeKey = r.weatherCodeKey("yesterday", dailyCodeKey)
        val indexValues = r.indices?.indices.orEmpty()
            .mapNotNull { item ->
                val key = item.type?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                val value = item.value?.trim()?.toDoubleOrNull()?.takeIf(Double::isFinite)
                if (key == null || value == null) null else key to value
            }
            .toMap()
        val current = r.current?.let { cur ->
            val profile = WeatherCondition.xiaomiProfile(cur.weather, currentCodeKey)
            CurrentWeather(
                temperature = cur.temperature?.value?.toDoubleOrNull(),
                // 指数值仅作同一份小米响应内的缺值补充，绝不覆盖实况对象已有字段。
                feelsLike = cur.feelsLike?.value?.toDoubleOrNull() ?: indexValues["feelslike"],
                condition = profile.condition,
                weatherText = WeatherCondition.xiaomiLabel(cur.weather, currentCodeKey),
                humidity = cur.humidity?.value?.toDoubleOrNull()?.let { value ->
                    if (cur.humidity.unit?.trim() in setOf("%", "％")) value else pct(value)
                } ?: indexValues["humidity"]?.takeIf { it in 0.0..100.0 },
                // 小米风速带 unit 字段：km/h 透传，m/s 换算（v0.0.1）
                windSpeed = xiaomiWindKmh(cur.wind?.speed),
                windDirectionDeg = cur.wind?.direction?.value?.toDoubleOrNull(),
                pressure = xiaomiPressureHpa(cur.pressure)
                    ?: indexValues["pressure"]?.takeIf { it in 250.0..1_100.0 },
                uvIndex = cur.uvIndex?.toIntOrNull()
                    ?: indexValues["uvindex"]?.let { Math.round(it).toInt() },
                visibility = xiaomiDistanceKm(cur.visibility),
                profile = profile,
            )
        }

        val hourlyWind = r.forecastHourly?.wind?.value
        val hourlyAqi = r.forecastHourly?.aqi?.value
        val hourly = buildList {
            val temps = r.forecastHourly?.temperature?.value
            val codes = r.forecastHourly?.weather?.value
            val pubRaw = r.forecastHourly?.temperature?.pubTime ?: r.forecastHourly?.pubTime
            val start = parseTimeMillis(pubRaw).takeIf { it != 0L }
            val hourOffset = offsetSeconds(pubRaw)
            val n = minOf(temps?.size ?: 0, codes?.size ?: 0, 24)
            for (i in 0 until n) {
                val profile = WeatherCondition.xiaomiProfile(codes?.getOrNull(i)?.toString(), hourlyCodeKey)
                val wind = hourlyWind?.getOrNull(i)
                val explicitTime = parseTimeMillis(wind?.datetime).takeIf { it != 0L }
                val time = explicitTime ?: start?.let { xiaomiHourlyMillis(it, i, hourOffset) } ?: continue
                add(
                    HourlyWeather(
                        // 风数组自带逐点时间时以源时间为准；缺失才按发布时间顺推，避免跨小时错配。
                        timeMillis = time,
                        temperature = temps?.getOrNull(i)?.toDouble(),
                        condition = profile.condition,
                        windSpeed = wind?.speed?.toDoubleOrNull(),
                        windDirectionDeg = wind?.direction?.toDoubleOrNull(),
                        aqi = hourlyAqi?.getOrNull(i),
                        profile = profile,
                    )
                )
            }
        }

        val cityOffset = listOf(r.current?.pubTime, r.forecastDaily?.pubTime, r.forecastHourly?.pubTime)
            .firstNotNullOfOrNull(::offsetSeconds) ?: r.forecastDaily?.sunRiseSet?.value.orEmpty()
            .firstNotNullOfOrNull { offsetSeconds(it.from) ?: offsetSeconds(it.to) }
        val daily = mapXiaomiDaily(r, dailyCodeKey, cityOffset)

        val aqi = r.aqi?.let { a ->
            AqiInfo(
                value = a.aqi?.toIntOrNull(),
                level = aqiLevel(a.aqi?.toIntOrNull()),
                standard = "中国",
                primary = a.primary,
                pm25 = a.pm25,
                pm10 = a.pm10,
                o3 = a.o3,
                no2 = a.no2,
                so2 = a.so2,
                co = a.co,
                pollutantUnits = CHINA_POLLUTANT_UNITS,
                suggest = a.suggest, // v0.0.4：小米健康建议接入 AQI 卡
            )
        }

        val alerts = r.alerts?.map { a ->
            AlertInfo(
                title = a.title ?: "",
                detail = a.detail,
                level = a.level,
                pubTime = a.pubTime,
                severity = alertLevelOf(a.level),
                type = a.type,
            )
        } ?: emptyList()

        return WeatherData(
            current = current,
            hourly = hourly,
            daily = daily,
            aqi = aqi,
            alerts = alerts,
            // 首页“更新”反映源数据时刻，不把刚下载到的旧响应伪装成刚刚观测。
            updateTime = xiaomiUpdateMillis(r, System.currentTimeMillis()),
            moduleEvidence = buildMap {
                fun add(key: String, raw: String?) { put(key, com.zhisheng.weather.model.WeatherModuleEvidence(
                    "XIAOMI", parseTimeMillis(raw).takeIf { it > 0L })) }
                if (current != null) add("current", r.current?.pubTime)
                if (aqi != null) add("air", r.aqi?.pubTime)
            },
            rainNowcast = xiaomiNowcast(r.minutely),
            // v0.0.6：小米 precipitation.value 为约 120 个逐分钟点；此前只接了文案和雨区距离
            rainMinutes = xiaomiMinuteSeries(r.minutely?.precipitation),
            rainMeta = r.minutely?.precipitation?.takeIf { !it.value.isNullOrEmpty() }?.let { precip ->
                RainMeta(
                    source = "XIAOMI",
                    intervalMinutes = 1,
                    updateTime = parseTimeMillis(precip.pubTime).takeIf { t -> t != 0L },
                )
            },
            // v0.0.4：小米 kmNum（雨区距离）接入，分钟降水卡下方展示
            rainDistanceKm = r.minutely?.precipitation?.kmNum?.toDoubleOrNull(),
            carWashOk = xiaomiSuitability(r.indices, "carWash"),
            sportsOk = xiaomiSuitability(r.indices, "sports"),
            extraIndices = xiaomiLifeIndices(r.indices),
            yesterday = r.yesterday?.let {
                val startCondition = WeatherCondition.fromXiaomi(it.weatherStart, yesterdayCodeKey)
                val endCondition = WeatherCondition.fromXiaomi(it.weatherEnd, yesterdayCodeKey)
                YesterdayInfo(
                    high = it.tempMax?.toDoubleOrNull(),
                    low = it.tempMin?.toDoubleOrNull(),
                    aqi = it.aqi?.toIntOrNull(),
                    condition = WeatherCondition.moreSignificant(startCondition, endCondition),
                    dateMillis = parseTimeMillis(it.date).takeIf { value -> value != 0L },
                    weatherStart = startCondition,
                    weatherEnd = endCondition,
                    sunrise = formatClock(it.sunRise),
                    sunset = formatClock(it.sunSet),
                    windDirectionStartDeg = it.windDircStart?.toDoubleOrNull(),
                    windDirectionEndDeg = it.windDircEnd?.toDoubleOrNull(),
                    windSpeedStart = it.windSpeedStart?.toDoubleOrNull(),
                    windSpeedEnd = it.windSpeedEnd?.toDoubleOrNull(),
                )
            },
            typhoons = r.typhoon?.mapNotNull { t ->
                if (t.typhoonCname.isNullOrEmpty()) null
                else TyphoonInfo(
                    name = t.typhoonCname,
                    ename = t.typhoonEname,
                    type = t.typhoonType,
                    windSpeed = t.centWindSpeed,
                    id = t.typhoonCode,
                    source = "XIAOMI",
                    latitude = t.lat,
                    longitude = t.lon,
                )
            } ?: emptyList(),
            dataSource = "XIAOMI",
            blockSources = mapOf("current" to "XIAOMI", "hourly" to "XIAOMI", "daily" to "XIAOMI", "minutely" to "XIAOMI") +
                if (r.alerts != null) mapOf("alerts" to "XIAOMI") else emptyMap(),
            utcOffsetSeconds = cityOffset,
        )
    }

    // 风向方位（度数 → 中文）
    fun windDirection(deg: Double?): String? {
        if (deg == null || !deg.isFinite()) return null
        val dirs = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
        // 容忍数据源偶发返回负角度或超过 360°，避免数组下标越界拖垮天气详情页。
        val normalized = ((deg % 360.0) + 360.0) % 360.0
        val idx = (((normalized + 22.5) / 45.0).toInt()) % 8
        return dirs[idx]
    }

    private fun xiaomiNowcast(minutely: XiaomiMinutely?): String? {
        val precip = minutely?.precipitation
        val prob = minutely?.probability
        return listOf(
            precip?.shortDescription,
            precip?.description,
            prob?.probabilityDescV2,
            prob?.probabilityDesc,
            normalizedProbabilityText(prob?.maxProbability),
            normalizedProbabilityText(precip?.probability),
            precip?.headDescription,
        ).firstOrNull { !it.isNullOrBlank() }
            ?.let { fillXiaomiDistancePlaceholder(it, precip?.kmNum) }
    }

    /**
     * 小米短临文案偶尔返回 printf 模板（例如“降水在 %d 公里外”），距离另放在 kmNum。
     * 不能把未替换模板直接交给主界面；距离缺失时去掉坏占位，保留可读的天气结论。
     */
    internal fun fillXiaomiDistancePlaceholder(text: String, kmNum: String?): String {
        if (!text.contains(Regex("%(?:\\d+\\$)?[dfs]"))) return text
        val distance = kmNum?.toDoubleOrNull()?.let { value ->
            if (value % 1.0 == 0.0) value.toInt().toString()
            else "%.1f".format(java.util.Locale.ROOT, value)
        }
        return if (distance != null) {
            text.replace(Regex("%(?:\\d+\\$)?[dfs]"), distance)
        } else {
            text.replace(Regex("\\s*%(?:\\d+\\$)?[dfs]\\s*公里外"), "附近")
                .replace(Regex("%(?:\\d+\\$)?[dfs]"), "")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
        }
    }

    internal fun qweatherMinuteSeries(response: QwMinutely?): List<MinutePrecip> =
        response?.minutely?.takeIf { response.code == "200" }?.mapNotNull { sample ->
            val time = parseTimeMillis(sample.fxTime).takeIf { it > 0L } ?: return@mapNotNull null
            val mm = sample.precip?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                ?: return@mapNotNull null
            // QWeather's five-minute accumulated millimetres become mm/h, with gaps left intact.
            val rate = (mm * 12.0).toFloat().takeIf(Float::isFinite) ?: return@mapNotNull null
            MinutePrecip(time, rate,
                if (sample.type.equals("snow", true)) PrecipitationPhase.SNOW else PrecipitationPhase.RAIN)
        }.orEmpty()

    private fun xiaomiMinuteSeries(precip: XiaomiMinutelyPrecip?): List<MinutePrecip> {
        val values = precip?.value?.map { it.toFloat() }.orEmpty()
        if (values.isEmpty()) return emptyList()
        val start = parseTimeMillis(precip?.pubTime).takeIf { it != 0L }
            ?: System.currentTimeMillis()
        val phase = WeatherCondition.xiaomiProfile(precip?.weather?.toString(), null).phase
            .takeUnless { it == PrecipitationPhase.NONE }
            ?: PrecipitationPhase.RAIN
        return Nowcast.minuteSeries(values, start, phase = phase)
    }

    private fun normalizedProbabilityText(raw: String?): String? {
        val probabilities = raw?.split(Regex("[\\s,，/]+"))
            ?.mapNotNull(::normalizeProviderProbability)
            .orEmpty()
        val maximum = probabilities.maxOrNull() ?: return null
        return "未来2小时降水概率 $maximum%"
    }

    private fun normalizedProbabilityText(raw: List<Double>?): String? {
        val maximum = raw.orEmpty()
            .mapNotNull { normalizeProviderProbability(it.toString()) }
            .maxOrNull() ?: return null
        return "未来2小时降水概率 $maximum%"
    }

    internal fun meanDirectionDeg(from: String?, to: String?): Double? {
        val values = listOfNotNull(
            from?.toDoubleOrNull()?.takeIf(Double::isFinite),
            to?.toDoubleOrNull()?.takeIf(Double::isFinite),
        )
        if (values.isEmpty()) return null
        if (values.size == 1) return ((values.first() % 360.0) + 360.0) % 360.0
        val radians = values.map { Math.toRadians(((it % 360.0) + 360.0) % 360.0) }
        val x = radians.sumOf(Math::cos)
        val y = radians.sumOf(Math::sin)
        if (kotlin.math.abs(x) < 1e-9 && kotlin.math.abs(y) < 1e-9) return values.first()
        return ((Math.toDegrees(kotlin.math.atan2(y, x)) % 360.0) + 360.0) % 360.0
    }

    // 时刻（HH:mm）
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private fun formatClock(s: String?): String? {
        if (s.isNullOrEmpty()) return null
        return try {
            OffsetDateTime.parse(s).format(clockFmt)
        } catch (_: Exception) {
            null
        }
    }

    fun aqiLevel(value: Int?): String? = when {
        value == null -> null
        value <= 50 -> "优"
        value <= 100 -> "良"
        value <= 150 -> "轻度污染"
        value <= 200 -> "中度污染"
        value <= 300 -> "重度污染"
        else -> "严重污染"
    }

    // Open-Meteo 给的是 US AQI，不能套国标 HJ633 的「轻度污染」分段。
    fun usAqiLevel(value: Int?): String? = when {
        value == null -> null
        value <= 50 -> "优"
        value <= 100 -> "良"
        value <= 150 -> "对敏感人群不健康"
        value <= 200 -> "不健康"
        value <= 300 -> "非常不健康"
        else -> "有害"
    }

    internal fun qweatherCurrentPrecipRate(precip: QwPrecip?): Double? =
        // amount 是当前统计时段的累计量，不能冒充 mm/h。只有接口明确返回
        // intensity 时才展示实时雨强；缺失时交给天气现象和分钟序列表达降水。
        precipToMm(precip?.intensity)

    internal fun qweatherDailyCondition(day: QwDay): WeatherCondition {
        val daytime = WeatherCondition.fromQwCode(day.daytime?.condition?.code)
        val nighttime = WeatherCondition.fromQwCode(day.nighttime?.condition?.code)
        return WeatherCondition.moreSignificant(daytime, nighttime)
    }

    internal fun qweatherDailyText(day: QwDay): String? {
        val daytime = day.daytime?.condition?.text?.trim()?.takeIf { it.isNotEmpty() }
        val nighttime = day.nighttime?.condition?.text?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            daytime == null -> nighttime
            nighttime == null || nighttime == daytime -> daytime
            else -> "${daytime}转${nighttime}"
        }
    }

    internal fun qweatherDailyProbability(day: QwDay): Int? = listOfNotNull(
        normalizeQwProbability(day.daytime?.precipitation?.probability),
        normalizeQwProbability(day.nighttime?.precipitation?.probability),
    ).maxOrNull()

    internal fun qweatherDailyPrecipMm(day: QwDay): Double? {
        val periods = listOfNotNull(
            precipToMm(day.daytime?.precipitation?.amount),
            precipToMm(day.nighttime?.precipitation?.amount),
        )
        return periods.takeIf { it.isNotEmpty() }?.sum()
    }

    internal fun preferredAirIndex(indexes: List<QwAirIndex>): QwAirIndex? {
        fun rank(code: String?): Int {
            val c = code?.lowercase().orEmpty()
            return when {
                c == "cn-mee" -> 0
                c == "cn-mee-1h" -> 1
                c == "qaqi" -> 3
                c.isBlank() -> 4
                else -> 2 // 其他国家和地区的本地 AQI（us-epa、eu-eea、jp-moe 等）
            }
        }
        return indexes.minByOrNull { rank(it.code) }
    }

    // 小米逐日 pubTime 经常是 22:00/07:00 这类发布时间，不是当天 0 点。
    // 先折到城市本地日历日再按天累加，避免「今天」跳到第二天、月相时刻偏几小时。
    internal fun xiaomiDailyDateMillis(
        pubTimeMillis: Long,
        dayIndex: Int,
        utcOffsetSeconds: Int?,
    ): Long {
        val zone = cityZone(utcOffsetSeconds)
        return java.time.Instant.ofEpochMilli(pubTimeMillis).atZone(zone).toLocalDate()
            .plusDays(dayIndex.toLong())
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    }

    internal fun xiaomiHourlyMillis(
        pubTimeMillis: Long,
        hourIndex: Int,
        utcOffsetSeconds: Int?,
    ): Long {
        val zone = cityZone(utcOffsetSeconds)
        return java.time.Instant.ofEpochMilli(pubTimeMillis).atZone(zone)
            .withMinute(0).withSecond(0).withNano(0)
            .plusHours(hourIndex.toLong())
            .toInstant()
            .toEpochMilli()
    }

    internal fun userFacingFetchError(sourceLabel: String): String =
        "${sourceLabel}暂时无法获取，请检查网络后重试"

    internal fun precipToMm(v: QwVal?): Double? {
        val n = v?.value ?: return null
        if (!n.isFinite() || n < 0.0) return null
        return when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "cm", "cm/h" -> n * 10.0
            "in", "inch", "in/h", "inch/h" -> n * 25.4
            "mm", "mm/h", null, "" -> n
            else -> null
        }
    }

    internal fun normalizeProviderProbability(raw: String?): Int? {
        val text = raw?.trim() ?: return null
        val explicitPercent = text.endsWith("%")
        val value = text.removeSuffix("%").trim().toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < 0.0) return null
        val percent = if (!explicitPercent && value <= 1.0) value * 100.0 else value
        return Math.round(percent).toInt().takeIf { it in 0..100 }
    }

    internal fun xiaomiWindKmh(v: XiaomiUnitValue?): Double? {
        val n = v?.value?.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null
        return when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "m/s", "mps" -> n * 3.6
            "mph", "mi/h" -> n * 1.609344
            "kn", "kt", "knot", "knots" -> n * 1.852
            "km/h", "kmh", "kph", null, "" -> n
            else -> null
        }
    }

    internal fun xiaomiPressureHpa(v: XiaomiUnitValue?): Double? {
        val n = v?.value?.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null
        return when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "pa" -> n / 100.0
            "kpa" -> n * 10.0
            "inhg" -> n * 33.8638866667
            "hpa", "mb", "mbar", null, "" -> n
            else -> null
        }
    }

    internal fun xiaomiDistanceKm(v: XiaomiUnitValue?): Double? {
        val n = v?.value?.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null
        return when (v.unit?.trim()?.lowercase()?.replace(" ", "")) {
            "m", "meter", "metre" -> n / 1_000.0
            "mi", "mile", "miles" -> n * 1.609344
            "km", null, "" -> n
            else -> null
        }
    }

    internal fun xiaomiUpdateMillis(r: XiaomiForecastResult, fetchedAt: Long): Long? =
        parseTimeMillis(r.current?.pubTime).takeIf { it > 0L && it <= fetchedAt + 300_000L }

    private val formatter: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    // 当日 0 点（系统时区）：小米源 pubTime 解析失败时的日期兜底基准
    private fun todayStartMillis(): Long =
        java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    private fun parseTimeMillis(s: String?): Long {
        if (s.isNullOrEmpty()) return 0L
        return try {
            OffsetDateTime.parse(s, formatter).toInstant().toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    private fun offsetSeconds(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(s, formatter).offset.totalSeconds
        } catch (_: Exception) {
            null
        }
    }
}
