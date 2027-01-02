package com.qianjiassistant.app.core

object ShoppingAccountResolver {
    private val trailingArrowChars = charArrayOf('>', '›', '〉', '∨', '⌄', '＞', ' ', '\t')
    private val genericPayWords = setOf(
        "银行卡支付", "储蓄卡支付", "信用卡支付", "在线支付", "组合支付", "快捷支付",
        "微信支付", "支付宝支付", "先用后付", "花呗", "支付宝", "微信",
    )
    private val platformLabels = setOf("拼多多", "京东", "淘宝", "唯品会")

    fun cleanPayMethod(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var s = raw.trim().trimEnd(*trailingArrowChars).trim()
        while (s.isNotEmpty() && s.last() in trailingArrowChars) {
            s = s.dropLast(1).trimEnd(*trailingArrowChars)
        }
        return s
    }

    private fun sanitizeAccountText(raw: String?): String {
        val s = cleanPayMethod(raw)
        if (s.isBlank() || '>' in s || '>' in raw.orEmpty()) return ""
        if (s in genericPayWords || s in platformLabels || s == "未设置") return ""
        return s
    }

    fun isSpecificPayMethod(cleanPay: String, localAccountNames: Set<String>): Boolean {
        if (cleanPay.isEmpty() || '¥' in cleanPay || '￥' in cleanPay || cleanPay.contains("复制")) return false
        if (cleanPay == "先用后付") return false
        if (cleanPay in localAccountNames && cleanPay !in genericPayWords) return true
        val hasTail4 = Regex("""\d{4}""").containsMatchIn(cleanPay)
        val bankWords = listOf(
            "银行", "招行", "招商", "工商", "工行", "建行", "建设", "农行", "农业", "中行", "中国",
            "交行", "交通", "邮储", "民生", "兴业", "光大", "浦发", "中信", "平安银行",
        )
        val hasBank = bankWords.any { cleanPay.contains(it) }
        return hasBank || hasTail4
    }

    fun resolve(
        payMethodRaw: String?,
        lastAccount: String,
        defaultAccount: String,
        accounts: List<AccountItem>,
        settings: AppSettings,
    ): String {
        val cleanLast = sanitizeAccountText(lastAccount)
        val cleanDefault = sanitizeAccountText(defaultAccount)
        val cleanPm = cleanPayMethod(payMethodRaw)

        if (settings.useLastAccountBook && cleanLast.isNotEmpty()) {
            return cleanLast
        }

        val names = accounts.map { it.name }.toSet()
        if (isSpecificPayMethod(cleanPm, names) && names.isNotEmpty()) {
            if (cleanPm in names) return cleanPm
            val tail4 = Regex("""(\d{4})""").findAll(cleanPm).lastOrNull()?.groupValues?.get(1)
            if (tail4 != null) {
                accounts.firstOrNull { it.name.contains(tail4) }?.let { return it.name }
            }
            val matched = RuleMatcher.resolveAccountName("", cleanPm, "", AppSettings(defaultAccount = ""), accounts)
            if (matched in names) return matched
        }

        if (cleanDefault.isNotEmpty()) return cleanDefault
        if (cleanLast.isNotEmpty()) return cleanLast
        return ""
    }
}
