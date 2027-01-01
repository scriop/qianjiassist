package com.qianjiassistant.app.core

import java.util.UUID

enum class RuleTypeFilter { ALL, EXPENSE, INCOME }

fun filterRules(rules: List<RuleItem>, query: String, filter: RuleTypeFilter): List<RuleItem> {
    val q = query.trim().lowercase()
    return rules.filter { rule ->
        val typeOk = when (filter) {
            RuleTypeFilter.ALL -> true
            RuleTypeFilter.EXPENSE -> rule.type == BillType.EXPENSE
            RuleTypeFilter.INCOME -> rule.type == BillType.INCOME
        }
        if (!typeOk) return@filter false
        if (q.isEmpty()) return@filter true
        listOf(rule.keyword, rule.categoryName, rule.subCategoryName)
            .joinToString(" ")
            .lowercase()
            .contains(q)
    }
}

fun ruleRootCategories(categories: List<CategoryItem>, type: BillType): List<CategoryItem> =
    categories.filter { it.type == type && it.parentName.isNullOrBlank() }

fun resolveRuleCategoryForType(
    categoryName: String,
    subCategoryName: String,
    type: BillType,
    categories: List<CategoryItem>,
): Pair<String, String> {
    val roots = ruleRootCategories(categories, type).map { it.name }.toSet()
    if (categoryName.isBlank() || categoryName !in roots) return "" to ""
    val kids = categories.filter { it.type == type && it.parentName == categoryName }.map { it.name }.toSet()
    return categoryName to subCategoryName.takeIf { it in kids }.orEmpty()
}

fun buildRuleFromEditor(
    initial: RuleItem?,
    keyword: String,
    type: BillType,
    categoryName: String,
    subCategoryName: String,
    accountName: String,
    bookName: String,
    tags: String,
): RuleItem? {
    val k = keyword.trim()
    if (k.isEmpty()) return null
    val cleanCat = categoryName.trim()
    return RuleItem(
        id = initial?.id ?: UUID.randomUUID().toString(),
        keyword = k,
        type = type,
        categoryName = cleanCat,
        subCategoryName = if (cleanCat.isEmpty()) "" else subCategoryName.trim(),
        accountName = accountName.trim(),
        bookName = bookName.trim(),
        tags = tags.trim(),
    )
}

fun findRuleCategoryItem(rule: RuleItem, categories: List<CategoryItem>): CategoryItem? {
    if (rule.categoryName.isBlank()) return null
    val typed = categories.filter { it.type == rule.type }
    val root = typed.firstOrNull { it.parentName.isNullOrBlank() && it.name == rule.categoryName }
    if (rule.subCategoryName.isNotBlank()) {
        val sub = typed.firstOrNull {
            it.name == rule.subCategoryName &&
                (it.parentName == rule.categoryName || (root == null && it.parentName != null))
        }
        if (sub != null) return sub
    }
    return root
}
