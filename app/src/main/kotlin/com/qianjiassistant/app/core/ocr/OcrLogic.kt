package com.qianjiassistant.app.core.ocr

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillTriggerValidator
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.Dedup
import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.core.PaymentFields
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.TimeFormats
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class OcrSpan(
    val text: String,
    val confidence: Float,
    val l: Int,
    val t: Int,
    val r: Int,
    val b: Int,
) {
    val w: Int get() = r - l
    val h: Int get() = b - t
    val cx: Int get() = (l + r) / 2
    val cy: Int get() = (t + b) / 2
    val cleanText: String get() = text.trim()

    fun verticalOverlap(other: OcrSpan): Float {
        val ov = min(b, other.b) - max(t, other.t)
        return if (ov <= 0) 0f else ov.toFloat() / min(h, other.h).coerceAtLeast(1)
    }
}

data class OcrBillExtraction(
    val amountCents: Long,
    val merchant: String,
    val payMethod: String?,
    val orderNo: String?,
    val timeMillis: Long?,
    val confidence: Float,
    val amountConfidence: Float,
    val merchantConfidence: Float,
    val hasConflict: Boolean,
    val conflictNote: String?,
    val pageConfirmed: Boolean,
)

object CtcDecoder {
    fun decode(
        probs: FloatArray,
        batchIndex: Int,
        timeSteps: Int,
        numClasses: Int,
        characters: List<String>,
        validTimeSteps: Int = timeSteps,
    ): Pair<String, Float> {
        val chars = StringBuilder()
        val confs = ArrayList<Float>()
        var prevIdx = -1
        val base = batchIndex * timeSteps * numClasses
        val steps = validTimeSteps.coerceIn(0, timeSteps)
        for (t in 0 until steps) {
            val rowOffset = base + t * numClasses
            var bestIdx = 0
            var bestVal = probs[rowOffset]
            for (c in 1 until numClasses) {
                val v = probs[rowOffset + c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
            }
            if (bestIdx != prevIdx && bestIdx != 0 && bestIdx < characters.size) {
                chars.append(characters[bestIdx])
                confs.add(bestVal.coerceIn(0f, 1f))
            }
            prevIdx = bestIdx
        }
        val conf = if (confs.isEmpty()) 0f else confs.average().toFloat()
        return chars.toString() to conf
    }
}

object ImageQualityGuard {
    fun isBlackOrBlankGraySamples(samples: IntArray, minMeanLuma: Int = 5, minStdDev: Double = 5.0): Boolean {
        if (samples.isEmpty()) return true
        val mean = samples.average()
        val variance = samples.sumOf { (it - mean) * (it - mean) } / samples.size
        val std = kotlin.math.sqrt(variance)
        return mean < minMeanLuma || std < minStdDev
    }
}

object OcrPreprocess {
    fun detTargetSize(srcW: Int, srcH: Int, limitMinSide: Int = 736, maxLongSide: Int = 1280): Pair<Int, Int> {
        var ratio = if (min(srcW, srcH) < limitMinSide) limitMinSide.toFloat() / min(srcW, srcH) else 1.0f
        if (max(srcW, srcH) * ratio > maxLongSide) ratio = maxLongSide.toFloat() / max(srcW, srcH)
        val rw = (((srcW * ratio).toInt() + 16) / 32) * 32
        val rh = (((srcH * ratio).toInt() + 16) / 32) * 32
        return Pair(rw.coerceAtLeast(32), rh.coerceAtLeast(32))
    }

    fun recWidthSize(lineW: Int, lineH: Int, baseW: Int = 320, baseH: Int = 48): Pair<Int, Int> {
        val ratio = lineW.toFloat() / lineH.coerceAtLeast(1)
        val maxRatio = max(baseW.toFloat() / baseH, ratio)
        val imgW = (baseH * maxRatio).toInt().coerceAtLeast(baseW)
        val resizedW = min(imgW, ceil(baseH * ratio).toInt().coerceAtLeast(1))
        return Pair(imgW, resizedW)
    }
}

object DbPostProcessor {
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int, val score: Float)

