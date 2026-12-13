package com.zhisheng.weather.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zhisheng.weather.model.AlertInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeAlertStorageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun concurrentReadsSurviveReopenAndTurningOffRestoresAll() = runBlocking {
        val file = folder.root.resolve("home-alerts.preferences_pb")
        val field = SettingsRepository::class.java.getDeclaredField("store").apply { isAccessible = true }
        val original = field.get(SettingsRepository)
        var job = SupervisorJob()
        fun open() = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { file })
        try {
            field.set(SettingsRepository, open())
            val alerts = listOf(AlertInfo("黄色预警", id = "a"), AlertInfo("橙色预警", id = "b"))
            coroutineScope { alerts.forEach { launch { SettingsRepository.hideHomeAlert("c", it) } } }
            job.cancelAndJoin()
            job = SupervisorJob()
            val reopened = open()
            field.set(SettingsRepository, reopened)
            suspend fun prefs() = SettingsRepository.homeAlertVisibility(reopened.data.first())
            val now = System.currentTimeMillis()
            assertTrue(prefs().visible("c", alerts, now).isEmpty())
            SettingsRepository.setAllowHideHomeAlerts(false)
            SettingsRepository.hideHomeAlert("c", alerts.first())
            assertFalse(prefs().allowHiding)
            assertTrue(prefs().hiddenUntil.isEmpty())
            SettingsRepository.setAllowHideHomeAlerts(true)
            assertEquals(alerts, prefs().visible("c", alerts, now))
        } finally {
            job.cancelAndJoin()
            field.set(SettingsRepository, original)
        }
    }
}
