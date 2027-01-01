package com.qianjiassistant.app.core

data class SyncDiff(
    val addedCategories: List<CategoryItem>,
    val changedCategories: List<Pair<CategoryItem, CategoryItem>>,
    val missingCategories: List<CategoryItem>,
    val unchangedCategoryCount: Int,
    val addedAccounts: List<AccountItem>,
    val changedAccounts: List<Pair<AccountItem, AccountItem>>,
    val missingAccounts: List<AccountItem>,
    val unchangedAccountCount: Int,
    val stagedBookCount: Int = 0,
    val addedBookCount: Int = 0,
    val missingBookCount: Int = 0,
    val defaultBookNameFromSync: String? = null,
    val bookNamesPreview: List<String> = emptyList(),
)

object SyncPageReader {
    private val chromeLabels = setOf(
        "分类管理", "资产管理", "支出", "收入", "添加", "新建", "编辑", "删除", "保存", "取消", "完成", "确定", "返回",
        "更多", "搜索", "设置", "全部", "默认", "常用", "排序", "管理", "展开", "收起", "一级分类", "二级分类",
        "子分类", "添加子分类", "修改图标", "选择图标", "名称", "分类名称", "账户名称", "账户类型", "总资产", "净资产",
        "总负债", "负债", "余额", "可用额度", "查看全部", "我的", "首页", "记账", "统计",
        "关闭", "转账", "再记", "点此输入金额", "点此输入", "账单标记", "记账键盘", "标签", "备注", "金额", "优惠", "优惠金额",
        "手续费", "图片", "账本", "账户", "分类", "选择分类", "日期", "时间", "不计收支", "不计入", "拆分", "模板", "周期",
        "支出方式", "收入方式", "备注信息", "开关", "其他还款", "补贴", "公积金",
        "长按拖动排序", "拖动排序", "排序方式", "新增分类", "新建分类", "添加分类", "分类详情", "编辑分类", "新建一级分类",
        "本月收入", "本月支出", "账户概览", "分组管理", "隐藏账户", "已隐藏", "信用额度", "账户详情", "资产明细", "添加账户",
    )
    private val accountTypes = listOf("储蓄卡", "信用卡", "现金", "电子钱包", "微信", "支付宝", "投资账户", "理财", "负债账户", "预付卡", "网络支付")

    private fun isAmountText(text: String): Boolean =
        text.any { it.isDigit() } && (text.contains("¥") || text.contains("￥") || Regex("""^[\d,]+(\.\d+)?$""").matches(text))

    private fun looksLikeCategoryName(text: String): Boolean {
        val t = text.trim()
        if (t.isBlank() || t.length !in 1..10 || t in chromeLabels) return false
        if (!t.any { it.isLetter() }) return false
        if ("点此" in t || "…" in t || "..." in t || "键盘" in t || "长按" in t || "排序" in t) return false
        if (isAmountText(t)) return false
        if (t.any { ch -> ch in "：:。！？!?,，/\\%¥￥$()-+" }) return false
        if (Regex("""^\d+.*$""").matches(t)) return false
        return true
    }

    private fun isBillEditorPage(texts: List<String>): Boolean =
        texts.any { "记账键盘" in it || "点此输" in it || "账单标记" in it } ||
            (texts.contains("保存") && texts.contains("再记"))

    fun looksLikeCategoryPage(root: NodeSnapshot): Boolean {
        val texts = root.allTexts()
        if (isBillEditorPage(texts)) return false
        val all = root.flatten()
        val hasExpenseTab = all.any { it.label.trim() == "支出" }
        val hasIncomeTab = all.any { it.label.trim() == "收入" }
        val explicitTypeTitle = texts.any { "支出分类" in it || "收入分类" in it }
        val hasCatTitle = texts.any { "分类管理" in it || "分类设置" in it }
        return explicitTypeTitle || (hasExpenseTab && hasIncomeTab && hasCatTitle)
    }

    fun looksLikeAccountPage(root: NodeSnapshot): Boolean {
        val texts = root.allTexts()
        if (isBillEditorPage(texts) || looksLikeCategoryPage(root)) return false
        val hasSummary = texts.any { "总资产" in it || "净资产" in it || "账户分组" in it }
        if (hasSummary) return true
        if (texts.contains("分类管理") || texts.contains("分类设置")) return false
        return root.flatten().any { it.label.trim() == "资产管理" && it.top < 420 }
    }

