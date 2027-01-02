package com.qianjiassistant.app.core

fun statusForFilterIndex(index: Int): RecordStatus? = when (index) {
    1 -> RecordStatus.PENDING
    2 -> RecordStatus.SUBMITTED
    3 -> RecordStatus.IGNORED
    else -> null
}

fun sourceAppPackageName(source: String?): String? = when (source?.trim()) {
    "微信" -> "com.tencent.mm"
    "支付宝" -> "com.eg.android.AlipayGphone"
    "拼多多" -> "com.xunmeng.pinduoduo"
    "京东" -> "com.jingdong.app.mall"
    "淘宝" -> "com.taobao.taobao"
    "唯品会" -> "com.achievo.vipshop"
    else -> null
}

fun bookOrUnset(bookName: String?): String = bookName?.trim().takeUnless { it.isNullOrEmpty() } ?: "未设置"

fun accountOrUnset(accountName: String?): String = accountName?.trim().takeUnless { it.isNullOrEmpty() } ?: "未设置"

fun recordAmountDisplay(type: BillType, amountCents: Long): String {
    val sign = when (type) {
        BillType.EXPENSE -> "-¥"
        BillType.INCOME -> "+¥"
        BillType.TRANSFER -> "转¥"
    }
    return sign + Money.formatDisplay(amountCents)
}

fun filterRecognitionRecords(records: List<BillRecord>, query: String): List<BillRecord> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return records
    return records.filter { r ->
        val plainAmount = String.format(java.util.Locale.ROOT, "%.2f", r.amountCents / 100.0)
        listOfNotNull(
            r.merchant,
            r.remark,
            r.categoryPath,
            r.accountName,
            r.bookName,
            r.source,
            recordAmountDisplay(r.type, r.amountCents),
            plainAmount,
        ).any { it.lowercase().contains(q) }
    }
}

fun toggleSelectedId(selectedIds: Set<String>, id: String): Set<String> =
    if (id in selectedIds) selectedIds - id else selectedIds + id

fun toggleSelectAllIds(selectedIds: Set<String>, currentIds: Set<String>): Set<String> =
    if (currentIds.isNotEmpty() && currentIds.all { it in selectedIds }) emptySet() else (selectedIds + currentIds)

fun removeRecordsByIdsInList(records: List<BillRecord>, ids: Set<String>): List<BillRecord> =
    if (ids.isEmpty()) records else records.filterNot { it.id in ids }
