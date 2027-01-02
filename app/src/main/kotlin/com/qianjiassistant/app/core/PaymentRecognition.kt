package com.qianjiassistant.app.core

import java.math.BigDecimal
import java.math.RoundingMode

enum class PaymentPageType { PAY_SUCCESS, BILL_DETAIL, BILL_LIST, NON_BILL }

data class RowCandidateContext(
    val source: String,
    val merchant: String,
    val amountCents: Long?,
    val boundsL: Int,
    val boundsT: Int,
    val boundsR: Int,
    val boundsB: Int,
    val orderNo: String?,
    val originWindowId: Int,
    val capturedAtMs: Long,
)

sealed class PageRecognition {
    data class Parsed(val payment: ParsedPayment, val pageType: PaymentPageType, val fingerprint: String) : PageRecognition()
    data object ListSilent : PageRecognition()
    data class Rejected(
        val reason: String,
        val prefillMerchant: String? = null,
        val prefillAmountCents: Long? = null,
        val pageType: PaymentPageType = PaymentPageType.BILL_DETAIL,
    ) : PageRecognition()
    data object NonBill : PageRecognition()
    data class SilentSkip(val reason: String) : PageRecognition()
}

object PaymentFields {
    val LIST_MARKERS = listOf(
        "全部账单", "月账单", "全部明细", "账单列表", "历史账单", "搜索交易记录", "筛选账单",
        "交易记录", "月度账单", "收支明细",
    )
    val LIST_VIEW_IDS = setOf("filter-item-ALL", "filter-item-EXPENDITURE", "filter-item-TRANSFER")
    val DETAIL_TITLES = setOf("账单详情", "交易详情", "账单明细")

    val TIME_LABELS = listOf("支付时间", "创建时间", "收款时间", "到账时间", "成交时间", "退款时间", "付款时间", "交易时间")

    val TERMINAL_STATUSES = listOf(
        "交易成功", "支付成功", "充值成功", "代付成功", "免密支付成功", "自动扣款成功",
        "等待确认收货", "等待发货", "等待对方确认收货", "还款成功", "收款成功",
        "已全额退款", "退款成功", "部分退款", "已退款", "领取中",
    )

    val BUSINESS_LABELS = listOf(
        "支付宝交易号", "商家订单号", "对方账户", "账单分类", "商品说明", "付款方式",
        "收款方全称", "商户全称", "账单详情", "交易流水号", "支付方式", "订单号", "交易单号", "商户单号",
    )

    val ORDER_LABELS = listOf(
        "支付宝交易号", "商家订单号", "交易单号", "商户单号", "订单号", "订单编号", "交易流水号",
    )

    private val knownLabels = (TIME_LABELS + BUSINESS_LABELS + ORDER_LABELS + listOf(
        "返回", "关闭", "完成", "详情", "账单详情", "账单管理", "标签", "备注", "更多", "计入收支", "开关",
        "支付奖励", "收单机构", "清算机构", "点击查看订单号", "对此订单有疑问", "AA收款", "查看往来记录",
        "立即领取", "请选择", "添加", "筛选", "搜索", "列表", "分析", "记账", "全部", "支出", "收入", "转账",
        "优惠", "立减", "减免", "优惠券", "合计", "实付",
    )).toSet()

    fun label(n: NodeSnapshot): String = n.text.trim().ifEmpty { n.desc.trim() }

    fun hasStatusAndTimeLabels(texts: List<String>): Boolean {
        val hasStatus = texts.any { t ->
            val s = t.trim()
            s == "当前状态" || s == "交易状态" || s.startsWith("当前状态：") || s.startsWith("当前状态:") ||
                s.startsWith("交易状态：") || s.startsWith("交易状态:")
        }
        val hasTime = TIME_LABELS.any { tl -> texts.any { it.trim() == tl || it.trim().startsWith("$tl：") || it.trim().startsWith("$tl:") } }
        return hasStatus && hasTime
    }

    fun isOrderPlaceholder(value: String): Boolean {
        val v = value.trim()
        if (v.any { ch -> ch in "点击查询退款扫码或后前请" }) return true
        return false
    }

    fun sanitizeOrderNo(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.filter { !it.isWhitespace() }.trim(':', '：')
        if (clean.length !in 8..64) return null
        if (isOrderPlaceholder(clean)) return null
        if (!Regex("^[A-Za-z0-9_\\-]+$").matches(clean)) return null
        if (clean.count { it.isDigit() } < 4) return null
        return clean
    }

