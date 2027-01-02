package com.qianjiassistant.app.core.rules

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

const val RULE_JSON_SCHEMA_VERSION = 1
const val MAX_RULE_GROUPS_IMPORT = 200
const val MAX_RULES_TOTAL_IMPORT = 10_000
const val MAX_GROUP_NAME_LENGTH = 40
const val MAX_KEYWORD_LENGTH = 50

data class ParsedRuleItem(
    val keyword: String,
    val type: BillType,
    val categoryName: String,
    val subCategoryName: String,
    val enabled: Boolean,
)

data class ParsedRuleGroup(
    val name: String,
    val enabled: Boolean,
    val groupEnabledExplicit: Boolean,
    val rules: List<ParsedRuleItem>,
)

data class RuleJsonIssue(
    val path: String,
    val message: String,
)

data class RuleJsonValidation(
    val groups: List<ParsedRuleGroup>,
    val errors: List<RuleJsonIssue>,
    val warnings: List<RuleJsonIssue>,
    val isPackage: Boolean = false,
) {
    val isValid: Boolean get() = errors.isEmpty() && groups.isNotEmpty()
}

fun exceedsRuleTotalLimit(totalRules: Int): Boolean = totalRules > MAX_RULES_TOTAL_IMPORT

fun extractSingleGroupNameForEditor(rawJson: String): String? {
    val t = rawJson.trim()
    if (!t.startsWith("{")) return null
    return try {
        val obj = JSONObject(t)
        if (obj.has("groups")) null
        else obj.optString("name").trim().takeIf { it.isNotEmpty() }
    } catch (_: Exception) { null }
}

private fun joinPath(base: String, field: String): String = if (base.isEmpty()) field else "$base.$field"

