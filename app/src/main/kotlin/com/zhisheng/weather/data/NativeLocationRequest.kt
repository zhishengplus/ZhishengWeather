package com.zhisheng.weather.data

import androidx.core.location.LocationRequestCompat

/** Bounded foreground refinement; network providers can use Wi-Fi for high accuracy too. */
internal fun nativeLocationRequest(provider: String, approximate: Boolean, preferStreet: Boolean): LocationRequestCompat =
    LocationRequestCompat.Builder(1_000L)
        .setQuality(if (!approximate && (preferStreet || provider == "gps"))
            LocationRequestCompat.QUALITY_HIGH_ACCURACY else LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY)
        .setDurationMillis(45_000L)
        .build()
