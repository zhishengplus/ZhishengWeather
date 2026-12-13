package com.zhisheng.weather.ui

import com.zhisheng.weather.model.AlertInfo
import com.zhisheng.weather.model.AlertLevel
import com.zhisheng.weather.model.HourlyWeather
import com.zhisheng.weather.ui.home.vistaAlertHeading
import com.zhisheng.weather.ui.home.vistaHourlyPrecipLabel
import com.zhisheng.weather.ui.home.vistaHourlyShowsPrecip
import com.zhisheng.weather.ui.home.vistaLocationHeading
import com.zhisheng.weather.ui.home.vistaUpdateTime
import com.zhisheng.weather.ui.home.vistaVisibleAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class VistaHomePresentationTest {
    @Test fun repeatedPukouBulletinsKeepTheLatestAndPutYellowFirst() {
        val wind = AlertInfo("浦口大风蓝色预警", "注意防风", severity = AlertLevel.BLUE, pubTime = "202611181100")
        val newerWind = wind.copy(pubTime = "202611181300")
        val cold = AlertInfo("浦口寒潮蓝色预警", severity = AlertLevel.BLUE, pubTime = "202611181000")
        val newerCold = cold.copy(pubTime = "202611181200")
        val marine = wind.copy(title = "浦口海区大风黄色预警", severity = AlertLevel.YELLOW)

        assertEquals(listOf(marine, newerWind, newerCold), vistaVisibleAlerts(listOf(
            wind, newerWind, marine, cold, cold.copy(pubTime = "202611181130"), newerCold), 28_800))
    }

    @Test fun identicalHeadlinesKeepDifferentInstructionsAndDifferentOfficialIds() {
        val warning = AlertInfo("浦口大风蓝色预警", "江北阵风七级", severity = AlertLevel.BLUE)
        val river = warning.copy(detail = "江面阵风九级")
        val identified = warning.copy(id = "issuer-1")
        val otherArea = identified.copy(id = "issuer-2")

        assertEquals(listOf(warning, river, identified, otherArea),
            vistaVisibleAlerts(listOf(warning, river, identified, otherArea)))
    }

    @Test fun laterWindWarningSurvivesRepeatedFogNoticesAndMoreThanThreeIssuers() {
        val fog = AlertInfo("沙河市气象台发布大雾黄色预警", type = "大雾", pubTime = "2026-10-31T16:44+08:00")
        val province = fog.copy(title = "河北省气象台发布大雾黄色预警")
        val city = fog.copy(title = "邢台市气象台发布大雾黄色预警")
        val wind = AlertInfo("沙河市气象台发布大风蓝色预警", type = "大风")
        val thunder = AlertInfo("沙河市气象台发布雷电黄色预警", type = "雷电")
        assertEquals(listOf(fog, province, city, wind, thunder),
            vistaVisibleAlerts(listOf(fog, fog, province, city, wind, thunder)))
    }
    @Test fun longLocationSeparatesCityFromStreetWithoutLosingAddress() {
        assertEquals("金川区" to "金川路街道·金川路", vistaLocationHeading("金川区·金川路街道·金川路"))
        assertEquals("金昌市" to "", vistaLocationHeading("金昌市"))
        assertEquals("Washington, D.C." to "", vistaLocationHeading("Washington, D.C."))
    }
    @Test fun officialPrefixCanCollapseWithoutLosingWarningTypeOrLevel() {
        assertEquals("地质灾害气象风险黄色预警", vistaAlertHeading(AlertInfo("金川发布地质灾害气象风险黄色预警")))
        assertEquals("暴雨红色预警信号", vistaAlertHeading(AlertInfo("某市气象台2026年09月07日08时继续发布暴雨红色预警信号")))
    }
    @Test fun unrecognizedWarningsKeepTheirFullMeaning() {
        listOf("解除暴雨红色预警", "气象风险提示：注意防范", "发布暴雨预警，局地可能伴随冰雹").forEach {
            assertEquals(it, vistaAlertHeading(AlertInfo(it)))
        }
    }
    @Test fun blankWarningsDoNotKeepAnEmptyHomeSlot() {
        assertTrue(vistaVisibleAlerts(emptyList()).isEmpty())
        assertTrue(vistaVisibleAlerts(listOf(AlertInfo(""), AlertInfo("   "))).isEmpty())
        assertEquals(1, vistaVisibleAlerts(listOf(AlertInfo(""), AlertInfo("大风蓝色预警"))).size)
    }
    @Test fun hourlyPrecipKeepsZeroAsAReadableValue() {
        assertEquals("0%", vistaHourlyPrecipLabel(0))
        assertEquals("40%", vistaHourlyPrecipLabel(40))
        assertEquals("", vistaHourlyPrecipLabel(null))
        assertEquals("", vistaHourlyPrecipLabel(6000))
        assertTrue(vistaHourlyShowsPrecip(listOf(HourlyWeather(0L, precipProb = 0))))
        assertFalse(vistaHourlyShowsPrecip(listOf(HourlyWeather(0L, precipProb = null))))
        assertFalse(vistaHourlyShowsPrecip(listOf(HourlyWeather(0L, precipProb = -1))))
    }
    @Test fun updateTimeUsesWeatherCityDateAndNeverMakesYesterdayLookCurrent() {
        val now = Instant.parse("2026-09-07T00:10:00Z").toEpochMilli()
        assertEquals("08:05", vistaUpdateTime(Instant.parse("2026-09-07T00:05:00Z").toEpochMilli(), now, 28800))
        assertEquals("09-06 23:59", vistaUpdateTime(Instant.parse("2026-09-06T15:59:00Z").toEpochMilli(), now, 28800))
        assertEquals("2025-09-07 08:05", vistaUpdateTime(Instant.parse("2025-09-07T00:05:00Z").toEpochMilli(), now, 28800))
        assertEquals("16:05", vistaUpdateTime(Instant.parse("2026-09-07T00:05:00Z").toEpochMilli(), now, -28800))
    }
}
