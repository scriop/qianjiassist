package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PayPassGate
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.ShoppingAccountResolver
import com.qianjiassistant.app.core.WindowMergeScheduler
import com.qianjiassistant.app.core.shopping.ObservationDecision
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderMergeLogic
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingObservationAccumulator
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyFixRegressionTest {

    private fun n(text: String, l: Int, t: Int, r: Int, b: Int) = NodeSnapshot(text = text, left = l, top = t, right = r, bottom = b)

    private fun pddSanjubanNodes(): List<NodeSnapshot> = listOf(
        n("交易成功", 600, 230, 840, 290),
        n("魏某某 176****0000", 250, 370, 760, 425),
        n("虚构市光明路1号楼", 250, 450, 800, 505),
        n("三句半母婴玩具旗舰店", 160, 650, 700, 710),
        n("官方旗舰", 715, 655, 885, 705),
        n("拼单送好礼，你有一张5元无门槛券待领取", 140, 800, 1000, 860),
        n("去领取", 1180, 800, 1300, 860),
        n("待领取", 1130, 805, 1380, 865),
        n("金箍棒儿童玩具齐天大圣孙悟空毛", 420, 915, 1150, 975),
        n("¥17.8", 1240, 915, 1380, 975),
        n("绒非伸缩软棒海绵安全表演道具", 420, 990, 1150, 1050),
        n("×1", 1310, 990, 1380, 1045),
        n("80厘米毛绒金箍棒（送简易头箍）", 420, 1065, 1150, 1125),
        n("分享商品", 380, 1220, 600, 1280),
        n("联系商家", 720, 1220, 940, 1280),
        n("申请退款", 1060, 1220, 1280, 1280),
        n("先用后付", 560, 1340, 740, 1400),
        n("实付:", 760, 1340, 960, 1400),
        n("¥14.00", 980, 1340, 1240, 1400),
        n("订单号：202702029906788", 60, 1470, 900, 1530),
    )

    @Test
    fun pddSanjubanShopPromoPuaCleanedAndRepeatMergeDoesNotConcatDirtyRemark() {
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, pddSanjubanNodes(), screenHeightHint = 3200)
        assertTrue("PDD 三句半应 Parsed: $out", out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1400L, c.amountCents)
        assertTrue("备注应含金箍棒: ${c.remark}", c.remark.contains("金箍棒"))
        assertFalse("备注不应含店铺: ${c.remark}", c.remark.contains("三句半") || c.remark.contains("旗舰店"))
        assertFalse("备注不应含待领取: ${c.remark}", c.remark.contains("待领取"))
        assertFalse("备注不应含私有区图标字形", Regex("""[\uE000-\uF8FF]""").containsMatchIn(c.remark))

        var storedRemark = "三句半母婴玩具旗舰店 三句半母婴玩具旗舰店  待领取 "
        val cleanCandidate = "金箍棒儿童玩具齐天大圣孙悟空毛绒非伸缩软棒海绵安全表演道具"
        storedRemark = OrderMergeLogic.resolveShoppingMergeRemark("拼多多", "拼多多", storedRemark, cleanCandidate)
        assertEquals(cleanCandidate, storedRemark)
        storedRemark = OrderMergeLogic.resolveShoppingMergeRemark("拼多多", "拼多多", storedRemark, cleanCandidate)
        assertEquals("第二次重识别也不拼接重复", cleanCandidate, storedRemark)
        val payMerged = OrderMergeLogic.resolveShoppingMergeRemark("微信", "拼多多", "微信支付账单", "抹布")
        assertTrue(payMerged.contains("微信支付账单") && payMerged.contains("抹布"))
    }

    private fun vipKaiNodes(): List<NodeSnapshot> = listOf(
        n("已完成", 620, 225, 830, 290),
        n("贝印美容工具特卖旗舰店", 250, 420, 870, 480),
        n("物流服务4.64", 245, 515, 405, 565),
        n("商品体验4.77", 415, 515, 575, 565),
        n("售后服务4.82", 585, 515, 745, 565),
        n("KAI 3把进口迷你修眉刀…", 428, 668, 1050, 730),
        n("优惠后 ¥18.34", 1080, 668, 1365, 730),
        n("修眉刀；❤修眉刀", 430, 748, 800, 806),
        n("安心购", 435, 866, 545, 926),
        n("7天无理由退货（需满足政策）", 585, 866, 1120, 926),
        n("不支持换货", 435, 940, 630, 1000),
        n("商品已下架，为您找到相似款", 175, 1050, 810, 1110),
        n("去看看", 1120, 1050, 1300, 1110),
        n("实付", 80, 1160, 180, 1220),
        n("（共减¥5）", 960, 1165, 1210, 1220),
        n("¥", 1220, 1165, 1250, 1220),
        n("18.34", 1260, 1160, 1365, 1220),
        n("订单编号", 80, 1290, 260, 1350),
        n("26110455000000", 820, 1290, 1230, 1350),
        n("删除订单", 520, 1450, 760, 1510),
        n("申请售后", 1080, 1450, 1320, 1510),
    )

    @Test
    fun vipBeiyinRatingRowsFilteredInSingleScreenAndAccumulatorAmount1834() {
        val single = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, vipKaiNodes(), screenHeightHint = 3200)
        assertTrue("VIP 单屏应 Parsed: $single", single is OrderParseOutcome.Parsed)
        val c1 = (single as OrderParseOutcome.Parsed).candidate
        assertEquals(1834L, c1.amountCents)
        assertTrue("remark=${c1.remark}", c1.remark.contains("修眉刀") && c1.remark.contains("KAI"))
        for (bad in listOf("物流服务", "商品体验", "售后服务", "相似款", "退款完成", "已下架")) {
            assertFalse("remark 不应含 $bad: ${c1.remark}", c1.remark.contains(bad))
        }

        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val d = acc.onFrame(ShoppingPlatform.VIP, vipKaiNodes(), screenW = 1440, screenH = 3200, nowMs = 1_000L)
        assertTrue("VIP 累积器有实付应直接 Ready: $d", d is ObservationDecision.Ready)
        val out = (d as ObservationDecision.Ready).outcome
        assertTrue("VIP 累积器应 Parsed: $out", out is OrderParseOutcome.Parsed)
        val c2 = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1834L, c2.amountCents)
        assertTrue(c2.remark.contains("修眉刀") && c2.remark.contains("KAI"))
        assertFalse(c2.remark.contains("物流"))
    }

    @Test
    fun sharedPartialNetAmountForTbAndVipSingleScreenAndAccumulator() {
        val tbNet = OrderDetailEngine.computeBlocksNetPaid(
            listOf(
                OrderDetailEngine.BlockNetPaidInput(false, 7203L, null),
                OrderDetailEngine.BlockNetPaidInput(true, 55284L, 55284L),
            ),
            basePaidCents = 62487L,
            isVip = false,
        )
        assertFalse(tbNet.allRefunded)
        assertEquals(7203L, tbNet.amountCents)

        val vipBlocks = listOf(
            OrderDetailEngine.BlockNetPaidInput(true, 7560L, null),
            OrderDetailEngine.BlockNetPaidInput(true, 12780L, null),
            OrderDetailEngine.BlockNetPaidInput(false, 6570L, null),
            OrderDetailEngine.BlockNetPaidInput(false, 6570L, null),
        )
        val vipNet = OrderDetailEngine.computeBlocksNetPaid(vipBlocks, basePaidCents = 25000L, isVip = true)
        val expectedKept = vipBlocks.filter { !it.refunded }.sumOf { it.discountPriceCents ?: 0L }
        val expectedAll = vipBlocks.sumOf { it.discountPriceCents ?: 0L }
        assertEquals(kotlin.math.round(25000.0 * expectedKept.toDouble() / expectedAll.toDouble()).toLong(), vipNet.amountCents)

        val allRefunded = OrderDetailEngine.computeBlocksNetPaid(
            listOf(OrderDetailEngine.BlockNetPaidInput(true, 100L, null), OrderDetailEngine.BlockNetPaidInput(true, 200L, null)),
            basePaidCents = 500L,
            isVip = true,
        )
        assertTrue("全退必须 allRefunded 不弹", allRefunded.allRefunded)
    }

    @Test
    fun jdWd40OcrSpansSeparateAndMergedPaidFormsParse990() {
        val orderNoSpan = "37990000000000001复制"
        val baseTexts = listOf(
            "M100" to Pair(80, 50), "23:15" to Pair(120, 60), "）完成" to Pair(640, 220),
            "自营WD-40京东自营旗舰店" to Pair(80, 420), "进店〉" to Pair(1180, 420),
            "近90天1万好评" to Pair(120, 490), "回头客超3.2万" to Pair(520, 490),
            "到手￥9.9" to Pair(1080, 620), "京东超市WD-40门锁润..：" to Pair(380, 620),
            "￥9.9" to Pair(1200, 665), "数量×1，门锁润滑油55ml √" to Pair(380, 725),
            "无理由退货政策·7天价保" to Pair(380, 795), "大品牌更安全" to Pair(80, 855),
            "快速润滑 消除开关门异响" to Pair(380, 915), "追加评价" to Pair(150, 980),
            "加购物车" to Pair(520, 980), "Ai使用说明退款/售后" to Pair(980, 980),
            "订单编号" to Pair(80, 1230), orderNoSpan to Pair(780, 1230),
            "支付方式" to Pair(80, 1330), "微信支付〉" to Pair(1100, 1330),
        )
        val separatePaid = baseTexts + listOf("实付款" to Pair(80, 1130), "共减¥2.86合计￥9.9" to Pair(980, 1130))
        val mergedPaid = baseTexts + listOf("实付款 共减¥2.86合计￥9.9" to Pair(80, 1130))

        for ((idx, spans) in listOf(separatePaid, mergedPaid).withIndex()) {
            val nodes = spans.mapIndexed { i, (t, xy) ->
                val left = xy.first
                val width = (t.length * 38).coerceAtLeast(70).coerceAtMost(650)
                n(t, left, xy.second, (left + width).coerceAtMost(1395), xy.second + 60)
            }.map { if (it.top == 1130) it.copy(top = it.top, bottom = it.top + 60) else it }
            val out = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, nodes, screenHeightHint = 3200)
            assertTrue("WD-40 form $idx 应 Parsed: $out", out is OrderParseOutcome.Parsed)
            val c = (out as OrderParseOutcome.Parsed).candidate
            assertEquals("form $idx 金额应为990分（取合计9.9不取共减2.86）", 990L, c.amountCents)
            assertTrue("备注应含门锁: ${c.remark}", c.remark.contains("门锁"))
            assertFalse("备注不应含使用说明: ${c.remark}", c.remark.contains("使用说明"))
            assertFalse("备注不应含退款: ${c.remark}", c.remark.contains("退款"))
            assertEquals("37990000000000001", c.orderNo)
        }
    }

    @Test
    fun shoppingHistoryBlockingRulesAndCrossSourceOrderNo() {
        val jdIgnored = recSimple("1", "京东", RecordStatus.IGNORED, "123456789012")
        val pddSameOrderNo = recSimple("2", "拼多多", RecordStatus.SUBMITTED, "123456789012")
        assertNull("跨平台同 orderNo 不串单", OrderMergeLogic.findShoppingRecordByOrder(listOf(jdIgnored), "拼多多", "123456789012"))
        assertEquals("2", OrderMergeLogic.findShoppingRecordByOrder(listOf(jdIgnored, pddSameOrderNo), "拼多多", "123456789012")?.id)
        assertNull(OrderMergeLogic.findShoppingRecordByOrder(listOf(jdIgnored, pddSameOrderNo), "京东", "999"))

        assertFalse("本地旧 IGNORED 但 7 天 key 已过期不再永久拦截", OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(false, true, RecordStatus.IGNORED))
        assertFalse("本地 IGNORED 无 7 天 key 时不拦截", OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(false, true, RecordStatus.IGNORED))
        assertTrue("点过忽略且 7 天 key 仍有效时拦截", OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(true, true, RecordStatus.IGNORED))
        assertFalse("本地记录已被用户删除时不吃 7 天 key", OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(true, false, RecordStatus.IGNORED))
        assertTrue("SUBMITTED 已入账仍防重复入账", OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(false, true, RecordStatus.SUBMITTED))
    }

    private fun pddIgnored(base: BillRecord) = base

    private fun recSimple(id: String, source: String, status: RecordStatus, orderNo: String) = BillRecord(
        id = id, dedupKey = id, source = source, amountCents = 100L, merchant = source,
        remark = "商品", orderNo = orderNo, timeMillis = 1L, status = status,
    )

    @Test
    fun windowMergeSchedulerRunningAlwaysResetsAcrossAllPathsAndTokens() {
        // 1. 正常 Parsed / NonBill 完成路径
        val s1 = WindowMergeScheduler()
        s1.onEvent("k1", true, 0L)
        val t1 = s1.onTimerFired("k1", 50L)!!
        assertTrue(s1.peekState("k1")!!.running)
        s1.onTerminalOutcome("k1", true, t1.passToken)
        assertFalse(s1.peekState("k1")!!.running)

        // 2. drop 路径
        val t2 = s1.onEvent("k2", true, 0L) ?: 50L
        val tk2 = run { s1.onTimerFired("k2", t2) ?: run { s1.onTimerFired("k2", 100L)!! } }
        assertTrue(s1.peekState("k2")!!.running)
        s1.onPassDropped("k2", tk2.passToken)
        assertFalse(s1.peekState("k2")!!.running)

        // 3. reject 路径
        s1.onEvent("k3", true, 0L)
        val tk3 = s1.onTimerFired("k3", 50L)!!
        assertTrue(s1.peekState("k3")!!.running)
        s1.onRejectedOutcome("k3", 60L, tk3.passToken)
        assertFalse(s1.peekState("k3")!!.running)

        // 4. 看门狗超时强制复位 + generation 失效旧结果
        s1.onEvent("k4", true, 0L)
        val tk4 = s1.onTimerFired("k4", 50L)!!
        assertFalse("未到超时不误复位", s1.onWatchdogTimeout("k4", tk4.passToken, 3_500L, timeoutMs = 3_500L))
        assertTrue(s1.onWatchdogTimeout("k4", tk4.passToken, 3_600L, timeoutMs = 3_500L))
        assertFalse("看门狗后 running 已复位", s1.peekState("k4")!!.running)
        assertFalse("超时失效后旧票据 generation 不再有效，晚到结果被丢弃", s1.isCurrentGeneration("k4", tk4.generation))
        assertNotNull("看门狗后可立即再发起新趟", run { s1.onEvent("k4", true, 3_700L); s1.onTimerFired("k4", 3_800L) })

        // 5. 旧票晚到 drop 不能误杀新票 running
        val curTk = s1.peekState("k4")
        assertTrue(curTk?.running == true)
        val newToken = curTk!!.runningPassToken
        s1.onPassDropped("k4", tk4.passToken)
        assertTrue("旧票复位调用不得清掉新票 running", s1.peekState("k4")!!.running)
        s1.ensureRunningCleared("k4", tk4.passToken)
        assertTrue(s1.peekState("k4")!!.running)
        s1.ensureRunningCleared("k4", newToken)
        assertFalse("当前票 finally 兜底清除 running", s1.peekState("k4")!!.running)

        // 6. 所有 outcome 类型正常处理一遍后 running 恒 false
        val s2 = WindowMergeScheduler()
        for (i in 0 until 30) {
            s2.onEvent("k", i % 5 == 0, i * 100L)
            val tk = s2.onTimerFired("k", i * 100L + 60L)
            if (tk != null) {
                when (i % 4) {
                    0 -> s2.onTerminalOutcome("k", true, tk.passToken)
                    1 -> s2.onPassDropped("k", tk.passToken)
                    2 -> s2.onRejectedOutcome("k", i * 100L + 70L, tk.passToken)
                    else -> { s2.ensureRunningCleared("k", tk.passToken) }
                }
            }
            assertFalse("迭代 $i 结束后 running 不得卡死", s2.peekState("k")!!.running)
        }
    }

    @Test
    fun payPassGateRelaxForParsedStillBlocksNonForeground() {
        assertFalse(PayPassGate.shouldDeliver(1L, 2L, 1L, 5L, true, true, relaxForParsed = false))
        assertTrue("Parsed 且仍在前台同窗口时允许交付防微事件丢弃", PayPassGate.shouldDeliver(1L, 2L, 1L, 5L, true, true, relaxForParsed = true))
        assertFalse("前台非目标支付 App 即使 Parsed 也绝不交付", PayPassGate.shouldDeliver(1L, 2L, 1L, 5L, false, true, relaxForParsed = true))
        assertFalse("窗口不存在即使 Parsed 也丢弃", PayPassGate.shouldDeliver(1L, 2L, 1L, 5L, true, false, relaxForParsed = true))
    }

    @Test
    fun shoppingAccountResolverSpecificCardAndDefaultFallback() {
        val accounts = listOf(AccountItem(name = "招行信用卡(8461)"), AccountItem(name = "零钱通"))
        val stNoLast = AppSettings(useLastAccountBook = false, defaultAccount = "零钱通")
        assertEquals("招行信用卡(8461)", ShoppingAccountResolver.resolve("招商银行信用卡(8461) >", "", "零钱通", accounts, stNoLast))
        val accountsNoTail = listOf(AccountItem(name = "招行信用卡"))
        assertEquals("招行信用卡", ShoppingAccountResolver.resolve("招商银行信用卡(8461)", "", "", accountsNoTail, stNoLast))
        assertEquals("零钱通", ShoppingAccountResolver.resolve("银行卡支付 >", "", "零钱通", accounts, stNoLast))
        assertEquals("", ShoppingAccountResolver.resolve("银行卡支付 >", "", "", accounts, stNoLast))
    }
}
