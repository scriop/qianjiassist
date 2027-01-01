package com.qianjiassistant.app.core

enum class SyncReviewStatus(val badge: String?, val label: String) {
    UNCHANGED(null, "未变"),
    ADDED("新", "新增"),
    CHANGED("改", "更新"),
    MISSING_KEPT("保留", "未返回保留"),
}

data class CategoryReviewItem(
    val item: CategoryItem,
    val oldItem: CategoryItem?,
    val status: SyncReviewStatus,
    val iconSourceLabel: String,
) {
    val key: String get() = item.key
}

data class CategoryReviewGroup(
    val root: CategoryReviewItem,
    val children: List<CategoryReviewItem>,
) {
    val childChanged: Boolean
        get() = children.any {
            it.status == SyncReviewStatus.ADDED || it.status == SyncReviewStatus.CHANGED
        }
}

data class AccountReviewItem(
    val item: AccountItem,
    val oldItem: AccountItem?,
    val status: SyncReviewStatus,
    val iconSourceLabel: String,
) {
    val key: String get() = item.key
}

data class AccountReviewGroup(
    val typeLabel: String,
    val items: List<AccountReviewItem>,
)

data class BookReviewItem(
    val item: BookItem,
    val oldItem: BookItem?,
    val status: SyncReviewStatus,
) {
    val key: String get() = item.key
}

data class SyncReviewModel(
    val partial: Boolean,
    val partialFailureDetails: List<String>,
    val statusMessage: String,
    val stagedCategoryCount: Int,
    val stagedAccountCount: Int,
    val expenseGroups: List<CategoryReviewGroup>,
    val incomeGroups: List<CategoryReviewGroup>,
    val orphanCategories: List<CategoryReviewItem>,
    val accountGroups: List<AccountReviewGroup>,
    val missingKeptAccounts: List<AccountReviewItem>,
    val activeBooks: List<BookReviewItem>,
    val missingKeptBooks: List<BookReviewItem>,
    val addedCount: Int,
    val changedCount: Int,
    val missingKeptCount: Int,
    val unchangedCount: Int,
    val removedCategories: List<CategoryItem> = emptyList(),
    val removedAccounts: List<AccountItem> = emptyList(),
    val removedCount: Int = 0,
    val iconAdjustedCount: Int = 0,
) {
    val needsConfirmation: Boolean get() = partial || orphanCategories.isNotEmpty()
}

enum class SyncEntryDestination {
    NONE,
    REVIEW_PAGE,
    SYNC_WIZARD_SHEET,
}

data class SyncNavigationDecision(
    val destination: SyncEntryDestination,
    val lastAutoHandledId: Long,
)

object SyncReviewLogic {
    const val ICON_SOURCE_CAPTURED = "钱迹截图图标"
    const val ICON_SOURCE_LOCAL = "本地匹配图标"
    const val ICON_SOURCE_ASSET = "内置图标库"
    const val ICON_SOURCE_FILE = "自定义图片"

    fun iconSourceLabel(iconFileName: String?, iconOverride: String? = null): String =
        when (parseIconOverride(iconOverride)) {
            is IconOverrideRef.Asset -> ICON_SOURCE_ASSET
            is IconOverrideRef.LocalFile -> ICON_SOURCE_FILE
            null -> if (!iconFileName.isNullOrBlank()) ICON_SOURCE_CAPTURED else ICON_SOURCE_LOCAL
        }

    fun canApplyReview(partial: Boolean, hasOrphans: Boolean, confirmed: Boolean): Boolean =
        confirmed || (!partial && !hasOrphans)

    fun findOrphansIn(categories: List<CategoryItem>): List<CategoryItem> {
        val rootNamesByType = mutableMapOf<BillType, MutableSet<String>>()
        for (c in categories) {
            if (c.parentName.isNullOrBlank()) {
                rootNamesByType.getOrPut(c.type) { mutableSetOf() }.add(c.name)
            }
        }
        return categories.filter { c ->
            val p = c.parentName
            !p.isNullOrBlank() && p !in rootNamesByType[c.type].orEmpty()
        }
    }

    fun findOrphans(existingCategories: List<CategoryItem>, stagedCategories: List<CategoryItem>): List<CategoryItem> =
        findOrphansIn(SyncMergeRules.mergeCategories(existingCategories, stagedCategories))

