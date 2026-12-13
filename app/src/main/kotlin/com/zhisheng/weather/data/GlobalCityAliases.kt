package com.zhisheng.weather.data

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone
import com.zhisheng.weather.model.City
import java.util.Locale

/** CLDR supplies alternate query names. The coordinates always come from the geocoder. */
internal data class GlobalCityAlias(val name: String, val countryCode: String)

internal object GlobalCityAliases {
    private val names by lazy {
        val locales = listOf(Locale.SIMPLIFIED_CHINESE, Locale.TRADITIONAL_CHINESE).map(TimeZoneNames::getInstance)
        val aliases = mutableMapOf<String, MutableSet<GlobalCityAlias>>()
        val zones = TimeZone.getAvailableIDs().mapNotNull { TimeZone.getCanonicalID(it) }
            .filter { '/' in it && !it.startsWith("Etc/") }.toSortedSet()
        for (zone in zones) {
            val name = zone.substringAfterLast('/').replace('_', ' ')
            val country = TimeZone.getRegion(zone)
            if (country.length != 2) continue
            for (locale in locales) {
                val label = locale.getExemplarLocationName(zone) ?: continue
                val key = normalizePlaceTerm(label)
                if (key.isEmpty() || key == normalizePlaceTerm(name)) continue
                aliases.getOrPut(key) { linkedSetOf() } += GlobalCityAlias(name, country)
            }
        }
        aliases
    }

    fun forQuery(query: String): List<GlobalCityAlias> {
        if (query.none { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) return emptyList()
        return names[normalizePlaceTerm(query).removeSuffix("市")].orEmpty().toList()
    }
}

internal suspend fun lookupCityAlias(query: String, alias: GlobalCityAlias,
    lookup: suspend (String, String?) -> List<City>): List<City> {
    fun key(value: String) = normalizePlaceTerm(value).removeSuffix("市")
    val names = setOf(key(query), key(alias.name))
    return lookup(alias.name, alias.countryCode).filter { city ->
        city.countryCode.equals(alias.countryCode, ignoreCase = true) && key(city.name) in names
    }
}
