package com.zhisheng.weather.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.zhisheng.weather.model.City
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// 定位（v0.0.2）——严格可选：
// · 权限由 UI 主动申请；用户启用定位后，前台自动复核及当前位置刷新可请求位置
// · 只用系统 LocationManager / Geocoder，不引入 Google Play 服务
// · 支持 COARSE；首次定位、街道级或用户主动 GPS 重试可同时请求 FINE
// · 不申请后台位置；精确权限或街道反查不可用时自动降级到城市级
object LocationSource {

    const val PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION
    const val PRECISE_PERMISSION = Manifest.permission.ACCESS_FINE_LOCATION

    enum class StreetStatus {
        NOT_REQUESTED,
        RESOLVED,
        APPROXIMATE_PERMISSION,
        INSUFFICIENT_ACCURACY,
        UNAVAILABLE,
    }

    data class MovementCheck(val waitMillis: Long, val minimumSampleMillis: Long?)

    sealed interface Result {
        data class Ok(val city: City, val streetStatus: StreetStatus, val accuracyMeters: Float?, val fixAgeSeconds: Long, val configurationRevision: Long = 0, val usingRecentApproximateFix: Boolean = false,
            val addressMessage: String? = null, val confirmation: MovementCheck? = null, val orderedMeasurement: Boolean = false) : Result
        data class Failed(val message: String) : Result
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun hasPrecisePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PRECISE_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun requestedPermissions(precise: Boolean): Array<String> = if (precise) {
        arrayOf(PERMISSION, PRECISE_PERMISSION)
    } else {
        arrayOf(PERMISSION)
    }

    fun locationEnabledOnDevice(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return try {
            LocationManagerCompatIsEnabled(lm)
        } catch (_: Exception) {
            false
        }
    }

    private fun LocationManagerCompatIsEnabled(lm: LocationManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lm.isLocationEnabled
        else lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ||
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)

    private val labelCache = PlaceResolutionCache()

    private data class AddressReply(val city: City?, val message: String? = null, val confirmation: MovementCheck? = null)

