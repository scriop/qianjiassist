package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.ShoppingAccountResolver
import com.qianjiassistant.app.core.shopping.ObservationDecision
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingObservationAccumulator
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShoppingRefundAndStabilityTest {
    private class Loaded(
        val platform: ShoppingPlatform,
        val height: Int,
        val width: Int,
        val nodes: List<NodeSnapshot>,
        val orderNo: String?,
    )

    private fun load(name: String): Loaded {
        val raw = javaClass.classLoader?.getResourceAsStream("shopping/${name}_nodes.json")
            ?.bufferedReader()?.use { it.readText() }
            ?: File("src/test/resources/shopping/${name}_nodes.json").readText(Charsets.UTF_8)
        val obj = JSONObject(raw)
        val p = when (obj.getString("platform")) {
            "jd" -> ShoppingPlatform.JD
            "tb" -> ShoppingPlatform.TB
            "vip" -> ShoppingPlatform.VIP
            else -> ShoppingPlatform.PDD
        }
        val arr = obj.getJSONArray("nodes")
        val ns = (0 until arr.length()).map { i ->
            val n = arr.getJSONObject(i)
            NodeSnapshot(text = n.getString("text"), left = n.getInt("left"), top = n.getInt("top"), right = n.getInt("right"), bottom = n.getInt("bottom"))
        }
        return Loaded(p, obj.getInt("height"), obj.optInt("width", 1440), ns, obj.optString("orderNoMasked", null).takeIf { it.isNotBlank() })
    }

    @Test
    fun newTestJsonsContainNoPhoneNumbers() {
        for (n in listOf("jd_aftersale_done", "jd_mabu_normal", "tb_partial_refund", "vip_part1", "vip_part2", "vip_long_multi_refund")) {
            val raw = javaClass.classLoader?.getResourceAsStream("shopping/${n}_nodes.json")?.bufferedReader()?.use { it.readText() }
                ?: File("src/test/resources/shopping/${n}_nodes.json").readText(Charsets.UTF_8)
            assertFalse("$n carrier phone regex", Regex("""1[3-9]\d{9}""").containsMatchIn(raw))
            assertFalse("$n broad phone regex", Regex("""1\d{10}""").containsMatchIn(raw))
        }
    }

    @Test
    fun jdAfterSalePageSkippedInBothNodeAndOcrSpanModesAndNormalMabuParses() {
        val after = load("jd_aftersale_done")
        assertTrue(OrderDetailEngine.isAfterSaleDetailPage(after.nodes, after.height))
        val outNode = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, after.nodes, screenHeightHint = after.height)
        assertTrue("after node=$outNode", outNode is OrderParseOutcome.Skip)
        assertEquals("售后/退款详情页", (outNode as OrderParseOutcome.Skip).reason)

        val root = NodeSnapshot(children = after.nodes, top = 0, bottom = after.height, right = after.width)
        assertTrue(OrderDetailEngine.parse(ShoppingPlatform.JD, root) is OrderParseOutcome.Skip)

        val ocrSpansStyle = after.nodes.map { it.copy(text = it.text.replace("Ai 使用说明", "At使用说明")) }
        val outOcr = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, ocrSpansStyle, screenHeightHint = after.height)
        assertTrue("after ocr=$outOcr", outOcr is OrderParseOutcome.Skip)
    }

    @Test
    fun jdMabuRemarkAmountAndButtonWordsCleanInSeparateAndMergedTitleForms() {
        val s = load("jd_mabu_normal")
        val out1 = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, s.nodes, screenHeightHint = s.height)
        assertTrue("mabu1=$out1", out1 is OrderParseOutcome.Parsed)
        val c1 = (out1 as OrderParseOutcome.Parsed).candidate
        assertEquals(878L, c1.amountCents)
        assertTrue("remark=${c1.remark}", c1.remark.contains("抹布"))
        assertFalse(c1.remark.contains("使用说明"))
        assertFalse(c1.remark.contains("送朋友"))
        assertFalse(c1.remark.contains("评价服务"))
        assertEquals(s.orderNo, c1.orderNo)
        assertTrue("payMethod should have arrows trimmed: ${c1.payMethod}", c1.payMethod?.endsWith(">") != true && c1.payMethod?.endsWith("〉") != true)

        val mergedNodes = s.nodes.map { n ->
            if (n.label.contains("苏诺抹布")) {
                n.copy(text = "京东超市 苏诺抹布30*3… 到手¥8.78")
            } else if (n.label.contains("At使用说明") || n.label.contains("Ai 使用说明")) {
                n.copy(text = "At使用说明")
            } else {
                n
            }
        }
        val out2 = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, mergedNodes, screenHeightHint = s.height)
        assertTrue("mabu2=$out2", out2 is OrderParseOutcome.Parsed)
        val c2 = (out2 as OrderParseOutcome.Parsed).candidate
        assertEquals(878L, c2.amountCents)
        assertTrue(c2.remark.contains("抹布"))
        assertFalse(c2.remark.contains("使用说明") || c2.remark.contains("送朋友") || c2.remark.contains("¥"))
    }

    @Test
    fun jdOnlyButtonTextsNeverProducesButtonRemark() {
        val nodes = listOf(
            NodeSnapshot(text = "完成", left = 560, top = 230, right = 860, bottom = 290),
            NodeSnapshot(text = "送朋友", left = 200, top = 1040, right = 430, bottom = 1090),
            NodeSnapshot(text = "At使用说明", left = 1080, top = 1040, right = 1360, bottom = 1090),
            NodeSnapshot(text = "加购物车", left = 810, top = 1040, right = 1010, bottom = 1090),
            NodeSnapshot(text = "实付款", left = 60, top = 1190, right = 240, bottom = 1250),
            NodeSnapshot(text = "合计¥8.78", left = 950, top = 1190, right = 1340, bottom = 1250),
            NodeSnapshot(text = "订单编号 202702029906500", left = 60, top = 1310, right = 800, bottom = 1360),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, nodes, screenHeightHint = 3200)
        assertFalse("按钮文字不能充数：$out", out is OrderParseOutcome.Parsed && out.candidate.remark.contains("使用说明"))
        assertTrue(out !is OrderParseOutcome.Parsed)
    }

    @Test
    fun tbPartialRefundUsesPagePaidAmountAndOmitsRefundedItem() {
        val s = load("tb_partial_refund")
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, s.nodes, screenHeightHint = s.height)
        assertTrue("tb partial=$out", out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(7203L, c.amountCents)
        assertTrue("remark=${c.remark}", c.remark.contains("山壳裤"))
        assertFalse(c.remark.contains("跑鞋") || c.remark.contains("乘风"))
        assertTrue(c.remark.length <= 45)

        val withSecondRefund = s.nodes + NodeSnapshot(
            text = "退款成功 支付宝¥72.03", left = 100, top = 1360, right = 900, bottom = 1410,
        )
        val outAll = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, withSecondRefund, screenHeightHint = s.height)
        assertTrue("all refunded=$outAll", outAll is OrderParseOutcome.Skip)
    }

    @Test
    fun vipLongFullRefundSkipsAndPartialRefundUsesPagePaidAmount() {
        val s = load("vip_long_multi_refund")
        val outAll = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, s.nodes, screenHeightHint = s.height)
        assertTrue("vip full refund=$outAll", outAll is OrderParseOutcome.Skip)
        assertEquals("整单商品均已退款", (outAll as OrderParseOutcome.Skip).reason)

        val refundMarks = s.nodes.filter { it.label.trim().startsWith("退款完成") }.sortedBy { it.top }
        assertEquals(6, refundMarks.size)
        val keptRefundTops = refundMarks.take(2).map { it.top }.toSet()
        val partialNodes = s.nodes.filter { n ->
            val isMark = refundMarks.any { it.top == n.top && it.label == n.label }
            if (isMark) n.top in keptRefundTops else true
        }
        val outPart = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, partialNodes, screenHeightHint = s.height)
        assertTrue("vip partial=$outPart", outPart is OrderParseOutcome.Parsed)
        val c = (outPart as OrderParseOutcome.Parsed).candidate
        assertEquals(27360L, c.amountCents)
        assertTrue("部分退款备注=${c.remark}", c.remark.contains("透气") || c.remark.contains("马克华菲") || c.remark.contains("GXG"))
        assertFalse(c.remark.contains("退款完成"))
        assertTrue(c.remark.length <= 45)
    }

    private fun partialKeepLastTwoPart2Nodes(): List<NodeSnapshot> {
        val p2 = load("vip_part2").nodes
        return p2.filter { n ->
            val top = n.top
            val isMark = n.label.trim().startsWith("退款完成")
            !(isMark && top in 1080..1160) && !(isMark && top in 1610..1690)
        }
    }

    @Test
    fun observationAccumulatorWaitsWithoutPaidAndSkipsFullRefundAcrossScreens() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val p1 = load("vip_part1")
        val p2 = load("vip_part2")
        val pkg = ShoppingPlatform.VIP.pkg

        val d1 = acc.onFrame(ShoppingPlatform.VIP, p1.nodes, screenW = p1.width, screenH = p1.height, nowMs = 1_000L)
        assertTrue("首屏无实付应静默等待而非橱窗Skip或弹窗: $d1", d1 is ObservationDecision.Waiting)
        assertEquals(4, (d1 as ObservationDecision.Waiting).storedBlocks)
        assertEquals(4, acc.storedBlockCount(pkg, nowMs = 1_500L))

        val d2 = acc.onFrame(ShoppingPlatform.VIP, p2.nodes, screenW = p2.width, screenH = p2.height, nowMs = 2_000L)
        assertTrue("下屏露出实付但 6 件全退应 Skip: $d2", d2 is ObservationDecision.Ready)
        val out = (d2 as ObservationDecision.Ready).outcome
        assertTrue(out is OrderParseOutcome.Skip)
        assertEquals("整单商品均已退款", (out as OrderParseOutcome.Skip).reason)
        assertEquals(0, acc.storedBlockCount(pkg, nowMs = 2_100L))
    }

    @Test
    fun observationAccumulatorPartialRefundAcrossScreensComputesOnceWithCleanRemark() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val p1 = load("vip_part1")
        val p2Nodes = partialKeepLastTwoPart2Nodes()
        val pkg = ShoppingPlatform.VIP.pkg

        val d1 = acc.onFrame(ShoppingPlatform.VIP, p1.nodes, screenW = p1.width, screenH = p1.height, nowMs = 10_000L)
        assertTrue(d1 is ObservationDecision.Waiting)
        assertEquals(4, acc.storedBlockCount(pkg, nowMs = 10_100L))

        val d2 = acc.onFrame(ShoppingPlatform.VIP, p2Nodes, screenW = p1.width, screenH = p1.height, nowMs = 20_000L)
        assertTrue("部分退款跨屏应 Parsed: $d2", d2 is ObservationDecision.Ready)
        val out = (d2 as ObservationDecision.Ready).outcome
        assertTrue("expected Parsed got $out", out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals("多屏部分退款按比例净实付: remark=${c.remark}", 14220L, c.amountCents)
        assertTrue("remark=${c.remark}", c.remark.contains("GXG"))
        assertFalse("多商品只取首个商品名不带等N件: ${c.remark}", c.remark.contains("等"))
        assertFalse("已退的马克华菲不应进备注: ${c.remark}", c.remark.contains("马克华菲"))
        assertFalse("已退的透气款不应进备注: ${c.remark}", c.remark.contains("透气"))
        assertEquals("202702029906660", c.orderNo)
        assertEquals(0, acc.storedBlockCount(pkg, nowMs = 20_100L))
    }

    @Test
    fun observationAccumulatorExcludesBottomHalfBlockWithoutRefundOrCartBoundary() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val nodes = listOf(
            NodeSnapshot(text = "已完成", left = 600, top = 200, right = 800, bottom = 250),
            NodeSnapshot(text = "唯品会自营", left = 80, top = 300, right = 350, bottom = 350),
            NodeSnapshot(text = "完整商品甲【纯棉】", left = 420, top = 420, right = 950, bottom = 470),
            NodeSnapshot(text = "优惠后￥75.6", left = 1100, top = 420, right = 1380, bottom = 470),
            NodeSnapshot(text = "卡其色；L", left = 425, top = 490, right = 700, bottom = 535),
            NodeSnapshot(text = "退款完成>", left = 1130, top = 640, right = 1370, bottom = 690),
            NodeSnapshot(text = "加入购物车", left = 1080, top = 760, right = 1320, bottom = 810),
            // 屏幕下边缘半截商品：有标题和折后价，但下方退款标记/加入购物车尚未露出
            NodeSnapshot(text = "半截商品乙【羊毛】", left = 420, top = 2180, right = 950, bottom = 2230),
            NodeSnapshot(text = "优惠后￥88", left = 1120, top = 2180, right = 1380, bottom = 2230),
            NodeSnapshot(text = "黑色；XL", left = 425, top = 2250, right = 700, bottom = 2295),
        )
        val blocks = OrderDetailEngine.extractVipCompleteBlocks(nodes, screenW = 1440, screenH = 2320)
        assertEquals("半截块不应入库", 1, blocks.size)
        assertEquals("完整商品甲【纯棉】", blocks.first().title)

        val decision = acc.onFrame(ShoppingPlatform.VIP, nodes, screenW = 1440, screenH = 2320, nowMs = 1_000L)
        assertTrue(decision is ObservationDecision.Waiting)
        assertEquals(1, (decision as ObservationDecision.Waiting).storedBlocks)
    }

    @Test
    fun observationAccumulatorExpiresByTtlAndClearsOnExitOrPanelShow() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val p1 = load("vip_part1")
        val p2Partial = partialKeepLastTwoPart2Nodes()
        val pkg = ShoppingPlatform.VIP.pkg

        acc.onFrame(ShoppingPlatform.VIP, p1.nodes, screenW = p1.width, screenH = p1.height, nowMs = 50_000L)
        assertEquals(4, acc.storedBlockCount(pkg, nowMs = 60_900L))
        assertEquals("超过 11 秒未更新自动清空", 0, acc.storedBlockCount(pkg, nowMs = 61_100L))

        val expiredFrame = acc.onFrame(ShoppingPlatform.VIP, p2Partial, screenW = p1.width, screenH = p1.height, nowMs = 62_000L)
        assertTrue("过期后只看到下屏，不含过期前已退商品，应按本屏未退两件与原价比例口径或单屏结果，绝不混入过期 4 件", expiredFrame is ObservationDecision.Ready)
        val expiredCand = ((expiredFrame as ObservationDecision.Ready).outcome as OrderParseOutcome.Parsed).candidate
        assertFalse("过期缓冲不应混入上一批备注", expiredCand.remark.contains("等6件"))

        acc.onFrame(ShoppingPlatform.VIP, p1.nodes, screenW = p1.width, screenH = p1.height, nowMs = 100_000L)
        assertEquals(4, acc.storedBlockCount(pkg, nowMs = 100_100L))
        acc.clear(pkg)
        assertEquals("离开购物App清空", 0, acc.storedBlockCount(pkg, nowMs = 100_200L))

        acc.onFrame(ShoppingPlatform.VIP, p1.nodes, screenW = p1.width, screenH = p1.height, nowMs = 110_000L)
        acc.clear(pkg)
        assertEquals("确认面板弹出/保存/忽略清空", 0, acc.storedBlockCount(pkg, nowMs = 110_100L))
    }

    @Test
    fun orderListTabsSkippedWhileSinglePendingReceiptDetailNotMisclassified() {
        val listNodes = listOf(
            NodeSnapshot(text = "Q搜索我的订单", left = 380, top = 360, right = 680, bottom = 410),
            NodeSnapshot(text = "全部", left = 230, top = 490, right = 360, bottom = 545),
            NodeSnapshot(text = "待付款", left = 570, top = 620, right = 730, bottom = 670),
            NodeSnapshot(text = "待收货", left = 800, top = 624, right = 955, bottom = 665),
            NodeSnapshot(text = "待使用", left = 1040, top = 625, right = 1180, bottom = 665),
        )
        assertTrue(OrderDetailEngine.isOrderListFilterTabsPage(listNodes, screenHeightHint = 3200))
        assertEquals("订单列表页", (OrderDetailEngine.parseNodes(ShoppingPlatform.JD, listNodes, 1_000L, 3200) as OrderParseOutcome.Skip).reason)

        val detailNodes = listOf(
            NodeSnapshot(text = "待收货", left = 650, top = 220, right = 820, bottom = 270),
            NodeSnapshot(text = "商品标题未退款包邮", left = 420, top = 600, right = 1050, bottom = 650),
            NodeSnapshot(text = "实付款", left = 60, top = 1100, right = 220, bottom = 1150),
            NodeSnapshot(text = "¥66.00", left = 1150, top = 1100, right = 1380, bottom = 1150),
        )
        assertFalse(OrderDetailEngine.isOrderListFilterTabsPage(detailNodes, screenHeightHint = 3200))
        assertTrue(OrderDetailEngine.parseNodes(ShoppingPlatform.JD, detailNodes, 1_000L, 3200) !is OrderParseOutcome.Skip)
    }

    @Test
    fun vipTagRowWithPriceTokenNeverFallsBackToRawTagTextAsTitle() {
        val nodes = listOf(
            NodeSnapshot(text = "已完成", left = 650, top = 220, right = 820, bottom = 280),
            NodeSnapshot(text = "自营 | 某品牌旗舰店", left = 250, top = 520, right = 860, bottom = 580),
            NodeSnapshot(text = "Lee Cooper 德训鞋女复古通勤", left = 420, top = 640, right = 1060, bottom = 700),
            NodeSnapshot(text = "优惠后 ¥237.5", left = 1110, top = 640, right = 1370, bottom = 700),
            NodeSnapshot(text = "米色（增高6CM）；37", left = 425, top = 715, right = 780, bottom = 775),
            // 某行带有优惠后价格片段但清洗后整行没有商品标题（纯标签/安心购行）——不得回退拿原始标签当标题
            NodeSnapshot(text = "安心购7天无理由退换", left = 425, top = 880, right = 880, bottom = 935),
            NodeSnapshot(text = "优惠后¥237.5", left = 1110, top = 880, right = 1370, bottom = 935),
            NodeSnapshot(text = "安心购", left = 435, top = 970, right = 545, bottom = 1030),
            NodeSnapshot(text = "实付", left = 80, top = 1150, right = 180, bottom = 1210),
            NodeSnapshot(text = "¥475", left = 1180, top = 1150, right = 1370, bottom = 1210),
        )
        val blocks = OrderDetailEngine.extractVipCompleteBlocks(nodes, screenW = 1440, screenH = 3200)
        assertEquals(1, blocks.size)
        assertTrue(blocks.first().title.contains("Lee Cooper"))
        assertFalse(blocks.any { it.title.contains("安心购") || it.title.contains("无理由") })
    }

    @Test
    fun vipSplitYuanAndDigitsSiblingNodesExtractPaidAmount() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val nodes = listOf(
            NodeSnapshot(text = "已完成", left = 650, top = 209, right = 830, bottom = 301),
            NodeSnapshot(text = "自营 | Havva官方特卖旗舰店", left = 250, top = 529, right = 960, bottom = 604),
            NodeSnapshot(text = "Havva 100%绵羊毛大衣静奢风", left = 420, top = 764, right = 1050, bottom = 833),
            NodeSnapshot(text = "优惠后 ¥450", left = 1110, top = 764, right = 1370, bottom = 833),
            NodeSnapshot(text = "藏蓝；S", left = 425, top = 848, right = 660, bottom = 908),
            NodeSnapshot(text = "安心购", left = 435, top = 969, right = 540, bottom = 1029),
            NodeSnapshot(text = "实付", left = 80, top = 1139, right = 210, bottom = 1204),
            NodeSnapshot(text = "（共减¥240）", left = 960, top = 1147, right = 1220, bottom = 1207),
            NodeSnapshot(text = "¥", left = 1235, top = 1141, right = 1265, bottom = 1207),
            NodeSnapshot(text = "450", left = 1270, top = 1139, right = 1375, bottom = 1208),
            NodeSnapshot(text = "订单编号", left = 80, top = 1268, right = 250, bottom = 1333),
            NodeSnapshot(text = "全部信息", left = 270, top = 1268, right = 480, bottom = 1333),
            NodeSnapshot(text = "26113055332385", left = 830, top = 1268, right = 1240, bottom = 1333),
            NodeSnapshot(text = "复制", left = 1260, top = 1268, right = 1370, bottom = 1333),
        )
        val decision = acc.onFrame(ShoppingPlatform.VIP, nodes, screenW = 1440, screenH = 3200, nowMs = 1_000L)
        assertTrue("拆开的¥与450应能拼出45000并直接弹: $decision", decision is ObservationDecision.Ready)
        val out = (decision as ObservationDecision.Ready).outcome
        assertTrue(out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(45000L, c.amountCents)
        assertEquals("26113055332385", c.orderNo)
        assertTrue("remark=${c.remark}", c.remark.contains("Havva") || c.remark.contains("绵羊毛"))
    }

    @Test
    fun vipUnrefundedOrderWithoutCartButtonUsesAnxinguTagAsCompleteBoundary() {
        val acc = ShoppingObservationAccumulator(ttlMs = 11_000L)
        val nodes = listOf(
            NodeSnapshot(text = "已签收", left = 600, top = 220, right = 800, bottom = 275),
            NodeSnapshot(text = "唯品会自营", left = 80, top = 700, right = 350, bottom = 760),
            NodeSnapshot(text = "鸭鸭【爆款毛领】羽绒服", left = 420, top = 845, right = 1080, bottom = 900),
            NodeSnapshot(text = "优惠后￥293", left = 1100, top = 845, right = 1370, bottom = 900),
            NodeSnapshot(text = "青色；180", left = 425, top = 920, right = 680, bottom = 970),
            NodeSnapshot(text = "安心购", left = 430, top = 1040, right = 540, bottom = 1090),
            NodeSnapshot(text = "海澜之家 雅黑时尚通勤鞋", left = 420, top = 1220, right = 1080, bottom = 1275),
            NodeSnapshot(text = "优惠后￥254", left = 1100, top = 1220, right = 1370, bottom = 1275),
            NodeSnapshot(text = "黑色；43", left = 425, top = 1295, right = 680, bottom = 1345),
            NodeSnapshot(text = "安心购", left = 430, top = 1420, right = 540, bottom = 1470),
            NodeSnapshot(text = "实付", left = 80, top = 1600, right = 180, bottom = 1660),
            NodeSnapshot(text = "（共减¥11）¥547", left = 990, top = 1595, right = 1370, bottom = 1660),
            NodeSnapshot(text = "订单编号", left = 80, top = 1730, right = 260, bottom = 1785),
            NodeSnapshot(text = "26122736000000", left = 820, top = 1730, right = 1240, bottom = 1785),
        )
        val decision = acc.onFrame(ShoppingPlatform.VIP, nodes, screenW = 1440, screenH = 3200, nowMs = 1_000L)
        assertTrue("正常无加入购物车的唯品会详情应直接Parsed: $decision", decision is ObservationDecision.Ready)
        val out = (decision as ObservationDecision.Ready).outcome
        assertTrue(out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(54700L, c.amountCents)
        assertTrue("remark=${c.remark}", c.remark.contains("鸭鸭") && !c.remark.contains("海澜之家") && !c.remark.contains("等"))
        assertEquals("已签收", c.statusLabel)
    }

    @Test
    fun tbTitleNotShiftedByServiceTagRowsBetweenSpecAndPaidPrice() {
        val nodes = listOf(
            NodeSnapshot(text = "交易成功", left = 620, top = 230, right = 860, bottom = 290),
            NodeSnapshot(text = "天猫超市旗舰店", left = 230, top = 810, right = 500, bottom = 870),
            NodeSnapshot(text = "洽洽小而香西瓜子奶油味系列瓜子", left = 430, top = 1080, right = 1100, bottom = 1145),
            NodeSnapshot(text = "【家庭分享装】小而香540g奶油味", left = 430, top = 1145, right = 1120, bottom = 1200),
            NodeSnapshot(text = "破损包退", left = 430, top = 1225, right = 575, bottom = 1270),
            NodeSnapshot(text = "7天无理由退换", left = 595, top = 1225, right = 800, bottom = 1270),
            NodeSnapshot(text = "上门换新", left = 820, top = 1225, right = 965, bottom = 1270),
            NodeSnapshot(text = "实付价 ¥25.9", left = 430, top = 1300, right = 760, bottom = 1350),
            NodeSnapshot(text = "价格明细", left = 765, top = 1300, right = 900, bottom = 1350),
            NodeSnapshot(text = "申请售后", left = 770, top = 1380, right = 990, bottom = 1440),
            NodeSnapshot(text = "加入购物车", left = 1080, top = 1380, right = 1350, bottom = 1440),

            NodeSnapshot(text = "高露洁劲白小苏打茉莉白茶牙膏", left = 430, top = 1570, right = 1110, bottom = 1635),
            NodeSnapshot(text = "180g;茉莉白茶180g", left = 430, top = 1640, right = 850, bottom = 1695),
            NodeSnapshot(text = "大促价保", left = 430, top = 1720, right = 575, bottom = 1765),
            NodeSnapshot(text = "破损包退", left = 595, top = 1720, right = 740, bottom = 1765),
            NodeSnapshot(text = "上门换新", left = 760, top = 1720, right = 905, bottom = 1765),
            NodeSnapshot(text = "实付价 ¥0.99", left = 430, top = 1800, right = 760, bottom = 1850),
            NodeSnapshot(text = "闲鱼转卖", left = 450, top = 1880, right = 670, bottom = 1940),
            NodeSnapshot(text = "申请售后", left = 770, top = 1880, right = 990, bottom = 1940),

            NodeSnapshot(text = "实付款", left = 60, top = 2500, right = 220, bottom = 2560),
            NodeSnapshot(text = "¥26.89", left = 1130, top = 2500, right = 1380, bottom = 2560),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, nodes, 1_000L, 3200)
        assertTrue("tb with service tags=$out", out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(2689L, c.amountCents)
        assertTrue("首件备注应以洽洽开头: ${c.remark}", c.remark.startsWith("洽洽"))
        assertFalse("备注不能含服务标签: ${c.remark}", c.remark.contains("破损包退") || c.remark.contains("上门换新"))
        assertFalse("只记首件商品名不含第二件: ${c.remark}", c.remark.contains("高露洁") || c.remark.contains("等"))
    }

    @Test
    fun taobaoOrderListWithSelectionTabsOrMultiplePaidRowsNeverParsesAsOrder() {
        val listTabs = listOf(
            NodeSnapshot(text = "跳往搜索页", left = 180, top = 200, right = 360, bottom = 290),
            NodeSnapshot(text = "全部未选中", left = 60, top = 377, right = 200, bottom = 455),
            NodeSnapshot(text = "购物已选中", left = 220, top = 377, right = 360, bottom = 455),
            NodeSnapshot(text = "全部订单", left = 60, top = 515, right = 200, bottom = 620),
            NodeSnapshot(text = "待付款", left = 260, top = 515, right = 400, bottom = 620),
            NodeSnapshot(text = "待发货", left = 460, top = 515, right = 600, bottom = 620),
            NodeSnapshot(text = "待收货", left = 660, top = 515, right = 800, bottom = 620),
            NodeSnapshot(text = "天猫超市", left = 80, top = 1177, right = 300, bottom = 1263),
            NodeSnapshot(text = "交易成功", left = 330, top = 1184, right = 500, bottom = 1256),
            NodeSnapshot(text = "实付款", left = 80, top = 1680, right = 240, bottom = 1743),
            NodeSnapshot(text = "¥64.8", left = 1100, top = 1679, right = 1300, bottom = 1744),
        )
        assertTrue(OrderDetailEngine.isOrderListFilterTabsPage(listTabs, screenHeightHint = 3200))
        assertEquals("订单列表页", (OrderDetailEngine.parseNodes(ShoppingPlatform.TB, listTabs, 1_000L, 3200) as OrderParseOutcome.Skip).reason)

        val scrolledListNoTabs = listOf(
            NodeSnapshot(text = "天猫超市", left = 80, top = 300, right = 300, bottom = 380),
            NodeSnapshot(text = "金鸽多味瓜子260g", left = 420, top = 420, right = 1000, bottom = 490),
            NodeSnapshot(text = "实付款", left = 80, top = 600, right = 240, bottom = 660),
            NodeSnapshot(text = "¥64.8", left = 1100, top = 600, right = 1300, bottom = 660),
            NodeSnapshot(text = "天猫超市", left = 80, top = 1100, right = 300, bottom = 1180),
            NodeSnapshot(text = "洽洽瓜子", left = 420, top = 1220, right = 1000, bottom = 1290),
            NodeSnapshot(text = "实付款", left = 80, top = 1400, right = 240, bottom = 1460),
            NodeSnapshot(text = "¥16.34", left = 1100, top = 1400, right = 1300, bottom = 1460),
        )
        assertTrue(OrderDetailEngine.isOrderListFilterTabsPage(scrolledListNoTabs, screenHeightHint = 3200))
        assertEquals("订单列表页", (OrderDetailEngine.parseNodes(ShoppingPlatform.TB, scrolledListNoTabs, 1_000L, 3200) as OrderParseOutcome.Skip).reason)
    }

    @Test
    fun nonHeaderWaitPayTextDoesNotRejectBoughtOrderPage() {
        val nodes = listOf(
            NodeSnapshot(text = "交易成功", left = 650, top = 230, right = 850, bottom = 285),
            NodeSnapshot(text = "商品标题底部推荐位", left = 420, top = 600, right = 1050, bottom = 650),
            NodeSnapshot(text = "实付款", left = 60, top = 1200, right = 220, bottom = 1250),
            NodeSnapshot(text = "合计 ¥72.03", left = 1080, top = 1200, right = 1380, bottom = 1250),
            NodeSnapshot(text = "待付款", left = 120, top = 2650, right = 280, bottom = 2700),
        )
        assertFalse(OrderDetailEngine.parseNodes(ShoppingPlatform.TB, nodes, 1_000L, 3200) is OrderParseOutcome.Skip)
    }

    @Test
    fun handledMemoryOnlyAppliesWhileMatchingRecordStillInRecognitionList() {
        val candidate = com.qianjiassistant.app.core.shopping.OrderCandidate(
            source = "京东", merchant = "京东", remark = "抹布", amountCents = 878L, payMethod = null,
            orderNo = "202702029906540", timeMillis = 1_000L, timeEstimated = true, statusLabel = "已完成",
        )
        val rec = com.qianjiassistant.app.core.BillRecord(
            id = "r1", dedupKey = "dk", source = "京东", amountCents = 878L, merchant = "京东",
            remark = "抹布", orderNo = "202702029906540", timeMillis = 1_000L, status = com.qianjiassistant.app.core.RecordStatus.IGNORED,
        )
        assertTrue(com.qianjiassistant.app.core.shopping.OrderMergeLogic.hasLocalRecordForCandidate(candidate, listOf(rec)))
        assertFalse("识别记录删掉后不再吃 7 天忽略", com.qianjiassistant.app.core.shopping.OrderMergeLogic.hasLocalRecordForCandidate(candidate, emptyList()))

        val noOrderCand = candidate.copy(orderNo = null)
        assertTrue(com.qianjiassistant.app.core.shopping.OrderMergeLogic.hasLocalRecordForCandidate(noOrderCand, listOf(rec)))
        assertFalse(com.qianjiassistant.app.core.shopping.OrderMergeLogic.hasLocalRecordForCandidate(noOrderCand, listOf(rec.copy(remark = "别的商品"))))
    }

    @Test
    fun shoppingAccountResolverNeverFillsDirtyPayMethodAndFollowsChain() {
        val settings = AppSettings(useLastAccountBook = true, defaultAccount = "默认零钱账户")
        val accounts = listOf(AccountItem(name = "招行信用卡(8461)"), AccountItem(name = "招商储蓄卡尾号1234"), AccountItem(name = "默认零钱账户"))

        assertEquals("银行卡支付", ShoppingAccountResolver.cleanPayMethod("银行卡支付 >"))
        assertEquals("银行卡支付", ShoppingAccountResolver.cleanPayMethod("银行卡支付〉"))

        assertEquals(
            "默认零钱账户",
            ShoppingAccountResolver.resolve("银行卡支付 >", "", "默认零钱账户", accounts, settings.copy(useLastAccountBook = false)),
        )
        assertEquals(
            "招行信用卡(8461)",
            ShoppingAccountResolver.resolve("银行卡支付 >", "招行信用卡(8461)", "默认零钱账户", accounts, settings),
        )
        assertEquals(
            "默认零钱账户",
            ShoppingAccountResolver.resolve("银行卡支付", "", "默认零钱账户", accounts, settings.copy(useLastAccountBook = false, defaultAccount = "")),
        )
        assertEquals(
            "招行信用卡(8461)",
            ShoppingAccountResolver.resolve("招商银行信用卡", "", "", accounts, settings.copy(useLastAccountBook = false, defaultAccount = "")),
        )
        assertEquals(
            "招商储蓄卡尾号1234",
            ShoppingAccountResolver.resolve("招商银行卡支付(1234) >", "", "", accounts, settings.copy(useLastAccountBook = false, defaultAccount = "")),
        )
        assertEquals(
            "",
            ShoppingAccountResolver.resolve("银行卡支付 >", "", "", emptyList(), settings.copy(useLastAccountBook = false, defaultAccount = "")),
        )
    }
}
