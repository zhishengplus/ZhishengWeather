package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal object AutomaticLifeIndices {
    suspend fun fetch(city: City): WeatherData? {
        if (city.placeRegion() == PlaceRegion.OVERSEAS) return null
        val weatherCn = bounded(3_000) { WeatherComCnApi.fetchIndices(city) }
        if (weatherCn != null && weatherCn.extraIndices.isNotEmpty()) return weatherCn
        val area = tencentPublicArea(city) ?: return null
        return bounded(2_500) { TencentWeatherApi.fetchIndices(area.first, area.second) }
    }

    private suspend fun bounded(ms: Long, request: suspend () -> WeatherData?): WeatherData? =
        try { withTimeoutOrNull(ms) { request() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
}

/** Date comes from the provider, never from the day we happened to download it. */
internal fun lifeIndexDate(raw: String?): String? = raw?.trim()?.let { value ->
    runCatching {
        if (value.length >= 10 && value[4] == '-') LocalDate.parse(value.take(10)).toString()
        else LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE).toString()
    }.getOrNull()
}

internal fun lifeIndicesData(source: String, indices: List<LifeIndexExtra>, date: String,
    scope: String, now: Long = System.currentTimeMillis()): WeatherData? {
    val today = cityDate(now, 28800)
    val validDate = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
    if (validDate !in today..today.plusDays(3)) return null
    val valid = indices.filter { it.category.isNotBlank() }.mapNotNull {
        val itemDate = runCatching { LocalDate.parse(it.date ?: date) }.getOrNull() ?: return@mapNotNull null
        if (itemDate !in today..today.plusDays(3)) null else it.copy(date = itemDate.toString(), source = source)
    }
    if (valid.isEmpty()) return null
    fun suitability(metric: LifeIndexMetric) = valid.firstOrNull { LifeIndexMetric.fromEnglish(it.en) == metric }
        ?.takeIf { it.date == today.toString() }?.category?.let(::hintToOk)
    return WeatherData(dataSource = source, extraIndices = valid,
        carWashOk = suitability(LifeIndexMetric.CAR_WASH), sportsOk = suitability(LifeIndexMetric.SPORTS),
        utcOffsetSeconds = 28800, blockSources = mapOf("indices" to source),
        moduleEvidence = mapOf("indices" to WeatherModuleEvidence(source,
            fetchedAt = now, locationScope = scope)))
}
