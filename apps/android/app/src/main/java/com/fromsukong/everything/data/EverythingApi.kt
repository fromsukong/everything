package com.fromsukong.everything.data

import com.fromsukong.everything.calendar.CalendarEventRequestResultBody
import com.fromsukong.everything.calendar.CalendarEventRequestsResponse
import com.fromsukong.everything.calendar.DeviceCalendarEventsResponse
import com.fromsukong.everything.calendar.DeviceCalendarSyncRequest
import com.fromsukong.everything.calendar.PutEventPeopleRequest
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactHistoryResponse
import com.fromsukong.everything.money.ContactMeetingRequest
import com.fromsukong.everything.money.ContactResponse
import com.fromsukong.everything.money.ContactsListResponse
import com.fromsukong.everything.money.buildPutContactJson
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyStatementJson
import com.fromsukong.everything.money.MoneyStatementRequest
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.money.OweResponse
import com.fromsukong.everything.money.OwesListResponse
import com.fromsukong.everything.money.PostMoneyNotificationsRequest
import com.fromsukong.everything.money.PutContactRequest
import com.fromsukong.everything.money.PutMoneyHoldingRequest
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.money.SetMoneyBudgetRequest
import com.fromsukong.everything.money.SetMoneyRuleRequest
import com.fromsukong.everything.money.SetMoneyTxOverrideRequest
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.tracking.ActivityBatchResponse
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class HttpStatusException(
    val code: Int,
    val detail: String,
) : IOException("HTTP $code: $detail") {
    val isAuthError: Boolean get() = code == 401 || code == 403
    val isConflict: Boolean get() = code == 409
    val isNotFound: Boolean get() = code == 404
    val isRetryable: Boolean get() = code == 408 || code == 429 || code >= 500
    val isPermanentClientError: Boolean get() = code in 400..499 && !isAuthError && code != 408 && code != 429
}