    fun extractOrderNo(nodes: List<NodeSnapshot>): String? {
        for (label in ORDER_LABELS) {
            val raw = findFieldValue(nodes, listOf(label)) ?: continue
            sanitizeOrderNo(raw)?.let { return it }
        }
        return null
    }

    fun findRowLabelNode(nodes: List<NodeSnapshot>, labels: List<String>): NodeSnapshot? {
        for (lbl in labels) {
            val found = nodes.firstOrNull {
                val l = label(it)
                l == lbl || l == "$lbl：" || l == "$lbl:" || l.startsWith("$lbl：") || l.startsWith("$lbl:")
            }
            if (found != null) return found
        }
        return null
    }

    fun findFieldValue(nodes: List<NodeSnapshot>, labels: List<String>): String? {
        val nonEmpty = nodes.filter { label(it).isNotEmpty() }
        for (lbl in labels) {
            for (node in nonEmpty) {
                val text = label(node)
                if (text.startsWith("$lbl：") || text.startsWith("$lbl:")) {
                    val inline = text.substringAfter('：').takeIf { it != text } ?: text.substringAfter(':')
                    val clean = inline.trim()
                    if (clean.isNotEmpty()) return clean
                }
            }
            val labelNode = nonEmpty.firstOrNull {
                val l = label(it)
                l == lbl || l == "$lbl：" || l == "$lbl:"
            } ?: continue

            val lx1 = labelNode.left
            val lx2 = labelNode.right
            val ly = (labelNode.top + labelNode.bottom) / 2
            val lh = (labelNode.bottom - labelNode.top).coerceAtLeast(30)
            val candidates = nonEmpty.filter { n ->
                n !== labelNode &&
                    n.left >= lx2 - 12 &&
                    n.right > lx2 - 8 &&
                    n.bottom > n.top &&
                    kotlin.math.abs(((n.top + n.bottom) / 2) - ly) <= maxOf(40, lh) &&
                    label(n) !in knownLabels
            }
            val bestRow = candidates.minByOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - ly) * 4 + (it.left - lx2).coerceAtLeast(0) / 4 }
            if (bestRow != null) return label(bestRow).trim()

