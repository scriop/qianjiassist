package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.RuleTypeFilter
import com.qianjiassistant.app.core.buildRuleFromEditor
import com.qianjiassistant.app.core.filterRules
import com.qianjiassistant.app.core.resolveRuleCategoryForType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEditorLogicTest {
    private val rules = listOf(
        RuleItem(id = "1", keyword = "滴滴出行", type = BillType.EXPENSE, categoryName = "交通", subCategoryName = "打车", accountName = "招行信用卡", bookName = "日常账本"),
        RuleItem(id = "2", keyword = "星巴克", type = BillType.EXPENSE, categoryName = "餐饮", subCategoryName = "咖啡", accountName = "", bookName = "日常账本"),
        RuleItem(id = "3", keyword = "工资", type = BillType.INCOME, categoryName = "工资", subCategoryName = "", accountName = "招行储蓄卡", bookName = "工资账本"),
    )

    @Test
    fun filterAllExpenseIncomeAndSearchCombination() {
        assertEquals(3, filterRules(rules, "", RuleTypeFilter.ALL).size)
        assertEquals(2, filterRules(rules, "", RuleTypeFilter.EXPENSE).size)
        assertEquals(1, filterRules(rules, "", RuleTypeFilter.INCOME).size)
        assertEquals(listOf("3"), filterRules(rules, "工资", RuleTypeFilter.INCOME).map { it.id })
        assertEquals(0, filterRules(rules, "星巴克", RuleTypeFilter.INCOME).size)
    }

    @Test
    fun searchMatchesCategoryAccountBookAndCaseInsensitively() {
        val withAscii = rules + RuleItem(id = "4", keyword = "Luckin Coffee", type = BillType.EXPENSE)
        assertEquals(listOf("4"), filterRules(withAscii, "LUCKIN", RuleTypeFilter.ALL).map { it.id })
        assertEquals(listOf("4"), filterRules(withAscii, "luckin", RuleTypeFilter.EXPENSE).map { it.id })
        assertEquals(0, filterRules(withAscii, "LUCKIN", RuleTypeFilter.INCOME).size)
        assertEquals(listOf("1"), filterRules(rules, "打车", RuleTypeFilter.ALL).map { it.id })
        assertTrue("规则只管分类，搜索账户不再命中", filterRules(rules, "招行信用卡", RuleTypeFilter.ALL).isEmpty())
        assertTrue("规则只管分类，搜索账本不再命中", filterRules(rules, "工资账本", RuleTypeFilter.ALL).isEmpty())
        assertTrue("规则只管分类，搜索日常账本不再命中", filterRules(rules, "日常账本", RuleTypeFilter.ALL).isEmpty())
        assertTrue(filterRules(rules, "不存在的关键词", RuleTypeFilter.ALL).isEmpty())
        assertTrue(filterRules(emptyList(), "", RuleTypeFilter.ALL).isEmpty())
    }

    private val categories = listOf(
        CategoryItem(id = "c1", name = "餐饮", parentName = null, type = BillType.EXPENSE),
        CategoryItem(id = "c2", name = "三餐", parentName = "餐饮", type = BillType.EXPENSE),
        CategoryItem(id = "c3", name = "咖啡", parentName = "餐饮", type = BillType.EXPENSE),
        CategoryItem(id = "c4", name = "交通", parentName = null, type = BillType.EXPENSE),
        CategoryItem(id = "c5", name = "工资", parentName = null, type = BillType.INCOME),
        CategoryItem(id = "c6", name = "奖金", parentName = "工资", type = BillType.INCOME),
    )

    @Test
    fun categoryCleanupOnTypeOrRootChange() {
        assertEquals("餐饮" to "咖啡", resolveRuleCategoryForType("餐饮", "咖啡", BillType.EXPENSE, categories))
        assertEquals("餐饮" to "", resolveRuleCategoryForType("餐饮", "奖金", BillType.EXPENSE, categories))
        assertEquals("" to "", resolveRuleCategoryForType("餐饮", "咖啡", BillType.INCOME, categories))
        assertEquals("" to "", resolveRuleCategoryForType("", "咖啡", BillType.EXPENSE, categories))
        val saved = buildRuleFromEditor(null, "星巴克", BillType.EXPENSE, "", "咖啡", "", "", "")!!
        assertEquals("", saved.subCategoryName)
        assertNull(saved.categoryPath)
    }

    @Test
    fun editKeepsIdAndNewCreatesFreshId() {
        val initial = rules.first()
        val edited = buildRuleFromEditor(initial, "新关键词", BillType.EXPENSE, "餐饮", "三餐", "微信", "日常账本", "聚餐")!!
        assertEquals(initial.id, edited.id)
        val createdA = buildRuleFromEditor(null, "新规则A", BillType.INCOME, "工资", "奖金", "", "", "")!!
        val createdB = buildRuleFromEditor(null, "新规则B", BillType.INCOME, "工资", "", "", "", "")!!
        assertNotEquals(initial.id, createdA.id)
        assertNotEquals(createdA.id, createdB.id)
        assertNull(buildRuleFromEditor(null, "   ", BillType.EXPENSE, "", "", "", "", ""))
    }
}
