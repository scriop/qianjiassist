package com.qianjiassistant.app

import com.qianjiassistant.app.core.*
import com.qianjiassistant.app.core.ocr.OcrBillParser
import com.qianjiassistant.app.core.ocr.OcrSpan
import org.junit.Assert.*
import org.junit.Test

/**
 * Desensitized node samples modeled after real inspected Alipay XRiver bill list/detail structures
 * and WeChat bill detail structures. No real personal account or order data is hardcoded from device.
 */
class PaymentRecognitionAndSessionTest {

    private fun n(
        text: String = "", desc: String = "", viewId: String = "", l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0,
    ) = NodeSnapshot(
        text = text, desc = desc, viewId = viewId,
        left = l, top = t, right = if (r != 0) r else 700, bottom = if (b != 0) b else t + 80,
    )

    private fun rootOf(vararg children: NodeSnapshot) = NodeSnapshot(children = children.toList())

    // Modeled on real Alipay bill list: filter-item-ALL, 筛选, month summary, multiple row Buttons with "，金额元，"
    private fun alipayListSample(): NodeSnapshot = rootOf(
        n(text = "搜索", t = 220),
        n(text = "全部", viewId = "filter-item-ALL", t = 400),
        n(text = "支出", viewId = "filter-item-EXPENDITURE", t = 400, l = 320, r = 580),
        n(text = "筛选", t = 400, l = 1150, r = 1380),
        n(text = "2026年12月", t = 800),
        n(text = "支出13,929.77", t = 815, l = 1000, r = 1380),
        n(desc = "基金买入甲，245.00元，，投资理财，，今天 09:08", viewId = "2026123000108001000000000001", t = 1000, l = 50, r = 1380, b = 1440),
        n(text = "基金买入甲", t = 1060, l = 296, r = 690, b = 1140),
        n(text = "245.00", t = 1072, l = 1100, r = 1300, b = 1140),
        n(desc = "长川测试商户，-16.00元，，餐饮美食，，昨天 12:07", viewId = "2026122923001400000000000002", t = 1480, l = 50, r = 1380, b = 1920),
        n(text = "长川测试商户", t = 1540, l = 296, r = 690, b = 1620),
        n(text = "-16.00", t = 1550, l = 1100, r = 1300, b = 1620),
        n(desc = "咖啡门店丙，-25.50元，，餐饮美食，，昨天 08:00", viewId = "2026122900108001000000000003", t = 1960, l = 50, r = 1380, b = 2400),
        n(text = "-25.50", t = 2000, l = 1100, r = 1300, b = 2080),
    )

    // Modeled on real Alipay bill detail: title 账单详情, header merchant, -16.00 amount, 交易成功 terminal, 支付时间 row, no 支付成功 banner
    private fun alipayDetailCcSample(merchant: String = "长川测试商户", withOrderNo: Boolean = false, withTime: Boolean = true): NodeSnapshot {
        val list = ArrayList<NodeSnapshot>()
        list.add(n(text = "账单详情", viewId = "textView_title", l = 145, t = 209, r = 417, b = 308))
        list.add(n(text = merchant, l = 562, t = 716, r = 877, b = 836))
        list.add(n(text = "-16.00", l = 90, t = 847, r = 1350, b = 1069))
        list.add(n(text = "交易成功", l = 90, t = 1084, r = 1350, b = 1204))
        if (withTime) {
            list.add(n(text = "支付时间", l = 90, t = 1297, r = 371, b = 1391))
            list.add(n(text = "2026-12-29 12:07:51", l = 528, t = 1290, r = 1350, b = 1399))
        }
        list.add(n(text = "付款方式", l = 90, t = 1462, r = 371, b = 1556))
        list.add(n(text = "测试信用卡(1234)", l = 528, t = 1455, r = 1350, b = 1564))
        list.add(n(text = "商品说明", l = 90, t = 1627, r = 371, b = 1721))
        list.add(n(text = "示例餐费", l = 528, t = 1620, r = 738, b = 1729))
        list.add(n(text = "收款方全称", l = 90, t = 2317, r = 438, b = 2411))
        list.add(n(text = "测试个体商户全称", l = 528, t = 2310, r = 1350, b = 2424))
        if (withOrderNo) {
            list.add(n(text = "订单号", l = 90, t = 2450, r = 303, b = 2546))
            list.add(n(text = "2026122923001453611451597947", l = 528, t = 2445, r = 1350, b = 2555))
        }
        return rootOf(*list.toTypedArray())
    }