    fun extractCategories(root: NodeSnapshot): List<CategoryItem> {
        val all = root.flatten().filter { !it.isPassword }
        val labels = all.filter { looksLikeCategoryName(it.label) && it.bottom > it.top }
        val currentType = detectCategoryType(root)

        val result = LinkedHashMap<String, CategoryItem>()
        for (node in labels) {
            val parent = findParentByIndent(all, labels, node)
            val item = CategoryItem(
                id = "sync_${currentType.code}_${parent.orEmpty()}_${node.label}",
                name = node.label,
                parentName = parent?.takeIf { it != node.label },
                type = currentType,
                iconKey = IconMapping.forName(node.label, node.desc),
                sourceSummary = "手动同步采集",
            )
            result.putIfAbsent(item.key, item)
        }
        return result.values.toList()
    }

    private fun findParentByIndent(
        all: List<NodeSnapshot>,
        labels: List<NodeSnapshot>,
        target: NodeSnapshot,
    ): String? {
        if (target.left <= 80) return null
        val above = labels.filter {
            it.left < target.left - 30 && it.top < target.top && target.top - it.top < 260 && looksLikeCategoryName(it.label)
        }
        return above.maxByOrNull { it.top }?.label
    }

    private fun detectCategoryType(root: NodeSnapshot): BillType {
        val all = root.flatten()
        val incomeTab = all.firstOrNull { it.label == "收入" }
        val expenseTab = all.firstOrNull { it.label == "支出" }
        if (incomeTab?.isSelected == true && expenseTab?.isSelected != true) return BillType.INCOME
        val texts = root.allTexts()
        if (texts.any { "收入分类" in it } && !texts.any { "支出分类" in it }) return BillType.INCOME
        return BillType.EXPENSE
    }

    fun isCleanCategoryLabel(text: String): Boolean = looksLikeCategoryName(text)

    fun isCleanAccountLabel(text: String): Boolean {
        val t = text.trim()
        return t.length in 2..24 && t !in chromeLabels && !isAmountText(t) && t.any { it.isLetter() } &&
            !t.startsWith("点此") && !t.contains("…") && "长按" !in t &&
            t.none { ch -> ch in "：:。！？!?，," } && accountTypes.none { type -> t == type }
    }

    fun detectCategoryTypeOrNull(root: NodeSnapshot): BillType? {
        val all = root.flatten()
        val incomeTab = all.firstOrNull { it.label == "收入" }
        val expenseTab = all.firstOrNull { it.label == "支出" }
        if (incomeTab?.isSelected == true && expenseTab?.isSelected != true) return BillType.INCOME
        if (expenseTab?.isSelected == true && incomeTab?.isSelected != true) return BillType.EXPENSE
        val texts = root.allTexts()
        if (texts.any { "收入分类" in it } && !texts.any { "支出分类" in it }) return BillType.INCOME
        if (texts.any { "支出分类" in it } && !texts.any { "收入分类" in it }) return BillType.EXPENSE
        return null
    }

    fun extractAccounts(root: NodeSnapshot): List<AccountItem> {
        val all = root.flatten().filter { !it.isPassword }
        val labels = all.filter {
            val t = it.label
            t.length in 2..24 && t !in chromeLabels && !isAmountText(t) && t.any { it.isLetter() } &&
                !t.startsWith("点此") && !t.contains("…") &&
                t.none { ch -> ch in "：:。！？!?，," } && accountTypes.none { type -> t == type }
        }
        val result = LinkedHashMap<String, AccountItem>()
        for (node in labels) {
            val above = labels.filter { it.top < node.top && node.top - it.top < 220 && it.left <= node.left + 40 }
                .maxByOrNull { it.top }
            val typeLabel = all.filter { n ->
                n.label in accountTypes && n.top <= node.top && node.top - n.top < 500
            }.maxByOrNull { it.top }?.label ?: above?.label?.takeIf { it in accountTypes }
            val item = AccountItem(
                name = node.label,
                typeLabel = typeLabel,
                iconKey = IconMapping.forName(node.label, node.desc),
                sourceSummary = "手动同步采集",
            )
            result.putIfAbsent(item.key, item)
        }
        return result.values.toList()
    }
}

