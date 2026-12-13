package com.zhisheng.weather.data

import com.zhisheng.weather.model.WeatherCondition
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class XiaomiProviderMetadataTest {
    @Test fun xiaomiDoesNotDiscardValidDaysWhenParallelFieldsEndEarly() {
        val temperature = XiaomiDailyTemperature(value = List(15) { XiaomiFromTo("18", "5") })
        val shortCodes = XiaomiDailyWeather(List(5) { XiaomiFromTo("1", "0") })
        val raw = XiaomiForecastResult(forecastDaily = XiaomiForecastDaily(
            pubTime = "2026-11-19T07:00:00+08:00", temperature = temperature, weather = shortCodes))
        val normalized = WeatherRepository.mapXiaomiToWeatherData(raw, "weathercn:101010100")
        assertEquals(15, normalized.daily.size)
        assertEquals(18.0, normalized.daily.last().high ?: -99.0, 0.0)
        val conditionOnly = raw.copy(forecastDaily = raw.forecastDaily?.copy(
            temperature = XiaomiDailyTemperature(value = listOf(XiaomiFromTo("18", null)))))
        val days = WeatherRepository.mapXiaomiToWeatherData(conditionOnly, "weathercn:101010100").daily
        assertEquals(5, days.size)
        assertNull(days.first().high)
        assertNull(days.first().low)
    }

    @Test fun explicitXiaomiDailyDatesWinAcrossPublicationMidnight() {
        val raw = XiaomiForecastResult(forecastDaily = XiaomiForecastDaily(
            pubTime = "2026-11-18T23:55:00+08:00",
            temperature = XiaomiDailyTemperature(value = listOf(XiaomiFromTo("18", "5"))),
            sunRiseSet = XiaomiFromToList(listOf(XiaomiFromTo("2026-11-19T07:10:00+08:00", "2026-11-19T17:10:00+08:00")))))
        val mapped = WeatherRepository.mapXiaomiToWeatherData(raw, "weathercn:101010100")
        assertEquals(java.time.Instant.parse("2026-11-18T16:00:00Z").toEpochMilli(), mapped.daily.single().dateMillis)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val fixture = """{
      "sourceMaps":{"current":{"weather":"weatherbj(locationKey=101320101)"},
        "hourly":{"weather":"weatherbj(locationKey=101320101)"},
        "daily":{"weather":"weatherbj(locationKey=101320101)"}},
      "current":{"weather":"0","temperature":{"value":"30"},"humidity":{"unit":"%","value":"1"}},
      "forecastHourly":{"pubTime":"2026-11-02T17:00:00+08:00",
        "temperature":{"value":[30,29]},"weather":{"value":[0,1]}},
      "forecastDaily":{"pubTime":"2026-11-02T00:00:00+08:00",
        "temperature":{"value":[{"from":"30","to":"24"}]},"weather":{"value":[{"from":"0","to":"0"}]}},
      "yesterday":{"weatherStart":"0","weatherEnd":"0"}
    }"""

    @Test fun hkAndMacauAccuLocationKeysRespectWeatherbjFieldProvenance() {
        val response = json.decodeFromString<XiaomiForecastResult>(fixture)
        for (key in listOf("accu:1123655", "accu:60090")) {
            val actual = WeatherRepository.mapXiaomiToWeatherData(response, key)
            val expected = WeatherRepository.mapXiaomiToWeatherData(response.copy(sourceMaps = null), "weathercn:101320101")
            assertEquals(WeatherCondition.CLEAR, actual.current!!.condition)
            assertEquals(expected.current, actual.current)
            assertEquals(expected.hourly, actual.hourly)
            assertEquals(expected.daily, actual.daily)
            assertEquals(expected.yesterday, actual.yesterday)
        }
    }

    @Test fun eachBlockChoosesItsOwnCodeTableAndLegacyResponsesStillWork() {
        val response = json.decodeFromString<XiaomiForecastResult>(fixture.replace(
            "\"hourly\":{\"weather\":\"weatherbj(locationKey=101320101)\"}",
            "\"hourly\":{\"weather\":\"accu(locationKey=59209)\"}"))
        val mapped = WeatherRepository.mapXiaomiToWeatherData(response, "accu:1123655")
        assertEquals(WeatherCondition.CLEAR, mapped.current!!.condition)
        assertEquals(WeatherCondition.fromXiaomi("1", "accu:"), mapped.hourly[1].condition)
        assertEquals("weatherbj:", response.weatherCodeKey("daily", "accu:1123655"))
        assertEquals("accu:legacy", response.copy(sourceMaps = null).weatherCodeKey("current", "accu:legacy"))
        val malformed = json.decodeFromString<XiaomiForecastResult>("""{"sourceMaps":{"current":[]}}""")
        assertEquals("accu:legacy", malformed.weatherCodeKey("current", "accu:legacy"))
    }

    @Test fun weatherbjCode33IsSnowRatherThanATornado() {
        val response = json.decodeFromString<XiaomiForecastResult>("""{
          "sourceMaps":{"daily":{"weather":"weatherbj(locationKey=101081001)"}},
          "forecastDaily":{"pubTime":"2026-11-09T00:00:00+08:00",
            "temperature":{"value":[{"from":"-5","to":"-14"}]},
            "weather":{"value":[{"from":"33","to":"1"}]}}
        }""")
        val day = WeatherRepository.mapXiaomiToWeatherData(response, "weathercn:101081001").daily.single()
        assertEquals("雪转多云", day.weatherText)
        assertEquals(WeatherCondition.SNOW, day.condition)
    }

    @Test fun explicitPercentHumidityPreservesZeroAndLowPercentages() {
        for (value in listOf("0", "0.5", "1", "62", "100")) {
            val data = WeatherRepository.mapXiaomiToWeatherData(XiaomiForecastResult(
                current = XiaomiCurrent(humidity = XiaomiUnitValue("%", value))))
            assertEquals(value.toDouble(), data.current!!.humidity!!, 0.0)
        }
    }
}