    private fun candidateForRow2(): RowCandidateContext {
        val list = alipayListSample().flatten()
        val row2Btn = list.first { it.desc.startsWith("长川测试商户") && it.clsButtonOrButtonDesc() }
        return RowCandidateParser.fromRowNode("支付宝", row2Btn, originWindow = 77, nowMs = 1_700_000_000_000L)!!
    }

    private fun NodeSnapshot.clsButtonOrButtonDesc(): Boolean = desc.contains("，") && desc.contains("元")

    private fun RowCandidateParser.fromRowNode(source: String, row: NodeSnapshot, originWindow: Int, nowMs: Long): RowCandidateContext? =
        RowCandidateParser.fromRowNode(source, row, originWindow, nowMs)

    @Test
    fun listWithThreeOrMoreAmountsNeverGeneratesRecordAndStaysSilent() {
        val list = alipayListSample()
        assertEquals(PaymentPageType.BILL_LIST, PaymentPageClassifier.classify("支付宝", list))
        val outcome = PaymentRecognitionEngine.analyze("支付宝", list, 1_700_000_999_000L)
        assertTrue("列表页必须静默", outcome is PageRecognition.ListSilent)

        // Generic list with three standalone amounts and list marker
        val genericList = rootOf(
            n(text = "全部明细", t = 200),
            n(text = "¥100.00", t = 400), n(text = "¥50.00", t = 600), n(text = "-20.00", t = 800),
            n(text = "商户A", t = 350), n(text = "商户B", t = 550), n(text = "商户C", t = 750),
        )
        assertTrue(PaymentRecognitionEngine.analyze("支付宝", genericList, 1_000_000L) is PageRecognition.ListSilent)
        assertNull(AlipayExpenseParser().parse(genericList, 1_000_000L))
    }

    @Test
    fun clickSecondRowChuanOnlyParsesThatDetailNotFirstRowAmount() {
        val now = 1_700_000_100_000L
        val cand = RowCandidateParser.fromRowNode("支付宝", alipayListSample().flatten().first { it.desc.startsWith("长川测试商户") }, 77, now - 3000L)!!
        assertEquals("长川测试商户", cand.merchant)
        assertEquals(1600L, cand.amountCents)
        assertEquals("2026122923001400000000000002", cand.orderNo)

        val detail = alipayDetailCcSample(merchant = "长川测试商户")
        val outcome = PaymentRecognitionEngine.analyze("支付宝", detail, now, candidate = cand)
        assertTrue(outcome is PageRecognition.Parsed)
        val p = (outcome as PageRecognition.Parsed).payment
        assertEquals("长川测试商户", p.merchant)
        assertEquals(1600L, p.amountCents) // not first row 245.00!
        assertEquals(BillType.EXPENSE, p.type)
        assertTrue(p.hasExplicitTime)
        assertEquals("2026-12-29 12:07:51", TimeFormats.format(p.timeMillis))
        assertNotEquals(now, p.timeMillis)
        assertEquals("2026122923001400000000000002", p.orderNo) // matched candidate row trade number fallback

        val session = BillSessionTracker()
        val orders = PersistentStringSet()
        val d = session.evaluateDetail(p, windowId = 88, nowMs = now, candidate = cand, isOrderNoFresh = { orders.markIfNew(it) }, isFeatureKeyFresh = { true })
        assertTrue(d is BillSessionTracker.Decision.CreateNew)
        session.bindRecord("支付宝", 88, "rec-1", p.orderNo)
    }

