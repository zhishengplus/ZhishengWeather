package com.zhisheng.weather.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmapStreetLabelTest {
    @Test
    fun townshipAndRoadRemainDistinctAndReadable() {
        assertEquals("晴雨桥街道·晴雨桥路", amapStreetLabel("晴雨桥街道", "晴雨桥路", "晴云市"))
    }

    @Test
    fun emptyOrAdministrativeOnlyResponseDoesNotPretendToBeStreet() {
        assertNull(amapStreetLabel("晴云市", null, "晴云市"))
        assertNull(amapStreetLabel("", " ", "北京"))
    }
}
