package com.qianjiassistant.app.core.shopping

data class OrderCandidate(
    val source: String,
    val merchant: String,
    val remark: String,
    val amountCents: Long,
    val payMethod: String?,
    val orderNo: String?,
    val timeMillis: Long,
    val timeEstimated: Boolean,
    val statusLabel: String,
)

sealed interface OrderParseOutcome {
    data class Parsed(val candidate: OrderCandidate) : OrderParseOutcome
    data class Skip(val reason: String) : OrderParseOutcome
    data class Reject(val reason: String) : OrderParseOutcome
}
