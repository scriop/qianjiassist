package com.qianjiassistant.app.core.sync

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.SyncDiff
import com.qianjiassistant.app.core.SyncSession
import java.security.MessageDigest

enum class AutoSyncState {
    IDLE, EXPENSE_PARENTS, EXPENSE_CHILDREN, INCOME_PARENTS, INCOME_CHILDREN, BOOKS, ACCOUNTS, PREVIEW, APPLY, CANCEL
}

val AutoSyncState.labelZh: String
    get() = when (this) {
        AutoSyncState.IDLE -> "空闲"
        AutoSyncState.EXPENSE_PARENTS -> "遍历支出一级分类"
        AutoSyncState.EXPENSE_CHILDREN -> "采集支出二级分类"
        AutoSyncState.INCOME_PARENTS -> "遍历收入一级分类"
        AutoSyncState.INCOME_CHILDREN -> "采集收入二级分类"
        AutoSyncState.BOOKS -> "采集记账账本"
        AutoSyncState.ACCOUNTS -> "遍历资产账户"
        AutoSyncState.PREVIEW -> "等待预览确认"
        AutoSyncState.APPLY -> "已应用"
        AutoSyncState.CANCEL -> "已取消"
    }

data class SyncTarget(
    val label: String,
    val viewId: String,
    val l: Int,
    val t: Int,
    val r: Int,
    val b: Int,
) {
    val cx: Int get() = (l + r) / 2
    val cy: Int get() = (t + b) / 2

    companion object {
        fun from(n: NodeSnapshot) = SyncTarget(n.label, n.viewId, n.left, n.top, n.right, n.bottom)
    }
}

data class IconCropReq(
    val itemKey: String,
    val isCategory: Boolean,
    val l: Int,
    val t: Int,
    val r: Int,
    val b: Int,
    val fileName: String,
)

data class SyncObservation(
    val packageName: String,
    val root: NodeSnapshot?,
    val timestampMs: Long,
    val screenW: Int,
    val screenH: Int,
    val iconCaptureAttempted: Boolean = false,
    val iconBatchToken: Long = -1L,
    val iconResults: Map<String, String> = emptyMap(),
    val commandOk: Boolean = true,
    val activityClassName: String? = null,
)

sealed class SyncCommand {
    data object LaunchQianji : SyncCommand()
    data object LaunchMainActivityDirect : SyncCommand()
    data class OpenUri(val uri: String) : SyncCommand()
    data class OpenCategoryDirectActivity(val componentClass: String) : SyncCommand()
    data class ClickNode(val target: SyncTarget, val forceGesture: Boolean = false) : SyncCommand()
    data class ClickParentRow(val target: SyncTarget) : SyncCommand()
    data class ClickByViewId(val viewIdSuffix: String, val labelHint: String = "") : SyncCommand()
    data class ClickExactLabel(val label: String, val topBarOnly: Boolean = false) : SyncCommand()
    data object ScrollForward : SyncCommand()
    data object ScrollBackward : SyncCommand()
    data object PressBack : SyncCommand()
    data class CaptureIcons(val requests: List<IconCropReq>, val batchToken: Long) : SyncCommand()
    data class EnterPreview(val partial: Boolean, val message: String) : SyncCommand()
    data object CancelSync : SyncCommand()
}

data class AutoSyncConfig(
    val maxSteps: Int = 600,
    val maxItems: Int = 800,
    val maxConsecutiveNoChange: Int = 3,
    val maxNavAttempts: Int = 12,
    val maxDurationMs: Long = 480_000L,
    val maxParentScrolls: Int = 40,
    val maxIconBatches: Int = 90,
    val targetPackage: String = "com.mutangtech.qianji",
    val childExpandTimeoutMs: Long = 8_000L,
    val childStableTicksRequired: Int = 2,
    val childMinSettleMs: Long = 500L,
    val childMinEmptyStableTicks: Int = 3,
    val maxParentLocateScrolls: Int = 10,
    val maxChildReadScrolls: Int = 10,
    val expandClickSettleMs: Long = 360L,
    val categoryNoNewScreensToStop: Int = 2,
    val maxExpenseCategoryScreens: Int = 14,
    val maxIncomeCategoryScreens: Int = 10,
)

class AutoSyncMachine(private val config: AutoSyncConfig = AutoSyncConfig()) {

    private var session: SyncSession? = null
    private val catNav = QianjiNavPlanner(config.targetPackage)
    private val bookNav = QianjiNavPlanner(config.targetPackage)
    private val accountNav = QianjiNavPlanner(config.targetPackage)

