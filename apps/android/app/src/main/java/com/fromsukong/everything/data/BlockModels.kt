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
        if (payload.setContactIds) {
            put(
                "contactIds",
                buildJsonArray {
                    payload.contactIds.orEmpty().forEach { id -> add(JsonPrimitive(id)) }
                },
            )
        }
    }.toString()
