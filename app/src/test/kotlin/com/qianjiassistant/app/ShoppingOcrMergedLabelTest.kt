package com.qianjiassistant.app

import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingOcrMergedLabelTest {
    private fun node(text: String, l: Int, t: Int, r: Int, b: Int) = NodeSnapshot(text = text, left = l, top = t, right = r, bottom = b)

    @Test
    fun mergedPrefixInlinePaidSpanParsesExactAmount() {
        val nodes = listOf(
            node("交易成功", 560, 260, 880, 330),
            node("朗格航天硅桌垫小", 390, 860, 1120, 915),
            node("联系商家", 740, 1135, 955, 1190), node("申请退款", 1010, 1135, 1225, 1190),
            node("先用后付 实付: ¥38.7 (免运费)", 560, 1470, 1220, 1530),
            node("订单号：", 40, 1640, 210, 1680),
            node("202601-99000000000001 复制", 230, 1640, 780, 1680),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(3870L, c.amountCents)
        assertEquals("202601-99000000000001", c.orderNo)
    }

    @Test
    fun separateMergedPrefixLabelAndRightAmountParses() {
        val nodes = listOf(
            node("交易成功", 560, 260, 880, 330),
            node("赛车总动员95闪电麦昆", 390, 860, 1120, 915),
            node("联系商家", 740, 1135, 955, 1190), node("申请退款", 1010, 1135, 1225, 1190),
            node("先用后付 实付:", 560, 1470, 780, 1530),
            node("¥16.47", 820, 1470, 1020, 1530),
            node("订单号：202601-99000000000002", 40, 1640, 780, 1680),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        assertEquals(1647L, (out as OrderParseOutcome.Parsed).candidate.amountCents)
    }

    @Test
    fun pureInlinePaidLabelStillWorks() {
        val nodes = listOf(
            node("完成", 640, 230, 780, 300),
            node("苏诺抹布家用吸水", 380, 1300, 900, 1360),
            node("实付: ¥21.8", 60, 1550, 300, 1610),
            node("订单编号 2027010199000002", 60, 1700, 700, 1760),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, nodes, screenHeightHint = 3200)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        assertEquals(2180L, (out as OrderParseOutcome.Parsed).candidate.amountCents)
    }

    @Test
    fun realDeviceOcrSpansLayoutParsesAllFourPositives() {
        val pddMat = listOf(
            node("交易成功", 540, 260, 880, 330), node("已签收", 40, 480, 200, 530),
            node("朗朗格家饰旗舰店品牌认证旗舰店）", 54, 662, 909, 706),
            node("」拼单送好礼，你有一张5元无门槛券待领取", 122, 806, 1067, 850),
            node("百亿孙贴品牌朗格航天硅桌垫小", 398, 912, 1166, 956), node("￥43.9", 1263, 918, 1401, 965),
            node("学生办公护眼环保无味防污耐脏...", 398, 980, 1166, 1024),
            node("航天硅5.0【椰子灰乳】护眼减弱强", 392, 1071, 1173, 1115),
            node("联系商家", 666, 1352, 943, 1409), node("申请退款", 1017, 1355, 1218, 1406),
            node("补贴后共优惠￥5.2", 45, 1696, 453, 1740), node("先用后付实付:￥38.7?（免运费）", 636, 1700, 1398, 1746),
            node("订单号：", 40, 1800, 210, 1845), node("202601-99000000000001", 230, 1800, 780, 1845),
        )
        val outMat = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, pddMat, screenHeightHint = 2844)
        assertTrue(outMat.toString(), outMat is OrderParseOutcome.Parsed)
        val cMat = (outMat as OrderParseOutcome.Parsed).candidate
        assertEquals(3870L, cMat.amountCents)
        assertTrue(cMat.remark, cMat.remark.contains("朗格"))
        assertTrue(cMat.remark.length <= 45)

        val pddCars = listOf(
            node("交易成功", 540, 260, 880, 330), node("已签收", 40, 480, 200, 530),
            node("恰恰萌仓玩具", 147, 662, 485, 706),
            node("赛车总动员95闪电麦昆小汽车王", 395, 912, 1170, 956), node("￥16.47", 1250, 918, 1398, 965),
            node("酷姐麦大叔货柜车模型儿童玩具...", 395, 980, 1166, 1024),
            node("蓝色麦大叔+车王", 395, 1071, 800, 1115),
            node("分享商品", 390, 1135, 590, 1190), node("联系商家", 740, 1135, 955, 1190),
            node("先用后付实付：￥16.47?（免运费）", 626, 1450, 1395, 1496),
            node("订单号：202601-99000000000002", 40, 1600, 780, 1650),
        )
        val outCars = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, pddCars, screenHeightHint = 2844)
        assertTrue(outCars.toString(), outCars is OrderParseOutcome.Parsed)
        assertEquals(1647L, (outCars as OrderParseOutcome.Parsed).candidate.amountCents)
        assertTrue(outCars.candidate.remark.contains("赛车"))

        val jdSingle = listOf(
            node("完成", 640, 230, 800, 290), node("您的订单已签收，可对快递员的服务进行评价或", 186, 512, 1343, 559),
            node("自营黄记煌三汁焖锅京东自营旗舰店", 67, 1409, 986, 1453), node("进店〉", 1205, 1459, 1382, 1509),
            node("退货率低于99%同行月销超7千件", 70, 1518, 761, 1562),
            node("[京东超市黄记煌三汁..·", 424, 1650, 993, 1693), node("到手￥21.8", 1076, 1640, 1385, 1690),
            node("数量×1，焖锅酱原味*1袋", 414, 1740, 967, 1784),
            node("共减￥6合计￥21.8〉", 855, 2175, 1385, 2231), node("实付款", 57, 2178, 237, 2228),
            node("订单编号", 57, 2330, 230, 2380), node("2027020299000002", 740, 2330, 1180, 2380),
        )
        val outJdS = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, jdSingle, screenHeightHint = 3200)
        assertTrue(outJdS.toString(), outJdS is OrderParseOutcome.Parsed)
        val cJdS = (outJdS as OrderParseOutcome.Parsed).candidate
        assertEquals(2180L, cJdS.amountCents)
        assertTrue(cJdS.remark, cJdS.remark.contains("黄记煌"))

        val jdMulti = listOf(
            node("完成", 640, 230, 800, 290),
            node("京东超市高露洁（Col..：", 421, 559, 977, 606), node("①到手¥12.13", 1054, 553, 1385, 600),
            node("数量×1，【绵密泡泡体√", 414, 653, 945, 693),
            node("「京东超市清扬（CLEAR..", 421, 1096, 1009, 1143),
            node("数量×1,冰凉酷爽型20（", 414, 1187, 967, 1231),
            node("实付款", 54, 1756, 234, 1809), node("共减￥4.58合计¥43.22〉", 726, 1759, 1382, 1806),
            node("订单编号", 57, 1890, 230, 1940), node("2027020299000001", 700, 1890, 1140, 1940),
        )
        val outJdM = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, jdMulti, screenHeightHint = 3200)
        assertTrue(outJdM.toString(), outJdM is OrderParseOutcome.Parsed)
        val cJdM = (outJdM as OrderParseOutcome.Parsed).candidate
        assertEquals(4322L, cJdM.amountCents)
        assertTrue(cJdM.remark, cJdM.remark.contains("高露洁"))
        assertFalse(cJdM.remark.startsWith("京东超市"))
    }
}
