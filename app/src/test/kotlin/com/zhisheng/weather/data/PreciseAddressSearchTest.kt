package com.zhisheng.weather.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreciseAddressSearchTest {

    @Test
    fun addressSearchKeepsFullCoordinatesAndCreatesPreciseIdentity() {
        val result = requireNotNull(
            preciseAddressCity(
                district = "云河区",
                city = "晴云市",
                province = "风岚省",
                featureName = "云朵公园",
                thoroughfare = "彩虹路",
                premises = null,
                latitude = 31.1234567,
                longitude = 110.6543210,
            ),
        )

        assertEquals("云河区", result.name)
        assertEquals("风岚省·晴云市", result.affiliation)
        assertEquals("云朵公园·彩虹路", result.street)
        assertEquals(31.1234567, result.latitude, 0.0)
        assertEquals(110.6543210, result.longitude, 0.0)
        assertEquals("geo:31.123,110.654", result.locationKey)
        assertTrue(result.isPreciseLocation)
        assertNull(result.weatherLocationKey)
    }

    @Test
    fun systemGeocoderCityCenterMergesWithTheOfflineCityButDistinctLandmarkSurvives() {
        fun lookup(feature: String) = requireNotNull(preciseAddressCity(
            "云河区", "晴云市", "风岚省", feature, null, null, 31.1234, 110.6542, source = "system",
        )).copy(countryCode = "CN")
        val center = lookup("云河区")
        val landmark = lookup("云朵公园")
        val offline = center.copy(locationKey = "geo:local:geonames:CN:one", latitude = 31.124)
        assertEquals(com.zhisheng.weather.model.CoordinateKind.ADMINISTRATIVE, center.coordinateKind)
        assertEquals(com.zhisheng.weather.model.CoordinateKind.PLACE, landmark.coordinateKind)
        assertEquals(listOf(offline, landmark), mergePlaceSearchResults(listOf(offline), listOf(center, landmark), "云河区"))
    }

    @Test
    fun invalidCoordinatesAreRejected() {
        assertNull(
            preciseAddressCity(null, "测试市", null, "测试点", null, null, Double.NaN, 120.0),
        )
        assertNull(
            preciseAddressCity(null, "测试市", null, "测试点", null, null, 32.0, 200.0),
        )
    }
}
