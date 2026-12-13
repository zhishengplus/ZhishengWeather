package com.zhisheng.weather.ui

import kotlinx.serialization.json.*
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class GlobeRadarFrame(val timeSeconds: Long) {
    fun label(): String = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochSecond(timeSeconds))
}

internal fun globeRadarFrames(raw: String, nowSeconds: Long = System.currentTimeMillis() / 1000): List<GlobeRadarFrame> =
    runCatching {
        if (raw.length > 16_384) return emptyList()
        (Json.parseToJsonElement(raw) as? JsonArray).orEmpty().take(48).mapNotNull {
            val time = (it as? JsonObject)?.get("time").let { time -> (time as? JsonPrimitive)?.longOrNull }
            time?.takeIf { t -> t in (nowSeconds - 10_800)..(nowSeconds + 300) }?.let(::GlobeRadarFrame)
        }.distinctBy { it.timeSeconds }.sortedBy { it.timeSeconds }.takeLast(24)
    }.getOrDefault(emptyList())

internal fun globeLayerStatus(raw: String): Pair<String, String>? = runCatching {
    if (raw.length > 2048) return null
    val item = Json.parseToJsonElement(raw) as? JsonObject ?: return null
    val layer = item["layer"]?.jsonPrimitive?.contentOrNull ?: return null
    val text = item["text"]?.jsonPrimitive?.contentOrNull?.take(160) ?: return null
    if (layer !in setOf("base", "satellite", "radar")) null else layer to text
}.getOrNull()

internal fun globeAttributionLink(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && uri.host in setOf(
        "www.esri.com", "earthdata.nasa.gov", "www.earthdata.nasa.gov", "www.rainviewer.com", "cesium.com", "www.cesium.com")
}.getOrDefault(false)
