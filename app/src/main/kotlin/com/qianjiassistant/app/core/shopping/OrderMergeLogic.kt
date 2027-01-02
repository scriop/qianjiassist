package com.qianjiassistant.app.core.shopping

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import kotlin.math.abs

sealed interface OrderMergeDecision {
    data object SkipAlreadyHandled : OrderMergeDecision
    data object CreatePendingAndShow : OrderMergeDecision
    data class MergeIntoPending(val targetRecordId: String) : OrderMergeDecision
    data class BackfillSubmittedLocal(val targetRecordId: String) : OrderMergeDecision
}

object OrderMergeLogic {
    const val MERGE_WINDOW_MS: Long = 4L * 3600_000L

    fun resolveShoppingMergeRemark(
        targetSource: String,
        candidateSource: String,
        existingRemark: String,
        candidateRemark: String,
    ): String {
        return if (targetSource == candidateSource && candidateRemark.isNotBlank()) {
            candidateRemark.trim()
        } else {
            mergeRemark(existingRemark, candidateSource, candidateRemark)
        }
    }

    fun findShoppingRecordByOrder(records: List<BillRecord>, source: String, orderNo: String?): BillRecord? {
        val clean = orderNo?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return records.firstOrNull { it.source == source && it.orderNo?.trim() == clean && it.type == BillType.EXPENSE }
    }

    fun isShoppingAlreadyHandledByHistoryOrSubmitted(
        historyHandled: Boolean,
        hasLocalRecord: Boolean,
        localStatus: RecordStatus?,
    ): Boolean {
        val ignoredStillActive = historyHandled && hasLocalRecord
        return ignoredStillActive || localStatus == RecordStatus.SUBMITTED
    }

    fun hasLocalRecordForCandidate(candidate: OrderCandidate, records: List<BillRecord>): Boolean {
        val cleanOrder = candidate.orderNo?.trim().orEmpty()
        return if (cleanOrder.isNotEmpty()) {
            records.any { it.source == candidate.source && it.orderNo?.trim() == cleanOrder }
        } else {
            records.any {
                it.source == candidate.source && it.amountCents == candidate.amountCents &&
                    it.remark.orEmpty().take(16) == candidate.remark.take(16)
            }
        }
    }

    fun decide(
        candidate: OrderCandidate,
        alwaysShowConfirm: Boolean,
        recentRecords: List<BillRecord>,
        handledBefore: Boolean,
        nowMs: Long,
    ): OrderMergeDecision {
        if (handledBefore) return OrderMergeDecision.SkipAlreadyHandled
        if (alwaysShowConfirm) return OrderMergeDecision.CreatePendingAndShow

        val eligible = recentRecords.filter {
            (it.status == RecordStatus.PENDING || it.status == RecordStatus.SUBMITTED) &&
                it.type == BillType.EXPENSE &&
                it.amountCents == candidate.amountCents &&
                (it.source == "微信" || it.source == "支付宝") &&
                abs(nowMs - it.timeMillis) <= MERGE_WINDOW_MS
        }
        val pending = eligible.filter { it.status == RecordStatus.PENDING }
            .minByOrNull { abs(nowMs - it.timeMillis) }
        if (pending != null) return OrderMergeDecision.MergeIntoPending(pending.id)

        val submitted = eligible.filter { it.status == RecordStatus.SUBMITTED }
            .minByOrNull { abs(nowMs - it.timeMillis) }
        if (submitted != null) return OrderMergeDecision.BackfillSubmittedLocal(submitted.id)

        return OrderMergeDecision.CreatePendingAndShow
    }

    fun mergeRemark(existingRemark: String, merchant: String, productRemark: String): String {
        if (productRemark.isBlank()) return existingRemark
        val existing = existingRemark.trim()
        if (existing.isEmpty() || existing == merchant) return productRemark
        if (existing.contains(productRemark)) return existing
        return "$existing $productRemark".take(45)
    }
}
