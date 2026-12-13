package com.zhisheng.weather.ui

import org.junit.Assert.*
import org.junit.Test

class WhatsNewDialogTest {
    @Test fun publicAndPreviewUsersSeeThisEditionOnce() {
        listOf(null, "0.1.6", "0.1.6-formal-1", "0.1.7-start-1", "0.1.7-formal-1", "0.1.7-formal-2").forEach {
            assertTrue("Expected the new guide after $it", releaseNotesPending(it))
        }
        assertFalse(releaseNotesPending(WhatsNewEdition))
        assertEquals("0.1.7", WhatsNewVersion)
        assertEquals("0.1.6 → 0.1.7", WhatsNewVersionRange)
    }

    @Test fun completeNotesCoverTheTwoArchiveSections() {
        val notes = WhatsNewSections.flatMap { it.notes }
        assertEquals(notes.size, notes.distinctBy { it.title }.size)
        val copy = notes.joinToString { it.title + it.detail }
        assertEquals(listOf("天气与预报", "桌面与日历"), WhatsNewSections.map { it.title })
        assertFalse(copy.contains("徽章"))
        listOf("降水概率", "天气预警", "三条", "时日预报", "天气月历", "动态壁纸", "形色", "霞光时刻").forEach {
            assertTrue("Missing release information: $it", copy.contains(it))
        }
    }
}