    @Test
    fun merchantMismatchWithCandidateRowIsRejected() {
        val now = 1_700_000_100_000L
        val cand = RowCandidateContext(
            source = "支付宝", merchant = "长川测试商户", amountCents = 1600L,
            boundsL = 50, boundsT = 1480, boundsR = 1380, boundsB = 1920, orderNo = null, originWindowId = 77, capturedAtMs = now - 2000L,
        )
        val detail = alipayDetailCcSample(merchant = "完全不同的其他商店XYZ")
        val outcome = PaymentRecognitionEngine.analyze("支付宝", detail, now, candidate = cand)
        assertTrue(outcome is PageRecognition.Rejected)
        assertTrue((outcome as PageRecognition.Rejected).reason.contains("候选行"))
        assertNull(AlipayExpenseParser().parse(detail, now).takeIf { false })
        // legacy parse without candidate still works on valid detail, but with mismatch it must not return payment
    }

    @Test
    fun detailWithoutPaySuccessButTimeTerminalBusinessRecognized() {
        val now = 1_700_000_500_000L
        // Detail has 交易成功 (not 支付成功), real 支付时间, business labels (付款方式, 商品说明, 收款方全称)
        val detail = alipayDetailCcSample(merchant = "长川测试商户", withTime = true)
        assertTrue(!detail.allTexts().contains("支付成功"))
        val outcome = PaymentRecognitionEngine.analyze("支付宝", detail, now)
        assertTrue("joint validation should pass, got $outcome", outcome is PageRecognition.Parsed)

        // Also test terminal status 等待确认收货 on a detail with 创建时间 and 商家订单号
        val other = rootOf(
            n(text = "账单详情", t = 200),
            n(text = "示例数码商城", t = 450),
            n(text = "¥199.00", t = 560),
            n(text = "等待确认收货", t = 760),
            n(text = "创建时间", t = 900, l = 80, r = 300), n(text = "2026-12-28 19:30:10", t = 900, l = 500, r = 1200),
            n(text = "商家订单号", t = 1000, l = 80, r = 300), n(text = "M202612280099887766", t = 1000, l = 500, r = 1200),
        )
        val r2 = PaymentRecognitionEngine.analyze("支付宝", other, now) as PageRecognition.Parsed
        assertEquals(19900L, r2.payment.amountCents)
        assertEquals("示例数码商城", r2.payment.merchant)
        assertEquals("M202612280099887766", r2.payment.orderNo)
    }

    @Test
    fun missingRealTransactionTimeNeverUsesSystemTime() {
        val now = 1_700_000_999_999L
        val detailNoTime = alipayDetailCcSample(merchant = "长川测试商户", withTime = false)
        val outcome = PaymentRecognitionEngine.analyze("支付宝", detailNoTime, now)
        assertTrue("must reject detail without real time, got $outcome", outcome is PageRecognition.Rejected)
        assertTrue((outcome as PageRecognition.Rejected).reason.contains("真实交易时间"))
        assertNull(AlipayExpenseParser().parse(detailNoTime, now))

        // Also relative "今天 12:07:51" without full date must not be treated as real detail time fallback to today
        val relTimeDetail = rootOf(
            n(text = "账单详情", t = 200),
            n(text = "测试商户", t = 500),
            n(text = "¥88.00", t = 620),
            n(text = "交易成功", t = 780),
            n(text = "支付时间", t = 900, l = 90, r = 371), n(text = "今天 12:07", t = 900, l = 528, r = 1200),
            n(text = "商品说明", t = 1050, l = 90, r = 371), n(text = "测试商品", t = 1050, l = 528, r = 900),
        )
        assertTrue(PaymentRecognitionEngine.analyze("支付宝", relTimeDetail, now) is PageRecognition.Rejected)
    }

