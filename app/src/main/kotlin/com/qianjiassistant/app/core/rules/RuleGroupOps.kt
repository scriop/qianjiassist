package com.qianjiassistant.app.core.rules

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.PresetRules
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import java.util.Locale
import java.util.UUID

fun activeRulesOf(groups: List<RuleGroup>): List<RuleItem> =
    groups.filter { it.enabled }.flatMap { g -> g.rules.filter { it.enabled } }

fun allRulesFlatOf(groups: List<RuleGroup>): List<RuleItem> =
    groups.flatMap { it.rules }

fun renameGroupInList(
    groups: List<RuleGroup>,
    groupId: String,
    newName: String,
): Pair<List<RuleGroup>, String?> {
    val idx = groups.indexOfFirst { it.id == groupId }
    if (idx < 0) return groups to "该规则组已不存在"
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return groups to "规则组名称不能为空"
    if (trimmed.length > 40) return groups to "规则组名称不能超过 40 个字"
    if (groups.any { it.id != groupId && it.name.trim() == trimmed }) {
        return groups to "已存在同名规则组「$trimmed」，请换一个名称"
    }
    val next = groups.toMutableList().also { it[idx] = it[idx].copy(name = trimmed) }.toList()
    return next to null
}

fun clearGroupRulesInList(
    groups: List<RuleGroup>,
    groupId: String,
): Pair<List<RuleGroup>, Boolean> {
    val idx = groups.indexOfFirst { it.id == groupId }
    if (idx < 0) return groups to false
    val next = groups.toMutableList().also { it[idx] = it[idx].copy(rules = emptyList()) }.toList()
    return next to true
}

fun groupSummary(group: RuleGroup): String {
    val total = group.rules.size
    if (total == 0) return "0 条规则 · 暂无规则"
    if (!group.enabled) return "$total 条规则 · 已整组停用"
    val enabledCount = group.rules.count { it.enabled }
    val catCounts = LinkedHashMap<String, Int>()
    for (r in group.rules) {
        if (r.categoryName.isBlank()) continue
        val label = if (r.subCategoryName.isNotBlank()) "${r.categoryName} / ${r.subCategoryName}" else r.categoryName
        catCounts[label] = (catCounts[label] ?: 0) + 1
    }
    val topLabels = catCounts.entries.sortedByDescending { it.value }.take(2).map { it.key }
    val catPart = when {
        topLabels.isEmpty() -> ""
        catCounts.size > 2 -> topLabels.joinToString("、") + " 等"
        else -> topLabels.joinToString("、")
    }
    val base = if (enabledCount == total) "$total 条规则" else "$total 条规则 · 生效 $enabledCount 条"
    return if (catPart.isEmpty()) base else "$base · $catPart"
}

enum class RuleImportStrategy { MERGE_APPEND, REPLACE_SAME_NAME }

data class RuleImportResult(
    val addedGroupCount: Int,
    val updatedGroupCount: Int,
    val totalRuleCount: Int,
) {
    val toastMessage: String
        get() = "已导入 ${addedGroupCount + updatedGroupCount} 个规则组（新增 $addedGroupCount、更新 $updatedGroupCount）"
}

private fun parsedToRuleItem(p: ParsedRuleItem, id: String, tags: String = ""): RuleItem = RuleItem(
    id = id,
    keyword = p.keyword.trim(),
    type = p.type,
    categoryName = p.categoryName,
    subCategoryName = p.subCategoryName,
    accountName = "",
    bookName = "",
    tags = tags,
    enabled = p.enabled,
)

fun mergeImportedGroups(
    existing: List<RuleGroup>,
    incoming: List<ParsedRuleGroup>,
    strategy: RuleImportStrategy,
    idFactory: () -> String = { UUID.randomUUID().toString() },
): Pair<List<RuleGroup>, RuleImportResult> {
    val current = existing.toMutableList()
    var added = 0
    var updated = 0

    for (pg in incoming) {
        val targetName = pg.name.trim()
        val idx = current.indexOfFirst { it.name.trim() == targetName }
        if (idx < 0) {
            current.add(
                RuleGroup(
                    id = idFactory(),
                    name = targetName,
                    enabled = pg.enabled,
                    rules = pg.rules.map { parsedToRuleItem(it, idFactory()) },
                ),
            )
            added++
            continue
        }
        updated++
        val old = current[idx]
        when (strategy) {
            RuleImportStrategy.MERGE_APPEND -> {
                val rules = old.rules.toMutableList()
                for (p in pg.rules) {
                    val k = p.keyword.trim().lowercase(Locale.ROOT)
                    val rIdx = rules.indexOfFirst { it.type == p.type && it.keyword.trim().lowercase(Locale.ROOT) == k }
                    if (rIdx >= 0) {
                        val prev = rules[rIdx]
                        rules[rIdx] = prev.copy(
                            keyword = p.keyword.trim(),
                            type = p.type,
                            categoryName = p.categoryName,
                            subCategoryName = p.subCategoryName,
                            accountName = "",
                            bookName = "",
                            enabled = p.enabled,
                        )
                    } else {
                        rules.add(parsedToRuleItem(p, idFactory()))
                    }
                }
                current[idx] = old.copy(
                    enabled = if (pg.groupEnabledExplicit) pg.enabled else old.enabled,
                    rules = rules,
                )
            }
            RuleImportStrategy.REPLACE_SAME_NAME -> {
                current[idx] = old.copy(
                    enabled = if (pg.groupEnabledExplicit) pg.enabled else true,
                    rules = pg.rules.map { parsedToRuleItem(it, idFactory()) },
                )
            }
        }
    }

    return current.toList() to RuleImportResult(added, updated, current.sumOf { it.rules.size })
}