            val idx = nonEmpty.indexOf(labelNode)
            val after = nonEmpty.drop(idx + 1).take(6).firstOrNull {
                label(it) !in knownLabels && label(it) != lbl
            }
            if (after != null) return label(after).trim()
        }
        return null
    }

    fun isAmountLike(text: String): Boolean {
        val t = text.replace("¥", "").replace("￥", "").replace(" ", "").trim()
        // 限制整数位不超过 8 位或规范千分位，避免 20~32 位纯数字订单号被误计为金额 token。
        return Regex("""^[+\-−]?(?:\d{1,8}|\d{1,3}(?:,\d{3}){1,3})(?:\.\d{1,2})?$""").matches(t)
    }

    fun centsFromSignedAmount(text: String): Long? {
        val t = text.replace("¥", "").replace("￥", "").replace(",", "").replace("元", "").replace(" ", "")
            .trim().trimStart('-', '+', '−').trim()
        if (!Regex("""^\d+(\.\d{1,2})?$""").matches(t)) return null
        return try {
            BigDecimal(t).setScale(2, RoundingMode.UNNECESSARY).multiply(BigDecimal(100)).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun findDetailAmount(nodes: List<NodeSnapshot>): Pair<Long, Boolean>? {
        val nonEmpty = nodes.map { it to label(it) }.filter { it.second.isNotEmpty() }
        val labeled = findFieldValue(nodes, listOf("支付金额", "付款金额", "实付金额", "实付", "金额", "订单金额"))
        if (labeled != null) {
            val c = centsFromSignedAmount(labeled)
            if (c != null && Money.isValidBillAmountCents(c)) return c to (labeled.contains('-') || labeled.contains('−'))
        }
        val firstTimeTop = findRowLabelNode(nodes, TIME_LABELS)?.top ?: Int.MAX_VALUE
        val standalone = nonEmpty.filter { (_, t) ->
            val clean = t.replace("¥", "").replace("￥", "").replace(" ", "")
            isAmountLike(clean) && Money.isValidBillAmountCents(centsFromSignedAmount(clean) ?: 0)
        }
        val aboveFields = standalone.filter { (n, _) -> n.top > 0 && n.top < firstTimeTop - 10 && n.bottom - n.top >= 20 }
        val basePool = if (aboveFields.isNotEmpty()) aboveFields else standalone
        val explicitMoney = basePool.filter { (_, t) ->
            val s = t.trim()
            s.contains('¥') || s.contains('￥') || s.contains('-') || s.contains('−') || s.contains('.') || s.endsWith("元")
        }
        val pool = if (explicitMoney.isNotEmpty()) explicitMoney else basePool
        val best = pool.sortedBy { (n, _) -> if (n.bottom > n.top) n.top else Int.MAX_VALUE }.firstOrNull() ?: return null
        val cents = centsFromSignedAmount(best.second) ?: return null
        val isNegative = best.second.contains('-') || best.second.contains('−')
        return cents to isNegative
    }

    fun parseRealTransactionTime(raw: String?, nowMs: Long): Long? {
        if (raw.isNullOrBlank()) return null
        val v = raw.trim()
        // Must contain a concrete calendar date and HH:mm time; never fall back to relative/now time on detail pages.
        val dateOk = Regex("""^\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?""").containsMatchIn(v)
        val timeOk = Regex("""\d{1,2}:\d{2}""").containsMatchIn(v)
        if (!dateOk || !timeOk) return null
        return TimeFormats.parsePageTime(v, nowMs)
    }
}

private fun isOnScreenVisible(n: NodeSnapshot, screenW: Int, screenH: Int): Boolean =
    n.isVisibleToUser && !n.isPassword && n.right > n.left && n.bottom > n.top && n.left < screenW && n.right > 0 && n.top < screenH

object PaymentPageClassifier {
    fun classify(source: String, root: NodeSnapshot, isScrollEvent: Boolean = false): PaymentPageType {
        val screenW = if (root.right > root.left) root.right - root.left else 1440
        val screenH = if (root.bottom > root.top) root.bottom - root.top else 3200
        val nodes = root.flatten().filter { isOnScreenVisible(it, screenW, screenH) }
        val labels = nodes.map { PaymentFields.label(it) }.filter { it.isNotEmpty() }
        val textSet = labels.toSet()
        val viewIds = nodes.map { it.viewId }.filter { it.isNotEmpty() }.toSet()

        val strongDetailEvidence = PaymentFields.hasStatusAndTimeLabels(labels)
        val hasListMarker = textSet.any { t ->
            PaymentFields.LIST_MARKERS.any { m ->
                (m != "全部账单" || !strongDetailEvidence) && (t == m || t.startsWith(m))
            }
        } || (!strongDetailEvidence && viewIds.any { v -> PaymentFields.LIST_VIEW_IDS.any { m -> v.endsWith(m) } }) ||
            labels.contains("筛选") && labels.any { it.startsWith("2026年") || it.contains("年度总结") }

        val amountTokens = countIndependentAmountTokens(labels)
        val buttonRowsWithAmount = nodes.count { n ->
            (n.desc.contains("元") && n.desc.contains("，")) ||
                (n.viewId.matches(Regex("""^\d{20,32}$""")))
        }

        if ((hasListMarker && !strongDetailEvidence) || amountTokens >= 3 || buttonRowsWithAmount >= 2) return PaymentPageType.BILL_LIST

        val hasDetailTitle = textSet.any { t -> PaymentFields.DETAIL_TITLES.any { d -> t == d } }
        val hasTimeLabel = PaymentFields.TIME_LABELS.any { tl -> labels.any { it == tl || it.startsWith("$tl：") || it.startsWith("$tl:") } }
        val hasBusinessLabel = PaymentFields.BUSINESS_LABELS.any { bl -> labels.any { it == bl || it.startsWith("$bl：") || it.startsWith("$bl:") } }
        val hasPayBanner = labels.any { it == "支付成功" || it == "付款成功" }
        val hasTerminalLine = labels.any { l -> PaymentFields.TERMINAL_STATUSES.contains(l) }

        if (hasDetailTitle) return PaymentPageType.BILL_DETAIL
        if (hasTimeLabel && hasBusinessLabel) return PaymentPageType.BILL_DETAIL
        if (!hasPayBanner && hasBusinessLabel && hasTerminalLine && amountTokens == 1) return PaymentPageType.BILL_DETAIL
        if (isScrollEvent && !hasDetailTitle && !hasPayBanner) return PaymentPageType.BILL_LIST
        if (hasPayBanner) return PaymentPageType.PAY_SUCCESS
        if (amountTokens >= 2 && !hasPayBanner) return PaymentPageType.BILL_LIST
        return PaymentPageType.NON_BILL
    }

    private fun countIndependentAmountTokens(labels: List<String>): Int {
        var count = 0
        for (t in labels) {
            val s = t.trim()
            if (PaymentFields.isAmountLike(s)) {
                count++
            } else {
                // embedded row amount like "长川科技，-16.00元，，餐饮美食"
                val m = Regex("""[，,]\s*[+\-−]?\d[\d,]*\.\d{1,2}\s*元""").find(s)
                if (m != null) count++
            }
        }
        return count
    }
}

object RowCandidateParser {
    private val embeddedAmount = Regex("""[+\-−¥￥]?\s*\d[\d,]*(?:\.\d{1,2})?\s*元|[¥￥]\s*\d[\d,]*(?:\.\d{1,2})?""")

    fun fromRowNode(source: String, node: NodeSnapshot, windowId: Int, nowMs: Long): RowCandidateContext? {
        val combined = listOf(node.desc, node.text).firstOrNull { it.isNotBlank() }?.trim() ?: return null
        val parts = combined.split(Regex("""[，,]""")).map { it.trim() }.filter { it.isNotEmpty() }
        val rawMerchant = parts.firstOrNull { seg ->
            !seg.contains("元") && !Regex("""^\d{4}[-年]""").matches(seg) && seg.length in 2..60
        } ?: return null
        val amountCents = embeddedAmount.find(combined)?.let { PaymentFields.centsFromSignedAmount(it.value) }
            ?: PaymentFields.centsFromSignedAmount(rawMerchant).takeIf { rawMerchant.any { c -> c.isDigit() } && rawMerchant.startsWith("¥") }
        val viewIdClean = node.viewId.trim()
        val orderNo = viewIdClean.takeIf { it.matches(Regex("""^\d{16,32}$""")) } ?: PaymentFields.sanitizeOrderNo(viewIdClean)
        return RowCandidateContext(
            source = source,
            merchant = rawMerchant,
            amountCents = amountCents?.takeIf { it > 0 },
            boundsL = node.left,
            boundsT = node.top,
            boundsR = node.right,
            boundsB = node.bottom,
            orderNo = orderNo,
            originWindowId = windowId,
            capturedAtMs = nowMs,
        )
    }

    fun fromEventInfo(source: String, desc: String, text: String, boundsL: Int, boundsT: Int, boundsR: Int, boundsB: Int, windowId: Int, nowMs: Long): RowCandidateContext? {
        val snap = NodeSnapshot(text = text, desc = desc, left = boundsL, top = boundsT, right = boundsR, bottom = boundsB)
        return fromRowNode(source, snap, windowId, nowMs)
    }
}

object PaymentRecognitionEngine {

    private val nonExpenseWords = listOf("信用卡还款", "转账到", "转账给")
    private val incomeOnlyStatuses = setOf("收款成功")

    private val successLabelWords = setOf(
        "全部账单", "商品", "当前状态", "交易状态",
        "支付成功", "付款成功", "微信支付", "支付宝", "返回", "完成", "详情", "账单详情", "商家详情",
        "金额", "支付金额", "付款金额", "支付方式", "付款方式", "扣款方式", "商户", "商户全称", "商户名称",
        "收款方", "商品说明", "订单号", "商户单号", "交易单号", "交易号", "支付时间", "交易时间", "付款时间",
        "查看账单", "完成支付", "立即查看", "优惠券", "优惠", "立减", "减免", "实付", "合计",
    )

    fun merchantsCompatible(a: String, b: String): Boolean {
        val x = a.trim().replace(" ", "")
        val y = b.trim().replace(" ", "")
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y || x.contains(y) || y.contains(x)) return true
        if (x.length < 2 || y.length < 2) return false
        val shorter = if (x.length <= y.length) x else y
        val longer = if (x.length <= y.length) y else x
        val maxCommon = (0 until shorter.length).maxOf { start ->
            (start + 1..shorter.length).takeWhile { end -> longer.contains(shorter.substring(start, end)) }.lastOrNull()?.let { end -> end - start } ?: 0
        }
        return maxCommon.toFloat() / shorter.length >= 0.6f && maxCommon >= 2
    }

    fun analyze(
        source: String,
        root: NodeSnapshot,
        eventTimeMillis: Long,
        isScrollEvent: Boolean = false,
        candidate: RowCandidateContext? = null,
    ): PageRecognition {
        val pageType = PaymentPageClassifier.classify(source, root, isScrollEvent)
        val screenW = if (root.right > root.left) root.right - root.left else 1440
        val screenH = if (root.bottom > root.top) root.bottom - root.top else 3200
        val nodes = root.flatten().filter { isOnScreenVisible(it, screenW, screenH) && PaymentFields.label(it).isNotEmpty() }
        val texts = nodes.map { PaymentFields.label(it) }

        if (pageType == PaymentPageType.BILL_LIST) return PageRecognition.ListSilent
        if (pageType == PaymentPageType.NON_BILL) return PageRecognition.NonBill

        if (pageType == PaymentPageType.BILL_DETAIL) {
            return analyzeDetail(source, nodes, texts, eventTimeMillis, candidate)
        }

        val parsed = parseSuccessPage(source, nodes, texts, eventTimeMillis) ?: return PageRecognition.Rejected(
            "支付成功页字段不足，无法自动确认",
            pageType = PaymentPageType.PAY_SUCCESS,
        )
        return PageRecognition.Parsed(parsed, PaymentPageType.PAY_SUCCESS, fingerprintOf(parsed))
    }

    fun legacyParse(source: String, root: NodeSnapshot, eventTimeMillis: Long): ParsedPayment? {
        return (analyze(source, root, eventTimeMillis, isScrollEvent = false, candidate = null) as? PageRecognition.Parsed)?.payment
    }

    private fun analyzeDetail(
        source: String,
        nodes: List<NodeSnapshot>,
        texts: List<String>,
        nowMs: Long,
        candidate: RowCandidateContext?,
    ): PageRecognition {
        if (nonExpenseWords.any { w -> texts.any { w in it } }) {
            return PageRecognition.Rejected("非首版支出账单场景（红包/信用卡还款/转账）", pageType = PaymentPageType.BILL_DETAIL)
        }

        val timeRaw = PaymentFields.findFieldValue(nodes, PaymentFields.TIME_LABELS)
        val timeMillis = PaymentFields.parseRealTransactionTime(timeRaw, nowMs)
            ?: return PageRecognition.Rejected("账单详情缺少真实交易时间，已拒绝使用系统当前时间兜底")

        val statusFromLabel = nodes.firstOrNull { n ->
            val l = PaymentFields.label(n)
            PaymentFields.TERMINAL_STATUSES.any { st -> l == st } && l.length <= 20
        }?.let { PaymentFields.label(it).trim() }
        val statusFromRow = PaymentFields.findFieldValue(nodes, listOf("交易状态", "当前状态", "账单状态"))
            ?.trim()?.takeIf { v -> PaymentFields.TERMINAL_STATUSES.any { st -> v == st || v.startsWith(st) } }
            ?.let { v -> PaymentFields.TERMINAL_STATUSES.first { st -> v.startsWith(st) } }
        val status = statusFromLabel ?: statusFromRow
            ?: return PageRecognition.Rejected("账单详情缺少交易终态字段，未生成账单")

        val hasBusiness = PaymentFields.BUSINESS_LABELS.any { bl ->
            texts.any { it == bl || it.startsWith("$bl：") || it.startsWith("$bl:") }
        }
        if (!hasBusiness) return PageRecognition.Rejected("账单详情缺少账单业务字段")

        val amountPair = PaymentFields.findDetailAmount(nodes)
            ?: return PageRecognition.Rejected("账单详情未能提取有效金额")
        val (amountCents, isNegativeAmount) = amountPair
        if (!Money.isValidBillAmountCents(amountCents)) {
            return PageRecognition.Rejected("账单详情金额超出有效范围")
        }

        if (status in incomeOnlyStatuses && !isNegativeAmount) {
            return PageRecognition.Rejected("非支出类账单（收款/退款等），首版不作为支出记录")
        }

        val merchant = findDetailMerchant(nodes) ?: return PageRecognition.Rejected("账单详情未提取到商户名称")

        val validCandidate = candidate?.takeIf {
            it.source == source && (nowMs - it.capturedAtMs) in -10_000L..45_000L && it.merchant.isNotBlank()
        }
        if (validCandidate != null) {
            if (!merchantsCompatible(validCandidate.merchant, merchant)) {
                return PageRecognition.Rejected(
                    "详情页商户与点击的候选行不一致（已阻止生成）",
                    prefillMerchant = merchant,
                    prefillAmountCents = amountCents,
                )
            }
            if (validCandidate.amountCents != null && validCandidate.amountCents != amountCents) {
                return PageRecognition.Rejected(
                    "详情页金额与点击的候选行不一致（已阻止生成）",
                    prefillMerchant = merchant,
                    prefillAmountCents = amountCents,
                )
            }
        }

        val orderNo = PaymentFields.extractOrderNo(nodes)
            ?: validCandidate?.orderNo?.let { PaymentFields.sanitizeOrderNo(it) }

        val payMethod = PaymentFields.findFieldValue(nodes, listOf("付款方式", "支付方式", "扣款方式"))
        val remark = PaymentFields.findFieldValue(nodes, listOf("商品说明", "商品名称", "商品详情", "商品"))?.trim().takeUnless { it.isNullOrBlank() } ?: merchant.trim()
        val pkg = if (source == "支付宝") "com.eg.android.AlipayGphone" else "com.tencent.mm"
        val payment = ParsedPayment(
            source = source,
            packageName = pkg,
            type = BillType.EXPENSE,
            amountCents = amountCents,
            merchant = merchant.trim(),
            payMethod = payMethod?.trim(),
            remark = remark,
            orderNo = orderNo,
            timeMillis = timeMillis,
            hasExplicitTime = true,
        )
        val invalidReason = BillTriggerValidator.validate(
            BillTriggerValidator.Candidate(
                source = source,
                scene = BillTriggerValidator.Scene.BILL_DETAIL,
                amountCents = amountCents,
                merchant = payment.merchant,
                payMethod = payment.payMethod,
                orderNo = orderNo,
                explicitTimeMillis = timeMillis,
                hasStandaloneBanner = texts.any { BillTriggerValidator.isStandaloneSuccessBanner(it) },
                hasExpenseStatus = status in BillTriggerValidator.EXPENSE_SUCCESS_STATUSES,
                hasNonExpenseScene = BillTriggerValidator.hasNonExpenseStatusText(listOf(status)) ||
                    BillTriggerValidator.hasNonExpenseHeaderText(texts.take(6)),
                hasListMarker = false,
                hasBusinessLabel = BillTriggerValidator.hasExplicitBusinessLabel(texts),
            )
        )
        if (invalidReason != null) {
            return PageRecognition.Rejected(invalidReason, pageType = PaymentPageType.BILL_DETAIL, prefillMerchant = payment.merchant, prefillAmountCents = amountCents)
        }
        return PageRecognition.Parsed(payment, PaymentPageType.BILL_DETAIL, fingerprintOf(payment))
    }

    private fun findDetailMerchant(nodes: List<NodeSnapshot>): String? {
        val amountNode = nodes.firstOrNull { n ->
            val t = PaymentFields.label(n).replace("¥", "").replace("￥", "").replace(" ", "")
            PaymentFields.isAmountLike(t) && n.top > 0
        }
        if (amountNode != null) {
            val headerCandidates = nodes.filter { n ->
                val t = PaymentFields.label(n)
                n.top in (amountNode.top - 320) until amountNode.top - 12 &&
                    t !in PaymentFields.DETAIL_TITLES && t !in PaymentFields.TERMINAL_STATUSES &&
                    t !in successLabelWords && !PaymentFields.isAmountLike(t) &&
                    !t.contains("时间") && t.length in 2..40
            }
            headerCandidates.minByOrNull { n -> kotlin.math.abs((n.top + n.bottom) / 2 - (amountNode.top - 60)) }?.let {
                return PaymentFields.label(it).trim()
            }
        }
        PaymentFields.findFieldValue(nodes, listOf("商户全称", "商户名称", "商户"))?.let { return it }
        PaymentFields.findFieldValue(nodes, listOf("商品说明"))?.let { v ->
            if (v.length in 1..40 && v !in PaymentFields.TERMINAL_STATUSES) return v
        }
        return null
    }

    private fun parseSuccessPage(source: String, nodes: List<NodeSnapshot>, texts: List<String>, nowMs: Long): ParsedPayment? {
        val isAlipay = source == "支付宝"
        if (texts.none { BillTriggerValidator.isStandaloneSuccessBanner(it) }) return null
        if (ParserSupport.REJECT_PHRASES.any { bad -> texts.any { bad in it } }) return null
        if (nonExpenseWords.any { w -> texts.any { w in it } }) return null
        if (BillTriggerValidator.hasNonExpenseHeaderText(texts.take(6))) return null

        val labels = if (isAlipay) listOf("付款金额", "支付金额", "实付", "金额") else listOf("支付金额", "金额", "付款金额")
        val amountCents = ParserSupport.extractAmount(nodes, labels) ?: return null
        if (!Money.isValidBillAmountCents(amountCents)) return null

        val merchant = if (isAlipay) {
            ParserSupport.findAfterLabel(nodes, listOf("商户全称", "商户名称", "收款方", "商品说明", "商品名称"))
                ?: nodes.filter {
                    val l = PaymentFields.label(it)
                    it.top > 0 && l !in successLabelWords && !ParserSupport.isLabelLike(l) &&
                        l.length in 2..40 && !l.startsWith("支付宝") && "¥" !in l && "￥" !in l
                }.minByOrNull { it.top }?.let { PaymentFields.label(it) } ?: ""
        } else {
            ParserSupport.findAfterLabel(nodes, listOf("商户全称", "商户名称", "收款商户", "收款方", "商户"))
                ?: nodes.filter {
                    val l = PaymentFields.label(it)
                    it.top > 0 && l !in successLabelWords && !ParserSupport.isLabelLike(l) &&
                        l.length in 2..40 && !l.startsWith("微信") && "¥" !in l && "￥" !in l
                }.minByOrNull { it.top }?.let { PaymentFields.label(it) } ?: ""
        }

        val payMethod = ParserSupport.findAfterLabel(nodes, listOf("支付方式", "付款方式", "扣款方式"))
        val remark = ParserSupport.findAfterLabel(nodes, listOf("商品说明", "商品名称", "商品详情", "商品"))?.trim().takeUnless { it.isNullOrBlank() } ?: merchant.trim()
        val orderNo = PaymentFields.extractOrderNo(nodes)
        val timeRaw = PaymentFields.findFieldValue(nodes, listOf("支付时间", "付款时间", "交易时间", "创建时间"))
        val parsedTime = timeRaw?.let { PaymentFields.parseRealTransactionTime(it, nowMs) }

        val payment = ParsedPayment(
            source = source,
            packageName = if (isAlipay) "com.eg.android.AlipayGphone" else "com.tencent.mm",
            type = BillType.EXPENSE,
            amountCents = amountCents,
            merchant = merchant.trim(),
            payMethod = payMethod?.trim(),
            remark = remark,
            orderNo = orderNo,
            timeMillis = parsedTime ?: nowMs,
            hasExplicitTime = parsedTime != null,
        )
        val invalid = BillTriggerValidator.validate(
            BillTriggerValidator.Candidate(
                source = source,
                scene = BillTriggerValidator.Scene.PAY_SUCCESS,
                amountCents = amountCents,
                merchant = payment.merchant,
                payMethod = payment.payMethod,
                orderNo = orderNo,
                explicitTimeMillis = parsedTime,
                hasStandaloneBanner = true,
                hasExpenseStatus = BillTriggerValidator.EXPENSE_SUCCESS_STATUSES.any { st -> texts.any { it.trim() == st } },
                hasNonExpenseScene = BillTriggerValidator.hasNonExpenseStatusText(texts),
                hasListMarker = false,
                hasBusinessLabel = BillTriggerValidator.hasExplicitBusinessLabel(texts),
            )
        )
        return if (invalid == null) payment else null
    }

    fun fingerprintOf(p: ParsedPayment): String =
        "${p.source}|${p.type.code}|${p.amountCents}|${p.merchant.trim()}"

    fun findExistingSameBill(records: List<BillRecord>, payment: ParsedPayment): BillRecord? {
        val cleanOrder = payment.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
        if (cleanOrder != null) {
            val byOrder = records.firstOrNull { it.source == payment.source && it.orderNo?.trim() == cleanOrder }
            if (byOrder != null) return byOrder
        }
        if (!payment.hasExplicitTime || payment.timeMillis <= 0L) return null
        return records.firstOrNull {
            it.source == payment.source && it.type == payment.type &&
                it.amountCents == payment.amountCents && it.merchant.trim() == payment.merchant.trim() &&
                kotlin.math.abs(it.timeMillis - payment.timeMillis) <= 2_000L
        }
    }
}
