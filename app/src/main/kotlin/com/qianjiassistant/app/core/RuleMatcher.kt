package com.qianjiassistant.app.core

data class RuleMatch(
    val rule: RuleItem?,
    val categoryPath: String?,
    val accountName: String,
    val bookName: String,
    val tags: String,
    val useCategoryPicker: Boolean,
)

object RuleMatcher {
    fun match(
        rules: List<RuleItem>,
        merchant: String,
        remark: String,
        type: BillType,
        settings: AppSettings,
        payMethodAccount: String = "",
        lastBook: String = "",
        lastAccount: String = "",
    ): RuleMatch {
        val haystack = "$merchant $remark".lowercase()
        val rule = rules.filter {
            it.type == type && it.keyword.trim().isNotEmpty() && haystack.contains(it.keyword.trim().lowercase())
        }.maxByOrNull { it.keyword.trim().length }
        val account = if (settings.useLastAccountBook) {
            firstNonBlank(lastAccount, payMethodAccount, settings.defaultAccount)
        } else {
            firstNonBlank(settings.defaultAccount, payMethodAccount)
        }
        val book = if (settings.useLastAccountBook) {
            firstNonBlank(lastBook, settings.defaultBook)
        } else {
            settings.defaultBook
        }
        val categoryPath = rule?.categoryPath
        val picker = settings.useQianjiCategoryPicker && type != BillType.TRANSFER &&
            (settings.categoryMode == CategoryMode.ALWAYS_PICKER || categoryPath.isNullOrBlank())
        return RuleMatch(
            rule = rule,
            categoryPath = if (picker) null else categoryPath,
            accountName = account,
            bookName = book,
            tags = rule?.tags.orEmpty(),
            useCategoryPicker = picker,
        )
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

    /**
     * Resolves to an exact synced Qianji account name when possible. Qianji public API rejects unknown account names.
     */
    fun resolveAccountName(
        currentAccount: String,
        payMethod: String?,
        source: String,
        settings: AppSettings,
        accounts: List<AccountItem>,
    ): String {
        if (accounts.isEmpty()) return currentAccount.ifBlank { settings.defaultAccount.ifBlank { source } }
        val names = accounts.map { it.name }.toSet()
        if (currentAccount.trim() in names && currentAccount.isNotBlank()) return currentAccount.trim()
        val raw = payMethod.orEmpty().trim().ifBlank { currentAccount.trim() }
        if (raw in names) return raw

        val tail4 = Regex("""(\d{4})""").findAll(raw).lastOrNull()?.groupValues?.get(1)
        if (tail4 != null) {
            accounts.firstOrNull { it.name.contains(tail4) }?.let { return it.name }
        }

        fun bankKey(s: String): String = when {
            s.contains("招商") || s.contains("招行") -> "招行"
            s.contains("工商") || s.contains("工行") -> "工行"
            s.contains("建设") || s.contains("建行") -> "建行"
            s.contains("农业") || s.contains("农行") -> "农行"
            s.contains("中国") || s.contains("中行") -> "中行"
            s.contains("交通") || s.contains("交行") -> "交行"
            s.contains("邮储") || s.contains("邮政") -> "邮储"
            else -> ""
        }
        val rb = bankKey(raw)
        if (rb.isNotEmpty()) {
            val rc = raw.contains("信用卡")
            val matchBank = accounts.firstOrNull { a -> bankKey(a.name) == rb && a.name.contains("信用卡") == rc }
                ?: accounts.firstOrNull { bankKey(it.name) == rb }
            if (matchBank != null) return matchBank.name
        }

        if (settings.defaultAccount.isNotBlank() && settings.defaultAccount in names) return settings.defaultAccount
        accounts.firstOrNull { it.name == source }?.let { return it.name }
        return currentAccount.ifBlank { source }
    }
}
