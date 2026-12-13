package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import org.junit.Assert.*
import org.junit.Test

class PlaceResolutionCacheTest {
    @Test fun aFreshAccurateSampleKeepsTheNearbyLabelOnlyWhileResolving() {
        val previous = measuredLocationCity(LocationFix(35.6, 107.3, 1_000_000, 1, 10f), true)
            .copy(name = "云河区", affiliation = "风岚省", street = "示例镇·示例公司1号楼", addressSource = "amap")
        val next = measuredLocationCity(LocationFix(35.60001, 107.3, 1_010_000, 2, 12f), true)
        val kept = pendingMeasuredLabel(previous, next, 1_011_000)
        assertEquals(previous.street, kept.street)
        assertEquals(next.latitude, kept.latitude, 0.0)
        assertEquals(next.locationSampleTimeMillis, kept.locationSampleTimeMillis)
        assertNull(pendingMeasuredLabel(previous, next.copy(latitude = 35.61), 1_011_000).street)
        assertNull(pendingMeasuredLabel(previous, next.copy(precisePermissionGranted = false), 1_011_000).street)
        assertEquals(previous.street, pendingMeasuredLabel(previous, next, 4_600_000).street)
        assertEquals("示例镇", pendingMeasuredLabel(previous, next.copy(locationAccuracyMeters = 80f), 1_011_000).street)
        assertNull(pendingMeasuredLabel(previous, next, 88_000_001).street)
        val authoritative = kept.copy(name = "另一区", street = null, addressSource = "zhisheng-amap")
        assertNull(updateMeasuredLabel(kept, authoritative)!!.street)
    }
    private val city = City("云河区", "风岚省", 35.6, 107.3, "unused", street = "彩虹路")

    @Test fun cacheSeparatesCredentialAndPermissionAndNeverRenewsOnRead() {
        var now = 0L
        val cache = PlaceResolutionCache(clock = { now }, ttlMillis = 100)
        cache.put("system:fine", 35.6, 107.3, city)
        assertEquals(city, cache.get("system:fine", 35.6, 107.3))
        assertNull(cache.get("system:coarse", 35.6, 107.3))
        assertNull(cache.get("amap:new-key", 35.6, 107.3))
        now = 99
        assertEquals(city, cache.get("system:fine", 35.6, 107.3))
        now = 101
        assertNull(cache.get("system:fine", 35.6, 107.3))
    }

    @Test fun cacheCannotTransferStreetToNearbyRoadOrDistrict() {
        val cache = PlaceResolutionCache()
        cache.put("system", 35.6, 107.3, city)
        assertNull(cache.get("system", 35.601, 107.3))
        assertEquals(city, cache.get("system", 35.600001, 107.3))
    }

    @Test fun labelUpdatePreservesFavoriteCoordinatesAndProviderIdentity() {
        val measured = measuredLocationCity(LocationFix(35.6, 107.3, 500, 1, 20f), true)
            .copy(isFavorite = true, weatherLocationKey = "provider-id")
        val label = city.copy(latitude = 0.0, longitude = 0.0, addressSource = "system")
        val updated = updateMeasuredLabel(measured, measured.copy(name = label.name, street = label.street, addressSource = label.addressSource))!!
        assertTrue(updated.isFavorite)
        assertEquals(35.6, updated.latitude, 0.0)
        assertEquals("provider-id", updated.weatherLocationKey)
        assertNull(updateMeasuredLabel(measured, label))
        assertNull(updateMeasuredLabel(measured, measured.copy(latitude = 35.6001)))
    }

    @Test fun failedCredentialDoesNotDisableOtherKeyOrCapability() {
        val key = "test-key-unique"
        PlaceServiceGate.record(key, "reverse", PlaceFailure.AUTH)
        try { PlaceServiceGate.check(key, "reverse"); fail("must cool down") }
        catch (expected: PlaceServiceException) { assertEquals(PlaceFailure.AUTH, expected.failure) }
        PlaceServiceGate.check("different-test-key", "reverse")
        PlaceServiceGate.check(key, "search")
        PlaceServiceGate.clear(key, "reverse")
        PlaceServiceGate.check(key, "reverse")
    }
}
