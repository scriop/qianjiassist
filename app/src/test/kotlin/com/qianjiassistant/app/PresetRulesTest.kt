package com.qianjiassistant.app

import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.PresetRules
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.RuleMatcher
import org.junit.Assert.*
import org.junit.Test

class PresetRulesTest {
    private val userTree = listOf(
        "餐饮" to listOf("三餐", "零食", "饮料", "水果", "买菜"),
        "交通" to listOf("公交地铁", "打车", "火车", "飞机", "自行车", "过路费"),
        "购物" to listOf("衣服", "日用品", "美妆", "电器数码", "游戏&玩具", "手机配件", "购买App", "付费会员", "模型", "饰品", "护肤美妆"),
        "日常" to listOf("话费网费", "理发", "快递费", "水电煤", "保险"),
        "娱乐" to listOf("电影", "K歌", "聚会", "演出"),
        "住房" to listOf("房租", "房贷", "物业费", "装修"),
        "医疗" to listOf("挂号费", "就诊", "药品", "住院", "保健"),
        "学习" to listOf("书籍", "培训", "考试", "文具"),
        "人情" to listOf("发红包", "请客送礼", "礼金"),
        "旅行" to listOf("酒店", "景区门票"),
        "育儿" to listOf("奶粉", "玩具", "医疗类"),
        "汽车" to listOf("停车费", "充电", "车险", "车贷", "洗车", "配件", "汽车罚款", "过路费", "维修保养", "车检"),
        "其它" to listOf("月度转账", "婚礼相关"),
        "理财支出" to listOf("基金", "股票", "理财产品"),
    )

    private val incomeTops = listOf("工资", "奖金", "补贴", "报销", "公积金", "收红包", "外快", "股票基金", "闲鱼", "退款", "其他还款", "其它")

    private fun sampleCategories(): List<CategoryItem> {
        val out = ArrayList<CategoryItem>()
        for ((p, subs) in userTree) {
            out.add(CategoryItem(id = "p_$p", name = p, parentName = null, type = BillType.EXPENSE))
            for (s in subs) {
                out.add(CategoryItem(id = "c_${p}_$s", name = s, parentName = p, type = BillType.EXPENSE))
            }
        }
        for (inc in incomeTops) {
            out.add(CategoryItem(id = "i_$inc", name = inc, parentName = null, type = BillType.INCOME))
        }
        return out
    }

