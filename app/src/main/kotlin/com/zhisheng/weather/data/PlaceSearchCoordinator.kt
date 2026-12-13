package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.CoordinateKind
import com.zhisheng.weather.model.resolvedRegionCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import java.io.IOException

internal enum class PlaceFailure { UNAVAILABLE, TIMEOUT, AUTH, QUOTA, INVALID_SAMPLE, STALE_SAMPLE, CONFIG_CHANGED }
internal class PlaceServiceException(val failure: PlaceFailure, val retryAfterMillis: Long? = null) :
    IOException("Place service: ${failure.name}")
internal data class PlaceSearchOutcome(val cities: List<City>, val failure: PlaceFailure? = null)

internal data class PlaceSearchUpdate(
    val results: List<City> = emptyList(), val searching: Boolean = false, val failure: PlaceFailure? = null,
)

/** Local results stay selectable while independent city and address lookups finish. */
internal fun placeSearchUpdates(
    query: String,
    localSearch: suspend (String) -> List<City>,
    submitted: Boolean,
    online: suspend (String) -> List<suspend () -> PlaceSearchOutcome>,
): Flow<PlaceSearchUpdate> = flow {
    val term = query.trim().take(120)
    val normalized = normalizePlaceTerm(term)
    if (normalized.isEmpty()) {
        emit(PlaceSearchUpdate())
        return@flow
    }
    val local = mergePlaceSearchResults(localSearch(term), emptyList(), term)
    emit(PlaceSearchUpdate(local, searching = submitted))
    if (!submitted) return@flow
    val sources = try {
        online(term)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        emit(PlaceSearchUpdate(local, failure = (error as? PlaceServiceException)?.failure ?: PlaceFailure.UNAVAILABLE))
        return@flow
    }
    if (sources.isEmpty()) {
        emit(PlaceSearchUpdate(local))
        return@flow
    }

    val completed = arrayOfNulls<PlaceSearchOutcome>(sources.size)
    val streams = sources.mapIndexed { index, lookup ->
        flow {
            val outcome = try {
                lookup()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                PlaceSearchOutcome(emptyList(), (error as? PlaceServiceException)?.failure ?: PlaceFailure.UNAVAILABLE)
            }
            emit(index to outcome)
        }
    }
    merge(*streams.toTypedArray()).collect { (index, outcome) ->
        completed[index] = outcome
        val outcomes = completed.filterNotNull()
        if (outcomes.any { it.failure == PlaceFailure.CONFIG_CHANGED }) {
            emit(PlaceSearchUpdate(local, failure = PlaceFailure.CONFIG_CHANGED))
        } else {
            val remote = outcomes.flatMap { it.cities }
            val pending = outcomes.size < sources.size
            val failure = if (!pending && remote.isEmpty()) outcomes.firstNotNullOfOrNull { it.failure } else null
            emit(PlaceSearchUpdate(mergePlaceSearchResults(local, remote, term), pending, failure))
        }
    }
}

private fun adminSearchName(name: String): String =
    normalizePlaceTerm(name).removeSuffix("市")

private fun placeSearchRank(city: City, term: String, words: List<String>): Int {
    val labels = (city.street?.split('·') ?: listOf(city.name)).map(::normalizePlaceTerm)
    // The global service localizes display labels. Its leading London/UK result can be
    // displayed as 倫敦 while smaller namesakes are still spelled London.
    if (term.all { it in 'a'..'z' } &&
        (city.locationKey.startsWith("om:") || city.addressSource == "geonames")) return 2
    val parent = normalizePlaceTerm(city.affiliation)
    return when {
        term in labels || (city.street.isNullOrBlank() && adminSearchName(city.name) == term) -> 0
        words.size > 1 && cityMatchesSearchArea(city, words.dropLast(1)) && labels.any { it.startsWith(words.last()) } -> 1
        labels.any { it.isNotEmpty() && term.endsWith(it) && parent.contains(term.removeSuffix(it)) } -> 1
        labels.any { it.startsWith(term) } -> 2
        labels.any { it.contains(term) } -> 3
        else -> 4 // Pinyin, historical aliases and localized provider matches keep their own ordering.
    }
}

internal fun cityMatchesSearchArea(city: City, areas: List<String>): Boolean {
    fun normalized(value: String): String = value.trim().removeSuffix("特别行政区")
        .removeSuffix("壮族自治区").removeSuffix("回族自治区").removeSuffix("维吾尔自治区")
        .removeSuffix("自治区").removeSuffix("省").removeSuffix("市")
    val parts = (city.affiliation.split('·', ',', '，', ' ') + city.name).map(::normalized)
    return areas.all { area -> normalized(area) in parts }
}

