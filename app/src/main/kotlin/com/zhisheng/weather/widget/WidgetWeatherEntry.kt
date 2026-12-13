package com.zhisheng.weather.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.zhisheng.weather.ACTION_WIDGET_CALENDAR
import com.zhisheng.weather.ACTION_WIDGET_WEATHER
import com.zhisheng.weather.data.CityRepository
import com.zhisheng.weather.model.City
import kotlinx.coroutines.flow.first

private const val ENTRY_ALIAS = "com.zhisheng.weather.WidgetWeatherEntry"

internal data class WidgetCityEntry(val widgetId: Int, val renderedCityKey: String)

internal fun widgetWeatherEntryIntent(
    context: Context, widgetId: Int, calendar: Boolean, cityKey: String?, hit: String?,
): Intent = Intent(if (calendar) ACTION_WIDGET_CALENDAR else ACTION_WIDGET_WEATHER)
    .setClassName(context, ENTRY_ALIAS)
    .setData(Uri.Builder().scheme("zhisheng").authority("widget").appendPath(widgetId.toString())
        .appendPath(if (calendar) "almanac" else "weather").appendPath(hit ?: "body").build())
    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId).putExtra("city", cityKey)
    .apply { if (calendar && hit != null) putExtra("calendar_date", hit) }

/** Only the non-exported widget alias may request a change to the user's saved city. */
internal fun Intent.widgetCityEntry(): WidgetCityEntry? {
    if (component?.className != ENTRY_ALIAS || !hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID)) return null
    val key = getStringExtra("city") ?: return null
    return WidgetCityEntry(getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1), key)
}

internal suspend fun selectWidgetEntryCity(context: Context, entry: WidgetCityEntry) {
    val config = if (entry.widgetId < 0) WidgetStore.notification(context).config else {
        val instance = WidgetRuntime.instance(context, entry.widgetId) ?: return
        WidgetStore.config(context, instance.id, instance.style)
    }
    // The common "follow current city" tap already has the right selection, even
    // if this launcher is showing old RemoteViews. It needs no city-store write.
    if (config.locationMode == "selected") return
    val selected = CityRepository.selectedCity.first()
    val saved = CityRepository.savedCities()
    val city = widgetCityToSelect(config, entry.renderedCityKey, selected, saved, CityRepository.locatedCityKey.first()) ?: return
    if (saved.any { it.locationKey == city.locationKey }) CityRepository.selectCity(city.locationKey)
    else CityRepository.addCity(city)
}

internal fun widgetCityToSelect(config: WidgetConfig, renderedKey: String, selected: City?, cities: List<City>, locatedKey: String?): City? =
    resolveWidgetCity(config, selected, cities, locatedKey)?.takeIf {
        it.locationKey == renderedKey && it.locationKey != selected?.locationKey
    }