    fun build(
        existingCategories: List<CategoryItem>,
        existingAccounts: List<AccountItem>,
        existingBooks: List<BookItem>,
        stagedCategories: List<CategoryItem>,
        stagedAccounts: List<AccountItem>,
        stagedBooks: List<BookItem>,
        partial: Boolean = false,
        partialFailureDetails: List<String> = emptyList(),
        statusMessage: String = "",
        edits: ReviewCategoryEdits = ReviewCategoryEdits(),
    ): SyncReviewModel {
        val result = mergeWithReviewEdits(
            existingCategories = existingCategories,
            existingAccounts = existingAccounts,
            existingBooks = existingBooks,
            stagedCategories = stagedCategories,
            stagedAccounts = stagedAccounts,
            stagedBooks = stagedBooks,
            edits = edits,
        )
        val mergedCategories = result.categories
        val mergedAccounts = result.accounts

        val stagedCatKeys = stagedCategories.map { it.key }.toSet()
        val existingCatMap = existingCategories.associateBy { it.key }
        val catReviewByKey = LinkedHashMap<String, CategoryReviewItem>()
        for (m in mergedCategories) {
            val old = existingCatMap[m.key]
            val status = when {
                m.key !in stagedCatKeys -> SyncReviewStatus.MISSING_KEPT
                old == null -> SyncReviewStatus.ADDED
                m.iconKey != old.iconKey || m.iconFileName != old.iconFileName || m.iconOverride != old.iconOverride -> SyncReviewStatus.CHANGED
                else -> SyncReviewStatus.UNCHANGED
            }
            catReviewByKey[m.key] = CategoryReviewItem(m, old, status, iconSourceLabel(m.iconFileName, m.iconOverride))
        }

        val rootNamesByType = mutableMapOf<BillType, MutableSet<String>>()
        for (c in mergedCategories) {
            if (c.parentName.isNullOrBlank()) {
                rootNamesByType.getOrPut(c.type) { mutableSetOf() }.add(c.name)
            }
        }

        fun groupsFor(type: BillType): List<CategoryReviewGroup> =
            mergedCategories.filter { it.type == type && it.parentName.isNullOrBlank() }.map { root ->
                val children = mergedCategories
                    .filter { it.type == type && it.parentName == root.name }
                    .map { catReviewByKey.getValue(it.key) }
                CategoryReviewGroup(catReviewByKey.getValue(root.key), children)
            }

        val orphans = findOrphansIn(mergedCategories).map { catReviewByKey.getValue(it.key) }

        val stagedAccKeys = stagedAccounts.map { it.key }.toSet()
        val existingAccMap = existingAccounts.associateBy { it.key }
        val allAccountReviews = mergedAccounts.map { m ->
            val old = existingAccMap[m.key]
            val status = when {
                m.key !in stagedAccKeys -> SyncReviewStatus.MISSING_KEPT
                old == null -> SyncReviewStatus.ADDED
                m != old -> SyncReviewStatus.CHANGED
                else -> SyncReviewStatus.UNCHANGED
            }
            AccountReviewItem(m, old, status, iconSourceLabel(m.iconFileName, m.iconOverride))
        }
        val activeAccountReviews = allAccountReviews.filter { it.status != SyncReviewStatus.MISSING_KEPT }
        val missingAccReviews = allAccountReviews.filter { it.status == SyncReviewStatus.MISSING_KEPT }
        val groupedAccounts = LinkedHashMap<String, MutableList<AccountReviewItem>>()
        for (r in activeAccountReviews) {
            groupedAccounts.getOrPut(r.item.typeLabel.orEmpty()) { mutableListOf() }.add(r)
        }
        val accountGroups = groupedAccounts.map { (typeLabel, items) ->
            AccountReviewGroup(typeLabel = typeLabel.ifBlank { "未分组账户" }, items = items)
        }

        val stagedBookKeys = stagedBooks.map { it.key }.toSet()
        val existingBookMap = existingBooks.associateBy { it.key }
        val allBookReviews = result.books.map { m ->
            val old = existingBookMap[m.key]
            val status = when {
                m.key !in stagedBookKeys -> SyncReviewStatus.MISSING_KEPT
                old == null -> SyncReviewStatus.ADDED
                m != old -> SyncReviewStatus.CHANGED
                else -> SyncReviewStatus.UNCHANGED
            }
            BookReviewItem(m, old, status)
        }

        val allCatReviews = catReviewByKey.values.toList()
        val allStatuses = allCatReviews.map { it.status } + allAccountReviews.map { it.status }

        return SyncReviewModel(
            partial = partial,
            partialFailureDetails = partialFailureDetails.toList(),
            statusMessage = statusMessage,
            stagedCategoryCount = stagedCategories.size,
            stagedAccountCount = stagedAccounts.size,
            expenseGroups = groupsFor(BillType.EXPENSE),
            incomeGroups = groupsFor(BillType.INCOME),
            orphanCategories = orphans,
            accountGroups = accountGroups,
            missingKeptAccounts = missingAccReviews,
            activeBooks = allBookReviews.filter { it.status != SyncReviewStatus.MISSING_KEPT },
            missingKeptBooks = allBookReviews.filter { it.status == SyncReviewStatus.MISSING_KEPT },
            addedCount = allStatuses.count { it == SyncReviewStatus.ADDED },
            changedCount = allStatuses.count { it == SyncReviewStatus.CHANGED },
            missingKeptCount = allStatuses.count { it == SyncReviewStatus.MISSING_KEPT },
            unchangedCount = allStatuses.count { it == SyncReviewStatus.UNCHANGED },
            removedCategories = result.removedCategories,
            removedAccounts = result.removedAccounts,
            removedCount = result.removedCategories.size + result.removedAccounts.size,
            iconAdjustedCount = result.iconAdjustedCount,
        )
    }

