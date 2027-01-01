package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.core.QianjiContract
import com.qianjiassistant.app.core.toDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class ReimburseAndCouponContractTest {
    private val time = System.currentTimeMillis()

    private fun baseDraft(
        type: BillType = BillType.EXPENSE,
        amountCents: Long = 820L,
        categoryPath: String? = "餐饮/::/咖啡",
        usePicker: Boolean = false,
        tags: String = "早餐,咖啡",
        reimburse: Boolean = false,
        couponCents: Long? = null,
    ) = BillDraft(
        type = type,
        amountCents = amountCents,
        timeMillis = time,
        remark = "星巴克 咖啡",
        categoryPath = categoryPath,
        useCategoryPicker = usePicker,
        bookName = "日常账本",
        accountName = "招行信用卡",
        accountName2 = if (type == BillType.TRANSFER) "微信零钱" else "",
        tags = tags,
        reimburse = reimburse,
        couponCents = couponCents,
    )

    @Test
    fun reimburseExpenseBuildsType5WithoutCatechooseAndKeepsCategoryAndTags() {
        val built = QianjiContract.build(baseDraft(reimburse = true)).getOrThrow()
        val params = built.params.toMap()
        assertEquals("5", params["type"])
        assertEquals("8.2", params["money"])
        assertEquals("餐饮/::/咖啡", params["catename"])
        assertNull(params["catechoose"])
        assertNull(params["catetheme"])
        assertNull(params["fee"])
        assertEquals("早餐,咖啡", params["tags"])
        assertTrue(built.url.startsWith("qianji://publicapi/addbill?"))
        assertTrue(built.url.contains("type=5"))
        assertTrue(built.url.contains("catename=${QianjiContract.percentEncode("餐饮/::/咖啡")}"))
        assertTrue(built.url.contains("tags=${QianjiContract.percentEncode("早餐,咖啡")}"))
        assertFalse(built.url.substringAfter('?').contains(' '))
        for ((k, v) in built.params) {
            val pair = built.url.substringAfter('?').split('&').first { it.substringBefore('=') == QianjiContract.percentEncode(k) }
            assertEquals(v, URLDecoder.decode(pair.substringAfter('=').replace("+", "%2B"), Charsets.UTF_8))
        }
    }

    @Test
    fun reimburseDowngradesCategoryPickerToCategoryPathOrDefault() {
        val withPicker = QianjiContract.build(baseDraft(reimburse = true, usePicker = true)).getOrThrow().params.toMap()
        assertEquals("5", withPicker["type"])
        assertEquals("餐饮/::/咖啡", withPicker["catename"])
        assertNull(withPicker["catechoose"])

        val blankCategory = QianjiContract.build(
            baseDraft(reimburse = true, usePicker = true, categoryPath = null)
        ).getOrThrow().params.toMap()
        assertEquals("5", blankCategory["type"])
        assertNull(blankCategory["catechoose"])
        assertNull(blankCategory["catename"])
    }

    @Test
    fun nonReimburseKeepsTypeAndReimburseRejectsIncomeOrTransfer() {
        val expense = QianjiContract.build(baseDraft(reimburse = false)).getOrThrow().params.toMap()
        assertEquals("0", expense["type"])
        val income = QianjiContract.build(baseDraft(type = BillType.INCOME, reimburse = false)).getOrThrow().params.toMap()
        assertEquals("1", income["type"])

        assertTrue(QianjiContract.build(baseDraft(type = BillType.INCOME, reimburse = true)).isFailure)
        assertTrue(QianjiContract.build(baseDraft(type = BillType.TRANSFER, reimburse = true)).isFailure)
    }

    @Test
    fun couponValidAndInvalidBoundariesAndEncoding() {
        val valid = QianjiContract.build(baseDraft(amountCents = 820, couponCents = 250)).getOrThrow()
        assertEquals("8.2", valid.params.toMap()["money"])
        assertEquals("2.5", valid.params.toMap()["coupon"])
        assertTrue(valid.url.contains("money=8.2"))
        assertTrue(valid.url.contains("coupon=2.5"))
        assertFalse(valid.params.toMap().containsKey("fee"))

        val equalFullAmount = QianjiContract.build(baseDraft(amountCents = 820, couponCents = 820)).getOrThrow()
        assertEquals("8.2", equalFullAmount.params.toMap()["coupon"])

        val disabled = QianjiContract.build(baseDraft(couponCents = null)).getOrThrow().params.toMap()
        assertFalse(disabled.containsKey("coupon"))
        assertFalse(disabled.containsKey("fee"))

        for (bad in listOf(0L, -50L, 821L)) {
            val result = QianjiContract.build(baseDraft(amountCents = 820, couponCents = bad))
            assertTrue("coupon=$bad should fail", result.isFailure)
            assertEquals("优惠金额必须大于 0 且不能超过账单金额", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun draftMapperDefaultsReimburseAndCouponOff() {
        val record = BillRecord(
            id = "r1",
            dedupKey = "dk",
            source = "微信",
            amountCents = 820,
            merchant = "商户",
            remark = "备注",
            timeMillis = time,
            accountName = "招行信用卡",
        )
        val draft = record.toDraft()
        assertFalse(draft.reimburse)
        assertNull(draft.couponCents)
        val moneyStr = Money.centsToString(820)
        assertEquals("8.2", moneyStr)
    }

    @Test
    fun shortTimeTextShowsTodayPrefixOrMonthDay() {
        val zone = ZoneId.systemDefault()
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + " 09:08:00"
        val todayMillis = java.time.LocalDateTime.parse(todayStr, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            .atZone(zone).toInstant().toEpochMilli()
        val todayTimeText = com.qianjiassistant.app.core.TimeFormats.format(todayMillis)
        assertEquals("今天 09:08", com.qianjiassistant.app.ui.shortTimeText(todayTimeText))
        assertEquals("01-05 08:07", com.qianjiassistant.app.ui.shortTimeText("2026-01-05 08:07:00"))
    }
}
