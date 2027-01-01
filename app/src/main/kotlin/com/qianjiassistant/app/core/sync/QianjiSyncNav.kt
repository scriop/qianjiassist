package com.qianjiassistant.app.core.sync

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.IconMapping
import com.qianjiassistant.app.core.NodeSnapshot
import java.util.LinkedHashMap

enum class QianjiPageType {
    MAIN_HOME, MAIN_OTHER, DRAWER_OPEN, ASSET_PAGE, CATEGORY_MANAGE, ADD_BILL, BOOK_SELECTOR, BOOK_MANAGER, POPUP_DIALOG, UNKNOWN
}

object QianjiConst {
    const val PKG = "com.mutangtech.qianji"
    const val MAIN_COMPONENT = "com.mutangtech.qianji/.ui.main.MainActivity"
    const val MAIN_CLASS = "com.mutangtech.qianji.ui.main.MainActivity"
    const val CATEGORY_CLASS = "com.mutangtech.qianji.ui.category.manage.CategoryManageActivity"
    const val ADDBILL_SCHEME = "qianji://com.mutangtech.qianji/common/addbill"
    const val ID_ASSET_ENTRY = "action_asset_manage"
    const val ID_CATEGORY_ENTRY = "action_category_manage"
}

private fun idEnds(node: NodeSnapshot, suffix: String): Boolean =
    node.viewId.endsWith(suffix) || node.viewId == suffix

private fun labelOf(n: NodeSnapshot): String = n.label.trim()

private fun visibleOnScreen(n: NodeSnapshot, screenW: Int): Boolean =
    n.isVisibleToUser && n.right > n.left && n.left < screenW

object QianjiPageClassifier {
    fun classify(obs: SyncObservation, screenH: Int = 3200): QianjiPageType {
        val root = obs.root ?: return QianjiPageType.UNKNOWN
        val all = root.flatten().filter { !it.isPassword && it.isVisibleToUser }
        val ids = all.map { it.viewId }.filter { it.isNotEmpty() }.toSet()
        fun hasId(suffix: String) = ids.any { it.endsWith(suffix) }
        val texts = all.map { labelOf(it) }.filter { it.isNotEmpty() }.toSet()

        val hasSaveCalc = hasId("calculator_btn_save") || hasId("add_bill_input_money") ||
            ("点此输入备注..." in texts || "点此输入金额" in texts && "再记" in texts)
        if (hasSaveCalc) return QianjiPageType.ADD_BILL

        if (hasId("book_item_name")) {
            val isBookManage = hasId("book_item_select") || texts.contains("我的账本") ||
                obs.activityClassName?.endsWith("book.manager.BookManageAct") == true
            return if (isBookManage) QianjiPageType.BOOK_MANAGER else QianjiPageType.BOOK_SELECTOR
        }

        val isCatActivity = obs.activityClassName?.endsWith("category.manage.CategoryManageActivity") == true
        if (isCatActivity || hasId("manage_category_recyclerview")) return QianjiPageType.CATEGORY_MANAGE
        if (hasId("category_item_title") && !hasId("action_category_manage") && hasId("category_item_icon_view")) {
            return QianjiPageType.CATEGORY_MANAGE
        }

        if (hasId("asset_item_name") || hasId("asset_group_title")) {
            return QianjiPageType.ASSET_PAGE
        }

        if (hasId("user_center_multi_book") || hasId("main_drawer_layout")) return QianjiPageType.DRAWER_OPEN

        if (texts.contains("取消") && (texts.contains("确定") || texts.contains("删除"))) {
            return QianjiPageType.POPUP_DIALOG
        }

        if (hasId("main_view_pager_id") || hasId("main_recyclerview") || hasId("main_bill_root_layout")) {
            return if (hasId("main_bill_root_layout")) QianjiPageType.MAIN_HOME else QianjiPageType.MAIN_OTHER
        }
        return QianjiPageType.UNKNOWN
    }

    fun isTabSelected(root: NodeSnapshot, tabLabel: String, screenH: Int): Boolean {
        val tabs = root.flatten().filter {
            it.isVisibleToUser && it.label.trim() == tabLabel && (it.top + it.bottom) / 2 < screenH * 0.20
        }
        if (tabs.any { it.isSelected }) return true
        return false
    }
}

data class ParentCategoryRow(
    val label: String,
    val titleNode: NodeSnapshot,
    val arrowTarget: SyncTarget?,
    val alreadyExpanded: Boolean,
    val iconBox: IntBox?,
    val children: List<CategoryItem>,
    val childIconBoxes: Map<String, IntBox>,
    val rowKey: String = "",
    val hasArrowNode: Boolean = arrowTarget != null,
    val arrowCenterY: Int = -1,
    val subRvTop: Int = 0,
    val subRvBottom: Int = 0,
    val listTop: Int = 0,
    val listBottom: Int = 0,
    val hasSubBadge: Boolean = false,
    val iconChildImageCount: Int = -1,
    val canExpandSubcategories: Boolean = if (iconChildImageCount >= 1) hasSubBadge else hasArrowNode,
    val rowBox: IntBox? = null,
)

data class AccountReadResult(
    val accounts: List<AccountItem>,
    val iconBoxes: Map<String, IntBox>,
    val collapsedGroupTargets: List<SyncTarget>,
)

object QianjiExtractors {