    // Native coordinates become usable before the bounded address lookup starts.
    suspend fun locate(context: Context, minimumSharedSampleTime: Long = 0L, onCityLabel: suspend (Result.Ok) -> Unit = {},
        onCoordinatesReady: suspend (Result.Ok) -> Boolean = { true }): Result = coroutineScope {
        var earlyLabel: Deferred<AddressReply?>? = null
        try {
            if (!hasPermission(context)) { return@coroutineScope Result.Failed("未授予位置权限") }
            if (!locationEnabledOnDevice(context)) { return@coroutineScope Result.Failed("系统定位服务未开启") }
            // First-run consent/precision writes can overlap city initialization.
            // Wait for them instead of making the first explicit tap fail immediately.
            val sharedEnabled = SecretStore.sharedPlaceFlow.first().enabled
            val startVersion = reminderDeliveryGate.awaitContextVersion()
            if (!hasPermission(context)) return@coroutineScope Result.Failed("未授予位置权限")
            if (!locationEnabledOnDevice(context)) return@coroutineScope Result.Failed("系统定位服务未开启")
            val placeRevision = PlaceConfigurationRevision.current()
            val preciseRequested = SettingsRepository.preciseLocationEnabled.first()
            val preciseGranted = preciseRequested && hasPrecisePermission(context)
            fun result(fix: LocationFix, city: City, resolved: Boolean): Result.Ok {
                val granted = preciseGranted && hasPrecisePermission(context)
                val current = LocationFixPolicy.isCurrent(fix, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())
                val canStreet = granted && current && LocationFixPolicy.canResolveStreet(fix)
                return Result.Ok(city, when {
                    !preciseRequested -> StreetStatus.NOT_REQUESTED
                    !granted -> StreetStatus.APPROXIMATE_PERMISSION
                    !canStreet -> StreetStatus.INSUFFICIENT_ACCURACY
                    resolved -> StreetStatus.RESOLVED
                    else -> StreetStatus.UNAVAILABLE
                }, fix.accuracyMeters,
                    (LocationFixPolicy.ageMillis(fix, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos()) ?: 0) / 1_000,
                    configurationRevision = placeRevision, usingRecentApproximateFix = !current, orderedMeasurement = sharedEnabled)
            }
            var expectedContextVersion = startVersion
            suspend fun contextCurrent() = hasPermission(context) &&
                reminderDeliveryGate.contextVersion() == expectedContextVersion &&
                PlaceConfigurationRevision.current() == placeRevision &&
                SettingsRepository.preciseLocationEnabled.first() == preciseRequested &&
                (!preciseGranted || hasPrecisePermission(context))
            var firstFix: LocationFix? = null
            var accepted = true
            var initialResult: Result.Ok? = null
            suspend fun publishCoordinates(fix: LocationFix): Boolean {
                if (!contextCurrent()) return false
                val initial = result(fix, measuredLocationCity(fix, preciseGranted), false)
                initialResult = initial
                accepted = onCoordinatesReady(initial)
                // The caller's successful city transaction deliberately changes the
                // reminder context; retain that new boundary for the refinement phase.
                if (accepted) expectedContextVersion = reminderDeliveryGate.awaitContextVersion()
                return accepted
            }
            val acquisitionDeadline = android.os.SystemClock.elapsedRealtime() + 45_000L
            val loc = currentLocation(context, preferGps = preciseGranted, allowRecentCity = sharedEnabled,
                minimumSampleTime = if (sharedEnabled) minimumSharedSampleTime else 0L,
                onFirstFix = { fix ->
                    firstFix = fix
                    val committed = publishCoordinates(fix)
                    if (committed && preciseGranted && sharedEnabled &&
                        !LocationFixPolicy.canResolveStreet(fix) && fix.accuracyMeters != null) {
                        // If GPS takes time indoors, show the city as soon as the service identifies
                        // the first sample. A quick fine fix cancels this request before transmission.
                        earlyLabel = async {
                            delay(750)
                            try {
                                if (!contextCurrent()) return@async null
                                val credentials = currentPlaceCredentials()
                                val measured = measuredLocationCity(fix, preciseGranted)
                                val reply = resolveLabel(context, measured, false, credentials,
                                    LocationFixPolicy.ageMillis(fix, System.currentTimeMillis(),
                                        android.os.SystemClock.elapsedRealtimeNanos()) ?: Long.MAX_VALUE)
                                reply.city?.let { city ->
                                    if (contextCurrent() && currentPlaceCredentials() == credentials) {
                                        val labelled = applyResolvedLabel(measured, city, null, city.addressSource ?: "system")
                                        onCityLabel(result(fix, labelled, false))
                                    }
                                }
                                reply
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // An optional early label must never cancel the live GPS listeners.
                                null
                            }
                        }
                    }
                    committed
                })
                ?: run {
                    val prefix = "暂未取得位置。"
                    val next = if (!hasPrecisePermission(context)) "可允许精确位置后用 GPS 重试，或手动选择城市。"
                        else "请到窗边或室外重试，也可手动选择城市。"
                    return@coroutineScope Result.Failed(prefix + next)
                }
            if (!hasPermission(context)) return@coroutineScope Result.Failed("位置权限已关闭，已保留原地点")
            if (!contextCurrent()) return@coroutineScope Result.Failed("定位设置或权限已变化，请重新定位")
            if (!accepted) return@coroutineScope initialResult ?: result(loc, measuredLocationCity(loc, preciseGranted), false)
            // An improved sample is a new measurement, not a label on the first point.
            // Publish it through the same guarded transaction before resolving its street.
            if (loc != firstFix) {
                earlyLabel?.cancelAndJoin()
                earlyLabel = null
                if (!publishCoordinates(loc)) return@coroutineScope initialResult ?: Result.Failed("定位已取消")
            }
            suspend fun resolveSample(fix: LocationFix, previous: AddressReply? = null): Result {
                val granted = preciseGranted && hasPrecisePermission(context)
                fun current() = LocationFixPolicy.isCurrent(fix, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())
                val streets = granted && current() && LocationFixPolicy.canResolveStreet(fix)
                val measured = measuredLocationCity(fix, granted)
                val credentials = currentPlaceCredentials()
                val reply = previous ?: resolveLabel(context, measured, streets, credentials,
                    LocationFixPolicy.ageMillis(fix, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos()) ?: Long.MAX_VALUE)
                if (!contextCurrent() || currentPlaceCredentials() != credentials)
                    return Result.Failed("定位设置或权限已变化，已保留取得的坐标")
                val city = reply.city?.let {
                    applyResolvedLabel(measured, it, it.street.takeIf { streets && current() }, it.addressSource ?: "system")
                } ?: measured
                return result(fix, city, city.street != null).copy(addressMessage = reply.message, confirmation = reply.confirmation)
            }
            val first = resolveSample(loc, earlyLabel?.await())
            if (first !is Result.Ok || first.confirmation == null) return@coroutineScope first
            onCityLabel(first)
            // The server needs two independent samples at least 15 seconds apart, both by
            // observation and arrival time. One bounded foreground follow-up, never a replay.
            val remaining = acquisitionDeadline - android.os.SystemClock.elapsedRealtime()
            val check = first.confirmation
            if (remaining <= check.waitMillis) return@coroutineScope first
            val next = withTimeoutOrNull(remaining) {
                delay(check.waitMillis)
                if (!contextCurrent()) return@withTimeoutOrNull null
                currentLocation(context, preferGps = true, allowRecentCity = false,
                    minimumSampleTime = maxOf(loc.wallTimeMillis + 1, check.minimumSampleMillis ?: (loc.wallTimeMillis + check.waitMillis)), requireStreet = true,
                    onFirstFix = { true })
            } ?: return@coroutineScope first
            if (!contextCurrent() || !publishCoordinates(next)) return@coroutineScope first
            return@coroutineScope resolveSample(next)
        } finally {
            earlyLabel?.cancel()
        }
    }

