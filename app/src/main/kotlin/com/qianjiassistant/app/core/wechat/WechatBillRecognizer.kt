package com.qianjiassistant.app.core.wechat

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.ParsedPayment
import com.qianjiassistant.app.core.PaymentFields
import com.qianjiassistant.app.core.PaymentPageType

data class WechatEvaluation(
    val result: PageRecognition,
    val wechatPageType: WechatPageType,
    val skipAction: String? = null,
)

object WechatBillRecognizer {
    private val currencyOrDecimalRegex = Regex("""([+-]?\s*[¥￥]\s*\d[\d,]*(?:\.\d{1,2})?|[-+]\s*\d[\d,]*\.\d{1,2}|\d[\d,]*\.\d{1,2})""")
    private val integerMoneyRegex = Regex("""(?:[¥￥]\s*(\d[\d,]*)|(\d[\d,]*)\s*元)""")
    private val inlineLabeledAmountRegex = Regex("""^(?:实付金额|实际支付|支出|收入)[：:，,]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)\s*元?$""")
    private val lineAmountPrefixRegex = Regex("""^金额\s*[-+]?[¥￥]\s*(\d[\d,]*\.\d{1,2})\s*元?$""")
    private val couponInlineRegex = Regex("""(?:共优惠|立减)\s*[¥￥]\s*(\d+\.\d{1,2})""")
    private val standaloneYenDec2Regex = Regex("""^[¥￥]\s*\d+\.\d{2}$""")
    private val orderCandidateRegex = Regex("""^[0-9a-zA-Z]{14,32}$""")
    private val transferWaitTitleRegexes = listOf(Regex("""^待(.*)收款$"""), Regex("""^(.*)已收款$"""))
    private val dateTimeRegex = Regex("""^\d{4}[-./年]\d{1,2}[-./月]\d{1,2}(?:日)?(?:\s*\d{2}:\d{2}(?::\d{2})?)?$""")
    private val paySuccessTitleRegex = Regex("""^待(.*)确认收款$""")

    private val incomeTitlePrefixes = listOf("转账-来自", "经营收款-来自", "微信红包-来自", "二维码收款-")
    private val pageTitlePrefixes = listOf(
        "扫二维码付款-", "微信红包-来自", "微信红包-发给", "转账-来自", "经营收款-来自", "二维码收款-", "转账-",
    )

    fun parse(root: NodeSnapshot, eventTimeMillis: Long, settings: AppSettings): PageRecognition =
        evaluate(root, eventTimeMillis, settings).result

