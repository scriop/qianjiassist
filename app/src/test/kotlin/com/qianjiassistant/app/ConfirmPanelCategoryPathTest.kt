package com.qianjiassistant.app

import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.QianjiContract
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.ui.resolveInitialCategory
import org.junit.Assert.*
import org.junit.Test

class ConfirmPanelCategoryPathTest {
    private val cats = listOf(
        CategoryItem(id = "1", name = "餐饮", parentName = null, type = BillType.EXPENSE),
        CategoryItem(id = "2", name = "三餐", parentName = "餐饮", type = BillType.EXPENSE),
        CategoryItem(id = "3", name = "饮料", parentName = "餐饮", type = BillType.EXPENSE),
        CategoryItem(id = "4", name = "医疗", parentName = null, type = BillType.EXPENSE),
        CategoryItem(id = "5", name = "工资", parentName = null, type = BillType.INCOME),
    )

    @Test
    fun ruleSubCategoryPathResolvesParentAndChildForAutoSelection() {
        assertEquals("餐饮" to "饮料", resolveInitialCategory("餐饮/::/饮料", cats, BillType.EXPENSE))
        assertEquals("餐饮" to null, resolveInitialCategory("餐饮", cats, BillType.EXPENSE))
        // Legacy child-only path resolves to its parent as well.
        assertEquals("餐饮" to "饮料", resolveInitialCategory("饮料", cats, BillType.EXPENSE))
        // Wrong bill type never leaks category selection for transfer.
        assertEquals(null to null, resolveInitialCategory("餐饮/::/饮料", cats, BillType.TRANSFER))
    }

    @Test
    fun parentOnlyAndSubCategorySubmitPathsKeepQianjiContract() {
        val parentOnly = BillDraft(
            type = BillType.EXPENSE,
            amountCents = 820L,
            timeMillis = 1_800_000_000_000L,
            categoryPath = "医疗",
            useCategoryPicker = false,
            accountName = "微信",
            bookName = "日常账本",
        )
        val p1 = QianjiContract.build(parentOnly)
        assertTrue(p1.isSuccess)
        val u1 = p1.getOrThrow().params.toMap()
        assertEquals("医疗", u1["catename"])
        assertNull(u1["catechoose"])

        val sub = parentOnly.copy(categoryPath = "餐饮/::/饮料")
        val u2 = QianjiContract.build(sub).getOrThrow().params.toMap()
        assertEquals("餐饮/::/饮料", u2["catename"])
        assertNull(u2["catechoose"])
    }

    @Test
    fun dropdownMaxHeightFitsCommonAccountsWithoutScrollbarAndCapsLongLists() {
        assertTrue(com.qianjiassistant.app.ui.dropdownMaxHeight(6) > 280.dp)
        assertEquals(380.dp, com.qianjiassistant.app.ui.dropdownMaxHeight(50))
        assertTrue(com.qianjiassistant.app.ui.dropdownMaxHeight(1) >= 44.dp)
    }
}