    var state: AutoSyncState = AutoSyncState.IDLE
        private set
    var billType: BillType? = null
        private set
    var currentParent: String? = null
        private set
    var pageDigest: String = ""
        private set
    private val _processedKeys = LinkedHashSet<String>()
    private val processedParentIds = HashSet<String>()
    private val seenParentRowKeys = HashMap<Int, MutableSet<String>>()
    private val seenParentLabels = HashMap<Int, MutableSet<String>>()
    private val _partialFailures = ArrayList<String>()
    val partialFailures: List<String> get() = synchronized(_partialFailures) { _partialFailures.toList() }
    val processedKeys: Set<String> get() = synchronized(_processedKeys) { _processedKeys.toSet() }
    var consecutiveNoChange: Int = 0
        private set
    var totalSteps: Int = 0
        private set
    var iconCaptured: Boolean = false
        private set
    var partial: Boolean = false
        private set
    var statusMessage: String = ""
        private set
    var isStopRequested: Boolean = false
        private set
    var diff: SyncDiff? = null
        private set
    var skippedAlreadyExpandedCount: Int = 0
        private set
    var mergedBooks: List<BookItem> = emptyList()
        private set
    var defaultBookFromSync: String? = null
        private set

    private var captureIcons: Boolean = true
    private var hadIncompletePhase = false
    private var startTimeMs = 0L
    private var launchGraceUntilMs = 0L
    private var lastForeignLaunchAtMs = 0L
    private var enteredQianjiOnce = false
    private var currentParentRowKey: String? = null
    private var expandClickedAtMs: Long = 0L
    private var topBackRemaining: Int = 0
    private var categoryTabTopReady: Boolean = false
    private var unchangedScreenCount: Int = 0
    private var lastScreenEndStagedCount: Int = -1
    private var lastCategoryScrollMs: Long = -10_000L
    private var editBackCount: Int = 0
    private var sawAnyParentOnTab: Boolean = false
    private val countedExpandedRows = HashSet<String>()
    private val expandFirstClickAtMap = HashMap<String, Long>()
    private val expandAttemptCounts = HashMap<String, Int>()
    private var parentScrollCount = 0
    private var accountScrollCount = 0
    private var lastAccountDigest: String? = null
    private var bookStableTicks = 0
    private var bookScrollCount = 0
    private var lastBookDigest: String? = null
    private var preBookScrollDigest: String? = null
    private val iconAttemptedKeys = HashSet<String>()
    private var pendingIconBatchToken: Long = 0L
    private var iconBatchSeq: Long = 1L
    private var pendingIconIsCategory: Map<String, Boolean> = emptyMap()
    private var iconWaitTicks = 0
    private var previewCommandSent = false

    val isActive: Boolean get() = state != AutoSyncState.IDLE &&
        state != AutoSyncState.PREVIEW &&
        state != AutoSyncState.APPLY &&
        state != AutoSyncState.CANCEL

    val stagedCategoryCount: Int get() = session?.stagedCategoryCount ?: 0
    fun stagedCategoriesSnapshot(): List<CategoryItem> = session?.stagedCategoriesSnapshot().orEmpty()
    fun stagedAccountsSnapshot(): List<AccountItem> = session?.stagedAccountsSnapshot().orEmpty()
    fun stagedBooksSnapshot(): List<BookItem> = session?.stagedBooksSnapshot().orEmpty()

    fun orphanCategoriesSnapshot(): List<CategoryItem> {
        val s = session ?: return emptyList()
        return com.qianjiassistant.app.core.SyncReviewLogic.findOrphans(s.existingCategories, s.stagedCategoriesSnapshot())
    }
    val stagedAccountCount: Int get() = session?.stagedAccountCount ?: 0
    val stagedBookCount: Int get() = session?.stagedBookCount ?: 0

    val overlayStageLabel: String
        get() = when (state) {
            AutoSyncState.EXPENSE_PARENTS, AutoSyncState.EXPENSE_CHILDREN -> "支出分类"
            AutoSyncState.INCOME_PARENTS, AutoSyncState.INCOME_CHILDREN -> "收入分类"
            AutoSyncState.BOOKS -> "账本"
            AutoSyncState.ACCOUNTS -> "账户"
            AutoSyncState.PREVIEW -> "同步预览"
            else -> state.labelZh
        }

