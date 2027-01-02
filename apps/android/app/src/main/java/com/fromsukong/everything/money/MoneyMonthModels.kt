package com.fromsukong.everything.money

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class MoneyHistoryPointDto(
    val month: String,
    val spentSatang: Long = 0,
)

@Serializable
data class MoneyMonthPayeeDto(
    val name: String,
    val count: Int = 0,
    val spentSatang: Long = 0,
)

@Serializable
data class MoneyMonthTxDto(
    val id: String,
    val occurredAt: String,
    val amountSatang: Long,
    val myAmountSatang: Long? = null,
    val name: String,
    val note: String? = null,
    val treatment: String,
    val space: String,
    val provisional: Boolean = false,
    val owes: List<TxOweViewDto> = emptyList(),
) {
    val effectiveMyAmountSatang: Long
        get() = myAmountSatang ?: amountSatang
}

@Serializable
data class MoneyMonthDto(
    val month: String,
    val space: String,
    val budgetSatang: Long? = null,
    val spentSatang: Long = 0,
    val leftSatang: Long? = null,
    val incomeSatang: Long = 0,
    val debtPaidSatang: Long = 0,
    val ownTransferSatang: Long = 0,
    val provisionalSatang: Long = 0,
    val owedToMeSatang: Long = 0,
    val iOweSatang: Long = 0,
    val statementThrough: String? = null,
    val history: List<MoneyHistoryPointDto> = emptyList(),
    val payees: List<MoneyMonthPayeeDto> = emptyList(),
    val transactions: List<MoneyMonthTxDto> = emptyList(),
)

@Serializable
data class SetMoneyBudgetRequest(
    val amountSatang: Long,
)

@Serializable
data class SetMoneyRuleRequest(
    val payee: String,
    val space: String? = null,
    val treatment: String,
)

@Serializable
data class SetMoneyTxOverrideRequest(
    val space: String? = null,
    val treatment: String? = null,
)

val MoneyJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}
