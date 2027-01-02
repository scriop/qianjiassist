package com.qianjiassistant.app

import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PaymentPageClassifier
import com.qianjiassistant.app.core.PaymentPageType
import com.qianjiassistant.app.core.PaymentRecognitionEngine
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.core.ocr.OcrBillParser
import com.qianjiassistant.app.core.ocr.OcrSpan
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ObservationDecision
import com.qianjiassistant.app.core.shopping.ShoppingObservationAccumulator
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.junit.Assert.*
import org.junit.Test

class ThreeCaseFixRegressionTest {
    private val nowMs = TimeFormats.parsePageTime("2027-01-02 09:41:00", 0L)!!

    private fun s(text: String, l: Int, t: Int, r: Int, b: Int, conf: Float = 0.96f) =
        OcrSpan(text, conf, l, t, r, b)

    private fun wechatSpans() = listOf(
        s("11584", 858, 56, 1334, 114, 0.84f),
        s("09:41", 101, 68, 242, 116, 1.00f),
        s("KB/s", 862, 96, 915, 116, 0.91f),
        s("全部账单", 1166, 222, 1387, 270, 1.00f),
        s("X", 50, 232, 80, 262, 0.60f),
        s("慧掌柜", 673, 480, 768, 512, 0.99f),
        s("成都市达州炒饭", 569, 558, 872, 594, 1.00f),
        s("-13.00", 606, 680, 835, 736, 1.00f),
        s("当前状态", 105, 980, 254, 1018, 1.00f),
        s("支付成功", 332, 980, 479, 1018, 1.00f),
        s("支付时间", 107, 1056, 250, 1088, 1.00f),
        s("2026年12月30日22:38:01", 336, 1056, 759, 1086, 0.97f),
        s("商品", 105, 1126, 178, 1166, 1.00f),
        s("3967达州炒饭", 336, 1130, 559, 1160, 1.00f),
        s("商户全称", 105, 1200, 254, 1238, 1.00f),
        s("商户_测试", 334, 1202, 532, 1234, 0.98f),
        s("收单机构", 103, 1272, 252, 1310, 1.00f),
        s("拉卡拉支付股份有限公司", 336, 1276, 731, 1306, 1.00f),
        s("支付方式", 103, 1346, 252, 1384, 1.00f),
        s("招商银行信用卡（8461）", 336, 1352, 688, 1380, 0.96f),
        s("交易单号", 103, 1420, 252, 1458, 1.00f),
        s("450000000020261230000000000001", 334, 1426, 921, 1454, 0.99f),
        s("商户单号", 105, 1496, 250, 1528, 1.00f),
        s("2026123011011300000000000000001", 336, 1498, 964, 1526, 1.00f),
        s("小好哒商家", 1058, 1758, 1279, 1796, 0.89f),
        s("商家小程序", 109, 1760, 287, 1792, 1.00f),
        s("账单服务", 105, 1952, 248, 1984, 1.00f),
        s("③对订单有疑惑", 111, 2120, 395, 2158, 0.92f),
        s("发起群收款", 761, 2120, 1007, 2158, 1.00f),
        s("目在此商户的交易", 111, 2238, 428, 2274, 0.97f),
        s("申请电子凭证", 815, 2242, 1040, 2272, 1.00f),
        s("☆", 765, 2244, 792, 2272, 0.65f),
        s("本服务由财付通提供", 583, 3010, 860, 3040, 1.00f)
    )

