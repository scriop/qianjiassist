package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.core.ocr.CtcDecoder
import com.qianjiassistant.app.core.ocr.DbPostProcessor
import com.qianjiassistant.app.core.shopping.OrderDetailEngine
import com.qianjiassistant.app.core.shopping.OrderParseOutcome
import com.qianjiassistant.app.core.shopping.ShoppingPlatform
import com.qianjiassistant.app.core.shopping.scoreShoppingWindow
import com.qianjiassistant.app.core.wechat.WechatBillRecognizer
import com.qianjiassistant.app.core.wechat.WechatDedupGuard
import com.qianjiassistant.app.core.wechat.WechatPageRecognizer
import com.qianjiassistant.app.core.wechat.WechatPageType
import org.junit.Assert.*
import org.junit.Test

class RealDeviceRootCauseFixTest {
    private val nowMs = TimeFormats.parsePageTime("2027-01-02 14:00:00", 0L)!!
    private val tv = "android.widget.TextView"

    private fun n(text: String, l: Int, t: Int, r: Int = l + 400, b: Int = t + 44, desc: String = "", viewId: String = "") =
        NodeSnapshot(text = text, desc = desc, viewId = viewId, className = tv, left = l, top = t, right = r, bottom = b)

    private fun row(label: String, value: String, y: Int) = listOf(
        n(label, 100, y, 340, y + 44), n(value, 420, y, 1050, y + 44),
    )

    private fun rootOf(nodes: List<NodeSnapshot>) =
        NodeSnapshot(text = "root", className = "android.widget.FrameLayout", left = 0, top = 0, right = 1440, bottom = 3200, children = nodes)

    @Test
    fun wechatBottomTabsBlockButLauncherFragmentDetailPasses() {
        val tabsBottom = listOf(n("微信", 80, 2950), n("通讯录", 440, 2950), n("发现", 800, 2950), n("我", 1180, 2950))
        val tabsRes = WechatBillRecognizer.parse(rootOf(tabsBottom), nowMs, AppSettings())
        assertTrue(tabsRes is PageRecognition.SilentSkip)
        assertEquals("wechat_main_tabs", (tabsRes as PageRecognition.SilentSkip).reason)
        assertEquals(WechatPageType.UNKNOWN, WechatPageRecognizer.matchPageType(rootOf(tabsBottom)))

        // 盖在 LauncherUI 上的账单详情 Fragment（窗口 className 为 LauncherUI，但节点快照是详情且无四 tab）
        val detailNodes = row("当前状态", "支付成功", 600) + row("支付时间", "2027-01-02 13:30:00", 700) +
            row("支付金额", "¥19.90", 450) + row("商品", "测试奶茶", 900) + row("支付方式", "零钱", 1000)
        val launcherFragmentRoot = NodeSnapshot(
            text = "", desc = "com.tencent.mm.ui.LauncherUI", className = "android.widget.FrameLayout",
            left = 0, top = 0, right = 1440, bottom = 3200, children = detailNodes,
        )
        assertEquals(WechatPageType.WeChatBillDetail, WechatPageRecognizer.matchPageType(launcherFragmentRoot))
        val parsed = WechatBillRecognizer.parse(launcherFragmentRoot, nowMs, AppSettings())
        assertTrue("fragment on LauncherUI must parse: $parsed", parsed is PageRecognition.Parsed)
        assertEquals(1990L, (parsed as PageRecognition.Parsed).payment.amountCents)

        // 聊天正文顶部提到「微信/通讯录/发现/我」在 y=300（不在底部 60%）不会误触发四 tab 拦截
        val chatWordsAbove = listOf(
            n("微信", 80, 280, 200, 320), n("通讯录", 300, 280, 460, 320),
            n("发现", 500, 280, 640, 320), n("我", 680, 280, 740, 320),
        ) + detailNodes
        val chatParsed = WechatBillRecognizer.parse(rootOf(chatWordsAbove), nowMs, AppSettings())
        assertTrue("top chat words should not trigger bottom tab block: $chatParsed", chatParsed is PageRecognition.Parsed)

        // 主页触发过后不记窗口 HashSet 抑制：同 windowId 的新详情 bill 不被去重误杀（主页未产生 billMark）
        val guard = WechatDedupGuard()
        assertNull(guard.checkDuplicate((parsed as PageRecognition.Parsed).payment, windowId = 88, nowMs = nowMs + 5000, existingRecords = emptyList()))
    }

