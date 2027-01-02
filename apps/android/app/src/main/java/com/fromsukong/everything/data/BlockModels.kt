package com.fromsukong.everything.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

@Serializable
data class BlockPersonDto(
    val contactId: String,
    val name: String = "",
) {
    override fun toString(): String = "BlockPersonDto(contactId=$contactId, name=<redacted>)"
}

@Serializable
data class BlockPlaceDto(
    val id: String,
    val name: String = "",
    val mapsUrl: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
) {
    override fun toString(): String =
        "BlockPlaceDto(" +
            "id=$id, " +
            "name=<redacted>, " +
            "mapsUrl=${if (mapsUrl != null) "<redacted>" else "null"}, " +
            "lat=${if (lat != null) "<redacted>" else "null"}, " +
            "lng=${if (lng != null) "<redacted>" else "null"})"
}

@Serializable
data class PlanBlockDto(
    val id: String,
    val title: String,
    val taskId: String? = null,
    val paraItemId: String? = null,
    val startIso: String,
    val endIso: String,
    val repeat: String? = null,
    val date: String = "",
    val rev: Long = 0L,
    val seriesStartIso: String? = null,
    val people: List<BlockPersonDto> = emptyList(),
    val repeatUntil: String? = null,
    val place: BlockPlaceDto? = null,
)

@Serializable
data class BlocksListResponse(
    val blocks: List<PlanBlockDto> = emptyList(),
)

@Serializable
data class BlockResponse(
    val block: PlanBlockDto,
)

@Serializable
data class CreateBlockRequest(
    val id: String,
    val title: String,
    val taskId: String? = null,
    val paraItemId: String? = null,
    val startIso: String,
    val endIso: String,
    val repeat: String? = null,
    val contactIds: List<String> = emptyList(),
    val repeatUntil: String? = null,
    val placeId: String? = null,
)

@Serializable
data class PatchBlockOutboxPayload(
    val blockId: String,
    val title: String? = null,
    val setTaskId: Boolean = false,
    val taskId: String? = null,
    val setParaItemId: Boolean = false,
    val paraItemId: String? = null,
    val startIso: String? = null,
    val endIso: String? = null,
    val setRepeat: Boolean = false,
    val repeat: String? = null,
    val setContactIds: Boolean = false,
    val contactIds: List<String>? = null,
    val setRepeatUntil: Boolean = false,
    val repeatUntil: String? = null,
    val setPlaceId: Boolean = false,
    val placeId: String? = null,
)

@Serializable
data class RemoveBlockOutboxPayload(
    val blockId: String,
)

@Serializable
data class SkipBlockOutboxPayload(
    val blockId: String,
    val date: String,
)

internal fun buildPatchBlockJson(payload: PatchBlockOutboxPayload): String =
    buildJsonObject {
        payload.title?.let { put("title", JsonPrimitive(it)) }
        if (payload.setTaskId) {
            put("taskId", payload.taskId?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setParaItemId) {
            put("paraItemId", payload.paraItemId?.let(::JsonPrimitive) ?: JsonNull)
        }
        payload.startIso?.let { put("startIso", JsonPrimitive(it)) }
        payload.endIso?.let { put("endIso", JsonPrimitive(it)) }
        if (payload.setRepeat) {
            put("repeat", payload.repeat?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setRepeatUntil) {
            val clean = payload.repeatUntil?.trim()?.takeIf { it.isNotEmpty() }
            put("repeatUntil", clean?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setContactIds) {
            put(
                "contactIds",
                buildJsonArray {
                    payload.contactIds.orEmpty().forEach { id -> add(JsonPrimitive(id)) }
                },
            )
        }
        if (payload.setPlaceId) {
            val clean = payload.placeId?.trim()?.takeIf { it.isNotEmpty() }
            put("placeId", clean?.let(::JsonPrimitive) ?: JsonNull)
        }
    }.toString()