    private fun tbNodes() = listOf(
        s("85", 761, 49, 1180, 101),
        s("09:40", 93, 60, 227, 103),
        s("KB/s", 770, 83, 820, 103),
        s("交易成功", 509, 216, 770, 270),
        s("已签收", 60, 376, 288, 419),
        s("魏呵呵86-176****4209送至光明..，>", 318, 382, 1196, 417),
        s("送货上门", 126, 554, 330, 597),
        s("天猫超市", 205, 725, 408, 767),
        s("直播中>", 1050, 760, 1215, 798),
        s("天猫超市", 71, 766, 156, 790),
        s("88VIP好评率98%，平均8小时退款", 206, 803, 833, 835),
        s("天猫超市双1", 149, 926, 253, 950),
        s("小米米家除湿机13L家用客厅抽..√￥8", 389, 943, 1135, 975),
        s("￥899", 1121, 945, 1220, 974),
        s("13L大除湿量", 67, 1014, 200, 1041),
        s("x1", 1182, 1020, 1227, 1062),
        s("米家智能除湿机13L", 387, 1023, 728, 1055),
        s("智能恒湿干衣降噪", 71, 1046, 198, 1070),
        s("大促价保", 382, 1093, 521, 1126),
        s("破损包退", 558, 1094, 699, 1123),
        s("7天无理由退换", 739, 1096, 966, 1123),
        s("商品下架", 116, 1153, 278, 1190),
        s("实付价￥537.89价格明细>", 384, 1162, 920, 1203),
        s("备忘", 1095, 1162, 1226, 1205),
        s("去看看>", 999, 1281, 1161, 1317),
        s("为你推荐更多同款", 100, 1283, 485, 1317),
        s("闲鱼转卖", 706, 1404, 883, 1446),
        s("申请售后", 1003, 1407, 1173, 1445),
        s("实付款", 55, 1533, 208, 1578),
        s("共减￥361.11|￥", 582, 1542, 880, 1578),
        s("￥537.89|明细", 862, 1542, 1215, 1576),
        s("优惠解析", 59, 1644, 219, 1679),
        s("|红包抵￥84.31官方立减抵￥200其余优惠抵￥76.8", 262, 1645, 1126, 1679),
        s("7", 1193, 1647, 1222, 1677),
        s("订单信息共8项√", 60, 1845, 426, 1880),
        s("331650000000000001丨复制", 646, 1845, 1222, 1878),
        s("订单保障共6项", 57, 1978, 354, 2013),
        s("凭据：2026年10月21日下单交易快照>", 457, 1980, 1206, 2013),
        s("广告", 1160, 2133, 1224, 2168),
        s("用外谷口面", 892, 2328, 1046, 2381),
        s("OP-1", 502, 2540, 532, 2563),
        s("查看物流", 681, 2646, 859, 2689),
        s("追加评价", 361, 2648, 535, 2685),
        s("闲鱼转卖", 1005, 2650, 1179, 2687),
        s("客服更多", 48, 2687, 227, 2723)
    ).map { NodeSnapshot(text = it.text, left = it.l, top = it.t, right = it.r, bottom = it.b) }