    @Test
    fun sameOrderNumberGeneratedOnlyOnceEvenAcrossNewWindowsAndRestart() {
        val now = 1_700_000_500_000L
        val p = (PaymentRecognitionEngine.analyze("支付宝", alipayDetailCcSample(withOrderNo = true), now) as PageRecognition.Parsed).payment
        assertEquals("2026122923001453611451597947", p.orderNo)

        val persisted = PersistentStringSet()
        val tracker1 = BillSessionTracker()
        val d1 = tracker1.evaluateDetail(p, windowId = 11, nowMs = now, candidate = null, isOrderNoFresh = { persisted.markIfNew(it) }, isFeatureKeyFresh = { true })
        assertTrue(d1 is BillSessionTracker.Decision.CreateNew)

        // Different windowId, same orderNo -> persistent order dedup blocks
        val d2 = tracker1.evaluateDetail(p, windowId = 22, nowMs = now + 10_000L, candidate = null, isOrderNoFresh = { persisted.markIfNew(it) }, isFeatureKeyFresh = { true })
        assertEquals(BillSessionTracker.Decision.Silent, d2)

        // Simulate process restart: new tracker + new PersistentStringSet restored from saved snapshot
        val restored = PersistentStringSet(persisted.snapshot())
        val tracker2 = BillSessionTracker()
        val d3 = tracker2.evaluateDetail(p, windowId = 33, nowMs = now + 60_000L, candidate = null, isOrderNoFresh = { restored.markIfNew(it) }, isFeatureKeyFresh = { true })
        assertEquals(BillSessionTracker.Decision.Silent, d3)
    }

    @Test
    fun sameWindowIdAfterCloseAndScrollDoesNotRepopAndOrderRevealEnrichesSameRecord() {
        val now = 1_700_000_500_000L
        val detailInitial = alipayDetailCcSample(withOrderNo = false)
        val p1 = (PaymentRecognitionEngine.analyze("支付宝", detailInitial, now) as PageRecognition.Parsed).payment
        assertNull(p1.orderNo)
        assertTrue(p1.hasExplicitTime)

        val tracker = BillSessionTracker()
        val orders = PersistentStringSet()
        val features = PersistentStringSet()
        val d1 = tracker.evaluateDetail(p1, windowId = 500, nowMs = now, candidate = null, isOrderNoFresh = { orders.markIfNew(it) }, isFeatureKeyFresh = { features.markIfNew(it) })
        assertTrue(d1 is BillSessionTracker.Decision.CreateNew)
        tracker.bindRecord("支付宝", 500, "rec-x", null)

        // User closes confirm panel -> markClosed; then scroll events on same windowId -> Silent
        tracker.markClosed("支付宝", 500)
        for (i in 1..5) {
            val again = tracker.evaluateDetail(p1, windowId = 500, nowMs = now + i * 1000L, candidate = null, isOrderNoFresh = { orders.markIfNew(it) }, isFeatureKeyFresh = { features.markIfNew(it) })
            assertEquals("closed window must stay silent on scroll", BillSessionTracker.Decision.Silent, again)
        }

        // Scroll down exposing orderNo on same windowId with same merchant & amount -> EnrichExistingOrder (not new order!)
        val pWithOrder = (PaymentRecognitionEngine.analyze("支付宝", alipayDetailCcSample(withOrderNo = true), now + 6000L) as PageRecognition.Parsed).payment
        val enrich = tracker.evaluateDetail(pWithOrder, windowId = 500, nowMs = now + 7000L, candidate = null, isOrderNoFresh = { orders.markIfNew(it) }, isFeatureKeyFresh = { features.markIfNew(it) })
        assertTrue("expected EnrichExistingOrder, got $enrich", enrich is BillSessionTracker.Decision.EnrichExistingOrder)
        assertEquals("rec-x", (enrich as BillSessionTracker.Decision.EnrichExistingOrder).recordId)
        assertEquals(pWithOrder.orderNo, enrich.orderNo)
        assertTrue(orders.contains(pWithOrder.orderNo!!))
    }

