package com.zhisheng.weather.model

import java.security.MessageDigest
import java.util.Base64

/** Only the home banner reads these receipts. Times are the end of the local dismissal. */
data class HomeAlertVisibility(val allowHiding: Boolean = true, val hiddenUntil: Map<String, Long> = emptyMap()) {
    internal fun visible(cityKey: String?, alerts: List<AlertInfo>, now: Long): List<AlertInfo> {
        if (!allowHiding || cityKey.isNullOrBlank() || hiddenUntil.isEmpty()) return alerts
        return alerts.filterNot { (hiddenUntil[homeAlertRevision(cityKey, it)] ?: 0L) > now }
    }

    internal fun hide(cityKey: String, alert: AlertInfo, now: Long): Map<String, Long> {
        if (!allowHiding || cityKey.isBlank()) return hiddenUntil
        val revision = homeAlertRevision(cityKey, alert)
        // Without an issue date or ID, a future alert can have exactly the same wording.
        val expiry = alert.expiresAt ?: if (alert.pubTime.isNullOrBlank() && alert.id.isNullOrBlank() && alert.effectiveAt == null) {
            now + ALERT_UNBOUNDED_MAX_AGE
        } else Long.MAX_VALUE
        val recent = hiddenUntil.entries.filter { it.value > now && it.key != revision }.takeLast(511)
        return buildMap {
            recent.forEach { put(it.key, it.value) }
            if (expiry > now) put(revision, expiry)
        }
    }
}

internal fun homeAlertRevision(cityKey: String, alert: AlertInfo): String {
    // A new fetch/verification of the same bulletin must not undo the user's choice.
    val fields = listOf(cityKey, alert.id, alert.title, alert.type, alert.pubTime, alert.level,
        alert.severity.name, alert.detail, alert.status, alert.effectiveAt?.toString(), alert.expiresAt?.toString()) +
        alert.supersedes.sorted()
    val bytes = fields.joinToString("") { field -> field.orEmpty().trim().let { "${it.length}:$it" } }.toByteArray(Charsets.UTF_8)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
}
