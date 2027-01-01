package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.sync.AutoSyncConfig
import com.qianjiassistant.app.core.sync.AutoSyncMachine
import com.qianjiassistant.app.core.sync.AutoSyncState
import com.qianjiassistant.app.core.sync.IconBoxFinder
import com.qianjiassistant.app.core.sync.SyncCommand
import com.qianjiassistant.app.core.sync.SyncObservation
import org.junit.Assert.*
import org.junit.Test
import java.util.LinkedHashMap

/**
 * Models the real Qianji UI resource IDs and hierarchy observed on device:
 * - MainActivity ViewPager + toolbar action_asset_manage
 * - AddBillActivity calculator_btn_save + action_category_manage (+ optional add_bill_bill_book)
 * - CategoryManageActivity manage_category_recyclerview, tab_layout, category_item_title,
 *   category_item_icon_view, category_item_icon_collapse, category_item_sub_rv with child icon/text cells
 * - BookManageAct book_item_name + book_item_select (or book_item_radiobox variant)
 */
class AutoSyncMachineTest {

    private enum class QMode { MAIN, ASSET, DRAWER, ADDBILL, CATEGORY, BOOK_MANAGER, BOOK_SELECTOR }

    private class RealQianjiWorld(
        val screenW: Int = 1440,
        val screenH: Int = 3200,
        val directCategoryExported: Boolean = false,
        val bookChipVisibleOnAddBill: Boolean = false,
        val useRadioboxIdForBooks: Boolean = false,
        val assetFirstPerformClickIneffective: Boolean = false,
    ) {
        var mode: QMode = QMode.MAIN
        var isIncome = false
        var assetShown = false
        val expanded = mutableSetOf("交通")
        val clicked = mutableMapOf<String, Int>()
        val forbiddenClicks = mutableListOf<String>()
        val forbiddenTargets = mutableListOf<String>()
        var pressBackCount = 0
        var rowTitleClickCount = 0
        var rowBodyClickCount = 0
        var lastCommandOk = true
        var assetClickAttempts = 0
        private var assetIneffectiveUsed = false

        private fun id(name: String) = "com.mutangtech.qianji:id/$name"

        val expenseParents = LinkedHashMap<String, List<String>>().apply {
            put("餐饮", listOf("三餐", "零食", "水果", "饮料", "买菜"))
            put("交通", listOf("公交地铁", "打车"))
            put("购物", listOf("日用百货", "数码家电"))
            put("娱乐", listOf("电影演出", "游戏充值"))
            put("住房", listOf("房租支出", "物业费用"))
            put("医疗", listOf("门诊药品", "体检保健"))
            put("学习", listOf("书籍资料", "培训课程"))
            put("旅行", listOf("机票车票", "酒店住宿"))
            put("人情", listOf("红包礼金", "礼物聚餐"))
            put("运动", listOf("健身场馆", "球类场地"))
            put("宠物", listOf("宠物口粮", "宠物用品"))
            put("通讯", listOf("手机话费", "流量套餐"))
            put("美容", listOf("美发造型", "护肤用品"))
            put("其他支出", listOf("日常杂项"))
        }
        val incomeParents = LinkedHashMap<String, List<String>>().apply {
            put("工资", listOf("基本工资", "年终奖金"))
            put("奖金", listOf("季度奖金", "项目奖金"))
            put("补贴", listOf("餐费补贴", "交通补贴"))
            put("报销", listOf("差旅报销", "办公报销"))
            put("公积金", listOf("公积金提取"))
            put("收红包", emptyList()) // childless income parent: has no collapse arrow
            put("外快", listOf("兼职外快"))
            put("股票基金", listOf("股票收益", "基金分红"))
            put("理财收益", listOf("利息"))
            put("其他收入", listOf("其他进账"))
        }
        val accountsGroups = LinkedHashMap<String, List<String>>().apply {
            put("信用卡", listOf("招行信用卡", "浦发信用卡"))
            put("资金", listOf("工资卡", "支付宝", "微信", "房贷卡", "现金钱包", "备用金卡", "零钱通账户", "云闪付卡", "公积金卡"))
            put("理财", listOf("基金账户", "股票账户", "定期存款", "券商保证金"))
        }
        val books = listOf(
            Triple("日常账本", true, "book_item_select"),
            Triple("投资账本", false, "book_item_select"),
            Triple("备用账本", false, "book_item_select"),
        )

        private fun node(
            text: String = "", desc: String = "", viewId: String = "", l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0,
            click: Boolean = false, sel: Boolean = false, check: Boolean = false, scroll: Boolean = false,
            children: List<NodeSnapshot> = emptyList(), cls: String = "",
        ) = NodeSnapshot(
            text = text, desc = desc, viewId = viewId, left = l, top = t, right = r, bottom = b,
            isClickable = click, isSelected = sel, isChecked = check, isScrollable = scroll, children = children,
            className = cls,
        )

        private var scrollOffsetPx = 0

        private data class RowBlock(val parent: String, val kids: List<String>, val heightPx: Int, val arrowNode: NodeSnapshot?)

        private fun buildBlocks(typeIsIncome: Boolean): List<RowBlock> {
            val data = if (typeIsIncome) incomeParents else expenseParents
            return data.entries.map { (p, kids) ->
                val open = p in expanded
                val hasArrow = kids.isNotEmpty()
                val height = if (open && kids.isNotEmpty()) 250 + kids.chunked(5).size * 220 else 250
                RowBlock(p, if (open) kids else emptyList(), height, if (hasArrow) node("", "展开二级分类", id("category_item_icon_collapse"), 1275, 0, 1395, 120) else null)
            }
        }

        fun renderRoot(): NodeSnapshot {
            val kids = ArrayList<NodeSnapshot>()
            fun leaf(label: String, vid: String, l: Int, t: Int, r: Int, b: Int, click: Boolean = false, sel: Boolean = false) {
                kids.add(node(text = label, desc = "", viewId = vid, l = l, t = t, r = r, b = b, click = click, sel = sel))
            }

            when (mode) {
                QMode.MAIN -> {
                    leaf("", "main_view_pager_id", 0, 0, screenW, 3200)
                    leaf("", "main_bill_root_layout", 0, 0, screenW, 3200)
                    leaf("", "main_recyclerview", 0, 0, screenW, 3200)
                    leaf("资产管理", id("action_asset_manage"), 1260, 184, 1440, 364, click = true)
                    kids.add(node(desc = "菜单", viewId = "", l = 0, t = 169, r = 210, b = 379, click = true))
                }
                QMode.ASSET -> {
                    leaf("", "main_view_pager_id", 0, 0, screenW, 3200)
                    leaf("资产管理", id("action_asset_manage"), 1260, 184, 1440, 364, click = true)
                    leaf("净资产", "", 571, 351, 734, 422)
                    leaf("¥138,390.96", "", 451, 454, 988, 574)
                    val rvChildren = ArrayList<NodeSnapshot>()
                    var y = 1000
                    for ((group, accs) in accountsGroups.entries) {
                        rvChildren.add(node(text = group, viewId = id("asset_group_title"), l = 90, t = y, r = 400, b = y + 70))
                        y += 110
                        for (acc in accs) {
                            val iconNode = node(viewId = id("asset_item_icon"), l = 90, t = y + 30, r = 180, b = y + 120)
                            val nameNode = node(text = acc, viewId = id("asset_item_name"), l = 225, t = y + 40, r = 900, b = y + 115)
                            rvChildren.add(node(l = 45, t = y, r = 1395, b = y + 160, click = true, children = listOf(iconNode, nameNode)))
                            y += 180
                        }
                    }
                    kids.add(node(viewId = id("recyclerview"), l = 0, t = 400, r = screenW, b = 3150, scroll = true, children = rvChildren))
                }
                QMode.DRAWER -> {
                    kids.add(node(viewId = id("main_drawer_layout"), l = 0, t = 0, r = 1008, b = 3200))
                    kids.add(node(text = "我的账本", viewId = id("user_center_multi_book"), l = 0, t = 815, r = 1008, b = 1025, click = true))
                    leaf("日常账本", id("user_center_multi_book_name"), 456, 890, 963, 950)
                }
                QMode.ADDBILL -> {
                    leaf("支出", "tab_text", 389, 234, 511, 314, sel = true)
                    leaf("分类管理", id("action_category_manage"), 1260, 184, 1440, 364, click = true)
                    leaf("", "calculator_btn_save", 1088, 2934, 1410, 3095, click = true)
                    kids.add(node(text = "保存", viewId = id("calculator_btn_save"), l = 1088, t = 2934, r = 1410, b = 3095, click = true))
                    leaf("点此输入金额", "add_bill_input_money", 1271, 1866, 1395, 1985)
                    leaf("", "add_bill_input_money", 1271, 1866, 1395, 1985)
                    if (bookChipVisibleOnAddBill) {
                        leaf("账本", "add_bill_bill_book", 500, 2041, 800, 2161, click = true)
                    }
                }
                QMode.BOOK_MANAGER, QMode.BOOK_SELECTOR -> {
                    leaf("我的账本", "title", 225, 234, 471, 314)
                    val bookNodes = ArrayList<NodeSnapshot>()
                    var y = 450
                    for ((name, def, _) in books) {
                        val radioId = if (useRadioboxIdForBooks) id("book_item_radiobox") else id("book_item_select")
                        val radio = node(viewId = radioId, l = 1170, t = y, r = 1350, b = y + 120, check = if (useRadioboxIdForBooks && def) true else (def && !useRadioboxIdForBooks))
                        val nameNode = node(text = name, viewId = id("book_item_name"), l = 580, t = y + 160, r = 859, b = y + 240)
                        bookNodes.add(node(l = 45, t = y - 30, r = 1395, b = y + 380, click = true, children = listOf(nameNode, radio)))
                        y += 420
                    }
                    // Add book_item_default badge only for default book
                    for ((name, def, _) in books) if (def && useRadioboxIdForBooks) {
                        bookNodes.add(node(text = "默认", viewId = id("book_item_default"), l = 200, t = 610, r = 300, b = 660))
                    }
                    kids.add(node(viewId = id("recyclerview"), l = 0, t = 379, r = screenW, b = 3200, scroll = true, children = bookNodes))
                    leaf("新建账本", id("action_add_book"), 1109, 184, 1289, 364, click = true)
                }
                QMode.CATEGORY -> {
                    kids.add(node(text = "支出", l = 450, t = 184, r = 720, b = 364, click = true, sel = !isIncome))
                    kids.add(node(text = "收入", l = 720, t = 184, r = 990, b = 364, click = true, sel = isIncome))
                    leaf("帮助", "action_guide", 1260, 184, 1440, 364, click = true)
                    val blocks = buildBlocks(isIncome)
                    // Compute total height and slice by scrollOffsetPx into viewport
                    val totalH = blocks.sumOf { it.heightPx }
                    val viewportH = 2680
                    val maxOffset = (totalH - viewportH).coerceAtLeast(0)
                    scrollOffsetPx = scrollOffsetPx.coerceIn(0, maxOffset)

                    val rvChildren = ArrayList<NodeSnapshot>()
                    var curY = 520 - scrollOffsetPx
                    for (b in blocks) {
                        val topY = curY
                        val bottomY = curY + b.heightPx
                        curY += b.heightPx
                        if (bottomY <= 400 || topY >= 3150) continue
                        val labelTop = topY + 70
                        val labelNode = node(text = b.parent, viewId = id("category_item_title"), l = 210, t = labelTop, r = 450, b = labelTop + 70)
                        val mainImg = node(viewId = "", l = 69, t = topY + 74, r = 141, b = topY + 146, cls = "android.widget.ImageView")
                        val iconImgs = if (b.arrowNode != null) {
                            listOf(mainImg, node(viewId = "", l = 120, t = topY + 125, r = 165, b = topY + 170, cls = "android.widget.ImageView"))
                        } else {
                            listOf(mainImg)
                        }
                        val iconNode = node(viewId = id("category_item_icon_view"), l = 45, t = topY + 50, r = 165, b = topY + 170, children = iconImgs)
                        val optionsNode = node(desc = "更多选项", viewId = id("category_item_options"), l = 1155, t = topY + 55, r = 1275, b = topY + 175, click = true)
                        val isOpen = b.parent in expanded
                        val arrowNode = if (b.arrowNode != null) node(desc = "展开二级分类", viewId = id("category_item_icon_collapse"), l = 1275, t = topY + 55, r = 1395, b = topY + 175, sel = isOpen) else null
                        val rowChildren = ArrayList<NodeSnapshot>(listOf(iconNode, labelNode, optionsNode))
                        if (arrowNode != null) rowChildren.add(arrowNode)
                        if (b.kids.isNotEmpty()) {
                            val subCells = ArrayList<NodeSnapshot>()
                            var cx = 45
                            var cy = topY + 220
                            for (k in b.kids) {
                                val kn = node(text = k, viewId = id("text"), l = cx + 80, t = cy + 130, r = cx + 180, b = cy + 200)
                                val ki = node(viewId = id("icon"), l = cx + 70, t = cy + 20, r = cx + 190, b = cy + 140)
                                subCells.add(node(desc = k, l = cx, t = cy, r = cx + 270, b = cy + 240, click = true, children = listOf(ki, kn)))
                                cx += 270
                                if (cx > 1100) { cx = 45; cy += 220 }
                            }
                            val addCell = node(l = cx, t = cy, r = cx + 270, b = cy + 240, click = true, children = listOf(node(text = "添加子类", l = cx + 30, t = cy + 100, r = cx + 240, b = cy + 170)))
                            subCells.add(addCell)
                            val subRvH = (cy - (topY + 220)) + 260
                            rowChildren.add(node(viewId = id("category_item_sub_rv"), l = 45, t = topY + 220, r = 1395, b = topY + 220 + subRvH, children = subCells))
                        }
                        rvChildren.add(node(l = 0, t = topY, r = screenW, b = topY + b.heightPx, click = true, children = rowChildren))
                    }
                    kids.add(node(viewId = id("manage_category_recyclerview"), l = 0, t = 379, r = screenW, b = 3200, scroll = true, children = rvChildren))
                }
            }
            return node(viewId = "android:id/content", l = 0, t = 0, r = screenW, b = screenH, children = kids)
        }

        fun apply(cmd: SyncCommand): Pair<Map<String, String>, Long> {
            when (cmd) {
                is SyncCommand.OpenCategoryDirectActivity -> {
                    if (directCategoryExported) {
                        mode = QMode.CATEGORY
                        scrollOffsetPx = 0
                        lastCommandOk = true
                    } else {
                        lastCommandOk = false
                    }
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.OpenUri -> {
                    if (cmd.uri.contains("addbill")) {
                        mode = QMode.ADDBILL
                        lastCommandOk = true
                    } else lastCommandOk = false
                    return emptyMap<String, String>() to -1L
                }
                SyncCommand.LaunchMainActivityDirect, SyncCommand.LaunchQianji -> {
                    mode = QMode.MAIN
                    isIncome = false
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.ClickByViewId -> {
                    when (cmd.viewIdSuffix) {
                        "action_asset_manage" -> {
                            assetClickAttempts++
                            if (assetFirstPerformClickIneffective && !assetIneffectiveUsed) {
                                assetIneffectiveUsed = true
                                // simulate performAction returning true at UI level but page did NOT switch
                                lastCommandOk = true
                            } else {
                                mode = QMode.ASSET
                                lastCommandOk = true
                            }
                        }
                        "action_category_manage" -> {
                            if (mode == QMode.ADDBILL) mode = QMode.CATEGORY else lastCommandOk = false
                        }
                        "user_center_multi_book" -> {
                            if (mode == QMode.DRAWER) mode = QMode.BOOK_MANAGER else lastCommandOk = false
                        }
                        "add_bill_bill_book" -> {
                            if (mode == QMode.ADDBILL && bookChipVisibleOnAddBill) mode = QMode.BOOK_SELECTOR else lastCommandOk = false
                        }
                        else -> lastCommandOk = false
                    }
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.ClickExactLabel -> {
                    clicked[cmd.label] = (clicked[cmd.label] ?: 0) + 1
                    when (cmd.label) {
                        "收入" -> if (mode == QMode.CATEGORY) { isIncome = true; scrollOffsetPx = 0 } else lastCommandOk = false
                        "支出" -> if (mode == QMode.CATEGORY) { isIncome = false; scrollOffsetPx = 0 } else lastCommandOk = false
                        "菜单" -> if (mode == QMode.MAIN || mode == QMode.ASSET) mode = QMode.DRAWER else lastCommandOk = false
                        "我的账本" -> if (mode == QMode.DRAWER) mode = QMode.BOOK_MANAGER else lastCommandOk = false
                        "资产管理" -> {
                            if (mode == QMode.MAIN || mode == QMode.DRAWER) mode = QMode.ASSET else lastCommandOk = false
                        }
                        "我的" -> { mode = QMode.MAIN }
                        else -> {
                            forbiddenClicks.add(cmd.label)
                            lastCommandOk = false
                        }
                    }
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.ClickParentRow -> {
                    val t = cmd.target
                    val titles = renderRoot().flatten().filter { it.viewId.endsWith("category_item_title") }
                    val owner = titles.firstOrNull {
                        (it.top + it.bottom) / 2 >= t.t - 20 && (it.top + it.bottom) / 2 <= t.b + 20
                    } ?: titles.filter { (it.top + it.bottom) / 2 <= (t.t + t.b) / 2 + 80 }.maxByOrNull { it.top }
                    val name = owner?.text.orEmpty()
                    if (name.isNotEmpty()) {
                        if (name in expanded) {
                            forbiddenTargets.add("COLLAPSED_ALREADY_EXPANDED:$name")
                        }
                        if (name in expanded) expanded.remove(name) else expanded.add(name)
                        clicked[name] = (clicked[name] ?: 0) + 1
                    } else {
                        forbiddenTargets.add("UNMATCHED_PARENT_ROW@${t.t}")
                    }
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.ClickNode -> {
                    val t = cmd.target
                    if (t.viewId.endsWith("category_item_icon_collapse")) {
                        // Find which parent owns this arrow bounds (check rendered nodes)
                        val renderedArrow = node("", l = t.l, t = t.t, r = t.r, b = t.b)
                        val allArrows = renderRoot().flatten().filter { it.viewId.endsWith("category_item_icon_collapse") }
                        val matchArrow = allArrows.firstOrNull {
                            kotlin.math.abs((it.left + it.right) / 2 - t.cx) < 40 && kotlin.math.abs((it.top + it.bottom) / 2 - t.cy) < 40
                        }
                        val titles = renderRoot().flatten().filter { it.viewId.endsWith("category_item_title") }
                        val owner = titles.filter { (it.top + it.bottom) / 2 <= t.cy }.maxByOrNull { it.top }
                        val name = owner?.text.orEmpty()
                        if (name.isNotEmpty()) {
                            if (name in expanded) {
                                // Clicking an expanded arrow in real accordion collapses it; track accidental collapse!
                                forbiddenTargets.add("COLLAPSED_ALREADY_EXPANDED:$name")
                            }
                            if (name in expanded) expanded.remove(name) else expanded.add(name)
                            clicked[name] = (clicked[name] ?: 0) + 1
                            return emptyMap<String, String>() to -1L
                        }
                        lastCommandOk = false
                    } else if (t.viewId.endsWith("category_item_options") || t.label.contains("添加") || t.label.contains("删除") || t.label.contains("保存") || t.label.contains("编辑")) {
                        forbiddenTargets.add(t.label.ifBlank { t.viewId })
                    } else {
                        rowBodyClickCount++
                    }
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                SyncCommand.ScrollBackward -> {
                    if (mode == QMode.CATEGORY) {
                        scrollOffsetPx = (scrollOffsetPx - 900).coerceAtLeast(0)
                    }
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                SyncCommand.ScrollForward -> {
                    if (mode == QMode.CATEGORY) {
                        val blocks = buildBlocks(isIncome)
                        val maxOff = (blocks.sumOf { it.heightPx } - 2680).coerceAtLeast(0)
                        scrollOffsetPx = (scrollOffsetPx + 1600).coerceAtMost(maxOff)
                    } else if (mode == QMode.ASSET || mode == QMode.BOOK_MANAGER) {
                        // Long asset list simulated scrolling beyond current visible items? For asset keep static so end reached via unchanged digest.
                    }
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                SyncCommand.PressBack -> {
                    pressBackCount++
                    mode = QMode.MAIN
                    lastCommandOk = true
                    return emptyMap<String, String>() to -1L
                }
                is SyncCommand.CaptureIcons -> {
                    lastCommandOk = true
                    val m = cmd.requests.associate { it.itemKey to it.fileName }
                    return m to cmd.batchToken
                }
                else -> return emptyMap<String, String>() to -1L
            }
        }

        fun obs(nowMs: Long, iconAttempted: Boolean = false, token: Long = -1L, results: Map<String, String> = emptyMap(), pkg: String = "com.mutangtech.qianji") =
            SyncObservation(
                packageName = pkg,
                root = renderRoot(),
                timestampMs = nowMs,
                screenW = screenW,
                screenH = screenH,
                iconCaptureAttempted = iconAttempted,
                iconBatchToken = token,
                iconResults = results,
                commandOk = lastCommandOk,
                activityClassName = when (mode) {
                    QMode.MAIN, QMode.ASSET -> "com.mutangtech.qianji.ui.main.MainActivity"
                    QMode.CATEGORY -> "com.mutangtech.qianji.ui.category.manage.CategoryManageActivity"
                    QMode.BOOK_MANAGER -> "com.mutangtech.qianji.book.manager.BookManageAct"
                    QMode.ADDBILL -> "com.mutangtech.qianji.bill.add.AddBillActivity"
                    else -> null
                },
            ).also { lastCommandOk = true }
    }

    private fun runToEnd(m: AutoSyncMachine, w: RealQianjiWorld, maxIters: Int = 600): Int {
        var t = 10_000L
        var iter = 0
        while (m.isActive && iter < maxIters) {
            iter++
            t += 600L
            val cmds = m.step(w.obs(nowMs = t))
            var iconAttempted = false
            var token = -1L
            var results = emptyMap<String, String>()
            for (c in cmds) {
                val (r, tk) = w.apply(c)
                if (c is SyncCommand.CaptureIcons) {
                    iconAttempted = true
                    token = tk
                    results = r
                }
            }
            if (iconAttempted) {
                val nextCmds = m.step(w.obs(t + 100, true, token, results))
                for (c in nextCmds) w.apply(c)
            }
        }
        return iter
    }

    @Test
    fun fullOneClickTraversalReachesRealCategoriesBooksAndAccountsWithDefaultBook() {
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 500))
        val w = RealQianjiWorld(directCategoryExported = false, bookChipVisibleOnAddBill = false)
        assertTrue(m.start(emptyList(), listOf(AccountItem(name = "旧账户保留")), true, listOf(BookItem(name = "旧账本保留"))))
        runToEnd(m, w)

        assertEquals("message=${m.statusMessage}", AutoSyncState.PREVIEW, m.state)
        assertFalse("partial message=${m.statusMessage}", m.partial)
        assertTrue(m.iconCaptured)
        assertTrue(m.diff!!.addedCategories.size >= 30)
        assertTrue(m.diff!!.addedAccounts.size >= 15)
        assertEquals("日常账本", m.diff!!.defaultBookNameFromSync)

        val merged = m.applySync(confirmPartial = false)!!
        assertEquals(AutoSyncState.APPLY, m.state)
        assertTrue(merged.first.any { it.catename == "餐饮/::/三餐" && it.type == BillType.EXPENSE })
        assertTrue(merged.first.any { it.name == "工资" && it.type == BillType.INCOME })
        assertTrue(merged.first.any { it.parentName == "工资" && it.name == "基本工资" && it.catename == "工资/::/基本工资" })
        assertTrue(merged.second.any { it.name == "招行信用卡" && it.typeLabel == "信用卡" })
        assertTrue(merged.second.any { it.name == "工资卡" && it.typeLabel == "资金" })
        assertTrue(merged.second.none { it.name == "净资产" || it.name == "今日免息" })
        assertTrue(merged.second.any { it.name == "旧账户保留" })
        // Books merge: default from radio only on 日常账本, missing old book preserved.
        assertTrue(m.mergedBooks.any { it.name == "日常账本" && it.isDefault })
        assertTrue(m.mergedBooks.filter { it.isDefault }.size == 1)
        assertTrue(m.mergedBooks.any { it.name == "旧账本保留" })

        assertEquals("never blind Back loops on home", 0, w.pressBackCount)
        assertTrue(w.forbiddenClicks.isEmpty())
        assertTrue(w.forbiddenTargets.isEmpty())
        assertTrue((w.clicked["餐饮"] ?: 0) <= 1)
        assertEquals(0, w.rowBodyClickCount)
    }

    @Test
    fun directCategoryActivityWorksWhenExported() {
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 500))
        val w = RealQianjiWorld(directCategoryExported = true, bookChipVisibleOnAddBill = true, useRadioboxIdForBooks = true)
        assertTrue(m.start(emptyList(), emptyList(), false))
        runToEnd(m, w)
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertFalse(m.partial)
        m.applySync(confirmPartial = false)
        assertTrue(m.mergedBooks.any { it.name == "日常账本" && it.isDefault })
    }

    @Test
    fun assetEntryPerformClickIneffectiveStillRetriesAndVerifiesBeforeCollecting() {
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 500))
        val w = RealQianjiWorld(assetFirstPerformClickIneffective = true, bookChipVisibleOnAddBill = true)
        assertTrue(m.start(emptyList(), emptyList(), false))
        runToEnd(m, w)
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertFalse(m.partial)
        assertTrue("asset entry should be verified and retried, attempts=${w.assetClickAttempts}", w.assetClickAttempts >= 2)
        assertTrue(m.diff!!.addedAccounts.any { it.name == "工资卡" })
    }

    @Test
    fun alreadyExpandedParentIsNotClickedNorCollapsedAndChildlessWorks() {
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 500))
        val w = RealQianjiWorld()
        w.expanded.add("餐饮")
        assertTrue(m.start(emptyList(), emptyList(), captureIcons = false))
        runToEnd(m, w)
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertEquals(0, w.clicked["餐饮"] ?: 0)
        assertEquals(0, w.clicked["交通"] ?: 0)
        assertTrue("餐饮" in w.expanded && "交通" in w.expanded)
        assertTrue(m.skippedAlreadyExpandedCount >= 2)
        assertTrue(w.forbiddenTargets.none { it.startsWith("COLLAPSED") })
        assertTrue(m.mergedBooks.isEmpty() || m.mergedBooks.all { it.name.isNotBlank() })
    }

