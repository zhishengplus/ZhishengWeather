package com.zhisheng.weather

import com.zhisheng.weather.data.XiaomiApi
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ArchiveBoundaryTest {
    @Test fun archiveDoesNotReplaceAnOfficialInstall() {
        assertEquals(20261219, BuildConfig.VERSION_CODE)
        assertEquals("0.1.7", BuildConfig.VERSION_NAME)
        assertEquals("com.zhisheng.weather.archive219", BuildConfig.APPLICATION_ID)
        assertFalse(BuildConfig.CAN_SELF_UPDATE)
        val source = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val manifest = source.resolve("AndroidManifest.xml").readText()
        assertFalse(manifest.contains("REQUEST_INSTALL_PACKAGES"))
        assertFalse(source.resolve("assets/badges").exists())
    }

    @Test fun providerRequiresBothDeveloperInputs() {
        assertEquals(BuildConfig.XM_CLIENT_ID.isNotBlank() && BuildConfig.XM_CLIENT_SIGN.isNotBlank(), XiaomiApi.configured)
        assertTrue(BuildConfig.QW_PRIVATE_KEY.isEmpty())
    }
}
