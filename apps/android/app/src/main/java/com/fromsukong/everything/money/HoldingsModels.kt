package com.fromsukong.everything.money

import kotlinx.serialization.Serializable

/** What is owned. Quantities stay decimal strings end to end: no floats. */
@Serializable
data class MoneyHoldingDto(
    val id: String,
    val asset: String,
    val quantity: String,
    val place: String,
    val asOf: String,
    val valueSatang: Long? = null,
    val priceAsOf: String? = null,
)

@Serializable
data class MoneyHoldingsDto(
    val holdings: List<MoneyHoldingDto> = emptyList(),
    val totalSatang: Long = 0,
    val unpriced: Int = 0,
)

@Serializable
data class PutMoneyHoldingRequest(
    val asset: String,
    val quantity: String,
    val place: String,
    val asOf: String,
)
