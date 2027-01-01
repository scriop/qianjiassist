package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.ClearLibraryScope
import com.qianjiassistant.app.core.IconIndexEntry
import com.qianjiassistant.app.core.IconOverrideRef
import com.qianjiassistant.app.core.LocalLibraryTab
import com.qianjiassistant.app.core.ReviewCategoryEdits
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.core.SyncReviewStatus
import com.qianjiassistant.app.core.accountIconPickerGroups
import com.qianjiassistant.app.core.categoryIconPickerGroups
import com.qianjiassistant.app.core.encodeAssetOverride
import com.qianjiassistant.app.core.encodeFileOverride
import com.qianjiassistant.app.core.expandDeletedCategories
import com.qianjiassistant.app.core.iconEntriesForSelection
import com.qianjiassistant.app.core.initialGroupIndexForEntry
import com.qianjiassistant.app.core.mergeWithReviewEdits
import com.qianjiassistant.app.core.parseIconOverride
import com.qianjiassistant.app.core.planAccountIconOverrides
import com.qianjiassistant.app.core.planCategoryIconOverrides
import com.qianjiassistant.app.core.planLibraryClear
import com.qianjiassistant.app.core.relatedRuleIdsForRemoval
import com.qianjiassistant.app.core.ruleReferencesCategory
import com.qianjiassistant.app.core.rulesReferencingAccounts
import com.qianjiassistant.app.core.rulesReferencingCategories
import com.qianjiassistant.app.core.shouldSeedStarterCategories
import com.qianjiassistant.app.data.LibraryJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryEditLogicTest {

    private fun cat(name: String, parent: String? = null, type: BillType = BillType.EXPENSE, override: String? = null, file: String? = null) =
        CategoryItem(id = "id_${type.code}_${parent}_$name", name = name, parentName = parent, type = type, iconOverride = override, iconFileName = file)

    @Test
    fun overrideCodecRejectsTraversalAndUnknownPrefixes() {
        val bad = listOf(
            "", "asset:", "file:", "../a.png", "asset:../a.png", "file:../x.png",
            "asset:a/b.png", "asset:a\\b.png", "file:a/b.png", "http:x.png", "ASSET:a.png", "unknown:a.png",
        )
        for (raw in bad) assertNull("should reject $raw", parseIconOverride(raw))
        assertNull(encodeAssetOverride("../evil.png"))
        assertNull(encodeAssetOverride(null))
        assertNull(encodeFileOverride(""))

        assertEquals("asset:ic_food.png", encodeAssetOverride("ic_food.png"))
        assertEquals("file:override_abc-1.png", encodeFileOverride("override_abc-1.png"))
        assertEquals(IconOverrideRef.Asset("ic_food.png"), parseIconOverride("asset:ic_food.png"))
        assertEquals(IconOverrideRef.LocalFile("override_abc-1.png"), parseIconOverride("file:override_abc-1.png"))
    }

    @Test
    fun jsonRoundTripAndLegacyMissingOverrideField() {
        val legacyJson = """[{"id":"1","name":"餐饮","parentName":null,"type":0,"iconKey":"food","sourceSummary":"本地添加","iconFileName":"cap.png"}]"""
        val legacy = LibraryJson.categoriesFromJson(legacyJson)!!
        assertEquals(1, legacy.size)
        assertNull(legacy[0].iconOverride)

        val list = listOf(cat("餐饮", override = "asset:ic_canyin.png", file = "old_capture.png"))
        val round = LibraryJson.categoriesFromJson(LibraryJson.categoriesToJson(list))!!
        assertEquals(list, round)

        val emptyStored = LibraryJson.categoriesFromJson("[]")
        assertNotNull(emptyStored)
        assertTrue(emptyStored!!.isEmpty())
        assertFalse(shouldSeedStarterCategories("[]"))
        assertTrue(shouldSeedStarterCategories(null))

        val accs = listOf(AccountItem(name = "招行", typeLabel = "信用卡", iconOverride = "file:override_1.png"))
        val accRound = LibraryJson.accountsFromJson(LibraryJson.accountsToJson(accs))
        assertEquals(accs, accRound)
        assertNull(LibraryJson.accountsFromJson("""[{"name":"旧账户"}]""")!!.first().iconOverride)
    }

    @Test
    fun mergePreservesOverrideAndRestoresCaptureAfterReset() {
        val old = cat("餐饮", override = "asset:ic_custom.png")
        val staged = cat("餐饮", file = "cap_new.png")
        val res = mergeWithReviewEdits(listOf(old), emptyList(), emptyList(), listOf(staged), emptyList(), emptyList())
        assertEquals("asset:ic_custom.png", res.categories.first().iconOverride)
        assertEquals("cap_new.png", res.categories.first().iconFileName)

        val reset = old.copy(iconOverride = null)
        val res2 = mergeWithReviewEdits(listOf(reset), emptyList(), emptyList(), listOf(staged), emptyList(), emptyList())
        assertNull(res2.categories.first().iconOverride)
        assertEquals("cap_new.png", res2.categories.first().iconFileName)
    }

    @Test
    fun overrideChangeMarksChangedAndUpdatesSourceLabel() {
        val old = cat("餐饮", file = "cap_old.png")
        val staged = cat("餐饮", file = "cap_new.png")
        val edits = ReviewCategoryEdits(categoryIconOverrides = mapOf(old.key to "asset:ic_food.png"))
        val model = SyncReviewLogic.build(
            listOf(old), emptyList(), emptyList(), listOf(staged), emptyList(), emptyList(), edits = edits,
        )
        val root = model.expenseGroups.first().root
        assertEquals(SyncReviewStatus.CHANGED, root.status)
        assertEquals("内置图标库", root.iconSourceLabel)
        assertEquals(SyncReviewLogic.ICON_SOURCE_ASSET, SyncReviewLogic.iconSourceLabel("cap.png", "asset:a.png"))
        assertEquals(SyncReviewLogic.ICON_SOURCE_FILE, SyncReviewLogic.iconSourceLabel(null, "file:override_a.png"))

        val accEdits = ReviewCategoryEdits(accountIconOverrides = mapOf("微信" to "file:override_x.png"))
        val accModel = SyncReviewLogic.build(
            existingCategories = emptyList(),
            existingAccounts = listOf(AccountItem("微信")),
            existingBooks = emptyList(),
            stagedCategories = emptyList(),
            stagedAccounts = listOf(AccountItem("微信", iconFileName = "a.png")),
            stagedBooks = emptyList(),
            edits = accEdits,
        )
        assertEquals(SyncReviewStatus.CHANGED, accModel.accountGroups.first().items.first().status)
        assertEquals("自定义图片", accModel.accountGroups.first().items.first().iconSourceLabel)
    }

    @Test
    fun buildModelAndMergeWithReviewEditsMatchExactlyAndDeleteCascadeSafe() {
        val cats = listOf(
            cat("餐饮"), cat("饮料", "餐饮"), cat("三餐", "餐饮"),
            cat("餐饮券"), cat("购物"), cat("其它"),
            cat("餐饮", type = BillType.INCOME), cat("餐补", "餐饮", type = BillType.INCOME),
            cat("孤儿二级", "失踪一级"),
        )
        val existing = listOf(cat("其它"), cat("孤儿二级", "失踪一级"))
        val accs = listOf(AccountItem("微信"), AccountItem("旧卡"))
        val stagedAccs = listOf(AccountItem("微信"))
        val edits = ReviewCategoryEdits(
            categoryIconOverrides = mapOf(cats.first { it.name == "购物" }.key to "asset:ic_drink.png"),
            deletedCategoryKeys = setOf(cats.first { it.name == "餐饮" && it.type == BillType.EXPENSE }.key, "3||孤儿二级"),
            deletedAccountNames = setOf("旧卡"),
        )
        // use exact key of orphan rather than guessed string
        val orphanKey = cats.first { it.name == "孤儿二级" }.key
        val realEdits = edits.copy(deletedCategoryKeys = setOf(cats.first { it.name == "餐饮" && it.type == BillType.EXPENSE }.key, orphanKey))

        val pipe = mergeWithReviewEdits(
            existingCategories = existing,
            existingAccounts = accs,
            existingBooks = listOf(BookItem("日常")),
            stagedCategories = cats,
            stagedAccounts = stagedAccs,
            stagedBooks = emptyList(),
            edits = realEdits,
        )
        val model = SyncReviewLogic.build(
            existingCategories = existing,
            existingAccounts = accs,
            existingBooks = listOf(BookItem("日常")),
            stagedCategories = cats,
            stagedAccounts = stagedAccs,
            stagedBooks = listOf(BookItem("日常")),
            edits = realEdits,
        )
        val modelCats = buildList {
            model.expenseGroups.forEach { add(it.root.item); it.children.forEach { c -> add(c.item) } }
            model.incomeGroups.forEach { add(it.root.item); it.children.forEach { c -> add(c.item) } }
            model.orphanCategories.forEach { add(it.item) }
        }.map { it.key }.toSet()

        assertEquals(pipe.categories.map { it.key }.toSet(), modelCats)
        assertFalse(pipe.categories.any { it.name == "餐饮" && it.type == BillType.EXPENSE })
        assertFalse(pipe.categories.any { it.name == "饮料" && it.parentName == "餐饮" })
        assertTrue(pipe.categories.any { it.name == "餐饮" && it.type == BillType.INCOME })
        assertTrue(pipe.categories.any { it.name == "餐补" })
        assertTrue(pipe.categories.any { it.name == "餐饮券" })
        assertFalse(model.orphanCategories.any { it.item.name == "孤儿二级" })
        assertTrue(model.orphanCategories.none { it.item.name == "孤儿二级" })
        assertFalse(pipe.accounts.any { it.name == "旧卡" })
        assertTrue(pipe.accounts.any { it.name == "微信" })
        assertEquals(pipe.removedCategories.size + pipe.removedAccounts.size, model.removedCount)
        assertEquals(1, model.iconAdjustedCount)

        val modelCatsRemainingCount = model.expenseGroups.sumOf { 1 + it.children.size } +
            model.incomeGroups.sumOf { 1 + it.children.size } + model.orphanCategories.size
        assertEquals(pipe.categories.size, modelCatsRemainingCount)

        val missingKeptNames = model.expenseGroups.flatMap { it.children.map { c -> c.item } + it.root.item }
            .filter { it.parentName == null }.map { it.name }
        assertTrue(missingKeptNames.contains("其它"))

        val emptyModel1 = SyncReviewLogic.build(existing, emptyList(), emptyList(), cats, emptyList(), emptyList())
        val emptyModel2 = SyncReviewLogic.build(existing, emptyList(), emptyList(), cats, emptyList(), emptyList(), edits = ReviewCategoryEdits())
        assertEquals(emptyModel1, emptyModel2)
    }

    @Test
    fun deletingOrphanClearsOrphanWarning() {
        val staged = listOf(cat("孤儿二级", "不存在的父级"))
        val before = SyncReviewLogic.build(emptyList(), emptyList(), emptyList(), staged, emptyList(), emptyList())
        assertEquals(1, before.orphanCategories.size)
        val after = SyncReviewLogic.build(
            emptyList(), emptyList(), emptyList(), staged, emptyList(), emptyList(),
            edits = ReviewCategoryEdits(deletedCategoryKeys = setOf(staged.first().key)),
        )
        assertTrue(after.orphanCategories.isEmpty())
        assertFalse(after.needsConfirmation)
    }

    @Test
    fun batchIconMatchSkipsLockedAndCountsAccurately() {
        val entries = listOf(
            IconIndexEntry(group = "餐饮", name = "饮料", imageFile = "ic_yinliao.png"),
            IconIndexEntry(group = "餐饮", name = "三餐", imageFile = "ic_sancan.png"),
        )
        val items = listOf(
            cat("饮料", "餐饮"),
            cat("未定义奇怪分类"),
            cat("三餐", "餐饮", override = "asset:custom_lock.png"),
        )
        val plan = planCategoryIconOverrides(items, entries)
        assertEquals(1, plan.matchedCount)
        assertEquals(1, plan.skippedCustomCount)
        assertEquals(1, plan.unmatchedCount)
        assertEquals(mapOf(items[0].key to "asset:ic_yinliao.png"), plan.overrides)

        val missingAssetPlan = planCategoryIconOverrides(items, entries, availableImageFiles = setOf("other.png"))
        assertEquals(0, missingAssetPlan.matchedCount)
        assertEquals(2, missingAssetPlan.unmatchedCount)
        assertEquals(1, missingAssetPlan.skippedCustomCount)

        val accPlan = planAccountIconOverrides(
            listOf(AccountItem("招行信用卡", iconOverride = "asset:locked.png"), AccountItem("微信零钱"), AccountItem("奇怪钱包")),
            accountEntries = listOf(IconIndexEntry(group = "电子钱包", name = "微信零钱", imageFile = "asset_wx.png")),
            bankEntries = listOf(IconIndexEntry(group = "银行", name = "招商银行", imageFile = "ic_zs.png")),
        )
        assertEquals(1, accPlan.matchedCount)
        assertEquals(1, accPlan.skippedCustomCount)
        assertEquals(1, accPlan.unmatchedCount)
    }

    @Test
    fun ruleReferencesUseExactNamesAndTypes() {
        val r1 = RuleItem("r1", "外卖红包", BillType.EXPENSE, categoryName = "餐饮", subCategoryName = "")
        val r2 = RuleItem("r2", "奶茶", BillType.EXPENSE, categoryName = "餐饮", subCategoryName = "饮料")
        val r3 = RuleItem("r3", "餐饮券", BillType.EXPENSE, categoryName = "餐饮券", subCategoryName = "")
        val r4 = RuleItem("r4", "餐补", BillType.INCOME, categoryName = "餐饮", subCategoryName = "")
        val r5 = RuleItem("r5", "饭", BillType.EXPENSE, categoryName = "外卖", subCategoryName = "饮料")
        val allRules = listOf(r1, r2, r3, r4, r5)

        val root = cat("餐饮")
        val sub = cat("饮料", "餐饮")
        val otherSub = cat("饮料", "外卖")
        val cats = listOf(root, sub, otherSub, cat("餐饮券"))

        val rootRemoved = expandDeletedCategories(cats, setOf(root.key))
        assertEquals(setOf("r1", "r2"), rulesReferencingCategories(allRules, rootRemoved).map { it.id }.toSet())

        assertFalse(ruleReferencesCategory(r5, sub))
        assertEquals(setOf("r2"), rulesReferencingCategories(allRules, listOf(sub)).map { it.id }.toSet())
        assertEquals(setOf("r5"), rulesReferencingCategories(allRules, listOf(otherSub)).map { it.id }.toSet())
        assertEquals(setOf("r3"), rulesReferencingCategories(allRules, listOf(cat("餐饮券"))).map { it.id }.toSet())

        val accRules = listOf(
            RuleItem("a1", "微信", accountName = "招商银行"),
            RuleItem("a2", "微信", accountName = "招商"),
            RuleItem("a3", "微信", accountName = "招商银行信用卡"),
        )
        assertEquals(setOf("a1"), rulesReferencingAccounts(accRules, setOf("招商银行")).map { it.id }.toSet())
        assertTrue(relatedRuleIdsForRemoval(allRules + accRules, listOf(root), listOf(AccountItem("招商银行"))).containsAll(setOf("r1", "r2", "a1")))
    }

    @Test
    fun planLibraryClearMatrixCoversScopesBooksAndRules() {
        val cats = listOf(cat("餐饮"), cat("饮料", "餐饮"), cat("工资", type = BillType.INCOME))
        val accs = listOf(AccountItem("微信"), AccountItem("招行"))
        val books = listOf(BookItem("日常"), BookItem("旅行"))
        val rules = listOf(
            RuleItem("r_exp", "奶茶", BillType.EXPENSE, categoryName = "餐饮"),
            RuleItem("r_inc", "工资", BillType.INCOME, categoryName = "工资"),
            RuleItem("r_acc", "转账", accountName = "微信"),
        )

        for (tab in LocalLibraryTab.entries) {
            val p = planLibraryClear(tab, ClearLibraryScope.CURRENT_SEGMENT, clearBooks = true, deleteRelatedRules = false, cats, accs, books, rules)
            assertEquals(books, p.remainingBooks)
            assertEquals(rules, p.remainingRules)
            when (tab) {
                LocalLibraryTab.EXPENSE -> {
                    assertTrue(p.remainingCategories.none { it.type == BillType.EXPENSE })
                    assertEquals(1, p.remainingCategories.count { it.type == BillType.INCOME })
                    assertEquals(accs, p.remainingAccounts)
                    assertTrue(p.relatedRuleIds.contains("r_exp") && !p.relatedRuleIds.contains("r_inc"))
                }
                LocalLibraryTab.INCOME -> {
                    assertTrue(p.remainingCategories.none { it.type == BillType.INCOME })
                    assertEquals(2, p.remainingCategories.count { it.type == BillType.EXPENSE })
                    assertEquals(accs, p.remainingAccounts)
                    assertTrue(p.relatedRuleIds.contains("r_inc"))
                }
                LocalLibraryTab.ACCOUNT -> {
                    assertEquals(cats, p.remainingCategories)
                    assertTrue(p.remainingAccounts.isEmpty())
                    assertTrue(p.relatedRuleIds.contains("r_acc") && !p.relatedRuleIds.contains("r_exp"))
                }
            }
            val pRules = planLibraryClear(tab, ClearLibraryScope.CURRENT_SEGMENT, clearBooks = false, deleteRelatedRules = true, cats, accs, books, rules)
            assertEquals(pRules.remainingRules.map { it.id }.toSet(), rules.map { it.id }.toSet() - p.relatedRuleIds)
            assertEquals(books, pRules.remainingBooks)
        }

        val allKeepBooks = planLibraryClear(LocalLibraryTab.EXPENSE, ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS, clearBooks = false, deleteRelatedRules = false, cats, accs, books, rules)
        assertTrue(allKeepBooks.remainingCategories.isEmpty() && allKeepBooks.remainingAccounts.isEmpty())
        assertEquals(books, allKeepBooks.remainingBooks)
        assertEquals(rules, allKeepBooks.remainingRules)

        val allClearBooksAndRules = planLibraryClear(LocalLibraryTab.ACCOUNT, ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS, clearBooks = true, deleteRelatedRules = true, cats, accs, books, rules)
        assertTrue(allClearBooksAndRules.remainingCategories.isEmpty())
        assertTrue(allClearBooksAndRules.remainingAccounts.isEmpty())
        assertTrue(allClearBooksAndRules.remainingBooks.isEmpty())
        assertEquals(rules.map { it.id }.toSet() - allClearBooksAndRules.removedRuleIds, allClearBooksAndRules.remainingRules.map { it.id }.toSet())
    }

    @Test
    fun iconPickerGroupingAndCrossGroupSearch() {
        val entries = listOf(
            IconIndexEntry(group = "收入", name = "工资", imageFile = "a1.png"),
            IconIndexEntry(group = "餐饮", name = "饮料", imageFile = "b1.png"),
            IconIndexEntry(group = "餐饮", name = "奶茶", imageFile = "b2.png", name2 = "Milk Tea"),
            IconIndexEntry(group = "购物", name = "超市", imageFile = "c1.png"),
            IconIndexEntry(group = "收入", name = "兼职", imageFile = "a2.png"),
        )
        val groups = categoryIconPickerGroups(entries)
        assertEquals(listOf("收入", "餐饮", "购物"), groups.map { it.label })
        assertEquals(3, groups.size)
        val cur = groups[1]
        assertEquals(cur.entries, iconEntriesForSelection(cur, groups, ""))

        val hit = iconEntriesForSelection(cur, groups, "MILK")
        assertEquals(listOf("b2.png"), hit.map { it.imageFile })
        val hit2 = iconEntriesForSelection(cur, groups, "工资")
        assertEquals(listOf("a1.png"), hit2.map { it.imageFile })
        assertEquals(0, iconEntriesForSelection(cur, groups, "不存在xyz").size)
        assertEquals(1, initialGroupIndexForEntry(groups, "b1.png"))

        val accGroups = accountIconPickerGroups(
            listOf(IconIndexEntry(group = "卡", name = "银行卡", imageFile = "t1.png")),
            listOf(
                IconIndexEntry(group = "银行", name = "招商银行", imageFile = "bk1.png"),
                IconIndexEntry(group = "数字货币", name = "BTC", imageFile = "coin1.png", type = "coin"),
            ),
        )
        assertEquals(listOf("账户类型", "银行 Logo"), accGroups.map { it.label })
        assertEquals(listOf("bk1.png"), accGroups[1].entries.map { it.imageFile })
    }
}
