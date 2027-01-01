package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.ocr.*
import org.junit.Assert.*
import org.junit.Test

class OcrLogicUnitTest {
    private fun span(text: String, t: Int, l: Int = 60, h: Int = 44, conf: Float = 0.96f, w: Int = 360) =
        OcrSpan(text, conf, l, t, l + w, t + h)

    @Test
    fun amountParsingSupportsCommaDecimalInteger() {
        assertEquals(123456L, OcrBillParser.parseAmountCents("¥1,234.56"))
        assertEquals(100000L, OcrBillParser.parseAmountCents("1,000元"))
        assertEquals(8800L, OcrBillParser.parseAmountCents("88"))
        assertEquals(1L, OcrBillParser.parseAmountCents("¥0.01"))
        assertNull(OcrBillParser.parseAmountCents("2026-12-29"))
        assertNull(OcrBillParser.parseAmountCents("18:30"))
        assertNull(OcrBillParser.parseAmountCents("202612290001234567"))
        assertNull(OcrBillParser.parseAmountCents("1.234"))
        assertNull(OcrBillParser.parseAmountCents("0"))
        assertNull(OcrBillParser.parseAmountCents("-16.00"))
    }

    @Test
    fun promptWordsFilteredFromMerchant() {
        assertEquals("", OcrBillParser.filterMerchantText("支付成功"))
        assertEquals("", OcrBillParser.filterMerchantText("转账成功"))
        assertEquals("", OcrBillParser.filterMerchantText("微信支付"))
        assertEquals("星巴克臻选店", OcrBillParser.filterMerchantText("商户全称：星巴克臻选店"))
        assertEquals("测试商店", OcrBillParser.filterMerchantText("商品说明：测试商店"))
    }

    @Test
    fun ctcGreedyDecodeRemovesDuplicatesAndBlankWithMeanConfidence() {
        // classes: 0 blank, 1 "餐", 2 "饮", 3 " "
        val chars = listOf("blank", "餐", "饮", " ")
        val steps = intArrayOf(1, 1, 0, 2, 2, 0)
        val prob = 0.9f
        val arr = FloatArray(steps.size * 4)
        for (t in steps.indices) {
            val idx = steps[t]
            for (c in 0 until 4) arr[t * 4 + c] = if (c == idx) prob else (1f - prob) / 3
        }
        val (text, conf) = CtcDecoder.decode(arr, 0, steps.size, 4, chars)
        assertEquals("餐饮", text)
        assertEquals(0.9f, conf, 0.0001f)
    }

    @Test
    fun blackOrBlankImageGuardDistinguishesUniformFromTextured() {
        assertTrue(ImageQualityGuard.isBlackOrBlankGraySamples(IntArray(1000) { 0 }))
        assertTrue(ImageQualityGuard.isBlackOrBlankGraySamples(IntArray(1000) { 240 }))
        assertFalse(ImageQualityGuard.isBlackOrBlankGraySamples(IntArray(1000) { if (it % 7 == 0) 20 else 245 }))
    }