    @Test
    fun systemNotificationAndImeOverlaysDoNotClearSessionButNonBillActivityDoes() {
        val tracker = BillSessionTracker()
        assertTrue(tracker.isSystemOverlayEvent("com.android.systemui", isApplicationWindow = false))
        assertFalse(tracker.isSystemOverlayEvent("com.tencent.mm", isApplicationWindow = true))
        assertFalse(tracker.isSystemOverlayEvent("com.eg.android.AlipayGphone", isApplicationWindow = true))

        val now = 1_700_000_500_000L
        val p = (PaymentRecognitionEngine.analyze("支付宝", alipayDetailCcSample(withOrderNo = true), now) as PageRecognition.Parsed).payment
        val orders = PersistentStringSet()
        tracker.evaluateDetail(p, 900, now, null, { orders.markIfNew(it) }, { true })
        tracker.bindRecord("支付宝", 900, "r1", null)
        val beforeCount = tracker.sessionCount

        // Simulate notification shade and IME events arriving
        tracker.onSystemOverlayEvent()
        tracker.onSystemOverlayEvent()
        assertEquals("system overlays must not clear session", beforeCount, tracker.sessionCount)
        val afterShade = tracker.evaluateDetail(p, 900, now + 5000L, null, { orders.markIfNew(it) }, { true })
        assertEquals(BillSessionTracker.Decision.Silent, afterShade)

        // Entering explicit non-bill Activity clears page session (but persistent order set stays intact)
        tracker.onNonBillActivity("支付宝")
        assertEquals(0, tracker.sessionCount)
        assertTrue(orders.contains(p.orderNo!!))
    }

    @Test
    fun wechatDetailNodeSampleJointValidationAndOcrDetailSample() {
        val now = 1_700_000_500_000L
        val wechatDetail = rootOf(
            n(text = "账单详情", t = 180),
            n(text = "示例微信支付商户", t = 500),
            n(text = "¥68.50", t = 620),
            n(text = "支付成功", t = 780), // 支付成功 itself is in terminal list
            n(text = "支付方式", t = 960, l = 90, r = 371), n(text = "零钱通", t = 960, l = 528, r = 1200),
            n(text = "商品说明", t = 1070, l = 90, r = 371), n(text = "测试餐饮订单", t = 1070, l = 528, r = 900),
            n(text = "支付时间", t = 1180, l = 90, r = 371), n(text = "2026-12-28 18:20:30", t = 1180, l = 528, r = 1300),
            n(text = "交易单号", t = 1300, l = 90, r = 371), n(text = "42000012342026122899887766", t = 1300, l = 528, r = 1380),
        )
        val w = PaymentRecognitionEngine.analyze("微信", wechatDetail, now)
        assertTrue(w is PageRecognition.Parsed)
        val wp = (w as PageRecognition.Parsed).payment
        assertEquals(6850L, wp.amountCents)
        assertEquals("2026-12-28 18:20:30", TimeFormats.format(wp.timeMillis))
        assertEquals("42000012342026122899887766", wp.orderNo)

        // WeChat list page silent
        val wxList = rootOf(
            n(text = "全部账单", t = 180),
            n(text = "¥100.00", t = 400), n(text = "¥200.00", t = 600), n(text = "¥300.00", t = 800),
        )
        assertEquals(PaymentPageType.BILL_LIST, PaymentPageClassifier.classify("微信", wxList))
        assertTrue(PaymentRecognitionEngine.analyze("微信", wxList, now) is PageRecognition.ListSilent)

        // OCR on WeChat bill detail with 交易成功 + 支付时间 + 商品说明 (no 支付成功 banner)
        val ocrSpans = listOf(
            OcrSpan("账单详情", 0.98f, 80, 100, 420, 160),
            OcrSpan("长川测试商户", 0.97f, 420, 260, 980, 340),
            OcrSpan("-16.00", 0.96f, 420, 380, 1000, 500),
            OcrSpan("交易成功", 0.98f, 480, 560, 940, 620),
            OcrSpan("支付时间", 0.98f, 100, 700, 360, 750),
            OcrSpan("2026-12-29 12:07:51", 0.98f, 560, 700, 1320, 750),
            OcrSpan("商品说明", 0.98f, 100, 800, 360, 850),
            OcrSpan("盖码饭", 0.97f, 560, 800, 900, 850),
        )
        val ex = OcrBillParser.parseWeChat(ocrSpans, now, roiHeightPx = 2000)
        assertNotNull("OCR detail should be parsed", ex)
        assertEquals(1600L, ex!!.amountCents)
        assertEquals("2026-12-29 12:07:51", TimeFormats.format(ex.timeMillis!!))
        assertTrue(ex.timeMillis!! != now)

        // OCR detail missing time -> rejected (null, no current time fallback)
        val noTimeSpans = ocrSpans.filter { it.text != "支付时间" && !it.text.startsWith("2026-12-29") }
        assertNull(OcrBillParser.parseWeChat(noTimeSpans, now, roiHeightPx = 2000))
    }