    fun extractCategories(root: NodeSnapshot, type: BillType, screenH: Int, screenW: Int = 1440): Pair<List<ParentCategoryRow>, List<CategoryItem>> {
        val candidateRvs = root.flatten().filter { rv ->
            rv.isVisibleToUser && idEnds(rv, "manage_category_recyclerview") &&
                (rv.right - rv.left) > 20 && (rv.bottom - rv.top) > 20 &&
                rv.left < screenW - 40 && rv.right > 40
        }
        val rv = candidateRvs.minByOrNull { kotlin.math.abs((it.left + it.right) / 2 - screenW / 2) }
            ?: root.flatten().firstOrNull { it.isVisibleToUser && idEnds(it, "manage_category_recyclerview") }
        val listTop = if (rv != null) rv.top else 0
        val listBottom = if (rv != null) minOf(rv.bottom, (screenH * 0.93).toInt()) else screenH
        val readableBottom = (screenH * 0.90).toInt()
        val safeArrowTop = (listTop + 5).coerceAtLeast((screenH * 0.08).toInt())
        val safeArrowBottom = (screenH * 0.96).toInt()

        val parentOf = java.util.IdentityHashMap<NodeSnapshot, NodeSnapshot>()
        fun indexParents(node: NodeSnapshot) {
            for (c in node.children) {
                parentOf[c] = node
                indexParents(c)
            }
        }
        indexParents(root)

        fun horizontallyInScreen(n: NodeSnapshot): Boolean = n.left < screenW && n.right > 0

        val all = root.flatten().filter { !it.isPassword && horizontallyInScreen(it) }
        val rawTitles = all.filter {
            it.isVisibleToUser && idEnds(it, "category_item_title") && labelOf(it).isNotEmpty() &&
                it.bottom > 0 && it.top < screenH
        }.sortedWith(compareBy({ it.top }, { it.left }))
            .distinctBy { "${it.viewId}|${it.left},${it.top},${it.right},${it.bottom}|${labelOf(it)}" }

        val arrows = all.filter { it.isVisibleToUser && idEnds(it, "category_item_icon_collapse") }
        val subRvs = root.flatten().filter { idEnds(it, "category_item_sub_rv") && horizontallyInScreen(it) }
        val parentIcons = all.filter { it.isVisibleToUser && idEnds(it, "category_item_icon_view") }

        fun rowContainerFor(title: NodeSnapshot): NodeSnapshot? {
            if (rv == null) return null
            var cur: NodeSnapshot? = parentOf[title]
            var guard = 0
            while (cur != null && guard < 24) {
                if (parentOf[cur] === rv) return cur
                cur = parentOf[cur]
                guard++
            }
            return null
        }

        fun innerImageBox(container: NodeSnapshot): IntBox {
            val inner = container.flatten().filter { it !== container && (it.right - it.left) in 28..140 && (it.bottom - it.top) in 28..140 }
                .maxByOrNull { (it.right - it.left) * (it.bottom - it.top) }
            val chosen = inner ?: container
            return IntBox(chosen.left, chosen.top, chosen.right, chosen.bottom)
        }

        val parents = ArrayList<ParentCategoryRow>()
        val allItems = LinkedHashMap<String, CategoryItem>()
        val titles = rawTitles.filter { tNode ->
            val rn = rowContainerFor(tNode)
            if (rn != null) rn.bottom > listTop + 5 && rn.top < screenH - 20
            else tNode.bottom > listTop + 5 && tNode.top < screenH - 20
        }
        val labelOccurrences = HashMap<String, Int>()
        val usedRowNodes = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<NodeSnapshot, Boolean>())

