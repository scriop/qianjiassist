package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.RuleMatcher
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.rules.ParsedRuleGroup
import com.qianjiassistant.app.core.rules.ParsedRuleItem
import com.qianjiassistant.app.core.rules.RuleImportStrategy
import com.qianjiassistant.app.core.rules.SaveRuleStatus
import com.qianjiassistant.app.core.rules.activeRulesOf
import com.qianjiassistant.app.core.rules.allRulesFlatOf
import com.qianjiassistant.app.core.rules.buildPresetRuleGroupsTemplate
import com.qianjiassistant.app.core.rules.exceedsRuleTotalLimit
import com.qianjiassistant.app.core.rules.formatPackageJson
import com.qianjiassistant.app.core.rules.formatSingleGroupJson
import com.qianjiassistant.app.core.rules.matchRuleCandidates
import com.qianjiassistant.app.core.rules.mergeImportedGroups
import com.qianjiassistant.app.core.rules.parseAndValidateRuleJson
import com.qianjiassistant.app.core.rules.parseRecordCategoryPath
import com.qianjiassistant.app.core.rules.saveRuleIntoGroupList
import com.qianjiassistant.app.data.LibraryJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RuleJsonLogicTest {
    private val categories = listOf(
        CategoryItem("1", "餐饮", null, BillType.EXPENSE),
        CategoryItem("2", "饮料", "餐饮", BillType.EXPENSE),
        CategoryItem("3", "交通", null, BillType.EXPENSE),
        CategoryItem("4", "工资", null, BillType.INCOME),
    )

    @Test
    fun parseDefaultsAndTypeVariants() {
        val json = """{"name":"咖啡","rules":[{"keyword":"瑞幸","type":"expense","category":"餐饮","subCategory":"饮料"},{"keyword":"工资","type":1,"category":"工资","enabled":false}]}"""
        val v = parseAndValidateRuleJson(json, categories)
        assertTrue(v.errors.toString(), v.isValid)
        val g = v.groups.single()
        assertTrue(g.enabled)
        assertFalse(g.groupEnabledExplicit)
        assertTrue(g.rules[0].enabled)
        assertEquals(BillType.EXPENSE, g.rules[0].type)
        assertEquals(BillType.INCOME, g.rules[1].type)
        assertFalse(g.rules[1].enabled)

        val numeric0 = parseAndValidateRuleJson("""{"name":"a","rules":[{"keyword":"x","type":0,"category":"餐饮"}]}""", categories)
        assertTrue(numeric0.isValid)
        assertEquals(BillType.EXPENSE, numeric0.groups.first().rules.first().type)

        val explicitOff = parseAndValidateRuleJson("""{"name":"a","enabled":false,"rules":[]}""", categories)
        assertTrue(explicitOff.isValid)
        assertTrue(explicitOff.groups.first().groupEnabledExplicit)
        assertFalse(explicitOff.groups.first().enabled)
        assertTrue(explicitOff.warnings.isNotEmpty())
    }

    @Test
    fun exportWhitelistOrderAndRoundTrip() {
        val group = RuleGroup("internal-uuid", "咖啡与茶饮", true, listOf(
            RuleItem("r1", "瑞幸咖啡", BillType.EXPENSE, "餐饮", "饮料", accountName = "招行", bookName = "日常", tags = "vip", enabled = false),
            RuleItem("r2", "工资进账", BillType.INCOME, "工资", "", enabled = true),
        ))
        val exported = formatSingleGroupJson(group)
        assertFalse(exported.contains("accountName") || exported.contains("bookName") || exported.contains("tags"))
        assertFalse(exported.contains("\"id\"") || exported.contains("\"account\"") || exported.contains("\"book\""))
        assertTrue(exported.contains("\"type\": \"expense\""))

        val lines = exported.lines().map { it.trim() }
        val order = listOf("\"schemaVersion\"", "\"name\"", "\"enabled\"", "\"rules\"").map { key -> lines.indexOfFirst { it.startsWith(key) } }
        assertEquals(order.sorted(), order)
        assertTrue(order.all { it >= 0 })

        val firstRuleIdx = lines.indexOfFirst { it.startsWith("\"keyword\"") }
        assertTrue(lines[firstRuleIdx + 1].startsWith("\"type\""))
        assertTrue(lines[firstRuleIdx + 2].startsWith("\"category\""))
        assertTrue(lines[firstRuleIdx + 3].startsWith("\"subCategory\""))
        assertTrue(lines[firstRuleIdx + 4].startsWith("\"enabled\""))

        val parsed = parseAndValidateRuleJson(exported, categories)
        assertTrue(parsed.errors.toString(), parsed.isValid)
        assertEquals(group.name, parsed.groups.first().name)
        assertEquals(2, parsed.groups.first().rules.size)
        assertFalse(parsed.groups.first().rules[0].enabled)

        val pkg = formatPackageJson(listOf(group, group.copy(id = "g2", name = "空组", rules = emptyList())))
        val parsedPkg = parseAndValidateRuleJson(pkg, categories)
        assertTrue(parsedPkg.errors.toString(), parsedPkg.isValid)
        assertEquals(2, parsedPkg.groups.size)
        assertTrue(parsedPkg.groups[1].rules.isEmpty())
    }

    @Test
    fun blockingErrorsHaveNonEmptyPaths() {
        val badInputs = listOf(
            """[{"keyword":"a","type":"expense","category":"餐饮"}]""",
            """{}""",
            """{"schemaVersion":2,"name":"a","rules":[{"keyword":"a","type":"expense","category":"餐饮"}]}""",
            """{"name":"   ","rules":[{"keyword":"a","type":"expense","category":"餐饮"}]}""",
            """{"name":"a","rules":[{"keyword":"  ","type":"expense","category":"餐饮"}]}""",
            """{"name":"a","rules":[{"keyword":"${"长".repeat(51)}","type":"expense","category":"餐饮"}]}""",
            """{"name":"a","rules":[{"keyword":"a","type":"expense"}]}""",
            """{"name":"a","rules":[{"keyword":"a","type":"regex","category":"餐饮"}]}""",
        )
        for (input in badInputs) {
            val v = parseAndValidateRuleJson(input, categories)
            assertFalse("expected invalid for $input", v.isValid)
            assertTrue("errors non-empty for $input", v.errors.isNotEmpty())
            assertTrue("path non-empty for $input", v.errors.all { it.path.isNotBlank() })
        }
    }

    @Test
    fun categoryTypeConflictAndMissingLocalCategories() {
        val incomeCoffee = parseAndValidateRuleJson("""{"name":"a","rules":[{"keyword":"x","type":"income","category":"餐饮"}]}""", categories)
        assertFalse(incomeCoffee.isValid)
        assertTrue(incomeCoffee.errors.any { it.path.contains("category") && "不属于收入" in it.message })

        val unsynced = parseAndValidateRuleJson("""{"name":"a","rules":[{"keyword":"x","type":"expense","category":"未同步分类"},{"keyword":"y","type":"expense","category":"餐饮","subCategory":"手冲"}]}""", categories)
        assertTrue(unsynced.isValid)
        assertTrue(unsynced.warnings.isNotEmpty())
    }

    @Test
    fun groupDuplicateVsCrossGroupAndUnsupportedWarnings() {
        val dup = parseAndValidateRuleJson("""{"name":"a","rules":[{"keyword":"Luckin","type":"expense","category":"餐饮"},{"keyword":" luckin ","type":"expense","category":"餐饮"}]}""", categories)
        assertFalse(dup.isValid)

        val crossTypeOk = parseAndValidateRuleJson("""{"name":"a","rules":[{"keyword":"Luckin","type":"expense","category":"餐饮"},{"keyword":" luckin ","type":"income","category":"工资"}]}""", categories)
        assertTrue(crossTypeOk.isValid)

        val crossGroup = parseAndValidateRuleJson(
            """{"groups":[{"name":"g1","rules":[{"keyword":"瑞幸","type":"expense","category":"餐饮","account":"招行"}]},{"name":"g2","rules":[{"keyword":"瑞幸","type":"expense","category":"餐饮"}]}]}""",
            categories,
        )
        assertTrue(crossGroup.isValid)
        assertTrue(crossGroup.warnings.any { it.message.contains("其它规则组重复") })
        assertTrue(crossGroup.warnings.any { it.message.contains("不支持的字段") })
        assertTrue(crossGroup.warnings.size <= 5)
    }

    @Test
    fun limitHelpersWork() {
        assertFalse(exceedsRuleTotalLimit(10_000))
        assertTrue(exceedsRuleTotalLimit(10_001))
    }

    @Test
    fun mergeAppendAndReplaceKeepGroupIdAndPosition() {
        val g1 = RuleGroup("g1", "咖啡", enabled = false, rules = listOf(
            RuleItem("rA", "瑞幸", categoryName = "餐饮", tags = "老标签"),
            RuleItem("rB", "星巴克", categoryName = "餐饮"),
        ))
        val g2 = RuleGroup("g2", "其它", enabled = true, rules = listOf(RuleItem("rZ", "其它", categoryName = "交通")))
        val existing = listOf(g1, g2)
        val counter = AtomicInteger(0)
        val idGen = { "new_${counter.getAndIncrement()}" }

        val cleanIncoming = listOf(
            ParsedRuleGroup("咖啡", enabled = true, groupEnabledExplicit = false, rules = listOf(
                ParsedRuleItem("瑞幸", BillType.EXPENSE, "餐饮", "饮料", true),
                ParsedRuleItem("柠檬茶", BillType.EXPENSE, "餐饮", "", true),
            )),
        )
        val (merged, stat) = mergeImportedGroups(existing, cleanIncoming, RuleImportStrategy.MERGE_APPEND, idGen)
        assertEquals(2, merged.size)
        assertEquals("g1", merged[0].id)
        assertFalse("未显式 enabled 保留原组停用状态", merged[0].enabled)
        assertEquals(listOf("瑞幸", "星巴克", "柠檬茶"), merged[0].rules.map { it.keyword })
        assertEquals("rA", merged[0].rules[0].id)
        assertEquals("老标签", merged[0].rules[0].tags)
        assertEquals("饮料", merged[0].rules[0].subCategoryName)
        assertEquals("rB", merged[0].rules[1].id)
        assertEquals("g2", merged[1].id)
        assertEquals(0, stat.addedGroupCount)
        assertEquals(1, stat.updatedGroupCount)
        assertEquals(4, stat.totalRuleCount)

        val pureNew = mergeImportedGroups(existing, listOf(ParsedRuleGroup("全新组", true, true, listOf(ParsedRuleItem("词", BillType.EXPENSE, "交通", "", true)))), RuleImportStrategy.MERGE_APPEND, idGen)
        assertEquals(1, pureNew.second.addedGroupCount)
        assertEquals(3, pureNew.first.size)
        assertEquals("全新组", pureNew.first.last().name)

        val replaceIncoming = listOf(
            ParsedRuleGroup("咖啡", enabled = false, groupEnabledExplicit = false, rules = listOf(
                ParsedRuleItem("只留这条", BillType.EXPENSE, "餐饮", "", true),
            )),
            ParsedRuleGroup("新组", enabled = true, groupEnabledExplicit = false, rules = listOf(
                ParsedRuleItem("新词", BillType.EXPENSE, "交通", "", true),
            )),
        )
        val (replaced, _) = mergeImportedGroups(existing, replaceIncoming, RuleImportStrategy.REPLACE_SAME_NAME, idGen)
        assertEquals("g1", replaced[0].id)
        assertEquals(true, replaced[0].enabled)
        assertEquals(listOf("只留这条"), replaced[0].rules.map { it.keyword })
        assertEquals("g2", replaced[1].id)
        assertEquals("新组", replaced[2].name)

        val explicitOffIncoming = listOf(
            ParsedRuleGroup("咖啡", enabled = false, groupEnabledExplicit = true, rules = emptyList()),
        )
        val (offRes, _) = mergeImportedGroups(listOf(g1.copy(enabled = true)), explicitOffIncoming, RuleImportStrategy.MERGE_APPEND, idGen)
        assertFalse(offRes.first().enabled)
    }

    @Test
    fun activeRulesOrderAndItemDisable() {
        val groups = listOf(
            RuleGroup("g1", "一组", true, listOf(RuleItem("1", "k1"), RuleItem("2", "k2", enabled = false))),
            RuleGroup("g2", "二组", false, listOf(RuleItem("3", "k3"))),
            RuleGroup("g3", "三组", true, listOf(RuleItem("4", "k4"))),
        )
        assertEquals(listOf("1", "4"), activeRulesOf(groups).map { it.id })
        assertEquals(4, allRulesFlatOf(groups).size)
        val offG1 = groups.map { if (it.id == "g1") it.copy(enabled = false) else it }
        assertEquals(listOf("4"), activeRulesOf(offG1).map { it.id })
    }

    @Test
    fun recordCategorySplitAndSaveToGroupDedup() {
        assertEquals("餐饮" to "饮料", parseRecordCategoryPath("餐饮/::/饮料"))
        assertEquals("医疗" to "", parseRecordCategoryPath("医疗"))
        assertEquals("" to "", parseRecordCategoryPath(null))
        assertEquals("" to "", parseRecordCategoryPath("  "))

        val g = RuleGroup("g1", "咖啡", rules = listOf(RuleItem("orig", "瑞幸", BillType.EXPENSE, categoryName = "餐饮", enabled = false)))
        val groups = listOf(g)
        val out1 = saveRuleIntoGroupList(groups, "g1", "", RuleItem("", " 瑞幸 ", BillType.EXPENSE, categoryName = "餐饮", subCategoryName = "饮料"), { "fresh" })!!
        assertEquals(SaveRuleStatus.UPDATED_EXISTING, out1.result.status)
        assertEquals(1, out1.groups.first().rules.size)
        assertEquals("orig", out1.groups.first().rules[0].id)
        assertTrue(out1.groups.first().rules[0].enabled)
        assertEquals("饮料", out1.groups.first().rules[0].subCategoryName)

        val out2 = saveRuleIntoGroupList(groups, null, "新分组", RuleItem("", "星巴克", BillType.EXPENSE, categoryName = "餐饮"), { "fresh2" })!!
        assertEquals(SaveRuleStatus.ADDED, out2.result.status)
        assertEquals("新分组", out2.groups.last().name)

        assertNull(saveRuleIntoGroupList(groups, null, "咖啡", RuleItem("", "x"), { "id" }))
        assertNull(saveRuleIntoGroupList(groups, null, "   ", RuleItem("", "x"), { "id" }))
    }

    @Test
    fun jsonGroupPersistenceRoundTripAndTesterConsistency() {
        val groups = listOf(
            RuleGroup("g1", "启用组", enabled = true, rules = listOf(RuleItem("1", "瑞幸咖啡", categoryName = "餐饮"), RuleItem("2", "瑞幸", categoryName = "餐饮"), RuleItem("3", "咖啡", enabled = false))),
            RuleGroup("g2", "停用组", enabled = false, rules = listOf(RuleItem("4", "外卖", categoryName = "餐饮"))),
        )
        val restored = LibraryJson.ruleGroupsFromJson(LibraryJson.ruleGroupsToJson(groups))!!
        assertEquals(groups, restored)
        assertEquals(groups, LibraryJson.ruleGroupsFromJson(LibraryJson.ruleGroupsToJson(groups))!!)
        assertTrue(LibraryJson.ruleGroupsFromJson(null).isNullOrEmpty())

        val active = activeRulesOf(restored)
        val input = "瑞幸咖啡(湖滨店)"
        val match = RuleMatcher.match(active, input, "", BillType.EXPENSE, AppSettings(useQianjiCategoryPicker = false))
        val cands = matchRuleCandidates(active, input, BillType.EXPENSE)
        assertNotNull(match.rule)
        assertEquals(match.rule?.id, cands.firstOrNull()?.id)
        assertEquals(listOf("1", "2"), cands.map { it.id })

        // tie length follows list order
        val tieRules = listOf(
            RuleItem("b", "瑞幸咖啡", categoryName = "餐饮"),
            RuleItem("a", "咖啡茶饮", categoryName = "餐饮"),
        )
        val tieList = listOf(RuleGroup("t", "t", true, tieRules))
        val tieActive = activeRulesOf(tieList)
        val tMatch = RuleMatcher.match(tieActive, "瑞幸咖啡茶饮", "", BillType.EXPENSE, AppSettings())
        val tCands = matchRuleCandidates(tieActive, "瑞幸咖啡茶饮", BillType.EXPENSE)
        assertEquals(tMatch.rule?.id, tCands.first().id)
        assertEquals("b", tCands.first().id)
    }

    @Test
    fun presetTemplateFromLocalCategoriesIsValid() {
        val templateGroups = buildPresetRuleGroupsTemplate(categories)
        assertTrue(templateGroups.isNotEmpty())
        val text = formatPackageJson(templateGroups)
        val parsed = parseAndValidateRuleJson(text, categories)
        assertTrue(parsed.errors.take(3).toString(), parsed.isValid)
        assertFalse(text.contains("\"accountName\""))
    }
}