fun upsertRuleInGroupList(
    groups: List<RuleGroup>,
    groupId: String,
    rule: RuleItem,
): Pair<List<RuleGroup>, Boolean> {
    val idx = groups.indexOfFirst { it.id == groupId }
    if (idx < 0) return groups to false
    val keyword = rule.keyword.trim()
    if (keyword.isEmpty()) return groups to false
    val k = keyword.lowercase(Locale.ROOT)
    val g = groups[idx]
    val clean = rule.copy(keyword = keyword, accountName = "", bookName = "")
    val sameIdx = g.rules.indexOfFirst { it.type == clean.type && it.keyword.trim().lowercase(Locale.ROOT) == k }
    val idIdx = g.rules.indexOfFirst { it.id == clean.id }
    if (sameIdx >= 0 && idIdx >= 0 && sameIdx != idIdx) return groups to false
    if (idIdx < 0 && sameIdx >= 0) return groups to false

    val nextRules = g.rules.toMutableList()
    if (idIdx >= 0) nextRules[idIdx] = clean else nextRules.add(clean)
    val nextGroups = groups.toMutableList().also { it[idx] = g.copy(rules = nextRules) }
    return nextGroups.toList() to true
}

enum class SaveRuleStatus { ADDED, UPDATED_EXISTING }

data class SaveRuleResult(
    val status: SaveRuleStatus,
    val groupName: String,
    val keyword: String,
    val groupId: String,
)

data class SaveRuleWriteOutcome(
    val groups: List<RuleGroup>,
    val result: SaveRuleResult,
)

fun saveRuleIntoGroupList(
    groups: List<RuleGroup>,
    existingGroupId: String?,
    newGroupName: String,
    rule: RuleItem,
    idFactory: () -> String = { UUID.randomUUID().toString() },
): SaveRuleWriteOutcome? {
    val keyword = rule.keyword.trim()
    if (keyword.isEmpty()) return null
    val next = groups.toMutableList()
    val targetIdx: Int
    if (existingGroupId != null) {
        targetIdx = next.indexOfFirst { it.id == existingGroupId }
        if (targetIdx < 0) return null
    } else {
        val gn = newGroupName.trim()
        if (gn.isEmpty() || next.any { it.name.trim() == gn }) return null
        next.add(RuleGroup(id = idFactory(), name = gn, enabled = true, rules = emptyList()))
        targetIdx = next.lastIndex
    }

    val g = next[targetIdx]
    val k = keyword.lowercase(Locale.ROOT)
    val existingRuleIdx = g.rules.indexOfFirst { it.type == rule.type && it.keyword.trim().lowercase(Locale.ROOT) == k }
    val nextRules = g.rules.toMutableList()
    val outcomeStatus: SaveRuleStatus
    if (existingRuleIdx >= 0) {
        val prev = nextRules[existingRuleIdx]
        nextRules[existingRuleIdx] = prev.copy(
            categoryName = rule.categoryName,
            subCategoryName = rule.subCategoryName,
            enabled = true,
        )
        outcomeStatus = SaveRuleStatus.UPDATED_EXISTING
    } else {
        nextRules.add(
            RuleItem(
                id = idFactory(),
                keyword = keyword,
                type = rule.type,
                categoryName = rule.categoryName,
                subCategoryName = rule.subCategoryName,
                accountName = "",
                bookName = "",
                tags = "",
                enabled = true,
            ),
        )
        outcomeStatus = SaveRuleStatus.ADDED
    }
    next[targetIdx] = g.copy(rules = nextRules)
    return SaveRuleWriteOutcome(
        groups = next.toList(),
        result = SaveRuleResult(outcomeStatus, g.name, keyword, g.id),
    )
}

fun buildPresetRuleGroupsTemplate(categories: List<CategoryItem>): List<RuleGroup> {
    val preset = PresetRules.build(categories, emptyList()).toAdd
    val grouped = LinkedHashMap<Pair<BillType, String>, MutableList<RuleItem>>()
    for (r in preset) {
        if (r.categoryName.isBlank()) continue
        grouped.getOrPut(r.type to r.categoryName) { mutableListOf() }.add(r)
    }
    return grouped.map { (key, list) ->
        val seenKw = HashSet<String>()
        val items = list.mapNotNull { r ->
            val k = r.keyword.trim().lowercase(Locale.ROOT)
            if (k.isEmpty() || !seenKw.add(k)) null
            else RuleItem(id = UUID.randomUUID().toString(), keyword = r.keyword.trim(), type = key.first, categoryName = key.second, subCategoryName = r.subCategoryName, enabled = true)
        }
        RuleGroup(id = UUID.randomUUID().toString(), name = "预置-${key.first.label}-${key.second}".take(40), enabled = true, rules = items)
    }.filter { it.rules.isNotEmpty() }
}

fun parseRecordCategoryPath(categoryPath: String?): Pair<String, String> {
    if (categoryPath.isNullOrBlank()) return "" to ""
    val parts = categoryPath.split("/::/", limit = 2)
    return (parts.getOrNull(0)?.trim().orEmpty()) to (parts.getOrNull(1)?.trim().orEmpty())
}

fun matchRuleCandidates(rules: List<RuleItem>, merchant: String, type: BillType): List<RuleItem> {
    val haystack = "$merchant ".lowercase(Locale.ROOT)
    return rules.withIndex()
        .filter { (_, r) -> r.type == type && r.keyword.trim().isNotEmpty() && haystack.contains(r.keyword.trim().lowercase(Locale.ROOT)) }
        .sortedWith(compareByDescending<IndexedValue<RuleItem>> { it.value.keyword.trim().length }.thenBy { it.index })
        .map { it.value }
}
