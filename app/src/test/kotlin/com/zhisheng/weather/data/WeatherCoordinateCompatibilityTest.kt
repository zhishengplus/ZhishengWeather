package com.zhisheng.weather.data

import com.zhisheng.weather.model.*
import org.junit.Assert.*
import org.junit.Test

class WeatherCoordinateCompatibilityTest {
    private val city = measuredLocationCity(LocationFix(35.6, 107.3, 500, 1, 20f), true)
    @Test fun sameRoundedKeyDoesNotPermitWeatherFromAnOlderDifferentFix() {
        val data = WeatherData(locationMatch = WeatherLocationMatch(35.6001, 107.3001, 35.6, 107.3))
        assertFalse(weatherCoordinatesMatch(city, data))
        assertTrue(weatherCoordinatesMatch(city.copy(latitude = 35.6001, longitude = 107.3001), data))
    }
    @Test fun missingMeasurementEvidenceCannotValidateANewDeviceLocation() {
        assertFalse(weatherCoordinatesMatch(city, WeatherData()))
        assertTrue(weatherCoordinatesMatch(city.copy(coordinateKind = CoordinateKind.UNKNOWN), WeatherData()))
    }
}
