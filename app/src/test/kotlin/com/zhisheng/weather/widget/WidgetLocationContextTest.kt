package com.zhisheng.weather.widget

import com.zhisheng.weather.data.SourcePref
import com.zhisheng.weather.model.City
import org.junit.Assert.*
import org.junit.Test

class WidgetLocationContextTest {
    private val city = City("当前位置", "", 35.6, 107.3, "geo:35.600,107.300")
    @Test fun aTapSelectsOnlyTheStillBoundCityShownOnTheWidget() {
        val other = city.copy(name = "北京", locationKey = "beijing")
        val fixed = WidgetConfig(locationMode = "fixed", cityKey = other.locationKey, fixedCity = other)
        assertEquals(other, widgetCityToSelect(fixed, other.locationKey, city, listOf(city), city.locationKey))
        assertNull(widgetCityToSelect(fixed, other.locationKey, other, listOf(other), null))
        assertNull(widgetCityToSelect(fixed, "previous-binding", city, listOf(city), city.locationKey))
        assertNull(widgetCityToSelect(WidgetConfig(), other.locationKey, city, listOf(other), null))
        val located = WidgetConfig(locationMode = "located")
        assertEquals(city, widgetCityToSelect(located, city.locationKey, other, listOf(city, other), city.locationKey))
        assertNull(widgetCityToSelect(located, city.locationKey, other, listOf(city, other), null))
    }
    @Test fun addressOnlyChangeRendersWithoutReschedulingWeatherOrReminders() {
        val label = city.copy(name = "云河区", affiliation = "风岚省", street = "彩虹路", addressSource = "system")
        assertEquals(widgetWeatherContext(city, listOf(city), city.locationKey, SourcePref.AUTO, "c"),
            widgetWeatherContext(label, listOf(label), label.locationKey, SourcePref.AUTO, "c"))
    }
    @Test fun actualCoordinatesAndProviderMappingInvalidateWeatherContext() {
        val base = widgetWeatherContext(city, listOf(city), city.locationKey, SourcePref.AUTO, "c")
        val moved = city.copy(latitude = 38.6)
        assertNotEquals(base, widgetWeatherContext(moved, listOf(moved), moved.locationKey, SourcePref.AUTO, "c"))
        val mapped = city.copy(weatherLocationKey = "weathercn:101")
        assertNotEquals(base, widgetWeatherContext(mapped, listOf(mapped), mapped.locationKey, SourcePref.AUTO, "c"))
    }
}
