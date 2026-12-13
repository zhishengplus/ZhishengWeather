package com.zhisheng.weather.data

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class LocationFixAcquisitionTest {
    @Test fun aBuildingGradeFixStillAllowsABriefImprovementTowardTheBestMeasurement() = runBlocking {
        val gps = Provider(fix(accuracy = 25f), completeInline = true, streaming = true)
        val picks = mutableListOf<LocationFix>()
        val pending = async { acquireLocationFix(listOf(gps.request), emptyList(), false, true,
            { now }, { elapsed }, timeoutMillis = 500, precisionGraceMillis = 200,
            onFirstFix = { picks += it; true }, detailGraceMillis = 100) }
        yield()
        assertEquals(25f, picks.single().accuracyMeters)
        assertFalse(pending.isCompleted)
        val best = fix(accuracy = 4f)
        gps.callback!!.invoke(best)
        assertEquals(best, withTimeout(500) { pending.await() })
        assertEquals(1, gps.cancelled)
    }
    private val now = 1_800_000_000_000L
    private val elapsed = 5_000_000_000_000L
    private fun fix(age: Long = 1_000, accuracy: Float? = 1_500f) =
        LocationFix(31.23, 121.47, now - age, elapsed - age * 1_000_000, accuracy)

    private class Provider(val inline: LocationFix? = null, val completeInline: Boolean = false,
        val streaming: Boolean = false) {
        var cancelled = 0
        var started = 0
        var callback: ((LocationFix?) -> Unit)? = null
        val request = object : LocationFixRequest {
            override fun isContinuous() = streaming
            override fun start(onResult: (LocationFix?) -> Unit): () -> Unit {
                started++
                callback = onResult
                if (completeInline) onResult(inline)
                return { cancelled++ }
            }
        }
    }

    private suspend fun locate(
        providers: List<Provider>, cached: List<LocationFix> = emptyList(),
        approximate: Boolean = true, preferStreet: Boolean = false,
        timeout: Long = 500, cacheGrace: Long = 5, precisionGrace: Long = 5,
        onFirst: suspend (LocationFix) -> Boolean = { true },
    ) = acquireLocationFix(providers.map { it.request }, cached, approximate, preferStreet,
        { now }, { elapsed }, timeout, cacheGrace, precisionGrace, onFirst)

    @Test fun sharedRefinementNeverRollsBackAnAlreadyPublishedMeasurement() = runBlocking {
        val first = fix(age = 10_000, accuracy = 800f)
        val oldGps = fix(age = 12_000, accuracy = 12f)
        val newGps = fix(age = 500, accuracy = 20f)
        val picks = mutableListOf<LocationFix>()
        val actual = acquireLocationFix(listOf(Provider(oldGps, true).request, Provider(newGps, true).request),
            listOf(first), false, true, { now }, { elapsed }, orderedSamples = true,
            onFirstFix = { picks += it; true })
        assertEquals(listOf(first), picks)
        assertEquals(newGps, actual)
    }

    @Test fun movementConfirmationCannotReplayTheOriginalFixFromAnyNativeSource() = runBlocking {
        val original = fix(age = 20_000, accuracy = 10f)
        val tooSoon = fix(age = 6_000, accuracy = 5f)
        val independent = fix(age = 4_000, accuracy = 20f)
        val actual = acquireLocationFix(listOf(Provider(tooSoon, true).request, Provider(independent, true).request),
            listOf(original), false, true, { now }, { elapsed }, minimumSampleMillis = original.wallTimeMillis + 15_000L,
            latestCached = { listOf(original) }, orderedSamples = true)
        assertEquals(independent, actual)
    }

    @Test fun newerCoarseCacheDoesNotHideRecentPreciseGpsForStreetRequest() = runBlocking {
        val gps = fix(age = 5_000, accuracy = 18f).copy(provider = "gps")
        val network = fix(age = 500, accuracy = 1_500f).copy(provider = "network")
        val provider = Provider(streaming = true)
        assertEquals(gps, locate(listOf(provider), listOf(gps, network), approximate = false, preferStreet = true))
        assertEquals(1, provider.started)
        assertEquals(1, provider.cancelled)
    }

    @Test fun silentProvidersCacheProbeKeepsPreciseGpsAlongsideNewerNetworkFix() = runBlocking {
        val gps = fix(age = 5_000, accuracy = 18f).copy(provider = "gps")
        val network = fix(age = 500, accuracy = 1_500f).copy(provider = "network")
        val provider = Provider(streaming = true)
        assertEquals(gps, acquireLocationFix(listOf(provider.request), emptyList(), false, true,
            { now }, { elapsed }, timeoutMillis = 80, precisionGraceMillis = 20,
            latestCached = { listOf(gps, network) }, cacheProbeMillis = 5))
        assertEquals(1, provider.cancelled)
    }

    @Test fun freshBuildingGradeSampleReplacesOlderNarrowerStreetGradeSample() = runBlocking {
        val older = fix(age = 90_000, accuracy = 5f)
        val fresh = fix(age = 500, accuracy = 18f)
        assertEquals(fresh, acquireLocationFix(
            listOf(Provider(older, true).request, Provider(fresh, true).request), emptyList(), false, true,
            { now }, { elapsed }, precisionGraceMillis = 20))
    }

    @Test fun cityOnlyCacheSelectionStillUsesNewestCoordinates() = runBlocking {
        val gps = fix(age = 5_000, accuracy = 18f)
        val network = fix(age = 500, accuracy = 1_500f)
        assertEquals(network, locate(emptyList(), listOf(gps, network), approximate = false))
        assertEquals(network, locate(emptyList(), listOf(gps, network), approximate = true, preferStreet = true))
    }

    @Test fun finalCacheReadCanImproveAnAlreadyPublishedCoarseFix() = runBlocking {
        val network = fix(accuracy = 1_500f)
        val gps = fix(accuracy = 18f)
        val published = mutableListOf<LocationFix>()
        assertEquals(gps, acquireLocationFix(listOf(Provider(network, true).request), emptyList(), false, true,
            { now }, { elapsed }, latestCached = { listOf(gps) }, onFirstFix = { published += it; true }))
        assertEquals(listOf(network), published)
    }

    @Test fun silentActiveProviderPublishesFreshSystemCacheBeforeItsTimeout() = runBlocking {
        val provider = Provider(streaming = true)
        val gps = fix(accuracy = 17f)
        val seen = mutableListOf<LocationFix>()
        val result = withTimeout(2_000) {
            acquireLocationFix(listOf(provider.request), emptyList(), false, true, { now }, { elapsed },
                timeoutMillis = 30_000, latestCached = { listOf(gps) }, cacheProbeMillis = 5,
                onFirstFix = { seen += it; true })
        }
        assertEquals(gps, result); assertEquals(listOf(gps), seen); assertEquals(1, provider.cancelled)
    }

    @Test fun missingCallbackRecoversOnlyAFreshSystemMeasurementBeforeFailure() = runBlocking {
        val fresh = fix(accuracy = 23f)
        for ((cachedAtEnd, expected) in listOf(listOf(fresh) to fresh, listOf(fix(age = 121_000)) to null)) {
            val provider = Provider(completeInline = true)
            val published = mutableListOf<LocationFix>()
            val result = acquireLocationFix(listOf(provider.request), emptyList(), false, true,
                { now }, { elapsed }, onFirstFix = { published += it; true }, latestCached = { cachedAtEnd })
            assertEquals(expected, result)
            assertEquals(listOfNotNull(expected), published)
            assertEquals(1, provider.cancelled)
        }
    }

    @Test fun streetGradeFixCanImproveToBuildingGradeWithoutDelayingFirstWeatherCoordinates() = runBlocking {
        val street = fix(accuracy = 80f)
        val gps = Provider(street, completeInline = true, streaming = true)
        val published = mutableListOf<LocationFix>()
        val pending = async { locate(listOf(gps), approximate = false, preferStreet = true,
            precisionGrace = 500, onFirst = { published += it; true }) }
        yield()
        assertEquals(listOf(street), published); assertFalse(pending.isCompleted)
        val precise = fix(accuracy = 15f)
        gps.callback!!.invoke(precise)
        assertEquals(precise, withTimeout(1_000) { pending.await() })
        assertEquals(1, gps.cancelled)
    }

    @Test fun aRecentStreetGradeCacheDoesNotPreventABetterLiveMeasurement() = runBlocking {
        val cached = fix(accuracy = 70f)
        val gps = Provider(streaming = true)
        val pending = async { locate(listOf(gps), cached = listOf(cached), approximate = false,
            preferStreet = true, precisionGrace = 500) }
        yield(); assertFalse(pending.isCompleted); assertEquals(1, gps.started)
        val precise = fix(accuracy = 10f); gps.callback!!.invoke(precise)
        assertEquals(precise, pending.await())
    }

    @Test fun seekingBuildingGradePrecisionHasAShortNonRenewingDeadline() = runBlocking {
        val street = fix(accuracy = 80f)
        val gps = Provider(street, completeInline = true, streaming = true)
        val pending = async { acquireLocationFix(listOf(gps.request), emptyList(), false, true,
            { now }, { elapsed }, timeoutMillis = 2_000, precisionGraceMillis = 1_000, detailGraceMillis = 20) }
        yield()
        withTimeout(1_000) { while (!pending.isCompleted) { gps.callback!!.invoke(street); delay(5) } }
        assertEquals(street, pending.await()); assertEquals(1, gps.cancelled)
    }

    @Test fun unknownFirstAccuracyShowsWeatherBeforeTheSameHonorProviderImproves() = runBlocking {
        val first = fix(accuracy = null)
        val precise = fix(accuracy = 22f)
        val fused = Provider(first, completeInline = true, streaming = true)
        val published = mutableListOf<LocationFix>()
        val pending = async { locate(listOf(fused), approximate = false, preferStreet = true,
            precisionGrace = 500, onFirst = { published += it; true }) }
        yield()
        assertEquals(listOf(first), published)
        assertFalse(pending.isCompleted)
        fused.callback!!.invoke(precise)
        assertEquals(precise, withTimeout(1_000) { pending.await() })
        assertEquals(listOf(first), published)
        assertEquals(1, fused.cancelled)
    }

    @Test fun zeroAccuracyNeverOutranksARealFineMeasurement() = runBlocking {
        val precise = fix(accuracy = 35f)
        assertEquals(precise, locate(listOf(Provider(fix(accuracy = 0f), true), Provider(precise, true)),
            approximate = false, preferStreet = true))
    }

    @Test fun aospGpsOnlyCanImproveAfterTheNetworkAndFusedRequestsReturnNull() = runBlocking {
        val gps = Provider(streaming = true)
        val published = mutableListOf<LocationFix>()
        val pending = async { locate(listOf(Provider(null, true), Provider(null, true), gps),
            approximate = false, preferStreet = true, precisionGrace = 500,
            onFirst = { published += it; true }) }
        yield()
        val provisional = fix(accuracy = 0f)
        gps.callback!!.invoke(provisional)
        yield()
        assertEquals(listOf(provisional), published)
        assertFalse(pending.isCompleted)
        val fine = fix(accuracy = 18f)
        gps.callback!!.invoke(fine)
        assertEquals(fine, withTimeout(1_000) { pending.await() })
        assertEquals(1, gps.cancelled)
    }

    @Test fun malformedActiveUpdateDoesNotConsumeTheOnlyGpsListener() = runBlocking {
        val gps = Provider(fix().copy(latitude = Double.NaN), true, streaming = true)
        val pending = async { locate(listOf(gps), approximate = false, preferStreet = true) }
        yield()
        assertFalse(pending.isCompleted)
        val fine = fix(accuracy = 10f)
        gps.callback!!.invoke(fine)
        assertEquals(fine, pending.await())
        assertEquals(1, gps.cancelled)
    }

    @Test fun repeatedCoarseUpdatesCannotExtendTheRefinementDeadline() = runBlocking {
        val first = fix(accuracy = 900f)
        val gps = Provider(first, true, streaming = true)
        val pending = async { locate(listOf(gps), approximate = false, preferStreet = true,
            timeout = 10_000, precisionGrace = 30) }
        yield()
        withTimeout(1_000) {
            while (!pending.isCompleted) { gps.callback!!.invoke(first); delay(5) }
        }
        assertEquals(first, pending.await())
        assertEquals(1, gps.cancelled)
    }

    @Test fun rejectingTheFirstCityCancelsPrecisionTrackingImmediately() = runBlocking {
        val stream = Provider(fix(accuracy = null), true, streaming = true)
        val other = Provider()
        val result = withTimeout(1_000) { locate(listOf(stream, other), approximate = false,
            preferStreet = true, precisionGrace = 60_000, onFirst = { false }) }
        assertNull(result!!.accuracyMeters)
        assertEquals(listOf(1, 1), listOf(stream.cancelled, other.cancelled))
    }

    @Test fun approximatePermissionDoesNotWaitForOrClaimFinePosition() = runBlocking {
        val first = fix(accuracy = 2_000f)
        val stream = Provider(first, true, streaming = true)
        assertEquals(first, withTimeout(1_000) { locate(listOf(stream), approximate = true,
            preferStreet = true, precisionGrace = 60_000) })
        assertEquals(1, stream.cancelled)
    }

    @Test fun cachedUnknownAccuracyPublishesImmediatelyAndDoesNotStopLiveGps() = runBlocking {
        val first = fix(accuracy = null)
        val gps = Provider(streaming = true)
        val published = mutableListOf<LocationFix>()
        val pending = async { locate(listOf(gps), cached = listOf(first), approximate = false,
            preferStreet = true, precisionGrace = 500, onFirst = { published += it; true }) }
        yield()
        assertEquals(listOf(first), published)
        assertEquals(1, gps.started)
        val fine = fix(accuracy = 15f)
        gps.callback!!.invoke(fine)
        assertEquals(fine, pending.await())
    }

    @Test fun activeProviderDisablingEndsTheRequestAndKeepsTheAlreadyPublishedCity() = runBlocking {
        val first = fix(accuracy = null)
        val stream = Provider(first, true, streaming = true)
        val pending = async { locate(listOf(stream), approximate = false, preferStreet = true,
            precisionGrace = 60_000) }
        yield()
        stream.callback!!.invoke(null)
        assertEquals(first, withTimeout(1_000) { pending.await() })
        assertEquals(1, stream.cancelled)
    }

    @Test fun tenSecondCacheDoesNotStartOrWaitForProviders() = runBlocking {
        val provider = Provider()
        val cached = fix(9_000)
        assertEquals(cached, locate(listOf(provider), listOf(cached)))
        assertEquals(0, provider.started)
    }

    @Test fun coarseSystemCacheOlderThanTwoMinutesRemainsAnHonestFallback() = runBlocking {
        val stalled = Provider()
        val cached = fix(8 * 60_000)
        assertEquals(cached, withTimeout(1_000) { locate(listOf(stalled), listOf(cached)) })
        assertEquals(8 * 60_000L, LocationFixPolicy.ageMillis(cached, now, elapsed))
        assertEquals(1, stalled.cancelled)
    }

    @Test fun precisePermissionCannotExtendCacheToTenMinutes() = runBlocking {
        val cached = fix(8 * 60_000, 30f)
        assertNull(locate(emptyList(), listOf(cached), approximate = false))
    }

    @Test fun aFreshProviderWinsOverOlderCache() = runBlocking {
        val fresh = fix()
        val provider = Provider(fresh, true)
        assertEquals(fresh, locate(listOf(provider), listOf(fix(60_000)), cacheGrace = 500))
        assertEquals(1, provider.cancelled)
    }

    @Test fun anOldCallbackCannotDisplaceNewerCachedCoordinates() = runBlocking {
        val cached = fix(30_000)
        assertEquals(cached, locate(listOf(Provider(fix(8 * 60_000), true)), listOf(cached)))
    }

    @Test fun nullProviderDoesNotDefeatAnotherProviderAndAllRequestsStopOnSuccess() = runBlocking {
        val empty = Provider(null, true)
        val fresh = fix()
        val success = Provider(fresh, true)
        val pending = Provider()
        assertEquals(fresh, locate(listOf(empty, success, pending)))
        assertEquals(listOf(1, 1, 1), listOf(empty.cancelled, success.cancelled, pending.cancelled))
    }

    @Test fun allProvidersUnavailableReturnWithoutWaitingForTimeout() = runBlocking {
        assertNull(withTimeout(1_000) { locate(listOf(Provider(null, true)), timeout = 60_000) })
    }

    @Test fun noFineFixDoesNotHoldCityWeatherUntilTheLongTimeout() = runBlocking {
        val networkFix = fix(accuracy = 900f)
        val network = Provider(networkFix, true)
        val stalledGps = Provider()
        assertEquals(networkFix, withTimeout(1_000) {
            locate(listOf(network, stalledGps), approximate = false, preferStreet = true, timeout = 60_000)
        })
        assertEquals(1, stalledGps.cancelled)
    }

    @Test fun fineFixWithinGraceCanStillImproveNetworkCoordinates() = runBlocking {
        val fine = fix(accuracy = 30f)
        assertEquals(fine, locate(listOf(Provider(fix(accuracy = 900f), true), Provider(fine, true)),
            approximate = false, preferStreet = true))
    }

    @Test fun cancellationStopsEveryNativeRequestAndLateRepliesCannotCommit() = runBlocking {
        val first = Provider()
        val second = Provider()
        var committed = false
        val pending = async { locate(listOf(first, second), timeout = 60_000).also { committed = true } }
        yield()
        pending.cancelAndJoin()
        first.callback?.invoke(fix())
        second.callback?.invoke(fix())
        assertFalse(committed)
        assertEquals(1, first.cancelled)
        assertEquals(1, second.cancelled)
    }

    @Test fun malformedAndFifteenMinuteMeasurementsCannotSucceed() = runBlocking {
        assertNull(locate(listOf(Provider(fix().copy(latitude = Double.NaN), true)), listOf(fix(15 * 60_000))))
        assertNull(locate(listOf(Provider(fix(accuracy = 30_000f), true))))
    }

    @Test fun aThrowingProviderDoesNotLeakOrCancelOtherSources() = runBlocking {
        val fresh = fix()
        var stopped = false
        val requests = listOf(LocationFixRequest { throw SecurityException("provider unavailable") },
            LocationFixRequest { reply -> reply(fresh); ({ stopped = true }) })
        assertEquals(fresh, acquireLocationFix(requests, emptyList(), true, false, { now }, { elapsed }))
        assertTrue(stopped)
    }

    @Test fun aProviderThatNeverRepliesIsBoundedAndCancelled() = runBlocking {
        val provider = Provider()
        assertNull(withTimeout(1_000) { locate(listOf(provider), timeout = 5) })
        assertEquals(1, provider.cancelled)
    }

    @Test fun cancellationDuringRegistrationStillStopsAlreadyRegisteredProviders() = runBlocking {
        var cancelled = false
        val pending = LocationFixRequest { ({ cancelled = true }) }
        val reject = LocationFixRequest { throw kotlinx.coroutines.CancellationException("caller left") }
        val outcome = async {
            acquireLocationFix(listOf(pending, reject), emptyList(), true, false, { now }, { elapsed })
        }
        outcome.join()
        assertTrue(outcome.isCancelled)
        assertTrue(cancelled)
    }
}
