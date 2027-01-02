package com.qianjiassistant.app

import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ShoppingJdTbMergeTest {
    private val nowMs = 1_800_000_000_000L

    private fun loadNodes(name: String): Pair<List<NodeSnapshot>, Int> {
        val stream = javaClass.classLoader?.getResourceAsStream("shopping/${name}_nodes.json")
        val raw = stream?.bufferedReader()?.use { it.readText() }
            ?: File("src/test/resources/shopping/${name}_nodes.json").readText(Charsets.UTF_8)
        val obj = JSONObject(raw)
        val arr = obj.getJSONArray("nodes")
        val nodes = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            NodeSnapshot(
                text = o.optString("text", ""),
                desc = o.optString("desc", ""),
                left = o.optInt("left"), top = o.optInt("top"),
                right = o.optInt("right"), bottom = o.optInt("bottom"),
            )
        }.filter { it.label.isNotBlank() }
        return nodes to obj.optInt("height", 3200)
    }

    private fun n(text: String, l: Int, t: Int, r: Int, b: Int = t + 44) =
        NodeSnapshot(text = text, left = l, top = t, right = r, bottom = b)

    @Test
    fun mergeCoordinatorDirtyRerunAndDebounceRules() {
        val coord = ShoppingMergeCoordinator(debounceMs = 300L, maxDirtyPasses = 5)
        val key = "jd|1"
        // 空闲 → 内容事件排 300ms timer
        val eff1 = coord.onEvent(key, 1, isWindowStateChanged = false)
        val timerEff = eff1.filterIsInstance<ShoppingMergeCoordinator.Effect.ScheduleTimer>().single()
        assertEquals(300L, timerEff.delayMs)
        // timer 已排期时内容事件不重复起 timer
        assertTrue(coord.onEvent(key, 1, false).isEmpty())
        val passId = coord.onTimerFired(key, timerEff.timerId)!!
        assertTrue(coord.peek(key)!!.running && !coord.peek(key)!!.timerPending)

        // burst 运行中来内容事件标 dirty 不丢弃，onPassFinished 要求补跑最新帧
        assertTrue(coord.onEvent(key, 2, isWindowStateChanged = false).isEmpty())
        assertTrue(coord.peek(key)!!.dirty)
        val nextPass1 = coord.onPassFinished(key, passId, continueBurst = true)!!
        assertNotEquals(passId, nextPass1)
        // 无新 dirty 不空转
        assertNull(coord.onPassFinished(key, nextPass1, continueBurst = true))
        assertFalse(coord.peek(key)!!.running)

        // windowStateChanged 取消旧 timer/burst 并重排 300ms
        val timer2 = coord.onEvent(key, 1, false).filterIsInstance<ShoppingMergeCoordinator.Effect.ScheduleTimer>().single()
        val effWs = coord.onEvent(key, 3, isWindowStateChanged = true)
        assertTrue(effWs.any { it is ShoppingMergeCoordinator.Effect.CancelTimer })
        assertEquals(300L, effWs.filterIsInstance<ShoppingMergeCoordinator.Effect.ScheduleTimer>().single().delayMs)
        // 旧 timer 触发作废
        assertNull(coord.onTimerFired(key, timer2.timerId))

        // 连续 dirty 超 5 趟上限停止连跑
        val t3 = effWs.filterIsInstance<ShoppingMergeCoordinator.Effect.ScheduleTimer>().single().timerId
        var pid = coord.onTimerFired(key, t3)!!
        var reruns = 0
        while (true) {
            coord.onEvent(key, 5, isWindowStateChanged = false) // dirty
            val next = coord.onPassFinished(key, pid, continueBurst = true) ?: break
            reruns++
            pid = next
        }
        assertEquals(5, reruns)
        assertFalse(coord.peek(key)!!.running)
    }

    @Test
    fun jdNativeMabuAndSplitBelowPaidAmount() {
        val (mabuNodes, h) = loadNodes("jd_mabu_normal")
        val outMabu = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, mabuNodes, nowMs, h)
        assertTrue("mabu=$outMabu", outMabu is OrderParseOutcome.Parsed)
        val cMabu = (outMabu as OrderParseOutcome.Parsed).candidate
        assertEquals(878L, cMabu.amountCents)
        assertTrue(cMabu.remark.contains("抹布"))

        // 实付标签与金额分行：实付款 下方一行才是 ¥19.90
        val splitNodes = listOf(
            n("交易成功", 560, 230, 880, 280),
            n("某京东旗舰店", 80, 430, 500, 475),
            n("测试保温杯标题", 380, 620, 900, 665),
            n("数量×1", 380, 700, 700, 745),
            n("实付款", 60, 1200, 220, 1248),
            n("¥19.90", 760, 1270, 1050, 1320),
            n("订单编号", 60, 1400, 240, 1448),
            n("37990000000000021", 500, 1400, 1100, 1448),
        )
        val outSplit = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, splitNodes, nowMs, 3200)
        assertTrue("splitBelow=$outSplit", outSplit is OrderParseOutcome.Parsed)
        assertEquals(1990L, (outSplit as OrderParseOutcome.Parsed).candidate.amountCents)
    }

    @Test
    fun jdWalletH5AndPaySuccessPages() {
        // H5 冒号内联
        val h5 = listOf(
            n("交易成功", 560, 220, 880, 270),
            n("实付款：¥32.50", 100, 900, 600, 945),
            n("商品名称：测试洗衣液补充装", 100, 1000, 950, 1045),
            n("订单编号：37990000000000031", 100, 1200, 900, 1245),
        )
        val outH5 = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, h5, nowMs, 3200)
        assertTrue("h5=$outH5", outH5 is OrderParseOutcome.Parsed)
        val cH5 = (outH5 as OrderParseOutcome.Parsed).candidate
        assertEquals(3250L, cH5.amountCents)
        assertTrue(cH5.remark.contains("洗衣液"))

        // 京东钱包账单详情
        val wallet = listOf(
            n("钱包账单详情", 500, 200, 900, 250),
        ) + listOf(
            n("交易状态", 100, 500, 300, 544), n("支付成功", 420, 500, 700, 544),
            n("交易时间", 100, 600, 300, 644), n("2027-01-01 12:00:00", 420, 600, 950, 644),
            n("交易金额", 100, 700, 300, 744), n("¥45.60", 420, 700, 700, 744),
            n("商品说明", 100, 800, 300, 844), n("京东钱包测试消费", 420, 800, 950, 844),
            n("支付方式", 100, 900, 300, 944), n("零钱", 420, 900, 700, 944),
            n("交易单号", 100, 1000, 300, 1044), n("37990000000000041", 420, 1000, 950, 1044),
        )
        val outWallet = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, wallet, nowMs, 3200)
        assertTrue("wallet=$outWallet", outWallet is OrderParseOutcome.Parsed)
        assertEquals(4560L, (outWallet as OrderParseOutcome.Parsed).candidate.amountCents)

        // 京东支付成功页：上方大字 ¥58.00，下方推荐 ¥9.9 / ¥19.9
        val paySuccess = listOf(
            n("支付成功", 560, 220, 880, 280),
            n("¥58.00", 560, 340, 880, 420),
            n("测试旗舰店", 120, 180, 500, 225),
            n("推荐商品", 100, 1400, 400, 1440),
            n("¥9.9", 100, 1500, 280, 1540),
            n("¥19.9", 700, 1500, 900, 1540),
        )
        val outPs = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, paySuccess, nowMs, 3200)
        assertTrue("paySuccess=$outPs", outPs is OrderParseOutcome.Parsed)
        assertEquals(5800L, (outPs as OrderParseOutcome.Parsed).candidate.amountCents)

        val psWithOrderBtn = paySuccess + listOf(n("去下单", 1100, 2600, 1350, 2650))
        val outPsBtn = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, psWithOrderBtn, nowMs, 3200)
        assertTrue("含去下单应 Skip: $outPsBtn", outPsBtn is OrderParseOutcome.Skip)

        val (aftersaleNodes, ah) = loadNodes("jd_aftersale_done")
        assertTrue(OrderDetailEngine.parseNodes(ShoppingPlatform.JD, aftersaleNodes, nowMs, ah) is OrderParseOutcome.Skip)
    }

    @Test
    fun sparseOcrGateOnlyForAlmostEmptyNodeTrees() {
        assertTrue(OrderDetailEngine.shouldRunSparseOcr(3, "未找到实付金额标签", true))
        assertTrue(OrderDetailEngine.shouldRunSparseOcr(4, "非已购状态", true))
        assertFalse(OrderDetailEngine.shouldRunSparseOcr(5, "未找到实付金额标签", true))
        assertFalse(OrderDetailEngine.shouldRunSparseOcr(10, "未找到实付金额标签", true))
        assertFalse(OrderDetailEngine.shouldRunSparseOcr(2, "商品标题无效", true))
        assertFalse(OrderDetailEngine.shouldRunSparseOcr(2, "未找到实付金额标签", false))
    }

    @Test
    fun nodeMissOcrFallbackScopedToTbJdAndProtectsListAndAfterSale() {
        assertTrue(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.TB, OrderParseOutcome.Skip("订单列表页"), true))
        assertTrue(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.JD, OrderParseOutcome.Skip("订单列表页"), true))
        assertTrue(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.TB, OrderParseOutcome.Reject("未找到实付金额标签"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.TB, OrderParseOutcome.Skip("订单列表页"), false))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.TB, OrderParseOutcome.Skip("售后/退款详情页"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.JD, OrderParseOutcome.Skip("负向订单状态：待付款"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.PDD, OrderParseOutcome.Skip("订单列表页"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.PDD, OrderParseOutcome.Reject("未找到实付金额标签"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.VIP, OrderParseOutcome.Skip("订单列表页"), true))
        assertFalse(OrderDetailEngine.shouldRunNodeMissOcrFallback(ShoppingPlatform.VIP, OrderParseOutcome.Reject("未找到实付金额标签"), true))
    }

    @Test
    fun tbDehumidifierCombinedPaidLabelAndDiscountRowUses53789() {
        val nodes = listOf(
            n("交易成功", 573, 242, 865, 303),
            n("天猫超市", 237, 818, 454, 863),
            n("小米米家除湿机13L家用客厅抽…￥899", 436, 1060, 1378, 1099),
            n("实付价￥537.89价格明细>", 433, 1309, 1026, 1351),
            n("实付款", 66, 1728, 231, 1774),
            n("共减￥361.11|￥537.89|明细", 652, 1734, 1365, 1776),
            n("优惠解析", 67, 1852, 243, 1889),
            n("红包抵￥84.31官方立减抵￥200其余优惠抵￥76.8", 301, 1854, 1266, 1888),
            n("追加评价", 408, 2980, 603, 3022),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, nodes, nowMs, 3200)
        assertTrue("expected Parsed 53789, got $out", out is OrderParseOutcome.Parsed)
        val cand = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(53789L, cand.amountCents)
        assertFalse(cand.remark.contains("优惠") || cand.remark.contains("红包"))

        val onlyDiscountBelow = OrderDetailEngine.parseNodes(
            ShoppingPlatform.TB,
            nodes.filter { it.label != "共减￥361.11|￥537.89|明细" && it.label != "实付价￥537.89价格明细>" },
            nowMs, 3200,
        )
        assertFalse(onlyDiscountBelow is OrderParseOutcome.Parsed)
    }

    @Test
    fun tbMaskAntaAndPromoInterferenceFixes() {
        val (maskNodes, mh) = loadNodes("tb_pos_mask")
        val outMask = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, maskNodes, nowMs, mh)
        assertTrue("mask=$outMask", outMask is OrderParseOutcome.Parsed)
        val cMask = (outMask as OrderParseOutcome.Parsed).candidate
        assertEquals(1895L, cMask.amountCents)
        assertTrue(cMask.remark.contains("口罩") || cMask.remark.contains("振德"))
        assertFalse(cMask.remark.contains("优惠") || cMask.remark.contains("好评"))

        val (antaNodes, ah) = loadNodes("tb_pos_anta")
        val outAnta = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, antaNodes, nowMs, ah)
        assertTrue("anta=$outAnta", outAnta is OrderParseOutcome.Parsed)
        assertEquals(7203L, (outAnta as OrderParseOutcome.Parsed).candidate.amountCents)
        assertTrue((outAnta as OrderParseOutcome.Parsed).candidate.remark.contains("山壳裤"))

        // 非 88VIP 店名 + 好评率行 + 标题上方夹「店铺优惠立减5元」与商品中间夹「回头客优惠满50减5」
        val tbPromoNodes = listOf(
            n("交易成功", 560, 230, 880, 280),
            n("测试家居专营店", 230, 700, 650, 750),
            n("好评率99% 物流好评", 230, 765, 850, 812),
            n("店铺优惠立减5元", 120, 860, 700, 910),
            n("测试全棉毛巾礼盒装", 430, 980, 1080, 1025),
            n("白色；两条装", 430, 1045, 800, 1090),
            n("实付价 ¥29.90", 430, 1140, 800, 1185),
            n("回头客优惠满50减5", 120, 1250, 750, 1300),
            n("实付款", 60, 1530, 220, 1578),
            n("¥29.90", 780, 1530, 1050, 1578),
            n("订单信息", 60, 1750, 300, 1800),
            n("331600000000000091", 700, 1750, 1200, 1800),
        )
        val outPromo = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, tbPromoNodes, nowMs, 3200)
        assertTrue("promoInterference=$outPromo", outPromo is OrderParseOutcome.Parsed)
        val cPromo = (outPromo as OrderParseOutcome.Parsed).candidate
        assertEquals(2990L, cPromo.amountCents)
        assertTrue("remark=${cPromo.remark}", cPromo.remark.contains("毛巾"))
        assertFalse(cPromo.remark.contains("好评") || cPromo.remark.contains("优惠") || cPromo.remark.contains("专营店"))

        // 实付合计紧贴括号变体
        val hejiVar = listOf(
            n("交易成功", 560, 230, 880, 280),
            n("实付价 ¥66.50", 430, 900, 800, 945),
            n("测试收纳箱大号", 430, 800, 900, 845),
            n("实付合计（含运费0元）", 60, 1300, 420, 1350),
            n("¥66.50", 780, 1300, 1050, 1350),
            n("订单编号", 60, 1500, 250, 1550),
            n("331600000000000092", 600, 1500, 1100, 1550),
        )
        val outHeji = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, hejiVar, nowMs, 3200)
        assertTrue("hejiVariant=$outHeji", outHeji is OrderParseOutcome.Parsed)
        assertEquals(6650L, (outHeji as OrderParseOutcome.Parsed).candidate.amountCents)

        // 淘宝闪购页仍 Skip
        val (flashNodes, fh) = loadNodes("tb_neg_flash")
        assertTrue(OrderDetailEngine.parseNodes(ShoppingPlatform.TB, flashNodes, nowMs, fh) is OrderParseOutcome.Skip)
    }
}
