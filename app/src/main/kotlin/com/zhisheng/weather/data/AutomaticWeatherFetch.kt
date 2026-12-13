package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlin.coroutines.coroutineContext

/** Publishes usable weather before optional providers finish. The first current stays intact. */
internal suspend fun collectAutomaticWeather(
    city: City,
    branded: Boolean,
    fetchSource: suspend (SourcePref) -> WeatherData,
    fetchIndices: suspend () -> WeatherData?,
    onUpdate: (suspend (WeatherData) -> Unit)? = null,
    timeoutMs: Long = 12_000,
    supplementWindowMs: Long = 6_000,
    overseasHeadStartMs: Long = 1_000,
    xiaomiEnabled: Boolean = true,
): WeatherData {
    val overseas = city.placeRegion() == PlaceRegion.OVERSEAS
    val sources = if (overseas) listOfNotNull(SourcePref.OPEN_METEO, SourcePref.XIAOMI.takeIf { xiaomiEnabled }) else buildList {
        if (xiaomiEnabled) add(SourcePref.XIAOMI)
        add(SourcePref.NMC)
        if (branded) { add(SourcePref.WEATHERCN); add(SourcePref.TENCENT) }
        add(SourcePref.OPEN_METEO)
    }
    var currentSource: String? = null
    var published: WeatherData? = null
    fun combine(values: List<WeatherData?>): WeatherData {
        val candidates = values.take(sources.size).filterNotNull()
        val ordered = candidates.sortedBy { if (it.dataSource == currentSource) 0 else 1 }
        val now = System.currentTimeMillis()
        val combined = completeDailyForecast(WeatherQuality.combine(ordered, city, branded, now,
            preferredCurrentSource = currentSource), ordered, now)
        if (currentSource == null && WeatherQuality.usableCurrent(combined)) {
            currentSource = combined.blockSources["current"] ?: combined.moduleEvidence["current"]?.source ?: combined.dataSource
        }
        val indices = values.lastOrNull() ?: candidates.firstOrNull {
            it.dataSource == "WEATHERCN" && it.extraIndices.isNotEmpty()
        } ?: candidates.firstOrNull { it.dataSource == "TENCENT" && it.extraIndices.isNotEmpty() }
        return mergeAutomaticLifeIndices(combined, indices)
    }
    val requests = sources.map { source -> suspend {
        // Give domestic providers a head start, without serialising their failures. Known overseas
        // cities use the global source immediately and do not call domestic website indices.
        if (!overseas && source == SourcePref.OPEN_METEO) delay(overseasHeadStartMs)
        fetchSource(source)
    } } + listOf<suspend () -> WeatherData?>({ if (overseas || branded) null else fetchIndices() })
    val values = WeatherFetchBatch(requests, coroutineContext.job).collect(
        timeoutMs, settleAfterUsableMs = supplementWindowMs,
        onUpdate = { ready ->
            val result = combine(ready)
            if (WeatherQuality.usableCurrent(result) && result != published) {
                published = result
                onUpdate?.invoke(result)
            }
        },
    ) { WeatherQuality.usableCurrent(WeatherQuality.prepare(it)) }
    return combine(values)
}

internal const val DAILY_FORECAST_DAYS = 15

internal fun hasCompleteDailyForecast(data: WeatherData, now: Long): Boolean {
    val today = cityDate(now, data.utcOffsetSeconds)
    val dates = data.daily.map { cityDate(it.dateMillis, data.utcOffsetSeconds) }.toSet()
    return (0L until DAILY_FORECAST_DAYS.toLong()).all { today.plusDays(it) in dates }
}

/** Supplement actual local calendar dates without changing primary values or borrowing adjacent days. */
internal fun completeDailyForecast(base: WeatherData, donors: List<WeatherData>, now: Long): WeatherData {
    if (base.error != null || hasCompleteDailyForecast(base, now)) return base
    val offset = base.utcOffsetSeconds ?: return base
    val zone = java.time.ZoneOffset.ofTotalSeconds(offset)
    val today = cityDate(now, offset)
    val horizon = today..today.plusDays(DAILY_FORECAST_DAYS - 1L)
    val present = base.daily.map { cityDate(it.dateMillis, offset) }.toMutableSet()
    var result = base
    donors.filter { it.error == null }.forEach { donor ->
        val extra = donor.daily.groupBy { cityDate(it.dateMillis, donor.utcOffsetSeconds ?: offset) }.mapNotNull { (date, rows) ->
            val day = rows.singleOrNull() ?: return@mapNotNull null
            if (date !in horizon || !present.add(date)) null
            else day.copy(dateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli())
        }
        if (extra.isNotEmpty()) {
            val source = donor.blockSources["daily"] ?: donor.dataSource ?: "未知"
            val sources = combinedSources(result.blockSources["daily-supplement"], source)
            val evidence = result.moduleEvidence["forecast"] ?: donor.moduleEvidence["forecast"]
            result = result.copy(daily = (result.daily + extra).sortedBy { it.dateMillis },
                blockSources = result.blockSources + ("daily-supplement" to sources),
                moduleEvidence = result.moduleEvidence + listOfNotNull(evidence?.copy(source =
                    combinedSources(evidence.source, source))?.let { "forecast" to it }).toMap())
        }
    }
    return if (result == base) base else WeatherQuality.prepare(result, now)
}

/** Only life indices may enter through this donor; it can never replace weather or warnings. */
internal fun mergeAutomaticLifeIndices(base: WeatherData, donor: WeatherData?): WeatherData {
    if (donor == null || donor.error != null || donor.extraIndices.isEmpty()) return base
    fun key(item: LifeIndexExtra) = (LifeIndexMetric.fromEnglish(item.en)?.en
        ?: item.name.removeSuffix("指数").trim()) to item.date
    val indices = (donor.extraIndices + base.extraIndices).filter { it.category.isNotBlank() }.distinctBy(::key)
    val retained = base.extraIndices.any { old -> donor.extraIndices.none { key(it) == key(old) } }
    val sources = listOfNotNull(donor.dataSource, base.moduleEvidence["indices"]?.source.takeIf { retained })
        .distinct().joinToString(" + ")
    return base.copy(extraIndices = indices,
        carWashOk = donor.carWashOk ?: base.carWashOk, sportsOk = donor.sportsOk ?: base.sportsOk,
        blockSources = base.blockSources + ("indices" to sources),
        moduleEvidence = base.moduleEvidence + ("indices" to (donor.moduleEvidence["indices"]
            ?: WeatherModuleEvidence(sources)).copy(source = sources)))
}
