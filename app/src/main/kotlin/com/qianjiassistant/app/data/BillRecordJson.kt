package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import org.json.JSONArray
import org.json.JSONObject

internal fun billRecordsToJson(list: List<BillRecord>): String {
    val arr = JSONArray()
    list.take(500).forEach { r ->
        arr.put(JSONObject().apply {
            put("id", r.id)
            put("dedupKey", r.dedupKey)
            put("source", r.source)
            put("type", r.type.code)
            put("amountCents", r.amountCents)
            put("merchant", r.merchant)
            put("payMethod", r.payMethod ?: JSONObject.NULL)
            put("remark", r.remark)
            put("orderNo", r.orderNo ?: JSONObject.NULL)
            put("timeMillis", r.timeMillis)
            put("status", r.status.name)
            put("categoryPath", r.categoryPath ?: JSONObject.NULL)
            put("accountName", r.accountName)
            put("accountName2", r.accountName2 ?: JSONObject.NULL)
            put("bookName", r.bookName)
            put("tags", r.tags)
            put("useCategoryPicker", r.useCategoryPicker)
            put("updatedAt", r.updatedAt)
            put("sourceChannel", r.sourceChannel)
            put("ocrConfidence", r.ocrConfidence?.toDouble() ?: JSONObject.NULL)
            put("conflictNote", r.conflictNote ?: JSONObject.NULL)
            put("couponCents", r.couponCents ?: JSONObject.NULL)
        })
    }
    return arr.toString()
}

internal fun parseBillRecordsJson(raw: String): List<BillRecord> = try {
    val arr = JSONArray(raw)
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        BillRecord(
            id = o.optString("id"),
            dedupKey = o.optString("dedupKey"),
            source = o.optString("source"),
            type = BillType.fromCode(o.optInt("type", 0)),
            amountCents = o.optLong("amountCents", 0L),
            merchant = o.optString("merchant"),
            payMethod = if (o.isNull("payMethod")) null else o.optString("payMethod").ifBlank { null },
            remark = o.optString("remark", ""),
            orderNo = if (o.isNull("orderNo")) null else o.optString("orderNo").ifBlank { null },
            timeMillis = o.optLong("timeMillis", 0L),
            status = RecordStatus.fromName(o.optString("status", "PENDING")),
            categoryPath = if (o.isNull("categoryPath")) null else o.optString("categoryPath").ifBlank { null },
            accountName = o.optString("accountName", ""),
            accountName2 = if (o.isNull("accountName2")) null else o.optString("accountName2").ifBlank { null },
            bookName = o.optString("bookName", ""),
            tags = o.optString("tags", ""),
            useCategoryPicker = o.optBoolean("useCategoryPicker", false),
            updatedAt = o.optLong("updatedAt", 0L),
            sourceChannel = o.optString("sourceChannel", "节点"),
            ocrConfidence = if (o.isNull("ocrConfidence")) null else o.optDouble("ocrConfidence").toFloat(),
            conflictNote = if (o.isNull("conflictNote")) null else o.optString("conflictNote").ifBlank { null },
            couponCents = if (o.isNull("couponCents")) null else o.optLong("couponCents", 0L).takeIf { it > 0L },
        )
    }.filter { it.id.isNotEmpty() }.sortedByDescending { it.timeMillis }
} catch (_: Exception) {
    emptyList()
}
