package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import com.qianjiassistant.app.core.shopping.isShoppingEnabled
import com.qianjiassistant.app.core.shopping.platformForPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShoppingPromptComplianceTest {
    private fun node(text: String, l: Int, t: Int, r: Int, b: Int) = NodeSnapshot(text = text, left = l, top = t, right = r, bottom = b)

    @Test
    fun resourcesContainNoPhoneRegexEitherWay() {
        val dir = File("src/test/resources/shopping")
        val files = dir.listFiles { f -> f.extension == "json" } ?: emptyArray()
        assertTrue(files.size >= 9)
        for (f in files) {
            val raw = f.readText(Charsets.UTF_8)
            assertFalse("broad phone regex hit in ${f.name}", Regex("""1\d{10}""").containsMatchIn(raw))
            assertFalse("carrier phone regex hit in ${f.name}", Regex("""1[3-9]\d{9}""").containsMatchIn(raw))
        }
    }

    @Test
    fun strictPackageMatchingAndDefaultSwitchesOff() {
        assertNull(platformForPackage("com.tencent.mm"))
        assertNull(platformForPackage("com.eg.android.AlipayGphone"))
        assertNull(platformForPackage("com.jd.jrapp"))
        assertNull(platformForPackage("com.jingdong.app.mall.fast"))
        assertEquals(ShoppingPlatform.JD, platformForPackage("com.jingdong.app.mall"))
        assertEquals(ShoppingPlatform.PDD, platformForPackage("com.xunmeng.pinduoduo"))
        val defaults = AppSettings()
        assertFalse(defaults.enablePddOrderDetail)
        assertFalse(defaults.enableJdOrderDetail)
        assertFalse(defaults.shoppingAlwaysShowConfirm)
        val masterOnly = AppSettings(serviceEnabled = true)
        assertFalse(isShoppingEnabled(ShoppingPlatform.PDD, masterOnly))
        assertFalse(isShoppingEnabled(ShoppingPlatform.JD, masterOnly))
    }

    @Test
    fun returnPolicyServiceBadgesDoNotKillPositiveOrder() {
        val nodes = listOf(
            node("交易成功", 560, 260, 880, 330),
            node("朗格航天硅桌垫小", 390, 860, 1120, 915),
            node("七天无理由退货 退货运费险", 390, 940, 1000, 990),
            node("联系商家", 740, 1135, 955, 1190), node("申请退款", 1010, 1135, 1225, 1190),
            node("实付: ¥38.7", 580, 1470, 840, 1530),
            node("订单号：202601-99000000000009", 40, 1640, 780, 1680),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
    }

    @Test
    fun missingPaidLabelReturnsRejectNotFallbackPrice() {
        val nodes = listOf(
            node("交易成功", 560, 260, 880, 330),
            node("商品总价 ¥59.9", 390, 860, 1120, 915),
            node("拼单价 ¥49.9", 390, 940, 1000, 990),
            node("订单编号 2027010199000009", 40, 1640, 780, 1680),
        )
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844)
        assertTrue(out is OrderParseOutcome.Reject)
        assertEquals("未找到实付金额标签", (out as OrderParseOutcome.Reject).reason)
    }

    @Test
    fun remarkLengthAndOrderNoExcluded() {
        val raw = File("src/test/resources/shopping/pdd_pos_cars_nodes.json").readText(Charsets.UTF_8)
        val arr = org.json.JSONObject(raw).getJSONArray("nodes")
        val nodes = (0 until arr.length()).map { i ->
            val n = arr.getJSONObject(i)
            node(n.getString("text"), n.getInt("left"), n.getInt("top"), n.getInt("right"), n.getInt("bottom"))
        }
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.PDD, nodes, screenHeightHint = 2844) as OrderParseOutcome.Parsed
        assertTrue(out.candidate.remark.length <= 45)
        assertFalse(out.candidate.remark.contains("202601"))
        assertFalse(out.candidate.remark.contains("测试市"))
    }
}
