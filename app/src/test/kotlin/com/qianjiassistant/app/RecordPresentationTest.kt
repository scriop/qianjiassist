package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.accountOrUnset
import com.qianjiassistant.app.core.bookOrUnset
import com.qianjiassistant.app.core.recordAmountDisplay
import com.qianjiassistant.app.core.sourceAppPackageName
import com.qianjiassistant.app.core.statusForFilterIndex
import org.junit.Assert.*
import org.junit.Test

class RecordPresentationTest {
    @Test
    fun filterIndexMapsToRecordStatusWithoutChangingSemantics() {
        assertNull(statusForFilterIndex(0))
        assertEquals(RecordStatus.PENDING, statusForFilterIndex(1))
        assertEquals(RecordStatus.SUBMITTED, statusForFilterIndex(2))
        assertEquals(RecordStatus.IGNORED, statusForFilterIndex(3))
        assertNull(statusForFilterIndex(-1))
        assertNull(statusForFilterIndex(4))

        val statuses = listOf(RecordStatus.PENDING, RecordStatus.SUBMITTED, RecordStatus.SUBMITTED, RecordStatus.IGNORED)
        for (idx in 0..3) {
            val target = statusForFilterIndex(idx)
            val filtered = if (target == null) statuses else statuses.filter { it == target }
            if (idx == 0) {
                assertEquals(4, filtered.size)
            } else {
                assertTrue(filtered.all { it == target })
            }
        }
    }

    @Test
    fun sourceNameMapsToExactLauncherPackage() {
        assertEquals("com.tencent.mm", sourceAppPackageName("微信"))
        assertEquals("com.eg.android.AlipayGphone", sourceAppPackageName("支付宝"))
        assertEquals("com.tencent.mm", sourceAppPackageName(" 微信 "))
        assertNull(sourceAppPackageName(""))
        assertNull(sourceAppPackageName(null))
        assertNull(sourceAppPackageName("未知来源"))
    }

    @Test
    fun bookAccountUnsetFallbackAndAmountSignFollowType() {
        assertEquals("未设置", bookOrUnset(""))
        assertEquals("未设置", bookOrUnset("   "))
        assertEquals("日常账本", bookOrUnset("日常账本"))
        assertEquals("未设置", accountOrUnset(null))
        assertEquals("招行信用卡", accountOrUnset("招行信用卡"))

        assertEquals("-¥8.20", recordAmountDisplay(BillType.EXPENSE, 820L))
        assertEquals("+¥2000.00", recordAmountDisplay(BillType.INCOME, 200000L))
        assertTrue(recordAmountDisplay(BillType.TRANSFER, 1000L).startsWith("转¥"))
    }
}