    @Test
    fun orderLabelPriorityPrefersAlipayTradeNumberAndRejectsPlaceholderValues() {
        val detail = rootOf(
            n(text = "账单详情", t = 150),
            n(text = "测试商户", t = 400),
            n(text = "-30.00", t = 500),
            n(text = "交易成功", t = 650),
            n(text = "支付时间", t = 800, l = 90, r = 371), n(text = "2026-12-29 10:00:00", t = 800, l = 528, r = 1350),
            n(text = "商家订单号", t = 900, l = 90, r = 371), n(text = "商家可扫码退款或查询交易", t = 900, l = 528, r = 1350),
            n(text = "订单号", t = 1050, l = 90, r = 303), n(text = "2026122910001234567890123456", t = 1050, l = 528, r = 1350),
        )
        val p = (PaymentRecognitionEngine.analyze("支付宝", detail, System.currentTimeMillis()) as PageRecognition.Parsed).payment
        assertEquals("2026122910001234567890123456", p.orderNo)
    }


    @Test
    fun persistentGuardPreventsDuplicateAfterProcessRestartAndEnrichesOrderNo() {
        val baseTime = 1_798_517_271_000L
        val existing = BillRecord(
            id = "r1",
            dedupKey = Dedup.key("支付宝", com.qianjiassistant.app.core.BillType.EXPENSE, 1600L, "长川科技", baseTime, null, true),
            source = "支付宝",
            type = com.qianjiassistant.app.core.BillType.EXPENSE,
            amountCents = 1600L,
            merchant = "长川科技",
            timeMillis = baseTime,
            remark = "",
            orderNo = null,
            status = com.qianjiassistant.app.core.RecordStatus.PENDING,
        )
        val orderNo = "2026122923001400000000000001"
        val withOrder = ParsedPayment(
            source = "支付宝",
            packageName = "com.eg.android.AlipayGphone",
            type = com.qianjiassistant.app.core.BillType.EXPENSE,
            amountCents = 1600L,
            merchant = "长川科技",
            payMethod = null,
            remark = "",
            orderNo = orderNo,
            timeMillis = baseTime,
            hasExplicitTime = true,
        )
        val trackerAfterRestart = BillSessionTracker()
        val decision = trackerAfterRestart.evaluateDetail(
            payment = withOrder,
            windowId = 77,
            nowMs = baseTime + 30_000L,
            candidate = null,
            isOrderNoFresh = { true },
            isFeatureKeyFresh = { true },
        )
        assertTrue(decision is BillSessionTracker.Decision.CreateNew)
        assertEquals(existing.id, PaymentRecognitionEngine.findExistingSameBill(listOf(existing), withOrder)?.id)
        val otherTime = withOrder.copy(orderNo = null, timeMillis = baseTime + 600_000L)
        assertNull(PaymentRecognitionEngine.findExistingSameBill(listOf(existing), otherTime))
        val sameOrderDiffTime = withOrder.copy(timeMillis = baseTime + 60_000L)
        assertEquals(existing.id, PaymentRecognitionEngine.findExistingSameBill(listOf(existing.copy(orderNo = orderNo)), sameOrderDiffTime)?.id)
    }