    val overlayProgressText: String
        get() {
            val isExpense = when (state) {
                AutoSyncState.EXPENSE_PARENTS, AutoSyncState.EXPENSE_CHILDREN -> true
                else -> false
            }
            val code = (if (isExpense) BillType.EXPENSE else BillType.INCOME).code
            val done = processedParentIds.count { it.startsWith("$code|") }
            val seen = seenParentRowKeys[code]?.size ?: 0
            val typedStaged = if (state == AutoSyncState.EXPENSE_CHILDREN || state == AutoSyncState.INCOME_CHILDREN) {
                val targetType = if (isExpense) BillType.EXPENSE else BillType.INCOME
                session?.stagedCategoriesSnapshot()?.count { it.type == targetType } ?: 0
            } else 0
            return SyncOverlayAvoidance.overlayProgressLabel(
                state = state,
                doneParents = done,
                seenParents = seen,
                typedStagedCategories = typedStaged,
                stagedBookCount = stagedBookCount,
                stagedAccountCount = stagedAccountCount,
                totalSteps = totalSteps,
            )
        }

    fun start(
        existingCategories: List<CategoryItem>,
        existingAccounts: List<AccountItem>,
        captureIcons: Boolean = true,
        existingBooks: List<BookItem> = emptyList(),
    ): Boolean {
        if (isActive) return false
        val s = SyncSession(existingCategories, existingAccounts, existingBooks)
        s.start()
        session = s
        state = AutoSyncState.EXPENSE_PARENTS
        billType = BillType.EXPENSE
        currentParent = null
        currentParentRowKey = null
        pageDigest = ""
        _processedKeys.clear()
        processedParentIds.clear()
        seenParentRowKeys.clear()
        seenParentLabels.clear()
        synchronized(_partialFailures) { _partialFailures.clear() }
        resetExpandTracking(clearAll = true)
        consecutiveNoChange = 0
        totalSteps = 0
        iconCaptured = false
        partial = false
        statusMessage = "自动遍历已启动"
        isStopRequested = false
        diff = null
        skippedAlreadyExpandedCount = 0
        mergedBooks = emptyList()
        defaultBookFromSync = null
        hadIncompletePhase = false
        startTimeMs = 0L
        launchGraceUntilMs = 0L
        lastForeignLaunchAtMs = 0L
        enteredQianjiOnce = false
        parentScrollCount = 0
        accountScrollCount = 0
        lastAccountDigest = null
        bookStableTicks = 0
        preBookScrollDigest = null
        bookScrollCount = 0
        lastBookDigest = null
        iconAttemptedKeys.clear()
        pendingIconBatchToken = 0L
        pendingIconIsCategory = emptyMap()
        iconWaitTicks = 0
        previewCommandSent = false
        this.captureIcons = captureIcons
        catNav.reset(QianjiNavTarget.EXPENSE_CATEGORIES)
        return true
    }

    fun requestStop() {
        if (!isActive || isStopRequested) return
        isStopRequested = true
        finishToPreview(partialForced = true, message = "用户手动停止")
    }

    fun cancel(): Boolean {
        if (state == AutoSyncState.APPLY) return false
        session?.cancel()
        state = AutoSyncState.CANCEL
        statusMessage = "已取消同步，原有分类与账户未修改"
        return true
    }

    fun applySync(confirmPartial: Boolean = false): Pair<List<CategoryItem>, List<AccountItem>>? {
        if (state != AutoSyncState.PREVIEW) return null
        if (partial && !confirmPartial) return null
        val s = session ?: return null
        val merged = s.confirmMerge() ?: return null
        mergedBooks = s.lastMergedBooks
        defaultBookFromSync = s.defaultBookFromStaged()
        state = AutoSyncState.APPLY
        statusMessage = "已应用同步（缺失项保留）"
        return merged
    }

    fun completeAppliedReview(books: List<BookItem>, defaultBook: String?) {
        if (state != AutoSyncState.PREVIEW) return
        session?.stopCollecting()
        mergedBooks = books
        defaultBookFromSync = defaultBook
        state = AutoSyncState.APPLY
        statusMessage = "已应用同步（缺失项保留）"
    }

    fun resetToIdle() {
        session?.cancel()
        session = null
        state = AutoSyncState.IDLE
        billType = null
        currentParent = null
        currentParentRowKey = null
        pageDigest = ""
        _processedKeys.clear()
        processedParentIds.clear()
        seenParentRowKeys.clear()
        seenParentLabels.clear()
        synchronized(_partialFailures) { _partialFailures.clear() }
        resetExpandTracking(clearAll = true)
        parentScrollCount = 0
        consecutiveNoChange = 0
        partial = false
        diff = null
        pendingIconBatchToken = 0L
        previewCommandSent = false
        isStopRequested = false
    }

