package com.zhisheng.weather.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Properties

internal enum class CountedApi { CAIYUN_WEATHER, CAIYUN_RADAR, QWEATHER }

/** Local observations only. Never contains account identifiers, URLs, keys or coordinates. */
data class ApiRequestCounts(
    val startedAt: Long = 0,
    val caiyunWeather: Long = 0,
    val caiyunRadar: Long = 0,
    val qweatherMonths: Map<String, Long> = emptyMap(),
    val incomplete: Boolean = false,
) {
    val caiyunTotal: Long get() = saturatedAdd(caiyunWeather, caiyunRadar)

    internal fun record(api: CountedApi, now: Long): ApiRequestCounts = when (api) {
        CountedApi.CAIYUN_WEATHER -> copy(caiyunWeather = saturatedAdd(caiyunWeather, 1))
        CountedApi.CAIYUN_RADAR -> copy(caiyunRadar = saturatedAdd(caiyunRadar, 1))
        CountedApi.QWEATHER -> {
            val month = monthAt(now)
            copy(qweatherMonths = qweatherMonths + (month to saturatedAdd(qweatherMonths[month] ?: 0, 1)))
        }
    }

    companion object {
        private val zone = ZoneId.of("Asia/Shanghai")
        fun monthAt(now: Long): String = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone)).toString()
        fun dateAt(now: Long): String = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()
        private fun saturatedAdd(a: Long, b: Long): Long = if (Long.MAX_VALUE - a < b) Long.MAX_VALUE else a + b

        internal fun encode(counts: ApiRequestCounts): ByteArray {
            val values = Properties().apply {
                setProperty("version", "1")
                setProperty("startedAt", counts.startedAt.toString())
                setProperty("caiyunWeather", counts.caiyunWeather.toString())
                setProperty("caiyunRadar", counts.caiyunRadar.toString())
                setProperty("incomplete", counts.incomplete.toString())
                counts.qweatherMonths.forEach { (month, count) -> setProperty("qw.$month", count.toString()) }
            }
            return ByteArrayOutputStream().use { output -> values.store(output, null); output.toByteArray() }
        }

        internal fun decode(bytes: ByteArray): ApiRequestCounts {
            val values = Properties().apply { load(ByteArrayInputStream(bytes)) }
            require(values.getProperty("version") == "1")
            fun count(key: String): Long = values.getProperty(key).toLong().also { require(it >= 0) }
            val months = values.stringPropertyNames().filter { it.startsWith("qw.") }.associate { key ->
                val month = key.removePrefix("qw.")
                require(YearMonth.parse(month).toString() == month)
                month to count(key)
            }
            val incomplete = values.getProperty("incomplete")
            require(incomplete == "true" || incomplete == "false")
            return ApiRequestCounts(count("startedAt"), count("caiyunWeather"), count("caiyunRadar"), months,
                incomplete == "true")
        }
    }
}
