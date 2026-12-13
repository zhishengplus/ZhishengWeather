package com.zhisheng.weather.model

import org.junit.Assert.*
import org.junit.Test

class HomeAlertVisibilityTest {
    private val now = 1_790_000_000_000L
    private val warning = AlertInfo("大风黄色预警", "停止高空作业", pubTime = now.toString(),
        id = "A", type = "wind", severity = AlertLevel.YELLOW, verifiedAt = now)
    private val hidden = HomeAlertVisibility().let { it.copy(hiddenUntil = it.hide("city1", warning, now)) }

    @Test fun aNewFetchKeepsTheSameRevisionHiddenOnlyInItsCity() {
        val refreshed = warning.copy(verifiedAt = now + 60000)
        assertTrue(hidden.visible("city1", listOf(refreshed), now + 60000).isEmpty())
        assertEquals(listOf(refreshed), hidden.visible("city2", listOf(refreshed), now + 60000))
        assertEquals(listOf(refreshed), hidden.copy(allowHiding = false).visible("city1", listOf(refreshed), now))
    }

    @Test fun anUpdatedOrIndependentWarningShowsEvenWhenTheTitleMatches() {
        val changes = listOf(warning.copy(id = "B"), warning.copy(pubTime = (now + 1000).toString()),
            warning.copy(severity = AlertLevel.ORANGE), warning.copy(detail = "请尽快避险"), warning.copy(status = "update"),
            warning.copy(expiresAt = now + 8000), warning.copy(effectiveAt = now + 500), warning.copy(supersedes = listOf("B")))
        assertEquals(changes, hidden.visible("city1", listOf(warning) + changes, now))
    }

    @Test fun undatedRepeatsExpireAndIndependentDismissalsAccumulate() {
        val undated = warning.copy(id = null, pubTime = null)
        val both = hidden.copy(hiddenUntil = hidden.hide("city1", undated, now))
        assertTrue(both.visible("city1", listOf(undated, warning), now + 100).isEmpty())
        assertEquals(listOf(undated), both.visible("city1", listOf(undated, warning), now + ALERT_UNBOUNDED_MAX_AGE))
        assertEquals(1, both.hide("city1", warning, now + ALERT_UNBOUNDED_MAX_AGE).size)
    }
}
