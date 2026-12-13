package com.zhisheng.weather.widget

import org.junit.Assert.*
import org.junit.Test

class WidgetPrecipitationLayoutTest {
    @Test fun onlySupportedKindsCanShowRain() {
        for (kind in WidgetKind.entries) {
            assertEquals(kind in listOf(WidgetKind.BAND, WidgetKind.WEEK, WidgetKind.SCENE),
                widgetPrecipitationVisible(kind, true, Int.MAX_VALUE))
            assertFalse(widgetPrecipitationVisible(kind, false, Int.MAX_VALUE))
        }
    }

    @Test fun eachLayoutReservesItsHeaderAndRainSlot() {
        for ((kind, minimum) in listOf(WidgetKind.BAND to 100, WidgetKind.WEEK to 160, WidgetKind.SCENE to 280)) {
            assertEquals(minimum, widgetPrecipitationMinimumHeight(kind))
            assertFalse(widgetPrecipitationVisible(kind, true, minimum - 1))
            assertTrue(widgetPrecipitationVisible(kind, true, minimum))
            assertTrue(widgetPrecipitationVisible(kind, true, minimum + 1))
            assertFalse(widgetPrecipitationVisible(kind, true, -1))
        }
    }

    @Test fun resizingAndDisablingDoNotLoseSavedChoice() {
        assertTrue(widgetPrecipitationVisible(WidgetKind.WEEK, true, 174))
        assertFalse(widgetPrecipitationVisible(WidgetKind.WEEK, true, 140))
        assertTrue(widgetPrecipitationVisible(WidgetKind.WEEK, true, 174))
        assertFalse(widgetPrecipitationVisible(WidgetKind.WEEK, false, 174))
    }
}
