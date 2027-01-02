package com.qianjiassistant.app.core.shopping

object OrderRemarkCleaner {
    private val badgeWords = setOf("百亿补贴", "品牌", "官方正品", "旗舰店", "预售", "新品")
    private val prefixBadgeRegex = Regex("""^(?:(?:百亿补贴|百亿孙贴|百亿补帖)\s*(?:品牌)?\s*|官方正品\s+|京东超市\s*|品牌\s+)""")
    private val salesTailRegex = Regex(
        """\s*(已拼\s*[\d.]+\s*[万wW]?\s*\+?\s*件?|已售\s*[\d.]+\s*[万wW]?\s*\+?\s*件?|\d+\s*人付款|券后价.*)$"""
    )
    private val whitespaceRegex = Regex("""\s+""")

    fun cleanProductTitle(raw: String): String {
        var s = raw.replace(whitespaceRegex, " ").trim().trimStart('[', '「', '丨').trim()
        s = s.replace(Regex("""^商品名称\s*[:：]\s*"""), "").trim()
        s = s.replace(Regex("""\s*[,，;；]\s*单价\s*[:：].*$"""), "")
            .replace(Regex("""\s+单价\s*[:：]\s*[\d.]+.*$"""), "").trim()
        while (true) {
            val m = prefixBadgeRegex.find(s) ?: break
            val rest = s.substring(m.value.length).trim()
            if (rest.isEmpty()) break
            s = rest
        }
        s = s.split(' ').filter { it.isNotBlank() && it !in badgeWords }.joinToString(" ")
        while (true) {
            val next = s.replace(salesTailRegex, "").trim()
            if (next == s) break
            s = next
        }
        return s.trimEnd('.', '…', '·', ':', '：').trim().take(45)
    }

    fun buildOrderRemark(
        titles: List<String>,
        spec: String?,
        totalCountHint: Int?,
        fallbackMerchant: String = "",
    ): String {
        val cleaned = titles.map { cleanProductTitle(it) }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return fallbackMerchant.ifBlank { "购物订单" }

        val countHint = totalCountHint ?: cleaned.size
        val suffix = if (cleaned.size > 1 || countHint > 1) " 等${totalCountHint ?: cleaned.size}件" else ""
        val title = cleaned.first()
        val specPart = spec?.replace(whitespaceRegex, " ")?.trim().orEmpty().take(12)
        if (specPart.isNotEmpty() && !title.contains(specPart)) {
            val maxTitleLen = (45 - suffix.length - specPart.length - 1).coerceAtLeast(8)
            return title.take(maxTitleLen) + " " + specPart + suffix
        }
        return title.take(45 - suffix.length) + suffix
    }
}
