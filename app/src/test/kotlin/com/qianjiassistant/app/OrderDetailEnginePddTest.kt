package com.qianjiassistant.app

import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.sourceAppPackageName
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderDetailEnginePddTest {
    private fun node(text: String, l: Int, t: Int, r: Int, b: Int) =
        NodeSnapshot(text = text, left = l, top = t, right = r, bottom = b)

    private fun basePddNodes(): MutableList<NodeSnapshot> = mutableListOf(
        node("交易成功", 530, 200, 750, 265),
        node("测试收货人 177****0000", 250, 350, 700, 405),
        node("详细地址：虚构测试小区", 780, 350, 1190, 405),
        node("测试路2幢1单元301室", 250, 430, 710, 485),
        node("恰恰萌仓玩具", 135, 580, 430, 632),
        node("拼单送好礼，你有一张5元无门槛券待领取", 115, 715, 950, 762),
        node("去领取", 1065, 715, 1200, 762),
        node("赛车总动员95闪电麦昆小汽车王", 350, 800, 1035, 855),
        node("¥16.47", 1110, 805, 1235, 855),
        node("酷姐麦大叔货柜车模型儿童玩具…", 350, 878, 1065, 932),
        node("×1", 1190, 880, 1235, 932),
        node("蓝色麦大叔+车王", 350, 955, 690, 1008),
        node("分享商品", 390, 1135, 590, 1190),
        node("联系商家", 740, 1135, 955, 1190),
        node("申请退款", 1010, 1135, 1225, 1190),
        node("先用后付", 600, 1285, 740, 1340),
        node("实付:", 755, 1285, 1010, 1340),
        node("¥16.47", 1015, 1285, 1200, 1340),
        node("订单号：261201-1111222233333444", 42, 1390, 770, 1445),
    )

    private fun assertCleanPddRemark(c: com.qianjiassistant.app.core.shopping.OrderCandidate) {
        assertTrue("remark=${c.remark}", c.remark.contains("赛车总动员"))
        assertTrue("remark=${c.remark}", c.remark.contains("玩具"))
        assertFalse("remark=${c.remark}", c.remark.contains("详细地址"))
        assertFalse("remark=${c.remark}", c.remark.contains("虚构测试小区"))
        assertFalse("remark=${c.remark}", c.remark.contains("分享商品"))
        assertFalse("remark=${c.remark}", c.remark.contains("测试路"))
        assertFalse("remark=${c.remark}", c.remark.contains("无门槛券"))
        assertTrue(c.remark.length <= 45)
        assertFalse(c.remark.contains("261201"))
    }

    @Test
    fun referenceLayoutExtractsToyTitleAndPaidAmount() {
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, basePddNodes(), screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1647L, c.amountCents)
        assertEquals("261201-1111222233333444", c.orderNo)
        assertCleanPddRemark(c)
    }

    @Test
    fun thumbnailPrintedLabelsAreExcludedFromRemark() {
        val nodes = basePddNodes() + listOf(
            node("车尾可打开", 208, 816, 369, 844),
            node("车塑料", 108, 841, 165, 860),
            node("羊头", 57, 885, 83, 902),
            node("货柜车长约21厘米", 48, 1030, 194, 1072),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1647L, c.amountCents)
        assertCleanPddRemark(c)
        assertFalse("缩略图字不应进备注：${c.remark}", c.remark.contains("车塑料") || c.remark.contains("车尾") || c.remark.contains("厘米"))
        assertTrue("应保留规格：${c.remark}", c.remark.contains("蓝色麦大叔"))
    }

    @Test
    fun titleWithInlinePriceAndLeftThumbnailDoesNotGetKilledOrGrabAddress() {
        val nodes = basePddNodes().map { n ->
            if (n.label == "赛车总动员95闪电麦昆小汽车王") {
                node("赛车总动员95闪电麦昆小汽车王 ¥16.47", 40, 800, 1080, 855)
            } else {
                n
            }
        }
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1647L, c.amountCents)
        assertCleanPddRemark(c)
        assertFalse(c.remark.contains("¥"))
    }

    @Test
    fun threeLineLongTitleMergesTwoTitleLinesAndKeepsShortSpec() {
        val nodes = mutableListOf(
            node("交易成功", 530, 200, 750, 265),
            node("详细地址：虚构测试小区", 780, 350, 1190, 405),
            node("某某儿童玩具车模型套装礼盒装加长标题文字", 350, 800, 1120, 855),
            node("第二行补充说明文字加长到十六个字以上测试", 350, 878, 1120, 932),
            node("红色款", 350, 955, 520, 1008),
            node("分享商品", 390, 1135, 590, 1190),
            node("联系商家", 740, 1135, 955, 1190),
            node("申请退款", 1010, 1135, 1225, 1190),
            node("实付: ¥16.47", 755, 1285, 1010, 1340),
            node("订单号：261201-1111222233333444", 42, 1390, 770, 1445),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1647L, c.amountCents)
        assertTrue("remark=${c.remark}", c.remark.contains("某某儿童玩具车模型套装礼盒"))
        assertTrue("remark=${c.remark}", c.remark.contains("红色款"))
        assertFalse(c.remark.contains("详细地址"))
        assertFalse(c.remark.contains("分享商品"))
    }

    @Test
    fun negativePagesAreNeverParsed() {
        val showcase = listOf(
            node("无印良品四件套 ¥239", 50, 800, 900, 870),
            node("立即购买", 950, 1500, 1150, 1570),
            node("加入购物车", 500, 1500, 720, 1570),
        )
        val s1 = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, showcase, screenHeightHint = 2844)
        assertTrue(s1 !is OrderParseOutcome.Parsed)

        val unpaid = listOf(
            node("待付款", 50, 200, 220, 265),
            node("应付: ¥26.8", 50, 1300, 320, 1360),
            node("去支付", 900, 1285, 1150, 1355),
        )
        val s2 = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, unpaid, screenHeightHint = 2844)
        assertTrue(s2 !is OrderParseOutcome.Parsed)
    }

    @Test
    fun contentDescriptionProductNameAndUnitPriceFragmentsStripped() {
        val nodes = basePddNodes().map { n ->
            if (n.label == "赛车总动员95闪电麦昆小汽车王") {
                node("商品名称：洁丽雅全棉毛巾洗脸巾纯棉吸水,单价: 19.9 元", 350, 800, 1060, 855)
            } else if (n.label == "酷姐麦大叔货柜车模型儿童玩具…") {
                n.copy(text = "")
            } else if (n.label == "实付:") {
                node("实付: ¥19.9", 755, 1285, 1050, 1340)
            } else {
                n
            }
        }.filter { it.label.isNotBlank() }
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        val c = (out as OrderParseOutcome.Parsed).candidate
        assertEquals(1990L, c.amountCents)
        assertTrue("备注应含毛巾商品名：${c.remark}", c.remark.contains("洁丽雅"))
        assertFalse("备注不应含商品名称字样：${c.remark}", c.remark.contains("商品名称"))
        assertFalse("备注不应含单价字样：${c.remark}", c.remark.contains("单价"))
    }

    @Test
    fun emptyPddProductTitleReturnsRejectWithoutFallbackMerchant() {
        val nodes = listOf(
            node("交易成功", 530, 200, 750, 265),
            node("详细地址：虚构测试小区", 780, 350, 1190, 405),
            node("分享商品", 390, 1135, 590, 1190),
            node("实付: ¥16.47", 755, 1285, 1010, 1340),
            node("订单号：261201-1111222233333444", 42, 1390, 770, 1445),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out is OrderParseOutcome.Reject)
        assertEquals("PDD商品标题提取为空", (out as OrderParseOutcome.Reject).reason)
    }

    @Test
    fun sourceAppPackageMappingCoversAllFourPlatforms() {
        assertEquals("com.xunmeng.pinduoduo", sourceAppPackageName("拼多多"))
        assertEquals("com.jingdong.app.mall", sourceAppPackageName("京东"))
        assertEquals("com.tencent.mm", sourceAppPackageName("微信"))
        assertEquals("com.eg.android.AlipayGphone", sourceAppPackageName("支付宝"))
        assertNull(sourceAppPackageName("其他"))
        assertNull(sourceAppPackageName(null))
    }
}
