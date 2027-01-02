package com.qianjiassistant.app.core.wechat

import com.qianjiassistant.app.core.NodeSnapshot

object WechatPageRecognizer {
    val AMOUNT_REGEX = Regex("""^(?:已支付|支出|收入)?\s*(?:[-+][¥￥]|[¥￥][-+]|[-+]|[¥￥])?(?:\d{1,3}(?:,\d{3}){0,2}|\d{1,9})(?:\.\d{1,2})?(?:元)?$""")
    val AMOUNT_DEC2_REGEX = Regex("""^(?:已支付|支出|收入)?\s*(?:[-+][¥￥]|[¥￥][-+]|[-+]|[¥￥])?(?:\d{1,3}(?:,\d{3}){0,2}|\d{1,9})\.\d{2}(?:元)?$""")
    private val dateTimeRegex = Regex("""^\d{4}[-./年]\d{1,2}[-./月]\d{1,2}(?:日)?(?:\s*\d{2}:\d{2}(?::\d{2})?)?$""")
    private val refundWithMoneyRegex = Regex("""已退款.*[¥￥]\s*\d+\.\d{2}""")
    private val groupProgressRegexes = listOf(
        Regex("""^已?\s*领取\s*(\d+)\s*/\s*(\d+)\s*个.*$"""),
        Regex("""^.*\d+.*被抢光$"""),
    )
    private val sendRegex1 = Regex("""红包金额(\d+\.\d{2})元，等待对方领取""")
    private val sendRegex2 = Regex("""^(\d+)个红包共([0-9]+(\.[0-9]{2}))元$""")
    private val pureDec2Regex = Regex("""^\d+\.\d{2}$""")
    private val dec2YuanRegex = Regex("""^(\d+\.\d{2})元$""")

    fun allNodes(root: NodeSnapshot): List<NodeSnapshot> {
        val out = ArrayList<NodeSnapshot>()
        fun dfs(n: NodeSnapshot) {
            out.add(n)
            n.children.forEach { dfs(it) }
        }
        dfs(root)
        return out
    }

    fun hasAllFourTabs(nodes: List<NodeSnapshot>, screenH: Int = 0): Boolean {
        val nonPwd = nodes.filter { !it.isPassword }
        val effH = if (screenH > 0) screenH else (nonPwd.maxOfOrNull { it.bottom }?.takeIf { it > 0 } ?: 3200)
        val bottomLabels = nonPwd.filter { (it.top + it.bottom) / 2 > effH * 0.6 }.map { it.label }.toSet()
        return "微信" in bottomLabels && "通讯录" in bottomLabels && "发现" in bottomLabels && "我" in bottomLabels
    }

    fun matchPageType(root: NodeSnapshot, nodes: List<NodeSnapshot> = allNodes(root)): WechatPageType {
        val textNodes = nodes.filter { !it.isPassword }
        val effScreenH = (root.bottom - root.top).takeIf { it > 0 } ?: 0
        if (hasAllFourTabs(textNodes, effScreenH)) return WechatPageType.UNKNOWN

        val matchers = listOf(
            WechatPageType.WechatPersonalRedPacketSend to ::isPersonalRedPacketSend,
            WechatPageType.WechatGroupRedPacketDetail to ::isGroupRedPacketDetail,
            WechatPageType.WechatPersonalRedPacketReceive to ::isPersonalRedPacketReceiveA,
            WechatPageType.WechatPersonalRedPacketReceive2 to ::isPersonalRedPacketReceiveB,
            WechatPageType.WeChatTransferDetail to ::isTransferDetail,
            WechatPageType.WeChatTransferInDetail to ::isTransferInDetail,
            WechatPageType.WeChatBillDetail to ::isBillDetail,
            WechatPageType.WeChatTransferDetailWaiting to ::isTransferWaiting,
            WechatPageType.WechatWithdrawSuccess to ::isWithdrawSuccess,
            WechatPageType.WechatWithdrawDetail to ::isWithdrawDetail,
            WechatPageType.WechatChargeDetail to ::isChargeDetail,
            WechatPageType.WechatPayPassword to ::isPayPassword,
            WechatPageType.WeChatPaySuccess to ::isPaySuccess,
        )
        for ((type, matcher) in matchers) {
            if (matcher(textNodes)) return type
        }
        return WechatPageType.UNKNOWN
    }

