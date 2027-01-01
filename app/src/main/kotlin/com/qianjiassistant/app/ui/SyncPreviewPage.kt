package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AccountReviewItem
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.BookReviewItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.ReviewCategoryEdits
import com.qianjiassistant.app.core.IconLibraryMatcher
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.core.SyncReviewModel
import com.qianjiassistant.app.core.SyncReviewStatus
import com.qianjiassistant.app.core.encodeFileOverride
import com.qianjiassistant.app.core.expandDeletedCategories
import com.qianjiassistant.app.core.planCategoryIconOverrides
import com.qianjiassistant.app.core.planAccountIconOverrides
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.AutoSyncController
import com.qianjiassistant.app.service.AutoSyncUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Error
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.icon.symbol.NotesFill
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SyncPreviewPage(
    store: LocalStore,
    syncState: AutoSyncUiState,
    onBack: () -> Unit,
    onOpenResyncWizard: () -> Unit,
    edits: ReviewCategoryEdits = ReviewCategoryEdits(),
    onEditsChange: (ReviewCategoryEdits) -> Unit = {},
    onOpenIconPicker: (IconPickerSession) -> Unit = {},
    actionHost: CategoryActionHostState = remember { CategoryActionHostState() },
    onPickAlbum: ((android.net.Uri?) -> Unit) -> Unit = {},
    onDraftOverrideFileCreated: (String) -> Unit = {},
    backdrop: top.yukonga.miuix.kmp.blur.Backdrop? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existingCategories by store.categories.collectAsState()
    val existingAccounts by store.accounts.collectAsState()
    val existingBooks by store.books.collectAsState()
    val editsState = rememberUpdatedState(edits)
    val onEditsChangeState = rememberUpdatedState(onEditsChange)

    val model = remember(
        syncState.previewSessionId,
        syncState.stagedCategories,
        syncState.stagedAccounts,
        syncState.stagedBooks,
        syncState.partial,
        syncState.partialFailureDetails,
        syncState.statusMessage,
        existingCategories,
        existingAccounts,
        existingBooks,
        edits,
    ) {
        SyncReviewLogic.build(
            existingCategories = existingCategories,
            existingAccounts = existingAccounts,
            existingBooks = existingBooks,
            stagedCategories = syncState.stagedCategories,
            stagedAccounts = syncState.stagedAccounts,
            stagedBooks = syncState.stagedBooks,
            partial = syncState.partial,
            partialFailureDetails = syncState.partialFailureDetails,
            statusMessage = syncState.statusMessage,
            edits = edits,
        )
    }

    val previewSessionId = syncState.previewSessionId
    var selectedTab by rememberSaveable(previewSessionId) { mutableIntStateOf(0) }
    var filterOnlyChanges by rememberSaveable(previewSessionId) { mutableStateOf(false) }
    var expenseExpandedKey by rememberSaveable(previewSessionId) { mutableStateOf<String?>(null) }
    var incomeExpandedKey by rememberSaveable(previewSessionId) { mutableStateOf<String?>(null) }
    var confirmGateChecked by rememberSaveable(previewSessionId) { mutableStateOf(false) }

    var pendingDeleteKey by remember { mutableStateOf<String?>(null) }
    var pendingDeleteIsCat by remember { mutableStateOf(true) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var discardInFlight by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { actionHost.sheetVisible = false }
    }

    val visibleExpenseGroups = remember(model, filterOnlyChanges) {
        SyncReviewLogic.visibleCategoryGroups(model.expenseGroups, filterOnlyChanges)
    }
    val visibleIncomeGroups = remember(model, filterOnlyChanges) {
        SyncReviewLogic.visibleCategoryGroups(model.incomeGroups, filterOnlyChanges)
    }
    val effectiveExpenseExpanded = remember(expenseExpandedKey, visibleExpenseGroups) {
        SyncReviewLogic.resolveExpandedRootKey(expenseExpandedKey, visibleExpenseGroups)
    }
    val effectiveIncomeExpanded = remember(incomeExpandedKey, visibleIncomeGroups) {
        SyncReviewLogic.resolveExpandedRootKey(incomeExpandedKey, visibleIncomeGroups)
    }

    val catStatusByKey = remember(model) {
        buildMap<String, SyncReviewStatus> {
            model.expenseGroups.forEach { g -> put(g.root.key, g.root.status); g.children.forEach { put(it.key, it.status) } }
            model.incomeGroups.forEach { g -> put(g.root.key, g.root.status); g.children.forEach { put(it.key, it.status) } }
            model.orphanCategories.forEach { put(it.key, it.status) }
        }
    }

    val allModelCategories = remember(model) {
        buildList {
            model.expenseGroups.forEach { g -> add(g.root.item); addAll(g.children.map { it.item }) }
            model.incomeGroups.forEach { g -> add(g.root.item); addAll(g.children.map { it.item }) }
            model.orphanCategories.forEach { add(it.item) }
        }.distinctBy { it.key }
    }

    val sheetCategoryItem: CategoryItem? = if (actionHost.isCategory) {
        allModelCategories.firstOrNull { it.key == actionHost.targetKey }
    } else null
    val sheetAccountItem: AccountItem? = if (!actionHost.isCategory) {
        (model.accountGroups.flatMap { it.items }.map { it.item } + model.missingKeptAccounts.map { it.item })
            .firstOrNull { it.name == actionHost.targetKey }
    } else null

    val scrollBehavior = MiuixScrollBehavior()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val applyEnabled = syncState.isPreview && !applying && !actionHost.busy &&
        SyncReviewLogic.canApplyReview(model.partial, model.orphanCategories.isNotEmpty(), confirmGateChecked)

    fun openCategorySheet(item: CategoryItem) {
        actionHost.targetKey = item.key
        actionHost.isCategory = true
        actionHost.sheetVisible = true
    }

    fun openAccountSheet(item: AccountItem) {
        actionHost.targetKey = item.name
        actionHost.isCategory = false
        actionHost.sheetVisible = true
    }

    fun launchIconPickerForTarget(targetKey: String, isCategory: Boolean) {
        if (actionHost.busy) return
        scope.launch {
            val itemCat = allModelCategories.firstOrNull { it.key == targetKey }
            val itemAcc = (model.accountGroups.flatMap { it.items }.map { it.item } + model.missingKeptAccounts.map { it.item })
                .firstOrNull { it.name == targetKey }
            val currentOverride = itemCat?.iconOverride ?: itemAcc?.iconOverride
            val initialFile = withContext(Dispatchers.IO) {
                currentOverrideAssetFile(currentOverride) ?: if (isCategory) {
                    itemCat?.let { IconLibraryMatcher.categoryIcon(it, AssetIconIndex.categories(context)) }
                } else itemAcc?.let { IconLibraryMatcher.accountIcon(it, AssetIconIndex.accounts(context), AssetIconIndex.banks(context)) }
            }
            actionHost.sheetVisible = false
            onOpenIconPicker(
                IconPickerSession(
                    requestId = UUID.randomUUID().toString(),
                    isCategory = isCategory,
                    targetKey = targetKey,
                    initialAssetFile = initialFile,
                    onSelected = { ov ->
                        val cur = editsState.value
                        onEditsChangeState.value(
                            if (isCategory) cur.copy(categoryIconOverrides = cur.categoryIconOverrides + (targetKey to ov))
                            else cur.copy(accountIconOverrides = cur.accountIconOverrides + (targetKey to ov))
                        )
                        actionHost.targetKey = targetKey
                        actionHost.isCategory = isCategory
                        actionHost.sheetVisible = true
                    },
                ),
            )
        }
    }

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = "同步结果核对",
                onBack = onBack,
                isContentScrolled = false,
                scrollBehavior = scrollBehavior,
                backdrop = pageBackdrop,
                actions = {
                    TextButton(
                        text = "重新同步",
                        onClick = onOpenResyncWizard,
                        minWidth = 0.dp,
                        minHeight = 44.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor)
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { if (!discardInFlight) showDiscardDialog = true },
                        enabled = syncState.isPreview && !applying,
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                    ) { Text("放弃结果", style = MiuixTheme.textStyles.button) }
                    Button(
                        onClick = {
                            if (applying || !applyEnabled) return@Button
                            applying = true
                            scope.launch {
                                val ok = try {
                                    AutoSyncController.applyReviewedSync(store, confirmPartial = confirmGateChecked, edits = editsState.value)
                                } catch (_: Exception) { false }
                                applying = false
                                if (ok) {
                                    store.emitMessage("已应用同步结果（原有缺失项已保留）")
                                    onBack()
                                } else {
                                    store.emitMessage("应用同步未完成：请先勾选确认开关或检查同步状态，核对草稿已保留")
                                }
                            }
                        },
                        enabled = applyEnabled,
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("应用同步", style = MiuixTheme.textStyles.button) }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() + 12.dp,
                ),
        ) {
            if (!syncState.isPreview) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "当前没有待核对的同步结果。暂存结果可能已应用或放弃，请返回后重新同步。",
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                SummaryHeader(
                    model = model,
                    partial = syncState.partial,
                    statusMessage = syncState.statusMessage,
                    confirmGateChecked = confirmGateChecked,
                    onConfirmGateChange = { confirmGateChecked = it },
                    onUndoEdits = { onEditsChange(ReviewCategoryEdits()) },
                )

                CapsuleSegmentedTabs(
                    tabs = listOf("支出分类", "收入分类", "账户", "账本"),
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                    backdrop = null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
                )

                if (selectedTab < 3) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp),
                        insideMargin = PaddingValues(vertical = 2.dp),
                    ) {
                        SwitchPreference(
                            title = "只看新增、更新和未返回项",
                            checked = filterOnlyChanges,
                            onCheckedChange = { filterOnlyChanges = it },
                        )
                    }
                }

                when (selectedTab) {
                    0 -> {
                        val orphanItems = remember(model, filterOnlyChanges) {
                            SyncReviewLogic.orphansForType(model, BillType.EXPENSE)
                                .filter { !filterOnlyChanges || it.status != SyncReviewStatus.UNCHANGED }
                                .map { it.item }
                        }
                        CategoryHierarchyGrid(
                            title = if (syncState.partial) "支出层级 · 含本地保留项" else "支出分类层级",
                            groups = visibleExpenseGroups.map { g -> GridCategoryGroup(GridCategoryCell(g.root.item, g.root.status), g.children.map { GridCategoryCell(it.item, it.status) }) },
                            expandedKey = effectiveExpenseExpanded,
                            onExpandedChange = { expenseExpandedKey = it },
                            onOpenCategory = { item -> openCategorySheet(item) },
                            onManageRoot = {
                                val key = effectiveExpenseExpanded ?: visibleExpenseGroups.firstOrNull()?.root?.key
                                val root = visibleExpenseGroups.firstOrNull { it.root.key == key }?.root?.item
                                if (root != null) openCategorySheet(root)
                            },
                            onAutoMatch = {
                                scope.launch {
                                    if (actionHost.busy) return@launch
                                    actionHost.busy = true
                                    try {
                                        val items = allModelCategories.filter { it.type == BillType.EXPENSE }
                                        val plan = withContext(Dispatchers.IO) {
                                            planCategoryIconOverrides(items, AssetIconIndex.categories(context), assetAvailableImageFiles(context))
                                        }
                                        val cur = editsState.value
                                        onEditsChange(cur.copy(categoryIconOverrides = cur.categoryIconOverrides + plan.overrides))
                                        store.emitMessage("支出自动配图：新配 ${plan.matchedCount}，跳过自定义 ${plan.skippedCustomCount}，未匹配 ${plan.unmatchedCount}（可撤销）")
                                    } finally {
                                        actionHost.busy = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            badgeText = { item -> catStatusByKey[item.key]?.badge },
                            showChildDot = true,
                            orphans = orphanItems,
                            failureDetails = model.partialFailureDetails,
                            scrollBehavior = scrollBehavior,
                        )
                    }
                    1 -> {
                        val orphanItems = remember(model, filterOnlyChanges) {
                            SyncReviewLogic.orphansForType(model, BillType.INCOME)
                                .filter { !filterOnlyChanges || it.status != SyncReviewStatus.UNCHANGED }
                                .map { it.item }
                        }
                        CategoryHierarchyGrid(
                            title = if (syncState.partial) "收入层级 · 含本地保留项" else "收入分类层级",
                            groups = visibleIncomeGroups.map { g -> GridCategoryGroup(GridCategoryCell(g.root.item, g.root.status), g.children.map { GridCategoryCell(it.item, it.status) }) },
                            expandedKey = effectiveIncomeExpanded,
                            onExpandedChange = { incomeExpandedKey = it },
                            onOpenCategory = { item -> openCategorySheet(item) },
                            onManageRoot = {
                                val key = effectiveIncomeExpanded ?: visibleIncomeGroups.firstOrNull()?.root?.key
                                val root = visibleIncomeGroups.firstOrNull { it.root.key == key }?.root?.item
                                if (root != null) openCategorySheet(root)
                            },
                            onAutoMatch = {
                                scope.launch {
                                    if (actionHost.busy) return@launch
                                    actionHost.busy = true
                                    try {
                                        val items = allModelCategories.filter { it.type == BillType.INCOME }
                                        val plan = withContext(Dispatchers.IO) {
                                            planCategoryIconOverrides(items, AssetIconIndex.categories(context), assetAvailableImageFiles(context))
                                        }
                                        val cur = editsState.value
                                        onEditsChange(cur.copy(categoryIconOverrides = cur.categoryIconOverrides + plan.overrides))
                                        store.emitMessage("收入自动配图：新配 ${plan.matchedCount}，跳过自定义 ${plan.skippedCustomCount}，未匹配 ${plan.unmatchedCount}（可撤销）")
                                    } finally {
                                        actionHost.busy = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            badgeText = { item -> catStatusByKey[item.key]?.badge },
                            showChildDot = true,
                            orphans = orphanItems,
                            failureDetails = model.partialFailureDetails,
                            scrollBehavior = scrollBehavior,
                        )
                    }
                    2 -> AccountReviewTab(
                        model = model,
                        filterOnlyChanges = filterOnlyChanges,
                        busy = actionHost.busy,
                        onAutoMatch = {
                            scope.launch {
                                if (actionHost.busy) return@launch
                                actionHost.busy = true
                                try {
                                    val items = model.accountGroups.flatMap { g -> g.items.map { it.item } } + model.missingKeptAccounts.map { it.item }
                                    val plan = withContext(Dispatchers.IO) {
                                        planAccountIconOverrides(
                                            items,
                                            AssetIconIndex.accounts(context),
                                            AssetIconIndex.banks(context),
                                            assetAvailableImageFiles(context),
                                        )
                                    }
                                    val cur = editsState.value
                                    onEditsChange(cur.copy(accountIconOverrides = cur.accountIconOverrides + plan.overrides))
                                    store.emitMessage("账户自动配图：新配 ${plan.matchedCount}，跳过自定义 ${plan.skippedCustomCount}，未匹配 ${plan.unmatchedCount}（可撤销）")
                                } finally {
                                    actionHost.busy = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).nestedScroll(scrollBehavior.nestedScrollConnection),
                        onOpenItem = { openAccountSheet(it.item) },
                    )
                    3 -> BookReviewTab(
                        model = model,
                        filterOnlyChanges = filterOnlyChanges,
                        modifier = Modifier.weight(1f).nestedScroll(scrollBehavior.nestedScrollConnection),
                    )
                }
            }
        }
    }

    CategoryItemActionSheet(
        show = actionHost.sheetVisible && actionHost.targetKey != null && (sheetCategoryItem != null || sheetAccountItem != null),
        mode = CategoryActionMode.PREVIEW_DRAFT,
        categoryInfo = sheetCategoryItem?.let {
            ActionSheetCategoryInfo(it, SyncReviewLogic.iconSourceLabel(it.iconFileName, it.iconOverride))
        },
        accountInfo = sheetAccountItem?.let {
            ActionSheetAccountInfo(it, SyncReviewLogic.iconSourceLabel(it.iconFileName, it.iconOverride))
        },
        busy = actionHost.busy,
        backdrop = backdrop,
        onAutoMatch = {
            if (actionHost.busy) return@CategoryItemActionSheet
            val cat = sheetCategoryItem
            val acc = sheetAccountItem
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val isCat = actionHost.isCategory
            scope.launch {
                actionHost.busy = true
                try {
                    val ov = when {
                        isCat && cat != null -> matchCategoryAssetOverride(context, cat)
                        !isCat && acc != null -> matchAccountAssetOverride(context, acc)
                        else -> null
                    }
                    if (ov != null) {
                        val cur = editsState.value
                        val nextEdits: ReviewCategoryEdits = if (isCat) {
                            cur.copy(categoryIconOverrides = cur.categoryIconOverrides + mapOf(key to ov))
                        } else {
                            cur.copy(accountIconOverrides = cur.accountIconOverrides + mapOf(key to ov))
                        }
                        onEditsChangeState.value.invoke(nextEdits)
                        store.emitMessage("已自动匹配内置图标（核对草稿，点应用同步后生效）")
                    } else {
                        store.emitMessage("未找到匹配的内置图标，已保留原图标")
                    }
                } finally {
                    actionHost.busy = false
                }
            }
        },
        onOpenIconLibrary = {
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            launchIconPickerForTarget(key, actionHost.isCategory)
        },
        onPickAlbum = {
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val isCat = actionHost.isCategory
            onPickAlbum { uri ->
                if (uri == null) return@onPickAlbum
                scope.launch {
                    if (actionHost.busy) return@launch
                    actionHost.busy = true
                    try {
                        val fileName = importAlbumIconForOverride(context, uri)
                        val ov = encodeFileOverride(fileName)
                        if (ov != null && fileName != null) {
                            val cur = editsState.value
                            val nextEdits: ReviewCategoryEdits = if (isCat) {
                                cur.copy(categoryIconOverrides = cur.categoryIconOverrides + mapOf(key to ov))
                            } else {
                                cur.copy(accountIconOverrides = cur.accountIconOverrides + mapOf(key to ov))
                            }
                            onEditsChangeState.value.invoke(nextEdits)
                            onDraftOverrideFileCreated(fileName)
                            store.emitMessage("已设置相册图标（保存在核对草稿）")
                        } else {
                            store.emitMessage("相册图片导入失败，已保留原图标")
                        }
                    } finally {
                        actionHost.busy = false
                    }
                }
            }
        },
        onDelete = {
            if (actionHost.busy) return@CategoryItemActionSheet
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            pendingDeleteIsCat = actionHost.isCategory
            actionHost.sheetVisible = false
            pendingDeleteKey = key
        },
        onResetOverride = {
            if (actionHost.busy) return@CategoryItemActionSheet
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val cur = editsState.value
            onEditsChangeState.value(
                if (actionHost.isCategory) cur.copy(categoryIconOverrides = cur.categoryIconOverrides - key)
                else cur.copy(accountIconOverrides = cur.accountIconOverrides - key)
            )
            store.emitMessage("已恢复自动匹配图标")
        },
        onDismiss = { if (!actionHost.busy) actionHost.sheetVisible = false },
        onDismissFinished = {
            if (!actionHost.sheetVisible) actionHost.targetKey = null
        },
    )

    val deleteTargetKey = pendingDeleteKey
    val cascadeRemovedCount = remember(deleteTargetKey, pendingDeleteIsCat, allModelCategories) {
        if (deleteTargetKey != null && pendingDeleteIsCat) {
            (expandDeletedCategories(allModelCategories, setOf(deleteTargetKey)).size - 1).coerceAtLeast(0)
        } else 0
    }
    GlassDialog(
        show = deleteTargetKey != null,
        onDismissRequest = {
            if (pendingDeleteKey != null) {
                pendingDeleteKey = null
                actionHost.sheetVisible = true
            }
        },
        backdrop = backdrop,
        title = if (pendingDeleteIsCat) "从本次同步结果删除分类？" else "从本次同步结果删除账户？",
        summary = if (pendingDeleteIsCat) {
            "只从本次待应用结果中移除，不动钱迹 App 内数据，也不删除本机识别规则。" +
                if (cascadeRemovedCount > 0) "该一级分类下的 $cascadeRemovedCount 个子分类会一并移除。" else ""
        } else {
            "只从本次待应用结果中移除，不动钱迹 App 内数据，也不删除本机识别规则。"
        },
        onDismissFinished = { if (deleteTargetKey == null && !actionHost.sheetVisible) actionHost.targetKey = null },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = {
                    pendingDeleteKey = null
                    actionHost.sheetVisible = true
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    val key = pendingDeleteKey ?: return@GlassDialogButton
                    val cur = editsState.value
                    if (pendingDeleteIsCat) {
                        val removed = expandDeletedCategories(allModelCategories, setOf(key))
                        val keys = removed.map { it.key }.toSet()
                        onEditsChange(
                            cur.copy(
                                deletedCategoryKeys = cur.deletedCategoryKeys + keys,
                                categoryIconOverrides = cur.categoryIconOverrides - keys,
                            ),
                        )
                    } else {
                        onEditsChange(
                            cur.copy(
                                deletedAccountNames = cur.deletedAccountNames + key,
                                accountIconOverrides = cur.accountIconOverrides - key,
                            ),
                        )
                    }
                    pendingDeleteKey = null
                    actionHost.targetKey = null
                    actionHost.sheetVisible = false
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("确认删除", style = MiuixTheme.textStyles.button) }
        }
    }

    GlassDialog(
        show = showDiscardDialog,
        onDismissRequest = { if (!discardInFlight) showDiscardDialog = false },
        backdrop = null,
        title = "放弃本次同步结果？",
        summary = "将丢弃本次未写入的同步结果，现有本地分类与账户不变",
        onDismissFinished = {
            if (!showDiscardDialog) discardInFlight = false
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogButton(
                onClick = { showDiscardDialog = false },
                enabled = !discardInFlight,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    if (discardInFlight) return@GlassDialogButton
                    discardInFlight = true
                    showDiscardDialog = false
                    AutoSyncController.requestCancel()
                    store.emitMessage("已放弃本次同步结果，原有数据未改动")
                    onBack()
                },
                enabled = !discardInFlight,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            ) { Text("确认放弃", style = MiuixTheme.textStyles.button) }
        }
    }
}

@Composable
private fun SummaryHeader(
    model: SyncReviewModel,
    partial: Boolean,
    statusMessage: String,
    confirmGateChecked: Boolean,
    onConfirmGateChange: (Boolean) -> Unit,
    onUndoEdits: () -> Unit = {},
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
        insideMargin = PaddingValues(14.dp),
        colors = if (partial) CardDefaults.defaultColors(
            color = MiuixTheme.colorScheme.errorContainer,
            contentColor = MiuixTheme.colorScheme.onErrorContainer,
        ) else CardDefaults.defaultColors(),
    ) {
        if (partial) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Error),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "部分同步未完成 · 默认不应用",
                        style = MiuixTheme.textStyles.title4,
                        color = MiuixTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (statusMessage.isNotBlank()) {
                    Text(
                        text = statusMessage,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onErrorContainer,
                    )
                }
                Text(
                    text = "已暂存分类 ${model.stagedCategoryCount} 项、账户 ${model.stagedAccountCount} 项；原有数据未修改，未采集到不等于已删除",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "失败或未完明细 ${model.partialFailureDetails.size} 项",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = "完整遍历完成 · 尚未写入本地",
                        style = MiuixTheme.textStyles.title4,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "分类与账户：新增 ${model.addedCount} · 更新 ${model.changedCount} · 未返回保留 ${model.missingKeptCount} · 未变 ${model.unchangedCount}",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LegendLabel(status = SyncReviewStatus.ADDED, label = "新增")
                    LegendLabel(status = SyncReviewStatus.CHANGED, label = "更新")
                    LegendLabel(status = SyncReviewStatus.MISSING_KEPT, label = "未返回不删除")
                    Text(
                        text = "圆点含下级变化",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        if (model.iconAdjustedCount > 0 || model.removedCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (model.iconAdjustedCount > 0) {
                    Text(
                        text = "本次已调整 ${model.iconAdjustedCount}",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MiuixTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                if (model.removedCount > 0) {
                    Text(
                        text = "待删除 ${model.removedCount}",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MiuixTheme.colorScheme.errorContainer)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    text = "撤销全部",
                    onClick = onUndoEdits,
                    minWidth = 0.dp,
                    minHeight = 44.dp,
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                )
            }
        }
    }

    if (model.needsConfirmation) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
        ) {
            SwitchPreference(
                title = if (partial) "确认应用不完整结果" else "确认应用含未匹配父级的结果",
                summary = "勾选后才可写入，未返回的本地项目仍保留",
                checked = confirmGateChecked,
                onCheckedChange = onConfirmGateChange,
            )
        }
    }
}

@Composable
private fun LegendLabel(status: SyncReviewStatus, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusBadge(status = status)
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun StatusBadge(status: SyncReviewStatus, modifier: Modifier = Modifier) {
    val badge = status.badge ?: return
    val bg = when (status) {
        SyncReviewStatus.ADDED -> MiuixTheme.colorScheme.tertiaryContainer
        SyncReviewStatus.CHANGED -> MiuixTheme.colorScheme.secondaryVariant
        else -> MiuixTheme.colorScheme.surfaceContainer
    }
    val fg = when (status) {
        SyncReviewStatus.ADDED -> MiuixTheme.colorScheme.primary
        SyncReviewStatus.CHANGED -> MiuixTheme.colorScheme.onSurface
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    Box(
        modifier = modifier
            .semantics { contentDescription = "${status.label}标签" }
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(
                if (status == SyncReviewStatus.MISSING_KEPT) {
                    Modifier.border(0.5.dp, MiuixTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = badge, style = MiuixTheme.textStyles.footnote2, color = fg)
    }
}

@Composable
private fun PartialFailureCard(details: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        insideMargin = PaddingValues(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "未完成的阶段 / 失败明细（${details.size}）",
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.error,
            )
            Text(
                text = details.joinToString("\n") { "· $it" },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun AccountReviewTab(
    model: SyncReviewModel,
    filterOnlyChanges: Boolean,
    modifier: Modifier = Modifier,
    onOpenItem: (AccountReviewItem) -> Unit,
    busy: Boolean = false,
    onAutoMatch: () -> Unit = {},
) {
    val groups = remember(model, filterOnlyChanges) {
        SyncReviewLogic.visibleAccountGroups(model, filterOnlyChanges)
    }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "账户按类型分组",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "自动配图",
                onClick = onAutoMatch,
                enabled = !busy,
                minWidth = 0.dp,
                minHeight = 44.dp,
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).background(MiuixTheme.colorScheme.surface),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
        items(count = groups.size, key = { groups[it].typeLabel }) { index ->
            val g = groups[index]
            Column {
                SmallTitle(text = "${g.typeLabel} · ${g.items.size}")
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp),
                ) {
                    Column {
                        g.items.forEachIndexed { i, r ->
                            AccountReviewRow(r = r, onClick = { onOpenItem(r) })
                            if (i < g.items.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 64.dp),
                                    thickness = 0.5.dp,
                                    color = MiuixTheme.colorScheme.dividerLine,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (model.missingKeptAccounts.isNotEmpty()) {
            item(key = "acc_missing_kept_group") {
                SmallTitle(text = "本次未返回（本地保留）· ${model.missingKeptAccounts.size}")
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp),
                ) {
                    Column {
                        model.missingKeptAccounts.forEachIndexed { i, r ->
                            AccountReviewRow(r = r, onClick = { onOpenItem(r) })
                            if (i < model.missingKeptAccounts.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 64.dp),
                                    thickness = 0.5.dp,
                                    color = MiuixTheme.colorScheme.dividerLine,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (groups.isEmpty() && model.missingKeptAccounts.isEmpty()) {
            item(key = "acc_empty_hint") {
                Text(
                    text = "没有符合筛选条件的账户",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (model.partialFailureDetails.isNotEmpty()) {
            item(key = "acc_failures") {
                Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                    PartialFailureCard(model.partialFailureDetails)
                }
            }
        }
        item(key = "acc_footer_note") {
            Text(
                text = "账户按钱迹账户类型分组；点击账户行可自动匹配、从图标库选择、从相册换图或删除。未返回账户只出现在底部保留组一次。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        }
    }
}

@Composable
private fun AccountReviewRow(r: AccountReviewItem, onClick: () -> Unit) {
    val kept = r.status == SyncReviewStatus.MISSING_KEPT
    val contentAlpha = if (kept) 0.55f else 1f
    val typeText = r.item.typeLabel.orEmpty().ifBlank { "未分组账户" }
    val summary = when (r.status) {
        SyncReviewStatus.MISSING_KEPT -> "本次未采集到 · 应用后仍保留"
        SyncReviewStatus.CHANGED -> "$typeText · 图标或账户信息已更新"
        SyncReviewStatus.ADDED -> "新采集到的账户 · ${r.iconSourceLabel}"
        SyncReviewStatus.UNCHANGED -> "$typeText · ${r.iconSourceLabel}"
    }
    BasicComponent(
        title = r.item.name,
        summary = summary,
        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.onSurface.copy(alpha = contentAlpha)),
        summaryColor = BasicComponentDefaults.summaryColor(color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = contentAlpha)),
        startAction = {
            Box(modifier = Modifier.graphicsLayer { alpha = contentAlpha }) {
                ItemIcon(
                    iconKey = r.item.iconKey,
                    iconFileName = r.item.iconFileName,
                    brandHint = r.item.name,
                    size = 28.dp,
                    accountItem = r.item,
                )
            }
        },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusBadge(r.status)
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Next),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun BookReviewTab(
    model: SyncReviewModel,
    filterOnlyChanges: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeBooks = remember(model, filterOnlyChanges) {
        SyncReviewLogic.visibleActiveBooks(model, filterOnlyChanges)
    }
    LazyColumn(
        modifier = modifier.background(MiuixTheme.colorScheme.surface),
        contentPadding = PaddingValues(bottom = 4.dp),
    ) {
        item(key = "book_active_title") {
            SmallTitle(text = "账本 · ${activeBooks.size}")
        }
        item(key = "book_active_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp)) {
                Column {
                    activeBooks.forEachIndexed { i, b ->
                        BookReviewRow(b)
                        if (i < activeBooks.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 64.dp),
                                thickness = 0.5.dp,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                    }
                    if (activeBooks.isEmpty()) {
                        Text(
                            text = "没有符合筛选条件的账本",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
        if (model.missingKeptBooks.isNotEmpty()) {
            item(key = "book_missing_title") {
                SmallTitle(text = "本次未返回（本地保留）· ${model.missingKeptBooks.size}")
            }
            item(key = "book_missing_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp)) {
                    Column {
                        model.missingKeptBooks.forEachIndexed { i, b ->
                            BookReviewRow(b)
                            if (i < model.missingKeptBooks.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 64.dp),
                                    thickness = 0.5.dp,
                                    color = MiuixTheme.colorScheme.dividerLine,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (model.partialFailureDetails.isNotEmpty()) {
            item(key = "book_failures") {
                Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                    PartialFailureCard(model.partialFailureDetails)
                }
            }
        }
        item(key = "book_footer_note") {
            Text(
                text = "应用同步后仅当钱迹返回明确默认账本时才更新本地默认账本设置；未返回的本地账本继续保留。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BookReviewRow(b: BookReviewItem) {
    val kept = b.status == SyncReviewStatus.MISSING_KEPT
    val contentAlpha = if (kept) 0.55f else 1f
    val summary = when (b.status) {
        SyncReviewStatus.MISSING_KEPT -> "本次未返回 · 应用后仍保留"
        SyncReviewStatus.ADDED -> "本次新发现的账本"
        SyncReviewStatus.CHANGED -> "默认标记等信息已更新"
        SyncReviewStatus.UNCHANGED -> "与本地一致"
    }
    BasicComponent(
        title = b.item.name,
        summary = summary,
        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.onSurface.copy(alpha = contentAlpha)),
        summaryColor = BasicComponentDefaults.summaryColor(color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = contentAlpha)),
        startAction = {
            Box(
                modifier = Modifier
                    .graphicsLayer { alpha = contentAlpha }
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.secondaryVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.NotesFill),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (b.item.isDefault) DefaultBookBadge()
                StatusBadge(b.status)
            }
        },
    )
}

@Composable
private fun DefaultBookBadge() {
    Box(
        modifier = Modifier
            .semantics { contentDescription = "默认账本标签" }
            .clip(RoundedCornerShape(6.dp))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "默认",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}