    @Test
    fun highConfidenceBillExtractsAndFlagLowConfidenceConflictNeverSilent() {
        val lines = listOf(
            span("支付成功", 100, l = 400, w = 300, h = 60, conf = 0.99f),
            span("星巴克臻选测试店", 260, l = 360, w = 420, h = 48, conf = 0.95f),
            span("¥1,234.56", 360, l = 420, w = 380, h = 96, conf = 0.98f),
            span("支付方式", 560, l = 60, h = 36, conf = 0.97f),
            span("零钱", 560, l = 520, h = 36, conf = 0.96f),
            span("支付时间", 660, l = 60, h = 36),
            span("2026-12-29 18:30:00", 660, l = 420, w = 520, h = 36),
        )
        val res = OcrBillParser.parseWeChat(lines, System.currentTimeMillis(), 1800)!!
        assertEquals(123456L, res.amountCents)
        assertEquals("星巴克臻选测试店", res.merchant)
        assertEquals("零钱", res.payMethod)
        assertFalse(res.hasConflict)
        assertNotNull(res.timeMillis)
        assertFalse(res.merchant in listOf("支付成功", "微信支付"))

        val lowConfLines = listOf(
            span("支付成功", 100, conf = 0.85f),
            span("某测试商户", 300, conf = 0.45f),
            span("¥50.00", 400, h = 80, conf = 0.40f),
            span("支付方式", 640, conf = 0.9f),
            span("零钱", 640, l = 420, w = 180, conf = 0.9f),
        )
        val low = OcrBillParser.parseWeChat(lowConfLines, System.currentTimeMillis(), 1800)!!
        assertTrue(low.confidence < 0.80f)

        val conflictLines = listOf(
            span("支付成功", 100, conf = 0.95f),
            span("某商户", 280, conf = 0.9f),
            span("¥88.00", 380, h = 90, conf = 0.92f),
            span("¥66.00", 560, h = 80, conf = 0.88f),
            span("支付方式", 720, conf = 0.9f),
            span("零钱", 720, l = 420, w = 180, conf = 0.9f),
        )
        val conflict = OcrBillParser.parseWeChat(conflictLines, System.currentTimeMillis(), 1800)!!
        assertTrue(conflict.hasConflict)
        assertNotNull(conflict.conflictNote)
    }

    @Test
    fun nonBillOrNonExpensePageNotConfirmed() {
        val redPacket = listOf(span("红包", 120, conf = 0.98f), span("恭喜发财", 300))
        assertNull(OcrBillParser.parseWeChat(redPacket, 1000L, 1800))

        val chat = listOf(span("微信聊天测试消息", 100), span("好的没问题", 300), span("明天见", 500))
        assertNull(OcrBillParser.parseWeChat(chat, 1000L, 1800))
    }

    @Test
    fun wechatHeaderAndSharedPaymentScreenshotDoNotConfirmBills() {
        val appScreenshot = listOf(
            span("微信支付", 100),
            span("滴滴出行", 260),
            span("¥8.20", 360),
        )
        assertNull(OcrBillParser.parseWeChat(appScreenshot, 1000L, 1800))

        val sharedPaymentScreenshotInChat = listOf(
            span("支付成功", 100),
            span("滴滴出行", 260),
            span("¥8.20", 360),
            span("可按住 转文字", 1500),
        )
        assertNull(OcrBillParser.parseWeChat(sharedPaymentScreenshotInChat, 1000L, 1800))
    }

    @Test
    fun wechatTransactionDetailWithStatusAndRealTimeIsRecognized() {
        val lines = listOf(
            span("交易详情", 100),
            span("格局烤冷面", 220),
            span("-12.00", 360, h = 82),
            span("扫二维码付款-给格局烤冷面", 470),
            span("当前状态", 620),
            span("支付成功", 620, l = 420),
            span("支付方式", 740),
            span("招商银行储蓄卡(3416)", 740, l = 420),
            span("支付时间", 860),
            span("2026年12月25日 21:07:20", 860, l = 420, w = 560),
            span("交易单号", 980),
            span("10001073012026122500066779263", 980, l = 420, w = 700),
        )
        val result = OcrBillParser.parseWeChat(lines, 1000L, 1800)
        assertNotNull(result)
        result!!
        assertEquals(1200L, result.amountCents)
        assertEquals("格局烤冷面", result.merchant)
        assertNotNull(result.timeMillis)
    }

    @Test
    fun looseBannerRejectsChatBubbleAndStatusOnlyDetailPages() {
        val chatBubble = listOf(
            span("恭喜您支付成功，点击查看详情", 120, w = 900),
            span("阳么包", 280),
            span("¥7.00", 400, h = 80),
            span("支付方式", 560),
            span("招商银行信用卡8461）", 560, l = 420),
        )
        assertNull(OcrBillParser.parseWeChat(chatBubble, 1000L, 2176))

        val garbledTitleDetailMissingTime = listOf(
            span("帐单详情", 100),
            span("阳么包", 220),
            span("¥7.00", 360, h = 82),
            span("当前状态", 560),
            span("支付成功", 560, l = 420),
            span("支付方式", 700),
            span("招商银行信用卡84611）", 700, l = 420),
            span("交易时间", 840),
            span("刚刚", 840, l = 420),
        )
        assertNull(OcrBillParser.parseWeChat(garbledTitleDetailMissingTime, 1000L, 2176))

        val noTitleStatusDetailMissingTime = garbledTitleDetailMissingTime.filter { it.cleanText != "帐单详情" }
        assertNull(OcrBillParser.parseWeChat(noTitleStatusDetailMissingTime, 1000L, 2176))

        val listPage = listOf(
            span("全部账单", 100),
            span("支付成功", 200),
            span("阳么包", 320),
            span("¥7.00", 420, h = 80),
        )
        assertNull(OcrBillParser.parseWeChat(listPage, 1000L, 2176))
    }

