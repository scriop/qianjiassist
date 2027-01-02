package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import com.qianjiassistant.app.core.shopping.isShoppingEnabled
import com.qianjiassistant.app.core.shopping.platformForPackage
import com.qianjiassistant.app.core.sourceAppPackageName
import com.qianjiassistant.app.data.SettingsJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OrderDetailEngineTbVipTest {
    private class Sample(
        val platform: ShoppingPlatform,
        val height: Int,
        val nodes: List<NodeSnapshot>,
        val orderNo: String?,
        val raw: String,
    )

    private fun load(name: String): Sample {
        val stream = javaClass.classLoader?.getResourceAsStream("shopping/${name}_nodes.json")
        val raw = stream?.bufferedReader()?.use { it.readText() }
            ?: File("src/test/resources/shopping/${name}_nodes.json").readText(Charsets.UTF_8)
        val obj = JSONObject(raw)
        val plat = when (obj.getString("platform")) {
            "tb" -> ShoppingPlatform.TB
            "vip" -> ShoppingPlatform.VIP
            else -> error("unexpected platform")
        }
        val arr = obj.getJSONArray("nodes")
        val nodes = (0 until arr.length()).map { i ->
            val n = arr.getJSONObject(i)
            NodeSnapshot(
                text = n.getString("text"),
                left = n.getInt("left"), top = n.getInt("top"),
                right = n.getInt("right"), bottom = n.getInt("bottom"),
            )
        }
        return Sample(plat, obj.getInt("height"), nodes, obj.optString("orderNoMasked", null).takeIf { it.isNotBlank() }, raw)
    }

    private fun parse(s: Sample) = OrderDetailEngine.parseNodes(s.platform, s.nodes, screenHeightHint = s.height)

    @Test
    fun allNewTestResourcesHaveNoPhoneNumbers() {
        val names = listOf(
            "vip_neg_unpaid", "vip_neg_showcase", "vip_neg_cancelled", "vip_pos_coat", "vip_pos_bedding",
            "tb_neg_showcase", "tb_neg_unpaid", "tb_neg_closed", "tb_pos_anta", "tb_pos_mask", "tb_neg_flash",
        )
        for (n in names) {
            val raw = load(n).raw
            assertFalse("$n 含手机号正则", Regex("""1[3-9]\d{9}""").containsMatchIn(raw))
            assertFalse("$n 含宽泛手机号", Regex("""1\d{10}""").containsMatchIn(raw))
        }
    }

    @Test
    fun vipPositivesParseExactPaidAndCleanRemark() {
        val coat = load("vip_pos_coat")
        val outCoat = parse(coat)
        assertTrue("coat=$outCoat", outCoat is OrderParseOutcome.Parsed)
        val cCoat = (outCoat as OrderParseOutcome.Parsed).candidate
        assertEquals(54700L, cCoat.amountCents)
        assertTrue("coat remark=${cCoat.remark}", cCoat.remark.contains("鸭鸭") || cCoat.remark.contains("海澜"))
        assertEquals(cCoat.orderNo, coat.orderNo)
        assertTrue(cCoat.remark.length <= 45)
        assertFalse(cCoat.remark.contains("共减"))
        assertFalse(cCoat.remark.contains("安心购"))

        val bed = load("vip_pos_bedding")
        val outBed = parse(bed)
        assertTrue("bed=$outBed", outBed is OrderParseOutcome.Parsed)
        val cBed = (outBed as OrderParseOutcome.Parsed).candidate
        assertEquals(29300L, cBed.amountCents)
        assertTrue("bed remark=${cBed.remark}", cBed.remark.contains("Teenie") || cBed.remark.contains("小熊"))
        assertEquals(cBed.orderNo, bed.orderNo)
        assertTrue(cBed.remark.length <= 45)
        assertFalse(cBed.remark.contains("共减"))
        assertEquals("唯品会", cBed.source)
        assertEquals("唯品会", cBed.merchant)
    }

    @Test
    fun tbPositivesParseExactPaidNotDiscountAndCleanRemark() {
        val anta = load("tb_pos_anta")
        val outAnta = parse(anta)
        assertTrue("anta=$outAnta", outAnta is OrderParseOutcome.Parsed)
        val cAnta = (outAnta as OrderParseOutcome.Parsed).candidate
        assertEquals(7203L, cAnta.amountCents)
        assertTrue("anta remark=${cAnta.remark}", cAnta.remark.contains("山壳裤") || cAnta.remark.contains("安踏"))
        assertFalse("部分退款备注不应含跑鞋：${cAnta.remark}", cAnta.remark.contains("乘风") || cAnta.remark.contains("跑鞋"))
        assertFalse(cAnta.remark.contains("退款成功"))
        assertFalse(cAnta.remark.contains("共减"))
        assertFalse(cAnta.remark.contains("光明"))
        assertTrue(cAnta.remark.length <= 45)
        assertEquals(cAnta.orderNo, anta.orderNo)
        assertNotNull(cAnta.orderNo)
        assertEquals("淘宝", cAnta.source)

        val mask = load("tb_pos_mask")
        val outMask = parse(mask)
        assertTrue("mask=$outMask", outMask is OrderParseOutcome.Parsed)
        val cMask = (outMask as OrderParseOutcome.Parsed).candidate
        assertEquals(1895L, cMask.amountCents)
        assertTrue("mask remark=${cMask.remark}", cMask.remark.contains("振德") || cMask.remark.contains("口罩"))
        assertTrue(cMask.remark.length <= 45)
        assertEquals(cMask.orderNo, mask.orderNo)
    }

    @Test
    fun allNegativesReturnSkipOrReject() {
        val negs = listOf(
            "vip_neg_unpaid", "vip_neg_showcase", "vip_neg_cancelled",
            "tb_neg_showcase", "tb_neg_unpaid", "tb_neg_closed", "tb_neg_flash",
        )
        for (name in negs) {
            val out = parse(load(name))
            assertTrue("$name expected Skip/Reject got $out", out is OrderParseOutcome.Skip || out is OrderParseOutcome.Reject)
        }
        val flash = parse(load("tb_neg_flash"))
        assertEquals("闪购页本期不支持，静默跳过", (flash as OrderParseOutcome.Skip).reason)
    }

    private fun node(t: String, l: Int, top: Int, r: Int, b: Int = top + 45) =
        NodeSnapshot(text = t, left = l, top = top, right = r, bottom = b)

    @Test
    fun paidDiscountGongshengMergedAndSeparateNodes() {
        val inlineMerged = listOf(
            node("交易成功", 550, 240, 880),
            node("休闲纯棉短袖T恤男款", 380, 900, 1050),
            node("联系客服", 740, 1135, 955),
            node("申请售后", 1010, 1135, 1225),
            node("实付款 共省¥12.00 ¥39.90", 60, 1300, 900),
            node("订单编号 202702029906200", 60, 1450, 760),
        )
        val out1 = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, inlineMerged, screenHeightHint = 3200)
        assertTrue(out1.toString(), out1 is OrderParseOutcome.Parsed)
        assertEquals(3990L, (out1 as OrderParseOutcome.Parsed).candidate.amountCents)

        val splitNodes = listOf(
            node("交易成功", 550, 240, 880),
            node("休闲纯棉短袖T恤男款", 380, 900, 1050),
            node("联系客服", 740, 1135, 955),
            node("申请售后", 1010, 1135, 1225),
            node("实付款", 60, 1300, 220),
            node("共省¥12.00", 560, 1300, 780),
            node("¥39.90", 820, 1300, 1020),
            node("订单编号", 60, 1450, 240),
            node("202702029906200", 300, 1450, 720),
        )
        val out2 = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, splitNodes, screenHeightHint = 3200)
        assertTrue(out2.toString(), out2 is OrderParseOutcome.Parsed)
        assertEquals(3990L, (out2 as OrderParseOutcome.Parsed).candidate.amountCents)
    }

    @Test
    fun flashStrongFeaturesAndNormalFlashKeywordTitleNotBlocked() {
        val statusFlash = listOf(
            node("骑手正在配送", 60, 250, 480),
            node("配送费", 80, 900, 220),
            node("实付", 80, 1200, 200),
            node("¥20.6", 900, 1200, 1100),
        )
        assertTrue(OrderDetailEngine.isTaobaoFlashOrderPage(statusFlash))
        assertTrue(OrderDetailEngine.parseNodes(ShoppingPlatform.TB, statusFlash) is OrderParseOutcome.Skip)

        val feeCombo = listOf(
            node("骑手电话", 80, 700, 260),
            node("配送费", 80, 800, 220),
        )
        assertTrue(OrderDetailEngine.isTaobaoFlashOrderPage(feeCombo))

        val twoFlashButtons = listOf(
            node("催单", 500, 700, 600),
            node("联系骑手", 700, 700, 900),
        )
        assertTrue(OrderDetailEngine.isTaobaoFlashOrderPage(twoFlashButtons))

        val normalFlashNamedProduct = listOf(
            node("交易成功", 550, 240, 880),
            node("夏季冰丝凉席限时闪购价专场", 380, 900, 1100),
            node("竹青灰", 380, 980, 560),
            node("查看物流", 700, 1200, 900),
            node("申请售后", 1000, 1200, 1200),
            node("实付款", 60, 1350, 220),
            node("¥59.00", 900, 1350, 1120),
            node("订单编号", 60, 1500, 240),
            node("202702029906200", 300, 1500, 720),
        )
        assertFalse(OrderDetailEngine.isTaobaoFlashOrderPage(normalFlashNamedProduct))
        val out = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, normalFlashNamedProduct, screenHeightHint = 3200)
        assertTrue(out.toString(), out is OrderParseOutcome.Parsed)
        assertEquals(5900L, (out as OrderParseOutcome.Parsed).candidate.amountCents)
        assertTrue((out as OrderParseOutcome.Parsed).candidate.remark.contains("凉席"))
    }

    @Test
    fun platformGatingSettingsAndIconMappings() {
        assertEquals(ShoppingPlatform.TB, platformForPackage("com.taobao.taobao"))
        assertEquals(ShoppingPlatform.VIP, platformForPackage("com.achievo.vipshop"))
        assertEquals("com.taobao.taobao", sourceAppPackageName("淘宝"))
        assertEquals("com.achievo.vipshop", sourceAppPackageName("唯品会"))

        assertFalse(SettingsJson.fromJson("{}").enableTbOrderDetail)
        assertFalse(SettingsJson.fromJson("{}").enableVipOrderDetail)
        val legacy = SettingsJson.fromJson("""{"shoppingOrderRecognizeEnabled":false,"enablePddOrderDetail":true}""")
        assertFalse(legacy.enableTbOrderDetail)
        assertFalse(legacy.enableVipOrderDetail)
        assertFalse(legacy.enablePddOrderDetail)

        val s = AppSettings(enableTbOrderDetail = true, enableVipOrderDetail = true, serviceEnabled = true)
        val restored = SettingsJson.fromJson(SettingsJson.toJson(s).toString())
        assertTrue(restored.enableTbOrderDetail && restored.enableVipOrderDetail)
        assertTrue(isShoppingEnabled(ShoppingPlatform.TB, s))
        assertTrue(isShoppingEnabled(ShoppingPlatform.VIP, s))
        assertFalse(isShoppingEnabled(ShoppingPlatform.TB, s.copy(serviceEnabled = false)))
        assertFalse(isShoppingEnabled(ShoppingPlatform.VIP, s.copy(enableVipOrderDetail = false)))
    }
}