    @Test
    fun presetsReferenceOnlyExistingUserCategoriesAndMatchKeyMerchants() {
        val cats = sampleCategories()
        val result = PresetRules.build(cats, emptyList())
        assertTrue(result.toAdd.size > 400)
        val validPaths = cats.map { it.catename }.toSet()
        for (r in result.toAdd) {
            val cp = r.categoryPath
            assertNotNull(cp)
            assertTrue("missing local category path $cp", cp in validPaths)
            assertTrue(r.accountName.isBlank())
        }

        val settings = AppSettings(categoryMode = com.qianjiassistant.app.core.CategoryMode.RULE_FIRST)
        val rules = result.toAdd
        fun pathFor(merchant: String, type: BillType = BillType.EXPENSE) =
            RuleMatcher.match(rules, merchant, merchant, type, settings).let { it.categoryPath to it.useCategoryPicker }

        assertEquals("餐饮/::/饮料" to false, pathFor("星巴克臻选店"))
        assertEquals("餐饮/::/饮料" to false, pathFor("瑞幸咖啡"))
        assertEquals("交通/::/打车" to false, pathFor("滴滴出行"))
        assertEquals("交通/::/公交地铁" to false, pathFor("杭州地铁集团"))
        assertEquals("交通/::/火车" to false, pathFor("中国铁路12306"))
        assertEquals("购物/::/护肤美妆" to false, pathFor("屈臣氏"))
        assertEquals("购物/::/护肤美妆" to false, pathFor("欧莱雅专柜"))
        assertEquals("购物/::/美妆" to false, pathFor("花西子彩妆"))
        assertEquals("育儿" to false, pathFor("某母婴店纸尿裤"))
        assertEquals("汽车/::/维修保养" to false, pathFor("途虎养车工场店"))
        // Longer specific keyword must win over shorter substring keyword.
        assertEquals("购物/::/手机配件" to false, pathFor("手机充电器数据线"))
        assertEquals("汽车/::/充电" to false, pathFor("特来电汽车充电站"))
        assertEquals("星巴克", rules.first().keyword)
        val ordered = listOf(
            RuleItem("a", "贴膜", BillType.EXPENSE, "购物", "日用品"),
            RuleItem("b", "汽车贴膜", BillType.EXPENSE, "汽车", "维修保养"),
        )
        val longestHit = RuleMatcher.match(ordered, "汽车贴膜服务", "汽车贴膜服务", BillType.EXPENSE, settings)
        assertEquals("汽车/::/维修保养", longestHit.categoryPath)
        assertEquals("餐饮/::/饮料" to false, pathFor("特仑苏纯牛奶"))
        assertEquals("购物/::/电器数码" to false, pathFor("奥克斯煮蛋器"))
        assertEquals("医疗/::/挂号费" to false, pathFor("华西医院预约挂号"))
        assertEquals("汽车/::/车险" to false, pathFor("车辆交强险"))
        assertEquals("其它/::/婚礼相关" to false, pathFor("婚礼跟拍"))
        assertEquals("其它/::/月度转账" to false, pathFor("给父母生活费"))
        assertEquals("人情/::/发红包" to false, pathFor("春节发红包"))
        assertEquals("汽车/::/配件" to false, pathFor("车载充电器"))
        assertEquals("购物/::/手机配件" to false, pathFor("手机充电器"))
        assertEquals("交通/::/打车" to false, pathFor("香格里拉包车"))
        assertNull(RuleMatcher.match(rules, "苹果和安卓设备", "", BillType.EXPENSE, settings).rule)
        assertNull(RuleMatcher.match(rules, "九寨沟往返", "", BillType.EXPENSE, settings).rule)
        assertNull(RuleMatcher.match(rules, "火车站寄存", "", BillType.EXPENSE, settings).rule)

        assertEquals("育儿" to false, pathFor("babycare官方旗舰店"))
        assertEquals("汽车" to false, pathFor("中国石化加油站"))
        assertEquals("医疗/::/药品" to false, pathFor("叮当快药"))
        assertEquals("旅行/::/景区门票" to false, pathFor("横店影视城"))
        assertEquals("餐饮/::/饮料" to false, pathFor("青岛啤酒"))
        val requiredExpensePaths = userTree.flatMap { (parent, subs) ->
            if (subs.isEmpty()) listOf(parent) else subs.map { "$parent/::/$it" }
        }.toSet()
        val uncovered = requiredExpensePaths - result.toAdd.mapNotNull { it.categoryPath }.toSet()
        assertTrue("uncovered expense categories: $uncovered", uncovered.isEmpty())
        assertEquals("工资" to false, pathFor("代发工资入账", BillType.INCOME))
        assertEquals("退款" to false, pathFor("订单退款退回", BillType.INCOME))
        // Income rules must not hit expense bills of same keyword.
        assertNull(RuleMatcher.match(rules, "工资", "工资", BillType.EXPENSE, settings).rule?.takeIf { it.categoryName == "工资" && it.type == BillType.INCOME })
    }

    @Test
    fun presetsSkipMissingCategoriesAndExistingKeywordsWithoutDuplicates() {
        val cats = sampleCategories().filterNot { it.name == "饮料" && it.parentName == "餐饮" }
        val existing = listOf(RuleItem(id = "u1", keyword = "肯德基", type = BillType.EXPENSE, categoryName = "餐饮", subCategoryName = "零食"))
        val r1 = PresetRules.build(cats, existing)
        assertTrue(r1.toAdd.none { it.keyword == "肯德基" })
        assertTrue(r1.skippedExisting >= 1)
        assertTrue(r1.skippedUnavailableCategory >= 1)
        assertTrue(r1.toAdd.none { it.subCategoryName == "饮料" })
        assertEquals(existing[0].subCategoryName, "零食")

        val r2 = PresetRules.build(cats, existing + r1.toAdd)
        assertEquals(0, r2.toAdd.size)
        assertEquals(existing.size + r1.toAdd.size, r2.skippedExisting)
    }
}
