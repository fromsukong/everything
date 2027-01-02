package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.SkipBlockOutboxPayload
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val BkkIsoFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'+07:00'", Locale.US)

fun formatBkkIso(dt: ZonedDateTime): String =
    dt.withZoneSameInstant(BangkokZone).format(BkkIsoFormatter)

fun parseBkkDateTime(raw: String): ZonedDateTime? =
    runCatching { OffsetDateTime.parse(raw.trim()).atZoneSameInstant(BangkokZone) }
        .getOrElse {
            runCatching { Instant.parse(raw.trim()).atZone(BangkokZone) }.getOrNull()
        }

fun parseBlockRepeatRule(raw: String?): String? =
    when (raw?.trim()?.lowercase(Locale.US)) {
        "daily", "weekdays", "weekly" -> raw.trim().lowercase(Locale.US)
        else -> null
    }

private fun repeatRuleMatches(rule: String, firstDate: LocalDate, candidate: LocalDate): Boolean {
    if (candidate.isBefore(firstDate)) return false
    return when (rule) {
        "daily" -> true
        "weekdays" -> candidate.dayOfWeek != DayOfWeek.SATURDAY && candidate.dayOfWeek != DayOfWeek.SUNDAY
        "weekly" -> ChronoUnit.DAYS.between(firstDate, candidate) % 7L == 0L
        else -> false
    }
}

/**
 * Mirrors Rust `everything_domain::expand_block_series` over the inclusive Bangkok date range
 * `[from, to]`.
 */
fun expandBlockSeriesLocal(
    id: String,
    title: String,
    taskId: String?,
    paraItemId: String?,
    startIso: String,
    endIso: String,
    repeat: String?,
    rev: Long,
    skippedDates: Set<String>,
    from: LocalDate,
    to: LocalDate,
    people: List<BlockPersonDto> = emptyList(),
    repeatUntil: String? = null,
    place: BlockPlaceDto? = null,
): List<PlanBlockDto> {
    if (to.isBefore(from)) return emptyList()
    val startBkk = parseBkkDateTime(startIso)?.truncatedTo(ChronoUnit.SECONDS) ?: return emptyList()
    val endBkk = parseBkkDateTime(endIso)?.truncatedTo(ChronoUnit.SECONDS) ?: return emptyList()
    val duration = Duration.between(startBkk, endBkk)
    if (duration.isZero || duration.isNegative) return emptyList()

    val rangeStart = from.atStartOfDay(BangkokZone).toInstant()
    val rangeEndExcl = to.plusDays(1).atStartOfDay(BangkokZone).toInstant()
    val seriesStartStr = formatBkkIso(startBkk)
    val normRepeat = parseBlockRepeatRule(repeat)

    if (normRepeat == null) {
        return if (endBkk.toInstant().isAfter(rangeStart) && startBkk.toInstant().isBefore(rangeEndExcl)) {
            listOf(
                PlanBlockDto(
                    id = id,
                    title = title,
                    taskId = taskId,
                    paraItemId = paraItemId,
                    startIso = seriesStartStr,
                    endIso = formatBkkIso(endBkk),
                    repeat = null,
                    repeatUntil = null,
                    date = startBkk.toLocalDate().toString(),
                    rev = rev,
                    seriesStartIso = seriesStartStr,
                    people = people,
                    place = place,
                ),
            )
        } else {
            emptyList()
        }
    }

    val cleanUntil = repeatUntil?.trim()?.takeIf { it.length >= 10 }?.take(10)
    val untilDate = cleanUntil?.let(::parseIsoDateOrNull)
    val effectiveTo = if (untilDate != null && untilDate.isBefore(to)) untilDate else to

    val firstDate = startBkk.toLocalDate()
    val startTime = startBkk.toLocalTime()
    val lookBack = from.minusDays(1)
    val scanFrom = if (lookBack.isAfter(firstDate)) lookBack else firstDate
    if (scanFrom.isAfter(effectiveTo)) return emptyList()

    val out = mutableListOf<PlanBlockDto>()
    var cursor = scanFrom
    while (!cursor.isAfter(effectiveTo)) {
        val dateStr = cursor.toString()
        if (repeatRuleMatches(normRepeat, firstDate, cursor) && dateStr !in skippedDates) {
            val occStart = ZonedDateTime.of(cursor, startTime, BangkokZone)
            val occEnd = occStart.plus(duration)
            if (occEnd.toInstant().isAfter(rangeStart) && occStart.toInstant().isBefore(rangeEndExcl)) {
                out.add(
                    PlanBlockDto(
                        id = id,
                        title = title,
                        taskId = taskId,
                        paraItemId = paraItemId,
                        startIso = formatBkkIso(occStart),
                        endIso = formatBkkIso(occEnd),
                        repeat = normRepeat,
                        repeatUntil = cleanUntil,
                        date = dateStr,
                        rev = rev,
                        seriesStartIso = seriesStartStr,
                        people = people,
                        place = place,
                    ),
                )
            }
        }
        cursor = cursor.plusDays(1)
    }
    return out
}