    private fun label(n: NodeSnapshot): String = n.label.trim()
    private fun exact(n: NodeSnapshot, s: String): Boolean = label(n) == s
    private fun labelOrInline(n: NodeSnapshot, s: String): Boolean {
        val t = label(n)
        return t == s || t.startsWith("$s：") || t.startsWith("$s:")
    }
    private fun hasLabel(nodes: List<NodeSnapshot>, s: String): Boolean = nodes.any { labelOrInline(it, s) }
    private fun hasExact(nodes: List<NodeSnapshot>, s: String): Boolean = nodes.any { exact(it, s) }
    private fun hasPrefix(nodes: List<NodeSnapshot>, p: String): Boolean = nodes.any { label(it).startsWith(p) }
    private fun hasSuffix(nodes: List<NodeSnapshot>, s: String): Boolean = nodes.any { label(it).endsWith(s) }
    private fun hasRegex(nodes: List<NodeSnapshot>, r: Regex): Boolean = nodes.any { r.containsMatchIn(label(it)) }
    private fun isImageView(n: NodeSnapshot): Boolean = n.className.endsWith("ImageView")
    private fun isTextView(n: NodeSnapshot): Boolean = n.className.endsWith("TextView") || n.className.isBlank()
    private fun hasImageLabel(nodes: List<NodeSnapshot>, s: String): Boolean =
        nodes.any { isImageView(it) && (it.text.trim() == s || it.desc.trim() == s || it.label == s) }
    private fun hasTextViewExact(nodes: List<NodeSnapshot>, s: String): Boolean =
        nodes.any { isTextView(it) && it.text.trim() == s || (it.className.endsWith("TextView") && label(it) == s) }

    // 1. fa.i：的红包 + OR(红包金额..等待对方领取 / N个红包共X.XX元)
    private fun isPersonalRedPacketSend(nodes: List<NodeSnapshot>): Boolean =
        hasSuffix(nodes, "的红包") && (hasRegex(nodes, sendRegex1) || hasRegex(nodes, sendRegex2))

    // 2. fa.d：的红包 + 精确「元」 + 领取进度OR + ImageView返回 + ImageView更多
    private fun isGroupRedPacketDetail(nodes: List<NodeSnapshot>): Boolean =
        hasSuffix(nodes, "的红包") && hasExact(nodes, "元") &&
            groupProgressRegexes.any { r -> hasRegex(nodes, r) } &&
            hasImageLabel(nodes, "返回") && hasImageLabel(nodes, "更多")

    // 3. fa.g：的红包 + ^\d+\.\d{2}$ 纯数字节点 + ^(\d+\.\d{2})元$ 节点
    private fun isPersonalRedPacketReceiveA(nodes: List<NodeSnapshot>): Boolean =
        hasSuffix(nodes, "的红包") && hasRegex(nodes, pureDec2Regex) && hasRegex(nodes, dec2YuanRegex)

    // 4. fa.h：的红包 + 两位小数/¥金额 + 精确「元」 + ImageView返回/更多（排在 A 后）
    private fun isPersonalRedPacketReceiveB(nodes: List<NodeSnapshot>): Boolean =
        hasSuffix(nodes, "的红包") && (hasRegex(nodes, pureDec2Regex) || nodes.any { Regex("""^[¥￥]\d+\.\d{2}$""").matches(label(it)) }) &&
            hasExact(nodes, "元") && hasImageLabel(nodes, "返回") && hasImageLabel(nodes, "更多")

    // 5. fa.j：转账-转给 + 当前状态 + 转账时间 + 支付方式
    private fun isTransferDetail(nodes: List<NodeSnapshot>): Boolean =
        hasPrefix(nodes, "转账-转给") && hasLabel(nodes, "当前状态") && hasLabel(nodes, "转账时间") && hasLabel(nodes, "支付方式")

    // 6. fa.l：商家转账-来自 + 付款商家 + 收款方式 + 转账时间
    private fun isTransferInDetail(nodes: List<NodeSnapshot>): Boolean =
        hasPrefix(nodes, "商家转账-来自") && hasLabel(nodes, "付款商家") && hasLabel(nodes, "收款方式") && hasLabel(nodes, "转账时间")

    // 7. fa.b：当前状态 + 时间OR + 状态值OR（三元组）
    private fun isBillDetail(nodes: List<NodeSnapshot>): Boolean {
        val hasStatusLabel = hasLabel(nodes, "当前状态")
        val hasTime = listOf("支付时间", "转账时间", "收款时间", "到账时间", "时间").any { hasLabel(nodes, it) }
        val statusOk = hasExact(nodes, "支付成功") || hasPrefix(nodes, "已存入") || hasExact(nodes, "收款成功") ||
            nodes.any { label(it).contains("交易成功") } || hasExact(nodes, "已收钱") || hasRegex(nodes, refundWithMoneyRegex)
        return hasStatusLabel && hasTime && statusOk
    }

