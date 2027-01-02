package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.SetMoneyRuleRequest
import com.fromsukong.everything.money.SetMoneyTxOverrideRequest
import com.fromsukong.everything.money.parseBahtToSatang
import com.fromsukong.everything.money.spaceToMoneyParam
import kotlinx.serialization.encodeToString

internal fun moneyMonthCacheKey(space: SpaceSelection): String =
    "money_month_latest:${spaceToMoneyParam(space)}"

internal suspend fun loadCachedMoneyMonth(
    dao: OutboxDao,
    space: SpaceSelection,
): MoneyMonthDto? {
    val raw = dao.getSnapshot(moneyMonthCacheKey(space))?.payloadJson ?: return null
    return runCatching { MoneyJson.decodeFromString<MoneyMonthDto>(raw) }.getOrNull()
}

internal suspend fun fetchAndCacheMoneyMonth(
    api: EverythingApi,
    dao: OutboxDao,
    config: ServerConfig,
    space: SpaceSelection,
    monthKey: String,
): Result<MoneyMonthDto> {
    val spaceParam = spaceToMoneyParam(space)
    val result = api.fetchMoneyMonth(config, monthKey, spaceParam)
    result.onSuccess { dto ->
        dao.upsertSnapshot(
            SnapshotEntity(
                key = moneyMonthCacheKey(space),
                payloadJson = MoneyJson.encodeToString(dto),
                fetchedAtMs = System.currentTimeMillis(),
            ),
        )
    }
    return result
}

internal suspend fun submitMoneyBudget(
    api: EverythingApi,
    config: ServerConfig,
    spaceParam: String,
    rawAmount: String,
): Result<Long> {
    val satang = parseBahtToSatang(rawAmount)
        ?: return Result.failure(IllegalArgumentException("Enter a valid Baht amount (0 to remove)."))
    return api.putMoneyBudget(config, spaceParam, satang).map { satang }
}

internal suspend fun submitMoneyTxDecision(
    api: EverythingApi,
    config: ServerConfig,
    tx: MoneyMonthTxDto,
    spaceParam: String,
    treatment: String,
    alwaysForPayee: Boolean,
): Result<Unit> {
    val normalizedSpace = spaceParam.takeIf { it != "all" } ?: "personal"
    // The server derives income and refuses it as a choice, so keeping income sends nothing.
    val chosenTreatment = treatment.takeUnless { it == "income" }
    return if (alwaysForPayee) {
        api.putMoneyRule(
            config,
            SetMoneyRuleRequest(
                payee = tx.name,
                space = normalizedSpace,
                // A rule needs a treatment; the server ignores it for money that defaults to income.
                treatment = chosenTreatment ?: "spend",
            ),
        )
    } else {
        api.putMoneyTxOverride(
            config,
            tx.id,
            SetMoneyTxOverrideRequest(
                space = normalizedSpace,
                treatment = chosenTreatment,
            ),
        )
    }
}