    fun groupsForType(model: SyncReviewModel, type: BillType): List<CategoryReviewGroup> =
        if (type == BillType.EXPENSE) model.expenseGroups else model.incomeGroups

    fun orphansForType(model: SyncReviewModel, type: BillType): List<CategoryReviewItem> =
        model.orphanCategories.filter { it.item.type == type }

    fun visibleCategoryGroups(
        groups: List<CategoryReviewGroup>,
        filterOnlyChanges: Boolean,
    ): List<CategoryReviewGroup> {
        if (!filterOnlyChanges) return groups
        return groups.mapNotNull { g ->
            val filteredChildren = g.children.filter { it.status != SyncReviewStatus.UNCHANGED }
            if (g.root.status != SyncReviewStatus.UNCHANGED || filteredChildren.isNotEmpty()) {
                g.copy(children = filteredChildren)
            } else {
                null
            }
        }
    }

    fun defaultExpandedRootKey(visibleGroups: List<CategoryReviewGroup>): String? =
        visibleGroups.maxByOrNull { g ->
            g.children.count {
                it.status == SyncReviewStatus.ADDED || it.status == SyncReviewStatus.CHANGED
            }
        }?.root?.key

    fun resolveExpandedRootKey(
        currentKey: String?,
        visibleGroups: List<CategoryReviewGroup>,
    ): String? {
        if (currentKey != null && visibleGroups.any { it.root.key == currentKey }) return currentKey
        return defaultExpandedRootKey(visibleGroups)
    }

    fun visibleAccountGroups(
        model: SyncReviewModel,
        filterOnlyChanges: Boolean,
    ): List<AccountReviewGroup> {
        if (!filterOnlyChanges) return model.accountGroups
        return model.accountGroups.mapNotNull { g ->
            val filtered = g.items.filter { it.status != SyncReviewStatus.UNCHANGED }
            if (filtered.isEmpty()) null else g.copy(items = filtered)
        }
    }

    fun visibleActiveBooks(
        model: SyncReviewModel,
        filterOnlyChanges: Boolean,
    ): List<BookReviewItem> =
        if (filterOnlyChanges) model.activeBooks.filter { it.status != SyncReviewStatus.UNCHANGED } else model.activeBooks

    fun decideSyncNavigation(
        isPreview: Boolean,
        previewSessionId: Long,
        lastAutoHandledId: Long,
        openSyncRequest: Boolean,
    ): SyncNavigationDecision {
        if (openSyncRequest) {
            return if (isPreview) {
                SyncNavigationDecision(SyncEntryDestination.REVIEW_PAGE, previewSessionId)
            } else {
                SyncNavigationDecision(SyncEntryDestination.SYNC_WIZARD_SHEET, lastAutoHandledId)
            }
        }
        if (isPreview && previewSessionId != 0L && previewSessionId != lastAutoHandledId) {
            return SyncNavigationDecision(SyncEntryDestination.REVIEW_PAGE, previewSessionId)
        }
        return SyncNavigationDecision(SyncEntryDestination.NONE, lastAutoHandledId)
    }
}