    // 8. fa.k：排除四tab + 状态OR + 金额 + 时间/日期OR
    private fun isTransferWaiting(nodes: List<NodeSnapshot>): Boolean {
        if (hasAllFourTabs(nodes)) return false
        val statusOk = hasRegex(nodes, Regex("""^待(.*)收款$""")) || hasRegex(nodes, Regex("""^.*已收款$""")) || hasPrefix(nodes, "你已收款，")
        val timeOk = listOf("转账时间", "收款时间", "时间").any { hasLabel(nodes, it) } || hasRegex(nodes, dateTimeRegex)
        return statusOk && hasRegex(nodes, AMOUNT_REGEX) && timeOk
    }

    // 9. fa.n：零钱提现 + 发起提现申请 + 提现金额 + 到账银行卡
    private fun isWithdrawSuccess(nodes: List<NodeSnapshot>): Boolean =
        hasExact(nodes, "零钱提现") && hasLabel(nodes, "发起提现申请") && hasLabel(nodes, "提现金额") && hasLabel(nodes, "到账银行卡")

    // 10. fa.m + 提示词 OR 时间组：零钱提现前缀 + 当前状态 + 发起提现 + 提现金额 + (申请时间|到账时间)
    private fun isWithdrawDetail(nodes: List<NodeSnapshot>): Boolean =
        hasPrefix(nodes, "零钱提现") && hasLabel(nodes, "当前状态") && hasLabel(nodes, "发起提现") && hasLabel(nodes, "提现金额") &&
            (hasLabel(nodes, "申请时间") || hasLabel(nodes, "到账时间"))

    // 11. fa.c：零钱充值- + 当前状态 + 充值完成 + 充值时间 + 支付方式
    private fun isChargeDetail(nodes: List<NodeSnapshot>): Boolean =
        hasPrefix(nodes, "零钱充值-") && hasLabel(nodes, "当前状态") && hasLabel(nodes, "充值完成") &&
            hasLabel(nodes, "充值时间") && hasLabel(nodes, "支付方式")

    // 12. fa.e：tenpay_keyboard_1/2/3(TextView) + tenpay_keyboard_d(Button) + 完成 + 密码框前缀 + 付款方式 + 金额
    private fun isPayPassword(nodes: List<NodeSnapshot>): Boolean {
        val allStructure = nodes
        fun hasViewId(id: String, clsSuffix: String): Boolean = allStructure.any {
            it.viewId.substringAfterLast('/') == id && it.className.endsWith(clsSuffix)
        }
        return hasViewId("tenpay_keyboard_1", "TextView") &&
            hasViewId("tenpay_keyboard_2", "TextView") &&
            hasViewId("tenpay_keyboard_3", "TextView") &&
            hasViewId("tenpay_keyboard_d", "Button") &&
            hasExact(nodes, "完成") && hasPrefix(nodes, "密码框,共六位数字") && hasLabel(nodes, "付款方式") &&
            hasRegex(nodes, AMOUNT_REGEX)
    }

    // 13. fa.f：支付成功/充值成功 OR + 金额正则 + 排除(首页&点单) + 排除(支付成功&去下单)
    private fun isPaySuccess(nodes: List<NodeSnapshot>): Boolean {
        val bannerOr = hasExact(nodes, "支付成功") || hasExact(nodes, "充值成功")
        val hasAmount = hasRegex(nodes, AMOUNT_REGEX)
        val excludeA = hasTextViewExact(nodes, "首页") && hasTextViewExact(nodes, "点单")
        val excludeB = hasTextViewExact(nodes, "支付成功") && hasTextViewExact(nodes, "去下单")
        return bannerOr && hasAmount && !excludeA && !excludeB
    }

    fun parseRedPacketSendAmountCents(text: String): Long? {
        val m1 = sendRegex1.find(text)
        val numStr = when {
            m1 != null -> m1.groupValues[1]
            else -> sendRegex2.find(text)?.groupValues?.get(2)
        } ?: return null
        return com.qianjiassistant.app.core.Money.parseToCents(numStr)?.takeIf { it > 0L }
    }

    fun isDec2Pure(text: String): Boolean = pureDec2Regex.matches(text.trim())
    fun parseDec2OrYen(text: String): Long? = com.qianjiassistant.app.core.Money.parseToCents(text.trim())?.takeIf { it > 0L }
    fun parseDec2YuanText(text: String): Long? {
        val m = dec2YuanRegex.find(text.trim()) ?: return null
        return com.qianjiassistant.app.core.Money.parseToCents(m.groupValues[1])?.takeIf { it > 0L }
    }
}