        for ((idx, tNode) in titles.withIndex()) {
            val pLabel = labelOf(tNode)
            val rowNode = rowContainerFor(tNode)
            if (rowNode != null && rowNode in usedRowNodes) continue
            if (rowNode != null) usedRowNodes.add(rowNode)

            val occ = labelOccurrences.getOrDefault(pLabel, 0)
            labelOccurrences[pLabel] = occ + 1
            val rowKey = "${tNode.viewId.ifBlank { "title" }}|$pLabel|$occ"

            val nextTitleTop = if (idx + 1 < titles.size) titles[idx + 1].top else Int.MAX_VALUE
            val subRv = if (rowNode != null) {
                rowNode.flatten().firstOrNull { idEnds(it, "category_item_sub_rv") && horizontallyInScreen(it) }
            } else {
                subRvs.filter { it.top > tNode.top && it.top < nextTitleTop }.minByOrNull { it.top }
            }

            val tCy = (tNode.top + tNode.bottom) / 2
            val arrowNode = if (rowNode != null) {
                val rowArrows = rowNode.flatten().filter { it.isVisibleToUser && idEnds(it, "category_item_icon_collapse") && horizontallyInScreen(it) }
                rowArrows.firstOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - tCy) < 140 } ?: rowArrows.firstOrNull()
            } else {
                arrows.filter { kotlin.math.abs(((it.top + it.bottom) / 2) - tCy) < 110 }
                    .minByOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - tCy) }
            }
            val arrowCenterY = arrowNode?.let { (it.top + it.bottom) / 2 } ?: -1
            val arrowTarget = arrowNode?.takeIf {
                val cy = (it.top + it.bottom) / 2
                (it.right - it.left) > 0 && cy in safeArrowTop..safeArrowBottom
            }?.let { SyncTarget(it.label, it.viewId, it.left, it.top, it.right, it.bottom) }

            val kidsByKey = LinkedHashMap<String, CategoryItem>()
            val kidIcons = LinkedHashMap<String, IntBox>()
            if (subRv != null) {
                val cells = if (subRv.children.isNotEmpty()) subRv.children else emptyList()
                for (cell in cells) {
                    val inside = cell.flatten().filter { !it.isPassword && horizontallyInScreen(it) }
                    val textNode = inside.firstOrNull { it.viewId.endsWith(":id/text") || it.viewId.endsWith("/text") }
                        ?: inside.firstOrNull { labelOf(it).isNotEmpty() && !it.label.startsWith("添加") }
                    val childName = textNode?.let { labelOf(it) }.orEmpty().trim()
                    if (childName.isEmpty() || childName.startsWith("添加") || childName.startsWith("新增")) continue
                    if (textNode == null || textNode.bottom <= listTop || textNode.top >= readableBottom) continue
                    val item = CategoryItem(
                        id = "sync_${type.code}_${pLabel}_${childName}",
                        name = childName,
                        parentName = pLabel,
                        type = type,
                        iconKey = IconMapping.forName(childName, textNode.desc),
                        sourceSummary = "钱迹分类管理同步",
                    )
                    kidsByKey.putIfAbsent(item.key, item)
                    allItems.putIfAbsent(item.key, item)
                    val iconContainer = inside.firstOrNull {
                        (it.viewId.endsWith(":id/icon") || it.viewId.endsWith("/icon")) && (it.right - it.left) in 20..220
                    }
                    if (iconContainer != null) {
                        val box = innerImageBox(iconContainer)
                        if (box.cy in listTop..readableBottom + 80) kidIcons.putIfAbsent(childName, box)
                    }
                }
            }
            val kids = kidsByKey.values.toList()

            val pIconContainer = if (rowNode != null) {
                rowNode.flatten().firstOrNull { idEnds(it, "category_item_icon_view") }
            } else {
                parentIcons.filter {
                    kotlin.math.abs(((it.top + it.bottom) / 2) - tCy) < 90 && it.left <= tNode.left
                }.minByOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - tCy) }
            }
            val pIconBox = pIconContainer?.let { boxNode ->
                val b = if (rowNode != null) innerImageBox(boxNode) else IntBox(boxNode.left, boxNode.top, boxNode.right, boxNode.bottom)
                if (b.cy in listTop..readableBottom + 60) b else null
            }
            val innerImageCount = pIconContainer?.children?.count { c ->
                c.isVisibleToUser && c.className.contains("ImageView", ignoreCase = true) &&
                    (c.right - c.left) > 0 && (c.bottom - c.top) > 0
            } ?: -1

            val parentRootItem = CategoryItem(
                id = "sync_${type.code}__${pLabel}",
                name = pLabel,
                parentName = null,
                type = type,
                iconKey = IconMapping.forName(pLabel, tNode.desc),
                sourceSummary = "钱迹一级分类同步",
            )
            allItems.putIfAbsent(parentRootItem.key, parentRootItem)

            parents.add(
                ParentCategoryRow(
                    label = pLabel,
                    titleNode = tNode,
                    arrowTarget = arrowTarget,
                    alreadyExpanded = (subRv != null && subRv.isVisibleToUser && subRv.children.isNotEmpty()) || arrowNode?.isSelected == true,
                    iconBox = pIconBox,
                    children = kids,
                    childIconBoxes = kidIcons,
                    rowKey = rowKey,
                    hasArrowNode = arrowNode != null,
                    arrowCenterY = arrowCenterY,
                    subRvTop = subRv?.top ?: 0,
                    subRvBottom = subRv?.bottom ?: 0,
                    listTop = listTop,
                    listBottom = listBottom,
                    hasSubBadge = innerImageCount >= 2,
                    iconChildImageCount = innerImageCount,
                    rowBox = rowNode?.let { IntBox(it.left, it.top, it.right, it.bottom) },
                ),
            )
        }
        return parents to allItems.values.toList()
    }

    fun extractAssets(root: NodeSnapshot, screenW: Int = 1440): AccountReadResult {
        val all = root.flatten().filter { !it.isPassword && visibleOnScreen(it, screenW) }
        val names = all.filter { idEnds(it, "asset_item_name") && labelOf(it).isNotEmpty() }
            .sortedBy { it.top }.distinctBy { labelOf(it) }
        val groups = all.filter { idEnds(it, "asset_group_title") && labelOf(it).isNotEmpty() }.sortedBy { it.top }
        val icons = all.filter { idEnds(it, "asset_item_icon") }

        val result = LinkedHashMap<String, AccountItem>()
        val iconMap = LinkedHashMap<String, IntBox>()
        for (n in names) {
            val name = labelOf(n)
            val group = groups.lastOrNull { it.top < n.top + 20 }?.let { labelOf(it) }
            val item = AccountItem(
                name = name,
                typeLabel = group,
                iconKey = IconMapping.forName(name, n.desc),
                sourceSummary = if (group != null) "钱迹资产分组：$group" else "钱迹资产管理同步",
            )
            result.putIfAbsent(item.key, item)

            val cy = (n.top + n.bottom) / 2
            val icon = icons.filter {
                kotlin.math.abs(((it.top + it.bottom) / 2) - cy) < 110 && it.left <= n.left
            }.minByOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - cy) }
            if (icon != null) {
                iconMap[item.key] = IntBox(icon.left, icon.top, icon.right, icon.bottom)
            }
        }

        // Group headers explicitly known collapsed ("已收起"/"未展开" in container desc) can be expanded safely.
        val collapsedGroups = all.filter { n ->
            n.isClickable && n.viewId.isEmpty() || idEnds(n, "asset_group_title") || idEnds(n, "credit_title") ||
                (n.isClickable && labelOf(n).isNotEmpty())
        }.filter { n ->
            val d = n.desc
            (d.contains("已收起") || d.contains("未展开")) && groups.any { labelOf(it) == labelOf(n) || d.startsWith(labelOf(it)) }
        }.take(3).map { SyncTarget(it.label, it.viewId, it.left, it.top, it.right, it.bottom) }

        return AccountReadResult(result.values.toList(), iconMap, collapsedGroups)
    }

    fun extractBooks(root: NodeSnapshot, screenW: Int = 1440): List<BookItem> {
        val all = root.flatten().filter { !it.isPassword && visibleOnScreen(it, screenW) }
        val names = all.filter { idEnds(it, "book_item_name") && labelOf(it).isNotEmpty() }
            .sortedBy { it.top }.distinctBy { labelOf(it) }
        val radios = all.filter { idEnds(it, "book_item_select") || idEnds(it, "book_item_radiobox") }
        val defaultTags = all.filter { idEnds(it, "book_item_default") && labelOf(it).isNotEmpty() }

        val result = LinkedHashMap<String, BookItem>()
        for (n in names) {
            val name = labelOf(n)
            val cy = (n.top + n.bottom) / 2
            val radio = radios.filter { kotlin.math.abs(((it.top + it.bottom) / 2) - cy) < 320 }
                .minByOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - cy) }
            val defaultTag = defaultTags.firstOrNull { kotlin.math.abs(((it.top + it.bottom) / 2) - cy) < 250 }
            // Default comes strictly from selected/checked radio state or an explicit default badge; never fabricated.
            val isDefault = radio?.isChecked == true || radio?.isSelected == true || defaultTag != null
            val item = BookItem(
                name = name,
                isDefault = isDefault,
                sourceSummary = if (isDefault) "钱迹账本（默认账本）" else "钱迹账本",
            )
            result.putIfAbsent(item.key, item)
        }
        return result.values.toList()
    }

    fun findTabTarget(root: NodeSnapshot, label: String, screenH: Int): SyncTarget? {
        val node = root.flatten().firstOrNull {
            it.isVisibleToUser && labelOf(it) == label && (it.top + it.bottom) / 2 < screenH * 0.20 && it.top >= 0
        } ?: return null
        return SyncTarget(node.label, node.viewId, node.left, node.top, node.right, node.bottom)
    }

    fun findByViewId(root: NodeSnapshot, suffix: String): NodeSnapshot? =
        root.flatten().firstOrNull { it.isVisibleToUser && it.viewId.isNotEmpty() && (it.viewId == suffix || it.viewId.endsWith(":$suffix") || it.viewId.endsWith("/$suffix") || idEnds(it, suffix)) }

    fun findByLabel(root: NodeSnapshot, label: String, topBarOnly: Boolean = false, screenH: Int = 3200): NodeSnapshot? =
        root.flatten().firstOrNull {
            val l = labelOf(it)
            it.isVisibleToUser && l == label && (!topBarOnly || (it.top + it.bottom) / 2 < screenH * 0.20)
        }
}

