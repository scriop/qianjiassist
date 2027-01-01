package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.filterRecognitionRecords
import com.qianjiassistant.app.core.removeRecordsByIdsInList
import com.qianjiassistant.app.core.rules.activeRulesOf
import com.qianjiassistant.app.core.rules.clearGroupRulesInList
import com.qianjiassistant.app.core.rules.renameGroupInList
import com.qianjiassistant.app.core.toggleSelectedId
import com.qianjiassistant.app.core.toggleSelectAllIds
import com.qianjiassistant.app.ui.AppRoute
import com.qianjiassistant.app.ui.pushAppRouteOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.nav.core.NavKey

class RuleGroupAndRecordBatchTest {

    private fun rule(id: String, keyword: String = "瑞幸") = RuleItem(
        id = id,
        keyword = keyword,
        type = BillType.EXPENSE,
        categoryName = "餐饮",
        enabled = true,
    )

    @Test
    fun renameGroupValidatesAndPreservesIdentity() {
        val g1 = RuleGroup(id = "g1", name = "我的规则", enabled = false, rules = listOf(rule("r1")))
        val g2 = RuleGroup(id = "g2", name = "餐饮", enabled = true, rules = listOf(rule("r2")))
        val groups = listOf(g1, g2)

        val (renamed, err1) = renameGroupInList(groups, "g1", "  新名称  ")
        assertEquals(null, err1)
        assertEquals("新名称", renamed[0].name)
        assertEquals(g1.id, renamed[0].id)
        assertEquals(g1.enabled, renamed[0].enabled)
        assertEquals(g1.rules.size, renamed[0].rules.size)
        assertEquals(0, renamed.indexOf(renamed[0]))
        assertEquals(g2, renamed[1])

        val (selfSame, errSelf) = renameGroupInList(groups, "g1", " 我的规则 ")
        assertEquals(null, errSelf)
        assertEquals("我的规则", selfSame[0].name)

        for (bad in listOf("", "   ", "一".repeat(41))) {
            val (unchanged, err) = renameGroupInList(groups, "g1", bad)
            assertNotNull(err)
            assertEquals(groups, unchanged)
        }
        val (dup, dupErr) = renameGroupInList(groups, "g1", " 餐饮 ")
        assertNotNull(dupErr)
        assertEquals(groups, dup)

        val (missing, missingErr) = renameGroupInList(groups, "nope", "abc")
        assertNotNull(missingErr)
        assertEquals(groups, missing)
    }

    @Test
    fun clearGroupRulesOnlyEmptiesTargetGroup() {
        val g1 = RuleGroup(id = "g1", name = "组1", enabled = true, rules = listOf(rule("r1"), rule("r2").copy(enabled = false)))
        val g2 = RuleGroup(id = "g2", name = "组2", enabled = true, rules = listOf(rule("r3", "星巴克")))
        val groups = listOf(g1, g2)

        val (next, ok) = clearGroupRulesInList(groups, "g1")
        assertTrue(ok)
        assertTrue(next[0].rules.isEmpty())
        assertEquals("组1", next[0].name)
        assertEquals("g1", next[0].id)
        assertTrue(next[0].enabled)
        assertEquals(g2, next[1])
        assertEquals(listOf("r3"), activeRulesOf(next).map { it.id })
        assertEquals(2, activeRulesOf(groups).size)

        val (_, okMissing) = clearGroupRulesInList(groups, "none")
        assertFalse(okMissing)
    }

    @Test
    fun selectionAndRemovalHelpersBehave() {
        val initial = emptySet<String>()
        val all = setOf("a", "b", "c")
        assertEquals(all, toggleSelectAllIds(initial, all))
        assertEquals(emptySet<String>(), toggleSelectAllIds(all, all))
        assertEquals(all, toggleSelectAllIds(setOf("a"), all))
        assertEquals(setOf("a", "c"), toggleSelectedId(setOf("a", "b", "c"), "b"))

        val r1 = BillRecord(id = "a", dedupKey = "k1", source = "微信", amountCents = 820, merchant = "瑞幸咖啡", remark = "早餐", timeMillis = 1)
        val r2 = BillRecord(id = "b", dedupKey = "k2", source = "支付宝", amountCents = 5000, merchant = "星巴克", remark = "Coffee", categoryPath = "餐饮/::/饮料", accountName = "招行信用卡(8461)", bookName = "日常账本", timeMillis = 2)
        val r3 = BillRecord(id = "c", dedupKey = "k3", source = "微信", amountCents = 1258000, merchant = "工资", remark = "", status = RecordStatus.SUBMITTED, type = BillType.INCOME, timeMillis = 3)
        val records = listOf(r1, r2, r3)

        assertEquals(listOf("a", "c"), removeRecordsByIdsInList(records, setOf("b")).map { it.id })
        assertEquals(listOf("a"), removeRecordsByIdsInList(records, setOf("b", "c")).map { it.id })
        assertEquals(listOf("a", "b", "c"), removeRecordsByIdsInList(records, emptySet()).map { it.id })
    }

    @Test
    fun searchFilterMatchesFieldsCaseInsensitive() {
        val r1 = BillRecord(id = "a", dedupKey = "k1", source = "微信", amountCents = 820, merchant = "Luckin Coffee", remark = "美式咖啡", categoryPath = "餐饮/::/咖啡", timeMillis = 1)
        val r2 = BillRecord(id = "b", dedupKey = "k2", source = "支付宝", amountCents = 3200, merchant = "便利店", remark = "", categoryPath = "购物", accountName = "招行信用卡", bookName = "日常账本", timeMillis = 2)
        val list = listOf(r1, r2)

        assertEquals(list, filterRecognitionRecords(list, "   "))
        assertEquals(listOf(r1), filterRecognitionRecords(list, "luckin"))
        assertEquals(listOf(r1), filterRecognitionRecords(list, "美式"))
        assertEquals(listOf(r1), filterRecognitionRecords(list, "咖啡"))
        assertEquals(listOf(r2), filterRecognitionRecords(list, "32.00"))
        assertEquals(listOf(r2), filterRecognitionRecords(list, "-¥32.00"))
        assertEquals(listOf(r2), filterRecognitionRecords(list, "招行"))
        assertTrue(filterRecognitionRecords(list, "不存在的词xyz").isEmpty())
    }

    @Test
    fun routeDefaultFilterCompatibility() {
        assertEquals(AppRoute.RuleGroupDetail("g1"), AppRoute.RuleGroupDetail("g1", 0))
        assertFalse(AppRoute.RuleGroupDetail("g1", 1) == AppRoute.RuleGroupDetail("g1", 0))
        val stack = mutableListOf<NavKey>(AppRoute.Shell)
        assertTrue(pushAppRouteOnce(stack, AppRoute.RuleGroupDetail("g1", 0)))
        assertTrue(pushAppRouteOnce(stack, AppRoute.RuleGroupDetail("g1", 1)))
        assertFalse(pushAppRouteOnce(stack, AppRoute.RuleGroupDetail("g1", 1)))
    }
}