    private fun resetExpandTracking(clearAll: Boolean) {
        expandClickedAtMs = 0L
        currentParentRowKey = null
        expandFirstClickAtMap.clear()
        expandAttemptCounts.clear()
        topBackRemaining = 3
        categoryTabTopReady = false
        unchangedScreenCount = 0
        lastScreenEndStagedCount = -1
        lastCategoryScrollMs = -10_000L
        editBackCount = 0
        sawAnyParentOnTab = false
        if (clearAll) countedExpandedRows.clear()
    }

    fun step(obs: SyncObservation): List<SyncCommand> {
        if (pendingIconBatchToken != 0L && obs.iconCaptureAttempted) {
            applyIconResults(obs.iconResults)
        }
        if (state == AutoSyncState.PREVIEW) {
            if (previewCommandSent) return emptyList()
            previewCommandSent = true
            return listOf(SyncCommand.EnterPreview(partial, statusMessage))
        }
        if (!isActive) return emptyList()
        if (isStopRequested) {
            finishToPreview(partialForced = true, message = statusMessage.ifBlank { "用户手动停止" })
            previewCommandSent = true
            return listOf(SyncCommand.EnterPreview(true, statusMessage))
        }

        if (startTimeMs == 0L) startTimeMs = obs.timestampMs
        val s = session ?: return listOf(SyncCommand.CancelSync)

        if (pendingIconBatchToken != 0L) {
            iconWaitTicks++
            if (iconWaitTicks < 5) return emptyList()
            pendingIconBatchToken = 0L
            pendingIconIsCategory = emptyMap()
        }

        totalSteps++
        if (obs.timestampMs - startTimeMs > config.maxDurationMs) {
            hadIncompletePhase = true
            finishToPreview(true, "达到最长同步时长，已安全停止")
            return emptyList()
        }
        if (totalSteps >= config.maxSteps) {
            hadIncompletePhase = true
            finishToPreview(true, "达到最大步骤数上限，已安全停止")
            return emptyList()
        }
        if (s.stagedCategoryCount + s.stagedAccountCount + s.stagedBookCount >= config.maxItems) {
            hadIncompletePhase = true
            finishToPreview(true, "达到最大采集项目上限，已安全停止")
            return emptyList()
        }

        if (obs.packageName != config.targetPackage) {
            if (!enteredQianjiOnce) {
                if (launchGraceUntilMs == 0L) launchGraceUntilMs = obs.timestampMs + 15_000L
                if (obs.timestampMs < launchGraceUntilMs) {
                    if (obs.timestampMs - lastForeignLaunchAtMs >= 2500L) {
                        lastForeignLaunchAtMs = obs.timestampMs
                        statusMessage = "正在通过钱迹接口直接打开记账页"
                        return listOf(SyncCommand.OpenUri(QianjiConst.ADDBILL_SCHEME))
                    }
                    return emptyList()
                }
            }
            hadIncompletePhase = true
            finishToPreview(true, "已切换到其他应用（${obs.packageName}），同步安全终止")
            return emptyList()
        }
        enteredQianjiOnce = true

        val root = obs.root ?: run {
            if (totalSteps > 6) {
                hadIncompletePhase = true
                finishToPreview(true, "无法读取钱迹页面节点，已安全终止")
            }
            return emptyList()
        }
        if (root.flatten().any { it.isPassword }) {
            hadIncompletePhase = true
            finishToPreview(true, "检测到密码安全输入页，已安全终止")
            return emptyList()
        }

        val page = QianjiPageClassifier.classify(obs, obs.screenH)
        if (page == QianjiPageType.POPUP_DIALOG) {
            hadIncompletePhase = true
            finishToPreview(true, "出现未知弹窗，已安全终止（未点击弹窗按钮）")
            return emptyList()
        }
        if (obs.activityClassName?.endsWith("category.submit.SubmitCateAct") == true) {
            editBackCount++
            recordPartialFailure("同步中误入钱迹编辑分类/选图标页（SubmitCateAct），已执行安全返回（未点击保存）")
            if (editBackCount > 4) {
                finishToPreview(partialForced = true, message = "编辑分类页未退出，已停止同步保护数据")
                return emptyList()
            }
            statusMessage = "误入分类编辑页，执行全局返回（不点击保存）"
            return listOf(SyncCommand.PressBack)
        }
        editBackCount = 0

        pageDigest = digestOf(root.allTexts())
        statusMessage = statusMessage

        return when (state) {
            AutoSyncState.EXPENSE_PARENTS, AutoSyncState.INCOME_PARENTS, AutoSyncState.EXPENSE_CHILDREN, AutoSyncState.INCOME_CHILDREN ->
                stepCategories(obs, root, page)
            AutoSyncState.BOOKS -> stepBooks(obs, root)
            AutoSyncState.ACCOUNTS -> stepAccounts(obs, root)
            else -> emptyList()
        }
    }

