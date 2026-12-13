package com.zhisheng.weather.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// Local display/confirmation budgets, not official expiry times.
internal const val ALERT_CONFIRMATION_MAX_AGE = 3_600_000L
internal const val ALERT_UNBOUNDED_MAX_AGE = 86_400_000L
private const val ALERT_CLOCK_TOLERANCE = 300_000L
private val terminalStatuses = setOf("cancel", "cancelled", "canceled", "expired", "resolved", "lifted", "past", "解除", "取消", "撤销", "过期")
private val activeStatuses = setOf("alert", "active", "alerting", "update", "continue", "continued", "预警中", "生效中")
private val withdrawalTitle = Regex(
    "(?<!未)(?<!不)(?:解除|取消|撤销|终止).*预警|预警.*(?:已解除|已取消|已撤销|已终止)" +
        "|预警(?:信号)?(?:解除|取消|撤销|终止)[。！!]?\\s*$|\\bcancel(?:led|ed)?\\b",
    RegexOption.IGNORE_CASE,
)

internal fun weatherAlertTime(raw: String?, utcOffsetSeconds: Int? = null): Long? {
    val text = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val zone = ZoneOffset.ofTotalSeconds(utcOffsetSeconds?.takeIf { it in -64800..64800 } ?: 8 * 3600)
    if (text.matches(Regex("\\d{14}|\\d{12}"))) {
        val pattern = if (text.length == 14) "uuuuMMddHHmmss" else "uuuuMMddHHmm"
        return runCatching { LocalDateTime.parse(text, DateTimeFormatter.ofPattern(pattern).withResolverStyle(java.time.format.ResolverStyle.STRICT))
            .toInstant(zone).toEpochMilli() }.getOrNull()
    }
    text.toLongOrNull()?.let { return when (text.length) { 10 -> it.takeIf { n -> n > 0 }?.times(1000); 13 -> it.takeIf { n -> n > 0 }; else -> null } }
    return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(text.replace(' ', 'T'), DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(zone).toEpochMilli() }.getOrNull()
}

internal fun AlertInfo.isWithdrawal(): Boolean = status?.trim()?.lowercase(Locale.ROOT) in terminalStatuses || withdrawalTitle.containsMatchIn(title)

/** Null means unavailable as a current warning, not proof that the authority cancelled it. */
internal fun weatherAlertValidUntil(alert: AlertInfo, now: Long, offset: Int? = null): Long? {
    if (alert.title.isBlank() || alert.isWithdrawal()) return null
    val status = alert.status?.trim()?.lowercase(Locale.ROOT)
    if (!status.isNullOrEmpty() && status !in activeStatuses) return null
    val issued = weatherAlertTime(alert.pubTime, offset)
    if (issued != null && issued > now + ALERT_CLOCK_TOLERANCE) return null
    val confirmed = alert.verifiedAt
    if (confirmed != null && (confirmed <= 0 || confirmed > now + ALERT_CLOCK_TOLERANCE || now - confirmed > ALERT_CONFIRMATION_MAX_AGE)) return null
    val expiry = alert.expiresAt ?: when {
        confirmed != null && alert.status?.trim()?.lowercase(Locale.ROOT) in activeStatuses -> confirmed + ALERT_CONFIRMATION_MAX_AGE
        issued != null -> issued + ALERT_UNBOUNDED_MAX_AGE
        else -> return null // A download alone cannot give an undated historical message a lifetime.
    }
    val start = alert.effectiveAt
    if (start != null && (start <= 0 || alert.expiresAt != null && start >= alert.expiresAt)) return null
    if (expiry <= now) return null
    return minOf(expiry, confirmed?.plus(ALERT_CONFIRMATION_MAX_AGE) ?: expiry).takeIf { it > now }
}

private fun AlertInfo.isTimelyMessage(now: Long, offset: Int?): Boolean =
    weatherAlertTime(pubTime, offset)?.let { it > now + ALERT_CLOCK_TOLERANCE } != true &&
        verifiedAt?.let { it <= 0 || it > now + ALERT_CLOCK_TOLERANCE || now - it >= ALERT_CONFIRMATION_MAX_AGE } != true