class EverythingApi(
    private val client: OkHttpClient = defaultHttpClient(),
) {
    suspend fun checkHealth(baseUrl: String): Result<HealthResponse> =
        executeGet(
            baseUrl = baseUrl,
            pathSegments = listOf("health"),
            bearerToken = null,
        ) { body ->
            EverythingJson.decodeFromString<HealthResponse>(body)
        }

    suspend fun fetchToday(config: ServerConfig): Result<TodayResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "today"),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<TodayResponse>(body)
        }

    suspend fun listTasks(
        config: ServerConfig,
        limit: Int = 20,
        status: String? = null,
    ): Result<TasksListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks"),
            bearerToken = config.bearerToken,
            queryParams = buildMap {
                put("limit", limit.coerceIn(1, 200).toString())
                if (!status.isNullOrBlank()) put("status", status)
            },
        ) { body ->
            EverythingJson.decodeFromString<TasksListResponse>(body)
        }

    suspend fun listPara(config: ServerConfig, limit: Int = 200): Result<ParaListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "para"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("limit" to limit.coerceIn(1, 250).toString()),
        ) { body ->
            EverythingJson.decodeFromString<ParaListResponse>(body)
        }

    /**
     * Updates a PARA project or area via `POST /v1/para`, sending back every stored required/known
     * field so nothing is wiped and using tri-state semantics for period dates and color.
     */
    suspend fun upsertPara(
        config: ServerConfig,
        item: ParaItemDto,
        startDatePatch: DatePatch = DatePatch.Keep,
        targetDatePatch: DatePatch = DatePatch.Keep,
        colorPatch: ColorPatch = ColorPatch.Keep,
    ): Result<ParaItemDto> {
        val body = buildParaUpsertJson(item, startDatePatch, targetDatePatch, colorPatch)
        return executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "para"),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = null,
            includeErrorBody = false,
        ) { raw ->
            EverythingJson.decodeFromString<ParaItemResponse>(raw).item
        }
    }

    suspend fun putParaImage(
        config: ServerConfig,
        paraId: String,
        jpegBytes: ByteArray,
    ): Result<ParaImageMetaDto> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "para", paraId, "image"), emptyMap())
            val request = Request.Builder()
                .url(url)
                .put(jpegBytes.toRequestBody(JPEG_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", "image/jpeg")
                .build()
            executeRequest(request, includeErrorBody = false) { raw ->
                EverythingJson.decodeFromString<ParaImageResponse>(raw).image
            }
        }
    }

    suspend fun getParaImage(
        config: ServerConfig,
        paraId: String,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "para", paraId, "image"), emptyMap())
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Authorization", "Bearer ${config.bearerToken}")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, "request failed")
                }
                response.body?.bytes() ?: ByteArray(0)
            }
        }
    }

    suspend fun deleteParaImage(
        config: ServerConfig,
        paraId: String,
    ): Result<Unit> = executeDelete(
        baseUrl = config.baseUrl,
        pathSegments = listOf("v1", "para", paraId, "image"),
        bearerToken = config.bearerToken,
        queryParams = emptyMap(),
        includeErrorBody = false,
    )

    suspend fun fetchHealthSummary(config: ServerConfig): Result<HealthSummaryDto> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "summary"),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<HealthSummaryDto>(body)
        }

    suspend fun createTask(
        config: ServerConfig,
        payload: CreateTaskRequest,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { body ->
            EverythingJson.decodeFromString<CreateTaskResponse>(body)
        }

    suspend fun getTask(
        config: ServerConfig,
        taskId: String,
    ): Result<CreateTaskResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", taskId),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<CreateTaskResponse>(body)
        }

    suspend fun completeTask(
        config: ServerConfig,
        taskId: String,
        idempotencyKey: String? = null,
    ): Result<CompleteTaskResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", taskId, "complete"),
            bearerToken = config.bearerToken,
            jsonBody = "",
            idempotencyKey = idempotencyKey,
        ) { body ->
            EverythingJson.decodeFromString<CompleteTaskResponse>(body)
        }

    suspend fun rescheduleTask(
        config: ServerConfig,
        payload: RescheduleTaskOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> {
        val body = buildJsonObject {
            put("plannedDate", JsonPrimitive(payload.plannedDate))
            if (payload.setPlannedTime) {
                put("plannedTime", payload.plannedTime?.let(::JsonPrimitive) ?: JsonNull)
            }
        }.toString()
        return executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", payload.taskId, "reschedule"),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<CreateTaskResponse>(raw)
        }
    }

    suspend fun patchTask(
        config: ServerConfig,
        payload: PatchTaskOutboxPayload,
        expectedRev: Long,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> {
        val body = buildPatchTaskJson(payload, expectedRev)
        return executePatch(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", payload.taskId),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<CreateTaskResponse>(raw)
        }
    }

    suspend fun addTaskItem(
        config: ServerConfig,
        payload: AddTaskItemOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> {
        val body = buildJsonObject {
            put("id", JsonPrimitive(payload.itemId))
            put("title", JsonPrimitive(payload.title))
        }.toString()
        return executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", payload.taskId, "items"),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<CreateTaskResponse>(raw)
        }
    }

    suspend fun setTaskItemDone(
        config: ServerConfig,
        payload: SetTaskItemDoneOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> {
        val body = buildJsonObject {
            put("done", JsonPrimitive(payload.done))
        }.toString()
        return executePatch(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", payload.taskId, "items", payload.itemId),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<CreateTaskResponse>(raw)
        }
    }

    suspend fun removeTaskItem(
        config: ServerConfig,
        payload: RemoveTaskItemOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", payload.taskId, "items", payload.itemId, "remove"),
            bearerToken = config.bearerToken,
            jsonBody = "",
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<CreateTaskResponse>(raw)
        }

    suspend fun fetchItemSuggestions(
        config: ServerConfig,
        limit: Int = 30,
    ): Result<ItemSuggestionsResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", "item-suggestions"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("limit" to limit.coerceIn(1, 200).toString()),
        ) { raw ->
            EverythingJson.decodeFromString<ItemSuggestionsResponse>(raw)
        }

    suspend fun listBlocks(
        config: ServerConfig,
        from: String,
        to: String,
    ): Result<BlocksListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "blocks"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("from" to from, "to" to to),
        ) { raw ->
            EverythingJson.decodeFromString<BlocksListResponse>(raw)
        }

    suspend fun createBlock(
        config: ServerConfig,
        payload: CreateBlockRequest,
        idempotencyKey: String? = null,
    ): Result<BlockResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "blocks"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<BlockResponse>(raw)
        }

    suspend fun patchBlock(
        config: ServerConfig,
        payload: PatchBlockOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<BlockResponse> =
        executePatch(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "blocks", payload.blockId),
            bearerToken = config.bearerToken,
            jsonBody = buildPatchBlockJson(payload),
            idempotencyKey = idempotencyKey,
        ) { raw ->
            EverythingJson.decodeFromString<BlockResponse>(raw)
        }

    suspend fun removeBlock(
        config: ServerConfig,
        blockId: String,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "blocks", blockId, "remove"),
            bearerToken = config.bearerToken,
            jsonBody = "",
            idempotencyKey = idempotencyKey,
        ) { Unit }

    suspend fun skipBlock(
        config: ServerConfig,
        payload: SkipBlockOutboxPayload,
        idempotencyKey: String? = null,
    ): Result<Unit> {
        val body = buildJsonObject {
            put("date", JsonPrimitive(payload.date))
        }.toString()
        return executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "blocks", payload.blockId, "skip"),
            bearerToken = config.bearerToken,
            jsonBody = body,
            idempotencyKey = idempotencyKey,
        ) { Unit }
    }

    suspend fun postSleep(
        config: ServerConfig,
        payload: SleepLogRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "sleep"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { Unit }

    suspend fun deleteSleep(
        config: ServerConfig,
        deviceId: String,
        externalId: String,
    ): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "sleep"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("deviceId" to deviceId, "externalId" to externalId),
        )

    suspend fun postMoneyNotifications(
        config: ServerConfig,
        payload: PostMoneyNotificationsRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "notifications"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
            includeErrorBody = false,
        ) { Unit }

    suspend fun postActivityBatch(
        config: ServerConfig,
        jsonBody: String,
    ): Result<ActivityBatchResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "activity", "batch"),
            bearerToken = config.bearerToken,
            jsonBody = jsonBody,
            idempotencyKey = null,
            includeErrorBody = false,
        ) { raw ->
            if (raw.isBlank()) {
                ActivityBatchResponse()
            } else {
                EverythingJson.decodeFromString<ActivityBatchResponse>(raw)
            }
        }

    suspend fun postMoneyStatement(
        config: ServerConfig,
        payload: MoneyStatementRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "statements"),
            bearerToken = config.bearerToken,
            jsonBody = MoneyStatementJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
            includeErrorBody = false,
        ) { Unit }

    suspend fun fetchMoneySummary(config: ServerConfig): Result<MoneySummaryDto> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "summary"),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<MoneySummaryDto>(body)
        }

    suspend fun postDeviceCalendarSync(
        config: ServerConfig,
        payload: DeviceCalendarSyncRequest,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "calendar", "device-sync"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = null,
            includeErrorBody = false,
        ) { Unit }

    suspend fun fetchDeviceCalendarEvents(
        config: ServerConfig,
        from: String,
        to: String,
    ): Result<DeviceCalendarEventsResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "calendar", "device-events"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("from" to from, "to" to to),
            includeErrorBody = false,
        ) { body ->
            EverythingJson.decodeFromString<DeviceCalendarEventsResponse>(body)
        }

    suspend fun fetchPendingCalendarEventRequests(
        config: ServerConfig,
        deviceId: String,
    ): Result<CalendarEventRequestsResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "calendar", "event-requests"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("status" to "pending", "deviceId" to deviceId),
            includeErrorBody = false,
        ) { body ->
            EverythingJson.decodeFromString<CalendarEventRequestsResponse>(body)
        }

    suspend fun postCalendarEventRequestResult(
        config: ServerConfig,
        requestId: String,
        payload: CalendarEventRequestResultBody,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "calendar", "event-requests", requestId, "result"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = null,
            includeErrorBody = false,
        ) { Unit }

    suspend fun putCalendarEventPeople(
        config: ServerConfig,
        payload: PutEventPeopleRequest,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "calendar", "event-people"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            includeErrorBody = false,
        ) { Unit }

    suspend fun fetchContacts(config: ServerConfig): Result<ContactsListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts"),
            bearerToken = config.bearerToken,
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<ContactsListResponse>(body)
        }

    suspend fun putContact(
        config: ServerConfig,
        id: String,
        payload: PutContactRequest,
    ): Result<ContactResponse> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id),
            bearerToken = config.bearerToken,
            jsonBody = buildPutContactJson(payload),
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<ContactResponse>(body)
        }

    suspend fun deleteContact(config: ServerConfig, id: String): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id),
            bearerToken = config.bearerToken,
            queryParams = emptyMap(),
            includeErrorBody = false,
        )

    suspend fun deleteContactPhoto(config: ServerConfig, id: String): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id, "photo"),
            bearerToken = config.bearerToken,
            queryParams = emptyMap(),
            includeErrorBody = false,
        )

    suspend fun fetchContactPhoto(config: ServerConfig, id: String): Result<ByteArray> =
        executeGetBytes(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id, "photo"),
            bearerToken = config.bearerToken,
            includeErrorBody = false,
        )

    suspend fun putContactPhoto(
        config: ServerConfig,
        id: String,
        jpegBytes: ByteArray,
    ): Result<ContactDto?> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "contacts", id, "photo"), emptyMap())
            val request = Request.Builder()
                .url(url)
                .put(jpegBytes.toRequestBody(JPEG_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", "image/jpeg")
                .build()
            executeRequest(request, includeErrorBody = false) { body -> parseTolerantContact(body) }
        }
    }

    suspend fun fetchContactHistory(
        config: ServerConfig,
        id: String,
        limit: Int = 50,
    ): Result<ContactHistoryResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id, "history"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("limit" to limit.toString()),
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<ContactHistoryResponse>(body)
        }

    suspend fun putContactMeeting(
        config: ServerConfig,
        id: String,
        meetingId: String,
        payload: ContactMeetingRequest,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", id, "meetings", meetingId),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(payload),
            includeErrorBody = false,
        ) { Unit }

    suspend fun deleteContactMeeting(
        config: ServerConfig,
        contactId: String,
        meetingId: String,
    ): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "contacts", contactId, "meetings", meetingId),
            bearerToken = config.bearerToken,
            queryParams = emptyMap(),
            includeErrorBody = false,
        )

    suspend fun fetchMoneyOwes(
        config: ServerConfig,
        contactId: String? = null,
    ): Result<OwesListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "owes"),
            bearerToken = config.bearerToken,
            queryParams = if (!contactId.isNullOrBlank()) mapOf("contactId" to contactId) else emptyMap(),
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<OwesListResponse>(body)
        }

    suspend fun putMoneyOwe(
        config: ServerConfig,
        clientId: String,
        payload: PutOweRequest,
    ): Result<OweResponse> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "owes", clientId),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(payload),
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<OweResponse>(body)
        }

    suspend fun deleteMoneyOwe(config: ServerConfig, clientId: String): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "owes", clientId),
            bearerToken = config.bearerToken,
            queryParams = emptyMap(),
            includeErrorBody = false,
        )

    suspend fun fetchMoneyMonth(
        config: ServerConfig,
        month: String,
        space: String,
    ): Result<MoneyMonthDto> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "month"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("month" to month, "space" to space),
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<MoneyMonthDto>(body)
        }

    suspend fun putMoneyBudget(
        config: ServerConfig,
        space: String,
        amountSatang: Long,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "budgets", space),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(SetMoneyBudgetRequest(amountSatang = amountSatang)),
            includeErrorBody = false,
        ) { Unit }

    suspend fun putMoneyRule(
        config: ServerConfig,
        payload: SetMoneyRuleRequest,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "rules"),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(payload),
            includeErrorBody = false,
        ) { Unit }

    suspend fun putMoneyTxOverride(
        config: ServerConfig,
        txId: String,
        payload: SetMoneyTxOverrideRequest,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "transactions", txId),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(payload),
            includeErrorBody = false,
        ) { Unit }

    suspend fun fetchMoneyHoldings(config: ServerConfig): Result<MoneyHoldingsDto> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "holdings"),
            bearerToken = config.bearerToken,
            includeErrorBody = false,
        ) { body ->
            MoneyJson.decodeFromString<MoneyHoldingsDto>(body)
        }

    suspend fun putMoneyHolding(
        config: ServerConfig,
        id: String,
        payload: PutMoneyHoldingRequest,
    ): Result<Unit> =
        executePut(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "holdings", id),
            bearerToken = config.bearerToken,
            jsonBody = MoneyJson.encodeToString(payload),
            includeErrorBody = false,
        ) { Unit }

    suspend fun removeMoneyHolding(config: ServerConfig, id: String): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "money", "holdings", id, "remove"),
            bearerToken = config.bearerToken,
            jsonBody = "",
            idempotencyKey = null,
            includeErrorBody = false,
        ) { Unit }

    suspend fun postWeight(
        config: ServerConfig,
        payload: WeightLogRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "weight"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { Unit }

    suspend fun deleteWeight(
        config: ServerConfig,
        deviceId: String,
        externalId: String,
    ): Result<Unit> =
        executeDelete(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "weight"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("deviceId" to deviceId, "externalId" to externalId),
        )

    private suspend fun <T> executeGet(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String?,
        queryParams: Map<String, String> = emptyMap(),
        includeErrorBody: Boolean = true,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, queryParams)
            val requestBuilder = Request.Builder()
                .url(url)
                .get()
            if (!bearerToken.isNullOrBlank()) {
                requestBuilder.header("Authorization", "Bearer $bearerToken")
            }
            executeRequest(requestBuilder.build(), includeErrorBody = includeErrorBody, parser = parser)
        }
    }

    private suspend fun executeGetBytes(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String?,
        queryParams: Map<String, String> = emptyMap(),
        includeErrorBody: Boolean = false,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, queryParams)
            val requestBuilder = Request.Builder()
                .url(url)
                .get()
            if (!bearerToken.isNullOrBlank()) {
                requestBuilder.header("Authorization", "Bearer $bearerToken")
            }
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = if (includeErrorBody) {
                        response.body?.string()?.trim()?.take(200).orEmpty().ifEmpty { response.message }
                    } else {
                        "request failed"
                    }
                    throw HttpStatusException(response.code, detail)
                }
                response.body?.bytes() ?: ByteArray(0)
            }
        }
    }

    private suspend fun <T> executePut(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String,
        jsonBody: String,
        includeErrorBody: Boolean = false,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, emptyMap())
            val body = jsonBody.toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(url)
                .put(body)
                .header("Authorization", "Bearer $bearerToken")
                .header("Content-Type", "application/json")
                .build()
            executeRequest(request, includeErrorBody = includeErrorBody, parser = parser)
        }
    }

    private suspend fun <T> executePost(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String,
        jsonBody: String,
        idempotencyKey: String?,
        includeErrorBody: Boolean = true,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, emptyMap())
            val body = if (jsonBody.isEmpty()) ByteArray(0).toRequestBody(null) else jsonBody.toRequestBody(JSON_MEDIA_TYPE)
            val requestBuilder = Request.Builder()
                .url(url)
                .post(body)
                .header("Authorization", "Bearer $bearerToken")
            if (jsonBody.isNotEmpty()) {
                requestBuilder.header("Content-Type", "application/json")
            }
            if (!idempotencyKey.isNullOrBlank()) {
                requestBuilder.header("Idempotency-Key", idempotencyKey)
            }
            executeRequest(requestBuilder.build(), includeErrorBody = includeErrorBody, parser = parser)
        }
    }

    private suspend fun <T> executePatch(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String,
        jsonBody: String,
        idempotencyKey: String?,
        includeErrorBody: Boolean = true,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, emptyMap())
            val body = jsonBody.toRequestBody(JSON_MEDIA_TYPE)
            val requestBuilder = Request.Builder()
                .url(url)
                .patch(body)
                .header("Authorization", "Bearer $bearerToken")
                .header("Content-Type", "application/json")
            if (!idempotencyKey.isNullOrBlank()) {
                requestBuilder.header("Idempotency-Key", idempotencyKey)
            }
            executeRequest(requestBuilder.build(), includeErrorBody = includeErrorBody, parser = parser)
        }
    }

    private suspend fun executeDelete(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String,
        queryParams: Map<String, String>,
        includeErrorBody: Boolean = true,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(baseUrl, pathSegments, queryParams)
            val request = Request.Builder()
                .url(url)
                .delete()
                .header("Authorization", "Bearer $bearerToken")
                .build()
            executeRequest(request, includeErrorBody = includeErrorBody) { Unit }
        }
    }

    private fun buildUrl(
        baseUrl: String,
        pathSegments: List<String>,
        queryParams: Map<String, String>,
    ): okhttp3.HttpUrl {
        val normalized = normalizeBaseUrl(baseUrl)
        require(isAllowedServerUrl(normalized)) {
            SERVER_URL_POLICY_MESSAGE
        }
        val parsed = normalized.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid server URL")
        val builder = parsed.newBuilder()
        pathSegments.forEach { segment -> builder.addPathSegment(segment) }
        queryParams.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun <T> executeRequest(
        request: Request,
        includeErrorBody: Boolean = true,
        parser: (String) -> T,
    ): T {
        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = if (includeErrorBody) {
                    rawBody.trim().take(200).ifEmpty { response.message }
                } else {
                    "request failed"
                }
                throw HttpStatusException(response.code, detail)
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
        private const val TIMEOUT_SECONDS = 10L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}

internal fun parseTolerantContact(rawBody: String): ContactDto? {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return null
    runCatching { MoneyJson.decodeFromString<ContactResponse>(trimmed) }.getOrNull()?.let { return it.contact }
    return runCatching { MoneyJson.decodeFromString<ContactDto>(trimmed) }.getOrNull()
}

internal fun buildPatchTaskJson(payload: PatchTaskOutboxPayload, expectedRev: Long): String =
    buildJsonObject {
        put("expectedRev", JsonPrimitive(expectedRev))
        payload.title?.let { put("title", JsonPrimitive(it)) }
        payload.status?.let { put("status", JsonPrimitive(it)) }
        if (payload.setDueDate) {
            put("dueDate", payload.dueDate?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setPlannedDate) {
            put("plannedDate", payload.plannedDate?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setPlannedTime) {
            put("plannedTime", payload.plannedTime?.let(::JsonPrimitive) ?: JsonNull)
        }
        payload.notify?.let { put("notify", JsonPrimitive(it)) }
        if (payload.setRepeat) {
            put("repeat", payload.repeat?.let(::JsonPrimitive) ?: JsonNull)
        }
        if (payload.setParaItemId) {
            put("paraItemId", payload.paraItemId?.let(::JsonPrimitive) ?: JsonNull)
        }
    }.toString()

@Serializable
private data class ParaItemResponse(
    val item: ParaItemDto,
)

@Serializable
data class ParaImageMetaDto(
    val mime: String = "image/jpeg",
    val updatedAt: String = "",
)

@Serializable
private data class ParaImageResponse(
    val image: ParaImageMetaDto,
)

internal fun buildParaUpsertJson(
    item: ParaItemDto,
    startDatePatch: DatePatch = DatePatch.Keep,
    targetDatePatch: DatePatch = DatePatch.Keep,
    colorPatch: ColorPatch = ColorPatch.Keep,
): String = buildJsonObject {
    put("id", JsonPrimitive(item.id))
    put("slug", JsonPrimitive(item.slug))
    put("title", JsonPrimitive(item.title))
    put("type", JsonPrimitive(item.type))
    put("status", JsonPrimitive(item.status))
    item.parentId?.let { put("parentId", JsonPrimitive(it)) }
    item.role?.let { put("role", JsonPrimitive(it)) }
    item.driveFolderId?.let { put("driveFolderId", JsonPrimitive(it)) }
    put(
        "githubRepos",
        kotlinx.serialization.json.JsonArray(item.githubRepos.map(::JsonPrimitive)),
    )
    item.obsidianPath?.let { put("obsidianPath", JsonPrimitive(it)) }
    put("reviewCadenceDays", JsonPrimitive(item.reviewCadenceDays))
    item.lastActivityAt?.let { put("lastActivityAt", JsonPrimitive(it)) }
    when (startDatePatch) {
        DatePatch.Keep -> Unit
        DatePatch.Clear -> put("startDate", JsonNull)
        is DatePatch.Set -> put("startDate", JsonPrimitive(startDatePatch.date))
    }
    when (targetDatePatch) {
        DatePatch.Keep -> Unit
        DatePatch.Clear -> put("targetDate", JsonNull)
        is DatePatch.Set -> put("targetDate", JsonPrimitive(targetDatePatch.date))
    }
    when (colorPatch) {
        ColorPatch.Keep -> Unit
        ColorPatch.Clear -> put("color", JsonNull)
        is ColorPatch.Set -> put("color", JsonPrimitive(colorPatch.hex))
    }
}.toString()