    private fun isIncomeState(): Boolean = state == AutoSyncState.INCOME_PARENTS || state == AutoSyncState.INCOME_CHILDREN

    private fun parentIdentityKey(type: BillType, rowKey: String): String = "${type.code}|$rowKey"

    private fun markParentProcessed(type: BillType, rowKey: String) {
        processedParentIds.add(parentIdentityKey(type, rowKey))
    }

    private fun recordPartialFailure(reason: String) {
        hadIncompletePhase = true
        partial = true
        synchronized(_partialFailures) {
            if (_partialFailures.size < 200 && reason !in _partialFailures) _partialFailures.add(reason)
        }
    }

    private fun finishCurrentCategoryTab(type: BillType) {
        consecutiveNoChange = 0
        parentScrollCount = 0
        currentParent = null
        resetExpandTracking(clearAll = false)
        if (type == BillType.EXPENSE) {
            state = AutoSyncState.INCOME_PARENTS
            billType = BillType.INCOME
            catNav.reset(QianjiNavTarget.INCOME_CATEGORIES)
            statusMessage = "支出分类遍历结束，切换收入页签" + if (partial) "（含部分失败记录）" else ""
        } else {
            state = AutoSyncState.BOOKS
            billType = null
            bookNav.reset(QianjiNavTarget.BOOKS)
            statusMessage = "收入分类遍历结束，准备采集账本" + if (partial) "（含部分失败记录）" else ""
        }
    }

    private fun buildCategoryIconReqs(
        type: BillType,
        row: ParentCategoryRow,
        children: List<CategoryItem>,
    ): List<IconCropReq> = buildList {
        val pKey = CategoryItem(id = "", name = row.label, type = type).key
        row.iconBox?.let { b ->
            if ((b.r - b.l) in 12..200 && (b.b - b.t) in 12..200) {
                add(IconCropReq(pKey, true, b.l, b.t, b.r, b.b, iconFileName(pKey)))
            }
        }
        for (c in children) {
            val box = row.childIconBoxes[c.name] ?: continue
            if ((box.r - box.l) in 12..200 && (box.b - box.t) in 12..200) {
                add(IconCropReq(c.key, true, box.l, box.t, box.r, box.b, iconFileName(c.key)))
            }
        }
    }

    private fun currentTabStagedCount(s: SyncSession, type: BillType): Int =
        s.stagedCategoriesSnapshot().count { it.type == type }