sealed class QianjiNavStep {
    data class Run(val commands: List<SyncCommand>, val note: String) : QianjiNavStep()
    data object Arrived : QianjiNavStep()
    data class Failed(val reason: String) : QianjiNavStep()
}

enum class QianjiNavTarget { EXPENSE_CATEGORIES, INCOME_CATEGORIES, BOOKS, ACCOUNTS }

/**
 * Pure navigation-only planner: decides how to enter and verify a Qianji target page.
 * Separated from page content extractors above. Never loops blind Back presses.
 */
class QianjiNavPlanner(private val targetPackage: String = QianjiConst.PKG) {

    private enum class Phase {
        TRY_DIRECT_CATEGORY, OPEN_SCHEME_FOR_CATEGORY, CLICK_CATEGORY_FROM_ADDBILL,
        ENSURE_MAIN_FOR_ASSET, CLICK_ASSET_ENTRY, FALLBACK_ASSET_LABEL,
        OPEN_SCHEME_FOR_BOOK, CLICK_BOOK_CHIP, OPEN_DRAWER_FOR_BOOK, CLICK_MY_BOOK_ENTRY, BOOK_FALLBACK_MAIN,
    }

    private var phase: Phase = Phase.ENSURE_MAIN_FOR_ASSET
    private var phaseAttempts: Int = 0
    private var verifyTicks: Int = 0
    private var directCategoryBlocked: Boolean = false
    private var mainLaunchCount: Int = 0
    private var nextMainLaunchAtMs: Long = 0L
    private var totalTicks: Int = 0
    private var startedTarget: QianjiNavTarget? = null
    private var fallbackAssetLabelStage: Int = 0
    private var fallbackAssetStartMs: Long = 0L
    private var tabAttempts: Int = 0
    private var schemeReadyAtMs: Long = 0L
    private var directTryUntilMs: Long = 0L
    private var nextEntryClickAtMs: Long = 0L
    private var schemeRetries: Int = 0
    private var arrivedLatched: Boolean = false
    private var offPageGraceTicks: Int = 0