/**
 * Applies non-dead pending block outbox entries in FIFO order onto cached server occurrences
 * so creates, edits, skips, and removes appear immediately while offline.
 */
fun applyPendingOutboxToBlocks(
    baseBlocks: List<PlanBlockDto>,
    pendingEntries: List<OutboxEntity>,
    rangeFrom: LocalDate,
    rangeTo: LocalDate,
    contactNamesById: Map<String, String> = emptyMap(),
    placesById: Map<String, BlockPlaceDto> = emptyMap(),
): List<PlanBlockDto> {
    if (pendingEntries.isEmpty()) return baseBlocks
    val relevant = pendingEntries.filter {
        !it.dead && (
            it.kind == OutboxKind.CREATE_BLOCK ||
                it.kind == OutboxKind.PATCH_BLOCK ||
                it.kind == OutboxKind.REMOVE_BLOCK ||
                it.kind == OutboxKind.SKIP_BLOCK
            )
    }
    if (relevant.isEmpty()) return baseBlocks

    val current = baseBlocks.toMutableList()
    val pendingSkips = mutableMapOf<String, MutableSet<String>>()

    for (entry in relevant) {
        when (entry.kind) {
            OutboxKind.CREATE_BLOCK -> applyCreate(current, entry.payloadJson, rangeFrom, rangeTo, contactNamesById, placesById)
            OutboxKind.PATCH_BLOCK -> applyPatch(current, entry.payloadJson, pendingSkips, rangeFrom, rangeTo, contactNamesById, placesById)
            OutboxKind.REMOVE_BLOCK -> {
                val payload = runCatching {
                    EverythingJson.decodeFromString<RemoveBlockOutboxPayload>(entry.payloadJson)
                }.getOrNull() ?: continue
                current.removeAll { it.id == payload.blockId }
            }
            OutboxKind.SKIP_BLOCK -> {
                val payload = runCatching {
                    EverythingJson.decodeFromString<SkipBlockOutboxPayload>(entry.payloadJson)
                }.getOrNull() ?: continue
                pendingSkips.getOrPut(payload.blockId) { mutableSetOf() }.add(payload.date)
                current.removeAll { it.id == payload.blockId && it.date == payload.date }
            }
        }
    }

    return current.sortedWith(compareBy<PlanBlockDto> { it.startIso }.thenBy { it.id })
}

private fun resolveOutboxPeople(
    contactIds: List<String>,
    contactNamesById: Map<String, String>,
): List<BlockPersonDto> = contactIds
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .map { id -> BlockPersonDto(contactId = id, name = contactNamesById[id]?.trim().orEmpty()) }

private fun resolveOutboxPlace(
    placeId: String?,
    placesById: Map<String, BlockPlaceDto>,
): BlockPlaceDto? {
    val clean = placeId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return placesById[clean] ?: BlockPlaceDto(id = clean)
}

private fun applyCreate(
    current: MutableList<PlanBlockDto>,
    payloadJson: String,
    rangeFrom: LocalDate,
    rangeTo: LocalDate,
    contactNamesById: Map<String, String>,
    placesById: Map<String, BlockPlaceDto>,
) {
    val payload = runCatching {
        EverythingJson.decodeFromString<CreateBlockRequest>(payloadJson)
    }.getOrNull() ?: return
    if (current.any { it.id == payload.id }) return
    current.addAll(
        expandBlockSeriesLocal(
            id = payload.id,
            title = payload.title,
            taskId = payload.taskId,
            paraItemId = payload.paraItemId,
            startIso = payload.startIso,
            endIso = payload.endIso,
            repeat = payload.repeat,
            rev = 0L,
            skippedDates = emptySet(),
            from = rangeFrom,
            to = rangeTo,
            people = resolveOutboxPeople(payload.contactIds, contactNamesById),
            repeatUntil = payload.repeatUntil,
            place = resolveOutboxPlace(payload.placeId, placesById),
        ),
    )
}