    private fun stepCategories(obs: SyncObservation, root: NodeSnapshot, page: QianjiPageType): List<SyncCommand> {
        val isInParentsState = state == AutoSyncState.EXPENSE_PARENTS || state == AutoSyncState.INCOME_PARENTS
        val type = if (isIncomeState()) BillType.INCOME else BillType.EXPENSE
        billType = type
        val parentsStateForType = if (type == BillType.EXPENSE) AutoSyncState.EXPENSE_PARENTS else AutoSyncState.INCOME_PARENTS
        val childrenStateForType = if (type == BillType.EXPENSE) AutoSyncState.EXPENSE_CHILDREN else AutoSyncState.INCOME_CHILDREN

        if (page != QianjiPageType.CATEGORY_MANAGE) {
            if (!isInParentsState) {
                state = parentsStateForType
                currentParent = null
                currentParentRowKey = null
            }
            return handleNavStep(catNav.step(obs))
        }

        val tabStep = catNav.step(obs)
        if (tabStep !is QianjiNavStep.Arrived) {
            if (!isInParentsState) {
                state = parentsStateForType
                currentParent = null
                currentParentRowKey = null
            }
            return handleNavStep(tabStep)
        }

        val s = session ?: return listOf(SyncCommand.CancelSync)
        if (!categoryTabTopReady) {
            if (topBackRemaining < 3 && !obs.commandOk) topBackRemaining = 0
            if (topBackRemaining > 0) {
                topBackRemaining--
                statusMessage = "${if (type == BillType.EXPENSE) "支出" else "收入"}分类列表回顶对齐…"
                lastCategoryScrollMs = obs.timestampMs
                return listOf(SyncCommand.ScrollBackward)
            }
            categoryTabTopReady = true
        }

        val (parents, visibleItems) = QianjiExtractors.extractCategories(root, type, obs.screenH, obs.screenW)
        if (visibleItems.isNotEmpty()) {
            s.offerCategories(visibleItems)
            for (it in visibleItems) _processedKeys.add(it.key)
        }
        val stagedAfterOffer = currentTabStagedCount(s, type)
        seenParentRowKeys.getOrPut(type.code) { HashSet() }.addAll(parents.map { it.rowKey })
        seenParentLabels.getOrPut(type.code) { HashSet() }.addAll(parents.map { it.label })
        if (parents.isNotEmpty()) sawAnyParentOnTab = true

        if (state == childrenStateForType) {
            val elapsed = obs.timestampMs - expandClickedAtMs
            if (elapsed < config.expandClickSettleMs) {
                statusMessage = "已点击「${currentParent.orEmpty()}」展开箭头，等待二级区域生成…"
                return emptyList()
            }
            state = parentsStateForType
            currentParent = null
            currentParentRowKey = null
        }

        var deferredWaiting = false
        for (row in parents) {
            val idKey = parentIdentityKey(type, row.rowKey)
            if (idKey in processedParentIds) continue
            when {
                row.alreadyExpanded -> {
                    markParentProcessed(type, row.rowKey)
                    if (countedExpandedRows.add(idKey)) skippedAlreadyExpandedCount++
                    continue
                }
                !row.canExpandSubcategories -> {
                    val rb = row.rowBox
                    val fullyVisibleForChildless = rb == null ||
                        (rb.t >= row.listTop + 5 && rb.b <= (obs.screenH * 0.86).toInt())
                    if (fullyVisibleForChildless) markParentProcessed(type, row.rowKey)
                    continue
                }
                else -> {
                    val rb = row.rowBox ?: continue
                    if (rb.r - rb.l < obs.screenW * 0.5f) continue
                    val tCy = (row.titleNode.top + row.titleNode.bottom) / 2
                    if (tCy !in (obs.screenH * 0.08).toInt()..(obs.screenH * 0.86).toInt()) continue
                    val firstClickAt = expandFirstClickAtMap[row.rowKey]
                    val attempts = expandAttemptCounts[row.rowKey] ?: 0
                    if (firstClickAt != null) {
                        val waitedMs = obs.timestampMs - firstClickAt
                        if (waitedMs < config.childExpandTimeoutMs) {
                            deferredWaiting = true
                            continue
                        }
                        if (attempts < 2) {
                            expandClickedAtMs = obs.timestampMs
                            expandAttemptCounts[row.rowKey] = attempts + 1
                            expandFirstClickAtMap[row.rowKey] = obs.timestampMs
                            currentParent = row.label
                            currentParentRowKey = row.rowKey
                            state = childrenStateForType
                            statusMessage = "「${row.label}」首次展开超时，最后重试一次行展开"
                            return listOf(SyncCommand.ClickParentRow(SyncTarget(row.label, "", rb.l, rb.t, rb.r, rb.b)))
                        }
                        recordPartialFailure("「${row.label}」展开失败（尝试 ${attempts} 次仍未生成二级列表）")
                        markParentProcessed(type, row.rowKey)
                        continue
                    }
                    if (obs.timestampMs - lastCategoryScrollMs < config.expandClickSettleMs) {
                        statusMessage = "列表滚动稳定后再展开「${row.label}」"
                        return emptyList()
                    }
                    expandFirstClickAtMap[row.rowKey] = obs.timestampMs
                    expandAttemptCounts[row.rowKey] = attempts + 1
                    expandClickedAtMs = obs.timestampMs
                    currentParent = row.label
                    currentParentRowKey = row.rowKey
                    state = childrenStateForType
                    statusMessage = "展开一级分类「${row.label}」的二级分类"
                    return listOf(SyncCommand.ClickParentRow(SyncTarget(row.label, "", rb.l, rb.t, rb.r, rb.b)))
                }
            }
        }

        if (deferredWaiting) {
            statusMessage = "等待已点击父分类的二级内容加载完成…"
            return emptyList()
        }

        if (!sawAnyParentOnTab || (parents.isEmpty() && stagedAfterOffer == 0)) {
            unchangedScreenCount++
            if (unchangedScreenCount >= 6) {
                recordPartialFailure("${if (type == BillType.EXPENSE) "支出" else "收入"}分类列表为空或加载超时")
                finishCurrentCategoryTab(type)
            } else {
                statusMessage = "等待分类列表加载一级分类…"
            }
            return emptyList()
        }

        if (lastScreenEndStagedCount >= 0 && stagedAfterOffer <= lastScreenEndStagedCount) {
            unchangedScreenCount++
        } else {
            unchangedScreenCount = 0
        }

        val iconCmd = maybeIconBatch(parents.flatMap { row -> buildCategoryIconReqs(type, row, row.children) })
        if (iconCmd != null) return listOf(iconCmd)

        val maxScreens = if (type == BillType.EXPENSE) config.maxExpenseCategoryScreens else config.maxIncomeCategoryScreens
        if (unchangedScreenCount >= config.categoryNoNewScreensToStop) {
            finishCurrentCategoryTab(type)
            return emptyList()
        }
        if (parentScrollCount >= maxScreens) {
            recordPartialFailure("${if (type == BillType.EXPENSE) "支出" else "收入"}分类列表达到最大屏数上限仍未确认到底")
            finishCurrentCategoryTab(type)
            return emptyList()
        }
        lastScreenEndStagedCount = stagedAfterOffer
        parentScrollCount++
        lastCategoryScrollMs = obs.timestampMs
        statusMessage = "已采集${if (type == BillType.EXPENSE) "支出" else "收入"}分类 $stagedAfterOffer 项，向下滚动分类列表"
        return listOf(SyncCommand.ScrollForward)
    }

