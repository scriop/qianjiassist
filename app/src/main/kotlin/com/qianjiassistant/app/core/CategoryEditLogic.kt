package com.qianjiassistant.app.core

sealed interface IconOverrideRef {
    data class Asset(val imageFile: String) : IconOverrideRef
    data class LocalFile(val fileName: String) : IconOverrideRef
}

private val OVERRIDE_FILENAME_REGEX = Regex("^[A-Za-z0-9._-]+$")

fun parseIconOverride(raw: String?): IconOverrideRef? {
    if (raw.isNullOrBlank()) return null
    val sep = raw.indexOf(':')
    if (sep <= 0) return null
    val prefix = raw.substring(0, sep)
    val name = raw.substring(sep + 1)
    if (name.isBlank() || ".." in name || '/' in name || '\\' in name || !OVERRIDE_FILENAME_REGEX.matches(name)) {
        return null
    }
    return when (prefix) {
        "asset" -> IconOverrideRef.Asset(name)
        "file" -> IconOverrideRef.LocalFile(name)
        else -> null
    }
}

fun encodeAssetOverride(imageFile: String?): String? {
    if (imageFile.isNullOrBlank()) return null
    return parseIconOverride("asset:$imageFile")?.let { "asset:$imageFile" }
}

fun encodeFileOverride(fileName: String?): String? {
    if (fileName.isNullOrBlank()) return null
    return parseIconOverride("file:$fileName")?.let { "file:$fileName" }
}

data class ReviewCategoryEdits(
    val categoryIconOverrides: Map<String, String> = emptyMap(),
    val accountIconOverrides: Map<String, String> = emptyMap(),
    val deletedCategoryKeys: Set<String> = emptySet(),
    val deletedAccountNames: Set<String> = emptySet(),
) {
    val hasChanges: Boolean
        get() = categoryIconOverrides.isNotEmpty() || accountIconOverrides.isNotEmpty() ||
            deletedCategoryKeys.isNotEmpty() || deletedAccountNames.isNotEmpty()
}

data class ReviewMergeResult(
    val categories: List<CategoryItem>,
    val accounts: List<AccountItem>,
    val books: List<BookItem>,
    val removedCategories: List<CategoryItem>,
    val removedAccounts: List<AccountItem>,
    val iconAdjustedCount: Int,
)

fun expandDeletedCategoryKeys(
    categories: List<CategoryItem>,
    deletedKeys: Set<String>,
): Set<String> {
    if (deletedKeys.isEmpty()) return emptySet()
    val expanded = LinkedHashSet(deletedKeys)
    var changed = true
    while (changed) {
        changed = false
        val removedItems = categories.filter { it.key in expanded }
        for (item in removedItems) {
            for (child in categories) {
                if (child.type == item.type && child.parentName == item.name && expanded.add(child.key)) {
                    changed = true
                }
            }
        }
    }
    return expanded
}

fun expandDeletedCategories(
    categories: List<CategoryItem>,
    selectedKeys: Set<String>,
): List<CategoryItem> {
    val expanded = expandDeletedCategoryKeys(categories, selectedKeys)
    return categories.filter { it.key in expanded }.distinctBy { it.key }
}

private data class MergedBase(
    val categories: List<CategoryItem>,
    val accounts: List<AccountItem>,
    val books: List<BookItem>,
)

private fun mergeBase(
    existingCategories: List<CategoryItem>,
    existingAccounts: List<AccountItem>,
    existingBooks: List<BookItem>,
    stagedCategories: List<CategoryItem>,
    stagedAccounts: List<AccountItem>,
    stagedBooks: List<BookItem>,
): MergedBase {
    val merged = SyncMergeRules.mergeAll(
        existingCategories = existingCategories,
        existingAccounts = existingAccounts,
        existingBooks = existingBooks,
        stagedCategories = stagedCategories,
        stagedAccounts = stagedAccounts,
        stagedBooks = stagedBooks,
    )
    return MergedBase(merged.categories, merged.accounts, merged.books)
}

