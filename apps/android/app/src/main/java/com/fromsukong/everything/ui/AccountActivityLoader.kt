package com.fromsukong.everything.ui

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.domain.AccountActivitySnapshot
import com.fromsukong.everything.domain.weekBounds
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.tracking.HealthActivityGateway
import com.fromsukong.everything.tracking.HealthActivityPermissions
import com.fromsukong.everything.tracking.StepsBucket
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlinx.serialization.encodeToString

internal const val ACCOUNT_ACTIVITY_CACHE_KEY = "account_activity_latest"

internal data class AccountActivityReadResult(
    val availability: HealthAvailability,
    val stepsAllowed: Boolean,
    val workoutsAllowed: Boolean,
    val snapshot: AccountActivitySnapshot?,
    val error: String?,
)

/**
 * Pure aggregation for Health Connect steps buckets into today's total and 7-day daily average.
 * Only days with recorded steps (> 0) count toward the average denominator so newly granted
 * Health Connect histories do not artificially look near zero.
 */
internal fun aggregateStepsForDisplay(
    buckets: List<StepsBucket>,
    today: LocalDate,
    zone: ZoneId = BangkokZone,
): Pair<Long?, Long?> {
    if (buckets.isEmpty()) return null to null
    val windowStart = today.minusDays(6)
    val byDay = LinkedHashMap<LocalDate, Long>()
    for (bucket in buckets) {
        if (bucket.count <= 0L) continue
        val day = Instant.ofEpochMilli(bucket.startMs).atZone(zone).toLocalDate()
        if (day.isBefore(windowStart) || day.isAfter(today)) continue
        byDay[day] = (byDay[day] ?: 0L) + bucket.count
    }
    if (byDay.isEmpty()) return null to null
    val stepsToday = byDay[today] ?: 0L
    val avg = byDay.values.average().roundToLong()
    return stepsToday to avg
}

internal suspend fun loadCachedAccountActivity(dao: OutboxDao): AccountActivitySnapshot? {
    val raw = dao.getSnapshot(ACCOUNT_ACTIVITY_CACHE_KEY)?.payloadJson ?: return null
    return runCatching { EverythingJson.decodeFromString<AccountActivitySnapshot>(raw) }.getOrNull()
}

/**
 * Reads steps and workouts for display on Account directly from Health Connect.
 * Intentionally does NOT check "Track my activity".
 */
internal suspend fun readAccountActivity(
    gateway: HealthActivityGateway,
    today: LocalDate,
    nowMs: Long,
    zone: ZoneId = BangkokZone,
): AccountActivityReadResult {
    val availability = gateway.availability()
    if (availability != HealthAvailability.AVAILABLE) {
        return AccountActivityReadResult(
            availability = availability,
            stepsAllowed = false,
            workoutsAllowed = false,
            snapshot = null,
            error = null,
        )
    }
    val grantedResult = runCatchingNonCancellation { gateway.grantedPermissions() }
    val granted = grantedResult.getOrNull()
        ?: return AccountActivityReadResult(
            availability = availability,
            stepsAllowed = false,
            workoutsAllowed = false,
            snapshot = null,
            error = "Health read failed",
        )
    val stepsAllowed = HealthActivityPermissions.STEPS in granted
    val workoutsAllowed = HealthActivityPermissions.EXERCISE in granted
    if (!stepsAllowed && !workoutsAllowed) {
        return AccountActivityReadResult(
            availability = availability,
            stepsAllowed = false,
            workoutsAllowed = false,
            snapshot = null,
            error = null,
        )
    }

    val bounds = weekBounds(today, zone)
    val sevenDayStartMs = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
    val safeEndMs = maxOf(nowMs, bounds.todayStartEpochMs + 1L)

    var stepsToday: Long? = null
    var stepsAvg: Long? = null
    var daysWithData = 0
    var error: String? = null

    if (stepsAllowed) {
        runCatchingNonCancellation {
            gateway.steps(sevenDayStartMs, safeEndMs)
        }.onSuccess { buckets ->
            val (todayCount, avgCount) = aggregateStepsForDisplay(buckets, today, zone)
            stepsToday = todayCount
            stepsAvg = avgCount
            daysWithData = buckets
                .filter { it.count > 0L }
                .map { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }
                .distinct()
                .size
        }.onFailure {
            error = "Health read failed"
        }
    }

    var workoutsThisWeek: Int? = null
    if (workoutsAllowed) {
        val exerciseEndMs = maxOf(nowMs, bounds.startEpochMs + 1L)
        runCatchingNonCancellation {
            gateway.exercise(bounds.startEpochMs, exerciseEndMs)
        }.onSuccess { items ->
            val unique = LinkedHashSet<String>()
            var unnamedCount = 0
            items.forEach { item ->
                if (item.endMs > bounds.startEpochMs && item.startMs < bounds.endEpochMs) {
                    val id = item.recordId.trim()
                    if (id.isNotEmpty()) unique.add(id) else unnamedCount++
                }
            }
            workoutsThisWeek = unique.size + unnamedCount
        }.onFailure {
            error = "Health read failed"
        }
    }

    val snapshot = AccountActivitySnapshot(
        todayDate = today.toString(),
        weekStartDate = bounds.monday.toString(),
        stepsToday = stepsToday,
        stepsSevenDayAvg = stepsAvg,
        stepsDaysWithData = daysWithData,
        workoutsThisWeek = workoutsThisWeek,
        fetchedAtMs = nowMs,
    )
    return AccountActivityReadResult(
        availability = availability,
        stepsAllowed = stepsAllowed,
        workoutsAllowed = workoutsAllowed,
        snapshot = snapshot,
        error = error,
    )
}

internal suspend fun cacheAccountActivity(dao: OutboxDao, snapshot: AccountActivitySnapshot) {
    dao.upsertSnapshot(
        SnapshotEntity(
            key = ACCOUNT_ACTIVITY_CACHE_KEY,
            payloadJson = EverythingJson.encodeToString(snapshot),
            fetchedAtMs = snapshot.fetchedAtMs,
        ),
    )
}
