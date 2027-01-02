package com.qianjiassistant.app

import com.qianjiassistant.app.core.ocr.CtcDecoder
import com.qianjiassistant.app.core.ocr.DbPostProcessor
import com.qianjiassistant.app.core.ocr.OcrPreprocess
import org.junit.Assert.*
import org.junit.Test

class OcrTuningUnitTest {
    @Test
    fun horizontalNeighborBoxesNotMergedByDefault() {
        // map 200x80 -> src 400x160 (scale 2x). Two same-row blobs separated by ~10 map px (>1.5x glyph h in map is also checked separately).
        val w = 200
        val h = 80
        val map = FloatArray(w * h) { 0.05f }
        for (y in 20..29) {
            for (x in 20..45) map[y * w + x] = 0.95f
            for (x in 55..80) map[y * w + x] = 0.95f
        }
        val defaultBoxes = DbPostProcessor.detect(map, w, h, 400, 160)
        assertEquals(2, defaultBoxes.size)
        assertTrue(defaultBoxes[0].l < defaultBoxes[1].l)

        val legacyMerged = DbPostProcessor.detect(map, w, h, 400, 160, mergeHorizontal = true, maxBoxes = 48)
        assertEquals(1, legacyMerged.size)

        // 间距大于 1.5 倍字高的两个独立框同样保持 2 个 Box。
        val farMap = FloatArray(w * h) { 0.05f }
        for (y in 20..29) {
            for (x in 20..45) farMap[y * w + x] = 0.95f
            for (x in 80..105) farMap[y * w + x] = 0.95f
        }
        val farBoxes = DbPostProcessor.detect(farMap, w, h, 400, 160)
        assertEquals(2, farBoxes.size)
        assertTrue(farBoxes[0].r < farBoxes[1].l)
    }

    @Test
    fun boxesBeyond48NotTruncatedByDefault() {
        val w = 600
        val h = 800
        val map = FloatArray(w * h) { 0.05f }
        var count = 0
        for (row in 0 until 10) {
            for (col in 0 until 6) {
                val x0 = 15 + col * 95
                val y0 = 15 + row * 75
                for (y in y0 until y0 + 6) {
                    for (x in x0 until x0 + 14) map[y * w + x] = 0.95f
                }
                count++
            }
        }
        assertEquals(60, count)
        val boxes = DbPostProcessor.detect(map, w, h, 1200, 1600)
        assertEquals(60, boxes.size)
        assertEquals(48, DbPostProcessor.detect(map, w, h, 1200, 1600, maxBoxes = 48).size)
    }

    @Test
    fun ctcValidTimeStepsSkipsPaddingAndMatchesUnpaddedDecode() {
        val chars = listOf("blank", "餐", "饮", "桌")
        val numClasses = chars.size
        val fullSteps = 10
        val validSteps = 5
        val unpadded = FloatArray(validSteps * numClasses)
        fun setStep(arr: FloatArray, t: Int, cls: Int) {
            for (c in 0 until numClasses) arr[t * numClasses + c] = if (c == cls) 0.9f else 0.1f / (numClasses - 1)
        }
        val seq = intArrayOf(1, 1, 0, 2, 0)
        for (t in 0 until validSteps) setStep(unpadded, t, seq[t])
        val padded = FloatArray(fullSteps * numClasses)
        for (t in 0 until validSteps) {
            System.arraycopy(unpadded, t * numClasses, padded, t * numClasses, numClasses)
        }
        // Padding area decodes to bogus "桌" characters when timeSteps are not bounded.
        for (t in validSteps until fullSteps) setStep(padded, t, 3)

        val (fromPadded, confPadded) = CtcDecoder.decode(padded, 0, fullSteps, numClasses, chars, validTimeSteps = validSteps)
        val (fromUnpadded, confUnpadded) = CtcDecoder.decode(unpadded, 0, validSteps, numClasses, chars)
        assertEquals("餐饮", fromUnpadded)
        assertEquals(fromUnpadded, fromPadded)
        assertEquals(confUnpadded, confPadded, 0.0001f)

        val unbounded = CtcDecoder.decode(padded, 0, fullSteps, numClasses, chars).first
        assertNotEquals(fromUnpadded, unbounded)
    }

    @Test
    fun detTargetSizeHighResKeepsWidthAndAligns32() {
        val (nw, nh) = OcrPreprocess.detTargetSize(1440, 3200, limitMinSide = 960, maxLongSide = 2240)
        assertEquals(0, nw % 32)
        assertEquals(0, nh % 32)
        assertTrue(nw in 960..1088)
        assertEquals(2240, nh)
    }

    @Test
    fun detTargetSizeLegacySmallBaselineCheck() {
        val (ow, oh) = OcrPreprocess.detTargetSize(1440, 3200, limitMinSide = 640, maxLongSide = 1024)
        assertEquals(1024, oh)
        assertTrue(ow < 500)
    }

    @Test
    fun ocrCurrencyQuestionMarkAndShopOcrVariantHandled() {
        val pddNodes = listOf(
            com.qianjiassistant.app.core.NodeSnapshot(text = "交易成功", left = 560, top = 100, right = 780, bottom = 135),
            com.qianjiassistant.app.core.NodeSnapshot(text = "金箍棒儿童玩具齐天大圣孙悟空毛绒非伸缩软棒", left = 420, top = 780, right = 1045, bottom = 820),
            com.qianjiassistant.app.core.NodeSnapshot(text = "先用后付实付：", left = 560, top = 1210, right = 853, bottom = 1244),
            com.qianjiassistant.app.core.NodeSnapshot(text = "?14.00", left = 979, top = 1210, right = 1115, bottom = 1244),
            com.qianjiassistant.app.core.NodeSnapshot(text = "订单号：202702029906788", left = 64, top = 1340, right = 598, bottom = 1372),
        )
        val out = com.qianjiassistant.app.core.shopping.OrderDetailEngine.parseNodes(
            com.qianjiassistant.app.core.shopping.ShoppingPlatform.PDD, pddNodes, 1000L, 3200,
        )
        assertTrue(out is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed)
        assertEquals(1400L, (out as com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed).candidate.amountCents)
    }
}
