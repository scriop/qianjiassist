package com.qianjiassistant.app.core

import java.math.BigDecimal
import java.math.RoundingMode

interface PaymentParser {
    val source: String
    val packageNames: Set<String>
    fun parse(root: NodeSnapshot, eventTimeMillis: Long): ParsedPayment?
}

object ParserSupport {
    val REJECT_PHRASES = listOf("转账", "收款", "退款", "信用卡还款", "还款成功", "提现", "充值", "零钱通")
    val AXIS_PAY_SUCCESS = listOf("支付成功", "付款成功")

    private val amountPrefixRegex = Regex("""^[¥￥]\s*(\d+(?:\.\d{1,2})?)$""")
    private val plainDecimalRegex = Regex("""^(\d+\.\d{2})$""")
    private val labelWords = setOf(
        "支付成功", "付款成功", "微信支付", "支付宝", "返回", "完成", "详情", "账单详情", "商家详情",
        "金额", "支付金额", "付款金额", "支付方式", "付款方式", "扣款方式", "商户", "商户全称", "商户名称",
        "收款方", "商品说明", "订单号", "商户单号", "交易单号", "交易号", "支付时间", "交易时间", "付款时间",
        "查看账单", "完成支付", "立即查看", "优惠券", "优惠", "立减", "减免", "实付", "合计",
    )

    fun centsFromAmountString(raw: String): Long? {
        val clean = raw.replace("¥", "").replace("￥", "").replace(",", "").trim()
        if (!Regex("""^\d+(\.\d{1,2})?$""").matches(clean)) return null
        return try {
            BigDecimal(clean).setScale(2, RoundingMode.UNNECESSARY).multiply(BigDecimal(100)).longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun findAfterLabel(nodes: List<NodeSnapshot>, labels: List<String>): String? {
        for (label in labels) {
            val idx = nodes.indexOfFirst { it.label == label || it.label == "$label：" || it.label == "$label:" }
            if (idx >= 0) {
                val next = nodes.drop(idx + 1).firstOrNull {
                    it.label.isNotEmpty() && it.label !in labels && it.label !in labelWords
                }
                if (next != null) return next.label
            }
            val inline = nodes.firstOrNull { it.label.startsWith("$label：") || it.label.startsWith("$label:") }
            if (inline != null) {
                val value = inline.label.substringAfter('：').substringAfter(':').trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    fun extractAmount(nodes: List<NodeSnapshot>, preferLabel: List<String>): Long? {
        val labelAmount = findAfterLabel(nodes, preferLabel)
        val labelCents = labelAmount?.let { centsFromAmountString(it) }
        val prefixed = nodes.filter { amountPrefixRegex.matches(it.label) }
        if (prefixed.isNotEmpty()) {
            val cents = prefixed.sortedBy { it.top }.firstNotNullOfOrNull { centsFromAmountString(it.label) }
            if (Money.isValidBillAmountCents(cents)) return cents
        }
        if (labelCents != null && Money.isValidBillAmountCents(labelCents)) return labelCents
        val plainCandidates = nodes.filter { n ->
            plainDecimalRegex.matches(n.label) && n.top > 0 && nodes.none { label ->
                label.label in listOf("优惠", "立减", "减免") && kotlin.math.abs(label.top - n.top) < 80
            }
        }.sortedBy { it.top }
        for (node in plainCandidates.take(2)) {
            val cents = centsFromAmountString(node.label)
            if (Money.isValidBillAmountCents(cents)) return cents
        }
        return null
    }

    fun sanitizeOrderNo(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.filter { !it.isWhitespace() }
        return if (cleaned.length in 4..64) cleaned else null
    }

    fun isLabelLike(text: String): Boolean =
        text in labelWords || text.endsWith("：") || text.endsWith(":") || amountPrefixRegex.matches(text) || plainDecimalRegex.matches(text)
}

class WeChatExpenseParser : PaymentParser {
    override val source: String = "微信"
    override val packageNames: Set<String> = setOf("com.tencent.mm")

    override fun parse(root: NodeSnapshot, eventTimeMillis: Long): ParsedPayment? =
        PaymentRecognitionEngine.legacyParse(source, root, eventTimeMillis)
}

class AlipayExpenseParser : PaymentParser {
    override val source: String = "支付宝"
    override val packageNames: Set<String> = setOf("com.eg.android.AlipayGphone")

    override fun parse(root: NodeSnapshot, eventTimeMillis: Long): ParsedPayment? =
        PaymentRecognitionEngine.legacyParse(source, root, eventTimeMillis)
}

object ParserRegistry {
    val parsers: List<PaymentParser> = listOf(WeChatExpenseParser(), AlipayExpenseParser())

    fun findForPackage(packageName: String): PaymentParser? =
        parsers.firstOrNull { packageName in it.packageNames }

    fun parse(packageName: String, root: NodeSnapshot, eventTimeMillis: Long): ParsedPayment? {
        val parser = findForPackage(packageName) ?: return null
        return parser.parse(root, eventTimeMillis)
    }
}
