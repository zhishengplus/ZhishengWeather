package com.zhisheng.weather.data

import com.zhisheng.weather.model.City
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class LocationLabelOutcome(val cities: List<City>, val failure: PlaceFailure? = null,
    val providerIndex: Int? = null, val preferredFailure: PlaceFailure? = null)

/** Give a preferred service a head start, without letting it consume every fallback's budget. */
internal suspend fun coordinateLocationLabels(
    providers: List<suspend () -> List<City>>,
    totalMillis: Long = 8_000,
    providerMillis: Long = 6_000,
    fallbackDelayMillis: Long = 600,
    isCurrent: suspend () -> Boolean = { true },
): LocationLabelOutcome = coroutineScope {
    data class Reply(val index: Int, val cities: List<City> = emptyList(), val failure: PlaceFailure? = null,
        val cancelled: CancellationException? = null)
    val replies = Channel<Reply>(Channel.UNLIMITED)
    val budget = totalMillis.coerceIn(1, 30_000)
    val deadline = System.nanoTime() + budget * 1_000_000
    val jobs = providers.mapIndexed { index, provider -> launch {
        try {
            delay((index * fallbackDelayMillis.coerceAtLeast(0)).coerceAtMost(budget))
            if (!isCurrent()) { replies.send(Reply(index, failure = PlaceFailure.CONFIG_CHANGED)); return@launch }
            val remaining = (deadline - System.nanoTime()) / 1_000_000
            if (remaining <= 0) { replies.send(Reply(index, failure = PlaceFailure.TIMEOUT)); return@launch }
            val result = withTimeoutOrNull(minOf(providerMillis.coerceAtLeast(1), remaining)) { provider() }
            replies.send(if (result == null) Reply(index, failure = PlaceFailure.TIMEOUT) else Reply(index, cities = result))
        } catch (cancelled: CancellationException) {
            replies.trySend(Reply(index, cancelled = cancelled))
        } catch (error: PlaceServiceException) {
            replies.send(Reply(index, failure = error.failure))
        } catch (_: Exception) {
            replies.send(Reply(index, failure = PlaceFailure.UNAVAILABLE))
        }
    } }
    var sawEmpty = false
    var failure = PlaceFailure.UNAVAILABLE
    val finished = BooleanArray(providers.size)
    val available = sortedMapOf<Int, List<City>>()
    val failures = mutableMapOf<Int, PlaceFailure?>()
    fun availableResult(index: Int, cities: List<City>) = LocationLabelOutcome(cities,
        providerIndex = index, preferredFailure = if (index > 0) {
            if (!finished[0]) PlaceFailure.TIMEOUT else failures[0]
        } else null)
    try {
        repeat(providers.size) {
            val remaining = (deadline - System.nanoTime()) / 1_000_000
            val reply = if (remaining > 0) withTimeoutOrNull(remaining.coerceAtLeast(1)) { replies.receive() } else null
            if (reply == null) return@coroutineScope if (!isCurrent())
                LocationLabelOutcome(emptyList(), PlaceFailure.CONFIG_CHANGED)
                else available.entries.firstOrNull()?.let { availableResult(it.key, it.value) }
                    ?: LocationLabelOutcome(emptyList(), PlaceFailure.TIMEOUT, preferredFailure = failures[0] ?: PlaceFailure.TIMEOUT)
            reply.cancelled?.let { throw it }
            if (!isCurrent() || reply.failure == PlaceFailure.CONFIG_CHANGED)
                return@coroutineScope LocationLabelOutcome(emptyList(), PlaceFailure.CONFIG_CHANGED)
            val valid = reply.cities.filter { validSearchCoordinates(it.latitude, it.longitude) && it.name.isNotBlank() }
            finished[reply.index] = true
            failures[reply.index] = reply.failure
            if (valid.isNotEmpty()) available[reply.index] = valid
            // Keep a working personal service preferred. Later replies are ready
            // to use as soon as earlier services fail, rather than starting then.
            for (index in providers.indices) {
                available[index]?.let { return@coroutineScope availableResult(index, it) }
                if (!finished[index]) break
            }
            if (reply.failure == null) sawEmpty = true else failure = reply.failure
        }
        LocationLabelOutcome(emptyList(), if (sawEmpty) null else failure, preferredFailure = failures[0])
    } finally {
        jobs.forEach { it.cancel() }
        replies.close()
    }
}
