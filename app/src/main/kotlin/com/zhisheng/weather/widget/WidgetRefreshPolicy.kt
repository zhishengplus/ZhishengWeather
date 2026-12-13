package com.zhisheng.weather.widget

import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.WeatherData
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield

/** Fixed bindings remain valid independently of the app's saved-city list. */
internal fun widgetRefreshTargets(
    configs: List<WidgetConfig>,
    selected: City?,
    cities: List<City>,
    locatedKey: String?,
    automationInterval: Int?,
): List<Pair<City, Int>> = buildList {
    configs.forEach { config ->
        resolveWidgetCity(config, selected, cities, locatedKey)?.let { add(it to config.intervalMinutes) }
    }
    if (automationInterval != null && selected != null) add(selected to automationInterval)
}

internal fun isCurrentWidgetRefreshCity(city: City, targets: List<Pair<City, Int>>): Boolean =
    targets.any { weatherCityIdentity(it.first) == weatherCityIdentity(city) }

/** null means temporarily unstable; an empty list means a stable context with no bindings. */
internal suspend fun readStableWidgetRefreshTargets(
    contextVersion: () -> Long?,
    read: suspend () -> List<Pair<City, Int>>,
): List<Pair<City, Int>>? {
    repeat(3) {
        val generation = contextVersion()
        if (generation != null) {
            val targets = read()
            if (contextVersion() == generation) return targets
        }
        yield()
    }
    return null
}

internal fun shouldRetryWidgetRefresh(failed: Boolean, runAttemptCount: Int): Boolean =
    failed && runAttemptCount in 0..1

/** Return the cache's deadline, or now when this wake should fetch it. WorkManager
 * enforces a 15-minute minimum between periodic runs, so a wake just before expiry
 * should fetch now rather than reschedule for the remaining few seconds. */
internal fun widgetRefreshDueAt(fetchedAt: Long?, now: Long, intervalMinutes: Int, force: Boolean): Long {
    if (fetchedAt == null || fetchedAt <= 0L || fetchedAt > now) return now
    val deadline = fetchedAt + intervalMinutes * 60_000L
    val age = now - fetchedAt
    if (age <= 10_000L) return deadline
    return if (force || deadline - now <= 60_000L) now else deadline
}

internal fun widgetDeadlineCheckDelay(dueAt: Long, now: Long): Long? =
    (dueAt - now).coerceAtLeast(0L).takeIf {
        // Posting the next 15-minute period may run a few seconds after the
        // fetch timestamp. That small gap does not merit a second work item.
        it < androidx.work.PeriodicWorkRequest.MIN_PERIODIC_INTERVAL_MILLIS - 60_000L
    }

/** Revalidate after the suspending cache write; a changed/deleted binding must not receive old data. */
internal suspend fun publishWidgetRefresh(
    data: WeatherData,
    isCurrent: suspend () -> Boolean,
    save: suspend () -> Unit,
    publish: () -> Unit,
): Boolean {
    if (data.current == null || data.error != null || !isCurrent()) return false
    try {
        save()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        // The independently stored widget snapshot can still display this valid network result.
    }
    currentCoroutineContext().ensureActive()
    if (!isCurrent()) return false
    publish()
    return true
}
