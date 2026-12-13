package com.zhisheng.weather.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.zhisheng.weather.ui.DisplayPrefs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkyBirdPreferenceTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun birdStartsEnabledAndExplicitChoiceSurvivesReopenWithoutHidingWeather() = runBlocking {
        val file = folder.root.resolve("sky-bird.preferences_pb")
        val field = SettingsRepository::class.java.getDeclaredField("store").apply { isAccessible = true }
        val original = field.get(SettingsRepository)
        val enabled = booleanPreferencesKey("sky_bird_enabled")
        val precipitation = booleanPreferencesKey("show_precip")
        var job = SupervisorJob()
        fun open() = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { file })
        try {
            field.set(SettingsRepository, open())
            assertTrue(DisplayPrefs().skyBirdEnabled)
            assertTrue(SettingsRepository.skyBirdEnabled.first())
            SettingsRepository.setShowPrecip(true)
            SettingsRepository.setSkyBirdEnabled(false)
            assertFalse(SettingsRepository.skyBirdEnabled.first())
            job.cancelAndJoin()
            job = SupervisorJob()
            val reopened = open()
            field.set(SettingsRepository, reopened)
            assertEquals(false, reopened.data.first()[enabled])
            assertEquals(true, reopened.data.first()[precipitation])
            SettingsRepository.setSkyBirdEnabled(true)
            assertEquals(true, reopened.data.first()[enabled])
        } finally {
            job.cancelAndJoin()
            field.set(SettingsRepository, original)
        }
    }
}
