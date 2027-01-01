package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.SyncEntryDestination
import com.qianjiassistant.app.core.SyncMergeRules
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.core.SyncReviewStatus
import com.qianjiassistant.app.core.SyncSession
import com.qianjiassistant.app.core.sync.AutoSyncMachine
import com.qianjiassistant.app.service.AutoSyncUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncReviewLogicTest {
    private fun cat(name: String, parent: String? = null, type: BillType = BillType.EXPENSE, iconKey: String = "other", iconFile: String? = null) =
        CategoryItem(id = "id_${type.code}_${parent.orEmpty()}_$name", name = name, parentName = parent, type = type, iconKey = iconKey, iconFileName = iconFile)

    private fun baseExistingCats() = listOf(
        cat("餐饮", iconKey = "food"),
        cat("三餐", parent = "餐饮", iconKey = "food"),
        cat("饮料", parent = "餐饮", iconKey = "old_drink"),
        cat("旧菜", parent = "餐饮", iconKey = "old_dish"),
        cat("住房", iconKey = "home"),
        cat("旧一级", iconKey = "old_root"),
        cat("旧留", parent = "旧一级", iconKey = "old_child"),
        cat("购物", iconKey = "shop"),
        cat("玩具", parent = "购物"),
        cat("工资", type = BillType.INCOME, iconKey = "income"),
        cat("奖金", parent = "工资", type = BillType.INCOME, iconKey = "gift"),
    )

    private fun baseStagedCats() = listOf(
        cat("餐饮", iconKey = "food"),
        cat("三餐", parent = "餐饮", iconKey = "food"),
        cat("饮料", parent = "餐饮", iconKey = "new_drink"),
        cat("咖啡", parent = "餐饮", iconKey = "food"),
        cat("住房", iconKey = "home"),
        cat("玩具改名", parent = "购物"),
        cat("采错父级子类", parent = "未采集到的父类名"),
        cat("工资", type = BillType.INCOME, iconKey = "income"),
        cat("绩效", parent = "工资", type = BillType.INCOME, iconKey = "gift"),
    )

    private fun existingAccs() = listOf(
        AccountItem("招行信用卡(8461)", typeLabel = "信用卡", iconKey = "card"),
        AccountItem("微信零钱", typeLabel = "电子钱包", iconKey = "wechat"),
        AccountItem("旧储蓄卡", typeLabel = null, iconKey = "card"),
        AccountItem("中信信用卡", typeLabel = "信用卡", iconKey = "card"),
    )

    private fun stagedAccs() = listOf(
        AccountItem("招行信用卡(8461)", typeLabel = "信用卡", iconKey = "card", iconFileName = "bank_new.png"),
        AccountItem("微信零钱", typeLabel = "电子钱包", iconKey = "wechat"),
        AccountItem("支付宝余额", typeLabel = "电子钱包", iconKey = "alipay", iconFileName = "ali_new.png"),
    )

    private fun buildModel(
        existingCats: List<CategoryItem> = baseExistingCats(),
        stagedCats: List<CategoryItem> = baseStagedCats(),
        existingAccs: List<AccountItem> = existingAccs(),
        stagedAccs: List<AccountItem> = stagedAccs(),
        existingBooks: List<BookItem> = listOf(BookItem("日常账本", true), BookItem("旧旅行账本", false)),
        stagedBooks: List<BookItem> = listOf(BookItem("日常账本", false), BookItem("家庭账本", false)),
        partial: Boolean = false,
    ) = SyncReviewLogic.build(
        existingCategories = existingCats,
        existingAccounts = existingAccs,
        existingBooks = existingBooks,
        stagedCategories = stagedCats,
        stagedAccounts = stagedAccs,
        stagedBooks = stagedBooks,
        partial = partial,
        partialFailureDetails = listOf("工资：二级加载超时"),
        statusMessage = if (partial) "手动停止" else "完成",
    )

    private fun allModelCatItems(model: com.qianjiassistant.app.core.SyncReviewModel) =
        (model.expenseGroups + model.incomeGroups).flatMap { listOf(it.root) + it.children } + model.orphanCategories

    @Test
    fun mergeOrderPutsQianjiReturnedItemsInStagedOrderAndAppendsMissingKept() {
        val existing = listOf(cat("本地B"), cat("钱迹A"), cat("本地C缺"), cat("钱迹D"))
        val staged = listOf(cat("钱迹D"), cat("钱迹A"))
        val merged = SyncMergeRules.mergeCategories(existing, staged)
        assertEquals(listOf("钱迹D", "钱迹A", "本地B", "本地C缺"), merged.map { it.name })
    }

    @Test
    fun previewIsPureAndMatchesEquivalentConfirmMergeForAllLists() {
        val existingCats = baseExistingCats()
        val stagedCats = baseStagedCats()
        val exAcc = existingAccs()
        val stAcc = stagedAccs()
        val exBooks = listOf(BookItem("日常账本", true), BookItem("旧旅行账本"))
        val stBooks = listOf(BookItem("日常账本", false), BookItem("家庭账本"))

        val session = SyncSession(existingCats, exAcc, exBooks)
        session.start()
        session.offerCategories(stagedCats)
        session.offerAccounts(stAcc)
        session.offerBooks(stBooks)

        val model = SyncReviewLogic.build(
            existingCategories = existingCats,
            existingAccounts = exAcc,
            existingBooks = exBooks,
            stagedCategories = session.stagedCategoriesSnapshot(),
            stagedAccounts = session.stagedAccountsSnapshot(),
            stagedBooks = session.stagedBooksSnapshot(),
        )
        assertTrue("preview build must not mutate collecting session", session.isCollecting)
        assertTrue("preview build must not write lastMergedBooks", session.lastMergedBooks.isEmpty())

        val mergedPair = session.confirmMerge()!!
        val modelCats = allModelCatItems(model).map { it.item }
        val modelAccs = (model.accountGroups.flatMap { it.items } + model.missingKeptAccounts).map { it.item }
        assertEquals(mergedPair.first.size, modelCats.size)
        assertEquals(mergedPair.first.associateBy { it.key }, modelCats.associateBy { it.key })
        assertEquals(mergedPair.second.size, modelAccs.size)
        assertEquals(mergedPair.second.associateBy { it.key }, modelAccs.associateBy { it.key })
        val allModelBooks = (model.activeBooks + model.missingKeptBooks).map { it.item }
        assertEquals(session.lastMergedBooks.size, allModelBooks.size)
        assertEquals(session.lastMergedBooks.associateBy { it.key }, allModelBooks.associateBy { it.key })
        assertTrue(modelCats.any { it.catename == "餐饮/::/饮料" })
    }

    @Test
    fun categoryStatusesKeysOnceAndMergeOrderAndOrphanRules() {
        val model = buildModel()
        val items = allModelCatItems(model)
        val mergedExpected = SyncMergeRules.mergeCategories(baseExistingCats(), baseStagedCats())

        assertEquals(mergedExpected.size, items.size)
        assertEquals(mergedExpected.size, items.map { it.key }.distinct().size)
        assertEquals(mergedExpected.map { it.key }.toSet(), items.map { it.key }.toSet())

        val expenseRootNames = model.expenseGroups.map { it.root.item.name }
        assertEquals(listOf("餐饮", "住房", "旧一级", "购物"), expenseRootNames.take(4))

        val cateringGroup = model.expenseGroups.first { it.root.item.name == "餐饮" }
        val oldDish = cateringGroup.children.first { it.item.name == "旧菜" }
        assertEquals(SyncReviewStatus.MISSING_KEPT, oldDish.status)
        val drink = cateringGroup.children.first { it.item.name == "饮料" }
        assertEquals(SyncReviewStatus.CHANGED, drink.status)
        val coffee = cateringGroup.children.first { it.item.name == "咖啡" }
        assertEquals(SyncReviewStatus.ADDED, coffee.status)

        // Rename/move is represented by ADDED new key + MISSING_KEPT old key, never claimed as rename.
        val toysRenamed = model.expenseGroups.flatMap { it.children }.first { it.item.name == "玩具改名" }
        assertEquals(SyncReviewStatus.ADDED, toysRenamed.status)
        val toysOld = model.expenseGroups.first { it.root.item.name == "购物" }.children.first { it.item.name == "玩具" }
        assertEquals(SyncReviewStatus.MISSING_KEPT, toysOld.status)

        assertEquals(1, model.orphanCategories.size)
        val orphan = model.orphanCategories.single()
        assertEquals("采错父级子类", orphan.item.name)
        assertEquals("未采集到的父类名", orphan.item.parentName)
        assertTrue(model.expenseGroups.none { g -> g.children.any { it.key == orphan.key } || g.root.key == orphan.key })
        assertTrue(model.needsConfirmation)
    }

    @Test
    fun childChangedFilterAndExpandedRootRules() {
        val model = buildModel()
        val catering = model.expenseGroups.first { it.root.item.name == "餐饮" }
        assertTrue(catering.childChanged)

        val oldRootGroup = model.expenseGroups.first { it.root.item.name == "旧一级" }
        assertFalse("kept-only children must not light dot", oldRootGroup.childChanged)
        assertEquals(SyncReviewStatus.MISSING_KEPT, oldRootGroup.children.single().status)

        val filtered = SyncReviewLogic.visibleCategoryGroups(model.expenseGroups, filterOnlyChanges = true)
        assertTrue(filtered.none { it.root.item.name == "住房" })
        assertTrue(filtered.any { it.root.item.name == "旧一级" })
        assertFalse(filtered.flatMap { it.children }.any { it.status == SyncReviewStatus.UNCHANGED })

        val unfiltered = SyncReviewLogic.visibleCategoryGroups(model.expenseGroups, filterOnlyChanges = false)
        assertEquals(model.expenseGroups, unfiltered)

        val defaultKey = SyncReviewLogic.defaultExpandedRootKey(model.expenseGroups)
        assertEquals(catering.root.key, defaultKey)

        val hiddenHousingKey = model.expenseGroups.first { it.root.item.name == "住房" }.root.key
        assertEquals(SyncReviewLogic.defaultExpandedRootKey(filtered), SyncReviewLogic.resolveExpandedRootKey(hiddenHousingKey, filtered))

        val manualKey = model.expenseGroups.first { it.root.item.name == "购物" }.root.key
        val keptManual = SyncReviewLogic.resolveExpandedRootKey(manualKey, model.expenseGroups)
        assertEquals(manualKey, keptManual)

        val filteredGroups = SyncReviewLogic.visibleCategoryGroups(model.expenseGroups, true)
        val visibleManual = if (filteredGroups.any { it.root.key == manualKey }) manualKey else null
        val resolved = SyncReviewLogic.resolveExpandedRootKey(manualKey, filteredGroups)
        assertEquals(visibleManual ?: SyncReviewLogic.defaultExpandedRootKey(filteredGroups), resolved)

        val restored = SyncReviewLogic.resolveExpandedRootKey(manualKey, unfiltered)
        assertEquals(manualKey, restored)
    }

    @Test
    fun iconBackfillUpdatesModelAndLabelsAndDefaultsAreEmpty() {
        val existing = listOf(cat("交通", iconKey = "car"))
        val session = SyncSession(existing, emptyList(), emptyList())
        session.start()
        session.offerCategories(listOf(cat("交通", iconKey = "car")))

        val before = SyncReviewLogic.build(existing, emptyList(), emptyList(), session.stagedCategoriesSnapshot(), emptyList(), emptyList())
        val beforeItem = before.expenseGroups.single().root
        assertEquals("本地匹配图标", beforeItem.iconSourceLabel)
        assertEquals(SyncReviewStatus.UNCHANGED, beforeItem.status)

        session.attachCategoryIcons(mapOf(beforeItem.key to "captured_traffic.png"))
        val after = SyncReviewLogic.build(existing, emptyList(), emptyList(), session.stagedCategoriesSnapshot(), emptyList(), emptyList())
        val afterItem = after.expenseGroups.single().root
        assertEquals("captured_traffic.png", afterItem.item.iconFileName)
        assertEquals("钱迹截图图标", afterItem.iconSourceLabel)
        assertEquals(SyncReviewStatus.CHANGED, afterItem.status)

        val defaultState = AutoSyncUiState()
        assertTrue(defaultState.stagedCategories.isEmpty())
        assertTrue(defaultState.stagedAccounts.isEmpty())
        assertTrue(defaultState.stagedBooks.isEmpty())
    }

    @Test
    fun machineSnapshotCopiesAndResetClearsSnapshots() {
        val machine = AutoSyncMachine()
        machine.start(listOf(cat("餐饮")), listOf(AccountItem("微信")), existingBooks = listOf(BookItem("日常账本")))
        assertFalse(machine.state.name == "PREVIEW")
        machine.stagedCategoriesSnapshot()
        assertEquals(0, machine.stagedAccountsSnapshot().size)

        val sessionCopyTest = SyncSession(emptyList(), listOf(AccountItem("A"), AccountItem("B")), listOf(BookItem("B1"), BookItem("B2")))
        sessionCopyTest.start()
        sessionCopyTest.offerAccounts(listOf(AccountItem("C"), AccountItem("D")))
        sessionCopyTest.offerBooks(listOf(BookItem("B3"), BookItem("B4")))
        val s1 = sessionCopyTest.stagedAccountsSnapshot()
        sessionCopyTest.offerAccounts(listOf(AccountItem("E")))
        val s2 = sessionCopyTest.stagedAccountsSnapshot()
        assertEquals(2, s1.size)
        assertEquals(3, s2.size)
        val b1 = sessionCopyTest.stagedBooksSnapshot()
        sessionCopyTest.offerBooks(listOf(BookItem("B5")))
        assertEquals(2, b1.size)
        assertEquals(3, sessionCopyTest.stagedBooksSnapshot().size)

        machine.requestStop()
        assertEquals(com.qianjiassistant.app.core.sync.AutoSyncState.PREVIEW, machine.state)
        machine.resetToIdle()
        assertTrue(machine.stagedCategoriesSnapshot().isEmpty())
        assertTrue(machine.stagedAccountsSnapshot().isEmpty())
        assertTrue(machine.stagedBooksSnapshot().isEmpty())
    }

    @Test
    fun accountsGroupingAndBooksBeyondTwentyNotTruncated() {
        val model = buildModel()
        assertEquals("信用卡", model.accountGroups[0].typeLabel)
        assertEquals("电子钱包", model.accountGroups[1].typeLabel)
        assertTrue(model.accountGroups.all { g -> g.items.none { it.status == SyncReviewStatus.MISSING_KEPT } })
        assertTrue(model.accountGroups.all { g -> g.items.none { it.item.name == "中信信用卡" || it.item.name == "旧储蓄卡" } })
        assertEquals(2, model.missingKeptAccounts.size)
        val activeAccKeys = model.accountGroups.flatMap { g -> g.items.map { it.key } }
        assertTrue(activeAccKeys.none { k -> model.missingKeptAccounts.any { it.key == k } })
        val totalAccKeys = activeAccKeys + model.missingKeptAccounts.map { it.key }
        assertEquals(totalAccKeys.size, totalAccKeys.distinct().size)

        val existingBooks = (1..25).map { BookItem("账本$it", isDefault = it == 5) }
        val stagedBooks = (1..22).map { BookItem("账本$it", isDefault = it == 7) } + listOf(BookItem("全新账本", false))
        val bookModel = buildModel(existingBooks = existingBooks, stagedBooks = stagedBooks)
        assertTrue(bookModel.activeBooks.size > 20)
        assertEquals(25 + 1 - 3, bookModel.activeBooks.size)
        assertEquals(3, bookModel.missingKeptBooks.size)
        val unchangedBook3 = bookModel.activeBooks.first { it.item.name == "账本3" }
        assertEquals(SyncReviewStatus.UNCHANGED, unchangedBook3.status)
        val defaultRemoved5 = bookModel.activeBooks.first { it.item.name == "账本5" }
        assertEquals(SyncReviewStatus.CHANGED, defaultRemoved5.status)
        assertFalse(defaultRemoved5.item.isDefault)
        val defaultChanged7 = bookModel.activeBooks.first { it.item.name == "账本7" }
        assertEquals(SyncReviewStatus.CHANGED, defaultChanged7.status)
        assertTrue(defaultChanged7.item.isDefault)
        assertEquals(SyncReviewStatus.ADDED, bookModel.activeBooks.first { it.item.name == "全新账本" }.status)
        assertTrue(bookModel.missingKeptBooks.all { it.status == SyncReviewStatus.MISSING_KEPT })
        val allBookKeys = (bookModel.activeBooks + bookModel.missingKeptBooks).map { it.key }
        assertEquals(allBookKeys.size, allBookKeys.distinct().size)
    }

    @Test
    fun applyGateLogicAndRejectedMachineKeepsPreviewUntouched() {
        assertTrue(SyncReviewLogic.canApplyReview(partial = false, hasOrphans = false, confirmed = false))
        assertFalse(SyncReviewLogic.canApplyReview(partial = true, hasOrphans = false, confirmed = false))
        assertTrue(SyncReviewLogic.canApplyReview(partial = true, hasOrphans = false, confirmed = true))
        assertFalse(SyncReviewLogic.canApplyReview(partial = false, hasOrphans = true, confirmed = false))
        assertTrue(SyncReviewLogic.canApplyReview(partial = false, hasOrphans = true, confirmed = true))
        assertFalse(SyncReviewLogic.canApplyReview(partial = true, hasOrphans = true, confirmed = false))

        val orphans = SyncReviewLogic.findOrphans(baseExistingCats(), baseStagedCats())
        assertEquals(1, orphans.size)
        assertFalse(SyncReviewLogic.canApplyReview(partial = false, hasOrphans = orphans.isNotEmpty(), confirmed = false))

        val session = SyncSession(baseExistingCats(), existingAccs(), emptyList())
        session.start()
        session.offerCategories(baseStagedCats())
        assertTrue(session.lastMergedBooks.isEmpty())
        val allowedByControllerGate = SyncReviewLogic.canApplyReview(
            partial = false,
            hasOrphans = SyncReviewLogic.findOrphans(session.existingCategories, session.stagedCategoriesSnapshot()).isNotEmpty(),
            confirmed = false,
        )
        assertFalse("controller gate rejects unconfirmed orphan preview before merge", allowedByControllerGate)
        assertTrue(session.lastMergedBooks.isEmpty())
    }

    @Test
    fun navigationDecisionIsOncePerPreviewIdAndRoutesSyncRequest() {
        val first = SyncReviewLogic.decideSyncNavigation(isPreview = true, previewSessionId = 101L, lastAutoHandledId = 0L, openSyncRequest = false)
        assertEquals(SyncEntryDestination.REVIEW_PAGE, first.destination)
        assertEquals(101L, first.lastAutoHandledId)

        val afterBack = SyncReviewLogic.decideSyncNavigation(isPreview = true, previewSessionId = 101L, lastAutoHandledId = first.lastAutoHandledId, openSyncRequest = false)
        assertEquals(SyncEntryDestination.NONE, afterBack.destination)
        assertEquals(101L, afterBack.lastAutoHandledId)

        val rotationAgain = SyncReviewLogic.decideSyncNavigation(true, 101L, afterBack.lastAutoHandledId, false)
        assertEquals(SyncEntryDestination.NONE, rotationAgain.destination)

        val newSession = SyncReviewLogic.decideSyncNavigation(true, 102L, afterBack.lastAutoHandledId, false)
        assertEquals(SyncEntryDestination.REVIEW_PAGE, newSession.destination)
        assertEquals(102L, newSession.lastAutoHandledId)

        val openReqPreview = SyncReviewLogic.decideSyncNavigation(true, 101L, 101L, openSyncRequest = true)
        assertEquals(SyncEntryDestination.REVIEW_PAGE, openReqPreview.destination)
        assertEquals(101L, openReqPreview.lastAutoHandledId)

        val openReqNotPreview = SyncReviewLogic.decideSyncNavigation(false, 0L, 101L, openSyncRequest = true)
        assertEquals(SyncEntryDestination.SYNC_WIZARD_SHEET, openReqNotPreview.destination)
        assertEquals(101L, openReqNotPreview.lastAutoHandledId)

        val notPreviewAuto = SyncReviewLogic.decideSyncNavigation(false, 0L, 0L, openSyncRequest = false)
        assertEquals(SyncEntryDestination.NONE, notPreviewAuto.destination)
        assertEquals(0L, notPreviewAuto.lastAutoHandledId)
    }
}
