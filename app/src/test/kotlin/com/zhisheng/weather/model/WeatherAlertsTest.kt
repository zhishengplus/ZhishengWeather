package com.zhisheng.weather.model

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import kotlinx.serialization.json.Json

class WeatherAlertsTest {
    @Test fun futureWarningWithoutOfficialEndCanBeShownBeforeTheNextRecheck() {
        val alert = warning().copy(status = "alert", effectiveAt = now + 3 * hour)
        assertEquals(now + hour, weatherAlertValidUntil(alert, now))
        assertTrue(Nowcast.briefing(WeatherData(alerts = listOf(alert)), "c", now)!!.text.contains("已发布"))
        assertNull(weatherAlertValidUntil(alert.copy(expiresAt = now + 2 * hour), now))
    }

    @Test fun unrecognizedMessageCannotRetireAValidWarning() {
        val rain = warning()
        val unknown = warning("other").copy(status = "unknown", supersedes = listOf("rain"))
        assertEquals(listOf(rain), currentWeatherAlerts(listOf(rain, unknown), now))
    }

    @Test fun staleCancellationAloneCannotCertifyAnEmptyModule() {
        val cancel = warning().copy(status = "cancel", verifiedAt = null)
        val snapshot = WeatherData(alerts = listOf(cancel), blockSources = mapOf("alerts" to "QWEATHER"),
            fetchedAt = now - hour)
        assertFalse(snapshot.withCurrentWeatherAlerts(now).blockSources.containsKey("alerts"))
        assertTrue(snapshot.withCurrentWeatherAlerts(now).alertsNeedConfirmation(now))
        assertTrue(snapshot.copy(fetchedAt = now).withCurrentWeatherAlerts(now).blockSources.containsKey("alerts"))
    }
    private val now = Instant.parse("2026-11-04T04:00:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private fun warning(id: String = "rain") = AlertInfo("暴雨黄色预警", id = id,
        pubTime = Instant.ofEpochMilli(now - hour).toString(), verifiedAt = now)

    @Test fun oldUnboundedMessagesDoNotBecomeCurrentJustBecauseTheyWereDownloadedAgain() {
        val old = warning().copy(pubTime = "2026-10-31T00:00:00Z")
        val data = WeatherData(alerts = listOf(old), fetchedAt = now)
        assertTrue(data.currentWeatherAlerts(now).isEmpty())
        assertTrue(data.alertsNeedConfirmation(now))
    }
    @Test fun officialActiveListCanConfirmAnOldLongRunningWarningButCacheCannotRenewIt() {
        val alert = warning().copy(pubTime = "2026-10-31T00:00:00Z", status = "alerting")
        val data = WeatherData(alerts = listOf(alert), fetchedAt = now)
        assertEquals(1, data.currentWeatherAlerts(now).size)
        assertTrue(data.copy(fetchedAt = now + 2 * hour).currentWeatherAlerts(now + 2 * hour).isEmpty())
        assertTrue(data.alertsNeedConfirmation(now + 2 * hour))
    }
    @Test fun declaredExpiryWinsOverAgeAndExpiresAtTheExactBoundary() {
        val alert = warning().copy(pubTime = "2026-10-31T00:00:00Z", expiresAt = now + hour)
        assertEquals(listOf(alert), currentWeatherAlerts(listOf(alert), now))
        assertTrue(currentWeatherAlerts(listOf(alert), now + hour).isEmpty())
    }
    @Test fun visibleLifetimeCannotOutliveTheRemainingConfirmationBudget() {
        val alert = warning().copy(expiresAt = now + 24 * hour, verifiedAt = now - hour + 60_000)
        assertEquals(now + 60_000, weatherAlertValidUntil(alert, now))
        assertTrue(currentWeatherAlerts(listOf(alert), now + 60_000).isEmpty())
    }
    @Test fun cancellationAndReplacementRemoveOnlyTheirNamedMessages() {
        val rain = warning(); val wind = warning("wind").copy(title = "大风蓝色预警")
        val cancel = warning("cancel").copy(status = "cancel", supersedes = listOf("rain"))
        assertEquals(listOf(wind), currentWeatherAlerts(listOf(rain, wind, cancel), now))
        val update = warning("new-rain").copy(status = "update", supersedes = listOf("rain"))
        assertEquals(listOf(wind, update), currentWeatherAlerts(listOf(rain, wind, update), now))
    }