    private fun markArrived(): QianjiNavStep {
        arrivedLatched = true
        offPageGraceTicks = 0
        return QianjiNavStep.Arrived
    }

    fun reset(target: QianjiNavTarget) {
        startedTarget = target
        totalTicks = 0
        phaseAttempts = 0
        verifyTicks = 0
        mainLaunchCount = 0
        nextMainLaunchAtMs = 0L
        fallbackAssetLabelStage = 0
        fallbackAssetStartMs = 0L
        tabAttempts = 0
        schemeReadyAtMs = 0L
        directTryUntilMs = 0L
        nextEntryClickAtMs = 0L
        schemeRetries = 0
        arrivedLatched = false
        offPageGraceTicks = 0
        when (target) {
            QianjiNavTarget.EXPENSE_CATEGORIES, QianjiNavTarget.INCOME_CATEGORIES -> {
                phase = Phase.OPEN_SCHEME_FOR_CATEGORY
            }
            QianjiNavTarget.BOOKS -> phase = Phase.OPEN_SCHEME_FOR_BOOK
            QianjiNavTarget.ACCOUNTS -> phase = Phase.ENSURE_MAIN_FOR_ASSET
        }
    }

    fun step(obs: SyncObservation): QianjiNavStep {
        val target = startedTarget ?: return QianjiNavStep.Failed("导航器未初始化")
        totalTicks++
        val root: NodeSnapshot
        val maybeRoot = obs.root
        if (maybeRoot == null) {
            verifyTicks++
            return if (verifyTicks > 6) QianjiNavStep.Failed("页面节点读取失败，安全停止导航")
            else QianjiNavStep.Run(emptyList(), "等待页面加载")
        } else {
            root = maybeRoot
        }

        val screenH = obs.screenH.coerceAtLeast(1)
        val page = QianjiPageClassifier.classify(obs, screenH)

        if (obs.packageName != targetPackage) {
            // Launch Qianji directly via its explicit-package addbill scheme for categories/books;
            // never touch foreign app nodes and avoid a redundant MainActivity cold-start sync.
            if (phase != Phase.OPEN_SCHEME_FOR_CATEGORY && phase != Phase.OPEN_SCHEME_FOR_BOOK) {
                if (totalTicks <= 40) {
                    if (obs.timestampMs < nextMainLaunchAtMs) {
                        return QianjiNavStep.Run(emptyList(), "等待钱迹主界面拉起")
                    }
                    nextMainLaunchAtMs = obs.timestampMs + 2500L
                    return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "拉起钱迹主界面")
                }
                return QianjiNavStep.Failed("已离开钱迹目标应用，安全终止导航")
            }
        }
        if (page == QianjiPageType.POPUP_DIALOG) {
            return QianjiNavStep.Failed("出现未知确认弹窗，安全停止（未点击弹窗按钮）")
        }

        val isCategoryTarget = target == QianjiNavTarget.EXPENSE_CATEGORIES || target == QianjiNavTarget.INCOME_CATEGORIES
        val hasCategoryList = QianjiExtractors.findByViewId(root, "manage_category_recyclerview") != null
        if (arrivedLatched && isCategoryTarget && (page != QianjiPageType.CATEGORY_MANAGE || !hasCategoryList)) {
            offPageGraceTicks++
            return if (offPageGraceTicks <= 20) {
                QianjiNavStep.Run(emptyList(), "分类页瞬时变化，等待恢复稳定（不重开入口）")
            } else {
                QianjiNavStep.Failed("分类管理页丢失超过等待窗口，安全停止同步")
            }
        }

        // In-page tab check once inside CategoryManageActivity.
        if (isCategoryTarget && page == QianjiPageType.CATEGORY_MANAGE && hasCategoryList) {
            val wantIncome = target == QianjiNavTarget.INCOME_CATEGORIES
            val tabLabel = if (wantIncome) "收入" else "支出"
            if (QianjiPageClassifier.isTabSelected(root, tabLabel, screenH)) {
                return markArrived()
            }
            if (tabAttempts >= 8) {
                return QianjiNavStep.Failed("未能切换到「${tabLabel}」页签")
            }
            tabAttempts++
            if (tabAttempts % 2 == 0) return QianjiNavStep.Run(emptyList(), "等待「${tabLabel}」页签选中生效")
            val tabNode = QianjiExtractors.findByLabel(root, tabLabel, topBarOnly = true, screenH = screenH)
            if (tabNode == null) return QianjiNavStep.Failed("未找到「${tabLabel}」页签节点")
            return QianjiNavStep.Run(
                listOf(SyncCommand.ClickExactLabel(tabLabel, topBarOnly = true)),
                "切换到钱迹「${tabLabel}」页签",
            )
        }

        if (target == QianjiNavTarget.BOOKS && (page == QianjiPageType.BOOK_MANAGER || page == QianjiPageType.BOOK_SELECTOR)) {
            return markArrived()
        }
        if (target == QianjiNavTarget.ACCOUNTS && page == QianjiPageType.ASSET_PAGE) {
            return markArrived()
        }

