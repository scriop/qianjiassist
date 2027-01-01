package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.parseIconOverride
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object LibraryJson {
    fun categoriesToJson(list: List<CategoryItem>): String {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("parentName", c.parentName ?: JSONObject.NULL)
                put("type", c.type.code)
                put("iconKey", c.iconKey)
                put("sourceSummary", c.sourceSummary)
                put("iconFileName", c.iconFileName ?: JSONObject.NULL)
                put("iconOverride", c.iconOverride ?: JSONObject.NULL)
            })
        }
        return arr.toString()
    }

    fun categoriesFromJson(raw: String?): List<CategoryItem>? {
        if (raw == null) return null
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ov = if (o.isNull("iconOverride")) null else o.optString("iconOverride").ifBlank { null }
                CategoryItem(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name"),
                    parentName = if (o.isNull("parentName")) null else o.optString("parentName").ifBlank { null },
                    type = if (o.optInt("type", 0) == 1) BillType.INCOME else BillType.EXPENSE,
                    iconKey = o.optString("iconKey", "other"),
                    sourceSummary = o.optString("sourceSummary", "本地添加"),
                    iconFileName = if (o.isNull("iconFileName")) null else o.optString("iconFileName").ifBlank { null },
                    iconOverride = parseIconOverride(ov)?.let { ov },
                )
            }.filter { it.name.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun accountsToJson(list: List<AccountItem>): String {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().apply {
                put("name", a.name)
                put("typeLabel", a.typeLabel ?: JSONObject.NULL)
                put("iconKey", a.iconKey)
                put("sourceSummary", a.sourceSummary)
                put("iconFileName", a.iconFileName ?: JSONObject.NULL)
                put("iconOverride", a.iconOverride ?: JSONObject.NULL)
            })
        }
        return arr.toString()
    }

    fun accountsFromJson(raw: String?): List<AccountItem> {
        if (raw == null) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                val ov = if (o.isNull("iconOverride")) null else o.optString("iconOverride").ifBlank { null }
                if (name.isEmpty()) null else AccountItem(
                    name = name,
                    typeLabel = if (o.isNull("typeLabel")) null else o.optString("typeLabel").ifBlank { null },
                    iconKey = o.optString("iconKey", "wallet"),
                    sourceSummary = o.optString("sourceSummary", "本地添加"),
                    iconFileName = if (o.isNull("iconFileName")) null else o.optString("iconFileName").ifBlank { null },
                    iconOverride = parseIconOverride(ov)?.let { ov },
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun booksToJson(list: List<BookItem>): String {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("name", b.name)
                put("isDefault", b.isDefault)
                put("sourceSummary", b.sourceSummary)
            })
        }
        return arr.toString()
    }

    private fun ruleToJsonObject(r: RuleItem): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("keyword", r.keyword)
        put("type", r.type.code)
        put("categoryName", r.categoryName)
        put("subCategoryName", r.subCategoryName)
        put("accountName", r.accountName)
        put("bookName", r.bookName)
        put("tags", r.tags)
        put("enabled", r.enabled)
    }

    private fun ruleFromJsonObject(o: JSONObject): RuleItem? {
        val keyword = o.optString("keyword")
        if (keyword.isBlank()) return null
        return RuleItem(
            id = o.optString("id", UUID.randomUUID().toString()),
            keyword = keyword,
            type = BillType.fromCode(o.optInt("type", 0)),
            categoryName = o.optString("categoryName", ""),
            subCategoryName = o.optString("subCategoryName", ""),
            accountName = o.optString("accountName", ""),
            bookName = o.optString("bookName", ""),
            tags = o.optString("tags", ""),
            enabled = o.optBoolean("enabled", true),
        )
    }

    fun rulesToJson(list: List<RuleItem>): String {
        val arr = JSONArray()
        list.forEach { arr.put(ruleToJsonObject(it)) }
        return arr.toString()
    }

    fun rulesFromJson(raw: String?): List<RuleItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { ruleFromJsonObject(it) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun ruleGroupsToJson(groups: List<RuleGroup>): String {
        val arr = JSONArray()
        groups.forEach { g ->
            val rulesArr = JSONArray()
            g.rules.forEach { rulesArr.put(ruleToJsonObject(it)) }
            arr.put(JSONObject().apply {
                put("id", g.id)
                put("name", g.name)
                put("enabled", g.enabled)
                put("rules", rulesArr)
            })
        }
        return arr.toString()
    }

    fun ruleGroupsFromJson(raw: String?): List<RuleGroup>? {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                if (name.isEmpty()) return@mapNotNull null
                val rulesArr = o.optJSONArray("rules")
                val rules = ArrayList<RuleItem>()
                if (rulesArr != null) {
                    for (j in 0 until rulesArr.length()) {
                        rulesArr.optJSONObject(j)?.let { ro -> ruleFromJsonObject(ro)?.let { rules.add(it) } }
                    }
                }
                RuleGroup(
                    id = o.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() },
                    name = name,
                    enabled = o.optBoolean("enabled", true),
                    rules = rules,
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