private fun supersededAlertIds(alerts: List<AlertInfo>, now: Long, offset: Int?): Set<String> =
    alerts.filter { alert ->
        alert.supersedes.isNotEmpty() && (alert.isWithdrawal() || alert.status.equals("update", ignoreCase = true)) &&
            alert.isTimelyMessage(now, offset)
    }.flatMap { it.supersedes }.toSet()

private fun withdrawalsById(alerts: List<AlertInfo>, now: Long, offset: Int?): Map<String, Long> =
    alerts.mapNotNull { alert ->
        val id = alert.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        if (!alert.isWithdrawal() || !alert.isTimelyMessage(now, offset)) return@mapNotNull null
        val issued = weatherAlertTime(alert.pubTime, offset) ?: return@mapNotNull null
        id to issued
    }.groupingBy { it.first }.fold(Long.MIN_VALUE) { latest, (_, issued) -> maxOf(latest, issued) }

private fun AlertInfo.isSuperseded(ids: Set<String>, withdrawals: Map<String, Long>, offset: Int?): Boolean {
    if (id in ids) return true
    val withdrawal = withdrawals[id] ?: return false
    val issued = weatherAlertTime(pubTime, offset) ?: return false
    return issued <= withdrawal
}

internal fun currentWeatherAlerts(alerts: List<AlertInfo>, now: Long, offset: Int? = null): List<AlertInfo> {
    // Replacements/cancellations identify old messages explicitly. Never guess by
    // warning type alone: two areas or issuing authorities may legitimately coexist.
    val superseded = supersededAlertIds(alerts, now, offset)
    val withdrawals = withdrawalsById(alerts, now, offset)
    return alerts.filter { !it.isSuperseded(superseded, withdrawals, offset) && weatherAlertValidUntil(it, now, offset) != null }
}

internal fun WeatherData.currentWeatherAlerts(now: Long): List<AlertInfo> {
    val confirmed = moduleEvidence["alerts"]?.fetchedAt ?: fetchedAt
    return currentWeatherAlerts(alerts.map { if (it.verifiedAt == null && confirmed != null) it.copy(verifiedAt = confirmed) else it }, now, utcOffsetSeconds)
}

internal fun WeatherData.alertsNeedConfirmation(now: Long): Boolean {
    if (sourceDiagnostics["alerts-unverified"] != null) return true
    val confirmed = moduleEvidence["alerts"]?.fetchedAt ?: fetchedAt
    val verified = alerts.map { if (it.verifiedAt == null && confirmed != null) it.copy(verifiedAt = confirmed) else it }
    val superseded = supersededAlertIds(verified, now, utcOffsetSeconds)
    val withdrawals = withdrawalsById(verified, now, utcOffsetSeconds)
    return verified.any { alert ->
        if (alert.isWithdrawal()) return@any alert.verifiedAt == null || !alert.isTimelyMessage(now, utcOffsetSeconds)
        !alert.isSuperseded(superseded, withdrawals, utcOffsetSeconds) && (alert.expiresAt == null || alert.expiresAt > now) &&
            weatherAlertValidUntil(alert, now, utcOffsetSeconds) == null
    }
}

internal fun WeatherData.withCurrentWeatherAlerts(now: Long): WeatherData {
    val current = currentWeatherAlerts(now)
    if (current == alerts) return this
    val removed = current.size < alerts.size
    val uncertain = alertsNeedConfirmation(now)
    val confirmedClear = !uncertain && alerts.any { it.isWithdrawal() }
    return copy(alerts = current,
        blockSources = if (removed && current.isEmpty() && !confirmedClear) blockSources - "alerts" else blockSources,
        moduleEvidence = if (removed && current.isEmpty() && !confirmedClear) moduleEvidence - "alerts" else moduleEvidence,
        sourceDiagnostics = sourceDiagnostics +
            (if (removed) mapOf("alerts-validity" to "部分预警已到期、已解除或无法确认当前时效，未作为当前预警；请刷新并核对当地气象部门最新发布") else emptyMap()) +
            (if (uncertain) mapOf("alerts-unverified" to "预警资料待更新，请刷新核实") else emptyMap()))
}
