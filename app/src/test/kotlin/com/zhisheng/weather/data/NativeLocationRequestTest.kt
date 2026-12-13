package com.zhisheng.weather.data

import androidx.core.location.LocationRequestCompat
import org.junit.Assert.*
import org.junit.Test

class NativeLocationRequestTest {
    @Test fun streetRefinementAsksNetworkAndFusedSourcesForHighAccuracy() {
        for (provider in listOf("network", "fused", "honor-fused", "gps")) {
            assertEquals(provider, LocationRequestCompat.QUALITY_HIGH_ACCURACY,
                nativeLocationRequest(provider, approximate = false, preferStreet = true).quality)
        }
    }

    @Test fun approximatePermissionNeverMakesAHighAccuracyRequest() {
        for (provider in listOf("network", "fused", "honor-fused", "gps")) {
            assertEquals(provider, LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY,
                nativeLocationRequest(provider, approximate = true, preferStreet = true).quality)
        }
    }

    @Test fun cityModeKeepsBalancedNetworkAndExistingPreciseGpsRetry() {
        assertEquals(LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY,
            nativeLocationRequest("network", approximate = false, preferStreet = false).quality)
        assertEquals(LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY,
            nativeLocationRequest("fused", approximate = false, preferStreet = false).quality)
        assertEquals(LocationRequestCompat.QUALITY_HIGH_ACCURACY,
            nativeLocationRequest("gps", approximate = false, preferStreet = false).quality)
    }

    @Test fun highAccuracyRefinementKeepsTheExistingForegroundBudget() {
        val request = nativeLocationRequest("network", approximate = false, preferStreet = true)
        assertEquals(1_000L, request.intervalMillis)
        assertEquals(45_000L, request.durationMillis)
        assertEquals(0f, request.minUpdateDistanceMeters, 0f)
    }
}
