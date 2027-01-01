package com.fromsukong.everything.money

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class MoneyNotificationItem(
    val externalId: String,
    @SerialName("package")
    val packageName: String,
    val postedAt: String,
    val title: String,
    val text: String,
)

@Serializable
data class PostMoneyNotificationsRequest(
    val deviceId: String,
    val items: List<MoneyNotificationItem>,
)

@Serializable
data class MoneyStatementRequest(
    val deviceId: String,
    val sha256: String,
    val filename: String,
    val sourcePackage: String? = null,
    val pageCount: Int,
    val text: String,
)

@Serializable
data class MoneyStatementOutboxPayload(
    val sha256: String,
)

@Serializable
data class MoneySummaryDto(
    val notificationCount: Long = 0,
    val statementCount: Long = 0,
    val lastNotificationAt: String? = null,
    val lastStatementAt: String? = null,
)

/** Request JSON omits `sourcePackage` when absent; stored statement files leave `deviceId` blank until send. */
val MoneyStatementJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}