private fun applyPatch(
    current: MutableList<PlanBlockDto>,
    payloadJson: String,
    pendingSkips: Map<String, Set<String>>,
    rangeFrom: LocalDate,
    rangeTo: LocalDate,
    contactNamesById: Map<String, String>,
    placesById: Map<String, BlockPlaceDto>,
) {
    val payload = runCatching {
        EverythingJson.decodeFromString<PatchBlockOutboxPayload>(payloadJson)
    }.getOrNull() ?: return
    val matches = current.filter { it.id == payload.blockId }
    if (matches.isEmpty()) return
    val sample = matches.first()

    val newTitle = payload.title ?: sample.title
    val newTaskId = if (payload.setTaskId) payload.taskId else sample.taskId
    val newParaId = if (payload.setParaItemId) payload.paraItemId else sample.paraItemId
    val oldRepeat = parseBlockRepeatRule(sample.repeat)
    val newRepeat = if (payload.setRepeat) parseBlockRepeatRule(payload.repeat) else oldRepeat
    val newRepeatUntil = when {
        newRepeat == null -> null
        payload.setRepeatUntil -> payload.repeatUntil?.trim()?.takeIf { it.isNotEmpty() }?.take(10)
        else -> sample.repeatUntil
    }
    val newPeople = if (payload.setContactIds) {
        resolveOutboxPeople(payload.contactIds.orEmpty(), contactNamesById)
    } else {
        sample.people
    }
    val newPlace = if (payload.setPlaceId) {
        resolveOutboxPlace(payload.placeId, placesById)
    } else {
        sample.place
    }

    val oldSeriesStart = parseBkkDateTime(sample.seriesStartIso ?: sample.startIso) ?: return
    val oldOccStart = parseBkkDateTime(sample.startIso) ?: return
    val oldOccEnd = parseBkkDateTime(sample.endIso) ?: return
    val oldDuration = Duration.between(oldOccStart, oldOccEnd).takeIf { !it.isZero && !it.isNegative } ?: return

    val newSeriesStart = payload.startIso?.let(::parseBkkDateTime)?.truncatedTo(ChronoUnit.SECONDS) ?: oldSeriesStart
    val newSeriesEnd = when {
        payload.endIso != null -> parseBkkDateTime(payload.endIso)?.truncatedTo(ChronoUnit.SECONDS)
        payload.startIso != null -> newSeriesStart.plus(oldDuration)
        else -> oldSeriesStart.plus(oldDuration)
    } ?: return
    val newDuration = Duration.between(newSeriesStart, newSeriesEnd)
    if (newDuration.isZero || newDuration.isNegative) return

    val canPatchInPlace = oldRepeat != null &&
        newRepeat == oldRepeat &&
        newRepeatUntil == sample.repeatUntil &&
        newSeriesStart.toLocalDate() == oldSeriesStart.toLocalDate()

    if (canPatchInPlace) {
        val newSeriesStartIso = formatBkkIso(newSeriesStart)
        val newStartTime = newSeriesStart.toLocalTime()
        for (idx in current.indices) {
            val occ = current[idx]
            if (occ.id != payload.blockId) continue
            val occDate = parseBkkDateTime(occ.startIso)?.toLocalDate() ?: continue
            val nextOccStart = ZonedDateTime.of(occDate, newStartTime, BangkokZone)
            val nextOccEnd = nextOccStart.plus(newDuration)
            current[idx] = occ.copy(
                title = newTitle,
                taskId = newTaskId,
                paraItemId = newParaId,
                startIso = formatBkkIso(nextOccStart),
                endIso = formatBkkIso(nextOccEnd),
                repeatUntil = newRepeatUntil,
                seriesStartIso = newSeriesStartIso,
                people = newPeople,
                place = newPlace,
            )
        }
        return
    }

    current.removeAll { it.id == payload.blockId }
    current.addAll(
        expandBlockSeriesLocal(
            id = sample.id,
            title = newTitle,
            taskId = newTaskId,
            paraItemId = newParaId,
            startIso = formatBkkIso(newSeriesStart),
            endIso = formatBkkIso(newSeriesEnd),
            repeat = newRepeat,
            rev = sample.rev,
            skippedDates = pendingSkips[sample.id].orEmpty(),
            from = rangeFrom,
            to = rangeTo,
            people = newPeople,
            repeatUntil = newRepeatUntil,
            place = newPlace,
        ),
    )
}
