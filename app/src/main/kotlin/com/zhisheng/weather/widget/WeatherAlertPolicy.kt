package com.zhisheng.weather.widget

import com.zhisheng.weather.model.AlertInfo
import com.zhisheng.weather.model.currentWeatherAlerts
import com.zhisheng.weather.model.weatherAlertValidUntil
import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
internal data class AlertReceipt(val fingerprint: String, val firstSeen: Long, val lastSeen: Long)
internal data class AlertDelivery(val key: String, val alert: AlertInfo, val expiresAt: Long)
internal data class AlertPlan(val deliveries: List<AlertDelivery>, val activeKeys: Set<String>, val receipts: Map<String, AlertReceipt>,
    val current: List<AlertDelivery> = deliveries)


internal fun planWeatherAlerts(cityKey: String, alerts: List<AlertInfo>, previous: Map<String, AlertReceipt>, now: Long,
                               utcOffsetSeconds: Int? = null): AlertPlan {
    val receipts = previous.filterValues { now - it.lastSeen in 0..7 * 86_400_000L }.toMutableMap()
    val deliveries = mutableListOf<AlertDelivery>()
    val active = mutableSetOf<String>()
    val current = mutableListOf<AlertDelivery>()
    currentWeatherAlerts(alerts, now, utcOffsetSeconds).forEach { alert ->
        // The provider ID identifies an evolving warning; publication/content identifies its revision.
        val key = digest(listOf(cityKey, alert.id?.takeIf(String::isNotBlank) ?: alert.title, alert.type.orEmpty()))
        val content = listOf(alert.title, alert.detail.orEmpty(), alert.pubTime.orEmpty(), alert.level.orEmpty(), alert.severity.name)
        val fingerprint = digest(content + listOf(alert.expiresAt?.toString().orEmpty(), alert.effectiveAt?.toString().orEmpty(), alert.status.orEmpty()))
        val old = receipts[key]
        // Adopt the previous content-only receipt silently on upgrade. After adoption,
        // later changes to official validity are tracked by the new fingerprint.
        val sameRevision = old != null && (old.fingerprint == fingerprint || old.fingerprint == digest(content))
        val firstSeen = old?.takeIf { sameRevision }?.firstSeen ?: now
        val expiry = weatherAlertValidUntil(alert, now, utcOffsetSeconds) ?: return@forEach
        if (!active.add(key)) return@forEach
        val delivery = AlertDelivery(key, alert, expiry)
        current += delivery
        if (!sameRevision) deliveries += delivery
        receipts[key] = AlertReceipt(fingerprint, firstSeen, now)
    }
    return AlertPlan(deliveries, active, receipts, current)
}

private fun digest(parts: List<String>) = MessageDigest.getInstance("SHA-256")
    .digest(parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal enum class NotificationPermissionAction { SAVE, REQUEST, SETTINGS }
internal fun notificationPermissionAction(wantsNotification: Boolean, runtimeRequired: Boolean, granted: Boolean,
    askedBefore: Boolean, showRationale: Boolean, appAllowed: Boolean, channelAllowed: Boolean): NotificationPermissionAction =
    when {
        !wantsNotification -> NotificationPermissionAction.SAVE
        runtimeRequired && !granted -> if (askedBefore && !showRationale) NotificationPermissionAction.SETTINGS else NotificationPermissionAction.REQUEST
        !appAllowed || !channelAllowed -> NotificationPermissionAction.SETTINGS
        else -> NotificationPermissionAction.SAVE
    }