fun parseAndValidateRuleJson(
    raw: String,
    categories: List<CategoryItem>,
    existingGroups: List<RuleGroup> = emptyList(),
): RuleJsonValidation {
    val trimmed = raw.trim()
    val errors = ArrayList<RuleJsonIssue>()
    val warnings = ArrayList<RuleJsonIssue>()
    if (trimmed.isEmpty()) {
        return RuleJsonValidation(emptyList(), listOf(RuleJsonIssue("root", "JSON 内容为空")), emptyList())
    }
    val root: JSONObject = try {
        JSONObject(trimmed)
    } catch (e: JSONException) {
        val reason = (e.message ?: "格式无效").lineSequence().firstOrNull().orEmpty().take(120)
        return RuleJsonValidation(
            emptyList(),
            listOf(RuleJsonIssue("root", "JSON 格式错误或根不是对象：$reason")),
            emptyList(),
        )
    }

    val isPackage = root.has("groups")
    if (!isPackage && !root.has("rules")) {
        return RuleJsonValidation(
            emptyList(),
            listOf(RuleJsonIssue("root", "根对象需包含 groups（整包）或 rules（单组）")),
            emptyList(),
        )
    }

    if (root.has("schemaVersion")) {
        val sv = root.opt("schemaVersion")
        if (sv !is Number || sv.toInt() != 1 || sv.toDouble() != 1.0) {
            errors.add(RuleJsonIssue("schemaVersion", "schemaVersion 必须为数字 1"))
        }
    }

    val groupJsonObjects = ArrayList<Pair<String, JSONObject?>>()
    if (isPackage) {
        val arr = root.optJSONArray("groups")
        if (arr == null) {
            return RuleJsonValidation(emptyList(), errors + RuleJsonIssue("groups", "groups 必须是数组"), warnings, true)
        }
        if (arr.length() == 0) {
            return RuleJsonValidation(emptyList(), errors + RuleJsonIssue("groups", "groups 至少包含一个规则组"), warnings, true)
        }
        if (arr.length() > MAX_RULE_GROUPS_IMPORT) {
            return RuleJsonValidation(
                emptyList(),
                errors + RuleJsonIssue("groups", "规则组数量 ${arr.length()} 超过上限 $MAX_RULE_GROUPS_IMPORT，请分批导入"),
                warnings,
                true,
            )
        }
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            groupJsonObjects.add("groups[$i]" to (item as? JSONObject))
        }
    } else {
        groupJsonObjects.add("" to root)
    }

    val parsedGroups = ArrayList<ParsedRuleGroup>()
    var totalRuleCount = 0
    var limitExceeded = false
    var sawUnsupportedFields = false

    for ((base, gObjNullable) in groupJsonObjects) {
        if (gObjNullable == null) {
            errors.add(RuleJsonIssue(base.ifEmpty { "root" }, "规则组必须是 JSON 对象"))
            continue
        }
        val gObj = gObjNullable
        val groupPath = base.ifEmpty { "group" }
        val nameRaw = gObj.opt("name")
        var validGroupName: String? = null
        if (nameRaw !is String) {
            errors.add(RuleJsonIssue(joinPath(base, "name"), "组名 name 必填且为字符串"))
        } else {
            val name = nameRaw.trim()
            when {
                name.isEmpty() -> errors.add(RuleJsonIssue(joinPath(base, "name"), "组名 name 不能为空"))
                name.length > MAX_GROUP_NAME_LENGTH -> errors.add(RuleJsonIssue(joinPath(base, "name"), "组名「${name.take(20)}」超过 $MAX_GROUP_NAME_LENGTH 字上限"))
                else -> validGroupName = name
            }
        }
        val enabledExplicit = gObj.has("enabled")
        val groupEnabled = gObj.optBoolean("enabled", true)
        val rulesArr = gObj.optJSONArray("rules")
        if (rulesArr == null) {
            errors.add(RuleJsonIssue(joinPath(base, "rules"), "规则组必须包含 rules 数组"))
            continue
        }
        if (rulesArr.length() == 0) {
            warnings.add(RuleJsonIssue(joinPath(base, "rules"), "该组「${validGroupName ?: groupPath}」暂无规则（空组可正常导入/导出）"))
        }

        val groupItems = ArrayList<ParsedRuleItem>()
        val seenInGroup = HashMap<Pair<BillType, String>, Int>()

        for (j in 0 until rulesArr.length()) {
            if (exceedsRuleTotalLimit(totalRuleCount + 1)) {
                errors.add(RuleJsonIssue(joinPath(base, "rules"), "规则总条数超过 $MAX_RULES_TOTAL_IMPORT 上限，请分批导入"))
                limitExceeded = true
                break
            }
            totalRuleCount++
            val rBase = joinPath(base, "rules[$j]")
            val rObj = rulesArr.opt(j) as? JSONObject
            if (rObj == null) {
                errors.add(RuleJsonIssue(rBase, "规则项必须是 JSON 对象"))
                continue
            }
            val unsupportedKeys = listOf("account", "book", "accountName", "bookName", "tags", "matches", "regex").filter { rObj.has(it) }
            if (unsupportedKeys.isNotEmpty()) sawUnsupportedFields = true

            val kRaw = rObj.opt("keyword")
            var keyword: String? = null
            if (kRaw !is String) {
                errors.add(RuleJsonIssue("$rBase.keyword", "keyword 必填且为字符串"))
            } else {
                val k = kRaw.trim()
                when {
                    k.isEmpty() -> errors.add(RuleJsonIssue("$rBase.keyword", "keyword 不能为空"))
                    k.length > MAX_KEYWORD_LENGTH -> errors.add(RuleJsonIssue("$rBase.keyword", "keyword 长度不能超过 $MAX_KEYWORD_LENGTH 字"))
                    else -> keyword = k
                }
            }

            val tRaw = rObj.opt("type")
            val billType: BillType? = when {
                tRaw is String -> when (tRaw.trim().lowercase(Locale.ROOT)) {
                    "expense" -> BillType.fromCode(0)
                    "income" -> BillType.fromCode(1)
                    "0" -> BillType.fromCode(0)
                    "1" -> BillType.fromCode(1)
                    else -> null
                }
                tRaw is Number && (tRaw.toInt() == 0 || tRaw.toInt() == 1) && tRaw.toDouble() % 1.0 == 0.0 ->
                    if (tRaw.toInt() == 0) BillType.fromCode(0) else BillType.fromCode(1)
                else -> null
            }
            if (billType == null) {
                errors.add(RuleJsonIssue("$rBase.type", "type 必须为 expense / income（或数字 0 / 1）"))
            }

            val cRaw = rObj.opt("category")
            var category: String? = null
            if (cRaw !is String || cRaw.trim().isEmpty()) {
                errors.add(RuleJsonIssue("$rBase.category", "category（一级分类）必填且为非空字符串"))
            } else {
                category = cRaw.trim()
            }
            val subCategory = (rObj.opt("subCategory") as? String)?.trim().orEmpty()
            val ruleEnabled = rObj.optBoolean("enabled", true)

            if (billType != null && keyword != null) {
                val key = billType to keyword.lowercase(Locale.ROOT)
                val firstIdx = seenInGroup[key]
                if (firstIdx != null) {
                    errors.add(RuleJsonIssue("$rBase.keyword", "关键词「$keyword」与组内第 ${firstIdx + 1} 条重复（忽略大小写与首尾空格）"))
                } else {
                    seenInGroup[key] = j
                }
            }

            if (billType != null && category != null) {
                val rootsWithName = categories.filter { it.parentName.isNullOrBlank() && it.name == category }
                val rootFoundLocal = rootsWithName.any { it.type == billType }
                if (rootsWithName.isNotEmpty() && !rootFoundLocal) {
                    val typeLabel = if (billType == BillType.INCOME) "收入" else "支出"
                    errors.add(RuleJsonIssue("$rBase.category", "分类「$category」不属于$typeLabel 类型"))
                } else if (!rootFoundLocal) {
                    if (subCategory.isBlank()) {
                        warnings.add(RuleJsonIssue("$rBase.category", "一级分类「$category」未在本地分类库找到，钱迹内需存在同名分类"))
                    }
                }
                if (subCategory.isNotBlank()) {
                    val subFound = categories.any { it.type == billType && it.parentName == category && it.name == subCategory }
                    if (!subFound) {
                        warnings.add(RuleJsonIssue("$rBase.subCategory", "分类「$category / $subCategory」未在本地分类库匹配，钱迹内需存在同名分类"))
                    }
                }
            }

            if (keyword != null && billType != null && category != null) {
                groupItems.add(ParsedRuleItem(keyword, billType, category, subCategory, ruleEnabled))
            }
        }
        if (limitExceeded) break

        if (validGroupName != null) {
            parsedGroups.add(ParsedRuleGroup(validGroupName, groupEnabled, enabledExplicit, groupItems))
        }
    }

    if (sawUnsupportedFields) {
        warnings.add(RuleJsonIssue("rules", "JSON 中包含账户/账本/标签或选择器等不支持的字段，将被忽略（规则只按关键词匹配分类）"))
    }

    val importedGroupNames = parsedGroups.map { it.name.trim() }.toSet()
    val externalCounts = HashMap<Pair<BillType, String>, Int>()
    val keyCountMap = HashMap<Pair<BillType, String>, Int>()
    for (g in parsedGroups) {
        for (r in g.rules) {
            val k = r.type to r.keyword.trim().lowercase(Locale.ROOT)
            keyCountMap[k] = (keyCountMap[k] ?: 0) + 1
        }
    }
    for (g in existingGroups) {
        if (g.name.trim() in importedGroupNames) continue
        for (r in g.rules) {
            val k = r.type to r.keyword.trim().lowercase(Locale.ROOT)
            externalCounts[k] = (externalCounts[k] ?: 0) + 1
        }
    }
    val allDupKeys = LinkedHashMap<Pair<BillType, String>, String>()
    for ((k, cnt) in keyCountMap) {
        if (cnt > 1 || (cnt >= 1 && (externalCounts[k] ?: 0) > 0)) {
            for (g in parsedGroups) {
                for (r in g.rules) {
                    if (r.type == k.first && r.keyword.lowercase(Locale.ROOT) == k.second && k !in allDupKeys) {
                        allDupKeys[k] = r.keyword
                    }
                }
            }
        }
    }
    if (allDupKeys.isNotEmpty()) {
        val samples = allDupKeys.values.take(3).joinToString("") { "「$it」" }
        val tail = if (allDupKeys.size > 3) "等 ${allDupKeys.size} 处" else "等"
        warnings.add(RuleJsonIssue("groups", "$samples$tail 关键词与其它规则组重复，长度相同时按列表顺序优先匹配"))
    }
    return RuleJsonValidation(parsedGroups, errors, warnings, isPackage)
}

