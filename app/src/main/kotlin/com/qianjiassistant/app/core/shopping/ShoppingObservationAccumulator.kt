package com.qianjiassistant.app.core.shopping

import com.qianjiassistant.app.core.NodeSnapshot

data class ObservedProductBlock(
    val title: String,
    val spec: String?,
    val discountPriceCents: Long,
    val refunded: Boolean,
)

sealed interface ObservationDecision {
    data object NotApplicable : ObservationDecision
    data class Waiting(val storedBlocks: Int) : ObservationDecision
    data class Ready(val outcome: OrderParseOutcome) : ObservationDecision
}

class ShoppingObservationAccumulator(
    private val ttlMs: Long = 11_000L,
) {
    private class PlatformState(
        val blocks: LinkedHashMap<String, ObservedProductBlock> = LinkedHashMap(),
        var orderNo: String? = null,
        var statusLabel: String? = null,
        var lastUpdatedAtMs: Long = 0L,
    )

    private val states = HashMap<String, PlatformState>()

    fun clear(platformPkg: String) {
        synchronized(states) { states.remove(platformPkg) }
    }

    fun clearAll() {
        synchronized(states) { states.clear() }
    }

    fun storedBlockCount(platformPkg: String, nowMs: Long = System.currentTimeMillis()): Int = synchronized(states) {
        expireLocked(platformPkg, nowMs)
        states[platformPkg]?.blocks?.size ?: 0
    }

    private fun isPureAfterSalePage(visible: List<NodeSnapshot>, screenH: Int): Boolean {
        val hasEntry = visible.any { n ->
            val t = n.label.trim().trimEnd('>', '〉', '›', ' ').trim()
            t.length <= 6 && (t == "售后进度" || t == "售后详情")
        }
        val hasDone = visible.any { n -> n.label.trim().startsWith("服务已完成") }
        if (hasEntry && hasDone) return true
        return visible.any { n ->
            val t = n.label.trim().trimEnd('>', '〉', '›', ' ').trim()
            n.top < screenH * 0.2 && t in setOf("售后完成", "退货完成", "换货完成")
        }
    }

    private fun expireLocked(pkg: String, nowMs: Long) {
        val st = states[pkg] ?: return
        if (st.lastUpdatedAtMs > 0L && nowMs - st.lastUpdatedAtMs > ttlMs) {
            states.remove(pkg)
        }
    }

    fun onFrame(
        platform: ShoppingPlatform,
        nodes: List<NodeSnapshot>,
        screenW: Int,
        screenH: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): ObservationDecision {
        if (platform != ShoppingPlatform.VIP) return ObservationDecision.NotApplicable
        val effScreenH = if (screenH > 0) screenH else 3200
        synchronized(states) {
            expireLocked(platform.pkg, nowMs)
            val visible = nodes.filter { it.isVisibleToUser && !it.isPassword && it.label.isNotEmpty() }
            val labels = visible.map { it.label.trim() }

            if (isPureAfterSalePage(visible, effScreenH)) {
                states.remove(platform.pkg)
                return ObservationDecision.NotApplicable
            }

            val negWords = setOf(
                "待付款", "等待付款", "待支付", "立即付款", "交易关闭",
                "交易已取消", "已取消", "订单已取消", "已关闭", "交易已关闭",
            )
            val refundHeaderHit = visible.any { n ->
                val t = n.label.trim().trimStart { it !in '一'..'鿿' }
                val strictHeader = n.top < minOf(effScreenH * 0.15f, 520f)
                strictHeader && (t == "退款完成" || t.contains("，退款完成") || t.contains(",退款完成") || t.startsWith("取消原因"))
            }
            if (refundHeaderHit) {
                states.remove(platform.pkg)
                return ObservationDecision.Ready(OrderParseOutcome.Skip("订单退款/取消已完成"))
            }

            if (visible.any { n ->
                    val t = n.label.trim().trimEnd(':', '：')
                    (t in negWords || negWords.any { w -> t.startsWith("$w：") || t.startsWith("$w:") }) &&
                        n.top < effScreenH * 0.22
                }
            ) {
                states.remove(platform.pkg)
                return ObservationDecision.NotApplicable
            }

            if (labels.any { t -> t in setOf("立即购买", "发起拼单", "领券购买", "立即抢") || t.startsWith("超V特卖价") }) {
                states.remove(platform.pkg)
                return ObservationDecision.NotApplicable
            }

            val paidLabelPresent = OrderDetailEngine.hasPaidAmountLabel(platform, visible)
            val paidSummary = OrderDetailEngine.extractPaidSummaryInfo(platform, visible)
            val completeBlocks = OrderDetailEngine.extractVipCompleteBlocks(visible, screenW, effScreenH)

            val existingHasBlocks = states[platform.pkg]?.blocks?.isNotEmpty() == true
            val looksPurchasedDetail = completeBlocks.isNotEmpty() ||
                (paidLabelPresent && paidSummary != null) ||
                (existingHasBlocks && labels.any { t -> t.contains("加入购物车") || t.contains("安心购") || t.contains("优惠后") })
            if (!looksPurchasedDetail) {
                if (!paidLabelPresent) states.remove(platform.pkg)
                return ObservationDecision.NotApplicable
            }

            val st = states.getOrPut(platform.pkg) { PlatformState() }
            st.lastUpdatedAtMs = nowMs
            val spaceRegex = Regex("""\s+""")
            for (b in completeBlocks) {
                val key = b.title.replace(spaceRegex, "")
                val prev = st.blocks[key]
                st.blocks[key] = ObservedProductBlock(
                    title = b.title,
                    spec = prev?.spec ?: b.spec,
                    discountPriceCents = b.discountPriceCents,
                    refunded = b.refunded || (prev?.refunded == true),
                )
            }
            OrderDetailEngine.extractOrderNoFor(platform, visible)?.let { st.orderNo = it }
            OrderDetailEngine.PAID_STATUS_WORDS.firstOrNull { w -> labels.contains(w) }?.let { st.statusLabel = it }

            if (!paidLabelPresent || paidSummary == null) {
                return ObservationDecision.Waiting(storedBlocks = st.blocks.size)
            }

            val allBlocks = st.blocks.values.toList()
            if (allBlocks.isEmpty()) {
                states.remove(platform.pkg)
                return ObservationDecision.Ready(
                    OrderDetailEngine.parseNodes(platform, nodes, nowMs, screenHeightHint = effScreenH),
                )
            }

            val allSum = allBlocks.sumOf { it.discountPriceCents }
            val coverageComplete = paidSummary.amountCents > 0L && allSum * 100 >= paidSummary.amountCents * 85
            val kept = allBlocks.filter { !it.refunded }

            if (!coverageComplete) {
                if (kept.isEmpty()) {
                    // 已见块全退但块集合没覆盖整单实付，不能据此误报整单全退；保留缓冲等待后续帧补齐。
                    st.lastUpdatedAtMs = nowMs
                    return ObservationDecision.Waiting(storedBlocks = st.blocks.size)
                }
                // 覆盖不全时严禁用部分块价格对整单实付做比例分摊（会虚增价格）；直接用已见未退商品优惠后价格之和。
                states.remove(platform.pkg)
                val keptSum = kept.sumOf { it.discountPriceCents }
                val amountCents = if (keptSum > 0L) keptSum else paidSummary.amountCents
                val remark = OrderRemarkCleaner.cleanProductTitle(kept.first().title).ifBlank { platform.sourceLabel }
                val candidate = OrderDetailEngine.buildObservedVipCandidate(
                    nodes = visible,
                    remark = remark,
                    amountCents = amountCents,
                    nowMs = nowMs,
                    statusLabel = st.statusLabel ?: "已完成",
                    orderNo = st.orderNo,
                )
                return ObservationDecision.Ready(OrderParseOutcome.Parsed(candidate))
            }

            states.remove(platform.pkg)
            val net = OrderDetailEngine.computeBlocksNetPaid(
                allBlocks.map { OrderDetailEngine.BlockNetPaidInput(it.refunded, it.discountPriceCents, null) },
                paidSummary.amountCents,
                isVip = true,
            )
            if (net.allRefunded) {
                return ObservationDecision.Ready(OrderParseOutcome.Skip("整单商品均已退款"))
            }

            val amountCents: Long = net.amountCents ?: paidSummary.amountCents

            val keptTitles = kept.map { it.title }.distinct()
            val remark = OrderRemarkCleaner.cleanProductTitle(keptTitles.first()).ifBlank { platform.sourceLabel }
            val candidate = OrderDetailEngine.buildObservedVipCandidate(
                nodes = visible,
                remark = remark,
                amountCents = amountCents,
                nowMs = nowMs,
                statusLabel = st.statusLabel ?: "已完成",
                orderNo = st.orderNo,
            )
            return ObservationDecision.Ready(OrderParseOutcome.Parsed(candidate))
        }
    }
}
