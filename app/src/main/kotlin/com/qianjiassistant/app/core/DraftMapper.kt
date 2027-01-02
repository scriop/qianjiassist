package com.qianjiassistant.app.core

fun BillRecord.toDraft(
    typeOverride: BillType = type,
    amountTextOverride: String? = null,
    categoryPathOverride: String? = categoryPath,
    usePickerOverride: Boolean = useCategoryPicker,
    remarkOverride: String = remark,
    accountOverride: String = accountName,
    account2Override: String = accountName2.orEmpty(),
    bookOverride: String = bookName,
    tagsOverride: String = tags,
    timeOverrideMillis: Long = timeMillis,
): BillDraft = BillDraft(
    type = typeOverride,
    amountCents = amountTextOverride?.let { Money.parseToCents(it) } ?: amountCents,
    timeMillis = timeOverrideMillis,
    remark = remarkOverride,
    categoryPath = if (typeOverride == BillType.TRANSFER || usePickerOverride) null else categoryPathOverride,
    useCategoryPicker = typeOverride != BillType.TRANSFER && usePickerOverride,
    bookName = bookOverride,
    accountName = accountOverride,
    accountName2 = account2Override,
    showResult = true,
    tags = tagsOverride,
    couponCents = this.couponCents,
)
