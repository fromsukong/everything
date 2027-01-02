package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TriState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

enum class BlockEditScope {
    THIS_DAY,
    EVERY_TIME,
}

sealed interface BlockMutation {
    data class Create(val request: CreateBlockRequest) : BlockMutation
    data class Patch(val payload: PatchBlockOutboxPayload) : BlockMutation
    data class Remove(val blockId: String) : BlockMutation
    data class Skip(val blockId: String, val date: String) : BlockMutation
}

data class BlockDraft(
    val title: String,
    val taskId: String? = null,
    val paraItemId: String? = null,
    val date: LocalDate,
    val startTime: LocalTime,
    val durationMinutes: Int = 60,
    val repeat: String? = null,
    val contactIds: List<String> = emptyList(),
    val repeatUntil: TriState<String> = TriState.Absent,
    val placeId: TriState<String> = TriState.Absent,
)

private fun cleanOptValue(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

private fun resolvePatchTriState(field: TriState<String>): Pair<Boolean, String?> = when (field) {
    TriState.Absent -> false to null
    TriState.Clear -> true to null
    is TriState.Value -> true to cleanOptValue(field.value)
}

private fun resolveRepeatUntilPatch(
    cleanRepeat: String?,
    repeatUntil: TriState<String>,
): Pair<Boolean, String?> = when {
    cleanRepeat == null -> if (repeatUntil is TriState.Clear) true to null else false to null
    else -> when (repeatUntil) {
        TriState.Absent -> false to null
        TriState.Clear -> true to null
        is TriState.Value -> {
            val clean = cleanOptValue(repeatUntil.value)?.take(10)
            if (clean != null && parseIsoDateOrNull(clean) != null) true to clean else true to null
        }
    }
}

/**
 * Builds the exact ordered outbox mutations for creating or editing a block:
 * - New block -> [Create].
 * - Non-repeating edit -> [Patch].
 * - Repeating + [BlockEditScope.THIS_DAY] -> [Create] one-off with new id, THEN [Skip] that date.
 * - Repeating + [BlockEditScope.EVERY_TIME] -> [Patch] anchored to `seriesStartIso` date (or the
 *   edited day when the repeat rule changes) + chosen time and duration. When `seriesStartIso` is missing, omits `startIso`/`endIso` from the patch.
 */
fun buildBlockSaveMutations(
    existing: PlanBlockDto?,
    scope: BlockEditScope,
    draft: BlockDraft,
    newId: () -> String = { UUID.randomUUID().toString() },
): List<BlockMutation> {
    val cleanTitle = draft.title.trim().take(200)
    if (cleanTitle.isEmpty()) return emptyList()
    val safeDuration = draft.durationMinutes.coerceIn(1, 24 * 60)
    val cleanTaskId = cleanOptValue(draft.taskId)
    val cleanParaId = cleanOptValue(draft.paraItemId)
    val cleanRepeat = parseBlockRepeatRule(draft.repeat)
    val cleanContactIds = draft.contactIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val (setPlaceId, placeIdValue) = resolvePatchTriState(draft.placeId)
    val (setRepeatUntil, repeatUntilValue) = resolveRepeatUntilPatch(cleanRepeat, draft.repeatUntil)

    if (existing == null) {
        val start = ZonedDateTime.of(draft.date, draft.startTime, BangkokZone)
        val end = start.plusMinutes(safeDuration.toLong())
        val createRepeatUntil = if (cleanRepeat != null && setRepeatUntil) repeatUntilValue else null
        val createPlaceId = if (setPlaceId) placeIdValue else null
        return listOf(
            BlockMutation.Create(
                CreateBlockRequest(
                    id = newId(),
                    title = cleanTitle,
                    taskId = cleanTaskId,
                    paraItemId = cleanParaId,
                    startIso = formatBkkIso(start),
                    endIso = formatBkkIso(end),
                    repeat = cleanRepeat,
                    repeatUntil = createRepeatUntil,
                    contactIds = cleanContactIds,
                    placeId = createPlaceId,
                ),
            ),
        )
    }

    val isRepeating = parseBlockRepeatRule(existing.repeat) != null
    if (!isRepeating) {
        val start = ZonedDateTime.of(draft.date, draft.startTime, BangkokZone)
        val end = start.plusMinutes(safeDuration.toLong())
        return listOf(
            BlockMutation.Patch(
                PatchBlockOutboxPayload(
                    blockId = existing.id,
                    title = cleanTitle,
                    setTaskId = true,
                    taskId = cleanTaskId,
                    setParaItemId = true,
                    paraItemId = cleanParaId,
                    startIso = formatBkkIso(start),
                    endIso = formatBkkIso(end),
                    setRepeat = true,
                    repeat = cleanRepeat,
                    setRepeatUntil = setRepeatUntil,
                    repeatUntil = repeatUntilValue,
                    setContactIds = true,
                    contactIds = cleanContactIds,
                    setPlaceId = setPlaceId,
                    placeId = placeIdValue,
                ),
            ),
        )
    }

    if (scope == BlockEditScope.THIS_DAY) {
        val occDate = existing.date.takeIf { it.length >= 10 }?.take(10)
            ?: parseBkkDateTime(existing.startIso)?.toLocalDate()?.toString()
            ?: draft.date.toString()
        val start = ZonedDateTime.of(draft.date, draft.startTime, BangkokZone)
        val end = start.plusMinutes(safeDuration.toLong())
        val oneOffPlaceId = when (val place = draft.placeId) {
            TriState.Absent -> cleanOptValue(existing.place?.id)
            TriState.Clear -> null
            is TriState.Value -> cleanOptValue(place.value)
        }
        return listOf(
            BlockMutation.Create(
                CreateBlockRequest(
                    id = newId(),
                    title = cleanTitle,
                    taskId = cleanTaskId,
                    paraItemId = cleanParaId,
                    startIso = formatBkkIso(start),
                    endIso = formatBkkIso(end),
                    repeat = null,
                    repeatUntil = null,
                    contactIds = cleanContactIds,
                    placeId = oneOffPlaceId,
                ),
            ),
            BlockMutation.Skip(blockId = existing.id, date = occDate),
        )
    }

    val seriesStart = existing.seriesStartIso?.takeIf { it.isNotBlank() }?.let(::parseBkkDateTime)
    val startIso: String?
    val endIso: String?
    if (seriesStart != null) {
        // A new repeat rule (or none) starts from the edited day; otherwise it would jump back to
        // the first day of the series, which for "Once" hides the block in the past.
        val anchor = if (cleanRepeat == parseBlockRepeatRule(existing.repeat)) {
            seriesStart.toLocalDate()
        } else {
            runCatching { LocalDate.parse(existing.date.take(10)) }.getOrDefault(seriesStart.toLocalDate())
        }
        val patchedStart = ZonedDateTime.of(anchor, draft.startTime, BangkokZone)
        val patchedEnd = patchedStart.plusMinutes(safeDuration.toLong())
        startIso = formatBkkIso(patchedStart)
        endIso = formatBkkIso(patchedEnd)
    } else {
        startIso = null
        endIso = null
    }
    return listOf(
        BlockMutation.Patch(
            PatchBlockOutboxPayload(
                blockId = existing.id,
                title = cleanTitle,
                setTaskId = true,
                taskId = cleanTaskId,
                setParaItemId = true,
                paraItemId = cleanParaId,
                startIso = startIso,
                endIso = endIso,
                setRepeat = true,
                repeat = cleanRepeat,
                setRepeatUntil = setRepeatUntil,
                repeatUntil = repeatUntilValue,
                setContactIds = true,
                contactIds = cleanContactIds,
                setPlaceId = setPlaceId,
                placeId = placeIdValue,
            ),
        ),
    )
}

fun buildBlockRemoveMutations(
    existing: PlanBlockDto,
    scope: BlockEditScope,
): List<BlockMutation> {
    val isRepeating = parseBlockRepeatRule(existing.repeat) != null
    return if (isRepeating && scope == BlockEditScope.THIS_DAY) {
        val occDate = existing.date.takeIf { it.length >= 10 }?.take(10)
            ?: parseBkkDateTime(existing.startIso)?.toLocalDate()?.toString()
            ?: return emptyList()
        listOf(BlockMutation.Skip(blockId = existing.id, date = occDate))
    } else {
        listOf(BlockMutation.Remove(blockId = existing.id))
    }
}

fun snapToHalfHourFloor(time: LocalTime): LocalTime {
    val snappedMinute = if (time.minute >= 30) 30 else 0
    return LocalTime.of(time.hour, snappedMinute)
}

fun snapMinutesToHalfHour(totalMinutes: Int): LocalTime {
    val clamped = totalMinutes.coerceIn(0, 23 * 60 + 59)
    val snapped = (clamped / 30) * 30
    return LocalTime.of(snapped / 60, snapped % 60)
}

fun defaultDayScrollHour(
    selectedDate: LocalDate,
    today: LocalDate,
    now: Instant,
    zone: ZoneId = BangkokZone,
): Int = if (selectedDate == today) {
    (now.atZone(zone).hour - 1).coerceIn(0, 23)
} else {
    7
}