        return when (phase) {
            Phase.TRY_DIRECT_CATEGORY -> {
                if (page == QianjiPageType.CATEGORY_MANAGE) return QianjiNavStep.Run(emptyList(), "已进入分类管理")
                if (!directCategoryBlocked) {
                    if (phaseAttempts >= 1) {
                        verifyTicks++
                        if (obs.commandOk && obs.timestampMs < directTryUntilMs) {
                            return QianjiNavStep.Run(emptyList(), "等待直接分类管理入口验证")
                        }
                        directCategoryBlocked = true
                        phase = Phase.OPEN_SCHEME_FOR_CATEGORY
                        phaseAttempts = 0
                        verifyTicks = 0
                        schemeReadyAtMs = 0L
                        schemeRetries = 0
                        return QianjiNavStep.Run(
                            listOf(SyncCommand.OpenUri(QianjiConst.ADDBILL_SCHEME)),
                            "分类管理直接入口不可用，回退记账页 Scheme 入口",
                        )
                    }
                    phaseAttempts++
                    verifyTicks = 0
                    directTryUntilMs = obs.timestampMs + 2000L
                    return QianjiNavStep.Run(
                        listOf(SyncCommand.OpenCategoryDirectActivity(QianjiConst.CATEGORY_CLASS)),
                        "尝试直接进入分类管理 Activity",
                    )
                }
                phase = Phase.OPEN_SCHEME_FOR_CATEGORY
                schemeReadyAtMs = 0L
                QianjiNavStep.Run(emptyList(), "切换回退路径")
            }

            Phase.OPEN_SCHEME_FOR_CATEGORY -> {
                if (page == QianjiPageType.ADD_BILL) {
                    phase = Phase.CLICK_CATEGORY_FROM_ADDBILL
                    verifyTicks = 0
                    phaseAttempts = 0
                    schemeReadyAtMs = 0L
                    return QianjiNavStep.Run(emptyList(), "已确认进入记账页，准备点击分类管理入口")
                }
                if (obs.timestampMs < schemeReadyAtMs) {
                    return QianjiNavStep.Run(emptyList(), "等待钱迹记账页 Scheme 打开并加载")
                }
                if (schemeRetries >= 4) {
                    return QianjiNavStep.Failed("打开记账页分类管理入口失败")
                }
                schemeRetries++
                schemeReadyAtMs = obs.timestampMs + 2200L
                return QianjiNavStep.Run(listOf(SyncCommand.OpenUri(QianjiConst.ADDBILL_SCHEME)), "打开钱迹记账页 Scheme")
            }

            Phase.CLICK_CATEGORY_FROM_ADDBILL -> {
                if (page != QianjiPageType.ADD_BILL && page != QianjiPageType.CATEGORY_MANAGE) {
                    verifyTicks++
                    if (verifyTicks > 4) {
                        phase = Phase.OPEN_SCHEME_FOR_CATEGORY
                        phaseAttempts++
                        if (phaseAttempts > 4) return QianjiNavStep.Failed("记账页状态丢失，分类同步终止")
                        return QianjiNavStep.Run(listOf(SyncCommand.OpenUri(QianjiConst.ADDBILL_SCHEME)), "重新打开记账页")
                    }
                    return QianjiNavStep.Run(emptyList(), "等待记账页恢复")
                }
                if (page == QianjiPageType.CATEGORY_MANAGE) return QianjiNavStep.Run(emptyList(), "已进入分类管理页")
                verifyTicks++
                if (phaseAttempts >= 3 && verifyTicks > 4) {
                    return QianjiNavStep.Failed("分类管理入口点击后未验证到分类页")
                }
                if (phaseAttempts > 0 && verifyTicks <= 2) {
                    return QianjiNavStep.Run(emptyList(), "等待分类管理页面验证")
                }
                if (obs.timestampMs < nextEntryClickAtMs) {
                    return QianjiNavStep.Run(emptyList(), "等待分类管理入口点击生效")
                }
                phaseAttempts++
                verifyTicks = 0
                nextEntryClickAtMs = obs.timestampMs + 1500L
                val entryNode = QianjiExtractors.findByViewId(root, QianjiConst.ID_CATEGORY_ENTRY)
                if (entryNode != null) {
                    return QianjiNavStep.Run(
                        listOf(SyncCommand.ClickByViewId(QianjiConst.ID_CATEGORY_ENTRY, "分类管理")),
                        "点击记账页顶部分类管理入口",
                    )
                }
                return QianjiNavStep.Run(
                    listOf(SyncCommand.ClickExactLabel("分类管理", topBarOnly = true)),
                    "无入口 ID 时点击顶部「分类管理」标签",
                )
            }

            Phase.ENSURE_MAIN_FOR_ASSET -> {
                if (page == QianjiPageType.ASSET_PAGE) return markArrived()
                val assetBtn = QianjiExtractors.findByViewId(root, QianjiConst.ID_ASSET_ENTRY)
                if (assetBtn != null && (assetBtn.right - assetBtn.left) > 0 && page != QianjiPageType.ADD_BILL) {
                    phase = Phase.CLICK_ASSET_ENTRY
                    verifyTicks = 0
                    phaseAttempts = 0
                    return QianjiNavStep.Run(emptyList(), "已找到资产管理入口")
                }
                if (mainLaunchCount >= 4) {
                    phase = Phase.FALLBACK_ASSET_LABEL
                    phaseAttempts = 0
                    fallbackAssetStartMs = obs.timestampMs
                    return QianjiNavStep.Run(emptyList(), "切备用资产管理入口")
                }
                if (obs.timestampMs < nextMainLaunchAtMs) {
                    return QianjiNavStep.Run(emptyList(), "等待主界面切换")
                }
                mainLaunchCount++
                nextMainLaunchAtMs = obs.timestampMs + 2500L
                return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "打开钱迹主界面以进入资产管理")
            }

