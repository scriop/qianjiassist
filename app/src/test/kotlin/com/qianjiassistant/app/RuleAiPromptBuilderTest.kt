package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.rules.MerchantCategorySample
import com.qianjiassistant.app.core.rules.buildExampleJson
import com.qianjiassistant.app.core.rules.buildMerchantSamples
import com.qianjiassistant.app.core.rules.buildPrompt
import com.qianjiassistant.app.core.rules.extractJsonPayload
import com.qianjiassistant.app.core.rules.isRuleEditorDirty
import com.qianjiassistant.app.core.rules.parseAndValidateRuleJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleAiPromptBuilderTest {

    private val categories = listOf(
        CategoryItem("c1", "餐饮", null, BillType.EXPENSE),
        CategoryItem("c2", "饮料", "餐饮", BillType.EXPENSE),
        CategoryItem("c3", "三餐", "餐饮", BillType.EXPENSE),
        CategoryItem("c4", "交通", null, BillType.EXPENSE),
        CategoryItem("c5", "打车", "交通", BillType.EXPENSE),
        CategoryItem("c6", "地铁公交", "交通", BillType.EXPENSE),
        CategoryItem("c7", "工资", null, BillType.INCOME),
        CategoryItem("c8", "奖金", "工资", BillType.INCOME),
        CategoryItem("c9", "理财收益", null, BillType.INCOME),
    )

    @Test
    fun mainPromptContainsTreeQianjiFieldsAndNoFence() {
        val prompt = buildPrompt(categories, emptyList(), expectBillFile = true)
        for (c in categories) assertTrue("missing category ${c.name}", prompt.contains(c.name))
        assertTrue(prompt.contains("\"remark\""))
        assertTrue(prompt.contains("\"type\""))
        assertTrue(prompt.contains("末级分类"))
        assertTrue(prompt.contains("QianJi_"))
        assertTrue(prompt.contains("≥ 3"))
        assertTrue(prompt.contains("80%"))
        assertTrue(prompt.contains("\"groups\""))
        assertTrue(prompt.contains("请先提醒我上传文件"))
        assertFalse(prompt.contains("本地高频商户统计样本"))
        assertFalse(prompt.contains("```"))
    }

    @Test
    fun exampleJsonPassesSelfValidation() {
        val example = buildExampleJson(categories)
        val res = parseAndValidateRuleJson(example, categories)
        assertTrue("example errors: ${res.errors}", res.isValid)
        assertEquals(2, res.groups.size)
        val allPaths = res.groups.flatMap { g -> g.rules.map { g to it } }
        for ((_, r) in allPaths) {
            assertTrue(categories.any { it.parentName.isNullOrBlank() && it.name == r.categoryName && it.type == r.type })
            if (r.subCategoryName.isNotBlank()) {
                assertTrue(categories.any { it.parentName == r.categoryName && it.name == r.subCategoryName && it.type == r.type })
            }
        }
        // 无二级分类时也自洽
        val noSub = listOf(CategoryItem("x1", "餐饮", null, BillType.EXPENSE), CategoryItem("x2", "交通", null, BillType.EXPENSE))
        val res2 = parseAndValidateRuleJson(buildExampleJson(noSub), noSub)
        assertTrue(res2.isValid)
        assertEquals(2, res2.groups.size)
    }

    @Test
    fun samplePromptContainsMerchantsWithoutUploadRequest() {
        val samples = listOf(
            MerchantCategorySample("瑞幸咖啡", 9, "餐饮 / 饮料", "支出"),
            MerchantCategorySample("滴滴出行", 5, "交通 / 打车", "支出"),
        )
        val prompt = buildPrompt(categories, samples, expectBillFile = false)
        assertTrue(prompt.contains("瑞幸咖啡"))
        assertTrue(prompt.contains("滴滴出行"))
        assertTrue(prompt.contains("出现 9 次"))
        assertTrue(prompt.contains("【我的本地高频商户统计样本（无需上传账单文件）】"))
        assertFalse(prompt.contains("先提醒我上传文件"))
        assertFalse(prompt.contains("【钱迹导出文件格式与字段说明】"))
        assertFalse(prompt.contains("```"))
    }

    @Test
    fun merchantSamplesFilterJunkAndSplitByType() {
        fun rec(merchant: String, type: BillType = BillType.EXPENSE, cat: String? = "餐饮/::/饮料", i: Int) = BillRecord(
            id = "r$i", dedupKey = "k$i", source = "微信", type = type, amountCents = 1000,
            merchant = merchant, remark = merchant, categoryPath = cat, timeMillis = i.toLong(),
        )
        val records = listOf(
            rec("瑞幸咖啡", cat = "餐饮/::/饮料", i = 1),
            rec("瑞幸咖啡", cat = "餐饮/::/饮料", i = 2),
            rec("瑞幸咖啡", cat = "餐饮/::/咖啡", i = 3),
            rec("瑞幸咖啡", type = BillType.INCOME, cat = "收入", i = 4),
            rec("星巴克", cat = "餐饮", i = 5),
            rec("星巴克", cat = "餐饮", i = 6),
            rec("星巴克", cat = "餐饮", i = 7),
            rec("  ", i = 8),
            rec("未提取到商户", i = 9),
            rec("二维码收款", i = 10),
            rec("tradeDesc", i = 11),
            rec("10023456789", i = 12),
            rec("x", i = 13),
            rec("转账商户", type = BillType.TRANSFER, i = 14),
        )
        val all = buildMerchantSamples(records, 80)
        assertEquals(3, all.size)
        assertEquals("星巴克", all[0].merchant)
        assertEquals(3, all[0].count)
        val luckinExpense = all.first { it.merchant == "瑞幸咖啡" && it.billTypeLabel == "支出" }
        assertEquals(3, luckinExpense.count)
        assertEquals("餐饮 / 饮料", luckinExpense.topCategoryPath)
        val luckinIncome = all.first { it.merchant == "瑞幸咖啡" && it.billTypeLabel == "收入" }
        assertEquals(1, luckinIncome.count)

        assertEquals(1, buildMerchantSamples(records, 1).size)
        assertTrue(buildMerchantSamples(records, 0).isEmpty())
    }

    @Test
    fun extractJsonPayloadHandlesFencesAndPlain() {
        val fence = "`".repeat(3)
        val json = "{\"schemaVersion\":1,\"rules\":[]}"
        assertEquals(json, extractJsonPayload(json))
        assertEquals(json, extractJsonPayload("$fence" + "json\n$json\n" + fence))
        assertEquals(json, extractJsonPayload("好的，如下：\n$fence\n$json\n$fence\n希望帮到你"))
        assertEquals("", extractJsonPayload("   "))
        val noClose = "$fence" + "json\n$json"
        assertEquals(json, extractJsonPayload(noClose))
    }

    @Test
    fun ruleEditorDirtyBaselineLogic() {
        assertFalse(isRuleEditorDirty("abc", "abc", false))
        assertFalse(isRuleEditorDirty("  abc\n", "abc", false))
        assertTrue(isRuleEditorDirty("abc def", "abc", false))
        assertFalse(isRuleEditorDirty("abc def", "abc def", false))
        assertFalse(isRuleEditorDirty("abc def", "abc", true))
    }
}