    fun evaluateOcrSpans(
        spans: List<com.qianjiassistant.app.core.ocr.OcrSpan>,
        screenW: Int,
        screenH: Int,
        eventTimeMillis: Long,
        settings: AppSettings,
    ): WechatEvaluation {
        val texts = spans.map { it.text.trim() }.filter { it.isNotEmpty() }
        // 密码页/密码键盘文字硬拦截：绝不进入金额解析，也不把密码相关原文写入任何调试字段。
        val hasPasswordHint = texts.any { t ->
            t.contains("密码框") || t.contains("支付密码") || t.contains("请输入密码") ||
                (t.contains("密码") && t.contains("键盘"))
        }
        val digitKeyCount = texts.count { it in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0") }
        val looksKeyboard = digitKeyCount >= 6 && texts.any { it.contains("付款方式") || it.contains("完成") }
        if (hasPasswordHint || looksKeyboard) {
            return WechatEvaluation(
                PageRecognition.SilentSkip("ocr_password_guard"),
                WechatPageType.WechatPayPassword,
            )
        }
        val root = NodeSnapshot(
            text = "", left = 0, top = 0, right = screenW, bottom = screenH, className = "android.widget.FrameLayout",
            children = spans.filter { it.text.isNotBlank() }.map { s ->
                NodeSnapshot(
                    text = s.text, left = s.l, top = s.t, right = s.r, bottom = s.b,
                    className = "android.widget.TextView", isVisibleToUser = true,
                )
            },
        )
        return evaluateOcrWithBillParserFallback(root, spans, screenH, eventTimeMillis, settings)
    }

    private fun evaluateOcrWithBillParserFallback(
        root: NodeSnapshot,
        spans: List<com.qianjiassistant.app.core.ocr.OcrSpan>,
        screenH: Int,
        eventTimeMillis: Long,
        settings: AppSettings,
    ): WechatEvaluation {
        val first = evaluate(root, eventTimeMillis, settings)
        val genericMerchants = setOf("", "微信", "微信支付", "待核对商户", "未知商户", "商户")
        if (first.result is PageRecognition.Parsed) {
            val pay = first.result.payment
            if (pay.merchant in genericMerchants || pay.remark.isBlank()) {
                val ext = com.qianjiassistant.app.core.ocr.OcrBillParser.parseWeChat(spans, eventTimeMillis, roiHeightPx = screenH)
                if (ext != null && ext.pageConfirmed && ext.amountCents == pay.amountCents && ext.merchant.isNotBlank()) {
                    val enriched = pay.copy(
                        merchant = if (pay.merchant in genericMerchants) ext.merchant else pay.merchant,
                        remark = if (pay.remark.isBlank()) ext.merchant else pay.remark,
                        payMethod = pay.payMethod ?: ext.payMethod,
                    )
                    return first.copy(result = PageRecognition.Parsed(enriched, first.result.pageType, first.result.fingerprint))
                }
            }
            return first
        }
        if (first.skipAction == "blocked_by_switch") return first
        val reason = (first.result as? PageRecognition.SilentSkip)?.reason.orEmpty()
        if (reason in setOf("wechat_main_tabs", "ocr_password_guard", "password_keyboard_blocked") ||
            reason.contains("退款") || reason.contains("非支付") || reason.contains("聊天")
        ) return first

        val ext = com.qianjiassistant.app.core.ocr.OcrBillParser.parseWeChat(spans, eventTimeMillis, roiHeightPx = screenH)
        if (ext != null && ext.pageConfirmed && Money.isValidBillAmountCents(ext.amountCents)) {
            val p = ParsedPayment(
                source = "微信",
                packageName = "com.tencent.mm",
                type = BillType.EXPENSE,
                amountCents = ext.amountCents,
                merchant = ext.merchant.ifBlank { ext.payMethod ?: "微信支付" },
                payMethod = ext.payMethod,
                remark = ext.merchant,
                orderNo = ext.orderNo,
                timeMillis = ext.timeMillis ?: eventTimeMillis,
                hasExplicitTime = ext.timeMillis != null,
            )
            return parsed(p, PaymentPageType.BILL_DETAIL, WechatPageType.WeChatBillDetail)
        }
        return first
    }

    fun evaluate(root: NodeSnapshot, eventTimeMillis: Long, settings: AppSettings): WechatEvaluation {
        if (!settings.enableWechat) {
            return skip(WechatPageType.UNKNOWN, "enableWechat关闭", "blocked_by_switch")
        }
        val allNodes = WechatPageRecognizer.allNodes(root)
        val effScreenH = (root.bottom - root.top).takeIf { it > 0 } ?: 0
        if (WechatPageRecognizer.hasAllFourTabs(allNodes, effScreenH)) {
            return skip(WechatPageType.UNKNOWN, "wechat_main_tabs")
        }
        val pageType = WechatPageRecognizer.matchPageType(root, allNodes)
        if (pageType == WechatPageType.WechatPayPassword) {
            // 密码页只返回状态枚举，绝不读取或回传任何键盘节点文本。
            return skip(pageType, "password_keyboard_blocked")
        }
        val redPacketTransferTypes = setOf(
            WechatPageType.WechatPersonalRedPacketSend,
            WechatPageType.WechatGroupRedPacketDetail,
            WechatPageType.WechatPersonalRedPacketReceive,
            WechatPageType.WechatPersonalRedPacketReceive2,
            WechatPageType.WeChatTransferDetail,
            WechatPageType.WeChatTransferInDetail,
            WechatPageType.WeChatTransferDetailWaiting,
        )
        if (pageType in redPacketTransferTypes && !settings.enableWechatRedPacketTransfer) {
            return skip(pageType, "子开关未开:红包与转账", "blocked_by_switch")
        }
        val walletTypes = setOf(WechatPageType.WechatWithdrawSuccess, WechatPageType.WechatWithdrawDetail, WechatPageType.WechatChargeDetail)
        if (pageType in walletTypes && !settings.enableWechatWalletFlow) {
            return skip(pageType, "子开关未开:零钱互转", "blocked_by_switch")
        }

        val textNodes = allNodes.filter { !it.isPassword }
        val tpl = WechatFieldTemplate(allNodes)
        return when (pageType) {
            WechatPageType.WeChatBillDetail -> parseBillDetail(textNodes, tpl, eventTimeMillis, settings)
            WechatPageType.WeChatPaySuccess -> parsePaySuccess(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatPersonalRedPacketSend -> parsePersonalRedSend(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatGroupRedPacketDetail -> parseGroupRedReceive(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatPersonalRedPacketReceive -> parseRedReceiveA(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatPersonalRedPacketReceive2 -> parseRedReceiveB(textNodes, tpl, eventTimeMillis)
            WechatPageType.WeChatTransferDetail -> parseTransferOut(textNodes, tpl, eventTimeMillis)
            WechatPageType.WeChatTransferInDetail -> parseTransferIn(textNodes, tpl, eventTimeMillis)
            WechatPageType.WeChatTransferDetailWaiting -> parseTransferWaiting(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatChargeDetail -> parseCharge(textNodes, tpl, eventTimeMillis)
            WechatPageType.WechatWithdrawDetail -> parseWithdraw(textNodes, tpl, eventTimeMillis, detail = true)
            WechatPageType.WechatWithdrawSuccess -> parseWithdraw(textNodes, tpl, eventTimeMillis, detail = false)
            else -> skip(pageType, "UNKNOWN")
        }
    }

    private fun skip(pageType: WechatPageType, reason: String, action: String = "silent_skip") =
        WechatEvaluation(PageRecognition.SilentSkip(reason), pageType, if (action == "silent_skip") null else action)

    private fun parsed(payment: ParsedPayment, pageType: PaymentPageType, wechatType: WechatPageType): WechatEvaluation {
        val fp = "wechat|${wechatType.name}|${payment.type.code}|${payment.amountCents}|${payment.orderNo ?: payment.merchant}|${payment.timeMillis}|${payment.hasExplicitTime}"
        return WechatEvaluation(PageRecognition.Parsed(payment, pageType, fp), wechatType)
    }

    private fun moneyCents(raw: String): Long? {
        val m = currencyOrDecimalRegex.find(raw) ?: return integerMoneyCents(raw)
        val cleaned = m.groupValues[1].replace("¥", "").replace("￥", "").replace(",", "").replace(" ", "")
            .trimStart('+', '-').trim()
        val cents = Money.parseToCents(cleaned) ?: return null
        return cents.takeIf { Money.isValidBillAmountCents(it) }
    }

    private fun integerMoneyCents(raw: String): Long? {
        val m = integerMoneyRegex.find(raw) ?: return null
        val num = (m.groupValues[1].ifBlank { m.groupValues[2] }).replace(",", "")
        val cents = Money.parseToCents(num) ?: return null
        return cents.takeIf { Money.isValidBillAmountCents(it) }
    }

    private fun cleanText(raw: String?, maxLen: Int = 45): String? {
        val t = raw?.trim()?.trimEnd('：', ':')?.trim().orEmpty()
        if (t.isBlank() || t.length > maxLen) return null
        if (t.endsWith(":") || t.endsWith("：")) return null
        return t
    }

    private val genericValueWords = setOf("支付成功", "收款成功", "充值成功", "完成", "已收钱", "零钱", "复制", "查看详情")

    private fun nonLabelRemark(raw: String): String? {
        val t = cleanText(raw, 40) ?: return null
        if (t in genericValueWords || t == "零钱") return null
        if (moneyCents(t) != null && t.replace("¥", "").replace("￥", "").all { it.isDigit() || it == '.' || it == '-' }) return null
        return t
    }

    private fun timeFromLabelsOrSelf(
        tpl: WechatFieldTemplate,
        labels: List<String>,
        allowSelfDate: Boolean,
    ): Long? {
        val specs = labels.map { lbl ->
            FieldSpec("t_$lbl", listOf(LabelCond(lbl)), listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { raw ->
                PaymentFields.parseRealTransactionTime(raw, 0L)?.let { raw }
            }
        }.toMutableList()
        if (allowSelfDate) {
            specs.add(FieldSpec("t_self", listOf(LabelCond(dateTimeRegex.pattern, LabelMatchMode.REGEX, dateTimeRegex)), listOf(FieldPosition.SELF)) { raw ->
                PaymentFields.parseRealTransactionTime(raw, 0L)?.let { raw }
            })
        }
        val rawVal = specs.firstNotNullOfOrNull { tpl.extractOne(it) as? String }
        return rawVal?.let { PaymentFields.parseRealTransactionTime(it, System.currentTimeMillis()) }
    }

    private fun extractOrderNo(tpl: WechatFieldTemplate, textNodes: List<NodeSnapshot>): String? {
        val labelSpec = FieldSpec(
            "orderNo",
            listOf("交易单号", "商户单号", "订单号").map { LabelCond(it) },
            listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT),
        ) { raw -> PaymentFields.sanitizeOrderNo(raw) }
        val byLabel = tpl.extractOne(labelSpec) as? String
        if (byLabel != null) return byLabel
        return textNodes.firstNotNullOfOrNull { n ->
            val t = n.label.trim()
            if (orderCandidateRegex.matches(t) && !Regex("""^1[3-9]\d{9}$""").matches(t) && t.none { it == '-' }) {
                PaymentFields.sanitizeOrderNo(t)
            } else null
        }
    }

    private fun extractCouponCents(tpl: WechatFieldTemplate, textNodes: List<NodeSnapshot>, amountCents: Long): Long? {
        var cents: Long? = null
        for (n in textNodes) {
            val m = couponInlineRegex.find(n.label)
            if (m != null) {
                cents = Money.parseToCents(m.groupValues[1])
                if (cents != null) break
            }
        }
        if (cents == null) {
            val lbl = FieldSpec("coupon", listOf(LabelCond("优惠"), LabelCond("立减")), listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { raw ->
                if (raw.contains("共减") || raw.contains("满")) null else moneyCents(raw)
            }
            cents = tpl.extractOne(lbl) as? Long
        }
        return cents?.takeIf { it > 0L && it <= amountCents }
    }

    private fun extractPayMethod(tpl: WechatFieldTemplate, labels: List<String> = listOf("支付方式")): String? {
        val spec = FieldSpec("pm", labels.map { LabelCond(it) }, listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { raw ->
            cleanText(raw, 30)?.trimEnd('>', '〉', '›', ' ')?.trim()?.takeIf { it.isNotEmpty() && moneyCents(it) == null }
        }
        return tpl.extractOne(spec) as? String
    }

    private fun isNearDiscountAmount(n: NodeSnapshot, textNodes: List<NodeSnapshot>): Boolean {
        if (n.label.contains("优惠") || n.label.contains("服务费") || n.label.contains("共减")) return true
        val cy = (n.top + n.bottom) / 2
        return textNodes.any { o ->
            o !== n && kotlin.math.abs((o.top + o.bottom) / 2 - cy) <= 26 && o.right <= n.left + 30 &&
                (o.label.startsWith("优惠") || o.label.startsWith("共减") || o.label.startsWith("立减") || o.label.startsWith("服务费") || o.label.startsWith("原价"))
        }
    }

    private fun parseBillDetail(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long, settings: AppSettings): WechatEvaluation {
        val pageType = WechatPageType.WeChatBillDetail
        val hasRefundStatus = nodes.any { n ->
            val t = n.label
            (t.startsWith("已退款") || (t.contains("已退款") && Regex("""[¥￥]\d""").containsMatchIn(t))) &&
                Regex("""[¥￥]\s*\d+\.\d{1,2}""").containsMatchIn(t)
        }
        if (hasRefundStatus) return skip(pageType, "退款账单详情，暂不自动记支出")

        val amountLabelSpec = FieldSpec(
            "amount",
            listOf("支付金额", "转账金额", "收款金额", "提现金额").map { LabelCond(it) },
            listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT),
        ) { moneyCents(it) }
        val amountLineSpec = FieldSpec(
            "amountLine",
            listOf(LabelCond(lineAmountPrefixRegex.pattern, LabelMatchMode.REGEX, lineAmountPrefixRegex)),
            listOf(FieldPosition.SELF),
        ) { moneyCents(it) }
        val amountStandaloneSpec = FieldSpec(
            "amountDec2",
            listOf(LabelCond(WechatPageRecognizer.AMOUNT_DEC2_REGEX.pattern, LabelMatchMode.REGEX, WechatPageRecognizer.AMOUNT_DEC2_REGEX)),
            listOf(FieldPosition.SELF),
        ) { raw ->
            moneyCents(raw)
        }
        var amountCents = (tpl.extractOne(amountLabelSpec) as? Long) ?: (tpl.extractOne(amountLineSpec) as? Long)
        if (amountCents == null) {
            amountCents = nodes.firstNotNullOfOrNull { n ->
                val t = n.label.trim()
                if (!isNearDiscountAmount(n, nodes) &&
                    (standaloneYenDec2Regex.matches(t) || WechatPageRecognizer.AMOUNT_DEC2_REGEX.matches(t) ||
                        Regex("""^(?:已支付|支出|收入)\s*[¥￥]?\s*\d+\.\d{1,2}$""").matches(t))
                ) moneyCents(t) else null
            }
        }
        if (amountCents == null) {
            amountCents = tpl.extractOne(amountStandaloneSpec)?.let { v ->
                val n = nodes.firstOrNull { moneyCents(it.label) == v }
                if (n == null || !isNearDiscountAmount(n, nodes)) (v as? Long) else null
            } ?: nodes.firstNotNullOfOrNull { n ->
                if (!isNearDiscountAmount(n, nodes) && WechatPageRecognizer.AMOUNT_REGEX.matches(n.label.trim())) moneyCents(n.label) else null
            }
        }
        if (amountCents == null || !Money.isValidBillAmountCents(amountCents)) return skip(pageType, "字段不足:amount")

        val timeLabels = listOf("支付时间", "转账时间", "收款时间", "到账时间", "时间")
        val explicitTime = timeFromLabelsOrSelf(tpl, timeLabels, allowSelfDate = false)

        val remarkSpec = FieldSpec(
            "remark",
            listOf("付款方留言", "转账说明", "备注", "商品", "收款方备注").map { LabelCond(it) },
            listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT),
        ) { raw -> nonLabelRemark(raw)?.takeIf { it != "二维码收款" } }
        var remark = tpl.extractOne(remarkSpec) as? String
        val detailTitleNode = nodes.firstOrNull { n -> incomeTitlePrefixes.any { p -> n.label.startsWith(p) } || pageTitlePrefixes.any { p -> n.label.startsWith(p) } }
        if (remark.isNullOrBlank() && detailTitleNode != null) {
            val title = detailTitleNode.label
            val stripped = pageTitlePrefixes.firstOrNull { title.startsWith(it) }?.let { title.removePrefix(it).trim() }
                ?.takeIf { it.isNotBlank() }
            remark = cleanText(stripped ?: title.takeIf { it != "二维码收款" }) ?: cleanText(title)
        }
        if (remark.isNullOrBlank() || remark == "二维码收款") {
            remark = cleanText(detailTitleNode?.label?.let { t -> pageTitlePrefixes.firstOrNull { t.startsWith(it) }?.let { p -> t.removePrefix(p).trim() } ?: t })
                ?: ""
        }

        val merchantLabelSpec = FieldSpec(
            "merchant",
            listOf(LabelCond("商户全称")),
            listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT),
        ) { raw -> nonLabelRemark(raw) }
        val merchantFromLabel = tpl.extractOne(merchantLabelSpec) as? String
        val titleClean = detailTitleNode?.label?.let { t ->
            pageTitlePrefixes.firstOrNull { t.startsWith(it) }?.let { p -> t.removePrefix(p).trim().removePrefix("给").trim() }
        }?.takeIf { it.isNotBlank() && it != "二维码收款" }
        val merchant = merchantFromLabel ?: titleClean ?: "微信"
        if (remark.isBlank()) remark = titleClean.orEmpty()

        val payMethod = extractPayMethod(tpl)
        val isIncomeTitle = incomeTitlePrefixes.any { p -> nodes.any { n -> n.label.startsWith(p) } } ||
            nodes.any { n -> n.label.trim().let { t -> t.startsWith("+¥") || t.startsWith("+￥") || t.startsWith("收入 ¥") || t.startsWith("收入¥") } }
        val type = if (isIncomeTitle) BillType.INCOME else BillType.EXPENSE
        if (type == BillType.INCOME && !settings.enableWechatIncomeDetail) {
            return skip(pageType, "子开关未开:微信收入", "blocked_by_switch")
        }

        val couponCents = extractCouponCents(tpl, nodes, amountCents)
        val orderNo = extractOrderNo(tpl, nodes)
        val payment = ParsedPayment(
            source = "微信",
            packageName = "com.tencent.mm",
            type = type,
            amountCents = amountCents,
            merchant = merchant.take(40),
            payMethod = payMethod,
            remark = remark.trim().take(45),
            orderNo = orderNo,
            timeMillis = explicitTime ?: now,
            hasExplicitTime = explicitTime != null,
            couponCents = couponCents,
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }



    private fun parsePaySuccess(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WeChatPaySuccess
        val inlineSpec = FieldSpec(
            "amountInline",
            listOf(LabelCond(inlineLabeledAmountRegex.pattern, LabelMatchMode.REGEX, inlineLabeledAmountRegex)),
            listOf(FieldPosition.SELF),
        ) { m -> Regex("""\d+(?:\.\d{1,2})?""").find(m)?.value?.let { Money.parseToCents(it) } }
        val standaloneYenSpec = FieldSpec(
            "amountYen",
            listOf(LabelCond(standaloneYenDec2Regex.pattern, LabelMatchMode.REGEX, standaloneYenDec2Regex)),
            listOf(FieldPosition.SELF),
        ) { moneyCents(it) }
        val standaloneAnySpec = FieldSpec(
            "amountAny",
            listOf(LabelCond(WechatPageRecognizer.AMOUNT_DEC2_REGEX.pattern, LabelMatchMode.REGEX, WechatPageRecognizer.AMOUNT_DEC2_REGEX)),
            listOf(FieldPosition.SELF),
        ) { moneyCents(it) }
        val amountCents = (tpl.extractOne(inlineSpec) as? Long)
            ?: nodes.firstNotNullOfOrNull { n ->
                if (standaloneYenDec2Regex.matches(n.label.trim()) && !isNearDiscountAmount(n, nodes)) moneyCents(n.label) else null
            }
            ?: nodes.firstNotNullOfOrNull { n ->
                if (WechatPageRecognizer.AMOUNT_DEC2_REGEX.matches(n.label.trim()) && !isNearDiscountAmount(n, nodes)) moneyCents(n.label) else null
            }
            ?: (tpl.extractOne(standaloneYenSpec) as? Long)
        val finalAmount = amountCents ?: return skip(pageType, "字段不足:amount")

        val remark = run {
            val transferNode = nodes.firstOrNull { paySuccessTitleRegex.matches(it.label) }
            val g1 = transferNode?.let { paySuccessTitleRegex.find(it.label)?.groupValues?.get(1)?.trim() }
            if (!g1.isNullOrBlank()) return@run "转账给$g1"
            val labelNext = tpl.extractOne(FieldSpec("csTitle", listOf(LabelCond("支付成功"), LabelCond("充值成功")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT)) { nonLabelRemark(it) }) as? String
            if (!labelNext.isNullOrBlank()) return@run labelNext
            val merchantLabel = tpl.extractOne(FieldSpec("mName", listOf(LabelCond("商户全称"), LabelCond("商户名称")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT, FieldPosition.INLINE)) { nonLabelRemark(it) }) as? String
            if (!merchantLabel.isNullOrBlank()) return@run merchantLabel
            val amtNode = nodes.firstOrNull { moneyCents(it.label) == finalAmount && it.h > 0 }
            nodes.filter { n ->
                n !== amtNode && n.label.length in 2..30 && n.label !in genericValueWords &&
                    moneyCents(n.label) == null && !PaymentFields.TIME_LABELS.any { n.label == it } &&
                    (amtNode == null || n.bottom <= amtNode.top + 40)
            }.maxByOrNull { it.bottom }?.label ?: "微信支付"
        }

        val payment = ParsedPayment(
            source = "微信",
            packageName = "com.tencent.mm",
            type = BillType.EXPENSE,
            amountCents = finalAmount,
            merchant = cleanText(tpl.extractOne(FieldSpec("mm", listOf(LabelCond("商户全称")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT)) { nonLabelRemark(it) }) as? String ?: remark, 40) ?: "微信",
            payMethod = extractPayMethod(tpl),
            remark = remark.take(45),
            orderNo = extractOrderNo(tpl, nodes),
            timeMillis = timeFromLabelsOrSelf(tpl, listOf("支付时间", "交易时间"), false) ?: now,
            hasExplicitTime = false,
        )
        val hasTime = timeFromLabelsOrSelf(tpl, listOf("支付时间", "交易时间"), false)
        val pay = if (hasTime != null) payment.copy(timeMillis = hasTime, hasExplicitTime = true) else payment
        return parsed(pay, PaymentPageType.PAY_SUCCESS, pageType)
    }

    private fun parsePersonalRedSend(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WechatPersonalRedPacketSend
        val amtNode = nodes.firstOrNull { WechatPageRecognizer.parseRedPacketSendAmountCents(it.label) != null }
        val amount = amtNode?.label?.let { WechatPageRecognizer.parseRedPacketSendAmountCents(it) }
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val titleNode = nodes.firstOrNull { it.label.endsWith("的红包") }
        val remark = titleNode?.label ?: "微信红包"
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.EXPENSE, amountCents = amount,
            merchant = titleNode?.label?.take(40) ?: "微信红包", payMethod = extractPayMethod(tpl), remark = remark.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = timeFromLabelsOrSelf(tpl, listOf("支付时间", "红包时间"), false) ?: now,
            hasExplicitTime = false,
        )
        return parsed(payment, PaymentPageType.PAY_SUCCESS, pageType)
    }

    private fun parseGroupRedReceive(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WechatGroupRedPacketDetail
        val amount = amountBeforeYuan(nodes, pureDec2 = true) ?: nodes.firstNotNullOfOrNull { if (WechatPageRecognizer.isDec2Pure(it.label)) WechatPageRecognizer.parseDec2OrYen(it.label) else null }
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val title = nodes.firstOrNull { it.label.endsWith("的红包") }?.label ?: "微信红包"
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.INCOME, amountCents = amount,
            merchant = title.take(40), payMethod = null, remark = title.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = timeFromLabelsOrSelf(tpl, listOf("红包时间", "领取时间"), false) ?: now,
            hasExplicitTime = false,
        )
        return parsed(payment, PaymentPageType.PAY_SUCCESS, pageType)
    }

    private fun parseRedReceiveA(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WechatPersonalRedPacketReceive
        val amount = nodes.firstNotNullOfOrNull { WechatPageRecognizer.parseDec2YuanText(it.label) }
            ?: nodes.firstNotNullOfOrNull { if (WechatPageRecognizer.isDec2Pure(it.label)) WechatPageRecognizer.parseDec2OrYen(it.label) else null }
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val title = nodes.firstOrNull { it.label.endsWith("的红包") }?.label ?: "微信红包"
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.INCOME, amountCents = amount,
            merchant = title.take(40), payMethod = "零钱", remark = title.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = now, hasExplicitTime = false,
        )
        return parsed(payment, PaymentPageType.PAY_SUCCESS, pageType)
    }

    private fun parseRedReceiveB(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WechatPersonalRedPacketReceive2
        val amount = amountBeforeYuan(nodes, pureDec2 = false) ?: nodes.firstNotNullOfOrNull {
            if (WechatPageRecognizer.isDec2Pure(it.label) || standaloneYenDec2Regex.matches(it.label.trim())) WechatPageRecognizer.parseDec2OrYen(it.label) else null
        }
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val title = nodes.firstOrNull { it.label.endsWith("的红包") }?.label ?: "微信红包"
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.INCOME, amountCents = amount,
            merchant = title.take(40), payMethod = "零钱", remark = title.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = now, hasExplicitTime = false,
        )
        return parsed(payment, PaymentPageType.PAY_SUCCESS, pageType)
    }

    private fun amountBeforeYuan(nodes: List<NodeSnapshot>, pureDec2: Boolean): Long? {
        val yuanIdx = nodes.indexOfFirst { it.label.trim() == "元" }
        if (yuanIdx < 0) return null
        for (j in yuanIdx - 1 downTo maxOf(0, yuanIdx - 4)) {
            val t = nodes[j].label.trim()
            if (t.isEmpty() || t == "的红包") continue
            val c = if (pureDec2) {
                if (WechatPageRecognizer.isDec2Pure(t)) WechatPageRecognizer.parseDec2OrYen(t) else null
            } else if (WechatPageRecognizer.isDec2Pure(t) || standaloneYenDec2Regex.matches(t)) WechatPageRecognizer.parseDec2OrYen(t) else null
            if (c != null) return c
        }
        return null
    }

    private fun parseTransferOut(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WeChatTransferDetail
        val amount = amountLabelOrHero(tpl, nodes, listOf("转账金额", "支付金额", "金额"))
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val titleNode = nodes.firstOrNull { it.label.startsWith("转账-转给") }
        val person = titleNode?.label?.removePrefix("转账-转给")?.trim('：', ':', '-', ' ')?.trim()?.takeIf { it.isNotBlank() }
        val labelRemark = tpl.extractOne(FieldSpec("rmk", listOf("付款方留言", "转账说明", "备注").map { LabelCond(it) }, listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { nonLabelRemark(it) }) as? String
        val remark = if (!person.isNullOrBlank()) "转账给$person" else (labelRemark ?: titleNode?.label ?: "转账")
        val time = timeFromLabelsOrSelf(tpl, listOf("转账时间", "支付时间", "时间"), false)
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.EXPENSE, amountCents = amount,
            merchant = person ?: titleNode?.label?.take(40) ?: "微信转账", payMethod = extractPayMethod(tpl), remark = remark.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = time ?: now, hasExplicitTime = time != null,
            couponCents = extractCouponCents(tpl, nodes, amount),
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }

    private fun parseTransferIn(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WeChatTransferInDetail
        val amount = amountLabelOrHero(tpl, nodes, listOf("转账金额", "收款金额", "金额"))
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val merchant = (tpl.extractOne(FieldSpec("mch", listOf(LabelCond("付款商家")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT, FieldPosition.INLINE)) { nonLabelRemark(it) }) as? String) ?: "微信转账"
        val remark = (tpl.extractOne(FieldSpec("rmk2", listOf("付款备注", "转账说明", "备注").map { LabelCond(it) }, listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { nonLabelRemark(it) }) as? String) ?: merchant
        val time = timeFromLabelsOrSelf(tpl, listOf("转账时间"), false)
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.INCOME, amountCents = amount,
            merchant = merchant.take(40), payMethod = extractPayMethod(tpl, listOf("收款方式")), remark = remark.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = time ?: now, hasExplicitTime = time != null,
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }

    private fun parseTransferWaiting(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WeChatTransferDetailWaiting
        val amount = amountLabelOrHero(tpl, nodes, listOf("转账金额", "金额"))
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val type = if (nodes.any { n -> n.label.startsWith("你已收款，") || n.label.startsWith("待你收款") }) BillType.INCOME else BillType.EXPENSE
        val titleNode = nodes.firstOrNull { n -> transferWaitTitleRegexes.any { r -> r.matches(n.label.trim()) } }
        val labelRemark = tpl.extractOne(FieldSpec("wrmk", listOf(LabelCond("转账说明")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT)) { nonLabelRemark(it) }) as? String
        val titleRemark = titleNode?.let { n ->
            transferWaitTitleRegexes.firstNotNullOfOrNull { r -> r.find(n.label.trim()) }?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }?.let { "转账给$it" }
        }
        val remark = labelRemark ?: titleRemark ?: titleNode?.label ?: "微信转账"
        val time = timeFromLabelsOrSelf(tpl, listOf("支付时间", "转账时间", "收款时间", "到账时间", "时间"), true)
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = type, amountCents = amount,
            merchant = remark.take(40), payMethod = extractPayMethod(tpl), remark = remark.take(45),
            orderNo = extractOrderNo(tpl, nodes), timeMillis = time ?: now, hasExplicitTime = time != null,
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }

    private fun parseCharge(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long): WechatEvaluation {
        val pageType = WechatPageType.WechatChargeDetail
        val bank = (tpl.extractOne(FieldSpec("bankFromTitle", listOf(LabelCond("零钱充值-来自", LabelMatchMode.PREFIX)), listOf(FieldPosition.SELF)) { raw ->
            raw.removePrefix("零钱充值-来自").trim().takeIf { it.isNotEmpty() }
        }) as? String) ?: extractPayMethod(tpl) ?: "零钱"
        val chargeTitleAmount = tpl.extractOne(FieldSpec("chAmt", listOf(LabelCond("零钱充值-来自", LabelMatchMode.PREFIX)), listOf(FieldPosition.NEXT_TEXTVIEW, FieldPosition.RIGHT, FieldPosition.NEXT)) { moneyCents(it) }) as? Long
        val amount = chargeTitleAmount ?: amountLabelOrHero(tpl, nodes, listOf("充值金额", "充值金额标签", "金额"))
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val time = timeFromLabelsOrSelf(tpl, listOf("充值时间"), false)
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.TRANSFER, amountCents = amount,
            merchant = "零钱充值", payMethod = bank, remark = "零钱充值",
            orderNo = extractOrderNo(tpl, nodes), timeMillis = time ?: now, hasExplicitTime = time != null,
            accountName2 = "零钱",
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }

    private fun parseWithdraw(nodes: List<NodeSnapshot>, tpl: WechatFieldTemplate, now: Long, detail: Boolean): WechatEvaluation {
        val pageType = if (detail) WechatPageType.WechatWithdrawDetail else WechatPageType.WechatWithdrawSuccess
        val bankLabels = if (detail) listOf("提现银行", "到账银行卡") else listOf("到账银行卡")
        val bank = extractPayMethod(tpl, bankLabels) ?: (tpl.extractOne(FieldSpec("bankTv", bankLabels.map { LabelCond(it) }, listOf(FieldPosition.NEXT_TEXTVIEW)) { nonLabelRemark(it) }) as? String)
        val amountSpec = FieldSpec("wdAmt", listOf(LabelCond("提现金额")), listOf(FieldPosition.RIGHT, FieldPosition.NEXT_TEXTVIEW, FieldPosition.NEXT)) { moneyCents(it) }
        val amount = (tpl.extractOne(amountSpec) as? Long) ?: amountLabelOrHero(tpl, nodes, emptyList())
        if (amount == null || !Money.isValidBillAmountCents(amount)) return skip(pageType, "字段不足:amount")
        val time = timeFromLabelsOrSelf(tpl, listOf("到账时间", "申请时间"), false)
        val payment = ParsedPayment(
            source = "微信", packageName = "com.tencent.mm", type = BillType.TRANSFER, amountCents = amount,
            merchant = "微信提现", payMethod = "零钱", remark = "微信提现",
            orderNo = extractOrderNo(tpl, nodes), timeMillis = time ?: now, hasExplicitTime = time != null,
            accountName2 = bank,
        )
        return parsed(payment, PaymentPageType.BILL_DETAIL, pageType)
    }

    private fun amountLabelOrHero(tpl: WechatFieldTemplate, nodes: List<NodeSnapshot>, labels: List<String>): Long? {
        if (labels.isNotEmpty()) {
            val s = FieldSpec("amtL", labels.map { LabelCond(it) }, listOf(FieldPosition.INLINE, FieldPosition.RIGHT, FieldPosition.NEXT)) { moneyCents(it) }
            (tpl.extractOne(s) as? Long)?.let { return it }
        }
        nodes.firstOrNull { n -> WechatPageRecognizer.AMOUNT_DEC2_REGEX.matches(n.label.trim()) && !isNearDiscountAmount(n, nodes) }
            ?.let { return moneyCents(it.label) }
        return nodes.firstNotNullOfOrNull { n ->
            val t = n.label.trim()
            if (t.contains("：") || t.contains(":") || t.contains("单号") || t.contains("编号")) null
            else if (WechatPageRecognizer.AMOUNT_REGEX.matches(t) && !isNearDiscountAmount(n, nodes)) moneyCents(t) else null
        }
    }

    private val NodeSnapshot.h: Int get() = bottom - top
}