            Phase.CLICK_ASSET_ENTRY -> {
                if (page == QianjiPageType.ASSET_PAGE) return markArrived()
                verifyTicks++
                val entryNode = QianjiExtractors.findByViewId(root, QianjiConst.ID_ASSET_ENTRY)
                if (entryNode == null || (entryNode.right - entryNode.left) <= 0) {
                    if (verifyTicks < 4) return QianjiNavStep.Run(emptyList(), "等待资产管理入口节点")
                    phase = Phase.FALLBACK_ASSET_LABEL
                    phaseAttempts = 0
                    fallbackAssetStartMs = obs.timestampMs
                    return QianjiNavStep.Run(emptyList(), "资产管理 ID 入口消失，切备用路径")
                }
                if (phaseAttempts == 0 || (phaseAttempts == 1 && verifyTicks >= 3)) {
                    if (obs.timestampMs < nextEntryClickAtMs) {
                        return QianjiNavStep.Run(emptyList(), "等待资产管理入口点击生效")
                    }
                    phaseAttempts++
                    verifyTicks = 0
                    nextEntryClickAtMs = obs.timestampMs + 1500L
                    return QianjiNavStep.Run(
                        listOf(SyncCommand.ClickByViewId(QianjiConst.ID_ASSET_ENTRY, "资产管理")),
                        "点击资产管理入口并验证页面切换",
                    )
                }
                if (phaseAttempts == 2 && verifyTicks >= 2) {
                    // Second attempt via gesture on exact bounds of asset entry.
                    phaseAttempts++
                    verifyTicks = 0
                    val t = SyncTarget(entryNode.label, entryNode.viewId, entryNode.left, entryNode.top, entryNode.right, entryNode.bottom)
                    return QianjiNavStep.Run(listOf(SyncCommand.ClickNode(t, forceGesture = true)), "手势点击资产管理入口并继续验证")
                }
                if (phaseAttempts >= 3 && verifyTicks >= 3) {
                    phase = Phase.FALLBACK_ASSET_LABEL
                    phaseAttempts = 0
                    fallbackAssetLabelStage = 0
                    fallbackAssetStartMs = obs.timestampMs
                    nextMainLaunchAtMs = obs.timestampMs + 3000L
                    return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "入口未生效，进入备用路径")
                }
                return QianjiNavStep.Run(emptyList(), "验证资产管理页面加载中")
            }

            Phase.FALLBACK_ASSET_LABEL -> {
                if (page == QianjiPageType.ASSET_PAGE) return markArrived()
                if (fallbackAssetStartMs > 0L && obs.timestampMs - fallbackAssetStartMs > 12_000L) {
                    return QianjiNavStep.Failed("未能通过备用路径进入资产管理")
                }
                when (fallbackAssetLabelStage) {
                    0 -> {
                        // Try exact "我的" label (or drawer fallback entry).
                        val myNode = QianjiExtractors.findByLabel(root, "我的", topBarOnly = false, screenH = screenH)
                            ?: QianjiExtractors.findByLabel(root, "菜单", topBarOnly = true, screenH = screenH)
                        if (myNode != null) {
                            if (obs.timestampMs < nextEntryClickAtMs) {
                                return QianjiNavStep.Run(emptyList(), "等待我的/菜单入口点击生效")
                            }
                            fallbackAssetLabelStage = 1
                            nextEntryClickAtMs = obs.timestampMs + 1800L
                            return QianjiNavStep.Run(
                                listOf(SyncCommand.ClickExactLabel(if (labelOf(myNode) == "我的") "我的" else "菜单", topBarOnly = false)),
                                "备用路径：点击我的/菜单入口",
                            )
                        }
                        fallbackAssetLabelStage = 1
                        if (obs.timestampMs >= nextMainLaunchAtMs) {
                            nextMainLaunchAtMs = obs.timestampMs + 3000L
                            return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "先回主界面再找我的")
                        }
                        return QianjiNavStep.Run(emptyList(), "等待主界面以查找我的入口")
                    }
                    else -> {
                        val assetLabelNode = QianjiExtractors.findByLabel(root, "资产管理", topBarOnly = false, screenH = screenH)
                        if (assetLabelNode != null && page != QianjiPageType.ADD_BILL) {
                            if (obs.timestampMs < nextEntryClickAtMs) {
                                return QianjiNavStep.Run(emptyList(), "等待资产管理文字入口点击生效")
                            }
                            nextEntryClickAtMs = obs.timestampMs + 1800L
                            return QianjiNavStep.Run(listOf(SyncCommand.ClickExactLabel("资产管理", topBarOnly = false)), "备用路径：点击资产管理文字入口")
                        }
                        if (obs.timestampMs >= nextMainLaunchAtMs) {
                            nextMainLaunchAtMs = obs.timestampMs + 3000L
                            return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "回到主界面重试备用路径")
                        }
                        return QianjiNavStep.Run(emptyList(), "查找资产管理备用入口")
                    }
                }
            }

            Phase.OPEN_SCHEME_FOR_BOOK -> {
                if (page == QianjiPageType.ADD_BILL) {
                    phase = Phase.CLICK_BOOK_CHIP
                    verifyTicks = 0
                    phaseAttempts = 0
                    return QianjiNavStep.Run(emptyList(), "记账页已打开，检查账本入口")
                }
                if (page == QianjiPageType.CATEGORY_MANAGE) {
                    phase = Phase.BOOK_FALLBACK_MAIN
                    phaseAttempts = 0
                    verifyTicks = 0
                    return QianjiNavStep.Run(emptyList(), "当前在分类管理页，跳过记账 Scheme 直接走我的账本路径")
                }
                if (obs.timestampMs < schemeReadyAtMs) {
                    return QianjiNavStep.Run(emptyList(), "等待记账页 Scheme 加载以读取账本")
                }
                if (schemeRetries >= 2) {
                    phase = Phase.BOOK_FALLBACK_MAIN
                    phaseAttempts = 0
                    verifyTicks = 0
                    return QianjiNavStep.Run(emptyList(), "Scheme 打开记账页超时，切我的账本备用路径")
                }
                schemeRetries++
                schemeReadyAtMs = obs.timestampMs + 2200L
                return QianjiNavStep.Run(listOf(SyncCommand.OpenUri(QianjiConst.ADDBILL_SCHEME)), "打开记账页读取账本")
            }

            Phase.CLICK_BOOK_CHIP -> {
                if (page == QianjiPageType.BOOK_SELECTOR || page == QianjiPageType.BOOK_MANAGER) return markArrived()
                val bookChip = QianjiExtractors.findByViewId(root, "add_bill_bill_book")
                val chipVisible = bookChip != null && (bookChip.right - bookChip.left) > 0 && bookChip.bottom > bookChip.top
                if (chipVisible) {
                    phaseAttempts++
                    if (phaseAttempts <= 3) {
                        return QianjiNavStep.Run(
                            listOf(SyncCommand.ClickByViewId("add_bill_bill_book", "账本")),
                            "点击账本选择入口并打开账本层",
                        )
                    }
                }
                // Book chip GONE in this Qianji config: fall back via MainActivity -> 菜单 -> 我的账本 (verified real path).
                phase = Phase.BOOK_FALLBACK_MAIN
                phaseAttempts = 0
                return QianjiNavStep.Run(emptyList(), "当前账本切换按钮未显示，使用主界面「我的账本」备用路径")
            }

            Phase.BOOK_FALLBACK_MAIN -> {
                verifyTicks++
                if (verifyTicks > 60) {
                    return QianjiNavStep.Failed("账本回退导航超时（未验证到抽屉或账本页）")
                }
                if (page == QianjiPageType.BOOK_MANAGER || page == QianjiPageType.BOOK_SELECTOR) return markArrived()
                if (page == QianjiPageType.DRAWER_OPEN && QianjiExtractors.findByViewId(root, "user_center_multi_book") != null) {
                    phase = Phase.CLICK_MY_BOOK_ENTRY
                    phaseAttempts = 0
                    verifyTicks = 0
                    return QianjiNavStep.Run(emptyList(), "抽屉已打开，找到我的账本入口")
                }
                if (isMainLike(page)) {
                    if (QianjiExtractors.findByLabel(root, "菜单", topBarOnly = true, screenH = screenH) != null) {
                        if (phaseAttempts < 4 && obs.timestampMs >= nextEntryClickAtMs) {
                            phaseAttempts++
                            verifyTicks = 0
                            nextEntryClickAtMs = obs.timestampMs + 1500L
                            return QianjiNavStep.Run(listOf(SyncCommand.ClickExactLabel("菜单", topBarOnly = true)), "点击主界面菜单打开抽屉")
                        }
                        if (phaseAttempts >= 4) {
                            return QianjiNavStep.Run(emptyList(), "抽屉未展开，等待主界面重试")
                        }
                    }
                }
                if (obs.timestampMs >= nextMainLaunchAtMs) {
                    mainLaunchCount++
                    nextMainLaunchAtMs = obs.timestampMs + 3000L
                    phaseAttempts = 0
                    return QianjiNavStep.Run(listOf(SyncCommand.LaunchMainActivityDirect), "回钱迹主界面进入我的账本")
                }
                return QianjiNavStep.Run(emptyList(), "等待钱迹主界面就绪")
            }

            Phase.CLICK_MY_BOOK_ENTRY -> {
                verifyTicks++
                if (page == QianjiPageType.BOOK_MANAGER) return markArrived()
                if (verifyTicks > 60) return QianjiNavStep.Failed("点击我的账本后未验证到账本列表页")
                if (phaseAttempts >= 1 && obs.timestampMs < nextEntryClickAtMs) return QianjiNavStep.Run(emptyList(), "等待账本列表页加载验证")
                phaseAttempts++
                verifyTicks = 0
                nextEntryClickAtMs = obs.timestampMs + 1500L
                val entry = QianjiExtractors.findByViewId(root, "user_center_multi_book")
                if (entry != null) {
                    return QianjiNavStep.Run(listOf(SyncCommand.ClickByViewId("user_center_multi_book", "我的账本")), "进入我的账本列表")
                }
                return QianjiNavStep.Run(listOf(SyncCommand.ClickExactLabel("我的账本", topBarOnly = false)), "按文字点击我的账本")
            }

            Phase.OPEN_DRAWER_FOR_BOOK -> QianjiNavStep.Run(emptyList(), "备用抽屉")
        }
    }

    private fun isMainLike(page: QianjiPageType): Boolean = page == QianjiPageType.MAIN_HOME || page == QianjiPageType.MAIN_OTHER

}