private fun writeRuleItemPretty(sb: StringBuilder, indent: String, keyword: String, type: BillType, category: String, subCategory: String, enabled: Boolean) {
    val typeText = if (type == BillType.INCOME) "income" else "expense"
    sb.append(indent).append("{\n")
    sb.append(indent).append("  \"keyword\": ").append(JSONObject.quote(keyword)).append(",\n")
    sb.append(indent).append("  \"type\": ").append(JSONObject.quote(typeText)).append(",\n")
    sb.append(indent).append("  \"category\": ").append(JSONObject.quote(category)).append(",\n")
    if (subCategory.isNotBlank()) {
        sb.append(indent).append("  \"subCategory\": ").append(JSONObject.quote(subCategory)).append(",\n")
    }
    sb.append(indent).append("  \"enabled\": ").append(enabled).append('\n')
    sb.append(indent).append("}")
}

private fun writeGroupBodyFields(sb: StringBuilder, baseIndent: String, name: String, enabled: Boolean, items: List<Triple<RuleItem, String, String>>) {
    sb.append(baseIndent).append("  \"name\": ").append(JSONObject.quote(name)).append(",\n")
    sb.append(baseIndent).append("  \"enabled\": ").append(enabled).append(",\n")
    if (items.isEmpty()) {
        sb.append(baseIndent).append("  \"rules\": []\n")
    } else {
        sb.append(baseIndent).append("  \"rules\": [\n")
        items.forEachIndexed { idx, triple ->
            writeRuleItemPretty(sb, "$baseIndent    ", triple.first.keyword, triple.first.type, triple.second, triple.third, triple.first.enabled)
            sb.append(if (idx < items.lastIndex) ",\n" else "\n")
        }
        sb.append(baseIndent).append("  ]\n")
    }
}