    private fun stepBooks(obs: SyncObservation, root: NodeSnapshot): List<SyncCommand> {
        val navStep = bookNav.step(obs)
        when (navStep) {
            is QianjiNavStep.Run -> {
                statusMessage = navStep.note
                return navStep.commands
            }
            is QianjiNavStep.Failed -> {
                hadIncompletePhase = true
                goToAccountsPhase("账本采集未完成（${navStep.reason}），进入资产账户")
                return emptyList()
            }
            QianjiNavStep.Arrived -> {
                // Arrived on book page; read real book items.
            }
        }

        val books = QianjiExtractors.extractBooks(root, obs.screenW)
        if (books.isNotEmpty()) {
            session?.offerBooks(books)
            for (b in books) _processedKeys.add("book|" + b.key)
        }

        val bDigest = digestOf(books.map { "${it.name}|${it.isDefault}" })
        if (books.isEmpty()) {
            bookStableTicks++
            if (bookStableTicks < 4) return emptyList()
            // Book page confirmed but no book names read: do not fabricate; move on with partial notice.
            hadIncompletePhase = true
            goToAccountsPhase("未读取到账本名称，保留本地已有默认配置")
            return emptyList()
        }

        // Short book list fully visible -> no unnecessary scrolling; 3 stable observations confirm complete.
        if (books.size < 8) {
            if (bDigest == lastBookDigest) bookStableTicks++ else bookStableTicks = 0
            lastBookDigest = bDigest
            if (bookStableTicks >= 2) {
                goToAccountsPhase("账本采集完成（${books.size} 个），进入资产管理")
                return emptyList()
            }
            statusMessage = "正在核对账本与默认选中状态"
            return emptyList()
        }

        // Long book list: scroll with consecutive unchanged digest termination.
        if (preBookScrollDigest != null) {
            if (preBookScrollDigest == bDigest) consecutiveNoChange++ else consecutiveNoChange = 0
            preBookScrollDigest = null
            if (consecutiveNoChange >= config.maxConsecutiveNoChange || bookScrollCount >= config.maxParentScrolls) {
                consecutiveNoChange = 0
                preBookScrollDigest = null
                goToAccountsPhase("账本列表遍历完成，进入资产管理")
                return emptyList()
            }
        }
        preBookScrollDigest = bDigest
        bookScrollCount++
        statusMessage = "向下滚动账本列表以读取全部账本"
        return listOf(SyncCommand.ScrollForward)
    }

    private fun goToAccountsPhase(note: String) {
        consecutiveNoChange = 0
        preBookScrollDigest = null
        lastBookDigest = null
        statusMessage = note
        state = AutoSyncState.ACCOUNTS
        billType = null
        currentParent = null
        accountNav.reset(QianjiNavTarget.ACCOUNTS)
        accountScrollCount = 0
        lastAccountDigest = null
    }