    private fun vipNodes() = listOf(
        s("8 84", 757, 49, 1185, 111),
        s("09:41", 88, 61, 217, 105),
        s(">", 1045, 173, 1111, 232),
        s("已完成", 557, 202, 731, 252),
        s("分享", 1042, 244, 1111, 288),
        s("100%正品", 74, 355, 337, 396),
        s("丨官方自营·中国人保承保", 354, 355, 854, 393),
        s("唯品会自营", 80, 476, 325, 523),
        s("贵色【老钱风】25秋新款..：优惠后￥146", 382, 585, 1211, 626),
        s("￥149", 1137, 637, 1214, 679),
        s("咖啡；XL", 382, 655, 548, 693),
        s("x1", 1157, 685, 1220, 732),
        s("退款完成>", 1014, 761, 1211, 802),
        s("【安心购7天无理由退换]", 391, 764, 751, 802),
        s("加入购物车", 968, 934, 1171, 976),
        s("」贵色【慵懒风】高端美..：优惠后￥128.43", 380, 1058, 1214, 1096),
        s("￥135.43", 1088, 1111, 1214, 1149),
        s("米灰；L", 380, 1126, 525, 1170),
        s("x1", 1157, 1158, 1220, 1202),
        s("退款完成>", 1014, 1234, 1211, 1275),
        s("【安心购7天无理由退换]", 391, 1237, 751, 1275),
        s("加入购物车", 968, 1408, 1174, 1449),
        s("马克华菲秋季设计感明线..：", 382, 1531, 951, 1569),
        s("优惠后 ￥141", 1005, 1531, 1211, 1569),
        s("￥169", 1134, 1584, 1217, 1622),
        s("燕麦灰；XL", 377, 1599, 594, 1640),
        s("x1", 1157, 1631, 1220, 1675),
        s("退款完成>", 1014, 1708, 1211, 1749),
        s("【安心购]7天无理由退换]", 391, 1711, 751, 1749),
        s("领10元券", 942, 1825, 1094, 1872),
        s("加入购物车", 962, 1881, 1174, 1925),
        s("Musz0om【含绵羊毛】：优惠后￥90.65", 380, 2002, 1211, 2046),
        s("￥92.65", 1100, 2058, 1214, 2096),
        s("黑灰；XL", 377, 2075, 551, 2116),
        s("x1", 1162, 2105, 1217, 2146),
        s("【安心购[7天无理由退换]", 391, 2184, 757, 2219),
        s("[91颗唯爱心>", 782, 2184, 994, 2219),
        s("Q 商品已下架，为您找到相似款", 105, 2325, 691, 2363),
        s("去看看>", 1002, 2325, 1171, 2366),
        s("贵色【针织纹理】高端..：优惠后￥151.84", 382, 2443, 1211, 2484),
        s("￥154.84", 1085, 2496, 1214, 2537),
        s("灰色；XL", 380, 2513, 554, 2554),
        s("x1", 1157, 2543, 1220, 2590),
        s("退款完成>", 1014, 2619, 1211, 2663),
        s("【安心购7天无理由退换]", 391, 2622, 751, 2660),
        s("加入购物车", 968, 2795, 1174, 2837),
        s("贵色【龙甲肌理】高端..．优惠后￥136.64", 382, 2916, 1211, 2957),
        s("￥143.64", 1088, 2969, 1214, 3007),
        s("黑色；L", 380, 2987, 528, 3028),
        s("x1", 1157, 3016, 1220, 3060),
        s("退款完成>", 1014, 3092, 1211, 3136),
        s("【安心购[7天无理由退换]", 391, 3095, 751, 3134),
        s("加入购物车", 968, 3266, 1174, 3307),
        s("实付", 71, 3389, 157, 3433),
        s("（共减￥50）¥794.56", 817, 3395, 1214, 3436),
        s("订单编号全部信息", 68, 3507, 488, 3548),
        s("26120000999999丨 复制", 762, 3507, 1211, 3545),
        s("超级VIP|超级VIP本单已为你节省￥2.00", 60, 3625, 837, 3666),
        s(">", 1180, 3627, 1220, 3669),
        s("安心购服务", 71, 3774, 317, 3819),
        s("含15天质量无忧等服务〉", 765, 3774, 1200, 3813),
        s("10天价保（有效期至26-12-25 24时）", 114, 3907, 817, 3951),
        s("已失效", 1062, 3907, 1182, 3951),
        s("不合心意？看看这些好货", 82, 4116, 717, 4160),
        s("更多>", 1068, 4116, 1202, 4160),
        s("英爵伦软糯厚实棋盘格毛衣男", 568, 4233, 1180, 4271),
        s("Enjeelot", 111, 4239, 225, 4283),
        s("式秋冬圆领套头针织衫男士..：", 565, 4295, 1168, 4333),
        s("主款式：圆领毛衣", 568, 4368, 848, 4407),
        s("￥96超V价￥5991.6折", 565, 4530, 974, 4574),
        s("天天低价", 594, 4606, 768, 4645)
    ).map { NodeSnapshot(text = it.text, left = it.l, top = it.t, right = it.r, bottom = it.b) }

