package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class AutomaticLifeIndicesTest {
    private val now = Instant.parse("2026-11-13T04:00:00Z").toEpochMilli()
    @Test fun indexDateIsReadFromProviderAndStaleOrUnknownDatesAreRejected() {
        assertEquals("2026-11-13", lifeIndexDate("2026111311"))
        assertEquals("2026-11-14", lifeIndexDate("2026-11-14"))
        assertNull(lifeIndexDate("20260230"))
        assertNull(lifeIndexDate(null))
        val indices = listOf(LifeIndexExtra("运动", "tc:sports", "适宜"))
        assertNull(lifeIndicesData("TENCENT", indices, "2026-11-12", "北京", now))
        assertNotNull(lifeIndicesData("TENCENT", indices, "2026-11-14", "北京", now))
    }

    @Test fun tencentIndexRequestDoesNotDownloadWeatherOrSendCoordinates() {
        val url = TencentWeatherApi.indicesRequest("甘肃省", "金昌市").url
        assertEquals("index", url.queryParameter("weather_type"))
        assertEquals("金昌市", url.queryParameter("city"))
        assertNull(url.queryParameter("latitude"))
    }

    @Test fun websiteAliasesReachTheSameAdviceAndSelectionKeys() {
        mapOf("wcn:gm" to LifeIndexMetric.COLD, "wcn:ag" to LifeIndexMetric.ALLERGY,
            "wcn:ct" to LifeIndexMetric.DRESS, "tc:clothes" to LifeIndexMetric.DRESS,
            "wcn:uv" to LifeIndexMetric.UV, "tc:ultraviolet" to LifeIndexMetric.UV,
            "wcn:pl" to LifeIndexMetric.AIR_POLLUTION).forEach { (key, expected) ->
            assertEquals(key, expected, LifeIndexMetric.fromEnglish(key))
        }
    }

    @Test fun automaticIndicesKeepFutureDaysAndOtherModulesIntact() {
        val future = LifeIndexExtra("穿衣", "DRESS", "冷", "2026-11-14", source = "CAIYUN")
        val current = CurrentWeather(17.0)
        val base = WeatherData(current = current, dataSource = "XIAOMI", extraIndices = listOf(future))
        val donor = lifeIndicesData("WEATHERCN", listOf(LifeIndexExtra("穿衣指数", "wcn:ct", "较舒适", "2026-11-13")),
            "2026-11-13", "北京", now)!!
        val result = mergeAutomaticLifeIndices(base, donor)
        assertEquals(current, result.current)
        assertEquals("XIAOMI", result.dataSource)
        assertEquals(setOf("2026-11-13", "2026-11-14"), result.extraIndices.map { it.date }.toSet())
        assertTrue(result.extraIndices.contains(future))
    }

    @Test fun futureSupplierIndicesAreNotLostWhenTodaysModuleAlreadyExists() {
        val today = LifeIndexExtra("穿衣", "DRESS", "适宜", "2026-11-13")
        val tomorrow = today.copy(category = "冷", date = "2026-11-14")
        val result = fillMissingWeather(WeatherData(extraIndices = listOf(today)), WeatherData(extraIndices = listOf(tomorrow)))
        assertEquals(listOf(today, tomorrow), result.extraIndices)
    }

    @Test fun indexDescriptionsArePreservedForDatedRecommendations() {
        val root = Json.parseToJsonElement("""{"data":{"index":{"sports":{"name":"运动","info":"较适宜","detail":"午后再安排"}}}}""") as JsonObject
        assertEquals("午后再安排", TencentWeatherApi.parseIndex(root).single().detail)
        val text = """var dataZS={"zs":{"date":"2026111311","ct_name":"穿衣指数","ct_hint":"较冷","ct_des_s":"建议外套"}};"""
        assertEquals("建议外套", WeatherComCnApi.parseIndexText(text).third.single().detail)
    }

    @Test fun caiyunKeepsEveryReturnedDayInsteadOfDiscardingFutureIndex() {
        val result = CaiyunSource.mapLifeIndices(CaiyunLifeIndex(dressing = listOf(
            CaiyunLifeIndexItem("2026-11-13", desc = "舒适"), CaiyunLifeIndexItem("2026-11-14", desc = "冷"))))
        assertEquals(listOf("2026-11-13", "2026-11-14"), result.map { it.date })
    }
}
