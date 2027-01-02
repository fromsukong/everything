package com.fromsukong.everything.tracking

import android.content.Context
import com.fromsukong.everything.data.TrackedEventDao
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.health.HealthAvailability
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Queues calls, text messages, photo and video details, and Health Connect activity. Each source is
 * read only while tracking is on and its own permission is granted, and one that fails is tried
 * again on the next run. Never logs anything it reads.
 */
class PhoneSourceCollector(
    context: Context,
    private val dao: TrackedEventDao,
    private val health: HealthActivityGateway = AndroidHealthActivityGateway(context),
) {
    private val appContext = context.applicationContext
    private val prefs = TrackingPrefs(appContext)
    private val cursors = SourceCursorStore(appContext)
    private val providers = PhoneProviderSources(appContext)

    /** The number of events queued. */
    suspend fun collect(nowMs: Long = System.currentTimeMillis()): Int = mutex.withLock {
        if (!prefs.isEnabled()) return@withLock 0
        var queued = 0
        if (PhoneSourceAccess.hasCalls(appContext)) {
            queued += isolated { collectRows(SOURCE_CALLS, providers.calls, nowMs) }
        }
        if (PhoneSourceAccess.hasSms(appContext)) {
            queued += isolated { collectRows(SOURCE_SMS, providers.sms, nowMs) }
        }
        if (PhoneSourceAccess.hasImages(appContext)) {
            queued += isolated { collectRows(SOURCE_IMAGES, providers.images, nowMs) }
        }
        if (PhoneSourceAccess.hasVideos(appContext)) {
            queued += isolated { collectRows(SOURCE_VIDEOS, providers.videos, nowMs) }
        }
        queued + isolated { collectHealth(nowMs) }
    }

    private suspend fun collectRows(source: String, reader: RowReader, nowMs: Long): Int {
        val cursor = cursors.loadOrStart(source, nowMs)
        val resumedAt = prefs.getResumedAtMs()
        val floor = cursor.floorMs(resumedAt)
        val events = ArrayList<TrackedEventEntity>()
        val taken = HashMap<String, Long>()
        var marker = cursor.markerMs
        reader.read(cursor.fromMs(resumedAt, ROW_OVERLAP_MS), nowMs) { row ->
            marker = maxOf(marker, row.timeMs)
            val isNew = row.id !in cursor.recent && row.id !in taken
            if (isNew && minOf(row.timeMs, row.occurredAtMs) >= floor) {
                // A row that cannot be read is left out rather than stopping the source for good.
                runCatching(row.build).onSuccess { event ->
                    events.add(event)
                    taken[row.id] = row.timeMs
                }
            }
            events.size < MAX_ROWS_PER_SOURCE
        }
        return store(source, events, cursor.advance(marker, taken, ROW_OVERLAP_MS))
    }

    private suspend fun collectHealth(nowMs: Long): Int {
        if (health.availability() != HealthAvailability.AVAILABLE) return 0
        if (cursors.isHealthBackingOff(nowMs)) return 0
        var queued = 0
        try {
            val granted = health.grantedPermissions()
            if (HealthActivityPermissions.STEPS in granted) {
                queued += unlessRefused {
                    collectBuckets(SOURCE_STEPS, nowMs) { from, to ->
                        health.steps(from, to).filter { it.count > 0L }.map(PhoneEventRules::stepsEvent)
                    }
                }
            }
            if (HealthActivityPermissions.HEART_RATE in granted) {
                queued += unlessRefused {
                    collectBuckets(SOURCE_HEART_RATE, nowMs) { from, to ->
                        health.heartRate(from, to).filter { it.samples > 0L }.map(PhoneEventRules::heartRateEvent)
                    }
                }
            }
            if (HealthActivityPermissions.EXERCISE in granted) {
                queued += unlessRefused { collectExercise(nowMs, granted) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Health Connect's read limit, or its service failing: leave it alone for a while.
            cursors.setHealthFailed(nowMs)
        }
        return queued
    }

    /** A permission taken back, or a background read that is not allowed: nothing is marked read. */
    private inline fun unlessRefused(block: () -> Int): Int =
        try {
            block()
        } catch (_: SecurityException) {
            0
        }

    private suspend fun collectBuckets(
        source: String,
        nowMs: Long,
        read: suspend (Long, Long) -> List<TrackedEventEntity>,
    ): Int {
        val cursor = cursors.loadOrStart(source, nowMs)
        // Rounded up, so the bucket in which tracking came back on is not read at all.
        val from = PhoneEventRules.ceilToBucket(cursor.fromMs(prefs.getResumedAtMs(), HEALTH_OVERLAP_MS))
        val settled = PhoneEventRules.floorToBucket(nowMs - PhoneEventRules.HEALTH_SETTLE_MS)
        val to = minOf(settled, from + HEALTH_MAX_SPAN_MS)
        if (from >= to) return 0
        val events = read(from, to).filter {
            it.occurredAtMs >= from && it.occurredAtMs + PhoneEventRules.BUCKET_MS <= to && it.id !in cursor.recent
        }
        val taken = events.associate { it.id to it.occurredAtMs }
        return store(source, events, cursor.advance(to, taken, HEALTH_OVERLAP_MS))
    }

    private suspend fun collectExercise(nowMs: Long, granted: Set<String>): Int {
        val cursor = cursors.loadOrStart(SOURCE_EXERCISE, nowMs)
        val from = cursor.fromMs(prefs.getResumedAtMs(), HEALTH_OVERLAP_MS)
        val settled = nowMs - PhoneEventRules.HEALTH_SETTLE_MS
        if (from >= settled) return 0
        val sessions = health.exercise(from, nowMs)
            .filter { it.startMs >= from && it.endMs <= settled }
            .sortedBy { it.startMs }
        val events = ArrayList<TrackedEventEntity>()
        val taken = HashMap<String, Long>()
        var marker = settled
        for (session in sessions) {
            val id = PhoneEventRules.exerciseId(session)
            if (id in cursor.recent || id in taken) continue
            val totals = health.exerciseTotals(
                session.startMs,
                session.endMs,
                distance = HealthActivityPermissions.DISTANCE in granted,
                energy = HealthActivityPermissions.ENERGY in granted,
            )
            events.add(PhoneEventRules.exerciseEvent(session, totals))
            taken[id] = session.startMs
            if (events.size >= MAX_ROWS_PER_SOURCE) {
                marker = session.startMs
                break
            }
        }
        return store(SOURCE_EXERCISE, events, cursor.advance(marker, taken, HEALTH_OVERLAP_MS))
    }

    /** Queues the events before the cursor moves, so a crash between the two only re-reads them. */
    private suspend fun store(source: String, events: List<TrackedEventEntity>, next: SourceCursor): Int {
        // Tracking may have been switched off while the source was being read.
        if (!prefs.isEnabled()) return 0
        dao.recordAll(events)
        cursors.save(source, next)
        return events.size
    }

    private suspend fun isolated(block: suspend () -> Int): Int =
        runCatchingNonCancellation { block() }.getOrDefault(0)

    companion object {
        const val MAX_ROWS_PER_SOURCE = 500

        /** Read again behind the marker: a long call or a large download is written late. */
        const val ROW_OVERLAP_MS = 24L * 60L * 60L * 1_000L

        /** Read again behind the marker: a watch may sync a day or two late. */
        const val HEALTH_OVERLAP_MS = 48L * 60L * 60L * 1_000L
        const val HEALTH_MAX_SPAN_MS = 7L * 24L * 60L * 60L * 1_000L

        const val SOURCE_CALLS = "calls"
        const val SOURCE_SMS = "sms"
        const val SOURCE_IMAGES = "images"
        const val SOURCE_VIDEOS = "videos"
        const val SOURCE_STEPS = "steps"
        const val SOURCE_HEART_RATE = "heart_rate"
        const val SOURCE_EXERCISE = "exercise"

        private val mutex = Mutex()
    }
}
