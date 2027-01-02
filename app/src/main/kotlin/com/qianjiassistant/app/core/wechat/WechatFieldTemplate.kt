package com.qianjiassistant.app.core.wechat

import com.qianjiassistant.app.core.NodeSnapshot
import kotlin.math.max
import kotlin.math.min

enum class LabelMatchMode { EXACT, PREFIX, CONTAINS, REGEX }

data class LabelCond(
    val pattern: String,
    val mode: LabelMatchMode = LabelMatchMode.EXACT,
    val regex: Regex? = null,
) {
    fun matches(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return when (mode) {
            LabelMatchMode.EXACT -> t == pattern
            LabelMatchMode.PREFIX -> t.startsWith(pattern)
            LabelMatchMode.CONTAINS -> t.contains(pattern)
            LabelMatchMode.REGEX -> (regex ?: Regex(pattern)).containsMatchIn(t)
        }
    }

    fun isExactLabel(text: String): Boolean = mode == LabelMatchMode.EXACT && text.trim() == pattern

    fun inlineValue(text: String): String? {
        val t = text.trim()
        val sep = if (t.startsWith("$pattern：")) "：" else if (t.startsWith("$pattern:")) ":" else return null
        if (mode != LabelMatchMode.EXACT) return null
        return t.substringAfter(sep).trim().takeIf { it.isNotEmpty() }
    }
}

enum class FieldPosition { INLINE, SELF, NEXT, PREV, NEXT_TEXTVIEW, RIGHT }

data class FieldSpec(
    val key: String,
    val labels: List<LabelCond>,
    val positions: List<FieldPosition>,
    val extraSkipValues: Set<String> = emptySet(),
    val parse: (String) -> Any?,
)

class WechatFieldTemplate(nodes: List<NodeSnapshot>) {
    val flat: List<NodeSnapshot> = nodes.filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }

    fun extract(specs: List<FieldSpec>): Map<String, Any> {
        val map = HashMap<String, Any>()
        for (spec in specs) {
            if (map.containsKey(spec.key)) continue
            outer@ for (cond in spec.labels) {
                for (i in flat.indices) {
                    val labelNode = flat[i]
                    if (!cond.matches(labelNode.label)) continue
                    for (pos in spec.positions) {
                        val value = resolveAt(pos, cond, i, labelNode, spec)
                        if (value != null) {
                            map[spec.key] = value
                            continue@outer
                        }
                    }
                }
            }
        }
        return map
    }

    fun extractOne(spec: FieldSpec): Any? = extract(listOf(spec))[spec.key]

    private fun resolveAt(
        pos: FieldPosition,
        cond: LabelCond,
        index: Int,
        labelNode: NodeSnapshot,
        spec: FieldSpec,
    ): Any? {
        val labelText = labelNode.label
        return when (pos) {
            FieldPosition.INLINE -> cond.inlineValue(labelText)?.let { spec.parse(it) }
            FieldPosition.SELF -> spec.parse(labelText)
            FieldPosition.NEXT -> {
                val end = minOf(flat.size, index + 8)
                for (j in index + 1 until end) {
                    val c = flat[j]
                    if (isSkippable(c, labelText, spec.extraSkipValues)) continue
                    val v = spec.parse(c.label)
                    if (v != null) return v
                }
                null
            }
            FieldPosition.PREV -> {
                val start = maxOf(0, index - 6)
                for (j in index - 1 downTo start) {
                    val c = flat[j]
                    if (isSkippable(c, labelText, spec.extraSkipValues)) continue
                    val v = spec.parse(c.label)
                    if (v != null) return v
                }
                null
            }
            FieldPosition.NEXT_TEXTVIEW -> {
                val end = minOf(flat.size, index + 8)
                for (j in index + 1 until end) {
                    val c = flat[j]
                    if (c.className.isNotBlank() && !c.className.endsWith("TextView")) continue
                    if (isSkippable(c, labelText, spec.extraSkipValues)) continue
                    val v = spec.parse(c.label)
                    if (v != null) return v
                }
                null
            }
            FieldPosition.RIGHT -> {
                val candidates = flat.asSequence().filter { c ->
                    c !== labelNode && c.left >= labelNode.right - 30 && verticalOverlapRatio(c, labelNode) >= 0.5f
                }.sortedBy { it.left }
                for (c in candidates) {
                    if (isSkippable(c, labelText, spec.extraSkipValues)) continue
                    val v = spec.parse(c.label)
                    if (v != null) return v
                }
                null
            }
        }
    }

    private fun isSkippable(n: NodeSnapshot, triggerText: String, extraSkip: Set<String>): Boolean {
        val t = n.label
        if (t.isBlank() || t == triggerText || t == "复制" || t.endsWith("：") || t.endsWith(":")) return true
        if (t in extraSkip || t in BASE_SKIP_VALUES) return true
        return false
    }

    private fun verticalOverlapRatio(a: NodeSnapshot, b: NodeSnapshot): Float {
        val ov = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (ov <= 0) return 0f
        val mh = min(a.bottom - a.top, b.bottom - b.top).coerceAtLeast(1)
        return ov.toFloat() / mh
    }

    companion object {
        val BASE_SKIP_VALUES: Set<String> = (
            listOf(
                "当前状态", "支付时间", "转账时间", "收款时间", "到账时间", "交易时间", "时间", "申请时间", "充值时间",
                "支付金额", "转账金额", "收款金额", "提现金额", "充值金额", "金额", "商户全称", "商户名称", "商品",
                "商品说明", "付款方留言", "转账说明", "备注", "收款方备注", "付款备注", "支付方式", "付款方式",
                "付款商家", "收款方式", "交易单号", "商户单号", "订单号", "订单编号", "服务费", "到账银行卡", "提现银行",
                "零钱提现", "发起提现", "发起提现申请", "完成", "支付成功", "收款成功", "充值成功",
            )
            ).toSet()
    }
}