    private suspend fun resolveLabel(context: Context, measured: City, streets: Boolean, credentials: PlaceCredentials,
        ageMillis: Long): AddressReply {
        val lat = measured.latitude
        val lon = measured.longitude
        val quality = PreciseAddressQuality(streets, measured.locationAccuracyMeters, ageMillis)
        val scopeSuffix = ":$streets:${quality.building}:${measured.locationAccuracyMeters}:${credentials.revision}"
        val administrativeLabels = mutableMapOf<String, City>()
        suspend fun cached(scope: String, request: suspend () -> City?): List<City> {
            labelCache.get(scope + scopeSuffix, lat, lon)?.let {
                administrativeLabels[scope] = it
                return if (streets && it.street == null) emptyList() else listOf(it)
            }
            return request()?.let { label ->
                val clean = label.copy(street = label.street.takeIf { streets })
                labelCache.put(scope + scopeSuffix, lat, lon, clean)
                administrativeLabels[scope] = clean
                if (streets && clean.street == null) emptyList() else listOf(clean)
            }.orEmpty()
        }
        val providers = mutableListOf<suspend () -> List<City>>()
        if (credentials.amap.isNotBlank()) providers += {
            cached("amap:" + credentials.amap) {
                val r = AmapApi.reverseStreetFromWgs84(credentials.amap, lat, lon, null, quality)
                if (!r.ok) throw PlaceServiceException(r.failure ?: amapFailure(r.infocode))
                preciseAddressCity(r.district, r.city, r.province, r.street, null, null, lat, lon, source = "amap")
            }
        }
        if (credentials.baidu.isNotBlank()) providers += {
            cached("baidu:" + credentials.baidu) {
                val r = BaiduApi.reverseStreetFromWgs84(credentials.baidu, lat, lon, quality)
                if (!r.ok) throw PlaceServiceException(PlaceFailure.UNAVAILABLE)
                preciseAddressCity(r.district, r.city, r.province, r.street, null, null, lat, lon, source = "baidu")
            }
        }
        providers += {
            cached("system") {
                if (!Geocoder.isPresent()) throw PlaceServiceException(PlaceFailure.UNAVAILABLE)
                val address = geocodeAddress(context, lat, lon) ?: return@cached null
                val label = preciseAddressCity(address.subAdminArea, address.locality, address.adminArea,
                    address.featureName, null, null, lat, lon, source = "system") ?: return@cached null
                label.copy(street = streetLabel(address.subLocality, address.thoroughfare,
                    address.locality, address.subAdminArea, label.name,
                    systemSiteLabel(quality, address.premises, address.featureName)))
            }
        }
        val outcome = coordinateLocationLabels(providers,
            totalMillis = 8_000,
            providerMillis = 6_000,
            isCurrent = { currentPlaceCredentials() == credentials })
        if (outcome.failure == PlaceFailure.CONFIG_CHANGED) return AddressReply(null)
        val label = outcome.cities.firstOrNull() ?: listOf("amap:" + credentials.amap, "baidu:" + credentials.baidu, "system")
            .firstNotNullOfOrNull { administrativeLabels[it] }
        val preferred = when {
            credentials.amap.isNotBlank() -> "amap"
            credentials.baidu.isNotBlank() -> "baidu"
            else -> null
        }
        val message = if (preferred != null && label?.addressSource != preferred) {
            val name = if (preferred == "amap") "高德" else "百度"
            val reason = when (outcome.preferredFailure) {
                PlaceFailure.AUTH -> "授权未通过"
                PlaceFailure.QUOTA -> "额度暂不可用"
                PlaceFailure.TIMEOUT -> "地址请求超时"
                PlaceFailure.UNAVAILABLE -> "地址服务暂不可用"
                else -> "未返回所需地址"
            }
            val fallback = when (label?.addressSource) { "amap" -> "已使用高德地址"; "baidu" -> "已使用百度地址";
                "zhisheng-amap" -> "已使用枳生天气地址"; "system" -> "已使用系统地址"; else -> "已保留定位坐标" }
            "$name$reason，$fallback"
        } else null
        android.util.Log.i("WeatherLocation", "address streets=$streets source=${label?.addressSource ?: "none"} " +
            "street=${label?.street != null} preferredFailure=${outcome.preferredFailure} failure=${outcome.failure}")
        return AddressReply(label, message)
    }

