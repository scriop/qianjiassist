package com.qianjiassistant.app.core.shopping

import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PaymentFields
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

object OrderDetailEngine {
    val PAID_LABELS: List<String> = listOf("实付款", "实付金额", "实付")

    val PAID_STATUS_WORDS: List<String> = listOf(
        "交易成功", "完成", "已完成", "待发货", "待收货", "待评价",
        "已签收", "已准时送达", "部分发货", "打包中", "正在出库",
        "卖家已发货", "已发货", "已支付", "配送中",
    )

    private val negativeStatusWords = setOf(
        "待付款", "等待付款", "待支付", "立即付款", "交易关闭", "交易已取消", "已取消",
        "订单已取消", "已退款", "退款成功", "退款中", "售后处理中", "已关闭", "交易已关闭",
    )
    private val itemRefundWords = setOf("退款成功", "退款中", "售后处理中", "已退款")
    private val orderLabels = setOf("订单号", "订单编号")
    private val orderNoRegex = Regex("""[0-9]{6}(?:-[0-9A-Za-z]+)+|[0-9A-Za-z]{8,64}""")
    private val hejiRegex = Regex("""合计\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""")
    private val shifuRegex = Regex("""实付(?:款|金额)?\s*[:：]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)""")
    private val yenRegex = Regex("""[¥￥]\s*(\d+(?:\.\d{1,2})?)""")
    private val ocrQuestionYenRegex = Regex("""[?？]\s*(\d+\.\d{1,2})""")
    private val qtySpecPrefixRegex = Regex("""^数量\s*[×xX]\s*\d+\s*[,，]?\s*""")

    private val noiseExact = setOf(
        "百亿补贴", "品牌", "品牌认证", "官方正品", "京东", "京东超市", "京东物流",
        "先用后付", "联系商家", "申请退款", "退款/售后", "申请售后", "再次购买",
        "加购物车", "加入购物车", "查看全部商品", "7天价保", "确认收货", "评价", "催发货",
        "送朋友", "评价服务", "评价晒单", "Ai 使用说明", "AI 使用说明", "使用说明", "售后进度",
        "快速解决问题", "店铺客服", "PLUS专属客服", "安心保障", "价格保障", "全部订单信息", "退款完成",
    )

    private data class ProductExtract(
        val titles: List<String>,
        val spec: String?,
        val countHint: Int?,
        val overrideAmountCents: Long? = null,
        val allRefunded: Boolean = false,
    )

    internal fun isAfterSaleDetailPage(nodes: List<NodeSnapshot>, screenHeightHint: Int = 0): Boolean {
        val vis = nodes.filter { it.isVisibleToUser }
        val rawH = screenHeightHint.takeIf { it > 0 } ?: (vis.maxOfOrNull { it.bottom } ?: 2800)
        val screenH = minOf(rawH, 3000)
        val hasAfterSaleEntry = vis.any { n ->
            val t = n.label.trim().trimEnd('>', '〉', '›', ' ').trim()
            t.length <= 6 && (t == "售后进度" || t == "售后详情")
        }
        val hasServiceDone = vis.any { n -> n.label.trim().startsWith("服务已完成") }
        if (hasAfterSaleEntry && hasServiceDone) return true

        return vis.any { n ->
            val rawT = n.label.trim()
            val t = rawT.trimEnd('>', '〉', '›', ' ').trim()
            val inHeader = n.top < screenH * 0.2
            (t in setOf("售后完成", "退货完成", "换货完成") && rawT.length <= 8) ||
                (t == "退款完成" && rawT.length <= 8 && inHeader)
        }
    }

    internal fun isOrderListFilterTabsPage(nodes: List<NodeSnapshot>, screenHeightHint: Int = 0): Boolean {
        val vis = nodes.filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }
        val rawH = screenHeightHint.takeIf { it > 0 } ?: (vis.maxOfOrNull { it.bottom } ?: 2800)
        val topZone = minOf(rawH, 3000) * 0.32

        fun tabNorm(raw: String): String = raw.trim().removeSuffix("未选中").removeSuffix("已选中")
            .replace(Regex("""\s*\d+\s*$"""), "").trim()

        val hasOrderNoLabel = vis.any { n ->
            val t = n.label.trim()
            t == "订单编号" || t.startsWith("订单编号：") || t.startsWith("订单编号:") || t.startsWith("订单编号 ") ||
                t == "交易单号" || t.startsWith("交易单号：") || t.startsWith("交易单号:")
        }
        if (!hasOrderNoLabel) {
            val paidSummaries = vis.filter { paidLabelHead(it.label, PAID_LABELS) != null }.sortedBy { it.top }
            for (i in 0 until paidSummaries.size - 1) {
                val a = paidSummaries[i]
                val b = paidSummaries[i + 1]
                if (b.top - a.top < 180) continue
                val newShopBetween = vis.any { s ->
                    val st = s.label.trim()
                    s.top > a.bottom && s.bottom < b.top &&
                        (st.contains("旗舰店") || st.contains("专营店") || st.contains("专卖店") || st == "天猫超市")
                }
                if (newShopBetween) return true
            }
        }

        val waitPay = vis.filter { tabNorm(it.label) == "待付款" && it.top < topZone }
        val waitRecv = vis.filter { tabNorm(it.label) in setOf("待收货", "待发货") && it.top < topZone }
        if (waitPay.isEmpty() || waitRecv.isEmpty()) return false
        val sameRowPair = waitPay.any { a -> waitRecv.any { b -> abs(a.top - b.top) <= 60 } }
        if (!sameRowPair) return false
        val tabTop = minOf(waitPay.minOf { it.top }, waitRecv.minOf { it.top })
        val hasTabContext = vis.any { n ->
            val norm = tabNorm(n.label)
            n.top < topZone && n.top <= tabTop + 12 && (
                norm in setOf("全部", "全部订单", "待评价", "购物", "闪购") ||
                    n.label.contains("搜索") || n.label.contains("筛选") || n.label.contains("订单管理")
            )
        }
        if (!hasTabContext) return false