    private fun stepAccounts(obs: SyncObservation, root: NodeSnapshot): List<SyncCommand> {
        val navStep = accountNav.step(obs)
        when (navStep) {
            is QianjiNavStep.Run -> {
                statusMessage = navStep.note
                return navStep.commands
            }
            is QianjiNavStep.Failed -> {
                hadIncompletePhase = true
                finishToPreview(partialForced = true, message = "资产账户未完整采集（${navStep.reason}）")
                return emptyList()
            }
            QianjiNavStep.Arrived -> Unit
        }

        val res = QianjiExtractors.extractAssets(root, obs.screenW)
        if (res.accounts.isNotEmpty()) {
            session?.offerAccounts(res.accounts)
            for (a in res.accounts) _processedKeys.add("acc|" + a.key)
        }

        // Only expand explicitly collapsed group headers (never click individual account rows).
        val nextGroup = res.collapsedGroupTargets.firstOrNull { "g|" + it.label !in _processedKeys }
        if (nextGroup != null) {
            _processedKeys.add("g|" + nextGroup.label)
            statusMessage = "展开折叠的账户分组「${nextGroup.label}」"
            return listOf(SyncCommand.ClickNode(nextGroup))
        }

        maybeIconBatch(
            res.accounts.mapNotNull { acc ->
                res.iconBoxes[acc.key]?.let { b ->
                    IconCropReq(acc.key, false, b.l, b.t, b.r, b.b, iconFileName(acc.key))
                }
            },
        )?.let { return listOf(it) }

        val aDigest = digestOf(res.accounts.map { it.name })
        if (lastAccountDigest != null) {
            if (aDigest == lastAccountDigest) consecutiveNoChange++ else consecutiveNoChange = 0
            lastAccountDigest = null
        }
        if (consecutiveNoChange >= config.maxConsecutiveNoChange || accountScrollCount >= config.maxParentScrolls) {
            consecutiveNoChange = 0
            lastAccountDigest = null
            val partialResult = hadIncompletePhase || res.accounts.isEmpty()
            if (partialResult) hadIncompletePhase = true
            finishToPreview(
                partialForced = partialResult,
                message = if (partialResult) "同步结束（部分阶段结果不完整）" else "分类、账本与资产账户遍历完成，请核对后确认",
            )
            return emptyList()
        }
        accountScrollCount++
        lastAccountDigest = aDigest
        statusMessage = "向下滚动资产账户列表"
        return listOf(SyncCommand.ScrollForward)
    }

    private fun handleNavStep(step: QianjiNavStep): List<SyncCommand> {
        return when (step) {
            is QianjiNavStep.Run -> {
                statusMessage = step.note
                step.commands
            }
            QianjiNavStep.Arrived -> emptyList()
            is QianjiNavStep.Failed -> {
                hadIncompletePhase = true
                finishToPreview(partialForced = true, message = "同步导航中止：${step.reason}")
                emptyList()
            }
        }
    }

    private fun applyIconResults(results: Map<String, String>) {
        val catMap = HashMap<String, String>()
        val accMap = HashMap<String, String>()
        for ((rawKey, file) in results) {
            if (pendingIconIsCategory[rawKey] == false) accMap[rawKey] = file else catMap[rawKey] = file
        }
        if (catMap.isNotEmpty()) session?.attachCategoryIcons(catMap)
        if (accMap.isNotEmpty()) session?.attachAccountIcons(accMap)
        if (results.isNotEmpty()) iconCaptured = true
        if (state == AutoSyncState.PREVIEW) diff = session?.diff()
        pendingIconBatchToken = 0L
        pendingIconIsCategory = emptyMap()
        iconWaitTicks = 0
    }

    private fun maybeIconBatch(reqs: List<IconCropReq>): SyncCommand? {
        if (!captureIcons) return null
        if (pendingIconBatchToken != 0L) return null
        if (iconBatchSeq.toInt() > config.maxIconBatches) return null
        val fresh = ArrayList<IconCropReq>()
        val flags = LinkedHashMap<String, Boolean>()
        for (r in reqs) {
            val cleanKey = if (r.isCategory) r.itemKey.removePrefix("cat:") else r.itemKey.removePrefix("acc:")
            if (cleanKey in iconAttemptedKeys) continue
            if (r.r - r.l !in 12..200 || r.b - r.t !in 12..200) continue
            fresh.add(r.copy(itemKey = cleanKey))
            flags[cleanKey] = r.isCategory
            if (fresh.size >= 20) break
        }
        if (fresh.isEmpty()) return null
        iconAttemptedKeys.addAll(fresh.map { it.itemKey })
        val token = iconBatchSeq++
        pendingIconBatchToken = token
        pendingIconIsCategory = flags
        return SyncCommand.CaptureIcons(fresh, token)
    }

    private fun iconFileName(itemKey: String): String = "icon_${Integer.toHexString(itemKey.hashCode())}.png"

    private fun finishToPreview(partialForced: Boolean, message: String) {
        if (partialForced) {
            partial = true
            hadIncompletePhase = true
        }
        if (hadIncompletePhase || partialFailures.isNotEmpty()) partial = true
        session?.stopCollecting()
        diff = session?.diff()
        state = AutoSyncState.PREVIEW
        previewCommandSent = false
        val failureNote = if (partialFailures.isNotEmpty()) "，${partialFailures.size} 项部分失败已记录" else ""
        val suffix = if (partial) "（部分结果$failureNote，默认不应用）" else ""
        statusMessage = message.removeSuffix("（部分结果，默认不应用）") + suffix
    }

    private fun digestOf(parts: List<String>): String {
        val raw = parts.joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(12)
    }
}