fun formatSingleGroupJson(group: RuleGroup): String {
    val sb = StringBuilder()
    sb.append("{\n  \"schemaVersion\": 1,\n")
    val items = group.rules.map { Triple(it, it.categoryName, it.subCategoryName) }
    writeGroupBodyFields(sb, "", group.name.trim(), group.enabled, items)
    sb.append("}")
    return sb.toString()
}

fun formatPackageJson(groups: List<RuleGroup>): String {
    val sb = StringBuilder()
    sb.append("{\n  \"schemaVersion\": 1,\n")
    if (groups.isEmpty()) {
        sb.append("  \"groups\": []\n}")
        return sb.toString()
    }
    sb.append("  \"groups\": [\n")
    groups.forEachIndexed { idx, g ->
        sb.append("    {\n")
        val items = g.rules.map { Triple(it, it.categoryName, it.subCategoryName) }
        writeGroupBodyFields(sb, "    ", g.name.trim(), g.enabled, items)
        sb.append("    }").append(if (idx < groups.lastIndex) ",\n" else "\n")
    }
    sb.append("  ]\n}")
    return sb.toString()
}

fun formatParsedGroups(groups: List<ParsedRuleGroup>, single: Boolean): String {
    val asGroups = groups.map { g ->
        RuleGroup(
            id = "",
            name = g.name,
            enabled = g.enabled,
            rules = g.rules.mapIndexed { i, r ->
                RuleItem(
                    id = "",
                    keyword = r.keyword,
                    type = r.type,
                    categoryName = r.categoryName,
                    subCategoryName = r.subCategoryName,
                    enabled = r.enabled,
                )
            },
        )
    }
    return if (single && asGroups.size == 1) formatSingleGroupJson(asGroups.first()) else formatPackageJson(asGroups)
}

internal fun isRuleEditorDirty(current: String, baseline: String, exitApproved: Boolean): Boolean =
    !exitApproved && current.trim() != baseline.trim()