        val tabRowStatusAbove = vis.any { n ->
            val norm = tabNorm(n.label).trimEnd('：', ':')
            n.bottom < tabTop - 10 && norm in setOf("交易成功", "已完成", "支付成功", "待发货", "待收货")
        }
        return !hasOrderNoLabel && !tabRowStatusAbove
    }

    private fun isRefundMarkText(raw: String): Boolean {
        val t = raw.trim().trimEnd('>', '〉', '›', ' ', '…', '.').trim()
        if (t.contains("多久") || t.contains("如何") || t.contains("何时") || t.contains("什么时候")) return false
        return t == "退款完成" || t == "退款成功" || t == "已退款" ||
            (t.contains("退款成功") && (t.contains("¥") || t.contains("￥"))) ||
            (t.length <= 28 && t.contains("退款完成"))
    }

    private val refundCashPrefixRegex = Regex("""(?:支付宝|微信|银行卡|退回|实退)\s*[¥￥]\s*(\d+(?:\.\d{1,2})?)""")
    private val nonCashDiscountRegex = Regex("""(?:优惠|红包|淘金币|积分)\s*[¥￥]\s*\d+(?:\.\d{1,2})?""")

    private fun extractRefundCashCents(texts: List<String>): Long? {
        for (text in texts) {
            refundCashPrefixRegex.find(text)?.groupValues?.get(1)?.let { num ->
                val c = Money.parseToCents(num)
                if (c != null && c > 0L) return c
            }
        }
        for (text in texts) {
            val cleaned = nonCashDiscountRegex.replace(text, " ")
            yenRegex.find(cleaned)?.groupValues?.get(1)?.let { num ->
                val c = Money.parseToCents(num)
                if (c != null && c > 0L) return c
            }
        }
        return null
    }

    fun parse(
        platform: ShoppingPlatform,
        snapshot: NodeSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): OrderParseOutcome {
        val nodes = snapshot.flatten().filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }
        val screenH = (snapshot.bottom - snapshot.top).takeIf { it > 0 }
            ?: (nodes.maxOfOrNull { it.bottom } ?: 0)
        return parseNodes(platform, nodes, nowMs, screenH)
    }

    fun parseNodes(
        platform: ShoppingPlatform,
        nodes: List<NodeSnapshot>,
        nowMs: Long = System.currentTimeMillis(),
        screenHeightHint: Int = 0,
    ): OrderParseOutcome {
        val visible = nodes.filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }
        val screenW = visible.maxOfOrNull { it.right }?.takeIf { it > 0 } ?: 1280
        val screenH = screenHeightHint.takeIf { it > 0 } ?: (visible.maxOfOrNull { it.bottom } ?: 2800)

        if (isAfterSaleDetailPage(visible, screenH)) {
            return OrderParseOutcome.Skip("售后/退款详情页")
        }
        if (isOrderListFilterTabsPage(visible, screenH)) {
            return OrderParseOutcome.Skip("订单列表页")
        }

        for (n in visible) {
            val t = normalizeShoppingStatusText(n.label)
            val inHeader = n.top < screenH * 0.15
            val strictHeader = n.top < minOf(screenH * 0.15f, 520f)
            val refundCompletedHeader = strictHeader && (
                t == "退款完成" || t.contains("，退款完成") || t.contains(",退款完成") || t.startsWith("取消原因")
                )
            if (refundCompletedHeader) {
                return OrderParseOutcome.Skip("订单退款/取消已完成：$t")
            }
            val negHit = if (t in itemRefundWords) {
                inHeader
            } else {
                t in negativeStatusWords && inHeader
            }
            val unpaidHeaderPrefix = inHeader &&
                (t.startsWith("待付款：") || t.startsWith("待付款:") || t.startsWith("待支付：") || t.startsWith("待支付:"))
            if (negHit || unpaidHeaderPrefix) {
                return OrderParseOutcome.Skip("负向订单状态：$t")
            }
        }

        if (platform == ShoppingPlatform.TB && isTaobaoFlashOrderPage(visible)) {
            return OrderParseOutcome.Skip("闪购页本期不支持，静默跳过")
        }

        if (platform == ShoppingPlatform.JD) {
            val jdSpecial = parseJdSpecialPage(visible, screenW, screenH, nowMs)
            if (jdSpecial != null) return jdSpecial
        }

        val labels = paidLabelsFor(platform)
        val isLegacyPaidBranch = platform == ShoppingPlatform.PDD || platform == ShoppingPlatform.VIP
        val paidLabelNodes = visible.filter {
            paidLabelHead(it.label, labels) != null ||
                (platform == ShoppingPlatform.TB && it.label.trim().trimEnd('：', ':').trim() == "合计")
        }.sortedBy { it.top }
        val newPlatformPaid = platform == ShoppingPlatform.TB || platform == ShoppingPlatform.VIP
        val hasHejiCandidate = visible.any { n ->
            n.label.trim().startsWith("合计") &&
                (if (platform == ShoppingPlatform.TB) {
                    true
                } else if (newPlatformPaid) {
                    extractNewPlatformPaidText(n.label) != null
                } else {
                    extractPaidCents(n.label) != null
                })
        }
        if (paidLabelNodes.isEmpty() && !hasHejiCandidate) {
            val showcase = visible.any {
                val t = it.label.trim()
                t == "立即购买" || t == "发起拼单" || t == "加入购物车" ||
                    t == "领券购买" || t == "立即抢" || t.startsWith("超V特卖价")
            }
            if (showcase) return OrderParseOutcome.Skip("非已购商品橱窗页")
        }

        var amountCents: Long? = null
        var paidLabelTop = Int.MAX_VALUE
        if (isLegacyPaidBranch) {
            for (labelNode in paidLabelNodes) {
                val raw = labelNode.label.trim()
                val head = paidLabelHead(raw, labels) ?: continue
                val startIdx = raw.indexOf(head)
                val inline = (if (startIdx >= 0) raw.substring(startIdx) else raw).trim()
                val inlineCents = if (newPlatformPaid) extractNewPlatformPaidText(inline) else extractPaidCents(inline)
                if (inlineCents != null) {
                    amountCents = inlineCents
                    paidLabelTop = labelNode.top
                    break
                }
                val rightNodes = visible.filter {
                    it !== labelNode && it.left >= labelNode.right - 40 && isSameRow(it, labelNode)
                }.sortedBy { it.left }
                val rightCents = if (newPlatformPaid) {
                    rightNodes.firstNotNullOfOrNull { rn -> extractNewPlatformPaidText(rn.label.trim()) }
                        ?: extractNewPlatformPaidText(rightNodes.joinToString(" ") { it.label.trim() })
                } else {
                    val rightText = rightNodes.joinToString(" ") { it.label.trim() }
                    extractPaidCents(rightText)
                }
                if (rightCents != null) {
                    amountCents = rightCents
                    paidLabelTop = labelNode.top
                    break
                }
            }
        } else {
            for (labelNode in paidLabelNodes) {
                val raw = labelNode.label.trim()
                val isBareHeji = platform == ShoppingPlatform.TB && raw.trimEnd('：', ':').trim() == "合计"
                val head = if (isBareHeji) "合计" else (paidLabelHead(raw, labels) ?: continue)
                val c = extractPaidThreePositions(labelNode, head, visible, screenH, platform == ShoppingPlatform.TB)
                if (c != null) {
                    amountCents = c
                    paidLabelTop = labelNode.top
                    break
                }
            }
        }
        if (amountCents == null) {
            val hejiNode = visible.firstOrNull { n ->
                n.label.trim().startsWith("合计") &&
                    (if (isLegacyPaidBranch) {
                        if (newPlatformPaid) extractNewPlatformPaidText(n.label) != null else extractPaidCents(n.label) != null
                    } else {
                        parseJdTbPaidValue(n.label, platform == ShoppingPlatform.TB) != null
                    })
            }
            if (hejiNode != null) {
                amountCents = if (isLegacyPaidBranch) {
                    if (newPlatformPaid) extractNewPlatformPaidText(hejiNode.label) else extractPaidCents(hejiNode.label)
                } else {
                    extractPaidThreePositions(hejiNode, "合计", visible, screenH, platform == ShoppingPlatform.TB)
                        ?: parseJdTbPaidValue(hejiNode.label, platform == ShoppingPlatform.TB)
                }
                paidLabelTop = hejiNode.top
            }
        }
        if (amountCents == null) return OrderParseOutcome.Reject("未找到实付金额标签")

        val normalizedStatuses = visible.map { normalizeShoppingStatusText(it.label) }.toSet()
        val hitStatuses = PAID_STATUS_WORDS.filter { word -> word in normalizedStatuses }
        val orderNo = extractOrderNo(visible, if (platform == ShoppingPlatform.TB) tbOrderLabels else orderLabels)
        if (hitStatuses.isEmpty() && orderNo == null) return OrderParseOutcome.Skip("非已购状态")

        val statusLabel = listOf("交易成功", "完成", "已完成").firstOrNull { it in hitStatuses }
            ?: hitStatuses.firstOrNull() ?: "已购买"

        val rawTime = PaymentFields.findFieldValue(visible, listOf("付款时间", "支付时间"))
            ?: PaymentFields.findFieldValue(visible, listOf("下单时间"))
        val parsedTime = parseTime(rawTime, nowMs)

        val payMethod = PaymentFields.findFieldValue(visible, listOf("支付方式"))
            ?.let { com.qianjiassistant.app.core.ShoppingAccountResolver.cleanPayMethod(it) }
            ?.takeIf { it.isNotBlank() && it != "复制" && '¥' !in it && '￥' !in it }

        val prod = extractProductInfo(platform, visible, screenW, paidLabelTop, amountCents)
        if (prod.allRefunded) {
            return OrderParseOutcome.Skip("整单商品均已退款")
        }
        val titles = prod.titles
        val spec = prod.spec
        val countHint = prod.countHint
        if (titles.isEmpty()) {
            val reason = when (platform) {
                ShoppingPlatform.PDD -> "PDD商品标题提取为空"
                ShoppingPlatform.JD -> "商品标题无效"
                else -> "商品标题提取为空"
            }
            return OrderParseOutcome.Reject(reason)
        }
        val finalAmountCents = prod.overrideAmountCents ?: amountCents
        val remark = if (platform == ShoppingPlatform.TB || platform == ShoppingPlatform.VIP) {
            OrderRemarkCleaner.cleanProductTitle(titles.first()).ifBlank { platform.sourceLabel }
        } else {
            OrderRemarkCleaner.buildOrderRemark(
                titles, spec, countHint, fallbackMerchant = platform.sourceLabel
            )
        }
        if (platform == ShoppingPlatform.JD && isInvalidJdRemark(remark)) {
            return OrderParseOutcome.Reject("商品标题无效")
        }
        if (platform == ShoppingPlatform.PDD &&
            (remark.contains("旗舰店") || remark.contains("专营店") || remark.contains("专卖店") ||
                remark.contains("待领取") || puaGlyphRegex.containsMatchIn(remark))
        ) {
            return OrderParseOutcome.Reject("商品标题无效")
        }

        return OrderParseOutcome.Parsed(
            OrderCandidate(
                source = platform.sourceLabel,
                merchant = platform.sourceLabel,
                remark = remark,
                amountCents = finalAmountCents,
                payMethod = payMethod,
                orderNo = orderNo,
                timeMillis = parsedTime ?: nowMs,
                timeEstimated = parsedTime == null,
                statusLabel = statusLabel,
            )
        )
    }

    private val leadingNonHanRegex = Regex("""^[^㐀-龥]+""")
    private val puaGlyphRegex = Regex("\\uE000-\\uF8FF")

    private fun stripPrivateUseGlyphs(raw: String): String = raw.replace(puaGlyphRegex, " ")

    internal fun normalizeShoppingStatusText(raw: String): String =
        raw.trim().replace(leadingNonHanRegex, "").trim().trimEnd(':', '：').trimEnd()

    private val embeddedPaidLabelRegex = Regex("""(实付款|实付金额|实付)\s*[:：]""")
    private val tbOrderLabels = setOf("订单编号", "订单号", "订单信息")
    private val discountAmountRegex = Regex("""(?:共省|共减|已优惠|已减|立减|优惠)\s*[¥￥]?\s*\d+(?:\.\d{1,2})?""")
    private val discountBracketRegex = Regex("""[（(]\s*共[减省]\s*[¥￥]\s*\d+(?:\.\d{1,2})?\s*[)）]""")

    private fun paidLabelsFor(platform: ShoppingPlatform): List<String> = when (platform) {
        ShoppingPlatform.PDD -> PAID_LABELS
        ShoppingPlatform.VIP -> listOf("实付", "实付款", "实付金额")
        ShoppingPlatform.JD -> listOf("实付款", "实付金额", "实付合计", "实付", "支付金额")
        ShoppingPlatform.TB -> listOf("实付款", "实付金额", "实付合计", "实付")
    }

    fun shouldRunSparseOcr(labeledCount: Int, reason: String, allowFallback: Boolean = true): Boolean =
        allowFallback && labeledCount < 5 && (reason == "未找到实付金额标签" || reason == "非已购状态")

    // 淘宝 H5 详情页盖在原生订单列表上方时，无障碍节点只能读到背景列表（lc>=5 且 Skip("订单列表页")）。
    // 截图拍的是最上层真实像素，故对 TB/JD 放开此场景单次 OCR 兜底；PDD/VIP 与售后/负向状态绝不走此分支。
    fun shouldRunNodeMissOcrFallback(
        platform: ShoppingPlatform,
        outcome: OrderParseOutcome,
        allowFallback: Boolean = true,
    ): Boolean {
        if (!allowFallback) return false
        if (platform != ShoppingPlatform.TB && platform != ShoppingPlatform.JD) return false
        return when (outcome) {
            is OrderParseOutcome.Skip -> outcome.reason == "订单列表页"
            is OrderParseOutcome.Reject -> outcome.reason == "未找到实付金额标签" || outcome.reason == "非已购状态"
            else -> false
        }
    }

    private fun paidLabelHead(raw: String, labels: List<String>): String? {
        val t = raw.trim()
        if (t.length > 48) return null
        val head = t.substringBefore(':').substringBefore('：').trim()
        if (head in labels) return head
        val noParen = head.replace(Regex("""[（(][^)）]*[)）]\s*$"""), "").trim()
        if (noParen != head && noParen in labels) return noParen
        labels.firstOrNull {
            l -> t.startsWith("$l ") || t.startsWith("$l\t") || t.startsWith("$l：") || t.startsWith("$l:") || t.startsWith("$l(") || t.startsWith("$l（")
        }?.let { return it }
        val m = embeddedPaidLabelRegex.find(t)?.groupValues?.get(1) ?: return null
        return if (m in labels) m else null
    }

    private fun parseJdTbPaidValue(text: String, isTb: Boolean): Long? {
        val t = text.trim()
        if (t.isBlank() || t in setOf("明细", "复制", "价格明细")) return null
        val base = if (isTb) extractNewPlatformPaidText(t) else extractPaidCents(t)
        if (base != null) return base
        if (t.matches(Regex("""\d+\.\d{1,2}"""))) {
            val c = Money.parseToCents(t)
            if (Money.isValidBillAmountCents(c)) return c
        }
        return null
    }

    private fun parsePaidThreePosText(text: String, isTb: Boolean): Long? {
        val raw = text.trim()
        if (raw.isBlank()) return null
        for (seg in raw.split(Regex("""[|丨｜]"""))) {
            val s = seg.trim()
            if (s.isEmpty()) continue
            // 优惠抵扣明细段（如「红包抵￥84.31官方立减抵￥200其余优惠抵￥76.8」）绝不作为实付来源。
            if (s.contains("红包抵") || s.contains("立减") || s.contains("优惠抵") ||
                s.contains("抵扣") || s.contains("优惠解析") ||
                Regex("""抵\s*[¥￥]?\s*\d""").containsMatchIn(s)
            ) continue
            val cleaned = discountAmountRegex.replace(s, " ").trim()
            if (cleaned.isEmpty()) continue
            val c = parseJdTbPaidValue(cleaned, isTb)
            if (c != null) return c
        }
        return null
    }

    private fun extractPaidThreePositions(
        labelNode: NodeSnapshot,
        labelHead: String,
        visible: List<NodeSnapshot>,
        screenH: Int,
        isTb: Boolean,
    ): Long? {
        val raw = labelNode.label.trim()
        val inline = raw.substringAfter(labelHead, "").trim()
        if (inline.isNotEmpty()) {
            val c = parsePaidThreePosText(inline, isTb)
            if (c != null) return c
        }
        val right = visible.filter {
            it !== labelNode && it.left >= labelNode.right - 40 && isSameRow(it, labelNode)
        }.sortedBy { it.left }
        val orderedRight = right.filter { it.label.contains("合计") } + right.filter { !it.label.contains("合计") }
        for (rn in orderedRight) {
            val c = parsePaidThreePosText(rn.label.trim(), isTb)
            if (c != null) return c
        }
        val below = visible.filter { n ->
            n !== labelNode && n.top >= labelNode.bottom - 10 && n.top <= labelNode.bottom + (screenH * 0.045f).toInt().coerceAtLeast(40) &&
                (n.right > labelNode.left || n.left >= labelNode.left - 20)
        }.sortedWith(compareBy({ it.top }, { it.left }))
        for (bn in below) {
            val t = bn.label.trim()
            if (t in setOf("明细", "复制") || t.endsWith("：") || t.endsWith(":")) continue
            val c = parsePaidThreePosText(t, isTb)
            if (c != null) return c
        }
        val sortedFlat = visible.sortedWith(compareBy({ it.top }, { it.left }))
        val idx = sortedFlat.indexOf(labelNode)
        if (idx >= 0) {
            for (j in idx + 1 until minOf(sortedFlat.size, idx + 8)) {
                val n = sortedFlat[j]
                val t = n.label.trim()
                if (paidLabelHead(t, paidLabelsFor(if (isTb) ShoppingPlatform.TB else ShoppingPlatform.JD)) != null) continue
                if (t in setOf("明细", "复制") || t.endsWith("：") || t.endsWith(":")) continue
                val c = parsePaidThreePosText(t, isTb)
                if (c != null) return c
            }
        }
        return null
    }

    private fun labelValueThreePositions(labelNode: NodeSnapshot, labelText: String, visible: List<NodeSnapshot>, screenH: Int): String? {
        val raw = labelNode.label.trim()
        val sep = when {
            raw.startsWith("$labelText：") -> "："
            raw.startsWith("$labelText:") -> ":"
            else -> null
        }
        if (sep != null) {
            val v = raw.substringAfter(sep).trim()
            if (v.isNotEmpty()) return v
        }
        val right = visible.filter {
            it !== labelNode && it.left >= labelNode.right - 30 && isSameRow(it, labelNode)
        }.sortedBy { it.left }
        val skipWords = setOf("复制", "明细", "价格明细")
        for (rn in right) {
            val t = rn.label.trim()
            if (t.isNotBlank() && t !in skipWords && !t.endsWith("：") && !t.endsWith(":")) return t
        }
        val below = visible.filter { n ->
            n !== labelNode && n.top >= labelNode.bottom - 10 && n.top <= labelNode.bottom + (screenH * 0.045f).toInt().coerceAtLeast(40) &&
                n.left >= labelNode.left - 40 && n.left <= labelNode.right + 120
        }.sortedWith(compareBy({ it.top }, { it.left }))
        for (bn in below) {
            val t = bn.label.trim()
            if (t.isNotBlank() && t !in skipWords && !t.endsWith("：") && !t.endsWith(":")) return t
        }
        return null
    }

    private fun findLabelValueByNames(labels: List<String>, visible: List<NodeSnapshot>, screenH: Int): String? {
        for (lbl in labels) {
            val node = visible.filter { it.label.trim() == lbl || it.label.trim().startsWith("$lbl：") || it.label.trim().startsWith("$lbl:") }
                .sortedBy { it.top }.firstOrNull() ?: continue
            val v = labelValueThreePositions(node, lbl, visible, screenH)
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun parseJdSpecialPage(visible: List<NodeSnapshot>, screenW: Int, screenH: Int, nowMs: Long): OrderParseOutcome? {
        val labels = visible.map { it.label.trim() }
        val hasWalletOrderLabel = labels.any { it.startsWith("交易单号") || it.startsWith("商户单号") }
        val hasPayMethodLabel = labels.any { it == "支付方式" || it.startsWith("支付方式：") || it.startsWith("支付方式:") || it == "付款方式" || it.startsWith("付款方式：") }
        val statusValue = findLabelValueByNames(listOf("交易状态", "当前状态"), visible, screenH)
        val hasNativeOrderNo = labels.any { it.startsWith("订单编号") }
        val hasQtyLabel = labels.any { it.startsWith("数量") }
        val jdBtnCount = visible.count { isJdButtonLabel(it.label) }
        val hasStrongProductFeature = hasNativeOrderNo || hasQtyLabel || jdBtnCount >= 3

        if (hasWalletOrderLabel && hasPayMethodLabel && statusValue != null && !hasStrongProductFeature) {
            val negWords = listOf("待付款", "交易关闭", "已取消", "全额退款", "退款成功", "已关闭")
            if (negWords.any { statusValue.contains(it) }) return OrderParseOutcome.Skip("京东钱包负向状态：$statusValue")
            val amount = listOf("实付金额", "交易金额", "订单金额", "支付金额").firstNotNullOfOrNull { lbl ->
                visible.filter { it.label.trim() == lbl || it.label.trim().startsWith("$lbl：") || it.label.trim().startsWith("$lbl:") }
                    .sortedBy { it.top }.firstNotNullOfOrNull { n ->
                        val h = n.label.trim().substringBefore('：').substringBefore(':').trim()
                        extractPaidThreePositions(n, if (n.label.contains("：") || n.label.contains(":")) n.label.substringBefore('：').substringBefore(':').trim() else lbl, visible, screenH, false)
                    }
            }
            if (amount != null && Money.isValidBillAmountCents(amount)) {
                val timeRaw = findLabelValueByNames(listOf("交易时间", "支付时间", "付款时间"), visible, screenH)
                val timeMs = parseTime(timeRaw, nowMs)
                val merchant = findLabelValueByNames(listOf("商户全称", "商家全称", "商户名称", "交易对方"), visible, screenH) ?: "京东"
                val remark = findLabelValueByNames(listOf("商品说明", "备注"), visible, screenH)?.take(45)?.takeIf { it.isNotBlank() && it.length <= 45 } ?: merchant
                val orderNo = findLabelValueByNames(listOf("交易单号", "订单号", "商户单号"), visible, screenH)
                    ?.let { v -> orderNoRegex.find(v)?.value }
                val payMethod = findLabelValueByNames(listOf("支付方式", "付款方式"), visible, screenH)?.trimEnd('>', '〉')
                return OrderParseOutcome.Parsed(
                    OrderCandidate(
                        source = ShoppingPlatform.JD.sourceLabel, merchant = merchant.take(40), remark = remark,
                        amountCents = amount, payMethod = payMethod, orderNo = orderNo,
                        timeMillis = timeMs ?: nowMs, timeEstimated = timeMs == null, statusLabel = statusValue.take(20),
                    ),
                )
            }
        }

        val colonRe = Regex("""^(实付款|实付金额|实付|订单编号|商品名称|订单号)[：:]""")
        val hasColon = visible.any { colonRe.containsMatchIn(it.label.trim()) }
        val hasPosStatus = visible.any { n ->
            val t = n.label.trim()
            t.length <= 30 && (t == "交易成功" || t == "已完成" || t == "支付成功" || t.contains("交易成功") || t == "完成")
        }
        if (hasColon && hasPosStatus && jdBtnCount < 3) {
            val amount = listOf("实付款", "实付金额", "实付").firstNotNullOfOrNull { lbl ->
                visible.filter { it.label.trim() == lbl || it.label.trim().startsWith("$lbl：") || it.label.trim().startsWith("$lbl:") }
                    .sortedBy { it.top }.firstNotNullOfOrNull { n ->
                        val head = if (n.label.contains("：") || n.label.contains(":")) n.label.substringBefore('：').substringBefore(':').trim() else lbl
                        extractPaidThreePositions(n, head, visible, screenH, false)
                    }
            }
            if (amount != null && Money.isValidBillAmountCents(amount)) {
                val rawRemark = findLabelValueByNames(listOf("商品名称", "商品说明", "商品"), visible, screenH)
                val cleanRemark = rawRemark?.replace(Regex("""\s+"""), " ")?.trim()?.take(45)?.takeIf { it.isNotBlank() && it != "商品" }
                val merchant = findLabelValueByNames(listOf("商户全称", "店铺名称", "商家"), visible, screenH)?.take(40) ?: ShoppingPlatform.JD.sourceLabel
                val timeRaw = findLabelValueByNames(listOf("付款时间", "下单时间", "交易时间"), visible, screenH)
                val timeMs = parseTime(timeRaw, nowMs)
                val orderNo = findLabelValueByNames(listOf("订单编号", "订单号"), visible, screenH)?.let { orderNoRegex.find(it)?.value }
                    ?: extractOrderNo(visible, orderLabels)
                return OrderParseOutcome.Parsed(
                    OrderCandidate(
                        source = ShoppingPlatform.JD.sourceLabel, merchant = merchant, remark = cleanRemark ?: merchant,
                        amountCents = amount, payMethod = findLabelValueByNames(listOf("支付方式", "付款方式"), visible, screenH)?.trimEnd('>', '〉'),
                        orderNo = orderNo, timeMillis = timeMs ?: nowMs, timeEstimated = timeMs == null, statusLabel = "交易成功",
                    ),
                )
            }
        }

        val hasPaySuccess = labels.any { it == "支付成功" || it == "付款成功" }
        if (hasPaySuccess) {
            if (labels.any { it == "去下单" || it.startsWith("去下单 ") }) return OrderParseOutcome.Skip("京东支付页含去下单，非已购详情")
            if (labels.contains("首页") && labels.contains("点单")) return OrderParseOutcome.Skip("京东页面含首页点单，跳过")
            val amountByLabel = listOf("支付金额", "实付金额", "实付").firstNotNullOfOrNull { lbl ->
                visible.filter { it.label.trim() == lbl || it.label.trim().startsWith("$lbl：") || it.label.trim().startsWith("$lbl:") }
                    .sortedBy { it.top }.firstNotNullOfOrNull { n -> extractPaidThreePositions(n, lbl, visible, screenH, false) }
            }
            val bigAmountNode = if (amountByLabel == null) {
                visible.filter { n ->
                    n.top < screenH * 0.45f && (n.label.trim().startsWith("¥") || n.label.trim().startsWith("￥")) &&
                        parseJdTbPaidValue(n.label, false) != null
                }.sortedWith(compareByDescending<NodeSnapshot> { it.bottom - it.top }.thenBy { it.top }).firstOrNull()
            } else null
            val amount = amountByLabel ?: bigAmountNode?.let { parseJdTbPaidValue(it.label, false) }
            if (amount != null && Money.isValidBillAmountCents(amount)) {
                val labelRemark = findLabelValueByNames(listOf("商品说明", "商品"), visible, screenH)?.take(45)?.takeIf { it.isNotBlank() }
                val topText = visible.filter { n ->
                    n.label.length in 2..30 && n.label != "支付成功" && n.label != "付款成功" &&
                        !isJdButtonLabel(n.label) && parseJdTbPaidValue(n.label, false) == null && n.top < screenH * 0.45f
                }.sortedBy { it.top }.lastOrNull()?.label
                val timeMs = parseTime(findLabelValueByNames(listOf("支付时间", "交易时间"), visible, screenH), nowMs)
                return OrderParseOutcome.Parsed(
                    OrderCandidate(
                        source = ShoppingPlatform.JD.sourceLabel, merchant = topText ?: ShoppingPlatform.JD.sourceLabel,
                        remark = labelRemark ?: topText ?: "京东支付",
                        amountCents = amount, payMethod = findLabelValueByNames(listOf("支付方式", "付款方式"), visible, screenH)?.trimEnd('>', '〉'),
                        orderNo = extractOrderNo(visible, orderLabels), timeMillis = timeMs ?: nowMs,
                        timeEstimated = timeMs == null, statusLabel = "支付成功",
                    ),
                )
            }
        }
        return null
    }

    private fun extractNewPlatformPaidText(text: String): Long? {
        if (text.isBlank()) return null
        val cleaned = discountBracketRegex.replace(text, " ")
            .let { discountAmountRegex.replace(it, " ") }
            .trim()
        val firstYen = yenRegex.find(cleaned)?.groupValues?.get(1)
        val candidates = listOf(firstYen, shifuRegex.find(cleaned)?.groupValues?.get(1), ocrQuestionYenRegex.find(cleaned)?.groupValues?.get(1))
        for (c in candidates) {
            if (c != null) {
                val cents = Money.parseToCents(c)
                if (Money.isValidBillAmountCents(cents)) return cents
            }
        }
        return null
    }

    internal fun isTaobaoFlashOrderPage(nodes: List<NodeSnapshot>): Boolean {
        val labels = nodes.filter { it.isVisibleToUser }.map { it.label.trim() }.filter { it.isNotEmpty() }
        val flashStatusWords = listOf(
            "待商家接单", "商家已接单", "商家备货中", "备货中",
            "骑手已接单", "骑手正在配送", "骑手配送中", "等待骑手接单",
        )
        val hasFlashStatus = nodes.any { n ->
            val t = n.label.trim()
            val shortEnough = t.length <= 18
            shortEnough && flashStatusWords.any { t == it || t.startsWith(it) }
        }
        if (hasFlashStatus) return true

        val hasRiderWord = labels.any { it.length <= 16 && (it.contains("骑手") || it.contains("配送员") || it.contains("外卖小哥")) }
        val hasDeliveryFee = labels.any { it == "配送费" || it == "打包费" || it.startsWith("配送费：") || it.startsWith("打包费：") }
        if (hasRiderWord && hasDeliveryFee) return true

        val flashPhrases = listOf("联系骑手", "联系骑士", "打赏骑士", "联系配送员")
        val hitSet = labels.filter { it.length <= 60 }.flatMap { l -> flashPhrases.filter { l.contains(it) } }.toMutableSet()
        if (labels.any { it.trim() == "催单" }) hitSet.add("催单")
        if (hitSet.size >= 2) return true

        return false
    }

    private fun extractPaidCents(text: String): Long? {
        if (text.isBlank()) return null
        val candidates = listOf(
            hejiRegex.find(text)?.groupValues?.get(1),
            shifuRegex.find(text)?.groupValues?.get(1),
            yenRegex.findAll(text).lastOrNull()?.groupValues?.get(1),
            ocrQuestionYenRegex.findAll(text).lastOrNull()?.groupValues?.get(1),
        )
        for (c in candidates) {
            if (c != null) {
                val cents = Money.parseToCents(c)
                if (Money.isValidBillAmountCents(cents)) return cents
            }
        }
        return null
    }

    private fun isSameRow(a: NodeSnapshot, b: NodeSnapshot): Boolean {
        val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        val minH = minOf(a.bottom - a.top, b.bottom - b.top).coerceAtLeast(1)
        if (overlap > 0 && overlap.toFloat() / minH > 0.5f) return true
        return abs((a.top + a.bottom) / 2 - (b.top + b.bottom) / 2) <= 50
    }

    private fun extractOrderNo(nodes: List<NodeSnapshot>, labels: Set<String>): String? {
        for (labelNode in nodes.sortedBy { it.top }) {
            val raw = labelNode.label.trim()
            val prefix = when {
                raw.startsWith("订单编号") -> "订单编号"
                raw.startsWith("订单号") -> "订单号"
                raw.startsWith("订单信息") && "订单信息" in labels -> "订单信息"
                else -> continue
            }
            val inline = raw.removePrefix(prefix).trimStart(':', '：', ' ').trim()
            if (inline.isNotEmpty()) {
                val cleanInline = inline.substringBefore("复制").substringBefore("丨").substringBefore('|').trim()
                val m = orderNoRegex.find(cleanInline)?.value
                if (m != null) return m
            }
            val normalized = raw.trimEnd(':', '：').trimEnd()
            val canSearchRight = normalized in labels || raw.startsWith(prefix)
            if (!canSearchRight) continue
            val right = nodes.filter {
                val lt = it.label.trim()
                it !== labelNode && lt != "复制" &&
                    !lt.startsWith("全部信息") && !lt.startsWith("共") &&
                    it.left >= labelNode.right - 40 && isSameRow(it, labelNode)
            }.sortedBy { it.left }
            for (n in right) {
                val cleanN = n.label.substringBefore("复制").substringBefore("丨")
                orderNoRegex.find(cleanN)?.value?.let { return it }
            }
            val below = nodes.filter {
                it.label.trim() != "复制" && abs(it.left - labelNode.left) < 120 &&
                    it.top >= labelNode.bottom - 10 && it.top <= labelNode.bottom + 90
            }.sortedBy { it.top }
            for (n in below) {
                orderNoRegex.find(n.label)?.value?.let { return it }
            }
        }
        return null
    }

    internal data class PaidSummaryInfo(val amountCents: Long, val paidTop: Int)

    internal fun extractPaidSummaryInfo(platform: ShoppingPlatform, visible: List<NodeSnapshot>): PaidSummaryInfo? {
        val labels = paidLabelsFor(platform)
        val newPlatformPaid = platform == ShoppingPlatform.TB || platform == ShoppingPlatform.VIP
        val paidLabelNodes = visible.filter { paidLabelHead(it.label, labels) != null }.sortedBy { it.top }
        for (labelNode in paidLabelNodes) {
            val raw = labelNode.label.trim()
            val head = paidLabelHead(raw, labels) ?: continue
            val startIdx = raw.indexOf(head)
            val inline = (if (startIdx >= 0) raw.substring(startIdx) else raw).trim()
            val inlineCents = if (newPlatformPaid) extractNewPlatformPaidText(inline) else extractPaidCents(inline)
            if (inlineCents != null) return PaidSummaryInfo(inlineCents, labelNode.top)
            val rightNodes = visible.filter {
                it !== labelNode && it.left >= labelNode.right - 40 && isSameRow(it, labelNode)
            }.sortedBy { it.left }
            val rightCents = if (newPlatformPaid) {
                rightNodes.firstNotNullOfOrNull { rn -> extractNewPlatformPaidText(rn.label.trim()) }
                    ?: extractNewPlatformPaidText(rightNodes.joinToString(" ") { it.label.trim() })
            } else {
                extractPaidCents(rightNodes.joinToString(" ") { it.label.trim() })
            }
            if (rightCents != null) return PaidSummaryInfo(rightCents, labelNode.top)
        }
        val hejiNode = visible.firstOrNull { n ->
            n.label.trim().startsWith("合计") &&
                (if (newPlatformPaid) extractNewPlatformPaidText(n.label) != null else extractPaidCents(n.label) != null)
        }
        if (hejiNode != null) {
            val cents = if (newPlatformPaid) extractNewPlatformPaidText(hejiNode.label) else extractPaidCents(hejiNode.label)
            if (cents != null) return PaidSummaryInfo(cents, hejiNode.top)
        }
        return null
    }

    internal fun hasPaidAmountLabel(platform: ShoppingPlatform, visible: List<NodeSnapshot>): Boolean {
        val labels = paidLabelsFor(platform)
        return visible.any { it.isVisibleToUser && paidLabelHead(it.label, labels) != null }
    }

    internal fun extractOrderNoFor(platform: ShoppingPlatform, visible: List<NodeSnapshot>): String? =
        extractOrderNo(visible, if (platform == ShoppingPlatform.TB) tbOrderLabels else orderLabels)

    internal data class VipCompleteBlock(
        val title: String,
        val spec: String?,
        val discountPriceCents: Long,
        val refunded: Boolean,
    )

    internal fun extractVipCompleteBlocks(
        nodes: List<NodeSnapshot>,
        screenW: Int,
        screenH: Int,
    ): List<VipCompleteBlock> {
        val visible = nodes.filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }
        val labels = paidLabelsFor(ShoppingPlatform.VIP)
        val paidTop = visible.filter { paidLabelHead(it.label, labels) != null }.minOfOrNull { it.top } ?: Int.MAX_VALUE
        val orderLabelTop = visible.filter {
            val t = it.label.trim()
            t.startsWith("订单编号") || t.startsWith("订单号")
        }.minOfOrNull { it.top } ?: Int.MAX_VALUE
        val regionBottom = minOf(paidTop, orderLabelTop, if (screenH > 0) screenH else Int.MAX_VALUE)
        if (regionBottom <= 0) return emptyList()

        val shopBottom = visible.filter {
            it.top < regionBottom && (it.label.contains("自营") || it.label.contains("旗舰店")) &&
                !it.label.contains("100%正品") && !it.label.contains("官方自营")
        }.maxOfOrNull { it.bottom } ?: 0
        val bannerBottom = visible.filter { it.top < regionBottom && it.label.contains("100%正品") }.maxOfOrNull { it.bottom } ?: 0
        val winTop = maxOf(shopBottom, bannerBottom)

        val candidateBad = vipCandidateBadWords
        val regionNodes = visible.filter { it.top > winTop && it.top < regionBottom - 10 }
        val cleaned = regionNodes.mapNotNull { n ->
            if (isRefundMarkText(n.label) || n.label.contains("退款完成")) return@mapNotNull null
            if (Regex("""领\s*\d+\s*元券""").containsMatchIn(n.label)) return@mapNotNull null
            cleanTbVipCandidateNode(n, screenW, candidateBad)
        }
        val cleanedLines = groupNodesToLines(cleaned).map { line ->
            Pair(line.minOf { it.top }, line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }.trim())
        }

        val priceRows = groupNodesToLines(regionNodes).mapNotNull { line ->
            val rawRow = line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }
            val m = vipCouponPriceRegex.find(rawRow) ?: return@mapNotNull null
            val cents = Money.parseToCents(m.groupValues[1]) ?: return@mapNotNull null
            if (cents <= 0L) return@mapNotNull null
            val rowTop = line.minOf { it.top }
            val cleanTitle = cleaned.filter { cn -> isSameRow(cn, line.first()) }
                .sortedBy { it.left }.joinToString(" ") { it.label.trim() }
                .trimEnd('.', '…', '．', '·', '：', ':', ' ')
            Triple(rowTop, cleanTitle, cents)
        }.filter { (_, t, _) ->
            t.length >= 4 && !isVipSpecLike(t) && t !in tbVipButtonWords && !isAllButtonTokens(t) &&
                tbVipLabelPrefixExclude.none { prefix -> t.startsWith(prefix) }
        }.sortedBy { it.first }

        val out = ArrayList<VipCompleteBlock>()
        for ((idx, row) in priceRows.withIndex()) {
            val (titleTop, cleanTitle, priceCents) = row
            val nextTitleTop = priceRows.getOrNull(idx + 1)?.first ?: Int.MAX_VALUE
            val endBound = minOf(nextTitleTop - 5, regionBottom)
            if (endBound <= titleTop) continue
            val blockNodes = regionNodes.filter { it.top >= titleTop - 12 && it.top < endBound }
            val refunded = blockNodes.any { n ->
                isRefundMarkText(n.label) || (n.label.contains("退款完成") && n.label.length <= 30)
            }
            val hasBoundary = blockNodes.any { n ->
                val t = n.label.trim().trimEnd('>', '〉', '›', ' ').trim()
                val isVipTagRow = t.contains("安心购") && !t.contains("服务") && !t.contains("含") && t.length <= 18
                val isBoundary = t == "加入购物车" || t == "申请售后" || t == "申请退款" || isVipTagRow || isRefundMarkText(n.label)
                isBoundary && n.top > titleTop + 10 && (screenH <= 0 || n.bottom <= screenH)
            }
            if (!hasBoundary) continue
            val spec = cleanVipSpec(cleanedLines.filter { (lt, _) -> lt > titleTop + 15 && lt < minOf(titleTop + 320, nextTitleTop) }
                .map { it.second }.firstOrNull { isVipSpecLike(it) })
            out.add(VipCompleteBlock(cleanTitle, spec, priceCents, refunded))
        }
        return out
    }

    internal fun buildObservedVipCandidate(
        nodes: List<NodeSnapshot>,
        remark: String,
        amountCents: Long,
        nowMs: Long,
        statusLabel: String,
        orderNo: String?,
    ): OrderCandidate {
        val visible = nodes.filter { it.isVisibleToUser && !it.isPassword }
        val payMethod = PaymentFields.findFieldValue(visible, listOf("支付方式"))
            ?.let { com.qianjiassistant.app.core.ShoppingAccountResolver.cleanPayMethod(it) }
            ?.takeIf { it.isNotBlank() && it != "复制" && '¥' !in it && '￥' !in it }
        val rawTime = PaymentFields.findFieldValue(visible, listOf("付款时间", "支付时间"))
            ?: PaymentFields.findFieldValue(visible, listOf("下单时间"))
        val parsedTime = parseTime(rawTime, nowMs)
        return OrderCandidate(
            source = ShoppingPlatform.VIP.sourceLabel,
            merchant = ShoppingPlatform.VIP.sourceLabel,
            remark = remark,
            amountCents = amountCents,
            payMethod = payMethod,
            orderNo = orderNo ?: extractOrderNo(visible, orderLabels),
            timeMillis = parsedTime ?: nowMs,
            timeEstimated = parsedTime == null,
            statusLabel = statusLabel,
        )
    }

    private fun parseTime(raw: String?, nowMs: Long): Long? {
        PaymentFields.parseRealTransactionTime(raw, nowMs)?.let { return it }
        if (raw.isNullOrBlank()) return null
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.CHINA).apply { isLenient = false }
                fmt.parse(raw.trim())?.let { return it.time }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun normalizeCompactText(t: String): String =
        t.replace(Regex("""\s+"""), "").lowercase(Locale.ROOT).trimEnd('>', '›', '〉', '∨', '⌄')

    private val jdButtonNormSet = setOf(
        "送朋友", "退款/售后", "加购物车", "加入购物车", "评价服务", "评价晒单", "申请售后", "申请退款",
        "ai使用说明", "at使用说明", "使用说明", "查看物流", "再次购买", "追加评价", "联系商家",
    )

    private val jdButtonPhrasesByLen = listOf(
        "退款/售后", "ai使用说明", "at使用说明", "加入购物车", "退款售后",
        "加购物车", "申请售后", "申请退款", "评价服务", "评价晒单", "查看物流",
        "再次购买", "使用说明", "送朋友",
    ).sortedByDescending { it.length }

    private fun isButtonPhraseChain(norm: String): Boolean {
        if (norm.isBlank()) return false
        var i = 0
        while (i < norm.length) {
            val m = jdButtonPhrasesByLen.firstOrNull { norm.startsWith(it, i) } ?: return false
            i += m.length
        }
        return true
    }

    private fun isJdButtonLabel(t: String): Boolean {
        val rawTrim = stripPrivateUseGlyphs(t).trim().trimEnd('>', '›', '〉', ' ').trim()
        if (rawTrim in tbVipButtonWords || rawTrim in noiseExact) return true
        val norm = normalizeCompactText(rawTrim)
        if (norm in jdButtonNormSet) return true
        if (norm.startsWith("ai使用说明") || norm.startsWith("at使用说明")) return true
        if (isButtonPhraseChain(norm)) return true
        val tokens = rawTrim.split(Regex("""[\s,，、|｜]+""")).map { normalizeCompactText(it) }.filter { it.isNotEmpty() }
        return tokens.size >= 2 && tokens.all { it in jdButtonNormSet || it in setOf("送朋友", "退款/售后", "加购物车", "评价服务") }
    }

    private fun containsJdForbiddenTitleFragment(t: String): Boolean {
        val compact = t.replace(Regex("""\s+"""), "")
        return compact.contains("使用说明") || compact.contains("送朋友") || compact.contains("评价服务") ||
            compact.contains("评价晒单") || compact.lowercase(Locale.ROOT).contains("at使用") ||
            compact.contains("售后进度") || compact.contains("快速解决")
    }

    private fun isInvalidJdRemark(remark: String): Boolean {
        val s = remark.trim()
        if (s.length < 2 || s == "京东" || s == "未设置") return true
        return containsJdForbiddenTitleFragment(s)
    }

    private val jdToHandPriceRegex = Regex("""到手\s*[¥￥]\s*\d+(?:\.\d{1,2})?""")

    private fun cleanJdCandidateText(raw: String): String? {
        var t = stripPrivateUseGlyphs(raw).trim()
        if (t.isBlank()) return null
        t = jdToHandPriceRegex.replace(t, " ")
        t = discountAmountRegex.replace(t, " ")
        t = discountBracketRegex.replace(t, " ")
        t = tbVipPriceFragRegex.replace(t, " ")
        t = Regex("""\s*[×xX]\s*\d+\s*$""").replace(t, " ").trim()
        t = t.replace("到手", " ").trim().trimEnd('∨', '⌄', '√', 'v', 'V', '①', '②', '③').trim()
        t = t.replace(Regex("""^(京东超市|自营)\s*"""), "").trim().trimEnd('.', '…', '：', ':', '①').trim()
        if (t.isBlank() || t.all { it.isDigit() }) return null
        if (isJdButtonLabel(t) || containsJdForbiddenTitleFragment(t)) return null
        if (t in noiseExact || t.startsWith("数量") || t.contains("无理由") || t.contains("价保") || t.contains("退货包运费")) return null
        if (t.contains("旗舰店") || t.contains("专营店") || t.contains("无门槛券") || t.contains("共减") || t.contains("优惠解析")) return null
        if (t.contains("回头客") || t.contains("近90天") || t.startsWith("进店") || t.contains("退货率") || t.contains("月销")) return null
        if (t in PAID_STATUS_WORDS || t in negativeStatusWords) return null
        return t.trimEnd('.', '…', '：', ':').trim().takeIf { it.isNotEmpty() }
    }

    private fun isNoiseRowText(t: String): Boolean =
        cleanJdCandidateText(t) == null

    private val pddButtonWords = setOf("分享商品", "联系商家", "申请退款", "退款/售后", "申请售后")
    private val pddExtraButtonWords = setOf(
        "去领取", "待领取", "展开", "复制", "更多", "查看物流", "再次拼单", "立即评价", "立即购买", "发起拼单", "去拼单",
    )
    private val pddPureLabelWords = setOf("实付", "实付款", "实付金额", "先用后付", "免运费", "(免运费)", "（免运费）")
    private val pddBadgeExact = setOf("百亿补贴", "品牌", "官方正品", "品牌认证")
    private val pddPriceFragmentRegex = Regex("""[¥￥]\s*\d+(?:\.\d{1,2})?""")
    private val pddQtyTailRegex = Regex("""[×xX]\s*\d+\s*$""")
    private val pddCountRegex = Regex("""共\s*(\d+)\s*件""")

    private fun isPddAddressText(t: String): Boolean =
        t.startsWith("详细地址") || t.startsWith("收货地址") || t.startsWith("订单号") ||
            t.startsWith("订单编号") || t.startsWith("商品快照") || t.contains("****") ||
            t.contains("幢") || t.contains("号楼") || t.contains("栋") || t.contains("门牌")

    private fun extractPddProductInfo(
        nodes: List<NodeSnapshot>,
        screenW: Int,
        paidTop: Int,
    ): Triple<List<String>, String?, Int?> {
        val btnCandidates = nodes.filter { it.top < paidTop && it.label.trim() in pddButtonWords }.sortedBy { it.top }
        var btnTop: Int? = null
        for (seed in btnCandidates) {
            val cySeed = (seed.top + seed.bottom) / 2
            val group = btnCandidates.filter { abs((it.top + it.bottom) / 2 - cySeed) <= 50 }
            if (group.size >= 2) {
                btnTop = group.minOf { it.top }
                break
            }
        }
        val btnLineTop = btnTop ?: (paidTop - (screenW * 0.13).toInt())

        val defaultWinTop = btnLineTop - (screenW * 0.28).toInt()
        val promoBottom = nodes.filter {
            it.top < btnLineTop && it.bottom < btnLineTop - (screenW * 0.1).toInt() &&
                (it.label.contains("无门槛券") || it.label.contains("拼单送好礼") || it.label.contains("送好礼") ||
                    it.label.contains("待领取") || it.label.trim().startsWith("去领取"))
        }.maxOfOrNull { it.bottom }
        val winTop = maxOf(
            btnLineTop - (screenW * 0.46).toInt(),
            if (promoBottom != null) promoBottom + 4 else defaultWinTop,
        )

        val thumbRightLimit = (screenW * 0.25).toInt()
        val thumbLeftLimit = (screenW * 0.22).toInt()
        val keptNodes = nodes.filter { it.top >= winTop && it.top < btnLineTop }.mapNotNull { n ->
            var t = stripPrivateUseGlyphs(n.label).trim()
            if (n.right < thumbRightLimit) return@mapNotNull null
            if (t.isBlank() || isPddAddressText(t)) return@mapNotNull null
            if (t.contains("旗舰店") || t.contains("专营店") || t.contains("专卖店") || t.contains("官方旗舰")) return@mapNotNull null
            if (t in pddButtonWords || t in pddExtraButtonWords || t in pddBadgeExact) return@mapNotNull null
            if (t.contains("无门槛券") || t.contains("拼单送好礼") || t.contains("送好礼") || t.contains("待领取")) return@mapNotNull null
            if (t.contains("价保") || t.contains("退货包运费") || t.contains("无理由") || t in negativeStatusWords) return@mapNotNull null
            t = pddPriceFragmentRegex.replace(t, " ")
            t = pddQtyTailRegex.replace(t, " ").replace(puaGlyphRegex, " ").trim()
            if (t.length < 2 || t.all { it.isDigit() } || t in pddPureLabelWords) return@mapNotNull null
            if (n.left < thumbLeftLimit && t.length <= 10) return@mapNotNull null
            NodeSnapshot(text = t, left = n.left, top = n.top, right = n.right, bottom = n.bottom)
        }.sortedWith(compareBy({ it.top }, { it.left }))

        val lines = mutableListOf<MutableList<NodeSnapshot>>()
        for (n in keptNodes) {
            val last = lines.lastOrNull()
            if (last != null && isSameRow(n, last.first())) last.add(n) else lines.add(mutableListOf(n))
        }
        val rows = lines.map { line -> line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }.trim() }
            .filter { it.isNotEmpty() }
        if (rows.isEmpty()) return Triple(emptyList(), null, null)

        val row0 = rows[0]
        val row1 = rows.getOrNull(1)
        val row2 = rows.getOrNull(2)
        val titleText: String
        val specCandidate: String?
        when {
            row1 != null && (row1.endsWith("…") || row1.endsWith("...")) -> {
                titleText = row0 + row1
                specCandidate = row2
            }
            row1 != null && row2 != null && row1.length >= 16 && row2.length < row1.length -> {
                titleText = row0 + row1
                specCandidate = row2
            }
            else -> {
                titleText = row0
                specCandidate = row1
            }
        }
        val cleanSpec = specCandidate?.replace(puaGlyphRegex, " ")?.trim()?.takeIf { s ->
            s.length >= 2 && s !in pddButtonWords && s !in pddExtraButtonWords &&
                '¥' !in s && '￥' !in s && !s.contains("待领取") && !s.contains("旗舰店") && !isPddAddressText(s)
        }?.take(24)
        val countHint = nodes.mapNotNull { pddCountRegex.find(it.label)?.groupValues?.get(1)?.toIntOrNull() }
            .firstOrNull { it > 0 }
        return Triple(listOf(titleText), cleanSpec, countHint)
    }

    private fun extractProductInfo(
        platform: ShoppingPlatform,
        nodes: List<NodeSnapshot>,
        screenW: Int,
        paidTop: Int,
        baseAmountCents: Long?,
    ): ProductExtract {
        return when (platform) {
            ShoppingPlatform.PDD -> {
                val t = extractPddProductInfo(nodes, screenW, paidTop)
                ProductExtract(t.first, t.second, t.third)
            }
            ShoppingPlatform.TB -> extractTbProductExtract(nodes, screenW, paidTop, baseAmountCents)
            ShoppingPlatform.VIP -> extractVipProductExtract(nodes, screenW, paidTop, baseAmountCents)
            ShoppingPlatform.JD -> extractJdProductExtract(nodes, screenW, paidTop)
        }
    }

    private fun extractJdProductExtract(
        nodes: List<NodeSnapshot>,
        screenW: Int,
        paidTop: Int,
    ): ProductExtract {
        val btnNodes = nodes.filter { it.top < paidTop && isJdButtonLabel(it.label) }.sortedBy { it.top }
        var prodBottom: Int? = null
        for (seed in btnNodes) {
            val cySeed = (seed.top + seed.bottom) / 2
            val group = btnNodes.filter { abs((it.top + it.bottom) / 2 - cySeed) <= 50 }
            if (group.size >= 2) {
                prodBottom = group.minOf { it.top }
                break
            }
        }
        val bottomBound = prodBottom ?: (paidTop - 20)
        val shopBottom = nodes.filter { (it.label.contains("旗舰店") || it.label.contains("生活馆")) && it.top < bottomBound }
            .maxOfOrNull { it.bottom } ?: 0

        val countFromLabel = nodes.mapNotNull { n ->
            Regex("""^共\s*(\d+)\s*件$""").find(n.label.trim())?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0

        val qtyNodes = nodes.filter {
            it.label.trim().startsWith("数量") && it.top > shopBottom && it.top < bottomBound
        }.sortedBy { it.top }
        if (qtyNodes.isNotEmpty()) {
            val titles = mutableListOf<String>()
            for (qn in qtyNodes) {
                val titleNode = nodes.filter { n ->
                    n.left > screenW * 0.20 && n.top >= qn.top - 220 && n.top <= qn.top - 10 &&
                        n.top > shopBottom && cleanJdCandidateText(n.label) != null
                }.maxByOrNull { it.top }
                val cleanTitle = titleNode?.let { cleanJdCandidateText(it.label) }
                if (cleanTitle != null) titles.add(cleanTitle)
            }
            val specRaw = qtyNodes.first().label
                .replace(qtySpecPrefixRegex, "").trim()
                .trimEnd('∨', '⌄', '√', 'v', '.', '…', '：', ':').trim()
            val cleanSpec = specRaw.takeIf {
                it.isNotBlank() && !isJdButtonLabel(it) && !containsJdForbiddenTitleFragment(it) && '¥' !in it && '￥' !in it
            }?.take(24)
            if (titles.isNotEmpty()) {
                return ProductExtract(titles.distinct(), cleanSpec, maxOf(titles.size, countFromLabel).coerceAtLeast(1).takeIf { titles.size > 1 })
            }
        }

        val rowTexts = nodes.filter {
            it.top > shopBottom && it.top < bottomBound - 10 && cleanJdCandidateText(it.label) != null
        }.mapNotNull { cleanJdCandidateText(it.label) }.distinct()
        return ProductExtract(rowTexts, null, if (rowTexts.size > 1) rowTexts.size else null)
    }

    private val tbVipPriceFragRegex = Regex("""[¥￥]\s*\d+(?:\.\d{1,2})?""")
    private val afterCouponFragRegex = Regex("""优惠后\s*[¥￥]?\s*\d+(?:\.\d{1,2})?""")
    private val qtyEndFragRegex = Regex("""\s*[×xX]\s*\d+\s*$""")
    private val tbVipButtonWords = setOf(
        "申请售后", "加入购物车", "再买一单", "查看物流", "延长收货", "晒单", "追评", "追加评价",
        "联系客服", "店铺客服", "申请退款", "分享商品", "评价", "闲鱼转卖", "我要退款", "申请价保",
        "催促配送", "确认收货", "删除订单", "退款", "客服", "更多", "店铺", "收藏", "购物车", "领券购买",
        "立即购买", "立即抢", "找朋友付", "取消订单", "加购物车", "备忘", "备注", "退款完成",
        "送朋友", "评价服务", "评价晒单", "Ai 使用说明", "AI 使用说明", "At使用说明", "At 使用说明",
    )

    private fun isAllButtonTokens(text: String): Boolean {
        val tokens = text.split(' ').map { it.trim('>', '〉', ']', '[', '｜', '|').trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { t ->
            t in tbVipButtonWords || t.startsWith("付款") || t.startsWith("超V特卖价") || t == "领券购买"
        }
    }

    private fun stripPriceAndQty(raw: String): String {
        var t = discountBracketRegex.replace(raw, " ")
        t = discountAmountRegex.replace(t, " ")
        t = afterCouponFragRegex.replace(t, " ")
        t = tbVipPriceFragRegex.replace(t, " ")
        t = t.replace("优惠后", " ").replace("实付价", " ")
        t = qtyEndFragRegex.replace(t, " ").trim().trimEnd('√').trim()
        return t
    }

    private fun groupNodesToLines(cleaned: List<NodeSnapshot>): List<List<NodeSnapshot>> {
        val sorted = cleaned.sortedWith(compareBy({ it.top }, { it.left }))
        val lines = mutableListOf<MutableList<NodeSnapshot>>()
        for (n in sorted) {
            val last = lines.lastOrNull()
            if (last != null && isSameRow(n, last.first())) last.add(n) else lines.add(mutableListOf(n))
        }
        return lines.map { it.toList() }
    }

    private fun groupNodesToRowTexts(cleaned: List<NodeSnapshot>): List<String> =
        groupNodesToLines(cleaned).map { line -> line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }.trim() }
            .filter { it.isNotEmpty() }

    private val tbVipLabelPrefixExclude = listOf(
        "详细地址", "收货地址", "送至", "订单编号", "订单号", "交易编号", "订单信息", "商品快照",
        "商品总金额", "商品总价", "运费", "应付", "需付款", "店铺优惠", "平台优惠", "合计", "共减",
        "实付", "订单保障", "优惠解析", "价格明细", "修改", "订单已",
    )

    private fun cleanTbVipCandidateNode(n: NodeSnapshot, screenW: Int, extraBadWords: List<String>): NodeSnapshot? {
        var t = stripPrivateUseGlyphs(n.label).trim()
        if (t.isBlank() || n.right < (screenW * 0.22).toInt()) return null
        if (n.left < (screenW * 0.28).toInt() && n.right < (screenW * 0.30).toInt()) return null
        if (t.contains("物流服务") || t.contains("商品体验") || t.contains("售后服务") || t.contains("已下架") || t.contains("相似款")) return null
        if (t.endsWith("旗舰店") || t.endsWith("旗航店") || t.endsWith("专营店") || t.endsWith("专卖店")) return null
        val selNorm = t.removeSuffix("未选中").removeSuffix("已选中").trim()
        if (t in setOf("返回", "跳往搜索页", "搜索订单", "搜索", "筛选", "订单管理", "管理", "全部订单", "订单详情") ||
            selNorm in setOf("全部", "购物", "闪购", "飞猪", "待付款", "待收货", "待发货", "退款/售后") ||
            (t.startsWith("消息") && t.endsWith("按钮")) || t == "ꈝ"
        ) return null
        if (tbVipLabelPrefixExclude.any { t.startsWith(it) }) return null
        if (t.contains("****") || t.contains("***") || t.contains("幢") || t.contains("号楼") || t.contains("门牌") || t.contains("号码保护")) return null
        if (t.contains("无门槛") || t.contains("送好礼") || (t.contains("领券") && t.length <= 14) || t.contains("回头客") || t.contains("好评率")) return null
        if (isAllButtonTokens(t)) return null
        if (t.contains("使用说明") || t.contains("送朋友") || t.contains("评价服务")) return null
        if (t.contains("为你推荐") || t.contains("商品下架") || t.trim().startsWith("直播中")) return null
        val stripped = stripPriceAndQty(t)
        if (stripped.isBlank() || stripped.all { it.isDigit() || it in " .-—" } || stripped in setOf("优惠", "优惠后", "实付", "明细")) return null
        if (extraBadWords.any { stripped.contains(it) }) return null
        return NodeSnapshot(text = stripped, left = n.left, top = n.top, right = n.right, bottom = n.bottom)
    }

    private fun isVipSpecLike(r: String): Boolean {
        if (isRefundMarkText(r)) return false
        return r.contains('；') || r.contains(';') || r.contains("尺寸") ||
            Regex("""\d+(\.\d+)?\s*[xX×]\s*\d+""").containsMatchIn(r) ||
            (r.length <= 7 && !r.contains("【") && !r.endsWith("...") && !r.endsWith("…") && !r.contains("..") &&
                !r.contains("元") && !r.contains("券"))
    }

    private val vipCouponPriceRegex = Regex("""优惠后\s*[¥￥]\s*(\d+(?:\.\d{1,2})?)""")
    private val vipCandidateBadWords = listOf(
        "安心购", "无理由", "唯爱心", "质保", "价保", "无忧", "回购立减",
        "物流服务", "商品体验", "售后服务", "已下架", "相似款", "为您找到",
    )
    private val heartDecorRegex = Regex("""[❤♥❥❣]️?""")

    private fun cleanVipSpec(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val parts = heartDecorRegex.replace(raw, " ")
            .split('；', ';')
            .map { it.trim().trimEnd('；', ';', ' ').trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return parts.joinToString("；").ifBlank { null }?.take(24)
    }

    private class VipItemBlock(
        val title: String,
        val top: Int,
        val spec: String?,
        val endTop: Int,
        val refunded: Boolean,
        val priceCents: Long?,
    )

    private class TbItemBlock(
        val title: String,
        val top: Int,
        val spec: String?,
        val endTop: Int,
        val refunded: Boolean,
        val priceCents: Long?,
        val refundCashCents: Long?,
    )

    private fun extractVipProductExtract(
        nodes: List<NodeSnapshot>,
        screenW: Int,
        paidTop: Int,
        baseAmountCents: Long?,
    ): ProductExtract {
        val shopBottom = nodes.filter {
            it.top < paidTop && (it.label.contains("自营") || it.label.contains("旗舰店") || it.label.contains("旗航店")) &&
                !it.label.contains("100%正品") && !it.label.contains("官方自营")
        }.maxOfOrNull { it.bottom } ?: 0
        val bannerBottom = nodes.filter { it.top < paidTop && it.label.contains("100%正品") }.maxOfOrNull { it.bottom } ?: 0
        val winTop = maxOf(shopBottom, bannerBottom).let { b -> if (b > 0) b else paidTop - (screenW * 0.6).toInt() }

        val candidateBad = vipCandidateBadWords
        val tagNodes = nodes.filter {
            it.top > winTop && it.top < paidTop - 10 && it.label.contains("安心购") &&
                !it.label.contains("服务") && !it.label.contains("含")
        }.sortedBy { it.top }
        val refundMarkNodes = nodes.filter {
            it.top > winTop && it.top < paidTop + 10 &&
                (isRefundMarkText(it.label) || (it.label.contains("退款完成") && it.label.length <= 30))
        }

        val cleaned = nodes.filter { it.top > winTop && it.top < paidTop - 12 }.mapNotNull { n ->
            if (isRefundMarkText(n.label)) return@mapNotNull null
            if (n.label.contains("退款完成")) return@mapNotNull null
            if (Regex("""领\s*\d+\s*元券""").containsMatchIn(n.label)) return@mapNotNull null
            cleanTbVipCandidateNode(n, screenW, candidateBad)
        }
        val lines = groupNodesToLines(cleaned)
        val lineData = lines.map { line ->
            val t = line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }.trim()
            Pair(line.minOf { it.top }, t)
        }.filter { it.second.isNotEmpty() }

        if (tagNodes.isNotEmpty()) {
            val blocks = tagNodes.mapIndexed { idx, tag ->
                val prevTop = if (idx == 0) winTop else tagNodes[idx - 1].top
                val blockLines = lineData.filter { (lt, _) -> lt > prevTop + 10 && lt < tag.top - 5 }
                val titleRow = blockLines.firstOrNull { (_, txt) -> !isVipSpecLike(txt) && txt.length >= 4 }?.second
                val specRow = blockLines.firstOrNull { (_, txt) -> isVipSpecLike(txt) }?.second
                val refunded = refundMarkNodes.any { rm -> kotlin.math.abs(rm.top - tag.top) <= 110 || rm.top in prevTop..(tag.top + 60) }
                val blockRawNodes = nodes.filter { it.top > prevTop + 10 && it.top < tag.top - 5 }
                val priceLines = groupNodesToLines(blockRawNodes).map { line -> line.sortedBy { it.left }.joinToString(" ") { it.label.trim() } }
                val priceCents = priceLines.firstNotNullOfOrNull { row ->
                    vipCouponPriceRegex.find(row)?.groupValues?.get(1)?.let { num -> Money.parseToCents(num) }
                }
                VipItemBlock(titleRow.orEmpty(), prevTop, cleanVipSpec(specRow), tag.top, refunded, priceCents)
            }.filter { b -> b.title.isNotBlank() && b.title.length >= 4 && !isVipSpecLike(b.title) }

            if (blocks.isNotEmpty()) {
                return buildVipProductResult(blocks, nodes, baseAmountCents)
            }
        }

        val titleEntries = lineData.filter { (top, txt) -> !isVipSpecLike(txt) && txt.length >= 4 }
        if (titleEntries.isEmpty()) return ProductExtract(emptyList(), null, null)

        val blocks = titleEntries.mapIndexed { idx, (top, txt) ->
            val endTop = titleEntries.getOrNull(idx + 1)?.first ?: paidTop
            val specsInBlock = lineData.filter { (lineTop, lineTxt) ->
                lineTop > top + 15 && lineTop < minOf(top + 300, endTop) && isVipSpecLike(lineTxt)
            }
            val spec = cleanVipSpec(specsInBlock.firstOrNull()?.second)
            val blockRawNodes = nodes.filter { it.top >= top - 20 && it.top < endTop - 5 }
            val refunded = blockRawNodes.any { isRefundMarkText(it.label) || (it.label.contains("退款完成") && it.label.length <= 30) }
            val priceLines = groupNodesToLines(blockRawNodes).map { line -> line.sortedBy { it.left }.joinToString(" ") { it.label.trim() } }
            val priceCents = priceLines.firstNotNullOfOrNull { row ->
                vipCouponPriceRegex.find(row)?.groupValues?.get(1)?.let { num -> Money.parseToCents(num) }
            }
            VipItemBlock(txt, top, spec, endTop, refunded, priceCents)
        }.filter { b -> isVipSpecLike(b.title).not() && b.title !in tbVipButtonWords && b.title.length >= 4 }

        return buildVipProductResult(blocks, nodes, baseAmountCents)
    }

    private fun buildVipProductResult(
        blocks: List<VipItemBlock>,
        nodes: List<NodeSnapshot>,
        baseAmountCents: Long?,
    ): ProductExtract {

        if (blocks.isEmpty()) return ProductExtract(emptyList(), null, null)
        if (blocks.all { it.refunded }) {
            return ProductExtract(emptyList(), null, null, allRefunded = true)
        }
        val kept = blocks.filter { !it.refunded }
        val titles = kept.map { it.title }.distinct()
        val firstSpec = kept.first().spec
        if (kept.size == blocks.size) {
            val countHint = nodes.mapNotNull { pddCountRegex.find(it.label)?.groupValues?.get(1)?.toIntOrNull() }
                .firstOrNull { it > 0 } ?: titles.size
            return ProductExtract(titles, firstSpec, if (titles.size > 1) countHint else null)
        }

        val net = computeBlocksNetPaid(
            blocks.map { BlockNetPaidInput(it.refunded, it.priceCents, null) },
            baseAmountCents ?: 0L,
            isVip = true,
        )
        return ProductExtract(titles, firstSpec, titles.size, overrideAmountCents = net.amountCents)
    }

    internal data class BlockNetPaidInput(
        val refunded: Boolean,
        val discountPriceCents: Long?,
        val refundCashCents: Long?,
    )

    internal data class BlockNetResult(
        val allRefunded: Boolean,
        val amountCents: Long?,
    )

    internal fun computeBlocksNetPaid(
        blocks: List<BlockNetPaidInput>,
        basePaidCents: Long,
        isVip: Boolean,
    ): BlockNetResult {
        if (blocks.isEmpty()) return BlockNetResult(false, null)
        if (blocks.all { it.refunded }) return BlockNetResult(true, null)
        val kept = blocks.filter { !it.refunded }
        if (kept.size == blocks.size) return BlockNetResult(false, basePaidCents)
        if (isVip) {
            val keptSum = kept.sumOf { it.discountPriceCents ?: 0L }
            val allSum = blocks.sumOf { it.discountPriceCents ?: 0L }
            val ratio = if (keptSum > 0L && allSum > 0L) {
                kotlin.math.round(basePaidCents.toDouble() * keptSum.toDouble() / allSum.toDouble()).toLong()
            } else {
                0L
            }
            val amt = when {
                ratio > 0L && Money.isValidBillAmountCents(ratio) -> ratio
                keptSum > 0L && Money.isValidBillAmountCents(keptSum) -> keptSum
                else -> basePaidCents
            }
            return BlockNetResult(false, amt)
        }
        val refundCashSum = blocks.filter { it.refunded }.mapNotNull { it.refundCashCents }.sum()
        val keptPriceSum = kept.sumOf { it.discountPriceCents ?: 0L }
        val amt = when {
            refundCashSum > 0L && basePaidCents - refundCashSum > 0L -> basePaidCents - refundCashSum
            keptPriceSum > 0L -> keptPriceSum
            else -> basePaidCents
        }
        return BlockNetResult(false, amt)
    }

    private val tbServiceTagExactWords = setOf(
        "破损包退", "上门换新", "过敏包退", "退货包运费", "退货宝", "极速退款", "运费险",
        "大促价保", "价保", "无理由退换", "7天无理由退换", "只换不修", "假一赔四", "假一赔十",
    )
    private val daysPriceProtectRegex = Regex("""^\d+天价保$""")
    private val daysNoReasonRegex = Regex("""^\d+天无理由.*""")

    private fun isTbServiceTagNode(raw: String): Boolean {
        val t = raw.trim().trimEnd('>', '›', '〉', ' ').trim()
        return t in tbServiceTagExactWords || daysPriceProtectRegex.matches(t) || daysNoReasonRegex.matches(t)
    }

    private fun extractTbProductExtract(
        nodes: List<NodeSnapshot>,
        screenW: Int,
        paidTop: Int,
        baseAmountCents: Long?,
    ): ProductExtract {
        val shopBottom = nodes.filter { n ->
            val t = n.label.trim()
            n.top < paidTop && !t.contains("官方自营") && (
                listOf("旗舰店", "专营店", "专卖店", "企业店", "官方旗舰", "官方店").any { t.contains(it) } ||
                    t == "天猫超市" || t.startsWith("直播中") ||
                    t.contains("好评率") || t.contains("回头客超")
                )
        }.maxOfOrNull { it.bottom } ?: 0
        val summaryExactLabels = setOf("商品总价", "商品总金额")
        val estScreenH = (nodes.maxOfOrNull { it.bottom } ?: (paidTop + 600)).coerceAtLeast(paidTop + 400)
        val nearSummaryLower = (paidTop - (estScreenH * 0.25f).toInt()).coerceAtLeast(0)
        var summaryTop = nodes.filter { n ->
            val lt = n.label.trim().trimEnd(':', '：').trim()
            n.top in nearSummaryLower..paidTop && lt in summaryExactLabels &&
                nodes.none { m -> m !== n && m.top > n.bottom && m.top < paidTop && m.label.contains("实付价") }
        }.minOfOrNull { it.top } ?: paidTop
        val winTop = if (shopBottom > 0) shopBottom else (paidTop - (screenW * 0.75).toInt()).coerceAtLeast(0)
        if (summaryTop <= winTop) summaryTop = paidTop
        val candidateBad = listOf(
            "大促价保", "假一赔", "退货宝", "极速退款", "无理由", "运费险", "价格明细", "退款成功",
            "百亿补贴", "店铺券", "官方立减", "淘金币", "红包抵", "回头客优惠", "好评率", "直播中",
        )
        val cleaned = nodes.filter { it.top > winTop && it.top < summaryTop - 10 }.mapNotNull { n ->
            val rawLabel = n.label.trim()
            if (rawLabel.startsWith("店铺优惠") || rawLabel.startsWith("平台优惠") || rawLabel.startsWith("回头客优惠")) return@mapNotNull null
            if (isRefundMarkText(n.label) || isTbServiceTagNode(n.label)) return@mapNotNull null
            cleanTbVipCandidateNode(n, screenW, candidateBad)
        }

        val qtyAnchorNodes = nodes.filter { it.label.contains("实付价") && it.top > winTop && it.top < summaryTop }.sortedBy { it.top }
        if (qtyAnchorNodes.isNotEmpty()) {
            val rawItems = mutableListOf<TbItemBlock>()
            val titleSpecPairs = mutableListOf<Triple<String, Int, String?>>()
            for ((idx, anchor) in qtyAnchorNodes.withIndex()) {
                val prevBound = if (idx == 0) winTop else qtyAnchorNodes[idx - 1].bottom
                val above = cleaned.filter { it.top >= prevBound && it.top < anchor.top - 10 }
                val rowTexts = groupNodesToLines(above).map { line ->
                    line.sortedBy { it.left }.joinToString(" ") { it.label.trim() }.trim()
                }.filter { txt ->
                    txt.isNotBlank() && !isAllButtonTokens(txt) &&
                        !txt.split(' ').all { token -> isTbServiceTagNode(token) }
                }
                if (rowTexts.isEmpty()) continue
                val titleText = rowTexts.first()
                val titleTop = above.minOfOrNull { it.top } ?: (anchor.top - 200)
                val specText = if (rowTexts.size >= 2) rowTexts.last() else null
                val cleanSpec = specText?.trimEnd('.', '…', '：', ':')?.take(24)?.takeIf {
                    it.isNotBlank() && !isRefundMarkText(it) && !it.contains("退款完成")
                }
                if (titleText.isNotBlank()) {
                    titleSpecPairs.add(Triple(titleText, titleTop, cleanSpec))
                }
            }
            for ((idx, pair) in titleSpecPairs.withIndex()) {
                val startTop = pair.second
                val endTop = titleSpecPairs.getOrNull(idx + 1)?.second ?: summaryTop
                val blockRaw = nodes.filter { it.top >= startTop - 10 && it.top < endTop - 5 }
                val refundRows = blockRaw.filter { isRefundMarkText(it.label) || (it.label.contains("退款成功") && !it.label.contains("退款何时")) }
                val refunded = refundRows.isNotEmpty()
                val refundCash = if (refunded) extractRefundCashCents(refundRows.map { it.label.trim() }) else null
                val priceCents = blockRaw.mapNotNull { n ->
                    Regex("""实付价\s*[¥￥?]\s*(\d+(?:\.\d{1,2})?)""").find(n.label)
                        ?.groupValues?.get(1)?.let { num -> Money.parseToCents(num) }
                }.firstOrNull()
                rawItems.add(TbItemBlock(pair.first, startTop, pair.third, endTop, refunded, priceCents, refundCash))
            }
            val validBlocks = rawItems.filter { it.title.isNotBlank() && !isAllButtonTokens(it.title) && !it.title.contains("使用说明") }
            if (validBlocks.isNotEmpty()) {
                if (validBlocks.all { it.refunded }) {
                    return ProductExtract(emptyList(), null, null, allRefunded = true)
                }
                val kept = validBlocks.filter { !it.refunded }
                val titles = kept.map { it.title }.distinct()
                val spec = kept.first().spec
                if (kept.size == validBlocks.size) {
                    val countHint = nodes.mapNotNull { pddCountRegex.find(it.label)?.groupValues?.get(1)?.toIntOrNull() }
                        .firstOrNull { it > 0 } ?: titles.size
                    return ProductExtract(titles, spec, if (titles.size > 1) countHint else null)
                }
                val net = computeBlocksNetPaid(
                    validBlocks.map { BlockNetPaidInput(it.refunded, it.priceCents, it.refundCashCents) },
                    baseAmountCents ?: 0L,
                    isVip = false,
                )
                return ProductExtract(titles, spec, titles.size, overrideAmountCents = net.amountCents)
            }
        }

        val rows = groupNodesToRowTexts(cleaned)
        if (rows.isEmpty()) return ProductExtract(emptyList(), null, null)
        val titleRow = rows.firstOrNull { r ->
            !isVipSpecLike(r) && !r.contains("；") && !r.contains(";") && !Regex("""^\d+[×xX]\d+$""").matches(r)
        } ?: rows.first()
        val spec = rows.firstOrNull { it != titleRow }?.take(24)
        val countHint = nodes.mapNotNull { pddCountRegex.find(it.label)?.groupValues?.get(1)?.toIntOrNull() }
            .firstOrNull { it > 0 }
        return ProductExtract(listOf(titleRow), spec, countHint)
    }
}