fun mergeWithReviewEdits(
    existingCategories: List<CategoryItem>,
    existingAccounts: List<AccountItem>,
    existingBooks: List<BookItem>,
    stagedCategories: List<CategoryItem>,
    stagedAccounts: List<AccountItem>,
    stagedBooks: List<BookItem>,
    edits: ReviewCategoryEdits = ReviewCategoryEdits(),
): ReviewMergeResult {
    val base = mergeBase(
        existingCategories, existingAccounts, existingBooks,
        stagedCategories, stagedAccounts, stagedBooks,
    )
    val withOverridesCats = base.categories.map { c ->
        val ov = edits.categoryIconOverrides[c.key]
        if (ov != null && parseIconOverride(ov) != null) c.copy(iconOverride = ov) else c
    }
    val withOverridesAccs = base.accounts.map { a ->
        val ov = edits.accountIconOverrides[a.name]
        if (ov != null && parseIconOverride(ov) != null) a.copy(iconOverride = ov) else a
    }
    val expandedDeleted = expandDeletedCategoryKeys(withOverridesCats, edits.deletedCategoryKeys)
    val removedCats = withOverridesCats.filter { it.key in expandedDeleted }.distinctBy { it.key }
    val removedAccs = withOverridesAccs.filter { it.name in edits.deletedAccountNames }.distinctBy { it.name }
    val remainingCats = withOverridesCats.filterNot { it.key in expandedDeleted }
    val remainingAccs = withOverridesAccs.filterNot { it.name in edits.deletedAccountNames }

    val baseCatOverrides = base.categories.associate { it.key to it.iconOverride }
    val baseAccOverrides = base.accounts.associate { it.name to it.iconOverride }
    val catIconAdjusted = remainingCats.count { it.iconOverride != baseCatOverrides[it.key] }
    val accIconAdjusted = remainingAccs.count { it.iconOverride != baseAccOverrides[it.name] }

    return ReviewMergeResult(
        categories = remainingCats,
        accounts = remainingAccs,
        books = base.books,
        removedCategories = removedCats,
        removedAccounts = removedAccs,
        iconAdjustedCount = catIconAdjusted + accIconAdjusted,
    )
}

data class BatchIconMatchPlan(
    val overrides: Map<String, String>,
    val matchedCount: Int,
    val skippedCustomCount: Int,
    val unmatchedCount: Int,
)

fun planCategoryIconOverrides(
    items: List<CategoryItem>,
    categoryEntries: List<IconIndexEntry>,
    availableImageFiles: Set<String>? = null,
): BatchIconMatchPlan {
    val overrides = LinkedHashMap<String, String>()
    var skipped = 0
    var unmatched = 0
    for (item in items) {
        if (!item.iconOverride.isNullOrBlank()) {
            skipped++
            continue
        }
        val file = IconLibraryMatcher.categoryIcon(item, categoryEntries)
        val encoded = file
            ?.takeIf { availableImageFiles == null || it in availableImageFiles }
            ?.let { encodeAssetOverride(it) }
        if (encoded != null) overrides[item.key] = encoded else unmatched++
    }
    return BatchIconMatchPlan(overrides, overrides.size, skipped, unmatched)
}

fun planAccountIconOverrides(
    items: List<AccountItem>,
    accountEntries: List<IconIndexEntry>,
    bankEntries: List<IconIndexEntry>,
    availableImageFiles: Set<String>? = null,
): BatchIconMatchPlan {
    val overrides = LinkedHashMap<String, String>()
    var skipped = 0
    var unmatched = 0
    for (item in items) {
        if (!item.iconOverride.isNullOrBlank()) {
            skipped++
            continue
        }
        val file = IconLibraryMatcher.accountIcon(item, accountEntries, bankEntries)
        val encoded = file
            ?.takeIf { availableImageFiles == null || it in availableImageFiles }
            ?.let { encodeAssetOverride(it) }
        if (encoded != null) overrides[item.name] = encoded else unmatched++
    }
    return BatchIconMatchPlan(overrides, overrides.size, skipped, unmatched)
}

fun ruleReferencesCategory(rule: RuleItem, cat: CategoryItem): Boolean {
    if (rule.type != cat.type) return false
    val parent = cat.parentName
    return if (parent.isNullOrBlank()) {
        rule.categoryName == cat.name
    } else {
        rule.categoryName == parent && rule.subCategoryName == cat.name
    }
}

