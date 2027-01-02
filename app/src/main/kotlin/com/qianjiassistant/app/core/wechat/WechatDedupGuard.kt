package com.qianjiassistant.app.core.wechat

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.ParsedPayment
import com.qianjiassistant.app.core.RecordStatus

class WechatDedupGuard(private val windowMs: Long = 120_000L) {
    private val billMarks = LinkedHashMap<String, Long>()
    private val noTimeAmounts = LinkedHashMap<Long, Long>()

    fun billMarkOf(p: ParsedPayment, windowId: Int): String =
        "wechat|${p.type.code}|${p.amountCents}|${p.merchant}|${p.orderNo ?: p.remark}|$windowId"

    fun checkDuplicate(p: ParsedPayment, windowId: Int, nowMs: Long, existingRecords: List<BillRecord>): String? {
        prune(nowMs)
        val cleanOrder = p.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
        if (cleanOrder != null && existingRecords.any {
                it.source == "微信" && it.status == RecordStatus.SUBMITTED && it.orderNo == cleanOrder
            }
        ) {
            return "submitted_exists"
        }
        if (!p.hasExplicitTime) {
            val lastAmt = noTimeAmounts[p.amountCents]
            if (lastAmt != null && nowMs - lastAmt < windowMs) return "no_time_amount_dedup"
        }
        val bm = billMarkOf(p, windowId)
        val lastMark = billMarks[bm]
        if (lastMark != null && nowMs - lastMark < windowMs) return "dedup_120s"
        return null
    }

    fun markAccepted(p: ParsedPayment, windowId: Int, nowMs: Long) {
        prune(nowMs)
        billMarks[billMarkOf(p, windowId)] = nowMs
        if (billMarks.size > 256) {
            val excess = billMarks.size - 256
            val keys = billMarks.keys.take(excess).toList()
            keys.forEach { billMarks.remove(it) }
        }
        if (!p.hasExplicitTime) {
            noTimeAmounts[p.amountCents] = nowMs
            if (noTimeAmounts.size > 128) {
                val k = noTimeAmounts.keys.firstOrNull()
                if (k != null) noTimeAmounts.remove(k)
            }
        }
    }

    fun clear() {
        billMarks.clear()
        noTimeAmounts.clear()
    }

    private fun prune(nowMs: Long) {
        billMarks.entries.removeAll { nowMs - it.value >= windowMs }
        noTimeAmounts.entries.removeAll { nowMs - it.value >= windowMs }
    }
}