    fun detect(
        probs: FloatArray,
        mapW: Int,
        mapH: Int,
        srcW: Int,
        srcH: Int,
        mergeHorizontal: Boolean = false,
        maxBoxes: Int = 180,
    ): List<Box> {
        val total = mapW * mapH
        if (probs.size < total) return emptyList()
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val rawBoxes = ArrayList<Box>()
        for (start in 0 until total) {
            if (visited[start] || probs[start] <= 0.3f) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = start % mapW
            var maxX = minX
            var minY = start / mapW
            var maxY = minY
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % mapW
                val cy = cur / mapW
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx in 0 until mapW && ny in 0 until mapH) {
                            val ni = ny * mapW + nx
                            if (!visited[ni] && probs[ni] > 0.3f) {
                                visited[ni] = true
                                queue[tail++] = ni
                            }
                        }
                    }
                }
            }
            val w = maxX - minX + 1
            val h = maxY - minY + 1
            if (w < 3 || h < 4) continue
            var sum = 0f
            var cnt = 0
            for (y in minY..maxY) {
                for (x in minX..maxX) {
                    sum += probs[y * mapW + x]
                    cnt++
                }
            }
            val score = sum / cnt.coerceAtLeast(1)
            if (score < 0.5f) continue
            val d = ((w * h * 1.5f) / (2 * (w + h)).coerceAtLeast(1)).toInt().coerceAtLeast(1)
            val vPad: Int
            val hPad: Int
            if (mergeHorizontal) {
                vPad = (d * 0.45f).toInt() + 1
                hPad = d
            } else {
                // 0.3 阈值连通域只是笔画内核，垂直方向需补足上下笔锋外扩，避免裁掉字顶字底。
                vPad = maxOf((h * 0.36f).toInt(), (d * 0.62f).toInt(), 3)
                hPad = (d * 0.8f).toInt().coerceAtLeast(2)
            }
            val el = (minX - hPad).coerceAtLeast(0)
            val er = (maxX + 1 + hPad).coerceAtMost(mapW)
            val et = (minY - vPad).coerceAtLeast(0)
            val eb = (maxY + 1 + vPad).coerceAtMost(mapH)
            // 概率图覆盖的就是 det 缩放图，直接按 map->src 线性比例映射回输入原图坐标。
            val sx = srcW.toFloat() / mapW
            val sy = srcH.toFloat() / mapH
            rawBoxes.add(Box((el * sx).toInt().coerceAtLeast(0), (et * sy).toInt().coerceAtLeast(0), (er * sx).toInt().coerceAtMost(srcW), (eb * sy).toInt().coerceAtMost(srcH), score))
        }
        val sorted = rawBoxes.sortedWith(compareBy({ it.t }, { it.l }))
        val kept = if (!mergeHorizontal) {
            sorted
        } else {
            val merged = ArrayList<Box>()
            for (b in sorted) {
                val last = merged.lastOrNull()
                if (last != null) {
                    val overlap = min(last.b, b.b) - max(last.t, b.t)
                    val minH = min(last.b - last.t, b.b - b.t).coerceAtLeast(1)
                    val gap = b.l - last.r
                    if (overlap > minH * 0.5f && gap >= -20 && gap < minH * 1.3f) {
                        merged[merged.lastIndex] = Box(min(last.l, b.l), min(last.t, b.t), max(last.r, b.r), max(last.b, b.b), (last.score + b.score) / 2f)
                        continue
                    }
                }
                merged.add(b)
            }
            merged
        }
        return kept.filter { (it.r - it.l) >= 12 && (it.b - it.t) >= 10 }.sortedWith(compareBy({ it.t }, { it.l })).take(maxBoxes.coerceAtLeast(1))
    }
}