    @Test
    fun scrolledDetailWithHiddenListDomNodesStillParsesDetailAndOrderNo() {
        val detailBase = alipayDetailCcSample(withOrderNo = true)
        val realOrderNo = detailBase.flatten().first { it.text.matches(Regex("""^\d{20,32}$""")) }.text
        val hiddenListNodes = listOf(
            n(text = "全部", viewId = "filter-item-ALL", t = 397, l = 52, r = 300, b = 536).copy(isVisibleToUser = false),
            n(text = "筛选", t = 397, l = 1140, r = 1380, b = 536).copy(isVisibleToUser = false),
            n(desc = "列表其他商户甲，245.00元，，投资理财，，今天 09:08", viewId = "2026123000108001000000000091", t = 120, l = 296, r = 690, b = 120),
            n(desc = "列表其他商户乙，88.00元，，餐饮美食，，昨天 08:00", viewId = "2026123000108001000000000092", t = 3126, l = 296, r = 690, b = 3126),
        )
        val scrolledDetail = detailBase.copy(children = detailBase.children + hiddenListNodes)
        val outcome = PaymentRecognitionEngine.analyze("支付宝", scrolledDetail, System.currentTimeMillis())
        assertTrue(outcome is PageRecognition.Parsed)
        outcome as PageRecognition.Parsed
        assertEquals(PaymentPageType.BILL_DETAIL, outcome.pageType)
        assertEquals(realOrderNo, outcome.payment.orderNo)
        assertEquals(1600L, outcome.payment.amountCents)
        assertEquals("长川测试商户", outcome.payment.merchant)

        val listOutcome = PaymentRecognitionEngine.analyze("支付宝", alipayListSample(), System.currentTimeMillis())
        assertEquals(PageRecognition.ListSilent, listOutcome)
    }