class SyncSession(
    val existingCategories: List<CategoryItem>,
    val existingAccounts: List<AccountItem>,
    val existingBooks: List<BookItem> = emptyList(),
) {
    private val stagedCategoryMap = LinkedHashMap<String, CategoryItem>()
    private val stagedAccountMap = LinkedHashMap<String, AccountItem>()
    private val stagedBookMap = LinkedHashMap<String, BookItem>()
    var isCollecting: Boolean = false
        private set
    var isCancelled: Boolean = false
        private set
    var lastMergedBooks: List<BookItem> = emptyList()
        private set

    fun start() {
        if (!isCancelled) isCollecting = true
    }

    fun stopCollecting() {
        isCollecting = false
    }

    fun cancel() {
        isCollecting = false
        isCancelled = true
        stagedCategoryMap.clear()
        stagedAccountMap.clear()
        stagedBookMap.clear()
    }

    fun offerCategories(items: List<CategoryItem>) {
        if (!isCollecting || isCancelled) return
        synchronized(stagedCategoryMap) {
            for (item in items) {
                val old = stagedCategoryMap[item.key]
                stagedCategoryMap[item.key] = if (item.iconFileName == null && old?.iconFileName != null) {
                    item.copy(iconFileName = old.iconFileName)
                } else {
                    item
                }
            }
        }
    }

    fun offerAccounts(items: List<AccountItem>) {
        if (!isCollecting || isCancelled) return
        synchronized(stagedAccountMap) {
            for (item in items) {
                val old = stagedAccountMap[item.key]
                stagedAccountMap[item.key] = if (item.iconFileName == null && old?.iconFileName != null) {
                    item.copy(iconFileName = old.iconFileName)
                } else {
                    item
                }
            }
        }
    }

    val stagedCategoryCount: Int get() = synchronized(stagedCategoryMap) { stagedCategoryMap.size }
    val stagedAccountCount: Int get() = synchronized(stagedAccountMap) { stagedAccountMap.size }

    fun offerBooks(items: List<BookItem>) {
        if (!isCollecting || isCancelled) return
        synchronized(stagedBookMap) {
            for (item in items) {
                val old = stagedBookMap[item.key]
                // Keep a previously confirmed default flag if this observation did not carry default state.
                stagedBookMap[item.key] = item.copy(isDefault = item.isDefault || (old?.isDefault == true))
            }
        }
    }

    val stagedBookCount: Int get() = synchronized(stagedBookMap) { stagedBookMap.size }

    fun stagedBooksSnapshot(): List<BookItem> = synchronized(stagedBookMap) { stagedBookMap.values.toList() }

    fun stagedCategoriesSnapshot(): List<CategoryItem> = synchronized(stagedCategoryMap) { stagedCategoryMap.values.toList() }

    fun stagedAccountsSnapshot(): List<AccountItem> = synchronized(stagedAccountMap) { stagedAccountMap.values.toList() }

    fun defaultBookFromStaged(): String? = stagedBooksSnapshot().firstOrNull { it.isDefault }?.name

    fun attachCategoryIcons(iconFiles: Map<String, String>) = synchronized(stagedCategoryMap) {
        for ((key, fileName) in iconFiles) {
            val existing = stagedCategoryMap[key] ?: continue
            stagedCategoryMap[key] = existing.copy(iconFileName = fileName)
        }
    }

    fun attachAccountIcons(iconFiles: Map<String, String>) = synchronized(stagedAccountMap) {
        for ((key, fileName) in iconFiles) {
            val existing = stagedAccountMap[key] ?: continue
            stagedAccountMap[key] = existing.copy(iconFileName = fileName)
        }
    }

    fun diff(): SyncDiff {
        if (isCancelled) {
            return SyncDiff(
                addedCategories = emptyList(),
                changedCategories = emptyList(),
                missingCategories = existingCategories,
                unchangedCategoryCount = 0,
                addedAccounts = emptyList(),
                changedAccounts = emptyList(),
                missingAccounts = existingAccounts,
                unchangedAccountCount = existingAccounts.size,
            )
        }
        val existingCatMap = existingCategories.associateBy { it.key }
        val stagedCats = synchronized(stagedCategoryMap) { stagedCategoryMap.values.toList() }
        val seenCatKeys = stagedCats.map { it.key }.toSet()

        val addedCats = stagedCats.filter { it.key !in existingCatMap }
        val changedCats = stagedCats.mapNotNull { item ->
            val old = existingCatMap[item.key] ?: return@mapNotNull null
            val merged = SyncMergeRules.mergeCategory(old, item)
            if (merged.iconKey != old.iconKey || merged.iconFileName != old.iconFileName) old to merged else null
        }
        val unchangedCats = (stagedCats.size - addedCats.size - changedCats.size).coerceAtLeast(0)
        val missingCats = existingCategories.filter { it.key !in seenCatKeys }

        val existingAccMap = existingAccounts.associateBy { it.key }
        val stagedAccs = synchronized(stagedAccountMap) { stagedAccountMap.values.toList() }
        val seenAccKeys = stagedAccs.map { it.key }.toSet()

        val addedAccs = stagedAccs.filter { it.key !in existingAccMap }
        val changedAccs = stagedAccs.mapNotNull { item ->
            val old = existingAccMap[item.key] ?: return@mapNotNull null
            val merged = SyncMergeRules.mergeAccount(old, item)
            if (merged != old) old to merged else null
        }
        val unchangedAccs = (stagedAccs.size - addedAccs.size - changedAccs.size).coerceAtLeast(0)
        val missingAccs = existingAccounts.filter { it.key !in seenAccKeys }

        val booksNow = stagedBooksSnapshot()
        val defaultBookNow = defaultBookFromStaged()
        return SyncDiff(
            addedCats, changedCats, missingCats, unchangedCats, addedAccs, changedAccs, missingAccs, unchangedAccs,
            stagedBookCount = booksNow.size,
            addedBookCount = booksNow.size,
            missingBookCount = 0,
            defaultBookNameFromSync = defaultBookNow,
            bookNamesPreview = booksNow.take(20).map { if (it.isDefault) "${it.name}（默认）" else it.name },
        )
    }

    fun confirmMerge(): Pair<List<CategoryItem>, List<AccountItem>>? {
        if (isCancelled) return null
        val merged = SyncMergeRules.mergeAll(
            existingCategories = existingCategories,
            existingAccounts = existingAccounts,
            existingBooks = existingBooks,
            stagedCategories = stagedCategoriesSnapshot(),
            stagedAccounts = stagedAccountsSnapshot(),
            stagedBooks = stagedBooksSnapshot(),
        )
        isCollecting = false
        lastMergedBooks = merged.books
        return merged.categories to merged.accounts
    }
}