    @Test
    fun shoppingDetailNotMisclassifiedAsOrderList() {
        // 含 2 个分散「实付款」文本 + 订单编号 详情页 → 不判列表且 Parsed
        val twoPaidDetail = listOf(
            n("交易成功", 560, 200, 880, 250),
            n("ZD振德旗舰店", 220, 400, 620, 448),
            n("振德医用外科口罩医疗一次性", 420, 600, 1100, 648),
            n("实付价 ¥9.48", 420, 820, 700, 868),
            n("实付款", 100, 900, 280, 948),
            n("实付款", 60, 1500, 220, 1548),
            n("¥18.95", 900, 1500, 1200, 1548),
            n("订单编号", 60, 1700, 240, 1748),
            n("331600000000000301", 600, 1700, 1200, 1748),
        )
        assertFalse(OrderDetailEngine.isOrderListFilterTabsPage(twoPaidDetail, 3200))
        val outDetail = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, twoPaidDetail, nowMs, 3200)
        assertTrue("expected Parsed not list skip: $outDetail", outDetail is OrderParseOutcome.Parsed)
        assertEquals(1895L, (outDetail as OrderParseOutcome.Parsed).candidate.amountCents)

        // 详情带筛选 Tab 特征但有订单编号硬特征：仍豁免不判列表
        val detailWithTabs = twoPaidDetail + listOf(
            n("全部", 80, 320, 200, 368), n("待付款", 300, 320, 480, 368), n("待收货", 560, 320, 740, 368),
        )
        assertFalse(OrderDetailEngine.isOrderListFilterTabsPage(detailWithTabs, 3200))

