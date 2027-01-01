package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.buildRuleCategoryLookup
import com.qianjiassistant.app.core.findRuleCategoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleCategoryLookupTest {

    private fun refIsMissing(r: RuleItem, categories: List<CategoryItem>): Boolean {
        if (r.categoryName.isBlank()) return false
        val rootExists = categories.any { it.type == r.type && it.parentName.isNullOrBlank() && it.name == r.categoryName }
        if (!rootExists) return true
        if (r.subCategoryName.isNotBlank()) {
            return !categories.any { it.type == r.type && it.parentName == r.categoryName && it.name == r.subCategoryName }
        }
        return false
    }

    @Test
    fun lookupMatchesOriginalFindAndMissingAcrossEdgeCases() {
        val categories = listOf(
            CategoryItem("1", "餐饮", null, BillType.EXPENSE),
            CategoryItem("2", "饮料", "餐饮", BillType.EXPENSE),
            CategoryItem("3", "咖啡", "餐饮", BillType.EXPENSE),
            CategoryItem("4", "咖啡", "购物", BillType.EXPENSE),
            CategoryItem("5", "购物", null, BillType.EXPENSE),
            CategoryItem("6", "餐饮", null, BillType.INCOME),
            CategoryItem("7", "饮料", "餐饮", BillType.INCOME),
            CategoryItem("8", "咖啡", "其它一级", BillType.EXPENSE),
            CategoryItem("9", "孤儿二级", "不存在父级", BillType.EXPENSE),
            CategoryItem("10", "空父二级", "", BillType.EXPENSE),
            CategoryItem("11", "空白父", " ", BillType.EXPENSE),
        )
        val lookup = buildRuleCategoryLookup(categories)
        val catNames = listOf("", " ", "餐饮", "购物", "不存在的分类", "饮料")
        val subNames = listOf("", "咖啡", "饮料", "孤儿二级", "空父二级", "不存在二级")

        for (type in listOf(BillType.EXPENSE, BillType.INCOME)) {
            for (c in catNames) {
                for (s in subNames) {
                    val rule = RuleItem(id = "t", keyword = "k", type = type, categoryName = c, subCategoryName = s)
                    assertEquals("findItem mismatch for $type/$c/$s", findRuleCategoryItem(rule, categories), lookup.findItem(rule))
                    assertEquals("isMissing mismatch for $type/$c/$s", refIsMissing(rule, categories), lookup.isMissing(rule))
                }
            }
        }
    }

    @Test
    fun fallbackBranchReturnsSubOnlyWhenRootMissing() {
        val categories = listOf(
            CategoryItem("r1", "咖啡二级根", null, BillType.EXPENSE),
            CategoryItem("s1", "特调", "其它一级", BillType.EXPENSE),
        )
        val lookup = buildRuleCategoryLookup(categories)
        // root 不存在时原函数 fallback 找到其它父级下的同名二级
        val rMissingRoot = RuleItem(id = "a", keyword = "k", categoryName = "未知一级", subCategoryName = "特调")
        assertEquals("s1", lookup.findItem(rMissingRoot)?.id)
        assertEquals("s1", findRuleCategoryItem(rMissingRoot, categories)?.id)

        // root 存在但该一级下没有对应二级时，不 fallback 到其它父级，返回 root
        val rPresentRoot = RuleItem(id = "b", keyword = "k", categoryName = "咖啡二级根", subCategoryName = "特调")
        assertEquals("r1", lookup.findItem(rPresentRoot)?.id)
        assertEquals("r1", findRuleCategoryItem(rPresentRoot, categories)?.id)
    }

    @Test
    fun chunkKeysUniqueForLargeGroupAndCrossGroupMatches() {
        val rules = (0 until 1500).map { RuleItem(id = "rule_$it", keyword = "咖啡$it", categoryName = "餐饮") }
        val group = RuleGroup(id = "g1", name = "大组", rules = rules)
        val detailKeys = group.rules.chunked(24).map { chunk -> "chunk_${chunk.first().id}" }
        assertEquals(detailKeys.size, detailKeys.toSet().size)
        assertEquals(24, group.rules.chunked(24).first().size)

        val groups = listOf(group, group.copy(id = "g2", name = "第二组"))
        val matches = groups.flatMap { g -> g.rules.map { r -> g to r } }
        val matchKeys = matches.chunked(24).map { chunk -> "match_chunk_" + chunk.first().second.id }
        assertEquals(matchKeys.size, matchKeys.toSet().size)
        assertTrue(matchKeys.all { it.startsWith("match_chunk_") })
    }
}