    @Suppress("MissingPermission")
    private suspend fun currentLocation(context: Context, preferGps: Boolean, allowRecentCity: Boolean,
        minimumSampleTime: Long = 0L, requireStreet: Boolean = false,
        onFirstFix: suspend (LocationFix) -> Boolean): LocationFix? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        // Race single-fix requests with bounded active wake-ups below; some ROMs
        // otherwise leave their location engine idle until another app uses it.
        val builtInPriority = if (preferGps) {
            listOf(FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        } else {
            listOf(LocationManager.NETWORK_PROVIDER, FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
        }
        // 部分国产 ROM 只把可工作的融合定位注册成自有 provider 名称。
        // 保留标准 provider 的优先级，同时纳入所有已启用、非 passive 的厂商 provider。
        val vendorProviders = runCatching { lm.allProviders }.getOrDefault(emptyList())
            .filterNot { it == LocationManager.PASSIVE_PROVIDER || it in builtInPriority }
        val providers = (builtInPriority + vendorProviders)
            .distinct()
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        fun eligible(fix: LocationFix) = fix.wallTimeMillis >= minimumSampleTime &&
            (!requireStreet || LocationFixPolicy.canResolveStreet(fix))
        fun readCached() = (providers + LocationManager.PASSIVE_PROVIDER).distinct().mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider)?.fix() }.getOrNull()?.takeIf(::eligible)
        }
        val executor = ContextCompat.getMainExecutor(context)
        val approximatePermission = !hasPrecisePermission(context)
        // Some AOSP/OEM implementations return null for getCurrentLocation while
        // their network/fused engine is idle. Actively wake every enabled source,
        // independently of GNSS, and stop all listeners as soon as one succeeds.
        val activeProviders = providers.filter {
            it != LocationManager.GPS_PROVIDER || !approximatePermission || Build.VERSION.SDK_INT >= 31
        }.map { provider -> object : LocationFixRequest {
            override fun isContinuous() = true
            override fun start(onResult: (LocationFix?) -> Unit): () -> Unit {
                val listener = object : androidx.core.location.LocationListenerCompat {
                    override fun onLocationChanged(location: Location) {
                        val value = location.fix()
                        val usable = LocationFixPolicy.acceptsCallback(value, System.currentTimeMillis(),
                            android.os.SystemClock.elapsedRealtimeNanos(), approximatePermission)
                        android.util.Log.i("WeatherLocation", "sample provider=$provider accuracyM=${value.accuracyMeters} " +
                            "ageMs=${LocationFixPolicy.ageMillis(value, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())} accepted=$usable")
                        if (usable && eligible(value)) onResult(value)
                    }
                    override fun onProviderDisabled(disabled: String) { if (disabled == provider) onResult(null) }
                }
                val request = nativeLocationRequest(provider, approximatePermission, preferGps)
                try { LocationManagerCompat.requestLocationUpdates(lm, provider, request, executor, listener) }
                catch (error: Exception) {
                    android.util.Log.w("WeatherLocation", "active request provider=$provider failed=${error.javaClass.simpleName}")
                    lm.removeUpdates(listener); throw error
                }
                return { lm.removeUpdates(listener) }
            }
        } }
        android.util.Log.i("WeatherLocation", "request approximate=$approximatePermission street=$preferGps providers=${providers.joinToString(",")}")
        val fix = acquireLocationFix(
            // Keep fast city-level one-shot results while active listeners refine precision.
            requests = providers.map { provider -> LocationFixRequest { onResult ->
                val cancellation = CancellationSignal()
                try {
                    LocationManagerCompat.getCurrentLocation(lm, provider, cancellation, executor) {
                        onResult(it?.fix()?.takeIf(::eligible))
                    }
                } catch (error: Exception) {
                    android.util.Log.w("WeatherLocation", "single request provider=$provider failed=${error.javaClass.simpleName}")
                    cancellation.cancel()
                    throw error
                }
                ({ cancellation.cancel() })
            } } + activeProviders,
            cached = readCached(),
            latestCached = ::readCached,
            approximate = approximatePermission,
            preferStreet = preferGps,
            nowMillis = System::currentTimeMillis,
            elapsedNanos = android.os.SystemClock::elapsedRealtimeNanos,
            minimumSampleMillis = minimumSampleTime,
            orderedSamples = allowRecentCity || requireStreet,
            timeoutMillis = 45_000L,
            onFirstFix = onFirstFix,
        ) ?: if (allowRecentCity) {
            // No live provider supplied a current sample. The endpoint also accepts
            // a real recent measurement for a city-only result, with its original age.
            recentSharedCityFix(readCached(), System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())
                ?.also { onFirstFix(it) }
        } else null
        android.util.Log.i("WeatherLocation", if (fix == null) "no usable fix" else
            "fix provider=${fix.provider} accuracyM=${fix.accuracyMeters} ageMs=${LocationFixPolicy.ageMillis(fix, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())} approximate=$approximatePermission")
        return fix
    }

    private fun Location.fix() = LocationFix(latitude, longitude, time, elapsedRealtimeNanos,
        accuracy.takeIf { hasAccuracy() && it.isFinite() && it > 0f }, provider = provider)

    private const val FUSED_PROVIDER = "fused"

    private suspend fun geocodeAddress(context: Context, lat: Double, lon: Double): Address? {
        val geocoder = Geocoder(context.applicationContext, Locale.SIMPLIFIED_CHINESE)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resumeWithException(PlaceServiceException(PlaceFailure.UNAVAILABLE))
                    }
                })
            }
        } else {
            geocoderCall(strict = true) {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
            }
        }
    }


}

