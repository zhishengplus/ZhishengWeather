package com.zhisheng.weather.data

/** Only successful fetches consume the normal interval; failures get a short backoff. */
internal class RefreshGate {
    private val successful = linkedMapOf<String, Long>()
    private val failed = linkedMapOf<String, Long>()
    fun shouldFetch(key: String, now: Long, intervalMillis: Long, activeKey: String?, intervalElapsed: Boolean = false): Boolean {
        if (activeKey == key) return false
        failed[key]?.let { return now - it !in 0 until 30_000L }
        // The foreground loop already waited the interval from its previous tick.
        // Reapplying it from request completion would skip every other tick after slow requests.
        if (intervalElapsed) return true
        return successful[key]?.let { now - it !in 0 until intervalMillis } ?: true
    }
    fun success(key: String, now: Long) { remember(successful, key, now); failed.remove(key) }
    fun failure(key: String, now: Long) { remember(failed, key, now) }
    fun clear() { successful.clear(); failed.clear() }
    private fun remember(values: LinkedHashMap<String, Long>, key: String, now: Long) {
        values.remove(key); values[key] = now
        while (values.size > 64) values.remove(values.keys.first())
    }
}