    @Test
    fun longListScrollsToEndAndStopsWithoutInfiniteLoop() {
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 400, maxParentScrolls = 40))
        val w = RealQianjiWorld()
        assertTrue(m.start(emptyList(), emptyList(), captureIcons = false))
        runToEnd(m, w, maxIters = 500)
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertFalse(m.partial)
        assertTrue(m.totalSteps <= 400)
        assertTrue("最后一项通讯/美容已处理", w.clicked.containsKey("通讯") || m.processedKeys.any { it.contains("其他支出") })
        assertEquals(0, w.pressBackCount)
    }

    @Test
    fun requestStopEntersPartialPreviewBlocksDefaultApplyAndPreservesMissingOnExplicitConfirm() {
        val existingCats = listOf(CategoryItem(id = "old1", name = "老分类", type = BillType.EXPENSE))
        val m = AutoSyncMachine()
        val w = RealQianjiWorld()
        m.start(existingCats, emptyList(), captureIcons = false)
        var t = 0L
        repeat(10) {
            t += 600
            val cmds = m.step(w.obs(nowMs = t))
            for (c in cmds) w.apply(c)
        }
        m.requestStop()
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertTrue(m.partial)
        assertFalse(m.isActive)

        val stopCmds = m.step(w.obs(nowMs = t + 600))
        assertTrue(stopCmds.all { it !is SyncCommand.ClickNode && it !is SyncCommand.ScrollForward && it !is SyncCommand.ClickByViewId })
        assertNull("partial results must NOT be applied by default", m.applySync(confirmPartial = false))
        assertEquals(AutoSyncState.PREVIEW, m.state)

        val merged = m.applySync(confirmPartial = true)
        assertNotNull(merged)
        assertTrue(merged!!.first.any { it.name == "老分类" })
    }

    @Test
    fun foreignAppOrUnknownPopupStopsImmediatelyWithoutClickingAnything() {
        val m = AutoSyncMachine()
        val w = RealQianjiWorld()
        m.start(emptyList(), emptyList(), captureIcons = false)
        m.step(w.obs(nowMs = 1000))
        val cmds = m.step(w.obs(nowMs = 1600, pkg = "com.android.settings"))
        assertTrue(cmds.none { it is SyncCommand.ClickNode || it is SyncCommand.ClickParentRow || it is SyncCommand.ClickByViewId || it is SyncCommand.ClickExactLabel })
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertTrue(m.partial)

        val m2 = AutoSyncMachine()
        val w2 = RealQianjiWorld()
        m2.start(emptyList(), emptyList(), captureIcons = false)
        m2.step(w2.obs(nowMs = 1000))
        val baseRoot = w2.renderRoot()
        val popupRoot = baseRoot.copy(children = baseRoot.children + listOf(
            NodeSnapshot(text = "取消", left = 100, top = 1500, right = 300, bottom = 1580),
            NodeSnapshot(text = "确定", left = 500, top = 1500, right = 700, bottom = 1580),
        ))
        val out = m2.step(SyncObservation("com.mutangtech.qianji", popupRoot, 1000L, w2.screenW, w2.screenH))
        assertTrue(out.none { it is SyncCommand.ClickNode || it is SyncCommand.ClickByViewId })
        assertEquals(AutoSyncState.PREVIEW, m2.state)
        assertTrue(m2.partial)
    }

    @Test
    fun cancelClearsStagingAndNeverProducesApplyResult() {
        val m = AutoSyncMachine()
        val w = RealQianjiWorld()
        m.start(listOf(CategoryItem(id = "c", name = "原分类")), listOf(AccountItem(name = "原账户")))
        m.step(w.obs(nowMs = 1000))
        assertTrue(m.cancel())
        assertEquals(AutoSyncState.CANCEL, m.state)
        assertEquals(0, m.stagedCategoryCount)
        assertNull(m.applySync(confirmPartial = true))
    }

    @Test
    fun iconBoxFinderMatchesSameRowLeftIconNotNeighbor() {
        val row1Icon = NodeSnapshot(text = "", left = 20, top = 410, right = 64, bottom = 454)
        val row1Label = NodeSnapshot(text = "餐饮", left = 90, top = 404, right = 250, bottom = 460)
        val row2Icon = NodeSnapshot(text = "", left = 20, top = 530, right = 64, bottom = 574)
        val row2Label = NodeSnapshot(text = "交通", left = 90, top = 524, right = 250, bottom = 580)
        val all = listOf(row1Icon, row1Label, row2Icon, row2Label)
        val box1 = IconBoxFinder.findForLabel(row1Label, all)!!
        val box2 = IconBoxFinder.findForLabel(row2Label, all)!!
        assertEquals(410, box1.t)
        assertEquals(530, box2.t)
    }

    @Test
    fun offscreenViewPagerCategoriesAreIgnoredAndVisibleExpandedRowRead() {
        val arrow = NodeSnapshot(viewId = "pkg:id/category_item_icon_collapse", desc = "展开二级分类", left = 1275, top = 574, right = 1395, bottom = 694)
        val iconBox = NodeSnapshot(viewId = "pkg:id/icon", left = 120, top = 769, right = 240, bottom = 889)
        val textBox = NodeSnapshot(viewId = "pkg:id/text", text = "三餐", left = 130, top = 897, right = 230, bottom = 963)
        val cell = NodeSnapshot(left = 45, top = 739, right = 315, bottom = 993, children = listOf(iconBox, textBox))
        val subRv = NodeSnapshot(viewId = "pkg:id/category_item_sub_rv", left = 45, top = 739, right = 1395, bottom = 993, children = listOf(cell))
        val row1 = listOf(
            NodeSnapshot(viewId = "pkg:id/category_item_title", text = "餐饮", left = 210, top = 598, right = 318, bottom = 669),
            arrow,
            subRv,
        )
        val row2 = listOf(
            NodeSnapshot(viewId = "pkg:id/category_item_title", text = "购物", left = 210, top = 1363, right = 318, bottom = 1434),
            NodeSnapshot(viewId = "pkg:id/category_item_icon_collapse", desc = "展开二级分类", left = 1275, top = 1339, right = 1395, bottom = 1459),
        )
        val offscreenIncome = listOf("工资", "奖金", "补贴").mapIndexed { i, name ->
            NodeSnapshot(viewId = "pkg:id/category_item_title", text = name, left = 1650, top = 598 + i * 255, right = 1758, bottom = 669 + i * 255, isVisibleToUser = false)
        }
        val root = NodeSnapshot(children = row1 + row2 + offscreenIncome)
        val (parents, items) = com.qianjiassistant.app.core.sync.QianjiExtractors.extractCategories(root, com.qianjiassistant.app.core.BillType.EXPENSE, 3200, 1440)
        assertEquals(listOf("餐饮", "购物"), parents.map { it.label })
        assertTrue(parents[0].alreadyExpanded)
        assertEquals(listOf("三餐"), parents[0].children.map { it.name })
        assertTrue(parents.all { it.arrowTarget == null || it.arrowTarget.l < 1440 })
        assertTrue(items.none { it.name == "工资" || it.name == "奖金" })
    }

    @Test
    fun extractAssetsIgnoresOffscreenRowsAndPairsGroupAndIcon() {
        fun n(vid: String, text: String = "", l: Int, t: Int, r: Int, b: Int, vis: Boolean = true) =
            NodeSnapshot(viewId = vid, text = text, left = l, top = t, right = r, bottom = b, isVisibleToUser = vis)
        val nodes = listOf(
            n("pkg:id/asset_group_title", "信用卡", 45, 1214, 400, 1280),
            n("pkg:id/asset_item_name", "招行信用卡", 225, 1600, 600, 1680),
            n("pkg:id/asset_item_icon", "", 90, 1590, 210, 1710),
            n("pkg:id/asset_group_title", "资金", 45, 1869, 300, 1940),
            n("pkg:id/asset_item_name", "工资卡", 225, 2080, 409, 2160),
            n("pkg:id/asset_item_icon", "", 90, 2070, 210, 2190),
            n("pkg:id/asset_item_name", "离屏账户", 1665, 2080, 1849, 2160, vis = false),
        )
        val res = com.qianjiassistant.app.core.sync.QianjiExtractors.extractAssets(NodeSnapshot(children = nodes), 1440)
        assertEquals(listOf("招行信用卡", "工资卡"), res.accounts.map { it.name })
        assertEquals(listOf("信用卡", "资金"), res.accounts.map { it.typeLabel })
        assertEquals(1590, res.iconBoxes[res.accounts[0].key]?.t)
        assertEquals(2070, res.iconBoxes[res.accounts[1].key]?.t)
    }

    @Test
    fun plannerDoesNotHammerMainOrSchemeOnFast150msTicks() {
        val root = NodeSnapshot(
            children = listOf(NodeSnapshot(text = "加载中", left = 100, top = 800, right = 300, bottom = 850)),
        )
        val bookNav = com.qianjiassistant.app.core.sync.QianjiNavPlanner()
        bookNav.reset(com.qianjiassistant.app.core.sync.QianjiNavTarget.BOOKS)
        val uriTimes = mutableListOf<Long>()
        val mainTimes = mutableListOf<Long>()
        var t = 1_000L
        repeat(120) {
            t += 150L
            val obs = SyncObservation(
                packageName = "com.mutangtech.qianji",
                root = root,
                timestampMs = t,
                screenW = 1440,
                screenH = 3200,
            )
            val step = bookNav.step(obs)
            if (step is com.qianjiassistant.app.core.sync.QianjiNavStep.Run) {
                for (c in step.commands) {
                    when (c) {
                        is SyncCommand.OpenUri -> uriTimes.add(t)
                        SyncCommand.LaunchMainActivityDirect -> mainTimes.add(t)
                        else -> Unit
                    }
                }
            }
        }
        assertTrue(uriTimes.isNotEmpty())
        assertTrue(uriTimes.zipWithNext().all { it.second - it.first >= 2000L })
        assertTrue(mainTimes.zipWithNext().all { it.second - it.first >= 2500L })

        val accountNav = com.qianjiassistant.app.core.sync.QianjiNavPlanner()
        accountNav.reset(com.qianjiassistant.app.core.sync.QianjiNavTarget.ACCOUNTS)
        val accMainTimes = mutableListOf<Long>()
        t = 50_000L
        repeat(80) {
            t += 150L
            val obs = SyncObservation(
                packageName = "com.mutangtech.qianji",
                root = root,
                timestampMs = t,
                screenW = 1440,
                screenH = 3200,
            )
            val step = accountNav.step(obs)
            if (step is com.qianjiassistant.app.core.sync.QianjiNavStep.Run) {
                for (c in step.commands) if (c is SyncCommand.LaunchMainActivityDirect) accMainTimes.add(t)
            }
        }
        assertTrue(accMainTimes.size >= 2)
        assertTrue(accMainTimes.zipWithNext().all { it.second - it.first >= 2500L })
    }

}