object OcrBillParser {
    internal val labelWordsPublic: Set<String> get() = labelWords
    private val labelWords = setOf(
        "金额", "支付金额", "付款金额", "实付", "实付金额", "商品金额", "订单金额", "交易金额",
        "支付方式", "付款方式", "扣款方式", "商户", "商户名称", "商户全称", "商品说明", "商品名称",
        "收款方", "收款商户", "订单号", "商户单号", "交易单号", "订单编号", "支付时间", "付款时间", "交易时间",
        "微信支付", "支付宝", "账单详情", "交易详情", "详情", "主页", "留言", "交易服务", "对订单有疑惑", "发起群收款",
        "当前状态", "交易状态", "收款方备注", "查看账单", "查看详情", "完成", "返回", "收单机构", "清算机构",
        "支付奖励", "账单管理", "账单分类", "计入收支", "服务推荐", "领积分", "立即领取",
    )
    private val fieldLabels = (PaymentFields.TIME_LABELS + PaymentFields.BUSINESS_LABELS + PaymentFields.ORDER_LABELS +
        listOf("当前状态", "交易状态", "收款方备注", "收单机构", "清算机构")).toSet()
    private val promptLineRegex = Regex("""^(支付成功|付款成功|交易成功|转账成功|收款成功|微信支付|微信|支付宝|完成|支付完成|查看账单详情|商户详情)$""")
    private val rejectStatusRegex = Regex("""(转账成功|转账给|收款成功|已收款|退款成功|已退款|部分退款|信用卡还款成功|还款成功|零钱提现|提现成功|红包)""")
    private val amountTokenRegex = Regex("""^[¥￥]?\s*-?\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?\s*元?$|^[¥￥]?\s*\d+(?:\.\d{1,2})?\s*元?$""")

    fun isPromptOrLabel(text: String): Boolean {
        val t = text.trim()
        if (t in labelWords || promptLineRegex.matches(t)) return true
        if (t.endsWith("：") || t.endsWith(":")) return true
        if (t.startsWith("点击查看") || t.startsWith("立即领取") || t.startsWith("查看全部")) return true
        return false
    }

    fun filterMerchantText(text: String): String {
        var t = text.trim()
        t = t.replace(Regex("^(支付成功|付款成功|交易成功|微信支付|微信|商户名称|商户全称|商品说明|收款方)[:：\\s]*"), "").trim()
        return if (isPromptOrLabel(t) || promptLineRegex.matches(t) || t.isBlank()) "" else t
    }