        // 标准「我的订单」筛选栏 + 多卡片列表无详情硬特征 → 仍判 Skip(订单列表页)
        val listPage = listOf(
            n("全部", 80, 260, 200, 310), n("待付款", 280, 260, 480, 310),
            n("待收货", 540, 260, 740, 310), n("待评价", 800, 260, 1000, 310),
            n("甲旗舰店", 100, 460, 400, 505), n("商品A标题", 300, 560, 900, 605),
            n("实付款", 60, 760, 220, 808), n("¥29.90", 950, 760, 1250, 808),
            n("乙旗舰店", 100, 1200, 400, 1245), n("商品B标题", 300, 1300, 900, 1345),
            n("实付款", 60, 1700, 220, 1748), n("¥59.00", 950, 1700, 1250, 1748),
        )
        assertTrue(OrderDetailEngine.isOrderListFilterTabsPage(listPage, 3200))
        val outList = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, listPage, nowMs, 3200)
        assertTrue("list must be Skip: $outList", outList is OrderParseOutcome.Skip && outList.reason == "订单列表页")

        // 橱窗页（只有立即购买/加入购物车无实付）仍跳过不误弹
        val showcase = listOf(n("推荐商品橱窗", 100, 300, 600, 350), n("立即购买", 900, 600, 1200, 650), n("加入购物车", 500, 600, 800, 650))
        val outShowcase = OrderDetailEngine.parseNodes(ShoppingPlatform.TB, showcase, nowMs, 3200)
        assertTrue(outShowcase is OrderParseOutcome.Skip)
    }

    @Test
    fun windowScoreTextRichnessDominatesActiveShell() {
        val richNonActive = scoreShoppingWindow(80, active = false, areaScore = 46)
        val emptyActive = scoreShoppingWindow(0, active = true, areaScore = 46)
        assertTrue("richNonActive=$richNonActive must > emptyActive=$emptyActive", richNonActive > emptyActive)
        assertTrue(scoreShoppingWindow(1, active = false, areaScore = 46) > emptyActive)
        assertTrue(scoreShoppingWindow(80, active = true, areaScore = 46) > richNonActive)
        // 模拟多个微信窗口候选：active 空壳(0 文字) + 主页四tab(4 文字) + 详情窗口(25 文字非active) → 选中详情窗口索引 2
        val lcList = listOf(0, 4, 25)
        val actList = listOf(true, false, false)
        var bestIdx = -1
        var bestSc = Long.MIN_VALUE
        for (i in lcList.indices) {
            val sc = scoreShoppingWindow(lcList[i], actList[i], 46)
            if (sc > bestSc) { bestSc = sc; bestIdx = i }
        }
        assertEquals(2, bestIdx)
    }

    @Test
    fun wechatEmptyNodeOcrSpansBridgeAndPasswordGuard() {
        fun s(t: String, l: Int, top: Int) = com.qianjiassistant.app.core.ocr.OcrSpan(t, 0.98f, l, top, l + 400, top + 44)
        val billSpans = listOf(
            s("支付金额", 100, 500), s("¥19.90", 420, 500),
            s("当前状态", 100, 650), s("支付成功", 420, 650),
            s("支付时间", 100, 750), s("2027-01-02 13:30:00", 420, 750),
            s("商品", 100, 880), s("测试牛肉面", 420, 880),
            s("支付方式", 100, 980), s("零钱", 420, 980),
        )
        val ok = WechatBillRecognizer.evaluateOcrSpans(billSpans, 1440, 3200, nowMs, AppSettings())
        assertTrue("OCR spans should parse bill detail: $ok", ok.result is PageRecognition.Parsed)
        assertEquals(1990L, (ok.result as PageRecognition.Parsed).payment.amountCents)

        // 密码键盘特征 OCR 文本：硬拦截不产单，且任何返回文本不泄露密码提示原文
        val pwdSpans = billSpans + listOf(s("密码框,共六位数字,已输入1位", 200, 1100), s("输入支付密码", 400, 200))
        val pwd = WechatBillRecognizer.evaluateOcrSpans(pwdSpans, 1440, 3200, nowMs, AppSettings())
        assertTrue(pwd.result is PageRecognition.SilentSkip)
        assertEquals("ocr_password_guard", (pwd.result as PageRecognition.SilentSkip).reason)
        assertFalse(pwd.result.toString().contains("密码框"))
        assertFalse(pwd.result.toString().contains("支付密码"))

        // OCR 底部四 tab 主界面也不弹
        val tabSpans = listOf(s("微信", 80, 2950), s("通讯录", 440, 2950), s("发现", 800, 2950), s("我", 1180, 2950))
        val tabRes = WechatBillRecognizer.evaluateOcrSpans(tabSpans, 1440, 3200, nowMs, AppSettings())
        assertTrue(tabRes.result is PageRecognition.SilentSkip)
    }

    @Test
    fun wechatOcrBillParserFallbackCoversColonLessDetailLayout() {
        fun s(t: String, l: Int, top: Int, r: Int = l + 360, h: Int = 44) =
            com.qianjiassistant.app.core.ocr.OcrSpan(t, 0.97f, l, top, r, top + h)
        val spans = listOf(
            s("账单详情", 560, 210, 880),
            s("测试面馆", 560, 430, 880),
            s("-66.50", 60, 780, 700, 130),
            s("当前状态", 70, 1120), s("支付成功", 600, 1120, 820),
            s("商品说明", 70, 1260), s("测试面馆牛肉面", 600, 1260, 1080),
            s("支付时间", 70, 1400), s("2027-01-02 13:50:00", 600, 1400, 1150),
            s("支付方式", 70, 1540), s("零钱", 600, 1540, 760),
            s("商户单号", 70, 1680), s("4200001234567890123456", 600, 1680, 1260),
        )
        val res = WechatBillRecognizer.evaluateOcrSpans(spans, 1440, 3200, nowMs, AppSettings())
        assertTrue("expected OCR parser fallback Parsed, got $res", res.result is PageRecognition.Parsed)
        val pay = (res.result as PageRecognition.Parsed).payment
        assertEquals(6650L, pay.amountCents)
        assertTrue("merchant=${pay.merchant}, remark=${pay.remark}, page=${res.wechatPageType}", pay.merchant.contains("测试面馆") || pay.remark.contains("测试面馆"))
    }

    @Test
    fun ctcValidTimeStepsExcludesPaddingNoiseAndDbKeepsDistantBoxes() {
        val chars = listOf("blank", "茶", "饮", "噪")
        val numClasses = chars.size
        val fullSteps = 12
        val validSteps = 4
        val padded = FloatArray(fullSteps * numClasses)
        fun setStep(t: Int, cls: Int) {
            for (c in 0 until numClasses) padded[t * numClasses + c] = if (c == cls) 0.95f else 0.05f / (numClasses - 1)
        }
        for (t in 0 until validSteps) setStep(t, if (t < 2) 1 else 2)
        for (t in validSteps until fullSteps) setStep(t, 3) // padding 区全为高置信「噪」
        val (text, _) = CtcDecoder.decode(padded, 0, fullSteps, numClasses, chars, validTimeSteps = validSteps)
        assertEquals("茶饮", text)
        assertFalse(CtcDecoder.decode(padded, 0, fullSteps, numClasses, chars).first == "茶饮")

        val w = 400
        val h = 100
        val map = FloatArray(w * h) { 0.05f }
        for (y in 30..40) {
            for (x in 20..60) map[y * w + x] = 0.95f
            for (x in 180..220) map[y * w + x] = 0.95f // 远距独立框
        }
        val boxes = DbPostProcessor.detect(map, w, h, 800, 200)
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].r < boxes[1].l)
    }

    @Test
    fun dbPostProcessDoesNotTruncateAt48ByDefault() {
        val w = 600
        val h = 800
        val map = FloatArray(w * h) { 0.05f }
        for (row in 0 until 10) {
            for (col in 0 until 6) {
                val x0 = 15 + col * 95
                val y0 = 15 + row * 75
                for (y in y0 until y0 + 6) for (x in x0 until x0 + 14) map[y * w + x] = 0.95f
            }
        }
        val boxes = DbPostProcessor.detect(map, w, h, 1200, 1600)
        assertEquals(60, boxes.size) // 第 50 个及之后的框未被 .take(48) 截掉
    }
}
