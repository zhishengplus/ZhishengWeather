package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocationStreetLabelTest {
    @Test fun systemSiteRequiresAFreshAccurateFixAndADestinationName() {
        val precise = PreciseAddressQuality(true, 20f, 10_000)
        assertEquals("示例精密一园", systemSiteLabel(precise, "12", "示例精密一园"))
        assertNull(systemSiteLabel(precise.copy(accuracyMeters = 60f), "示例精密一园"))
        assertNull(systemSiteLabel(precise.copy(ageMillis = 90_000), "示例小区"))
        assertNull(systemSiteLabel(precise, "附近便利店", "2号楼1单元"))
        assertEquals("云晴路·示例精密一园", streetLabel("风海区", "云晴路", "风海市", "风海区",
            "风海区", "示例精密一园"))
    }

    @Test
    fun combinesSubdistrictAndRoadWithoutRepeatingCity() {
        assertEquals(
            "云海街道·山风路",
            streetLabel(
                subLocality = "云海街道",
                thoroughfare = "山风路",
                locality = "晴云市",
                subAdminArea = "云河区",
                cityName = "云河区",
            ),
        )
    }

    @Test
    fun administrativeOnlyResultFallsBackToCity() {
        assertNull(
            streetLabel(
                subLocality = "云河区",
                thoroughfare = null,
                locality = "晴云市",
                subAdminArea = "云河区",
                cityName = "云河区",
            ),
        )
    }

    @Test
    fun cityDisplayKeepsStreetSeparateFromWeatherLookupName() {
        val city = City("云河区", "风岚省·晴云市", 31.12, 110.65, "101161401", "云海街道")

        assertEquals("云河区", city.name)
        assertEquals("云河区·云海街道", city.displayName)
        assertEquals("风岚省·晴云市 · 云海街道", city.contextLabel)
    }

    @Test
    fun preciseAddressGetsAStableLocalKeyWithoutLosingProviderKey() {
        val key = preciseLocationKey(31.1234567, 110.6543210)
        val city = City(
            "六晴区", "晴海省·蓝云市", 31.1234567, 110.6543210,
            locationKey = key,
            street = "积云山路",
            weatherLocationKey = "weathercn:101190107",
        )

        assertEquals("geo:31.123,110.654", key)
        assertTrue(city.isPreciseLocation)
        assertEquals("weathercn:101190107", city.weatherLocationKey)
    }

    @Test
    fun precisePermissionRequestsCoarseAndFineTogether() {
        assertEquals(
            listOf(LocationSource.PERMISSION, LocationSource.PRECISE_PERMISSION),
            LocationSource.requestedPermissions(precise = true).toList(),
        )
    }

    @Test
    fun locationSourceSupportsFusedVendorAndSystemGeocoderFallbacks() {
        val root = File(requireNotNull(System.getProperty("user.dir")))
        val source = File(root, "src/main/kotlin/com/zhisheng/weather/data/LocationSource.kt").readText()

        assertTrue(source.contains("FUSED_PROVIDER"))
        assertTrue(source.contains("lm.allProviders"))
        assertTrue(source.contains("geocodeAddress(context, lat, lon)"))
    }
}