    fun parseAmountCents(raw: String): Long? {
        val t = raw.trim()
        if (!amountTokenRegex.matches(t)) return null
        val clean = t.replace("¥", "").replace("￥", "").replace("元", "").replace(",", "").replace(" ", "").trim()
        if (clean.startsWith("-")) return null
        return try {
            val bd = BigDecimal(clean)
            if (bd.compareTo(BigDecimal.ZERO) <= 0 || bd.compareTo(BigDecimal(1000000)) > 0) return null
            bd.setScale(2, RoundingMode.UNNECESSARY).multiply(BigDecimal(100)).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    private fun looksLikeDateOrTime(t: String): Boolean =
        Regex("""\d{4}[-年/]\d{1,2}""").containsMatchIn(t) || Regex("""\d{1,2}:\d{2}""").containsMatchIn(t)

    private val detailAmountRegex = Regex("""^[¥￥]?\s*[-−]?\s*\d[\d,]*(?:\.\d{1,2})?\s*元?$""")

    private fun parseDetailAmountCents(raw: String): Long? {
        val t = raw.trim()
        if (!detailAmountRegex.matches(t)) return null
        val clean = t.replace("¥", "").replace("￥", "").replace("元", "").replace(",", "").replace(" ", "")
            .trimStart('-', '−').trim()
        return try {
            val bd = BigDecimal(clean).setScale(2, RoundingMode.UNNECESSARY)
            if (bd <= BigDecimal.ZERO || bd > BigDecimal(1_000_000)) null
            else bd.multiply(BigDecimal(100)).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    private fun hasListPageMarkers(clean: List<OcrSpan>): Boolean {
        val texts = clean.map { it.cleanText }
        val strongDetail = PaymentFields.hasStatusAndTimeLabels(texts)
        return clean.any { s ->
            PaymentFields.LIST_MARKERS.any { m ->
                (m != "全部账单" || !strongDetail) && s.cleanText.contains(m)
            }
        }
    }

    private fun parseWeChatDetail(clean: List<OcrSpan>, nowMillis: Long, roiHeightPx: Int): OcrBillExtraction? {
        // Never generate from bill lists during OCR.
        if (hasListPageMarkers(clean)) return null
        // 底部四 tab 主界面兜底（防盖在主界面上的弹窗或主页误解析）
        val fourTabs = listOf("微信", "通讯录", "发现", "我").all { tab -> clean.any { it.cleanText == tab && it.cy > roiHeightPx * 0.6f } }
        if (fourTabs) return null
        if (clean.any { s -> s.cleanText.contains("红包") || s.cleanText.contains("转账成功") || s.cleanText.contains("信用卡还款") || s.cleanText.contains("提现") }) return null

        val timeRaw = findValueNearLabel(clean, PaymentFields.TIME_LABELS)
        val realTime = PaymentFields.parseRealTransactionTime(timeRaw, nowMillis) ?: return null
        val hasTerminal = clean.any { s -> PaymentFields.TERMINAL_STATUSES.contains(s.cleanText) } ||
            findValueNearLabel(clean, listOf("交易状态", "当前状态"))?.let { v -> PaymentFields.TERMINAL_STATUSES.any { v.contains(it) } } == true
        if (!hasTerminal) return null
        val hasBusiness = clean.any { s -> PaymentFields.BUSINESS_LABELS.any { b ->
            s.cleanText == b || s.cleanText.startsWith("$b：") || s.cleanText.startsWith("$b:") ||
                (b.length >= 3 && s.cleanText.startsWith(b) && s.cleanText.length > b.length)
        } }
        if (!hasBusiness) return null

        val firstTimeLabel = clean.firstOrNull { s -> PaymentFields.TIME_LABELS.any { s.cleanText.startsWith(it) } }
        val medianH = clean.map { it.h }.sorted().let { it[it.size / 2] }.coerceAtLeast(20)
        data class Cand(val cents: Long, val score: Float, val span: OcrSpan)
        val candidates = ArrayList<Cand>()
        for (s in clean) {
            val txt = s.cleanText
            if (looksLikeDateOrTime(txt)) continue
            val cents = parseDetailAmountCents(txt) ?: continue
            if (!Money.isValidBillAmountCents(cents)) continue
            var score = s.confidence * 50f
            if (txt.contains("¥") || txt.contains("￥") || txt.endsWith("元")) score += 20f
            else if (!txt.contains('.') && !txt.contains('-') && !txt.contains('−')) score -= 12f
            if (s.h > medianH * 1.3f) score += 25f
            if (firstTimeLabel == null || s.b < firstTimeLabel.t) score += 20f else score -= 15f
            candidates.add(Cand(cents, score, s))
        }
        candidates.sortByDescending { it.score }
        val best = candidates.firstOrNull() ?: return null
        val rival = candidates.drop(1).firstOrNull { it.cents != best.cents && it.score > best.score - 22f }

        val merchantLabels = listOf("商户全称", "商户名称", "收款商户", "商品说明")
        val labelMerchant = findValueNearLabel(clean, merchantLabels)?.let { filterMerchantText(it) }?.takeIf { it.isNotBlank() }
        val subtitlePayee = clean.firstNotNullOfOrNull { s ->
            if (abs(s.t - best.span.b) >= 220) return@firstNotNullOfOrNull null
            val m = Regex("""付款\s*[-—–]\s*给\s*(\S.{0,28})""").find(s.cleanText) ?: Regex("""付款给(\S.{0,28})""").find(s.cleanText)
            m?.groupValues?.get(1)?.trim('：', ':', '，', ',', '。')?.takeIf { it.length in 1..30 }
        }
        val aboveAmountMerchant = clean.filter { s ->
            s !== best.span && s.t > 40 && s.b <= best.span.t - 8 && best.span.t - s.b < 700 &&
                s.cleanText.length in 2..40 && !isPromptOrLabel(s.cleanText) && filterMerchantText(s.cleanText).isNotBlank() &&
                !looksLikeDateOrTime(s.cleanText) && !Regex("""^\d+$""").matches(s.cleanText)
        }.maxByOrNull { it.b }?.let { filterMerchantText(it.cleanText) }
        val merchant = labelMerchant ?: subtitlePayee ?: aboveAmountMerchant ?: ""
        val mSpan = clean.firstOrNull { it.cleanText == merchant } ?: best.span

        val orderRaw = findValueNearLabel(clean, PaymentFields.ORDER_LABELS)
        val orderValueSpan = orderRaw?.let { v -> clean.firstOrNull { it.cleanText == v || it.cleanText.startsWith(v) } }
        val wrappedTail = orderValueSpan?.let { vs ->
            clean.firstOrNull { c ->
                c !== vs && c.t - vs.b in 0..50 && abs(c.l - vs.l) < 50 &&
                    Regex("""[A-Za-z0-9]{1,10}""").matches(c.cleanText)
            }?.cleanText
        }
        val fullOrderRaw = if (orderRaw != null && wrappedTail != null) orderRaw + wrappedTail else orderRaw
        val orderNo = PaymentFields.sanitizeOrderNo(fullOrderRaw)
        val payMethod = findValueNearLabel(clean, listOf("支付方式", "付款方式", "扣款方式"))?.takeIf { it.length in 1..30 }

        val expenseStatusOk = clean.any { s -> BillTriggerValidator.EXPENSE_SUCCESS_STATUSES.contains(s.cleanText.trim()) } ||
            findValueNearLabel(clean, listOf("交易状态", "当前状态"))?.let { v -> BillTriggerValidator.EXPENSE_SUCCESS_STATUSES.any { st -> v.contains(st) } } == true
        val invalid = BillTriggerValidator.validate(
            BillTriggerValidator.Candidate(
                source = "微信",
                scene = BillTriggerValidator.Scene.BILL_DETAIL,
                amountCents = best.cents,
                merchant = merchant,
                payMethod = payMethod,
                orderNo = orderNo,
                explicitTimeMillis = realTime,
                hasStandaloneBanner = clean.any { BillTriggerValidator.isStandaloneSuccessBanner(it.cleanText) },
                hasExpenseStatus = expenseStatusOk,
                hasNonExpenseScene = BillTriggerValidator.hasNonExpenseStatusText(clean.map { it.cleanText }) ||
                    BillTriggerValidator.hasNonExpenseHeaderText(clean.take(8).map { it.cleanText }),
                hasListMarker = false,
                hasBusinessLabel = BillTriggerValidator.hasExplicitBusinessLabel(clean.map { it.cleanText }),
            )
        )
        if (invalid != null) return null

        val notes = ArrayList<String>()
        if (rival != null) notes.add("OCR 详情页检出多个金额候选（¥${Money.centsToString(best.cents)} 与 ¥${Money.centsToString(rival.cents)}）")
        val overallConf = minOf(best.span.confidence, if (merchant.isBlank()) 0.5f else mSpan.confidence)

        return OcrBillExtraction(
            amountCents = best.cents,
            merchant = merchant.ifBlank { "待核对商户" },
            payMethod = payMethod,
            orderNo = orderNo,
            timeMillis = realTime,
            confidence = overallConf,
            amountConfidence = best.span.confidence,
            merchantConfidence = mSpan.confidence,
            hasConflict = notes.isNotEmpty(),
            conflictNote = notes.joinToString("；").ifBlank { null },
            pageConfirmed = true,
        )
    }

    fun parseWeChat(lines: List<OcrSpan>, nowMillis: Long, roiHeightPx: Int = 2000): OcrBillExtraction? {
        val clean = lines.filter { it.cleanText.isNotEmpty() }.sortedWith(compareBy({ it.t }, { it.l }))
        if (clean.isEmpty()) return null
        if (clean.any { s -> s.cleanText.contains("可按住 转文字") || s.cleanText.contains("可按住转文字") || s.cleanText.contains("按住说话") }) return null
        val isDetailTitle = clean.take(24).any { s ->
            s.t < roiHeightPx * 0.25f && PaymentFields.DETAIL_TITLES.any { d -> s.cleanText.contains(d) }
        } || (clean.any { s -> s.cleanText == "当前状态" || s.cleanText == "交易状态" } &&
            clean.any { s -> PaymentFields.TIME_LABELS.any { lab -> s.cleanText == lab || s.cleanText.startsWith("$lab：") || s.cleanText.startsWith("$lab:") } })
        if (isDetailTitle) return parseWeChatDetail(clean, nowMillis, roiHeightPx)
        if (hasListPageMarkers(clean)) return null
        val topLines = clean.filter { it.t < roiHeightPx * 0.45f }

        val hasBanner = topLines.any { s -> isStandaloneBanner(s.cleanText) }
        val nonExpense = topLines.any { s ->
            val t = s.cleanText
            rejectStatusRegex.containsMatchIn(t) && !labelWords.contains(t)
        }
        val pageConfirmed = hasBanner && !nonExpense
        if (!pageConfirmed) return null

        val labelAmounts = listOf("支付金额", "付款金额", "实付金额", "金额", "交易金额")
        data class Cand(val cents: Long, val score: Float, val span: OcrSpan)
        val candidates = ArrayList<Cand>()

        for (s in clean) {
            val txt = s.cleanText
            if (looksLikeDateOrTime(txt)) continue
            val direct = parseAmountCents(txt)
            val inlineLabelValue = labelAmounts.firstNotNullOfOrNull { lab ->
                if (txt.startsWith(lab)) parseAmountCents(txt.removePrefix(lab)) else null
            }
            val cents = direct ?: inlineLabelValue
            if (cents == null || !Money.isValidBillAmountCents(cents)) continue
            val hasYuanSymbol = txt.contains("¥") || txt.contains("￥") || txt.endsWith("元")
            var score = s.confidence * 50f
            if (hasYuanSymbol) score += 30f
            val medianH = clean.map { it.h }.sorted().let { it[it.size / 2] }.coerceAtLeast(20)
            if (s.h > medianH * 1.35f) score += 25f
            if (s.t < roiHeightPx * 0.45f) score += 15f else score -= 10f
            val nearAmountLabel = clean.any { l ->
                labelAmounts.any { l.cleanText.startsWith(it) } &&
                    ((l.verticalOverlap(s) > 0.4f && s.l >= l.r - 30 && s.l - l.r < 240) || (l.t < s.t && s.t - l.b < 80 && abs(l.cx - s.cx) < 260))
            }
            if (nearAmountLabel) score += 25f
            candidates.add(Cand(cents, score, s))
        }

        candidates.sortByDescending { it.score }
        val best = candidates.firstOrNull() ?: return null
        val rival = candidates.drop(1).firstOrNull { it.cents != best.cents && it.score > best.score - 28f }
        val hasAmountConflict = rival != null

        val timeRaw = findValueNearLabel(clean, listOf("支付时间", "付款时间", "交易时间"))
        val timeMillis = timeRaw?.let { PaymentFields.parseRealTransactionTime(it, nowMillis) }
        val payMethod = findValueNearLabel(clean, listOf("支付方式", "付款方式", "扣款方式"))?.let { if (it.length in 1..30) it else null }
        val orderRaw = findValueNearLabel(clean, listOf("商户单号", "订单号", "交易单号", "商户订单号"))
        val orderNo = PaymentFields.sanitizeOrderNo(orderRaw?.filter { !it.isWhitespace() })

        val merchantResult = extractMerchant(clean, best.span, roiHeightPx)
        val invalid = BillTriggerValidator.validate(
            BillTriggerValidator.Candidate(
                source = "微信",
                scene = BillTriggerValidator.Scene.PAY_SUCCESS,
                amountCents = best.cents,
                merchant = merchantResult.first,
                payMethod = payMethod,
                orderNo = orderNo,
                explicitTimeMillis = timeMillis,
                hasStandaloneBanner = true,
                hasExpenseStatus = topLines.any { s -> BillTriggerValidator.EXPENSE_SUCCESS_STATUSES.any { st -> s.cleanText.trim() == st } },
                hasNonExpenseScene = BillTriggerValidator.hasNonExpenseStatusText(topLines.map { it.cleanText }),
                hasListMarker = false,
                hasBusinessLabel = BillTriggerValidator.hasExplicitBusinessLabel(clean.map { it.cleanText }),
            )
        )
        if (invalid != null) return null
        val overallConf = minOf(best.span.confidence, merchantResult.second)
        val conflictNotes = ArrayList<String>()
        if (hasAmountConflict && rival != null) conflictNotes.add("OCR 检出多个金额候选（¥${Money.centsToString(best.cents)} 与 ¥${Money.centsToString(rival.cents)}）")

        return OcrBillExtraction(
            amountCents = best.cents,
            merchant = merchantResult.first,
            payMethod = payMethod,
            orderNo = orderNo,
            timeMillis = timeMillis,
            confidence = overallConf,
            amountConfidence = best.span.confidence,
            merchantConfidence = merchantResult.second,
            hasConflict = conflictNotes.isNotEmpty(),
            conflictNote = conflictNotes.joinToString("；").ifBlank { null },
            pageConfirmed = true,
        )
    }

    private fun isFieldLabelText(t: String): Boolean =
        fieldLabels.any { lab -> t == lab || t.startsWith("$lab：") || t.startsWith("$lab:") || (lab.length >= 3 && t.startsWith(lab)) }

    private fun findValueNearLabel(lines: List<OcrSpan>, labels: List<String>): String? {
        for (lab in labels) {
            val labelSpan = lines.firstOrNull {
                it.cleanText == lab || it.cleanText.startsWith("$lab：") || it.cleanText.startsWith("$lab:") ||
                    (lab.length >= 3 && it.cleanText.startsWith(lab) && it.cleanText.length > lab.length)
            } ?: continue
            val inline = labelSpan.cleanText.removePrefix(lab).trim('：', ':', ' ').trim()
            if (inline.isNotEmpty()) return inline
            val rowVals = lines.filter {
                it !== labelSpan && it.cleanText.isNotEmpty() && !isFieldLabelText(it.cleanText) &&
                    it.verticalOverlap(labelSpan) > 0.4f && it.l >= labelSpan.r - 20 && it.l - labelSpan.r < 600
            }
            val rowBest = rowVals.minByOrNull { (it.l - labelSpan.r).coerceAtLeast(0) }
            if (rowBest != null) return rowBest.cleanText
            val nextBelow = lines.filter {
                it !== labelSpan && it.cleanText.isNotEmpty() && !isFieldLabelText(it.cleanText) && !isPromptOrLabel(it.cleanText) &&
                    it.t >= labelSpan.b - 10 && it.t - labelSpan.b < 80 && abs(it.l - labelSpan.l) < 80
            }.minByOrNull { it.t }
            if (nextBelow != null) return nextBelow.cleanText
        }
        return null
    }

    private fun isStandaloneBanner(text: String): Boolean {
        val t = text.trim().trimEnd('！', '!', '。').trim()
        return t == "支付成功" || t == "付款成功" || t == "微信支付成功"
    }

    private fun extractMerchant(lines: List<OcrSpan>, amountSpan: OcrSpan, roiHeightPx: Int): Pair<String, Float> {
        val labels = listOf("商品说明", "商户全称", "商户名称", "商品名称", "商户", "收款商户")
        val afterLabel = findValueNearLabel(lines, labels)
        if (afterLabel != null) {
            val cleanM = filterMerchantText(afterLabel)
            val srcSpan = lines.firstOrNull { it.cleanText == afterLabel }
            if (cleanM.isNotBlank() && cleanM != afterLabel) return Pair(cleanM, srcSpan?.confidence ?: 0.8f)
        }

        val promptCandidates = lines.filter { s ->
            val t = filterMerchantText(s.cleanText)
            t.isNotBlank() &&
                t.length in 2..40 &&
                parseAmountCents(t) == null &&
                !looksLikeDateOrTime(t) &&
                !t.contains("单号") && !t.contains("订单号") &&
                !labelWords.contains(t) &&
                s.t < roiHeightPx * 0.55f
        }
        val bannerBottom = lines.filter { isStandaloneBanner(it.cleanText) }.maxOfOrNull { it.b } ?: 0

        val aboveAmount = promptCandidates.filter { it.b <= amountSpan.t + 16 && it.t > bannerBottom - 10 && amountSpan.t - it.b < 320 }
            .maxByOrNull { it.b }
        if (aboveAmount != null) return Pair(filterMerchantText(aboveAmount.cleanText), aboveAmount.confidence)

        val belowBanner = promptCandidates.filter { it.t >= bannerBottom - 8 && it.t < bannerBottom + 320 && it !== amountSpan }
            .minByOrNull { it.t }
        if (belowBanner != null) return Pair(filterMerchantText(belowBanner.cleanText), belowBanner.confidence)

        return Pair("", 0f)
    }
}


object OcrAutoPopPolicy {
    enum class ExistingAction { CREATE_AND_SHOW, REOPEN_PENDING, BLOCK_AUTO_POP, REPORT_ALREADY_RECORDED }

    fun anchoredTimeMillis(explicitTimeMillis: Long?, existing: BillRecord?, nowMillis: Long): Long =
        explicitTimeMillis ?: existing?.timeMillis ?: nowMillis

    fun dedupKey(ex: OcrBillExtraction, existing: BillRecord?, nowMillis: Long): String {
        val t = anchoredTimeMillis(ex.timeMillis, existing, nowMillis)
        return Dedup.key("微信", BillType.EXPENSE, ex.amountCents, ex.merchant, t, ex.orderNo, hasExplicitTime = true)
    }

    fun findExisting(records: List<BillRecord>, ex: OcrBillExtraction): BillRecord? {
        val cleanOrder = ex.orderNo?.trim().orEmpty()
        if (cleanOrder.isNotEmpty()) {
            records.firstOrNull { it.source == "微信" && it.orderNo == cleanOrder }?.let { return it }
        }
        return records.firstOrNull {
            it.source == "微信" && it.type == BillType.EXPENSE &&
                it.amountCents == ex.amountCents && it.merchant.trim() == ex.merchant.trim() &&
                (cleanOrder.isEmpty() || it.orderNo.isNullOrBlank())
        }
    }

    fun resolveAction(existing: BillRecord?, isAuto: Boolean): ExistingAction = when {
        existing == null -> ExistingAction.CREATE_AND_SHOW
        isAuto -> ExistingAction.BLOCK_AUTO_POP
        existing.status == RecordStatus.PENDING -> ExistingAction.REOPEN_PENDING
        else -> ExistingAction.REPORT_ALREADY_RECORDED
    }
}

object OcrRecordGate {
    const val DEFAULT_CONF_THRESHOLD: Float = 0.80f

    fun mustForceConfirm(confidence: Float, hasConflict: Boolean, threshold: Float = DEFAULT_CONF_THRESHOLD): Boolean =
        confidence < threshold || hasConflict
}

class OcrImageHashDedup(private val maxEntries: Int = 32, private val cooldownMs: Long = 20_000L) {
    private val lastSeen = LinkedHashMap<String, Long>()

    fun shouldSkipImage(imageHash: String, nowMillis: Long): Boolean {
        val prev = lastSeen[imageHash]
        if (prev != null && (nowMillis - prev) in 0 until cooldownMs) return true
        lastSeen[imageHash] = nowMillis
        while (lastSeen.size > maxEntries) {
            val first = lastSeen.keys.first()
            lastSeen.remove(first)
        }
        return false
    }

    fun clear() = lastSeen.clear()
}

class AutoOcrThrottle(private val perWindowCooldownMs: Long = 15_000L, private val globalIntervalMs: Long = 4_000L) {
    private var lastGlobalAt: Long? = null
    private val perWindow = HashMap<String, Long>()

    fun allow(windowKey: String, nowMillis: Long): Boolean {
        val lastGlobal = lastGlobalAt
        if (lastGlobal != null && nowMillis - lastGlobal < globalIntervalMs) return false
        val lastForWindow = perWindow[windowKey]
        if (lastForWindow != null && nowMillis - lastForWindow < perWindowCooldownMs) return false
        lastGlobalAt = nowMillis
        perWindow[windowKey] = nowMillis
        if (perWindow.size > 32) {
            val firstKey = perWindow.keys.firstOrNull()
            if (firstKey != null) perWindow.remove(firstKey)
        }
        return true
    }

    fun resetWindow(key: String) {
        perWindow.remove(key)
    }

    fun clear() {
        perWindow.clear()
        lastGlobalAt = null
    }
}

object ImageHash {
    fun fromGraySamples(samples16x12: IntArray): String {
        if (samples16x12.size < 192) return "empty"
        val mean = samples16x12.average()
        val bits = StringBuilder(48)
        for (i in 0 until 48) {
            val bit = if (samples16x12[i] >= mean) "1" else "0"
            bits.append(bit)
        }
        val n = bits.toString().toLong(2)
        return java.lang.Long.toHexString(n)
    }
}
