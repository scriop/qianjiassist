package com.qianjiassistant.app.core

class RuleCategoryLookup internal constructor(
    private val rootsByTypeAndName: Map<Pair<BillType, String>, CategoryItem>,
    private val subsByTypeParentAndName: Map<Triple<BillType, String, String>, CategoryItem>,
    private val fallbackSubsByTypeAndName: Map<Pair<BillType, String>, CategoryItem>,
) {
    fun findItem(rule: RuleItem): CategoryItem? {
        if (rule.categoryName.isBlank()) return null
        val root = rootsByTypeAndName[rule.type to rule.categoryName]
        if (rule.subCategoryName.isNotBlank()) {
            val sub = subsByTypeParentAndName[Triple(rule.type, rule.categoryName, rule.subCategoryName)]
                ?: if (root == null) fallbackSubsByTypeAndName[rule.type to rule.subCategoryName] else null
            if (sub != null) return sub
        }
        return root
    }

    fun isMissing(rule: RuleItem): Boolean {
        if (rule.categoryName.isBlank()) return false
        if (rootsByTypeAndName[rule.type to rule.categoryName] == null) return true
        if (rule.subCategoryName.isNotBlank()) {
            return subsByTypeParentAndName[Triple(rule.type, rule.categoryName, rule.subCategoryName)] == null
        }
        return false
    }
}

fun buildRuleCategoryLookup(categories: List<CategoryItem>): RuleCategoryLookup {
    val roots = LinkedHashMap<Pair<BillType, String>, CategoryItem>()
    val subs = LinkedHashMap<Triple<BillType, String, String>, CategoryItem>()
    val fallbackSubs = LinkedHashMap<Pair<BillType, String>, CategoryItem>()
    for (c in categories) {
        if (c.parentName.isNullOrBlank()) {
            roots.putIfAbsent(c.type to c.name, c)
        }
        if (c.parentName != null) {
            subs.putIfAbsent(Triple(c.type, c.parentName, c.name), c)
            fallbackSubs.putIfAbsent(c.type to c.name, c)
        }
    }
    return RuleCategoryLookup(roots, subs, fallbackSubs)
}
