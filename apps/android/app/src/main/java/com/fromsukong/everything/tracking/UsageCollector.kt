package com.fromsukong.everything.tracking

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.fromsukong.everything.data.TrackedEventDao
import com.fromsukong.everything.data.TrackedEventEntity

/**
 * Collects app foreground/background and screen on/off/unlocked events from UsageStatsManager.
 * Never logs package names or app labels.
 */
object UsageCollector {
    suspend fun collectIfGranted(
        context: Context,
        dao: TrackedEventDao,
        prefs: TrackingPrefs,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        if (!prefs.isEnabled()) return 0
        if (!TrackingStatusHelper.hasUsageAccess(context)) return 0
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0
        val startMs = (prefs.getLastUsageCollectedMs() ?: (nowMs - TrackingRules.USAGE_LOOKBACK_MS))
            .coerceAtMost(nowMs)
        if (startMs >= nowMs) return 0

        val pm = context.packageManager
        val labelCache = HashMap<String, String>()
        val labelFor: (String) -> String = { pkg ->
            labelCache.getOrPut(pkg) {
                runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(pkg).ifBlank { pkg }
            }
        }

        val collected = ArrayList<TrackedEventEntity>()
        val usageEvents = runCatching { manager.queryEvents(startMs, nowMs) }.getOrNull() ?: return 0
        val event = UsageEvents.Event()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val raw = RawUsageEvent(
                eventType = event.eventType,
                timeMs = event.timeStamp,
                packageName = event.packageName.orEmpty(),
            )
            TrackingRules.mapUsageEvent(raw, labelFor)?.let(collected::add)
        }

        if (collected.isNotEmpty()) {
            dao.recordAll(collected)
        }
        prefs.setLastUsageCollectedMs(nowMs)
        return collected.size
    }
}