    @Test
    fun autoPopPolicyBlocksExistingRecordsAndKeepsStableKeyWithoutExplicitTime() {
        val t0 = 1_800_000_000_000L
        val ex = OcrBillExtraction(
            amountCents = 700L,
            merchant = "阳么包",
            payMethod = "招商银行信用卡84611）",
            orderNo = null,
            timeMillis = null,
            confidence = 0.77f,
            amountConfidence = 0.85f,
            merchantConfidence = 0.72f,
            hasConflict = false,
            conflictNote = null,
            pageConfirmed = true,
        )
        val firstKey = OcrAutoPopPolicy.dedupKey(ex, null, t0)
        val first = BillRecord(
            id = "r1",
            dedupKey = firstKey,
            source = "微信",
            type = BillType.EXPENSE,
            amountCents = 700L,
            merchant = "阳么包",
            remark = "阳么包",
            timeMillis = OcrAutoPopPolicy.anchoredTimeMillis(ex.timeMillis, null, t0),
            status = RecordStatus.PENDING,
        )
        val sixMinutesLater = t0 + 6 * 60_000L
        val found = OcrAutoPopPolicy.findExisting(listOf(first), ex)
        assertNotNull(found)
        assertEquals(firstKey, OcrAutoPopPolicy.dedupKey(ex, found, sixMinutesLater))
        assertEquals(OcrAutoPopPolicy.ExistingAction.BLOCK_AUTO_POP, OcrAutoPopPolicy.resolveAction(found, isAuto = true))
        assertEquals(OcrAutoPopPolicy.ExistingAction.REOPEN_PENDING, OcrAutoPopPolicy.resolveAction(found, isAuto = false))

        for (st in listOf(RecordStatus.IGNORED, RecordStatus.SUBMITTED)) {
            val terminal = first.copy(status = st)
            assertEquals(OcrAutoPopPolicy.ExistingAction.BLOCK_AUTO_POP, OcrAutoPopPolicy.resolveAction(terminal, isAuto = true))
            assertEquals(OcrAutoPopPolicy.ExistingAction.REPORT_ALREADY_RECORDED, OcrAutoPopPolicy.resolveAction(terminal, isAuto = false))
        }
        assertEquals(OcrAutoPopPolicy.ExistingAction.CREATE_AND_SHOW, OcrAutoPopPolicy.resolveAction(null, isAuto = true))

        val otherOrder = ex.copy(orderNo = "4200001234567890")
        val orderedRecord = first.copy(orderNo = "4200001234567890")
        assertNotNull(OcrAutoPopPolicy.findExisting(listOf(orderedRecord), otherOrder))
        assertNull(OcrAutoPopPolicy.findExisting(listOf(orderedRecord), ex.copy(merchant = "另一家商户", amountCents = 900L)))
    }

    @Test
    fun dbPostProcessFindsSyntheticTextBox() {
        val w = 96; val h = 64
        val map = FloatArray(w * h) { 0.05f }
        for (y in 20..34) for (x in 20..70) map[y * w + x] = 0.95f
        val boxes = DbPostProcessor.detect(map, w, h, 480, 320)
        assertTrue(boxes.isNotEmpty())
        assertTrue(boxes.first().l <= 110 && boxes.first().r >= 340)
    }

