package com.qianjiassistant.app.core

data class BillDraft(
    val type: BillType,
    val amountCents: Long?,
    val timeMillis: Long,
    val remark: String = "",
    val categoryPath: String? = null,
    val useCategoryPicker: Boolean = false,
    val catetheme: String = "auto",
    val bookName: String = "",
    val accountName: String = "",
    val accountName2: String = "",
    val showResult: Boolean = true,
    val tags: String = "",
    val reimburse: Boolean = false,
    val couponCents: Long? = null,
)

data class BuiltQianjiUri(
    val params: List<Pair<String, String>>,
    val url: String,
)

object QianjiContract {
    const val MIN_INTERVAL_MS: Long = 3_000L

    fun build(draft: BillDraft): Result<BuiltQianjiUri> {
        val cents = draft.amountCents
        if (!Money.isValidBillAmountCents(cents)) {
            return Result.failure(IllegalArgumentException("金额必须大于 0、不超过 1000000 元且最多两位小数"))
        }
        val timeString = TimeFormats.format(draft.timeMillis)
        if (!TimeFormats.isValidBillTime(timeString)) {
            return Result.failure(IllegalArgumentException("时间格式必须为 yyyy-MM-dd HH:mm:ss"))
        }
        if (draft.type == BillType.TRANSFER && (draft.accountName.isBlank() || draft.accountName2.isBlank())) {
            return Result.failure(IllegalArgumentException("转账必须填写转出账户和转入账户"))
        }
        if (draft.type != BillType.TRANSFER && draft.accountName.isBlank()) {
            return Result.failure(IllegalArgumentException("请填写账户名称（与钱迹一致）"))
        }
        if (draft.reimburse && draft.type != BillType.EXPENSE) {
            return Result.failure(IllegalArgumentException("报销账单仅支持支出类型"))
        }
        val amountCents = cents!!
        val coupon = draft.couponCents
        if (coupon != null && (coupon <= 0L || coupon > amountCents)) {
            return Result.failure(IllegalArgumentException("优惠金额必须大于 0 且不能超过账单金额"))
        }

        val params = LinkedHashMap<String, String>()
        params["type"] = if (draft.reimburse) "5" else draft.type.code.toString()
        params["money"] = Money.centsToString(amountCents)
        if (coupon != null) params["coupon"] = Money.centsToString(coupon)
        params["time"] = timeString
        if (draft.remark.isNotBlank()) params["remark"] = draft.remark.trim()

        when {
            draft.type == BillType.TRANSFER -> Unit
            draft.reimburse -> {
                if (!draft.categoryPath.isNullOrBlank()) params["catename"] = draft.categoryPath.trim()
            }
            draft.useCategoryPicker -> {
                params["catechoose"] = "1"
                params["catetheme"] = draft.catetheme.ifBlank { "auto" }
            }
            !draft.categoryPath.isNullOrBlank() -> {
                params["catename"] = draft.categoryPath.trim()
            }
        }

        if (draft.bookName.isNotBlank()) params["bookname"] = draft.bookName.trim()
        if (draft.accountName.isNotBlank()) params["accountname"] = draft.accountName.trim()
        if (draft.type == BillType.TRANSFER && draft.accountName2.isNotBlank()) {
            params["accountname2"] = draft.accountName2.trim()
        }
        params["showresult"] = if (draft.showResult) "1" else "0"
        if (draft.tags.isNotBlank()) params["tags"] = draft.tags.trim()

        val query = params.entries.joinToString("&") { (k, v) -> "${percentEncode(k)}=${percentEncode(v)}" }
        return Result.success(BuiltQianjiUri(params.entries.map { it.key to it.value }, "qianji://publicapi/addbill?$query"))
    }

    fun percentEncode(value: String): String {
        val unreserved = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val ch = b.toInt() and 0xFF
            val c = ch.toChar()
            if (c in unreserved) sb.append(c) else sb.append('%').append(ch.toString(16).uppercase().padStart(2, '0'))
        }
        return sb.toString()
    }
}