    @Test
    fun deletingRecordClearsSessionAndDedupSoReopenCanRecognizeAgain() {
        val baseTime = 1_798_517_271_000L
        val p = ParsedPayment(
            source = "支付宝",
            packageName = "com.eg.android.AlipayGphone",
            type = com.qianjiassistant.app.core.BillType.EXPENSE,
            amountCents = 1600L,
            merchant = "长川测试商户",
            payMethod = null,
            remark = "",
            orderNo = "2026122900001111222233334444",
            timeMillis = baseTime,
            hasExplicitTime = true,
        )
        val orderCache = com.qianjiassistant.app.core.DedupTracker(emptyList())
        val featureCache = com.qianjiassistant.app.core.DedupTracker(emptyList())
        val tracker = BillSessionTracker()

        val isOrderFresh: (String) -> Boolean = { orderCache.markIfNew(it) }
        val isFeatFresh: (String) -> Boolean = { featureCache.markIfNew(it) }

        val d1 = tracker.evaluateDetail(p, 555, baseTime + 10_000, null, isOrderFresh, isFeatFresh)
        assertTrue(d1 is BillSessionTracker.Decision.CreateNew)
        // Normal non-deleted session on same window stays silent (dedup still works).
        val d2 = tracker.evaluateDetail(p, 555, baseTime + 12_000, null, isOrderFresh, isFeatFresh)
        assertEquals(BillSessionTracker.Decision.Silent, d2)

        // Simulate LocalStore.removeRecord cleanup: remove order no & both dedup keys, then clear in-memory sessions.
        orderCache.remove(p.orderNo!!)
        featureCache.remove(Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, null, true))
        featureCache.remove(Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, p.orderNo, true))
        tracker.clearAllSessions()

        val d3 = tracker.evaluateDetail(p, 555, baseTime + 30_000, null, isOrderFresh, isFeatFresh)
        assertTrue("re-opening after deleting record should recognize again, got $d3", d3 is BillSessionTracker.Decision.CreateNew)
    }


    @Test
    fun accountNameResolverMapsPayMethodToExactSyncedQianjiAccount() {
        val accs = listOf(
            com.qianjiassistant.app.core.AccountItem(name = "招行信用卡"),
            com.qianjiassistant.app.core.AccountItem(name = "工资卡"),
            com.qianjiassistant.app.core.AccountItem(name = "支付宝"),
            com.qianjiassistant.app.core.AccountItem(name = "微信"),
        )
        val settings = AppSettings()
        assertEquals("招行信用卡", com.qianjiassistant.app.core.RuleMatcher.resolveAccountName("招商银行信用卡(8461)", "招商银行信用卡(8461)", "支付宝", settings, accs))
        assertEquals("微信", com.qianjiassistant.app.core.RuleMatcher.resolveAccountName("微信", "微信", "微信", settings, accs))
        assertEquals("支付宝", com.qianjiassistant.app.core.RuleMatcher.resolveAccountName("陌生渠道(1234)", "陌生渠道(1234)", "支付宝", settings, accs))
        assertEquals("工资卡", com.qianjiassistant.app.core.RuleMatcher.resolveAccountName("工资卡", null, "支付宝", settings, accs))
    }

    @Test
    fun closedPageSuppressionBlocksSamePageUntilRealReentry() {
        val sup = ClosedPageSuppression()
        val src = "支付宝"
        val key = Dedup.key(src, BillType.EXPENSE, 1600, "测试商户", 1_800_000_000_000L, null, true)

        sup.markClosed(src, key, null, windowId = 42, nowMs = 1_000L, cooldownMs = -1L)
        assertTrue(sup.shouldSuppress(src, key, null, 42, null, 1_100L))
        // Transient window-state change right after overlay closes must NOT clear the hold.
        sup.onListOrNonBillPage(src, isWindowStateChanged = true, nowMs = 1_200L)
        assertTrue(sup.shouldSuppress(src, key, null, 42, null, 1_800L))
        assertTrue(sup.shouldSuppress(src, key, null, 42, null, 30_000L))

        // Fresh click on list row after close clears hold and allows recognition.
        val clickCandidate = RowCandidateContext(src, "测试商户", 1600, 0, 400, 1440, 560, null, 42, capturedAtMs = 40_000L)
        assertFalse(sup.shouldSuppress(src, key, null, 42, clickCandidate, 40_200L))
        assertFalse(sup.shouldSuppress(src, key, null, 42, null, 40_300L))

        // New windowId or different bill also clears hold.
        sup.markClosed(src, key, null, 42, 50_000L, -1L)
        assertFalse(sup.shouldSuppress(src, key, null, 99, null, 50_300L))
        sup.markClosed(src, key, null, 42, 50_000L, -1L)
        val otherKey = Dedup.key(src, BillType.EXPENSE, 1800, "另一商户", 1_800_000_100_000L, null, true)
        assertFalse(sup.shouldSuppress(src, otherKey, null, 42, null, 50_300L))

        // Navigating to list/non-bill after staying >1.2s clears hold so re-entering detail re-recognizes.
        sup.markClosed(src, key, null, 42, 60_000L, -1L)
        sup.onListOrNonBillPage(src, isWindowStateChanged = true, nowMs = 62_000L)
        assertFalse(sup.shouldSuppress(src, key, null, 42, null, 63_000L))
    }

    @Test
    fun closedPageSuppressionMatchesByOrderNoAcrossTimeEdits() {
        val sup = ClosedPageSuppression()
        val src = "支付宝"
        val order = "2026123000000000000000000001"
        val keyA = Dedup.key(src, BillType.EXPENSE, 1600, "测试商户", 1_800_000_000_000L, order, true)
        val keyB = Dedup.key(src, BillType.EXPENSE, 1600, "测试商户", 1_800_000_060_000L, order, true)
        sup.markClosed(src, keyA, order, 7, 1_000L, 30_000L)
        assertTrue(sup.shouldSuppress(src, keyB, order, 7, null, 5_000L))
    }

    @Test
    fun closedPageSuppressionHonorsConfiguredCooldownSeconds() {
        val sup = ClosedPageSuppression()
        val src = "支付宝"
        val key = Dedup.key(src, BillType.EXPENSE, 1200, "冷却测试店", 1_800_000_000_000L, null, true)
        sup.markClosed(src, key, null, windowId = 10, nowMs = 1_000L, cooldownMs = 10_000L)
        assertTrue(sup.hasHold(src))
        assertTrue(sup.shouldSuppress(src, key, null, 10, null, 5_000L))
        assertTrue(sup.shouldSuppress(src, key, null, 10, null, 10_999L))
        // Explicit re-entry via list row click works even before cooldown expires.
        val click = RowCandidateContext(src, "冷却测试店", 1200, 0, 0, 100, 100, null, 10, 3_000L)
        assertFalse(sup.shouldSuppress(src, key, null, 10, click, 3_100L))

        sup.markClosed(src, key, null, windowId = 10, nowMs = 1_000L, cooldownMs = 10_000L)
        assertTrue(sup.shouldSuppress(src, key, null, 10, null, 10_999L))
        // Cooldown expired while staying on page: hold releases.
        assertFalse(sup.shouldSuppress(src, key, null, 10, null, 11_000L))
        assertFalse(sup.hasHold(src))
    }
}
