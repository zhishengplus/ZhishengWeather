package com.zhisheng.weather.ui

import com.zhisheng.weather.ui.home.VistaHomeBlock
import com.zhisheng.weather.ui.home.vistaHomeBlocks
import com.zhisheng.weather.ui.home.vistaScenePages
import com.zhisheng.weather.ui.home.homeWeatherUpdateStamp
import com.zhisheng.weather.model.WeatherData
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearSkyLayoutRegressionTest {
    @Test fun fiveDayForecastCanBeSavedFirstOrLast() {
        val modules = com.zhisheng.weather.data.HomeModule
        val first = listOf(com.zhisheng.weather.data.HomeModule.DAILY) +
            com.zhisheng.weather.data.HomeModule.defaultOrder.filterNot { it == com.zhisheng.weather.data.HomeModule.DAILY }
        for (order in listOf(first, first.drop(1) + first.first())) {
            val saved = com.zhisheng.weather.data.HomeModule.orderFrom(order.joinToString(",") { it.key })
            val blocks = vistaHomeBlocks(VistaHomeBlock.entries.toSet(), saved).drop(3).filterNot { it == VistaHomeBlock.OUTFIT }
            if (order.first() == com.zhisheng.weather.data.HomeModule.DAILY) assertEquals(VistaHomeBlock.DAILY, blocks.first())
            else assertEquals(VistaHomeBlock.DAILY, blocks.last())
        }
    }
    private val root = File(requireNotNull(System.getProperty("user.dir")), "src/main/kotlin/com/zhisheng/weather/ui")

    @Test fun vistaHomeBlocksKeepTheirRelativeOrderWhenOnlySomeDataIsAvailable() {
        assertEquals(
            listOf(VistaHomeBlock.METADATA, VistaHomeBlock.HERO, VistaHomeBlock.TYPHOON),
            vistaHomeBlocks(setOf(VistaHomeBlock.HERO, VistaHomeBlock.TYPHOON, VistaHomeBlock.METADATA)),
        )
    }

    @Test fun vistaHomeBlocksFollowTheSafetyAndFrequencyReadingOrder() {
        assertEquals(
            listOf(
                VistaHomeBlock.METADATA,
                VistaHomeBlock.HERO,
                VistaHomeBlock.ALERTS,
                VistaHomeBlock.HOURLY,
                VistaHomeBlock.DAILY,
                VistaHomeBlock.OUTFIT,
                VistaHomeBlock.PRECIPITATION,
                VistaHomeBlock.TELEMETRY,
                VistaHomeBlock.AQI,
                VistaHomeBlock.ATLAS,
                VistaHomeBlock.CALENDAR,
                VistaHomeBlock.TYPHOON,
                VistaHomeBlock.GLOBE,
                VistaHomeBlock.INDICES,
                VistaHomeBlock.YESTERDAY,
            ),
            vistaHomeBlocks(VistaHomeBlock.entries.toSet()),
        )
    }

    @Test fun vistaSourceDisclosureShowsAttributionAndTimeWithoutCoordinates() {
        val home = File(root, "home/HomeScreen.kt").readText()
        val sourceRow = home.substringAfter("private fun StatusLine(").substringBefore("\n        return")
        assertTrue(sourceRow.contains("查看天气来源"))
        assertTrue(sourceRow.contains("Text(sourceLine"))
        assertTrue(sourceRow.contains("supplementShortLabel(data)"))
        assertTrue(sourceRow.contains("数据发布于"))
        assertTrue(sourceRow.contains(" 分钟前保存"))
        for (location in listOf("latitude", "longitude", "coordinate", "经纬度", "位置")) {
            assertFalse("天气来源显示了定位信息：$location", sourceRow.contains(location, ignoreCase = true))
        }
        assertEquals("更新于", homeWeatherUpdateStamp(WeatherData(fetchedAt = 1L))?.label)
    }

    @Test fun atlasKeepsTheEnabledGlowEntryWithoutAdvertisingOtherUnavailableTopics() {
        val detail = File(root, "home/AtlasDetails.kt").readText()
        assertEquals(setOf(com.zhisheng.weather.ui.home.AtlasPage.GLOW),
            vistaScenePages(null, DisplayPrefs(showSkyPhotography = true, showCoastWeather = true)))
        assertTrue(detail.contains("数据源：尚未接入 · 更新时间：暂无"))
        assertTrue(detail.contains("不能用今天的天气评分代替"))
    }
}