/** One budget for the entire chain. Cancellation is never a reason to try another provider. */
internal suspend fun coordinatePlaceSearch(
    providers: List<suspend () -> List<City>>,
    totalMillis: Long = 8_000,
    providerMillis: Long = 4_000,
    isCurrent: suspend () -> Boolean = { true },
): PlaceSearchOutcome {
    val deadline = System.nanoTime() + totalMillis.coerceIn(1, 30_000) * 1_000_000
    var sawEmpty = false
    var failure = PlaceFailure.UNAVAILABLE
    for (provider in providers) {
        if (!isCurrent()) return PlaceSearchOutcome(emptyList(), PlaceFailure.CONFIG_CHANGED)
        val remaining = (deadline - System.nanoTime()) / 1_000_000
        if (remaining <= 0) { failure = PlaceFailure.TIMEOUT; break }
        try {
            val result = withTimeoutOrNull(minOf(providerMillis.coerceAtLeast(1), remaining)) { provider() }
            if (!isCurrent()) return PlaceSearchOutcome(emptyList(), PlaceFailure.CONFIG_CHANGED)
            if (result == null) failure = PlaceFailure.TIMEOUT
            else {
                val valid = result.filter { validSearchCoordinates(it.latitude, it.longitude) && it.name.isNotBlank() }
                if (valid.isNotEmpty()) return PlaceSearchOutcome(valid)
                sawEmpty = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: PlaceServiceException) {
            failure = error.failure
        } catch (_: Exception) {
            failure = PlaceFailure.UNAVAILABLE
        }
    }
    return PlaceSearchOutcome(emptyList(), if (sawEmpty) null else failure)
}

internal fun mergePlaceSearchResults(local: List<City>, online: List<City>, query: String = ""): List<City> {
    val result = mutableListOf<City>()
    fun administrative(city: City) = city.coordinateKind == CoordinateKind.ADMINISTRATIVE ||
        (!city.isPreciseLocation && city.street.isNullOrBlank())
    fun region(city: City) = city.affiliation.split('·', ',', '，').map { adminSearchName(it).removeSuffix("省") }
        .filter { it.isNotEmpty() && it != "中国" && it != adminSearchName(city.name) }.toSet()
    fun sameArea(first: City, second: City): Boolean {
        if (!administrative(first) || !administrative(second) || adminSearchName(first.name) != adminSearchName(second.name)) return false
        val a = first.resolvedRegionCode()
        val b = second.resolvedRegionCode()
        if (a != null && b != null && a != b) return false
        val firstRegion = region(first)
        val secondRegion = region(second)
        if (firstRegion.isNotEmpty() && secondRegion.isNotEmpty() && firstRegion != secondRegion) return false
        val km = distanceKm(first.latitude, first.longitude, second.latitude, second.longitude)
        if (km <= 5.0) return true
        if (a == "CN" && b == "CN" && adminSearchName(first.name) in setOf("北京", "上海", "天津", "重庆")) return km <= 100.0
        return firstRegion.isNotEmpty() && firstRegion == secondRegion && km <= 100.0 &&
            first.coordinateKind == CoordinateKind.ADMINISTRATIVE && second.coordinateKind == CoordinateKind.ADMINISTRATIVE
    }
    for (city in local + online) {
        if (result.none { it.locationKey == city.locationKey || sameArea(it, city) }) result += city
    }
    val term = normalizePlaceTerm(query)
    val words = query.trim().split(Regex("\\s+")).map(::normalizePlaceTerm).filter(String::isNotEmpty)
    return (if (term.isEmpty()) result else result.sortedBy { placeSearchRank(it, term, words) }).take(60)
}

internal fun amapFailure(code: String?): PlaceFailure = when (code) {
    "10001", "10002", "10005", "10006", "10007", "10008", "10009", "10012", "10013" -> PlaceFailure.AUTH
    "10003", "10004", "10010", "10014", "10019", "10020", "10021", "10044", "10045" -> PlaceFailure.QUOTA
    else -> PlaceFailure.UNAVAILABLE
}

/** Baidu web-service status codes (status 200 is an invalid AK, not HTTP success). */
internal fun baiduFailure(code: Int?): PlaceFailure = when (code) {
    3, 5, 9, 101, 200, 201, 202, 203, 210, 211, 220, 230, 240, 250, 251, 252 -> PlaceFailure.AUTH
    4, 301, 302, 401 -> PlaceFailure.QUOTA
    else -> PlaceFailure.UNAVAILABLE
}

/** Equality is used only in memory; credentials never appear in toString or telemetry. */
internal data class PlaceCredentials(val amap: String = "", val baidu: String = "", val qweatherEnabled: Boolean = false, val revision: Long = 0,
    val sharedPlace: SharedPlaceConfiguration = SharedPlaceConfiguration()) {
    override fun toString() = "PlaceCredentials(redacted)"
}

/** Unlike the reminder context, this revision is unaffected by moving the location slot. */
internal object PlaceConfigurationRevision {
    private val value = java.util.concurrent.atomic.AtomicLong()
    fun current(): Long = value.get()
    fun changed() { value.incrementAndGet() }
}

internal suspend fun currentPlaceCredentials(): PlaceCredentials {
    repeat(3) {
        val context = reminderDeliveryGate.contextVersion() ?: throw PlaceServiceException(PlaceFailure.CONFIG_CHANGED)
        val revision = PlaceConfigurationRevision.current()
        val enabled = SettingsRepository.developerMode.first()
        val shared = SecretStore.sharedPlaceFlow.first()
        val snapshot = if (!enabled) PlaceCredentials(revision = revision, sharedPlace = shared) else PlaceCredentials(
            SecretStore.currentAmap().webServiceKey,
            SecretStore.currentBaidu().webServiceAk,
            SettingsRepository.qweatherUnlocked(), revision, shared)
        if (reminderDeliveryGate.contextVersion() == context && PlaceConfigurationRevision.current() == revision) return snapshot
    }
    throw PlaceServiceException(PlaceFailure.CONFIG_CHANGED)
}