    @Test
    fun wechatDetailWithTopRightAllBillsRecognized() {
        val spans = wechatSpans()
        val root = NodeSnapshot(
            text = "root", left = 0, top = 0, right = 1440, bottom = 3200,
            children = spans.map { NodeSnapshot(text = it.text, left = it.l, top = it.t, right = it.r, bottom = it.b) },
        )
        val pageType = PaymentPageClassifier.classify("微信", root)
        assertEquals("node classify should be detail not list: $pageType", PaymentPageType.BILL_DETAIL, pageType)
        val nodeRes = PaymentRecognitionEngine.analyze("微信", root, nowMs)
        assertTrue("node analyze should parse: $nodeRes", nodeRes is PageRecognition.Parsed)
        val p = (nodeRes as PageRecognition.Parsed).payment
        assertEquals(1300L, p.amountCents)
        assertEquals("450000000020261230000000000001", p.orderNo)

        val ocr = OcrBillParser.parseWeChat(spans, nowMs, 3200)
        assertNotNull("wechat OCR parse must not be null", ocr)
        assertEquals(1300L, ocr!!.amountCents)
        assertEquals("450000000020261230000000000001", ocr.orderNo)
        assertEquals(TimeFormats.parsePageTime("2026-12-30 22:38:01", nowMs), ocr.timeMillis)

        // 真正的账单列表页仍须识别为列表并静默跳过
        val listSpans = listOf(
            s("全部账单", 520, 230, 920, 285),
            s("支付成功", 180, 600, 360, 650),
            s("测试商户A", 180, 680, 420, 730),
            s("¥7.00", 1050, 680, 1300, 730),
            s("支付成功", 180, 900, 360, 950),
            s("测试商户B", 180, 980, 420, 1030),
            s("¥12.50", 1050, 980, 1300, 1030),
        )
        assertNull("real bill list OCR must stay rejected", OcrBillParser.parseWeChat(listSpans, nowMs, 3200))
    }

    @Test
    fun tbTmallMarketRemarkIsProductNotShopName() {
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, tbNodes(), nowMs, 2844)
        assertTrue("expected Parsed but got $out", out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(53789L, c.amountCents)
        assertTrue("remark should contain product title, was: ${c.remark}", c.remark.contains("小米米家除湿机"))
        for (bad in listOf("天猫超市", "直播中", "商品下架", "为你推荐")) {
            assertFalse("remark should not contain $bad, was ${c.remark}", c.remark.contains(bad))
        }
    }

    @Test
    fun vipLongOrderBottomViewportAndPartialBufferHandled() {
        val all = vipNodes()
        val full = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, all, nowMs, 4704)
        assertTrue("full long image should parse: $full", full is OrderParseOutcome.Parsed)
        assertEquals(9065L, (full as OrderParseOutcome.Parsed).candidate.amountCents)

        // 模拟手机 3200px 视口滑到底部（页偏移 1504），底部包含未退的 Muszoom 与实付行
        val offset = 1504
        val bottomFrame = all.filter { it.top in offset until 4704 }.map {
            it.copy(top = it.top - offset, bottom = it.bottom - offset)
        }
        val acc = ShoppingObservationAccumulator(ttlMs = 60_000L)
        val decision = acc.onFrame(ShoppingPlatform.VIP, bottomFrame, 1280, 3200, nowMs)
        println("DIAG bottom-only decision: " + decision)
        if (decision is ObservationDecision.Ready && decision.outcome is OrderParseOutcome.Parsed) {
            assertEquals(9065L, decision.outcome.candidate.amountCents)
        } else {
            fail("bottom viewport with unrefunded item should be Ready(Parsed), got: $decision")
        }