    @Test
    fun lowConfidenceOrConflictForcesConfirmEvenWhenDirectSubmitEnabled() {
        assertTrue(OcrRecordGate.mustForceConfirm(0.5f, false))
        assertTrue(OcrRecordGate.mustForceConfirm(0.95f, true))
        assertTrue(!OcrRecordGate.mustForceConfirm(0.95f, false))
        assertTrue(OcrRecordGate.mustForceConfirm(0.79f, false))
    }

    @Test
    fun imageHashDedupAndAutoThrottlePreventRepeatedCapture() {
        val dedup = OcrImageHashDedup(cooldownMs = 20_000L)
        assertFalse(dedup.shouldSkipImage("abc", 1_000L))
        assertTrue(dedup.shouldSkipImage("abc", 5_000L))
        assertFalse(dedup.shouldSkipImage("abc", 25_000L))
        val fixedStart = OcrImageHashDedup(cooldownMs = 20_000L)
        assertFalse(fixedStart.shouldSkipImage("img", 0L))
        assertTrue(fixedStart.shouldSkipImage("img", 18_000L))
        assertFalse(fixedStart.shouldSkipImage("img", 21_000L))

        val throttle = AutoOcrThrottle(perWindowCooldownMs = 15_000L, globalIntervalMs = 4_000L)
        assertTrue(throttle.allow("w1", 100_000L))
        assertFalse(throttle.allow("w2", 102_000L))
        assertFalse(throttle.allow("w1", 110_000L))
        assertTrue(throttle.allow("w2", 110_000L))
    }

    @Test
    fun wechatDetailOcrWithCompactDateMergedLabelsAndWrappedOrder() {
        fun s(text: String, l: Int, t: Int, r: Int, b: Int, conf: Float = 1.0f) = OcrSpan(text, conf, l, t, r, b)
        val spans = listOf(
            s("测试收款人", 342, 390, 573, 452),
            s("留言", 1170, 398, 1348, 446),
            s("主页", 56, 694, 178, 750),
            s("交易详情", 1152, 698, 1383, 746),
            s("-5.00", 585, 979, 855, 1052),
            s("扫二维码付款-给测试收款人", 428, 1116, 1009, 1155),
            s("当前状态", 119, 1393, 336, 1439),
            s("支付成功", 444, 1397, 655, 1437),
            s("收款方备注二维码收款", 121, 1499, 714, 1545, 0.96f),
            s("支付方式", 119, 1605, 334, 1651),
            s("测试银行储蓄卡(1234)", 448, 1609, 956, 1645, 0.98f),
            s("支付时间", 121, 1713, 330, 1753),
            s("2026年12月28日08:34:42", 450, 1715, 1070, 1751, 0.99f),
            s("交易单号", 117, 1815, 332, 1861),
            s("1000100000202612280000000001", 446, 1821, 1316, 1855, 0.98f),
            s("23", 438, 1892, 512, 1938),
            s("交易服务", 117, 2206, 332, 2252),
        )
        val nowMillis = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026-12-30 14:10:00", 0L)!!
        val ex = OcrBillParser.parseWeChat(spans, nowMillis, roiHeightPx = 2464)
        assertNotNull(ex)
        ex!!
        assertEquals(500L, ex.amountCents)
        assertEquals("测试收款人", ex.merchant)
        assertEquals("测试银行储蓄卡(1234)", ex.payMethod)
        assertEquals("100010000020261228000000000123", ex.orderNo)
        val expectedTime = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026-12-28 08:34:42", nowMillis)
        assertEquals(expectedTime, ex.timeMillis)
        assertNotEquals(nowMillis, ex.timeMillis)
        assertFalse(OcrRecordGate.mustForceConfirm(ex.confidence, ex.hasConflict))
    }

    @Test
    fun pageTimeAcceptsChineseAndSlashFormatsWithoutSpace() {
        val base = 1_800_000_000_000L
        val a = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026年1月5日 09:05:03", base)
        val b = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026年1月5日09:05:03", base)
        val c = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026/1/5 09:05", base)
        val d = com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026-01-05 09:05:03", base)
        assertNotNull(a)
        assertEquals(a, b)
        assertEquals(a, d)
        assertNotNull(c)
        assertNull(com.qianjiassistant.app.core.TimeFormats.parsePageTime("2026年13月40日 99:99:99", base))
    }
}
