package com.zhisheng.weather.ui.home

import com.zhisheng.weather.model.DailyWeather
import org.junit.Assert.*
import org.junit.Test

class LifeAdviceTest {
    @Test fun importedWebsiteIndicesUseExistingThreeDayAdviceRules() {
        assertEquals("长袖配薄外套", forecastLifeAdvice("wcn:ct", DailyWeather(0, high = 18.0)))
        assertEquals("预计有降水，建议缓洗", forecastLifeAdvice("tc:carwash", DailyWeather(0, precipProbability = 80)))
        assertEquals("加强遮阳，避开午间曝晒", forecastLifeAdvice("wcn:uv", DailyWeather(0, uvIndex = 8)))
        assertEquals("数据源暂未提供该日建议", forecastLifeAdvice("wcn:gm", DailyWeather(0, high = 5.0)))
    }

    @Test fun tomorrowUsesExactDatedSupplierRecommendationEvenWithoutDailyWeather() {
        val date = java.time.LocalDate.parse("2026-11-14")
        val data = com.zhisheng.weather.model.WeatherData(extraIndices = listOf(
            com.zhisheng.weather.model.LifeIndexExtra("感冒", "COLD", "易发", "2026-11-13"),
            com.zhisheng.weather.model.LifeIndexExtra("感冒", "COLD", "少发", "2026-11-14", "注意增减衣物", "CAIYUN")))
        val advice = datedLifeAdvice(data, "wcn:gm", date, null)
        assertEquals("少发 · 注意增减衣物", advice.text)
        assertEquals("彩云天气", advice.source)
        assertEquals("暂无预报", datedLifeAdvice(data, "COLD", date.plusDays(1), null).text)
    }

    @Test fun todayNeverReusesTomorrowsSupplierIndexAndKeepsDetailedGrades() {
        val now = java.time.Instant.parse("2026-11-13T04:00:00Z").toEpochMilli()
        val data = com.zhisheng.weather.model.WeatherData(utcOffsetSeconds = 28800, sportsOk = true,
            extraIndices = listOf(
                com.zhisheng.weather.model.LifeIndexExtra("运动", "tc:sports", "较适宜", "2026-11-13"),
                com.zhisheng.weather.model.LifeIndexExtra("穿衣", "wcn:ct", "寒冷", "2026-11-14")))
        val items = lifeIndexItems(data, com.zhisheng.weather.data.LifeIndexMetric.defaultSelection, now)
        assertEquals(listOf("运动"), items.map { it.name })
        assertEquals("较适宜", items.single().value)
    }

    @Test fun missingForecastDoesNotBecomeGoodWeather() {
        assertEquals("暂无预报", forecastLifeAdvice("DRESS", null))
        assertEquals("缺少降水预报", forecastLifeAdvice("CAR WASH", DailyWeather(0)))
        assertEquals("缺少紫外线预报", forecastLifeAdvice("SPF", DailyWeather(0)))
    }
    @Test fun actualMetricKeysUseForecastEvidence() {
        assertEquals("预计有降水，建议缓洗", forecastLifeAdvice("CAR WASH", DailyWeather(0, precipProbability = 80)))
        assertEquals("加强遮阳，避开午间曝晒", forecastLifeAdvice("GLASSES", DailyWeather(0, uvIndex = 8)))
        assertEquals("长袖配薄外套", forecastLifeAdvice("DRESS", DailyWeather(0, high = 18.0)))
    }
    @Test fun healthIndicesAreNotInventedFromTemperature() {
        assertEquals("数据源暂未提供该日建议", forecastLifeAdvice("ALLERGY", DailyWeather(0, high = 25.0)))
        assertEquals("数据源暂未提供该日建议", forecastLifeAdvice("COLD", DailyWeather(0, high = 5.0)))
    }
}
