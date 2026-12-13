package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.CoordinateKind
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class FreeLocationPolicyTest {
    private val fix = LocationFix(31.123456, 110.654321, 1_800_000_000_000L, 100_000_000L, 30f)

    @Test fun fiveHundredMeterFixCannotClaimStreetPrecision() {
        assertFalse(LocationFixPolicy.canResolveStreet(fix.copy(accuracyMeters = 500f)))
        assertFalse(LocationFixPolicy.canResolveStreet(fix.copy(accuracyMeters = 0f)))
        assertTrue(LocationFixPolicy.canResolveStreet(fix))
    }

    @Test fun permissionWithoutMeasurementAccuracyDoesNotMeanPrecise() {
        val city = measuredLocationCity(fix.copy(accuracyMeters = null), preciseGranted = true)
        assertFalse(city.hasMeasuredPrecision)
        assertEquals(CoordinateKind.DEVICE, city.coordinateKind)
    }

    @Test fun parsedAdministrativeCenterCannotReplaceDeviceCoordinates() {
        val measured = measuredLocationCity(fix, preciseGranted = true)
        val center = City("云河区", "风岚省·晴云市", 31.12, 110.65, "weathercn:101")
        val enriched = applyResolvedLabel(measured, center, "彩虹路", "system")
        assertEquals(31.123456, enriched.latitude, 0.0)
        assertEquals(110.654321, enriched.longitude, 0.0)
        assertEquals(measured.locationKey, enriched.locationKey)
        assertNull(enriched.weatherLocationKey)
        assertTrue(enriched.hasMeasuredPrecision)
    }

    @Test fun approximateGrantKeepsRealCoordinatesWithoutFalseQualityClaim() {
        val city = measuredLocationCity(fix, preciseGranted = false)
        assertFalse(city.hasMeasuredPrecision)
        assertEquals(31.123456, city.latitude, 0.0)
        assertTrue(city.isPreciseLocation) // legacy coordinate routing, not a precision claim
    }

    @Test fun oldSavedJsonPreservesIdentityWithUnknownMeasurementQuality() {
        val city = Json.decodeFromString<City>("""{"name":"原地点","affiliation":"","latitude":35.6,"longitude":107.3,"locationKey":"geo:35.600,107.300","isFavorite":true}""")
        assertTrue(city.isFavorite)
        assertTrue(city.isPreciseLocation)
        assertFalse(city.hasMeasuredPrecision)
        assertEquals(CoordinateKind.UNKNOWN, city.coordinateKind)
    }

    @Test fun localCityIsAnAdministrativePointWithNoGpsAccuracy() {
        val city = LocalPlaceIndex.parse("""{"schema":1,"places":[{"id":"CN:1","name":"云河区","affiliation":"风岚省","lat":35.6,"lon":107.3,"aliases":[],"level":"ADM3"}]}""".toByteArray()).search("云河区").single()
        assertEquals(CoordinateKind.ADMINISTRATIVE, city.coordinateKind)
        assertFalse(city.hasMeasuredPrecision)
        assertNull(city.locationAccuracyMeters)
    }
}