internal data class MergedSyncData(
    val categories: List<CategoryItem>,
    val accounts: List<AccountItem>,
    val books: List<BookItem>,
)

internal object SyncMergeRules {
    fun mergeAll(
        existingCategories: List<CategoryItem>,
        existingAccounts: List<AccountItem>,
        existingBooks: List<BookItem>,
        stagedCategories: List<CategoryItem>,
        stagedAccounts: List<AccountItem>,
        stagedBooks: List<BookItem>,
    ): MergedSyncData = MergedSyncData(
        categories = mergeCategories(existingCategories, stagedCategories),
        accounts = mergeAccounts(existingAccounts, stagedAccounts),
        books = mergeBooks(existingBooks, stagedBooks),
    )

    fun mergeCategories(existing: List<CategoryItem>, staged: List<CategoryItem>): List<CategoryItem> {
        val values = LinkedHashMap<String, CategoryItem>()
        existing.forEach { values[it.key] = it }
        staged.forEach { item -> values[item.key] = mergeCategory(values[item.key], item) }
        val stagedKeys = staged.map { it.key }.toSet()
        val out = LinkedHashMap<String, CategoryItem>()
        for (item in staged) {
            values[item.key]?.let { out.putIfAbsent(item.key, it) }
        }
        for (item in existing) {
            if (item.key !in stagedKeys) values[item.key]?.let { out.putIfAbsent(item.key, it) }
        }
        return out.values.toList()
    }

    fun mergeAccounts(existing: List<AccountItem>, staged: List<AccountItem>): List<AccountItem> {
        val values = LinkedHashMap<String, AccountItem>()
        existing.forEach { values[it.key] = it }
        staged.forEach { item -> values[item.key] = mergeAccount(values[item.key], item) }
        val stagedKeys = staged.map { it.key }.toSet()
        val out = LinkedHashMap<String, AccountItem>()
        for (item in staged) {
            values[item.key]?.let { out.putIfAbsent(item.key, it) }
        }
        for (item in existing) {
            if (item.key !in stagedKeys) values[item.key]?.let { out.putIfAbsent(item.key, it) }
        }
        return out.values.toList()
    }

    fun mergeBooks(existing: List<BookItem>, staged: List<BookItem>): List<BookItem> {
        val map = LinkedHashMap<String, BookItem>()
        existing.forEach { map[it.key] = it }
        staged.forEach { book -> map[book.key] = book }
        return map.values.toList()
    }

    fun mergeCategory(old: CategoryItem?, new: CategoryItem): CategoryItem {
        if (old == null) return new
        return old.copy(
            iconKey = if (new.iconKey != "other" || old.iconKey.isBlank()) new.iconKey else old.iconKey,
            iconFileName = new.iconFileName ?: old.iconFileName,
            sourceSummary = new.sourceSummary.ifBlank { old.sourceSummary },
            iconOverride = old.iconOverride,
        )
    }

    fun mergeAccount(old: AccountItem?, new: AccountItem): AccountItem {
        if (old == null) return new
        return old.copy(
            typeLabel = new.typeLabel ?: old.typeLabel,
            iconKey = if (new.iconKey != "wallet" || old.iconKey.isBlank()) new.iconKey else old.iconKey,
            iconFileName = new.iconFileName ?: old.iconFileName,
            sourceSummary = new.sourceSummary.ifBlank { old.sourceSummary },
            iconOverride = old.iconOverride,
        )
    }
}
