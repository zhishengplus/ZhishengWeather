package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LocationLabelResolverTest {
    private val street = City("金川区", "甘肃省·金昌市", 38.5, 102.2, "geo:fixture", street = "公园路")

    @Test fun stalledPreferredServicesCannotStarveTheLastWorkingFallback() = runBlocking {
        var stopped = 0
        val stalled: suspend () -> List<City> = { try { awaitCancellation() } finally { stopped++ } }
        val result = withTimeout(1_000) {
            coordinateLocationLabels(listOf(stalled, stalled, stalled, { listOf(street) }),
                totalMillis = 300, providerMillis = 200, fallbackDelayMillis = 10)
        }
        assertEquals(listOf(street), result.cities)
        assertEquals(3, stopped)
    }

    @Test fun fastPersonalServiceDoesNotSendCoordinatesToUnusedFallbacks() = runBlocking {
        var fallback = 0
        val result = coordinateLocationLabels(listOf({ listOf(street) }, { fallback++; listOf(street) }),
            fallbackDelayMillis = 200)
        assertEquals(listOf(street), result.cities)
        assertEquals(0, fallback)
    }

    @Test fun slowPersonalServiceCanFinishItsTwoRequestsWhileFallbackIsRunning() = runBlocking {
        val fallbackStarted = CompletableDeferred<Unit>()
        val result = coordinateLocationLabels(listOf(
            { fallbackStarted.await(); listOf(street) },
            { fallbackStarted.complete(Unit); awaitCancellation() },
        ), totalMillis = 1_000, providerMillis = 800, fallbackDelayMillis = 10)
        assertEquals(listOf(street), result.cities)
    }

    @Test fun missingStreetOrRejectedKeyStillAllowsAnotherAddressService() = runBlocking {
        val result = coordinateLocationLabels(listOf(
            { throw PlaceServiceException(PlaceFailure.AUTH) }, { emptyList() }, { listOf(street) },
        ), fallbackDelayMillis = 0)
        assertEquals(listOf(street), result.cities)
        assertEquals(2, result.providerIndex)
        assertEquals(PlaceFailure.AUTH, result.preferredFailure)
    }

    @Test fun aFasterSystemReplyDoesNotReplaceAWorkingPersonalAddressService() = runBlocking {
        val fallbackStarted = CompletableDeferred<Unit>()
        val fallback = street.copy(street = "系统道路")
        val result = coordinateLocationLabels(listOf(
            { fallbackStarted.await(); delay(20); listOf(street) },
            { fallbackStarted.complete(Unit); listOf(fallback) },
        ), fallbackDelayMillis = 5)
        assertEquals(listOf(street), result.cities)
    }

    @Test fun settingChangeDiscardsInFlightAddressAndCancelsTheOtherServices() = runBlocking {
        var current = true
        val result = coordinateLocationLabels(listOf({ current = false; listOf(street) }, { awaitCancellation() }),
            fallbackDelayMillis = 100, isCurrent = { current })
        assertTrue(result.cities.isEmpty())
        assertEquals(PlaceFailure.CONFIG_CHANGED, result.failure)
    }

    @Test fun cancellationStopsActiveAndNotYetStartedFallbacks() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        var stopped = false
        var fallback = 0
        val work = async {
            coordinateLocationLabels(listOf(
                { try { entered.complete(Unit); awaitCancellation() } finally { stopped = true } },
                { fallback++; listOf(street) },
            ), fallbackDelayMillis = 500)
        }
        entered.await(); work.cancelAndJoin()
        assertTrue(stopped)
        assertEquals(0, fallback)
    }

    @Test fun totalBudgetStillBoundsAllUnavailableProviders() = runBlocking {
        val result = withTimeout(1_000) { coordinateLocationLabels(List(4) { { awaitCancellation() } },
            totalMillis = 40, providerMillis = 1_000, fallbackDelayMillis = 5) }
        assertEquals(PlaceFailure.TIMEOUT, result.failure)
    }
}