/** 约 100 米量级的稳定地址键，抑制室内 GPS 漂移产生重复地址。 */
internal fun preciseLocationKey(lat: Double, lon: Double): String =
    String.format(Locale.US, "geo:%.3f,%.3f", lat, lon)

internal fun streetLabel(
    subLocality: String?,
    thoroughfare: String?,
    locality: String?,
    subAdminArea: String?,
    cityName: String?,
    site: String? = null,
): String? {
    val administrativeNames = setOf(cityName, locality, subAdminArea)
        .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
        .toSet()
    return listOf(subLocality, thoroughfare, site)
        .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
        .filterNot { it in administrativeNames }
        .distinct()
        .joinToString("·")
        .ifBlank { null }
}

private val systemSiteSuffix = Regex("(小区|住宅区|家属院|公寓|家园|工业园区?|产业园区?|科技园区?|厂区|工厂|公司|[一二三四五六七八九十0-9]+园)$")
internal fun systemSiteLabel(quality: PreciseAddressQuality, vararg names: String?): String? {
    if (!quality.building) return null
    return names.filterNotNull().map(String::trim).firstOrNull {
        it.length in 3..48 && systemSiteSuffix.containsMatchIn(it) && !it.contains("单元")
    }
}

/** Coordinates are enough for weather even when every reverse-geocoder is unavailable. */
internal fun coordinateLocation(lat: Double, lon: Double) = City(
    name = "当前位置", affiliation = "地址名称暂不可用", latitude = lat, longitude = lon,
    locationKey = preciseLocationKey(lat, lon),
)
