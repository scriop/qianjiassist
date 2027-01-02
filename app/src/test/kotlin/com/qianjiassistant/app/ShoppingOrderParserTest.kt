package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import com.qianjiassistant.app.core.shopping.isShoppingEnabled
import com.qianjiassistant.app.core.shopping.platformForPackage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShoppingOrderParserTest {
    private data class Sample(
        val platform: ShoppingPlatform,
        val width: Int,
        val height: Int,
        val nodes: List<NodeSnapshot>,
        val raw: String,
    )

    private fun loadSample(name: String): Sample {
        val resource = javaClass.classLoader?.getResourceAsStream("shopping/$name")?.bufferedReader()?.use { it.readText() }
        val raw = resource ?: File("src/test/resources/shopping/$name").readText(Charsets.UTF_8)
        val obj = JSONObject(raw)
        val platform = when (obj.getString("platform")) {
            "jd" -> ShoppingPlatform.JD
            "pdd" -> ShoppingPlatform.PDD
            else -> error("unknown platform")
        }
        val arr = obj.getJSONArray("nodes")
        val nodes = (0 until arr.length()).map { i ->
            val n = arr.getJSONObject(i)
            NodeSnapshot(
                text = n.getString("text"),
                left = n.getInt("left"),
                top = n.getInt("top"),
                right = n.getInt("right"),
                bottom = n.getInt("bottom"),
            )
        }
        return Sample(platform, obj.getInt("width"), obj.getInt("height"), nodes, raw)
    }

    @Test
    fun sampleJsonsContainNoPhoneNumbers() {
        val names = listOf(
            "jd_pos_multi_nodes.json", "jd_pos_single_nodes.json",
            "pdd_pos_mat_nodes.json", "pdd_pos_cars_nodes.json",
            "jd_neg_unpaid_nodes.json", "pdd_neg_cancelled_nodes.json",
            "pdd_neg_unpaid_nodes.json", "pdd_neg_product_nodes.json",
            "jd_neg_product_nodes.json",
        )
        val phoneRegex = Regex("""1[3-9]\d{9}""")
        for (name in names) {
            assertFalse("$name 不应包含手机号", phoneRegex.containsMatchIn(loadSample(name).raw))
        }
    }

    @Test
    fun positiveSamplesParseWithExpectedAmountMerchantAndRemark() {
        val cases = listOf(
            Triple("jd_pos_multi_nodes.json", ShoppingPlatform.JD, 4322L to "京东" to "高露洁"),
            Triple("jd_pos_single_nodes.json", ShoppingPlatform.JD, 2180L to "京东" to "黄记煌"),
            Triple("pdd_pos_mat_nodes.json", ShoppingPlatform.PDD, 3870L to "拼多多" to "朗格"),
            Triple("pdd_pos_cars_nodes.json", ShoppingPlatform.PDD, 1647L to "拼多多" to "赛车总动员"),
        )
        for ((file, platform, expected) in cases) {
            val (expectedCents, merchant) = expected.first
            val keyword = expected.second
            val s = loadSample(file)
            val outcome = OrderDetailEngine.parseNodes(platform, s.nodes, nowMs = 1_767_000_000_000L, screenHeightHint = s.height)
            assertTrue("$file 应解析成功，实际为 $outcome", outcome is OrderParseOutcome.Parsed)
            val c = (outcome as OrderParseOutcome.Parsed).candidate
            assertEquals("$file 金额", expectedCents, c.amountCents)
            assertEquals("$file merchant", merchant, c.merchant)
            assertEquals(merchant, c.source)
            assertTrue("$file 订单号非空", !c.orderNo.isNullOrBlank())
            assertFalse(c.orderNo!!.contains("复制"))
            assertTrue("$file 备注含关键词 $keyword，实际 ${c.remark}", c.remark.contains(keyword))
            assertTrue("$file 备注长度 <= 45，实际 ${c.remark.length}", c.remark.length <= 45)
            assertTrue(c.statusLabel.isNotBlank())
        }
    }

    @Test
    fun positiveRefundButtonsAreNotTreatedAsRefundedOrders() {
        for (file in listOf("jd_pos_multi_nodes.json", "jd_pos_single_nodes.json")) {
            val s = loadSample(file)
            assertTrue(s.nodes.any { it.label == "退款/售后" })
            assertTrue(OrderDetailEngine.parseNodes(s.platform, s.nodes, screenHeightHint = s.height) is OrderParseOutcome.Parsed)
        }
        val pdd = loadSample("pdd_pos_cars_nodes.json")
        assertTrue(pdd.nodes.any { it.label == "申请退款" })
        assertTrue(OrderDetailEngine.parseNodes(pdd.platform, pdd.nodes, screenHeightHint = pdd.height) is OrderParseOutcome.Parsed)
    }

    @Test
    fun negativeSamplesNeverParse() {
        val negatives = listOf(
            "jd_neg_unpaid_nodes.json", "pdd_neg_cancelled_nodes.json",
            "pdd_neg_unpaid_nodes.json", "pdd_neg_product_nodes.json", "jd_neg_product_nodes.json",
        )
        for (file in negatives) {
            val s = loadSample(file)
            val outcome = OrderDetailEngine.parseNodes(s.platform, s.nodes, screenHeightHint = s.height)
            assertTrue("$file 期望非 Parsed，实际 $outcome", outcome is OrderParseOutcome.Skip || outcome is OrderParseOutcome.Reject)
        }
    }

    @Test
    fun inlineAndOcrLineNodesExtractPaidAmount() {
        fun node(text: String, left: Int, top: Int, right: Int, bottom: Int = top + 50) =
            NodeSnapshot(text = text, left = left, top = top, right = right, bottom = bottom)

        val ocrInline = listOf(
            node("交易成功", 450, 200, 750),
            node("朗格航天硅桌垫学生办公护眼", 360, 400, 1000),
            node("联系商家", 700, 560, 900, 615),
            node("申请退款", 980, 560, 1180, 615),
            node("订单号：202601-12345678901234", 40, 1200, 900),
            node("实付: ¥38.7 (免运费)", 700, 1400, 1230),
        )
        val r1 = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, ocrInline)
        assertTrue(r1 is OrderParseOutcome.Parsed)
        assertEquals(3870L, (r1 as OrderParseOutcome.Parsed).candidate.amountCents)

        val splitRight = listOf(
            node("完成", 600, 200, 760),
            node("黄记煌三汁焖锅", 400, 500, 900),
            node("实付款", 60, 2000, 200),
            node("共减¥4.58", 650, 2002, 870),
            node("合计¥43.22", 910, 2000, 1220),
            node("订单编号", 60, 2100, 250),
            node("1234567890123456", 660, 2100, 1050),
        )
        val r2 = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, splitRight)
        assertTrue(r2 is OrderParseOutcome.Parsed)
        assertEquals(4322L, (r2 as OrderParseOutcome.Parsed).candidate.amountCents)

        val wholeLineOcr = listOf(
            node("交易成功", 500, 200, 780),
            node("赛车总动员玩具模型", 380, 900, 980, 950),
            node("联系商家", 740, 1080, 955, 1135),
            node("申请退款", 1010, 1080, 1225, 1135),
            node("实付：先用后付 ¥16.47", 600, 1300, 1240),
        )
        val r3 = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, wholeLineOcr)
        assertTrue(r3 is OrderParseOutcome.Parsed)
        assertEquals(1647L, (r3 as OrderParseOutcome.Parsed).candidate.amountCents)

        val hejiOnly = listOf(
            node("已完成", 500, 200, 780),
            node("黄记煌焖锅套餐", 400, 1200, 950),
            node("合计¥43.22", 900, 1500, 1220),
        )
        val r4 = OrderDetailEngine.parseNodes(ShoppingPlatform.JD, hejiOnly)
        assertTrue(r4 is OrderParseOutcome.Parsed)
        assertEquals(4322L, (r4 as OrderParseOutcome.Parsed).candidate.amountCents)
    }

    @Test
    fun treeParseFiltersInvisibleAndExtractsTimeAndPayMethod() {
        val now = 1_767_000_000_000L
        val childLabel = NodeSnapshot(text = "付款时间", left = 50, top = 2000, right = 220, bottom = 2050)
        val childValue = NodeSnapshot(text = "2027-01-01 12:30:00", left = 260, top = 2000, right = 750, bottom = 2050)
        val root = NodeSnapshot(
            text = "",
            left = 0, top = 0, right = 1440, bottom = 3200,
            children = listOf(
                NodeSnapshot(text = "交易成功", left = 500, top = 200, right = 800, bottom = 260),
                NodeSnapshot(text = "赛车总动员玩具模型", left = 380, top = 900, right = 980, bottom = 950),
                NodeSnapshot(text = "联系商家", left = 740, top = 1135, right = 955, bottom = 1190),
                NodeSnapshot(text = "申请退款", left = 1010, top = 1135, right = 1225, bottom = 1190),
                NodeSnapshot(text = "实付款", left = 50, top = 1500, right = 200, bottom = 1550),
                NodeSnapshot(text = "¥38.7", left = 860, top = 1500, right = 1010, bottom = 1550),
                NodeSnapshot(text = "订单编号", left = 50, top = 1600, right = 220, bottom = 1650),
                NodeSnapshot(text = "订单号：202601-99887766554433", left = 260, top = 1600, right = 900, bottom = 1650),
                NodeSnapshot(text = "支付方式", left = 50, top = 1800, right = 220, bottom = 1850),
                NodeSnapshot(text = "微信支付", left = 300, top = 1800, right = 520, bottom = 1850),
                childLabel, childValue,
                NodeSnapshot(text = "实付款 ¥999", left = 50, top = 1700, right = 500, bottom = 1750, isVisibleToUser = false),
            ),
        )
        val outcome = OrderDetailEngine.parse(ShoppingPlatform.PDD, root, nowMs = now)
        assertTrue(outcome is OrderParseOutcome.Parsed)
        val c = (outcome as OrderParseOutcome.Parsed).candidate
        assertEquals(3870L, c.amountCents)
        assertEquals("202601-99887766554433", c.orderNo)
        assertEquals("微信支付", c.payMethod)
        assertFalse(c.timeEstimated)
        assertEquals("2027-01-01 12:30:00", com.qianjiassistant.app.core.TimeFormats.format(c.timeMillis))
    }

    @Test
    fun platformAndSwitchHelpers() {
        assertEquals(ShoppingPlatform.PDD, platformForPackage("com.xunmeng.pinduoduo"))
        assertEquals(ShoppingPlatform.JD, platformForPackage("com.jingdong.app.mall"))
        assertNull(platformForPackage("com.tencent.mm"))
        assertNull(platformForPackage(null))
        assertFalse(isShoppingEnabled(ShoppingPlatform.PDD, AppSettings(serviceEnabled = true, enablePddOrderDetail = false)))
        assertFalse(isShoppingEnabled(ShoppingPlatform.JD, AppSettings(serviceEnabled = false, enableJdOrderDetail = true)))
        assertTrue(isShoppingEnabled(ShoppingPlatform.JD, AppSettings(serviceEnabled = true, enableJdOrderDetail = true)))
        assertTrue(isShoppingEnabled(ShoppingPlatform.PDD, AppSettings(serviceEnabled = true, enablePddOrderDetail = true)))
    }
}
