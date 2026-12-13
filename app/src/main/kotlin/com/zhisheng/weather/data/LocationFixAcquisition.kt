package com.zhisheng.weather.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** Every request returns its cancellation action, even for inline callbacks. */
internal fun interface LocationFixRequest {
    /** Active listeners may improve their first result; one-shot requests cannot. */
    fun isContinuous(): Boolean = false
    fun start(onResult: (LocationFix?) -> Unit): () -> Unit
}

/** Publishes usable coordinates immediately, then bounds any requested precision improvement. */
internal suspend fun acquireLocationFix(
    requests: List<LocationFixRequest>,
    cached: List<LocationFix>,
    approximate: Boolean,
    preferStreet: Boolean,
    nowMillis: () -> Long,
    elapsedNanos: () -> Long,
    timeoutMillis: Long = 25_000L,
    cachedGraceMillis: Long = 1_500L,
    precisionGraceMillis: Long = 45_000L,
    onFirstFix: suspend (LocationFix) -> Boolean = { true },
    detailGraceMillis: Long = 3_000L,
    latestCached: (() -> List<LocationFix>)? = null,
    cacheProbeMillis: Long = 3_000L,
    minimumSampleMillis: Long = 0L,
    orderedSamples: Boolean = false,
): LocationFix? {
    var oldestAllowed = minimumSampleMillis
    fun usable(fix: LocationFix) = fix.wallTimeMillis >= oldestAllowed &&
        LocationFixPolicy.acceptsCallback(fix, nowMillis(), elapsedNanos(), approximate)
    fun recent(fix: LocationFix) = LocationFixPolicy.isCurrent(fix, nowMillis(), elapsedNanos())
    fun street(fix: LocationFix) = recent(fix) && LocationFixPolicy.canResolveStreet(fix)
    fun age(fix: LocationFix) = LocationFixPolicy.ageMillis(fix, nowMillis(), elapsedNanos()) ?: Long.MAX_VALUE
    fun accuracy(fix: LocationFix) = fix.accuracyMeters?.takeIf { it.isFinite() && it > 0f } ?: Float.POSITIVE_INFINITY
    fun detailed(fix: LocationFix) = PreciseAddressQuality(true, fix.accuracyMeters, age(fix)).building
    val wantStreet = preferStreet && !approximate
    // A newer cell fix must not hide a still-current GPS/Wi-Fi measurement.
    // Building detail also needs a fresher sample than a street label does.
    val preference = compareByDescending<LocationFix> { wantStreet && detailed(it) }
        .thenByDescending { wantStreet && street(it) }
        .thenByDescending(::recent).thenBy(::accuracy).thenBy(::age)
    fun selectCached(fixes: List<LocationFix>): LocationFix? = if (wantStreet) {
        fixes.filter(::usable).minWithOrNull(preference)
    } else LocationFixPolicy.cachedFix(fixes, nowMillis(), elapsedNanos(), approximate)
    val fallback = selectCached(cached)
    if (fallback != null && age(fallback) <= 10_000 && (!wantStreet || detailed(fallback) && accuracy(fallback) <= 8f)) {
        onFirstFix(fallback)
        return fallback
    }
    if (requests.isEmpty()) {
        if (fallback != null) onFirstFix(fallback)
        return fallback
    }

    data class Reply(val index: Int, val fix: LocationFix?)
    val replies = Channel<Reply>(Channel.UNLIMITED)
    val cancellations = mutableListOf<() -> Unit>()
    val completed = mutableSetOf<Int>()
    var best: LocationFix? = null
    val started = System.nanoTime()
    val hardDeadline = started + timeoutMillis * 1_000_000
    var usableDeadline = fallback?.let {
        started + (if (wantStreet) {
            if (street(it)) minOf(precisionGraceMillis, detailGraceMillis) else precisionGraceMillis
        } else cachedGraceMillis) * 1_000_000
    } ?: Long.MAX_VALUE
    val probePeriod = cacheProbeMillis.coerceIn(1, 45_000) * 1_000_000
    var nextProbe = if (latestCached == null) Long.MAX_VALUE else started + probePeriod
    fun readLatest() = latestCached?.invoke()?.let(::selectCached)
    var published = false
    suspend fun publish(fix: LocationFix): Boolean {
        if (published) return true
        published = true
        if (orderedSamples) oldestAllowed = fix.wallTimeMillis
        return onFirstFix(fix)
    }
    fun result(latest: LocationFix? = null): LocationFix? =
        listOfNotNull(best, fallback, latest).filter(::usable).minWithOrNull(
            if (wantStreet) preference else compareBy<LocationFix>(::age).thenBy(::accuracy))
    try {
        if (fallback != null && !publish(fallback)) return fallback
        requests.forEachIndexed { index, request ->
            try {
                cancellations += request.start { replies.trySend(Reply(index, it)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                replies.trySend(Reply(index, null))
            }
        }
        while (completed.size < requests.size) {
            val deadline = minOf(hardDeadline, usableDeadline)
            val now = System.nanoTime()
            if (now >= deadline) break
            // Some ROMs populate last-known without delivering the same callback.
            // Sample it during the existing foreground wait, without extending the deadline.
            val fix = if (now >= nextProbe) {
                nextProbe = now + probePeriod
                readLatest() ?: continue
            } else {
                val reply = withTimeoutOrNull(((minOf(nextProbe, deadline) - now) / 1_000_000).coerceAtLeast(1)) {
                    replies.receive()
                } ?: continue
                if (reply.index in completed) continue
                if (!requests[reply.index].isContinuous() || reply.fix == null) completed.add(reply.index)
                reply.fix?.takeIf(::usable) ?: continue
            }
            val previous = best
            if (previous == null || !usable(previous) || preference.compare(fix, previous) < 0) best = fix
            val chosen = result() ?: continue
            if (!publish(chosen) || !wantStreet || detailed(chosen) && accuracy(chosen) <= 8f) return chosen
            // Weather already has the first coordinates. Continue listening for a
            // bounded fine fix; repeated callbacks must not extend this deadline.
            val grace = if (detailed(chosen)) minOf(precisionGraceMillis, detailGraceMillis, 1_000L)
                else if (street(chosen)) minOf(precisionGraceMillis, detailGraceMillis) else precisionGraceMillis
            usableDeadline = minOf(usableDeadline, System.nanoTime() + grace * 1_000_000)
        }
        // A provider can update last-known while its foreground callback times out.
        // Check even when a coarse fix was published, under the same freshness policy.
        val late = result(readLatest())
        if (late != null) publish(late)
        return late
    } finally {
        replies.close()
        cancellations.asReversed().forEach { cancel -> runCatching { cancel() } }
    }
}