    @Test fun cancelledIdRetiresEarlierReleasesButDoesNotDisableNewerOrOtherWarnings() {
        val rain = warning()
        val wind = warning("wind")
        val cancel = rain.copy(status = "cancel", pubTime = Instant.ofEpochMilli(now - 30_000).toString())
        val newRain = rain.copy(pubTime = Instant.ofEpochMilli(now).toString())
        assertEquals(listOf(wind, newRain), currentWeatherAlerts(listOf(rain, wind, cancel, newRain), now))
        assertEquals(listOf(rain, wind), currentWeatherAlerts(listOf(rain, wind, cancel.copy(verifiedAt = now - 2 * hour)), now))
    }
    @Test fun withdrawnTitlesAndPastEventsNeverRemainActive() {
        for (a in listOf(warning().copy(title = "气象台解除暴雨黄色预警"), warning().copy(status = "past"),
            warning().copy(title = "暴雨黄色预警解除"), warning().copy(title = "大风蓝色预警信号解除。"),
            warning().copy(status = "expired"), warning().copy(status = "cancelled"))) {
            assertTrue(currentWeatherAlerts(listOf(a), now).isEmpty())
        }
        assertEquals(1, currentWeatherAlerts(listOf(warning().copy(title = "暴雨黄色预警尚未解除")), now).size)
    }
    @Test fun futureOrStaleCancellationCannotSuppressAValidCurrentMessage() {
        val rain = warning()
        val cancel = warning("cancel").copy(status = "cancel", supersedes = listOf("rain"))
        for (bad in listOf(cancel.copy(pubTime = Instant.ofEpochMilli(now + hour).toString()),
            cancel.copy(verifiedAt = now - 2 * hour))) {
            assertEquals(listOf(rain), currentWeatherAlerts(listOf(rain, bad), now))
        }
    }
    @Test fun undatedGenericMessagesNeedEvidenceRatherThanAnInventedPublicationDate() {
        val alert = warning().copy(pubTime = null)
        assertTrue(currentWeatherAlerts(listOf(alert), now).isEmpty())
        assertEquals(1, currentWeatherAlerts(listOf(alert.copy(status = "active")), now).size)
        assertTrue(currentWeatherAlerts(listOf(alert.copy(status = "unknown")), now).isEmpty())
    }
    @Test fun compactLocalAndEpochTimesUseTheCityOffset() {
        val expected = now - hour
        for (raw in listOf("20261104110000", "202611041100", "2026-11-04 11:00:00",
            "2026-11-04T11:00:00+08:00", (expected/1000).toString(), expected.toString())) {
            assertEquals(raw, expected, weatherAlertTime(raw, 8 * 3600))
        }
        assertNull(weatherAlertTime("20261304110000", 8 * 3600))
    }
    @Test fun moduleConfirmationDoesNotBorrowFreshnessFromAnUnrelatedWeatherBlock() {
        val data = WeatherData(alerts = listOf(warning().copy(verifiedAt = null)), fetchedAt = now,
            moduleEvidence = mapOf("alerts" to WeatherModuleEvidence("source", fetchedAt = now - 2 * hour)))
        assertTrue(data.currentWeatherAlerts(now).isEmpty())
    }
    @Test fun unknownCacheIsLabelledUnconfirmedWhileExplicitEmptyResponseStaysEmpty() {
        val stale = WeatherData(alerts = listOf(warning().copy(pubTime = "2026-10-31T00:00:00Z")),
            blockSources = mapOf("alerts" to "XIAOMI"))
        val clean = stale.withCurrentWeatherAlerts(now)
        assertTrue(clean.alerts.isEmpty()); assertTrue(clean.alertsNeedConfirmation(now))
        assertFalse(clean.blockSources.containsKey("alerts"))
        val cleared = WeatherData(blockSources = mapOf("alerts" to "QWEATHER"), fetchedAt = now)
        assertFalse(cleared.withCurrentWeatherAlerts(now).alertsNeedConfirmation(now))
        assertEquals(cleared, cleared.withCurrentWeatherAlerts(now))
    }
    @Test fun distinctAreasAndWarningTypesRemainVisibleTogether() {
        val alerts = listOf(warning(), warning("wind").copy(title = "大风蓝色预警"), warning("nearby").copy(title = "邻区暴雨黄色预警"))
        assertEquals(alerts, currentWeatherAlerts(alerts, now))
    }
    @Test fun futureEffectiveMessageIsPublishedRatherThanClaimedInForce() {
        val alert = warning().copy(effectiveAt = now + hour, expiresAt = now + 3 * hour, severity = AlertLevel.YELLOW)
        val briefing = Nowcast.briefing(WeatherData(alerts = listOf(alert)), "c", now)!!
        assertTrue(briefing.text.contains("已发布")); assertFalse(briefing.text.contains("生效中"))
    }
    @Test fun publicationAloneDoesNotProveThatAGenericMessageIsInForce() {
        val briefing = Nowcast.briefing(WeatherData(alerts = listOf(warning())), "c", now)!!
        assertTrue(briefing.text.contains("已发布")); assertFalse(briefing.text.contains("生效中"))
    }
    @Test fun oldCacheSchemaRetainsTimesWithoutAcquiringFakeConfirmation() {
        val decoded = Json.decodeFromString<AlertInfo>("""{"title":"预警","pubTime":"2026-10-31T00:00:00Z"}""")
        assertNull(decoded.verifiedAt); assertNull(decoded.status)
        assertTrue(currentWeatherAlerts(listOf(decoded), now).isEmpty())
    }
    @Test fun oldRedWarningCannotOverrideCurrentWeatherBriefing() {
        val stale = warning().copy(pubTime = "2026-10-31T00:00:00Z", severity = AlertLevel.RED)
        assertNotEquals(BriefingKind.ALERT, Nowcast.briefing(WeatherData(current = CurrentWeather(20.0), alerts = listOf(stale)), "c", now)?.kind)
    }
}
