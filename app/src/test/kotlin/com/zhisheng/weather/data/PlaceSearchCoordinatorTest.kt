package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.onEach
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlaceSearchCoordinatorTest {
    private val city = City("金川公园", "甘肃省·金昌市", 38.5, 102.2, "geo:poi:1")

    @Test fun localResultsArriveFirstAndFastCitySearchDoesNotWaitForStreetLookup() = runBlocking {
        val county = city.copy(name = "巴黎村", locationKey = "local")
        val paris = city.copy(name = "巴黎", locationKey = "paris", countryCode = "FR")
        val street = city.copy(name = "天河区", street = "巴黎路", locationKey = "road")
        val release = CompletableDeferred<Unit>()
        val updates = placeSearchUpdates("巴黎", { listOf(county) }, submitted = true) { _ ->
            listOf(suspend { PlaceSearchOutcome(listOf(paris)) }, suspend { release.await(); PlaceSearchOutcome(listOf(street)) })
        }.onEach { if (paris in it.results) release.complete(Unit) }.toList()
        assertEquals(listOf(county), updates[0].results)
        assertEquals(listOf(paris, county), updates[1].results)
        assertTrue(updates[1].searching)
        assertEquals(listOf(paris, county, street), updates.last().results)
        assertFalse(updates.last().searching)
    }

    @Test fun typingAloneSendsNoOnlineQueryEvenWhenThereAreNoLocalResults() = runBlocking {
        var requests = 0
        val first = placeSearchUpdates("东京", { emptyList() }, submitted = false) { _ ->
            requests++
            emptyList()
        }.toList()
        assertEquals(0, requests)
        assertTrue(first.single().results.isEmpty())
        assertFalse(first.single().searching)
    }

    @Test fun oneCharacterCanBeExplicitlySubmittedButPunctuationNeverLeavesTheDevice() = runBlocking {
        val sent = mutableListOf<String>()
        for (query in listOf("沪", "-", "")) {
            placeSearchUpdates(query, { emptyList() }, submitted = true) { term ->
                sent += term
                listOf(suspend { PlaceSearchOutcome(emptyList()) })
            }.toList()
        }
        assertEquals(listOf("沪"), sent)
    }

    @Test fun offlineFailureKeepsSavedAndLocalPlacesAndAllowsARetry() = runBlocking {
        val last = placeSearchUpdates("金川", { listOf(city) }, submitted = true) { _ ->
            listOf(suspend { PlaceSearchOutcome(emptyList(), PlaceFailure.UNAVAILABLE) })
        }.toList().last()
        assertEquals(listOf(city), last.results)
        assertEquals(PlaceFailure.UNAVAILABLE, last.failure)
        assertFalse(last.searching)
    }

    @Test fun countriesAndFarApartNamesakesArePreservedWhileSameCityAliasesCoalesce() {
        val paris = city.copy(name = "巴黎", affiliation = "", countryCode = "FR", locationKey = "fr")
        val namesake = paris.copy(countryCode = "US", locationKey = "us")
        val far = paris.copy(latitude = paris.latitude + 3, locationKey = "far")
        val duplicate = paris.copy(name = "巴黎市", locationKey = "also-fr")
        val administrative = listOf(paris, namesake, far, duplicate).map {
            it.copy(coordinateKind = com.zhisheng.weather.model.CoordinateKind.ADMINISTRATIVE)
        }
        assertEquals(listOf("fr", "us", "far"), mergePlaceSearchResults(administrative, emptyList(), "巴黎").map(City::locationKey))
    }

    @Test fun translatedCityAliasesPreserveBothTheOverseasMatchAndDomesticNamesakes() = runBlocking {
        for ((query, script, alias) in listOf(
            Triple("东京", "東京", GlobalCityAlias("Tokyo", "JP")),
            Triple("伦敦", "倫敦", GlobalCityAlias("London", "GB")),
            Triple("纽约", "紐約", GlobalCityAlias("New York", "US")),
        )) {
            val overseas = city.copy(name = script, locationKey = "world", countryCode = alias.countryCode)
            val namesake = city.copy(name = query, locationKey = "domestic", countryCode = "CN")
            val fuzzy = overseas.copy(name = query + "公园", locationKey = "fuzzy")
            val result = placeSearchUpdates(query, { emptyList() }, submitted = true) {
                listOf(
                    suspend { PlaceSearchOutcome(lookupCityAlias(query, alias) { term, country ->
                        assertEquals(alias.name, term)
                        assertEquals(alias.countryCode, country)
                        listOf(overseas, namesake, fuzzy)
                    }) },
                    suspend { PlaceSearchOutcome(listOf(namesake)) },
                )
            }.toList().last()
            assertEquals(listOf(overseas, namesake), result.results)
        }
    }

    @Test fun latinSearchRespectsGlobalProviderOrderWhenTitlesAreLocalized() {
        val british = city.copy(name = "倫敦", locationKey = "om:51,-.12", countryCode = "GB")
        val american = city.copy(name = "London", locationKey = "om:37,-84", countryCode = "US")
        assertEquals(listOf(british, american), mergePlaceSearchResults(emptyList(), listOf(british, american), "London"))
    }

    @Test fun personalProviderSuccessAvoidsAllLaterRequests() = runBlocking {
        var fallbackCalls = 0
        val result = coordinatePlaceSearch(listOf(
            { listOf(city) }, { fallbackCalls++; emptyList() },
        ))
        assertEquals(listOf(city), result.cities)
        assertEquals(0, fallbackCalls)
    }

    @Test fun personalAuthFailureStillAllowsFreeSystemResult() = runBlocking {
        val result = coordinatePlaceSearch(listOf(
            { throw PlaceServiceException(PlaceFailure.AUTH) }, { listOf(city) },
        ))
        assertEquals(listOf(city), result.cities)
        assertNull(result.failure)
    }

    @Test fun allFailuresAreNotReportedAsNoMatchingPlace() = runBlocking {
        val result = coordinatePlaceSearch(listOf({ throw IOException() }, { throw IOException() }))
        assertEquals(PlaceFailure.UNAVAILABLE, result.failure)
    }

    @Test fun genuineEmptyResultIsNotTurnedIntoAnOutage() = runBlocking {
        val result = coordinatePlaceSearch(listOf({ emptyList() }, { throw IOException() }))
        assertNull(result.failure)
        assertTrue(result.cities.isEmpty())
    }

    @Test fun cancellationNeverStartsAFallback() = runBlocking {
        var fallbackCalls = 0
        try {
            coordinatePlaceSearch(listOf({ throw CancellationException() }, { fallbackCalls++; listOf(city) }))
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertEquals(0, fallbackCalls)
    }

    @Test fun configurationChangeDiscardsAResponseAlreadyInFlight() = runBlocking {
        var current = true
        val result = coordinatePlaceSearch(listOf({ current = false; listOf(city) }), isCurrent = { current })
        assertTrue(result.cities.isEmpty())
        assertEquals(PlaceFailure.CONFIG_CHANGED, result.failure)
    }

    @Test fun changingConfigurationAwayAndBackInvalidatesTheOldRequest() = runBlocking {
        val original = PlaceCredentials(amap = "same-key", revision = PlaceConfigurationRevision.current())
        val result = coordinatePlaceSearch(listOf({
            PlaceConfigurationRevision.changed()
            PlaceConfigurationRevision.changed()
            listOf(city)
        }), isCurrent = { original == original.copy(revision = PlaceConfigurationRevision.current()) })
        assertEquals(PlaceFailure.CONFIG_CHANGED, result.failure)
        assertTrue(result.cities.isEmpty())
        assertFalse(original.toString().contains("same-key"))
    }

    @Test fun wholeRequestBudgetCancelsSlowProvidersAndDoesNotMultiply() = runBlocking {
        val start = System.nanoTime()
        val result = coordinatePlaceSearch(List(5) { { delay(300); listOf(city) } }, totalMillis = 120, providerMillis = 80)
        assertEquals(PlaceFailure.TIMEOUT, result.failure)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1000)
    }

    @Test fun authAndQuotaAreDistinguishedFromOtherServiceErrors() {
        assertEquals(PlaceFailure.AUTH, amapFailure("10001"))
        assertEquals(PlaceFailure.QUOTA, amapFailure("10003"))
        assertEquals(PlaceFailure.UNAVAILABLE, amapFailure("unexpected"))
    }

    @Test fun baiduInvalidAkIsNotConfusedWithSuccessfulStatus200() {
        assertEquals(PlaceFailure.AUTH, baiduFailure(200))
        assertEquals(PlaceFailure.AUTH, baiduFailure(5))
        assertEquals(PlaceFailure.QUOTA, baiduFailure(302))
        assertEquals(PlaceFailure.QUOTA, baiduFailure(401))
    }

    @Test fun nearbyDistinctPoisAreNotCollapsedAndRepeatedSourceIdIs() {
        val a = city.copy(name = "东门", street = "东门", locationKey = "geo:poi:amap:one")
        val b = city.copy(name = "西门", street = "西门", locationKey = "geo:poi:amap:two")
        assertEquals(2, mergePlaceSearchResults(listOf(a), listOf(a, b)).size)
    }
}