fun rulesReferencingCategories(
    rules: List<RuleItem>,
    removedCategories: List<CategoryItem>,
): List<RuleItem> {
    if (removedCategories.isEmpty() || rules.isEmpty()) return emptyList()
    return rules.filter { rule -> removedCategories.any { ruleReferencesCategory(rule, it) } }
}

fun rulesReferencingAccounts(
    rules: List<RuleItem>,
    removedAccountNames: Set<String>,
): List<RuleItem> {
    if (removedAccountNames.isEmpty() || rules.isEmpty()) return emptyList()
    return rules.filter { it.accountName.isNotBlank() && it.accountName in removedAccountNames }
}

enum class LocalLibraryTab { EXPENSE, INCOME, ACCOUNT }

enum class ClearLibraryScope { CURRENT_SEGMENT, ALL_CATEGORIES_AND_ACCOUNTS }

data class LibraryClearPlan(
    val remainingCategories: List<CategoryItem>,
    val remainingAccounts: List<AccountItem>,
    val remainingBooks: List<BookItem>,
    val remainingRules: List<RuleItem>,
    val removedCategories: List<CategoryItem>,
    val removedAccounts: List<AccountItem>,
    val removedBooks: List<BookItem>,
    val relatedRuleIds: Set<String>,
    val removedRuleIds: Set<String>,
) {
    val removedCategoryRootCount: Int get() = removedCategories.count { it.parentName.isNullOrBlank() }
    val removedCategorySubCount: Int get() = removedCategories.count { !it.parentName.isNullOrBlank() }
}

fun relatedRuleIdsForRemoval(
    rules: List<RuleItem>,
    removedCategories: List<CategoryItem>,
    removedAccounts: List<AccountItem>,
): Set<String> {
    val ruleIds = LinkedHashSet<String>()
    rulesReferencingCategories(rules, removedCategories).forEach { ruleIds.add(it.id) }
    val accNames = removedAccounts.map { it.name }.toSet()
    rulesReferencingAccounts(rules, accNames).forEach { ruleIds.add(it.id) }
    return ruleIds
}

fun planLibraryClear(
    tab: LocalLibraryTab,
    scope: ClearLibraryScope,
    clearBooks: Boolean = false,
    deleteRelatedRules: Boolean = false,
    categories: List<CategoryItem>,
    accounts: List<AccountItem>,
    books: List<BookItem>,
    rules: List<RuleItem>,
): LibraryClearPlan {
    val removedCats: List<CategoryItem>
    val removedAccs: List<AccountItem>
    val removedBooks: List<BookItem>
    when (scope) {
        ClearLibraryScope.CURRENT_SEGMENT -> {
            removedCats = when (tab) {
                LocalLibraryTab.EXPENSE -> categories.filter { it.type == BillType.EXPENSE }
                LocalLibraryTab.INCOME -> categories.filter { it.type == BillType.INCOME }
                LocalLibraryTab.ACCOUNT -> emptyList()
            }
            removedAccs = if (tab == LocalLibraryTab.ACCOUNT) accounts else emptyList()
            removedBooks = emptyList()
        }
        ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS -> {
            removedCats = categories
            removedAccs = accounts
            removedBooks = if (clearBooks) books else emptyList()
        }
    }
    val removedCatKeys = removedCats.map { it.key }.toSet()
    val removedAccNames = removedAccs.map { it.name }.toSet()
    val remainingCats = categories.filterNot { it.key in removedCatKeys }
    val remainingAccs = accounts.filterNot { it.name in removedAccNames }
    val remainingBooks = books.filter { b -> removedBooks.none { it.name == b.name } }

    val relatedRuleIds = relatedRuleIdsForRemoval(rules, removedCats, removedAccs)
    val removedRuleIds = if (deleteRelatedRules) relatedRuleIds else emptySet()
    val remainingRules = if (removedRuleIds.isEmpty()) rules else rules.filterNot { it.id in removedRuleIds }

    return LibraryClearPlan(
        remainingCategories = remainingCats,
        remainingAccounts = remainingAccs,
        remainingBooks = remainingBooks,
        remainingRules = remainingRules,
        removedCategories = removedCats,
        removedAccounts = removedAccs,
        removedBooks = removedBooks,
        relatedRuleIds = relatedRuleIds,
        removedRuleIds = removedRuleIds,
    )
}

fun shouldSeedStarterCategories(raw: String?): Boolean = raw == null
