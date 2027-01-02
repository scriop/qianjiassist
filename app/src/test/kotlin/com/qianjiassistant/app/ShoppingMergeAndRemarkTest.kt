package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.shopping.OrderCandidate
import com.qianjiassistant.app.core.shopping.OrderHandleHistory
import com.qianjiassistant.app.core.shopping.OrderMergeDecision
import com.qianjiassistant.app.core.shopping.OrderMergeLogic
import com.qianjiassistant.app.core.shopping.OrderRemarkCleaner
import com.qianjiassistant.app.data.SettingsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingMergeAndRemarkTest {
    @Test
    fun settingsJsonPersistsShoppingFlags() {
        val def = SettingsJson.fromJson("{}")
        assertFalse(def.enablePddOrderDetail)
        assertFalse(def.enableJdOrderDetail)
        assertFalse(def.shoppingAlwaysShowConfirm)

        val custom = AppSettings(
            enablePddOrderDetail = true,
            enableJdOrderDetail = false,
            shoppingAlwaysShowConfirm = true,
        )
        val encoded = SettingsJson.toJson(custom).toString()
        assertFalse(encoded.contains("shoppingOrderRecognizeEnabled"))
        assertFalse(encoded.contains("autoRecognize"))
        val restored = SettingsJson.fromJson(encoded)
        assertTrue(restored.enablePddOrderDetail)
        assertFalse(restored.enableJdOrderDetail)
        assertTrue(restored.shoppingAlwaysShowConfirm)
    }

    @Test
    fun cleanTitleRemovesBadgesAndSalesAndTruncates() {
        assertEquals("朗格桌垫", OrderRemarkCleaner.cleanProductTitle("  百亿补贴\n官方正品  朗格桌垫  已拼10万+件 "))
        assertEquals("学生桌垫", OrderRemarkCleaner.cleanProductTitle("品牌 学生桌垫..."))
        assertEquals("纯棉毛巾", OrderRemarkCleaner.cleanProductTitle("纯棉毛巾 已售5000+"))
        assertEquals("保温杯", OrderRemarkCleaner.cleanProductTitle("保温杯 2人付款"))
        assertEquals("", OrderRemarkCleaner.cleanProductTitle("百亿补贴"))
        val long = "超".repeat(60)
        assertEquals(45, OrderRemarkCleaner.cleanProductTitle(long).length)
    }

    @Test
    fun buildRemarkKeepsSuffixWithin45AndFallsBack() {
        val longTitle = "高露洁".repeat(20)
        val r = OrderRemarkCleaner.buildOrderRemark(listOf(longTitle), "规格" + "长".repeat(30), totalCountHint = 2)
        assertEquals(45, r.length)
        assertTrue(r.endsWith(" 等2件"))

        val two = OrderRemarkCleaner.buildOrderRemark(listOf("高露洁牙膏", "清扬洗发水"), null, null)
        assertTrue(two.endsWith(" 等2件"))

        assertEquals("京东", OrderRemarkCleaner.buildOrderRemark(emptyList(), null, null, "京东"))
        assertEquals("购物订单", OrderRemarkCleaner.buildOrderRemark(listOf("百亿补贴"), null, null, ""))
    }

    private val now = 1_767_000_000_000L

    private fun candidate(amountCents: Long = 3870L) = OrderCandidate(
        source = "拼多多", merchant = "拼多多", remark = "桌垫", amountCents = amountCents,
        payMethod = null, orderNo = "123456789", timeMillis = now, timeEstimated = true, statusLabel = "交易成功",
    )

    private fun record(
        id: String,
        source: String = "微信",
        status: RecordStatus = RecordStatus.PENDING,
        amountCents: Long = 3870L,
        timeMillis: Long = now,
        type: BillType = BillType.EXPENSE,
    ) = BillRecord(
        id = id, dedupKey = id, source = source, type = type, amountCents = amountCents,
        merchant = "拼多多", remark = "", timeMillis = timeMillis, status = status,
    )

    @Test
    fun mergeDecisionPrioritiesAndFilters() {
        val c = candidate()
        assertEquals(
            OrderMergeDecision.SkipAlreadyHandled,
            OrderMergeLogic.decide(c, false, listOf(record("r1")), true, now),
        )
        assertEquals(
            OrderMergeDecision.CreatePendingAndShow,
            OrderMergeLogic.decide(c, true, listOf(record("r1")), false, now),
        )
        val pendingDecision = OrderMergeLogic.decide(
            c, false,
            listOf(
                record("sub", status = RecordStatus.SUBMITTED, timeMillis = now - 1000),
                record("pFar", timeMillis = now - 10_000),
                record("pNear", timeMillis = now - 1000),
            ),
            false, now,
        )
        assertEquals(OrderMergeDecision.MergeIntoPending("pNear"), pendingDecision)

        assertEquals(
            OrderMergeDecision.BackfillSubmittedLocal("sub"),
            OrderMergeLogic.decide(c, false, listOf(record("sub", status = RecordStatus.SUBMITTED)), false, now),
        )

        val createCases = listOf(
            listOf(record("diffAmt", amountCents = 3800)),
            listOf(record("tooOld", timeMillis = now - OrderMergeLogic.MERGE_WINDOW_MS - 1)),
            listOf(record("jdSource", source = "京东")),
            listOf(record("ignored", status = RecordStatus.IGNORED)),
            listOf(record("income", type = BillType.INCOME)),
            emptyList(),
        )
        for (records in createCases) {
            assertEquals(OrderMergeDecision.CreatePendingAndShow, OrderMergeLogic.decide(c, false, records, false, now))
        }
    }

    @Test
    fun mergeRemarkBehavesAndIsIdempotent() {
        assertEquals("已有", OrderMergeLogic.mergeRemark("已有", "京东", ""))
        assertEquals("商品", OrderMergeLogic.mergeRemark("", "京东", "商品"))
        assertEquals("商品", OrderMergeLogic.mergeRemark("京东", "京东", "商品"))
        assertEquals("微信支付 商品", OrderMergeLogic.mergeRemark("微信支付", "京东", "商品"))
        val once = OrderMergeLogic.mergeRemark("微信支付", "京东", "商品")
        assertEquals(once, OrderMergeLogic.mergeRemark(once, "京东", "商品"))
        assertTrue(OrderMergeLogic.mergeRemark("原备注", "京东", "商".repeat(50)).length <= 45)
    }

    @Test
    fun handleHistoryExpiryRoundTripCapAndBadInput() {
        val h = OrderHandleHistory()
        h.mark("jd_1", now)
        h.mark("expired", now - OrderHandleHistory.TTL_MS - 1)
        assertTrue(h.isHandled("jd_1", now + OrderHandleHistory.TTL_MS - 1))
        assertFalse(h.isHandled("expired", now))

        val restored = OrderHandleHistory.fromStrings(h.toStrings() + listOf("bad", "", "|123", "k|abc", "old|${now - OrderHandleHistory.TTL_MS - 1}"), now)
        assertTrue(restored.isHandled("jd_1", now))
        assertEquals(1, restored.toStrings().size)
        assertFalse(OrderHandleHistory.fromStrings(listOf("jd_1|$now"), now + OrderHandleHistory.TTL_MS + 1).isHandled("jd_1", now + OrderHandleHistory.TTL_MS + 1))

        val big = OrderHandleHistory()
        for (i in 1..502) big.mark("k$i", now - 100_000 + i)
        assertEquals(500, big.toStrings().size)
        assertFalse(big.isHandled("k1", now))
        assertFalse(big.isHandled("k2", now))
        assertTrue(big.isHandled("k3", now))
        assertTrue(big.isHandled("k502", now))

        val cappedLoad = OrderHandleHistory.fromStrings((1..505).map { "s$it|${now - it}" }, now)
        assertTrue(cappedLoad.toStrings().size <= 500)
    }
}
