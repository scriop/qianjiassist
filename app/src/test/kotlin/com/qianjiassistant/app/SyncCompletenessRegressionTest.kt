package com.qianjiassistant.app

import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.sync.AutoSyncConfig
import com.qianjiassistant.app.core.sync.AutoSyncMachine
import com.qianjiassistant.app.core.sync.AutoSyncState
import com.qianjiassistant.app.core.sync.QianjiExtractors
import com.qianjiassistant.app.core.sync.SyncCommand
import com.qianjiassistant.app.core.sync.SyncObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCompletenessRegressionTest {

    private data class ParentSpec(
        val label: String,
        val kids: List<String>,
        val hasArrow: Boolean = true,
        val expandDelayTicks: Int = 0,
        val neverExpand: Boolean = false,
        val subRvOffsetPx: Int = 215,
    )

    private class CategoryWorld(
        private val expense: List<ParentSpec>,
        private val income: List<ParentSpec> = listOf(ParentSpec("工资", emptyList(), hasArrow = false)),
        val screenW: Int = 1440,
        val screenH: Int = 3200,
        initialFirstRowTop: Int = 520,
        val lockScroll: Boolean = false,
        initiallyExpanded: Set<Int> = emptySet(),
        private val clipBottomBadge: Boolean = false,
    ) {
        var isIncome = false
        var scrollOffsetPx = 0
        private var firstRowTopBase = initialFirstRowTop
        val expandedRows = initiallyExpanded.toMutableSet()
        private val pendingTicks = mutableMapOf<Int, Int>()
        private var ageTicks = 0
        val arrowClickCount = mutableMapOf<Int, Int>()
        val nonArrowClicks = mutableListOf<String>()
        private val arrowOwners = HashMap<String, Int>()

        private fun id(name: String) = "com.mutangtech.qianji:id/$name"

        private fun node(
            text: String = "", desc: String = "", viewId: String = "", l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0,
            click: Boolean = false, sel: Boolean = false, scroll: Boolean = false, children: List<NodeSnapshot> = emptyList(),
            cls: String = "",
        ) = NodeSnapshot(
            text = text, desc = desc, viewId = viewId, left = l, top = t, right = r, bottom = b,
            isClickable = click, isSelected = sel, isScrollable = scroll, children = children, className = cls,
        )

        private data class LaidRow(val index: Int, val spec: ParentSpec, val top: Int, val bottom: Int, val subTop: Int, val subBottom: Int)

        private fun layoutRows(): List<LaidRow> {
            val data = if (isIncome) income else expense
            var y = firstRowTopBase - scrollOffsetPx
            val out = ArrayList<LaidRow>()
            for ((idx, s) in data.withIndex()) {
                val open = idx in expandedRows
                val rowsOfCells = if (open) maxOf(1, (s.kids.size + 4) / 5) else 0
                val subH = if (open) rowsOfCells * 240 + 10 else 0
                val subTop = if (open) y + s.subRvOffsetPx else 0
                val bottom = if (open) maxOf(y + 255, subTop + subH + 20) else y + 255
                out.add(LaidRow(idx, s, y, bottom, subTop, if (open) subTop + subH else 0))
                y = bottom
            }
            return out
        }

        fun advanceAsyncLoading() {
            ageTicks++
            val done = pendingTicks.filterValues { it <= 1 }.keys.toList()
            for (i in done) pendingTicks.remove(i)
            for ((k, v) in pendingTicks.toMap()) pendingTicks[k] = v - 1
            for (i in done) expandedRows.add(i)
        }

        fun render(): NodeSnapshot {
            val kids = ArrayList<NodeSnapshot>()
            kids.add(node("支出", l = 450, t = 184, r = 720, b = 364, click = true, sel = !isIncome))
            kids.add(node("收入", l = 720, t = 184, r = 990, b = 364, click = true, sel = isIncome))
            arrowOwners.clear()
            val rvChildren = ArrayList<NodeSnapshot>()
            for (row in layoutRows()) {
                if (row.bottom <= 379 || row.top >= screenH) continue
                val labelNode = node(row.spec.label, viewId = id("category_item_title"), l = 210, t = row.top + 70, r = 450, b = row.top + 140)
                val innerPImg = node(viewId = "", l = 69, t = row.top + 74, r = 141, b = row.top + 146, cls = "android.widget.ImageView")
                val badgeClippedNow = clipBottomBadge && row.top > (screenH * 0.80).toInt()
                val iconImgs = if (row.spec.hasArrow && !badgeClippedNow) {
                    listOf(innerPImg, node(viewId = "", l = 120, t = row.top + 125, r = 165, b = row.top + 170, cls = "android.widget.ImageView"))
                } else {
                    listOf(innerPImg)
                }
                val iconNode = node(viewId = id("category_item_icon_view"), l = 45, t = row.top + 50, r = 165, b = row.top + 170, children = iconImgs)
                val rowChildren = ArrayList<NodeSnapshot>(listOf(labelNode, iconNode))
                if (row.spec.hasArrow) {
                    val arrowNode = node(desc = "展开二级分类", viewId = id("category_item_icon_collapse"), l = 1275, t = row.top + 55, r = 1395, b = row.top + 175, sel = row.index in expandedRows)
                    rowChildren.add(arrowNode)
                    arrowOwners["${arrowNode.left},${arrowNode.top},${arrowNode.right},${arrowNode.bottom}"] = row.index
                }
                if (row.index in expandedRows) {
                    val cells = ArrayList<NodeSnapshot>()
                    val positions = row.spec.kids.mapIndexed { i, name -> Triple(i, name, false) } +
                        listOf(Triple(row.spec.kids.size, "添加子类", true))
                    for ((i, name, isAdd) in positions) {
                        val col = i % 5
                        val line = i / 5
                        val cl = 45 + col * 270
                        val ct = row.subTop + line * 240
                        val iconInner = node(viewId = "", l = cl + 99, t = ct + 39, r = cl + 171, b = ct + 111)
                        val iconOuter = node(viewId = id("icon"), l = cl + 75, t = ct + 15, r = cl + 195, b = ct + 135, children = listOf(iconInner))
                        if (isAdd) {
                            cells.add(node(l = cl, t = ct, r = cl + 270, b = ct + 240, click = true, children = listOf(iconOuter, node(text = "添加子类", l = cl + 20, t = ct + 145, r = cl + 250, b = ct + 205))))
                        } else {
                            cells.add(node(l = cl, t = ct, r = cl + 270, b = ct + 240, click = true, children = listOf(iconOuter, node(name, viewId = id("text"), l = cl + 60, t = ct + 145, r = cl + 210, b = ct + 205))))
                        }
                    }
                    rowChildren.add(node(viewId = id("category_item_sub_rv"), l = 45, t = row.subTop, r = 1395, b = row.subBottom, children = cells))
                }
                rvChildren.add(node(l = 0, t = row.top, r = screenW, b = row.bottom, children = rowChildren))
            }
            kids.add(node(viewId = id("manage_category_recyclerview"), l = 0, t = 379, r = screenW, b = screenH, scroll = true, children = rvChildren))
            return node(viewId = "android:id/content", l = 0, t = 0, r = screenW, b = screenH, children = kids)
        }

        fun apply(cmd: SyncCommand): List<SyncCommand>? {
            when (cmd) {
                is SyncCommand.ClickParentRow -> {
                    val rows = layoutRows()
                    val match = rows.minByOrNull { kotlin.math.abs(it.top - cmd.target.t) }
                    if (match != null && kotlin.math.abs(match.top - cmd.target.t) <= 50 && cmd.target.r - cmd.target.l >= screenW * 0.5) {
                        val idx = match.index
                        arrowClickCount[idx] = (arrowClickCount[idx] ?: 0) + 1
                        val spec = (if (isIncome) income else expense)[idx]
                        if (idx in expandedRows) {
                            nonArrowClicks.add("COLLAPSED_EXPANDED_PARENT:${match.index}")
                        } else if (!spec.neverExpand && idx !in pendingTicks) {
                            if (spec.expandDelayTicks <= 0) expandedRows.add(idx) else pendingTicks[idx] = spec.expandDelayTicks
                        }
                    } else {
                        nonArrowClicks.add("unmatched-parent-row@${cmd.target.t}")
                    }
                }
                is SyncCommand.ClickNode -> {
                    if (cmd.target.viewId.endsWith("category_item_icon_collapse")) {
                        val key = "${cmd.target.l},${cmd.target.t},${cmd.target.r},${cmd.target.b}"
                        val idx = arrowOwners[key]
                        if (idx == null) {
                            nonArrowClicks.add("unmatched-arrow@${cmd.target.cy}")
                            return null
                        }
                        arrowClickCount[idx] = (arrowClickCount[idx] ?: 0) + 1
                        val spec = (if (isIncome) income else expense)[idx]
                        if (!spec.neverExpand && idx !in expandedRows && idx !in pendingTicks) {
                            if (spec.expandDelayTicks <= 0) expandedRows.add(idx) else pendingTicks[idx] = spec.expandDelayTicks
                        }
                    } else {
                        nonArrowClicks.add(cmd.target.label)
                    }
                }
                SyncCommand.ScrollForward -> {
                    if (!lockScroll) scrollOffsetPx += 800
                }
                SyncCommand.ScrollBackward -> {
                    if (!lockScroll) scrollOffsetPx = (scrollOffsetPx - 800).coerceAtLeast(0)
                }
                is SyncCommand.ClickExactLabel -> when (cmd.label) {
                    "收入" -> { isIncome = true; scrollOffsetPx = 0 }
                    "支出" -> { isIncome = false; scrollOffsetPx = 0 }
                }
                else -> Unit
            }
            return null
        }

        fun obs(now: Long) = SyncObservation(
            packageName = "com.mutangtech.qianji",
            root = render(),
            timestampMs = now,
            screenW = screenW,
            screenH = screenH,
            commandOk = true,
            activityClassName = "com.mutangtech.qianji.ui.category.manage.CategoryManageActivity",
        )
    }

    private fun runUntilCategoryPhaseEnds(m: AutoSyncMachine, w: CategoryWorld, maxIters: Int = 300, stepMs: Long = 600L): Long {
        var t = 20_000L
        var i = 0
        while (m.isActive && m.state in setOf(
                AutoSyncState.EXPENSE_PARENTS, AutoSyncState.EXPENSE_CHILDREN,
                AutoSyncState.INCOME_PARENTS, AutoSyncState.INCOME_CHILDREN,
            ) && i < maxIters
        ) {
            i++
            t += stepMs
            w.advanceAsyncLoading()
            val cmds = m.step(w.obs(t))
            for (c in cmds) w.apply(c)
        }
        return t
    }

    @Test
    fun arrowBelowViewportIsScrolledIntoViewInsteadOfBeingTreatedAsChildless() {
        val spec = listOf(ParentSpec("底部箭头类", listOf("子甲", "子乙")))
        val w = CategoryWorld(spec, initialFirstRowTop = 3060)
        val first = QianjiExtractors.extractCategories(w.render(), BillType.EXPENSE, w.screenH, w.screenW).first.first()
        assertTrue(first.hasArrowNode)
        assertNull(first.arrowTarget)

        val m = AutoSyncMachine(AutoSyncConfig(childExpandTimeoutMs = 30_000))
        m.start(emptyList(), emptyList(), captureIcons = false)
        var t = 21_000L
        var sawForwardBeforeClick = false
        for (i in 0 until 12) {
            t += 600L
            val cmds = m.step(w.obs(t))
            val hasClick = cmds.any { it is SyncCommand.ClickNode }
            val hasForward = cmds.any { it is SyncCommand.ScrollForward }
            if (hasForward && !hasClick) sawForwardBeforeClick = true
            assertFalse("off-screen arrow must not be clicked at step $i: $cmds", hasClick)
            for (c in cmds) w.apply(c)
            if (sawForwardBeforeClick) break
        }
        assertTrue("arrow not in safe area must scroll rather than click/skip", sawForwardBeforeClick)

        runUntilCategoryPhaseEnds(m, w)
        val staged = m.stagedCategoriesSnapshot()
        assertTrue(staged.any { it.parentName == "底部箭头类" && it.name == "子甲" })
        assertTrue(staged.any { it.parentName == "底部箭头类" && it.name == "子乙" })
        assertTrue(m.partialFailures.joinToString(";") { it }, m.partialFailures.isEmpty())
        assertFalse(m.partial)
    }

    @Test
    fun iconBadgeStructureDistinguishesChildlessFromHasChildren() {
        fun img(t: Int) = NodeSnapshot(viewId = "", className = "android.widget.ImageView", left = 60, top = t, right = 130, bottom = t + 70)
        fun arrow(t: Int, selected: Boolean) = NodeSnapshot(viewId = "pkg:id/category_item_icon_collapse", left = 1275, top = t, right = 1395, bottom = t + 120, isSelected = selected)
        val rvChildren = listOf(
            // Arrow node exists, but icon_view only has 1 ImageView (no badge): treat as childless, never click.
            NodeSnapshot(left = 0, top = 500, right = 1440, bottom = 740, children = listOf(
                NodeSnapshot(viewId = "pkg:id/category_item_title", text = "无角标类", left = 210, top = 540, right = 400, bottom = 610),
                NodeSnapshot(viewId = "pkg:id/category_item_icon_view", left = 45, top = 520, right = 165, bottom = 640, children = listOf(img(550))),
                arrow(530, false),
            )),
            // icon_view has icon + badge (2 ImageViews): has children.
            NodeSnapshot(left = 0, top = 740, right = 1440, bottom = 980, children = listOf(
                NodeSnapshot(viewId = "pkg:id/category_item_title", text = "有角标类", left = 210, top = 780, right = 400, bottom = 850),
                NodeSnapshot(viewId = "pkg:id/category_item_icon_view", left = 45, top = 760, right = 165, bottom = 880, children = listOf(img(790), img(820))),
                arrow(770, false),
            )),
        )
        val root = NodeSnapshot(children = listOf(
            NodeSnapshot(viewId = "pkg:id/manage_category_recyclerview", left = 0, top = 379, right = 1440, bottom = 3200, children = rvChildren)
        ))
        val parents = QianjiExtractors.extractCategories(root, BillType.EXPENSE, 3200, 1440).first
        assertEquals(listOf("无角标类", "有角标类"), parents.map { it.label })
        assertFalse(parents[0].canExpandSubcategories)
        assertTrue(parents[1].canExpandSubcategories)
        assertTrue(!parents[0].alreadyExpanded)
    }

    @Test
    fun crossScreenMapAccumulatesChildrenPushedBelowFold() {
        val specs = listOf(
            ParentSpec("大父类", (1..15).map { "子类$it" }, subRvOffsetPx = 200),
            ParentSpec("邻父类", listOf("邻子一")),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 420)
        val m = AutoSyncMachine(AutoSyncConfig())
        m.start(emptyList(), emptyList(), captureIcons = false)
        runUntilCategoryPhaseEnds(m, w, maxIters = 300, stepMs = 500L)
        val staged = m.stagedCategoriesSnapshot()
        for (i in 1..15) {
            assertTrue("子类$i should be staged via cross-screen map", staged.any { it.parentName == "大父类" && it.name == "子类$i" })
        }
        assertTrue(staged.any { it.parentName == "邻父类" && it.name == "邻子一" })
        assertFalse(m.partial)
    }

    @Test
    fun subRvMoreThan600pxBelowTitleStillBindsStructurallyToOwnParent() {
        val specs = listOf(
            ParentSpec("自定义父甲", listOf("独有子一", "独有子二"), subRvOffsetPx = 700),
            ParentSpec("自定义父乙", listOf("邻类子项")),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 420, initiallyExpanded = setOf(0, 1))
        val (parents, _) = QianjiExtractors.extractCategories(w.render(), BillType.EXPENSE, w.screenH, w.screenW)
        assertEquals(listOf("自定义父甲", "自定义父乙"), parents.map { it.label })
        assertTrue(parents[0].alreadyExpanded)
        assertEquals(listOf("独有子一", "独有子二"), parents[0].children.map { it.name })
        assertFalse("neighbor's sub_rv must not leak", parents[0].children.any { it.name == "邻类子项" })
    }

    @Test
    fun sameNameChildrenUnderDifferentParentsAndDuplicateLabelsAreNotDropped() {
        val specs = listOf(
            ParentSpec("交通", listOf("过路费", "打车")),
            ParentSpec("汽车", listOf("过路费", "洗车")),
            ParentSpec("同名类", listOf("甲")),
            ParentSpec("同名类", listOf("乙")),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 460)
        val m = AutoSyncMachine(AutoSyncConfig())
        m.start(emptyList(), emptyList(), captureIcons = false)
        runUntilCategoryPhaseEnds(m, w)
        val staged = m.stagedCategoriesSnapshot()
        assertTrue(staged.any { it.parentName == "交通" && it.name == "过路费" })
        assertTrue(staged.any { it.parentName == "汽车" && it.name == "过路费" })
        assertTrue("first same-label parent child kept", staged.any { it.parentName == "同名类" && it.name == "甲" })
        assertTrue("second same-label parent child kept", staged.any { it.parentName == "同名类" && it.name == "乙" })
    }

    @Test
    fun slowAsyncExpansionWaitsForContentAndReadsChildrenWhenReady() {
        val specs = listOf(
            ParentSpec("慢展开类", listOf("慢子一", "慢子二"), expandDelayTicks = 7),
            ParentSpec("无箭头类", emptyList(), hasArrow = false),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 480)
        val m = AutoSyncMachine(AutoSyncConfig(childExpandTimeoutMs = 40_000))
        m.start(emptyList(), emptyList(), captureIcons = false)

        var t = 20_000L
        repeat(5) {
            t += 600
            w.advanceAsyncLoading()
            for (c in m.step(w.obs(t))) w.apply(c)
        }
        assertTrue(m.state == AutoSyncState.EXPENSE_CHILDREN || m.state == AutoSyncState.EXPENSE_PARENTS)
        assertFalse("slow load must still stay non-partial while within timeout", m.partial)
        assertEquals("slow-loading arrow must not be double-clicked", 1, w.arrowClickCount.values.sum())

        runUntilCategoryPhaseEnds(m, w)
        val staged = m.stagedCategoriesSnapshot()
        assertTrue(staged.any { it.parentName == "慢展开类" && it.name == "慢子一" })
        assertTrue(staged.any { it.parentName == "慢展开类" && it.name == "慢子二" })
        assertTrue("no-arrow parent kept too", staged.any { it.name == "无箭头类" && it.parentName == null })
        assertFalse(m.partialFailures.joinToString(";") { it }, m.partial)
        assertEquals(1, w.arrowClickCount.values.sum())
    }

    @Test
    fun expandTimeoutRecordsPartialFailureAndBlocksDefaultApplyAndMissingIconsPreserved() {
        val existing = listOf(
            CategoryItem(id = "old1", name = "本地老分类", type = BillType.EXPENSE, iconFileName = "icon_old_keep.png"),
        )
        val specs = listOf(
            ParentSpec("打不开的父类", listOf("隐藏子类"), hasArrow = true, neverExpand = true),
            ParentSpec("正常父类", listOf("正常子类"), hasArrow = true),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 480)
        val m = AutoSyncMachine(AutoSyncConfig(childExpandTimeoutMs = 2_500L))
        m.start(existing, emptyList(), captureIcons = false)

        runUntilCategoryPhaseEnds(m, w)
        assertTrue("timeout must mark machine partial", m.partial)
        assertTrue("partial failure reason recorded: ${m.partialFailures}", m.partialFailures.any { it.contains("打不开的父类") })
        assertTrue("normal parent after failed one still processed", m.stagedCategoriesSnapshot().any { it.parentName == "正常父类" && it.name == "正常子类" })

        m.requestStop()
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertNull("partial result must not be applied without explicit confirm", m.applySync(confirmPartial = false))

        val merged = m.applySync(confirmPartial = true)
        assertNotNull(merged)
        val oldKept = merged!!.first.firstOrNull { it.name == "本地老分类" }
        assertNotNull(oldKept)
        assertEquals("existing icon file must be preserved", "icon_old_keep.png", oldKept!!.iconFileName)
    }

    @Test
    fun transientNonCategoryFramesAfterArrivalNeverReopenSchemeOrClickBlindly() {
        val specs = (1..10).map { ParentSpec("稳定父$it", listOf("子$it")) }
        val w = CategoryWorld(specs, initialFirstRowTop = 460)
        val m = AutoSyncMachine(AutoSyncConfig())
        m.start(emptyList(), emptyList(), captureIcons = false)
        var t = 20_000L
        repeat(8) {
            t += 600L
            for (c in m.step(w.obs(t))) w.apply(c)
        }

        val transientRoot = NodeSnapshot(children = listOf(
            NodeSnapshot(text = "加载中", left = 100, top = 600, right = 300, bottom = 660),
        ))
        repeat(6) {
            t += 600L
            val cmds = m.step(SyncObservation("com.mutangtech.qianji", transientRoot, t, 1440, 3200, commandOk = true, activityClassName = "com.mutangtech.qianji.ui.category.manage.CategoryManageActivity"))
            assertTrue("transient frame must emit no commands: $cmds state=${m.state} msg=${m.statusMessage}", cmds.isEmpty())
            assertTrue("expected expense state, got state=${m.state} partial=${m.partial} msg=${m.statusMessage} staged=${m.stagedCategoriesSnapshot().size}", m.state == AutoSyncState.EXPENSE_PARENTS || m.state == AutoSyncState.EXPENSE_CHILDREN)
        }
        assertFalse(m.partial)

        runUntilCategoryPhaseEnds(m, w, maxIters = 200)
        val staged = m.stagedCategoriesSnapshot()
        for (i in 1..10) {
            assertTrue(staged.any { it.name == "子$i" })
        }
        assertFalse(m.partial)
    }

    @Test
    fun bottomClippedBadgeRowIsNotConfirmedChildlessBeforeScrollingIntoFullView() {
        val tall = ParentSpec("前置高父类", (1..8).map { "前子$it" })
        val target = ParentSpec("底部入屏类", listOf("真子甲", "真子乙"), subRvOffsetPx = 220)
        val w = CategoryWorld(
            listOf(tall, target),
            initialFirstRowTop = 460,
            initiallyExpanded = setOf(0),
            clipBottomBadge = true,
        )
        val m = AutoSyncMachine(AutoSyncConfig())
        m.start(emptyList(), emptyList(), captureIcons = false)
        runUntilCategoryPhaseEnds(m, w, maxIters = 120, stepMs = 500L)
        val staged = m.stagedCategoriesSnapshot()
        assertTrue(staged.any { it.parentName == "底部入屏类" && it.name == "真子甲" })
        assertTrue(staged.any { it.parentName == "底部入屏类" && it.name == "真子乙" })
        assertFalse(m.partial)
    }

    @Test
    fun expansionUsesOnlyParentRowClickAndBacksOutOfSubmitCatePageWithoutSaving() {
        val specs = listOf(
            ParentSpec("安全父一", listOf("安子一")),
            ParentSpec("安全父二", listOf("安子二")),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 480)
        val m = AutoSyncMachine(AutoSyncConfig())
        m.start(emptyList(), emptyList(), captureIcons = false)
        var t = 20_000L
        val emitted = mutableListOf<SyncCommand>()
        var sawExpandCommand = false
        while (m.isActive && m.state in setOf(AutoSyncState.EXPENSE_PARENTS, AutoSyncState.EXPENSE_CHILDREN)) {
            t += 500L
            val cmds = m.step(w.obs(t))
            emitted.addAll(cmds)
            for (c in cmds) w.apply(c)
            if (cmds.any { it is SyncCommand.ClickParentRow }) sawExpandCommand = true
            if (sawExpandCommand && m.state in setOf(AutoSyncState.EXPENSE_PARENTS, AutoSyncState.EXPENSE_CHILDREN)) {
                if (w.expandedRows.size >= 2 && emitted.size >= 4) break
            }
        }
        assertTrue("ClickParentRow used for expansion", emitted.any { it is SyncCommand.ClickParentRow })
        assertTrue("no coordinate ClickNode arrow taps used", emitted.none { it is SyncCommand.ClickNode })

        val editRoot = NodeSnapshot(children = listOf(
            NodeSnapshot(text = "保存", left = 1100, top = 2900, right = 1350, bottom = 3020, isClickable = true),
            NodeSnapshot(text = "图标网格", left = 100, top = 400, right = 500, bottom = 480),
        ))
        val backCmds = m.step(SyncObservation("com.mutangtech.qianji", editRoot, t + 600, 1440, 3200, activityClassName = "com.mutangtech.qianji.ui.category.submit.SubmitCateAct"))
        assertEquals(listOf(SyncCommand.PressBack), backCmds)
        assertTrue(m.partial)
        assertNull(m.applySync(confirmPartial = false))
    }

    @Test
    fun globalTimeoutAndCancelNeverFakeFullSyncAndNeverModifyExistingData() {
        val specs = listOf(ParentSpec("慢任务", listOf("子一", "子二"), expandDelayTicks = 30))
        val w = CategoryWorld(specs, initialFirstRowTop = 480)
        val m = AutoSyncMachine(AutoSyncConfig(maxDurationMs = 1_800L, childExpandTimeoutMs = 20_000L))
        m.start(listOf(CategoryItem(id = "o", name = "原分类")), emptyList(), captureIcons = false)
        var t = 1_000L
        repeat(10) {
            t += 600
            val cmds = m.step(w.obs(t))
            for (c in cmds) w.apply(c)
            if (m.state == AutoSyncState.PREVIEW) return@repeat
        }
        assertEquals(AutoSyncState.PREVIEW, m.state)
        assertTrue(m.partial)
        assertNull(m.applySync(confirmPartial = false))

        val m2 = AutoSyncMachine()
        m2.start(listOf(CategoryItem(id = "o", name = "原分类")), listOf(AccountItem(name = "原账户")))
        assertTrue(m2.cancel())
        assertEquals(AutoSyncState.CANCEL, m2.state)
        assertEquals(0, m2.stagedCategoryCount)
        assertNull(m2.applySync(confirmPartial = true))
    }

    @Test
    fun unchangedPageDoesNotEndBeforeProcessingUnprocessedVisibleParents() {
        val specs = listOf(
            ParentSpec("静止甲", listOf("甲一")),
            ParentSpec("静止乙", listOf("乙一")),
            ParentSpec("静止丙", listOf("丙一")),
        )
        val w = CategoryWorld(specs, initialFirstRowTop = 480, lockScroll = true)
        val m = AutoSyncMachine(AutoSyncConfig(maxSteps = 160))
        m.start(emptyList(), emptyList(), captureIcons = false)
        runUntilCategoryPhaseEnds(m, w, maxIters = 160)
        val staged = m.stagedCategoriesSnapshot()
        for ((p, c) in listOf("静止甲" to "甲一", "静止乙" to "乙一", "静止丙" to "丙一")) {
            assertTrue("expected $p/$c in staged", staged.any { it.parentName == p && it.name == c })
        }
        assertTrue(w.nonArrowClicks.isEmpty())
    }
}