        // 构造只看中尾部的部分块且全已退：不应误报整单全退 Skip，应继续 Waiting
        val acc2 = ShoppingObservationAccumulator(ttlMs = 60_000L)
        val tailRefundedNodes = all.filter { n ->
            (n.label.contains("针织纹理") || n.label.contains("龙甲肌理") || n.label.contains("退款完成")) ||
                n.top >= 3380
        }.map { it.copy(top = it.top - 1100, bottom = it.bottom - 1100) }
        val d2 = acc2.onFrame(ShoppingPlatform.VIP, tailRefundedNodes, 1280, 3200, nowMs)
        assertTrue("partial refunded-only blocks must not Skip whole order, got $d2", d2 is ObservationDecision.Waiting)
    }

    @Test
    fun vipUnshippedRefundCompletedHeaderSkipsEverywhere() {
        val spans = listOf(
        s("2", 753, 39, 1186, 110, 0.68f),
        s("09:48", 92, 60, 224, 95, 1.00f),
        s("未发货，退款完成", 405, 202, 878, 250, 1.00f),
        s("分享", 1046, 247, 1106, 282, 1.00f),
        s("取消原因：暂时不需要了。", 401, 293, 857, 327, 1.00f),
        s("100%正品", 125, 414, 333, 449, 1.00f),
        s("官方自营·中国人保承保", 342, 415, 850, 449, 0.98f),
        s("回购立减 >", 991, 542, 1200, 579, 0.87f),
        s("自营|marieclaire", 233, 543, 633, 579, 0.94f),
        s("marieclaire", 85, 577, 175, 600, 0.99f),
        s("上新362+丨回头客5万+丨好评4万+", 220, 613, 815, 645, 0.93f),
        s("marie claire【山羊绒&..：", 380, 751, 913, 787, 0.96f),
        s("优惠后￥522.9", 954, 751, 1205, 785, 0.97f),
        s("￥612", 1140, 806, 1210, 837, 0.91f),
        s("碳灰；M", 382, 821, 535, 856, 0.99f),
        s("x1", 1158, 853, 1213, 890, 0.71f),
        s("narieclaire", 161, 931, 269, 954, 0.94f),
        s("安心购", 394, 931, 495, 961, 1.00f),
        s("7天无理由退换", 493, 933, 749, 959, 0.99f),
        s("实付", 69, 1077, 158, 1121, 1.00f),
        s("（共减￥89.1）￥522.9", 831, 1086, 1205, 1118, 0.93f),
        s("微信", 116, 1205, 191, 1247, 1.00f),
        s("￥522.9", 1067, 1212, 1177, 1242, 0.92f),
        s("订单编号全部信息?", 76, 1349, 481, 1382, 0.94f),
        s("26113000000000|复制", 758, 1349, 1205, 1382, 0.97f),
        s("更多服务>", 1010, 1519, 1200, 1555, 0.90f),
        s("客户服务", 73, 1521, 266, 1565, 1.00f),
        s("优惠券会退回吗", 111, 1644, 405, 1677, 0.98f),
        s("退款何时到账", 490, 1644, 746, 1677, 1.00f),
        s("取消的订单可以恢复叫", 831, 1644, 1238, 1677, 0.94f),
        s("K", 920, 2534, 1022, 2557, 0.26f),
        s("删除订单", 495, 2648, 680, 2692, 1.00f),
        s("退款详情", 761, 2648, 946, 2691, 1.00f),
        s("再次购买", 1029, 2650, 1212, 2692, 1.00f),
        s("客服", 41, 2682, 107, 2719, 1.00f),
        )
        val nodes = spans.map { NodeSnapshot(text = it.text, left = it.l, top = it.t, right = it.r, bottom = it.b) }
        val p1 = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, nodes, nowMs, 2844)
        assertTrue("VIP refunded order parseNodes must Skip, got $p1", p1 is OrderParseOutcome.Skip)

        val root = NodeSnapshot(text = "root", left = 0, top = 0, right = 1280, bottom = 2844, children = nodes)
        val p2 = OrderDetailEngine.parse(ShoppingPlatform.VIP, root, nowMs)
        assertTrue("VIP refunded order parse(node tree) must Skip, got $p2", p2 is OrderParseOutcome.Skip)

        val d = ShoppingObservationAccumulator(ttlMs = 60_000L).onFrame(ShoppingPlatform.VIP, nodes, 1280, 2844, nowMs)
        assertTrue("accumulator must return Ready(Skip) on refunded header, got $d",
            d is ObservationDecision.Ready && d.outcome is OrderParseOutcome.Skip)

        // 负向对照：正常未发货但未退款的订单不得被新规则误杀
        val normalPending = listOf(
            s("待发货", 420, 210, 800, 260, 1.0f),
            s("某旗舰店", 200, 500, 600, 545),
            s("测试商品A", 380, 750, 900, 795),
            s("实付", 70, 1080, 150, 1120),
            s("￥99.00", 1050, 1080, 1210, 1120),
        )
        val normalNodes = normalPending.map { NodeSnapshot(text = it.text, left = it.l, top = it.t, right = it.r, bottom = it.b) }
        val normalOut = OrderDetailEngine.parseNodes(ShoppingPlatform.VIP, normalNodes, nowMs, 2844)
        assertFalse("normal unshipped paid order must not be skipped by refund rule, got $normalOut",
            normalOut is OrderParseOutcome.Skip && normalOut.reason.contains("退款/取消"))
    }
}
