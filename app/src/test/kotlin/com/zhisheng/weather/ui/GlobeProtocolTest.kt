package com.zhisheng.weather.ui

import org.junit.Assert.*
import org.junit.Test

class GlobeProtocolTest {
    @Test fun framesAreBoundedSortedAndDatedRatherThanTrustingLabels() {
        val frames = globeRadarFrames("""[{"time":900,"label":"fake"},{"time":800},{"time":900},{"time":9999999999},{"time":{}}]""", 1000)
        assertEquals(listOf(800L, 900L), frames.map { it.timeSeconds })
        assertTrue(frames.last().label().matches(Regex("[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}")))
    }
    @Test fun invalidFramesAndOversizedBridgesAreIgnored() {
        assertTrue(globeRadarFrames("broken").isEmpty())
        assertTrue(globeRadarFrames(" ".repeat(20_000)).isEmpty())
        assertTrue(globeRadarFrames("""[{"time":-1},{"time":30000}]""", 20000).isEmpty())
    }
    @Test fun largeFrameListsDoNotCreateUnlimitedNativeOrGpuState() {
        val raw = (0 until 100).joinToString(",", "[", "]") { "{\"time\":${10000 + it}}" }
        assertEquals(24, globeRadarFrames(raw, 10100).size)
    }
    @Test fun statusAllowsOnlyKnownLayersAndBoundsMessageLength() {
        assertEquals("radar" to "暂不可用", globeLayerStatus("""{"layer":"radar","text":"暂不可用"}"""))
        assertNull(globeLayerStatus("""{"layer":"other","text":"x"}"""))
        assertNull(globeLayerStatus("bad"))
    }
    @Test fun attributionCannotNavigateTheBridgedPageToArbitrarySites() {
        assertTrue(globeAttributionLink("https://www.rainviewer.com/"))
        assertFalse(globeAttributionLink("https://www.rainviewer.com.evil.example/"))
        assertFalse(globeAttributionLink("javascript:alert(1)"))
        assertFalse(globeAttributionLink("https://evil@www.esri.com/"))
        assertFalse(globeAttributionLink("http://www.esri.com/"))
    }
    @Test fun globeUsesContentNavigationAndHasItsOwnSlot() {
        assertTrue(AppScreen.GLOBE.opensFromContent())
        assertNotEquals(AppScreen.TYPHOON.navSlot(), AppScreen.GLOBE.navSlot())
    }
}
