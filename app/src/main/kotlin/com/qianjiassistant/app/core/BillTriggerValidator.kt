package com.qianjiassistant.app.core

object BillTriggerValidator {
    enum class Scene { PAY_SUCCESS, BILL_DETAIL }

    data class Candidate(
        val source: String,
        val scene: Scene,
        val amountCents: Long,
        val merchant: String,
        val payMethod: String?,
        val orderNo: String?,
        val explicitTimeMillis: Long?,
        val hasStandaloneBanner: Boolean,
        val hasExpenseStatus: Boolean,
        val hasNonExpenseScene: Boolean,
        val hasListMarker: Boolean,
        val hasBusinessLabel: Boolean,
    )

    val EXPENSE_SUCCESS_STATUSES = setOf(
        "支付成功", "付款成功", "交易成功", "免密支付成功", "自动扣款成功",
        "等待确认收货", "等待发货", "等待对方确认收货",
    )

    val BUSINESS_LABEL_NAMES = setOf(
        "商品说明", "商品名称", "商户全称", "商户名称", "商户", "收款方全称", "收款方", "收款商户",
    )

    private val nonExpenseStatusExact = setOf(
        "转账", "转账成功", "收款", "收款成功", "已收款", "收钱到账",
        "退款", "退款中", "退款成功", "已退款", "部分退款", "已全额退款",
        "信用卡还款", "还款成功", "零钱提现", "提现成功",
    )

    private val nonExpenseHeaderPrefixes = listOf("转账", "红包", "信用卡还款", "还款", "退款", "提现")

    private val merchantStopWords = setOf(
        "支付成功", "付款成功", "交易成功", "微信支付", "支付宝", "返回", "完成", "详情",
        "金额", "支付金额", "付款金额", "支付方式", "付款方式", "扣款方式", "当前状态", "交易状态",
    )

    fun isStandaloneSuccessBanner(text: String): Boolean {
        val t = text.trim().trimEnd('！', '!', '。').trim()
        return t == "支付成功" || t == "付款成功"
    }

    fun hasNonExpenseStatusText(texts: List<String>): Boolean = texts.any { raw ->
        val t = raw.trim().removePrefix("当前状态").removePrefix("交易状态").trim('：', ':', ' ')
        t in nonExpenseStatusExact
    }

    fun hasNonExpenseHeaderText(headerTexts: List<String>): Boolean = headerTexts.any { raw ->
        val t = raw.trim()
        t.length <= 20 && nonExpenseHeaderPrefixes.any { t.startsWith(it) }
    }

    fun hasExplicitBusinessLabel(texts: List<String>): Boolean = texts.any { raw ->
        val t = raw.trim()
        BUSINESS_LABEL_NAMES.any { bl -> t == bl || t.startsWith("$bl：") || t.startsWith("$bl:") }
    }

    fun isValidPayMethod(raw: String?): Boolean {
        val v = raw?.trim().orEmpty()
        if (v.length !in 2..30) return false
        if (v.endsWith("：") || v.endsWith(":")) return false
        if (PaymentFields.isAmountLike(v)) return false
        if (Regex("""\d{4}[-年/]\d{1,2}""").containsMatchIn(v)) return false
        if (v in EXPENSE_SUCCESS_STATUSES || v in merchantStopWords) return false
        return true
    }

    fun isValidMerchant(raw: String): Boolean {
        val m = raw.trim().replace(" ", "")
        if (m.length !in 1..40) return false
        if (m.startsWith("未提取到商户") || m.startsWith("待核对商户")) return false
        if (m in merchantStopWords || m in BUSINESS_LABEL_NAMES) return false
        if (m.endsWith("：") || m.endsWith(":")) return false
        if (PaymentFields.isAmountLike(m)) return false
        if (Regex("""^\d{4}[-年/.]\d{1,2}""").containsMatchIn(m) || Regex("""\d{1,2}:\d{2}""").containsMatchIn(m)) return false
        return true
    }

    fun isValidOrderNo(raw: String?): Boolean = PaymentFields.sanitizeOrderNo(raw) != null

    fun validate(c: Candidate): String? {
        if (c.source != "微信" && c.source != "支付宝") return "不支持的来源平台"
        if (c.hasListMarker) return "账单列表页不作为触发条件"
        if (c.hasNonExpenseScene) return "非首版支出支付场景（转账/红包/退款/还款/提现/收款）"
        if (!Money.isValidBillAmountCents(c.amountCents)) return "金额无效或超出范围"
        if (!isValidMerchant(c.merchant)) return "商户名称缺失或不可靠"
        val methodOk = isValidPayMethod(c.payMethod)
        val orderOk = isValidOrderNo(c.orderNo)
        val timeOk = c.explicitTimeMillis != null

        when (c.scene) {
            Scene.BILL_DETAIL -> {
                if (!c.hasExpenseStatus) return "详情页缺少支出交易终态"
                if (!timeOk) return "详情页缺少真实交易时间（禁止系统时间兜底）"
                if (!methodOk && !orderOk && !c.hasBusinessLabel) return "详情页缺少支付方式/订单号/商品说明业务字段"
            }
            Scene.PAY_SUCCESS -> {
                if (!c.hasStandaloneBanner) return "缺少独立支付成功横幅"
                if (!methodOk && !orderOk && !timeOk) return "支付成功页缺少支付方式/订单号/支付时间佐证字段"
            }
        }
        return null
    }

    fun isNonPaymentWeChatActivity(activityClassName: String?): Boolean {
        val cls = activityClassName?.trim().orEmpty()
        if (cls.isEmpty()) return false
        return cls.contains(".chatting.", ignoreCase = true) ||
            cls.endsWith("ChattingUI", ignoreCase = true) ||
            cls.endsWith("LauncherUI", ignoreCase = true)
    }

    fun hasChatWindowNodes(root: NodeSnapshot?): Boolean {
        if (root == null) return false
        val nodes = root.flatten().filter { it.isVisibleToUser && !it.isPassword }
        val screenH = root.bottom - root.top
        val labels = nodes.map { it.text.trim().ifEmpty { it.desc.trim() } }.filter { it.isNotEmpty() }
        if (labels.any { it == "按住说话" || it == "发消息" || it == "可按住 转文字" || it == "可按住转文字" }) return true
        if (screenH > 0) {
            val bottomInput = nodes.any { n ->
                n.className.contains("EditText", ignoreCase = true) && n.top > root.top + screenH * 0.80f
            }
            val bottomLabels = nodes.filter { n -> n.top > root.top + screenH * 0.80f }
                .map { it.text.trim().ifEmpty { it.desc.trim() } }.toSet()
            val bottomChatBar = "表情" in bottomLabels && ("更多功能" in bottomLabels || "语音" in bottomLabels)
            if (bottomInput || bottomChatBar) return true
        }
        return false
    }
}
