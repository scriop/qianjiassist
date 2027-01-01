package com.qianjiassistant.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.style.TextOverflow
import com.qianjiassistant.app.core.ClearLibraryScope
import com.qianjiassistant.app.core.IconLibraryMatcher
import com.qianjiassistant.app.core.LocalLibraryTab
import com.qianjiassistant.app.core.expandDeletedCategories
import com.qianjiassistant.app.core.encodeFileOverride
import com.qianjiassistant.app.core.planAccountIconOverrides
import com.qianjiassistant.app.core.planCategoryIconOverrides
import com.qianjiassistant.app.core.planLibraryClear
import com.qianjiassistant.app.core.relatedRuleIdsForRemoval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.IconMapping
import com.qianjiassistant.app.core.normalizeColorMode
import com.qianjiassistant.app.core.resolveDark
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.AutoSyncUiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.squircle.isSquircleEnabled
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

@Composable
internal fun SettingsDetailScaffold(
    title: String,
    onBack: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = title,
                onBack = onBack,
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = pageBackdrop,
            )
        },
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .navigationBarsPadding()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(top = paddingValues.calculateTopPadding() + 4.dp, bottom = 12.dp),
            content = content,
        )
    }
}

@Composable
fun QianjiConfigDetailPage(
    store: LocalStore,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val books by store.books.collectAsState()
    val accounts by store.accounts.collectAsState()

    val bookNames = remember(books) { books.map { it.name }.distinct() }
    val bookOptions = remember(bookNames, settings.defaultBook) {
        buildList {
            add("钱迹默认账本")
            addAll(bookNames)
            if (settings.defaultBook.isNotBlank() && settings.defaultBook !in this) add(settings.defaultBook)
        }
    }
    val bookSelected = if (settings.defaultBook.isBlank()) 0 else bookOptions.indexOf(settings.defaultBook).let { if (it >= 0) it else 0 }

    val accNames = remember(accounts) { accounts.map { it.name }.distinct() }
    val accOptions = remember(accNames, settings.defaultAccount) {
        buildList {
            addAll(accNames)
            if (settings.defaultAccount.isNotBlank() && settings.defaultAccount !in this) add(settings.defaultAccount)
        }
    }
    val accHasItems = accOptions.isNotEmpty()
    val accSelected = settings.defaultAccount.let { cur -> accOptions.indexOf(cur).let { if (it >= 0) it else 0 } }

    SettingsDetailScaffold(title = "钱迹记账配置", onBack = onBack) {
        item(key = "cfg_default_title") { SmallTitle(text = "默认账本与账户") }
        item(key = "cfg_default_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "使用上次支付账户/账本",
                    summary = if (settings.useLastAccountBook) "沿用上次记账使用的账户和账本，指定项暂不生效" else "已关闭：使用下方指定的默认账本和默认账户",
                    checked = settings.useLastAccountBook,
                    onCheckedChange = { checked -> store.updateSettings { it.copy(useLastAccountBook = checked) } },
                    insideMargin = CompactRowMargin,
                )
                OverlayDropdownPreference(
                    items = if (settings.useLastAccountBook) listOf("跟随上次") else bookOptions,
                    selectedIndex = if (settings.useLastAccountBook) 0 else bookSelected,
                    title = "默认账本",
                    summary = if (settings.useLastAccountBook) "关闭上方开关后可选择" else "从本地已同步账本中选择",
                    insideMargin = CompactRowMargin,
                    maxHeight = 280.dp,
                    enabled = !settings.useLastAccountBook,
                    renderInRootScaffold = false,
                    onSelectedIndexChange = { idx ->
                        val value = if (idx == 0) "" else bookOptions.getOrNull(idx).orEmpty()
                        store.updateSettings { it.copy(defaultBook = value) }
                    },
                )
                OverlayDropdownPreference(
                    items = when {
                        settings.useLastAccountBook -> listOf("跟随上次")
                        !accHasItems -> listOf("请先同步账户")
                        else -> accOptions
                    },
                    selectedIndex = if (settings.useLastAccountBook || !accHasItems) 0 else accSelected,
                    title = "默认账户",
                    summary = when {
                        settings.useLastAccountBook -> "关闭上方开关后可选择"
                        !accHasItems -> "本地账户列表为空，暂不可选择"
                        else -> "从本地已同步账户中选择"
                    },
                    insideMargin = CompactRowMargin,
                    maxHeight = 280.dp,
                    enabled = !settings.useLastAccountBook && accHasItems,
                    renderInRootScaffold = false,
                    onSelectedIndexChange = { idx ->
                        val value = accOptions.getOrNull(idx).orEmpty()
                        if (value.isNotBlank()) store.updateSettings { it.copy(defaultAccount = value) }
                    },
                )
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (settings.useLastAccountBook) "默认勾选使用上次；首次无记录时回退到支付来源账户与默认账本。" else "默认账本和默认账户已启用，点击右侧下拉即可修改。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (!accHasItems) {
                        Text(
                            text = "尚未同步账户，可先到「同步钱迹数据」同步。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        item(key = "cfg_cat_title") { SmallTitle(text = "分类提交方式") }
        item(key = "cfg_cat_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "未命中规则时调起钱迹选分类",
                    summary = "关闭时在本面板选分类后提交；开启后未命中规则时由钱迹面板选分类",
                    checked = settings.useQianjiCategoryPicker,
                    onCheckedChange = { checked -> store.updateSettings { it.copy(useQianjiCategoryPicker = checked) } },
                    insideMargin = CompactRowMargin,
                )
                Text(
                    text = "catename 与 catechoose=1 互斥，不会同时发送。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        item(key = "cfg_api_title") { SmallTitle(text = "接口与记账结果") }
        item(key = "cfg_api_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                val lines = listOf(
                    "使用钱迹公开接口提交，非钱迹官方出品。",
                    "钱迹限制 3 秒内提交一次，本地自动串行排队。",
                    "钱迹无结果回调：本地「已提交」仅表示已调起，最终入账以钱迹 App 内的账单为准。",
                    "使用接口前需钱迹已登录；未安装钱迹时不会提交。",
                )
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    lines.forEach { line ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text("•", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
                            Spacer(Modifier.size(8.dp))
                            Text(line, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QianjiDataDetailPage(
    store: LocalStore,
    settings: AppSettings,
    categoriesCount: Int,
    accountsCount: Int,
    onOpenSyncWizard: () -> Unit,
    onBack: () -> Unit,
    syncState: AutoSyncUiState? = null,
    onOpenSyncPreview: () -> Unit = {},
) {
    val previewState = syncState?.takeIf { it.isPreview }
    val pendingSummary = if (previewState != null) {
        remember(previewState, categoriesCount, accountsCount) {
            val model = SyncReviewLogic.build(
                existingCategories = store.categories.value,
                existingAccounts = store.accounts.value,
                existingBooks = store.books.value,
                stagedCategories = previewState.stagedCategories,
                stagedAccounts = previewState.stagedAccounts,
                stagedBooks = previewState.stagedBooks,
                partial = previewState.partial,
                partialFailureDetails = previewState.partialFailureDetails,
                statusMessage = previewState.statusMessage,
            )
            val base = "分类与账户新增 ${model.addedCount}、更新 ${model.changedCount}、未返回保留 ${model.missingKeptCount}"
            when {
                previewState.partial && model.orphanCategories.isNotEmpty() -> "$base · 部分结果且含未匹配父级项"
                previewState.partial -> "$base · 部分结果，需确认后应用"
                model.orphanCategories.isNotEmpty() -> "$base · 含未匹配父级项，需确认后应用"
                else -> base
            }
        }
    } else null
    SettingsDetailScaffold(title = "同步钱迹数据", onBack = onBack) {
        if (pendingSummary != null) {
            item(key = "qd_pending_preview") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "有一次待核对的同步结果",
                        summary = pendingSummary,
                        onClick = onOpenSyncPreview,
                    )
                }
            }
        }
        item(key = "qd_title") { SmallTitle(text = "同步与图标") }
        item(key = "qd_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenSyncWizard,
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 50.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text("同步钱迹分类和账户", style = MiuixTheme.textStyles.button)
                    }
                    Text(text = "本地分类 $categoriesCount 项 · 账户 $accountsCount 项", style = MiuixTheme.textStyles.body1)
                    Text(
                        text = "点击按钮后自动遍历支出、收入、二级分类与资产账户，期间只保留一个可最小化、可拖动的停止按钮。结果先入暂存区，预览确认「应用同步」后才写入，缺失项绝不自动删除。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "同步时采集图标",
                    summary = "仅保存小图标裁剪图，失败回退本地图标",
                    checked = settings.collectIcons,
                    onCheckedChange = { store.updateSettings { s -> s.copy(collectIcons = it) } },
                )
            }
        }
    }
}

@Composable
private fun rememberLocalSyncedTextFieldState(
    value: String,
    onValueChange: (String) -> Unit,
): androidx.compose.foundation.text.input.TextFieldState {
    val state = rememberTextFieldState(value)
    val lastSyncedValue = remember(state) { mutableStateOf(value) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(state, value) {
        if (value != lastSyncedValue.value) {
            lastSyncedValue.value = value
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { currentOnValueChange(it) }
    }
    return state
}

@Composable
fun LocalDataDetailPage(
    store: LocalStore,
    categories: List<CategoryItem>,
    accounts: List<AccountItem>,
    backdrop: Backdrop? = null,
    onBack: () -> Unit,
    onOpenIconPicker: (IconPickerSession) -> Unit = {},
    onOpenQianjiData: () -> Unit = {},
    actionHost: CategoryActionHostState = remember { CategoryActionHostState() },
    onPickAlbum: ((android.net.Uri?) -> Unit) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val books by store.books.collectAsState()
    val ruleGroupsForRules by store.ruleGroups.collectAsState()
    val rules = remember(ruleGroupsForRules) { com.qianjiassistant.app.core.rules.allRulesFlatOf(ruleGroupsForRules) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var expenseExpandedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var incomeExpandedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val lazyState = rememberLazyListState()

    var showAddSheet by remember { mutableStateOf(false) }
    var addIsCategory by remember { mutableStateOf(true) }
    var addTypeIndex by remember { mutableIntStateOf(0) }
    var addParentIndex by remember { mutableIntStateOf(0) }
    var addName by remember { mutableStateOf("") }
    var addAccType by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var addSaving by remember { mutableStateOf(false) }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var pendingDeleteKey by remember { mutableStateOf<String?>(null) }
    var pendingDeleteIsCat by remember { mutableStateOf(true) }
    var deleteRulesChecked by remember { mutableStateOf(false) }
    var deleteInFlight by remember { mutableStateOf(false) }
    var restoreActionSheetAfterDelete by remember { mutableStateOf(false) }

    var showAutoMatchConfirm by remember { mutableStateOf(false) }
    var autoMatchRunning by remember { mutableStateOf(false) }

    var showClearDialog by remember { mutableStateOf(false) }
    var clearScopeIndex by remember { mutableIntStateOf(0) }
    var clearRulesChecked by remember { mutableStateOf(false) }
    var clearBooksChecked by remember { mutableStateOf(false) }
    var clearInFlight by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { actionHost.sheetVisible = false }
    }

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

    val sheetCategoryItem = if (actionHost.isCategory) categories.firstOrNull { it.key == actionHost.targetKey } else null
    val sheetAccountItem = if (!actionHost.isCategory) accounts.firstOrNull { it.name == actionHost.targetKey } else null

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = "本地分类与账户",
                onBack = onBack,
                isContentScrolled = lazyState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = pageBackdrop,
                actions = {
                    TextButton(
                        text = "新增",
                        onClick = {
                            addIsCategory = tab != 2
                            addTypeIndex = if (tab == 1) 1 else 0
                            addParentIndex = 0
                            addName = ""
                            addAccType = ""
                            addError = null
                            addSaving = false
                            showAddSheet = true
                        },
                        minWidth = 0.dp,
                        minHeight = 44.dp,
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    )
                },
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(surfaceColor)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Button(
                    onClick = {
                        clearScopeIndex = 0
                        clearRulesChecked = false
                        clearBooksChecked = false
                        clearInFlight = false
                        showClearDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColors(
                        color = MiuixTheme.colorScheme.secondaryVariant,
                        contentColor = MiuixTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Delete),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("一键清除", style = MiuixTheme.textStyles.button, color = MiuixTheme.colorScheme.error)
                }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .padding(paddingValues),
        ) {
            CapsuleSegmentedTabs(
                tabs = listOf("支出分类", "收入分类", "账户"),
                selectedIndex = tab,
                onSelect = { tab = it },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp),
            )

            if (categories.isEmpty() && accounts.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "本地暂无数据，可手动新增或从钱迹同步",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "前往钱迹数据",
                        onClick = onOpenQianjiData,
                        minWidth = 0.dp,
                        minHeight = 44.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    )
                }
            }

            when (tab) {
                0, 1 -> {
                    val billType = if (tab == 0) BillType.EXPENSE else BillType.INCOME
                    val typeCats = remember(categories, billType) { categories.filter { it.type == billType } }
                    val roots = remember(typeCats) { typeCats.filter { it.parentName.isNullOrBlank() } }
                    val rootNames = remember(roots) { roots.map { it.name }.toSet() }
                    val gridGroups = remember(typeCats, roots) {
                        roots.map { root ->
                            val children = typeCats.filter { it.parentName == root.name }
                            GridCategoryGroup(GridCategoryCell(root), children.map { GridCategoryCell(it) })
                        }
                    }
                    val orphans = remember(typeCats, rootNames) {
                        typeCats.filter { c -> !c.parentName.isNullOrBlank() && c.parentName !in rootNames }
                    }
                    val subCount = (typeCats.size - roots.size)
                    val expandedExternal = if (tab == 0) expenseExpandedKey else incomeExpandedKey
                    CategoryHierarchyGrid(
                        title = "一级 ${roots.size} 项 · 二级 $subCount 项",
                        groups = gridGroups,
                        expandedKey = expandedExternal,
                        onExpandedChange = { key -> if (tab == 0) expenseExpandedKey = key else incomeExpandedKey = key },
                        onOpenCategory = { openCategorySheet(it) },
                        onManageRoot = {
                            val targetKey = expandedExternal ?: roots.firstOrNull()?.key
                            val root = roots.firstOrNull { it.key == targetKey } ?: roots.firstOrNull()
                            if (root != null) openCategorySheet(root)
                        },
                        onAutoMatch = { showAutoMatchConfirm = true },
                        orphans = orphans,
                        orphanSummary = { "原父级：${it.parentName.orEmpty()}" },
                        emptyHint = "当前分段暂无分类，点右上角「新增」或从钱迹同步",
                        scrollBehavior = scrollBehavior,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
                else -> {
                    val accGroups = remember(accounts) {
                        val linked = LinkedHashMap<String, MutableList<AccountItem>>()
                        for (a in accounts) linked.getOrPut(a.typeLabel.orEmpty()) { mutableListOf() }.add(a)
                        linked.map { (k, v) -> k.ifBlank { "未分组账户" } to v }
                    }
                    Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${accGroups.size} 个账户分组 · 共 ${accounts.size} 个账户",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            TextButton(
                                text = "自动配图",
                                onClick = { showAutoMatchConfirm = true },
                                minWidth = 0.dp,
                                minHeight = 44.dp,
                                cornerRadius = 16.dp,
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            )
                        }
                        LazyColumn(
                            state = lazyState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                        ) {
                            for ((label, groupItems) in accGroups) {
                                item(key = "acc_title_$label") { SmallTitle(text = "$label · ${groupItems.size}") }
                                item(key = "acc_card_$label") {
                                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                                        groupItems.forEachIndexed { index, item ->
                                            BasicComponent(
                                                title = item.name,
                                                summary = "${item.typeLabel.orEmpty().ifBlank { label }} · ${item.sourceSummary}",
                                                insideMargin = CompactRowMargin,
                                                startAction = {
                                                    ItemIcon(
                                                        iconKey = item.iconKey,
                                                        iconFileName = item.iconFileName,
                                                        brandHint = item.name,
                                                        size = 28.dp,
                                                        accountItem = item,
                                                    )
                                                },
                                                endActions = {
                                                    Icon(
                                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Next),
                                                        contentDescription = null,
                                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                },
                                                onClick = { openAccountSheet(item) },
                                            )
                                            if (index < groupItems.lastIndex) {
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
                            if (accGroups.isEmpty()) {
                                item(key = "acc_empty") {
                                    Text(
                                        text = "暂无本地账户，点右上角「新增」或从钱迹同步",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                            item(key = "acc_tip") {
                                Text(
                                    text = "点击账户行可自动匹配、从图标库选择、从相册换图或删除；只修改本机数据。",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    CategoryItemActionSheet(
        show = actionHost.sheetVisible && actionHost.targetKey != null && (sheetCategoryItem != null || sheetAccountItem != null),
        mode = CategoryActionMode.LOCAL_IMMEDIATE,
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
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val isCat = actionHost.isCategory
            scope.launch {
                actionHost.busy = true
                try {
                    val ov = withContext(Dispatchers.IO) {
                        if (isCat) {
                            val fresh = store.categories.value.firstOrNull { it.key == key } ?: return@withContext null
                            matchCategoryAssetOverride(context, fresh)
                        } else {
                            val fresh = store.accounts.value.firstOrNull { it.name == key } ?: return@withContext null
                            matchAccountAssetOverride(context, fresh)
                        }
                    }
                    val saved = if (ov != null) {
                        withContext(Dispatchers.IO) {
                            if (isCat) {
                                val fresh = store.categories.value.firstOrNull { it.key == key } ?: return@withContext false
                                store.saveCategoryNow(fresh.copy(iconOverride = ov))
                            } else {
                                val fresh = store.accounts.value.firstOrNull { it.name == key } ?: return@withContext false
                                store.saveAccountNow(fresh.copy(iconOverride = ov))
                            }
                        }
                    } else false
                    store.emitMessage(
                        when {
                            ov == null -> "未找到匹配的内置图标，已保留原图标"
                            saved -> "已自动匹配并保存内置图标"
                            else -> "图标保存失败，已保留原图标"
                        },
                    )
                } finally {
                    actionHost.busy = false
                }
            }
        },
        onOpenIconLibrary = {
            if (actionHost.busy) return@CategoryItemActionSheet
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val isCat = actionHost.isCategory
            scope.launch {
                val catItem = categories.firstOrNull { it.key == key }
                val accItem = accounts.firstOrNull { it.name == key }
                val initialFile = withContext(Dispatchers.IO) {
                    currentOverrideAssetFile(catItem?.iconOverride ?: accItem?.iconOverride) ?: when {
                        isCat && catItem != null -> com.qianjiassistant.app.core.IconLibraryMatcher.categoryIcon(catItem, AssetIconIndex.categories(context))
                        !isCat && accItem != null -> com.qianjiassistant.app.core.IconLibraryMatcher.accountIcon(accItem, AssetIconIndex.accounts(context), AssetIconIndex.banks(context))
                        else -> null
                    }
                }
                actionHost.sheetVisible = false
                onOpenIconPicker(
                    IconPickerSession(
                        requestId = UUID.randomUUID().toString(),
                        isCategory = isCat,
                        targetKey = key,
                        initialAssetFile = initialFile,
                        onSelected = { ov ->
                            actionHost.targetKey = key
                            actionHost.isCategory = isCat
                            actionHost.sheetVisible = true
                            scope.launch {
                                actionHost.busy = true
                                try {
                                    val ok = withContext(Dispatchers.IO) {
                                        if (isCat) {
                                            val fresh = store.categories.value.firstOrNull { it.key == key } ?: return@withContext false
                                            store.saveCategoryNow(fresh.copy(iconOverride = ov))
                                        } else {
                                            val fresh = store.accounts.value.firstOrNull { it.name == key } ?: return@withContext false
                                            store.saveAccountNow(fresh.copy(iconOverride = ov))
                                        }
                                    }
                                    store.emitMessage(if (ok) "已保存内置图标" else "图标保存失败，已保留原图标")
                                } finally {
                                    actionHost.busy = false
                                }
                            }
                        },
                    ),
                )
            }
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
                        val ok = if (ov != null) {
                            withContext(Dispatchers.IO) {
                                if (isCat) {
                                    val fresh = store.categories.value.firstOrNull { it.key == key } ?: return@withContext false
                                    store.saveCategoryNow(fresh.copy(iconOverride = ov))
                                } else {
                                    val fresh = store.accounts.value.firstOrNull { it.name == key } ?: return@withContext false
                                    store.saveAccountNow(fresh.copy(iconOverride = ov))
                                }
                            }
                        } else false
                        store.emitMessage(if (ok) "已设置相册图片图标" else "相册图片导入失败，已保留原图标")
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
            restoreActionSheetAfterDelete = true
            actionHost.sheetVisible = false
            pendingDeleteKey = key
            showDeleteDialog = true
        },
        onResetOverride = {
            if (actionHost.busy) return@CategoryItemActionSheet
            val key = actionHost.targetKey ?: return@CategoryItemActionSheet
            val isCat = actionHost.isCategory
            scope.launch {
                actionHost.busy = true
                try {
                    val ok = withContext(Dispatchers.IO) {
                        if (isCat) {
                            val fresh = store.categories.value.firstOrNull { it.key == key } ?: return@withContext false
                            store.saveCategoryNow(fresh.copy(iconOverride = null))
                        } else {
                            val fresh = store.accounts.value.firstOrNull { it.name == key } ?: return@withContext false
                            store.saveAccountNow(fresh.copy(iconOverride = null))
                        }
                    }
                    store.emitMessage(if (ok) "已恢复自动匹配图标" else "恢复失败，请重试")
                } finally {
                    actionHost.busy = false
                }
            }
        },
        onDismiss = { if (!actionHost.busy) actionHost.sheetVisible = false },
        onDismissFinished = { if (!actionHost.sheetVisible && !showDeleteDialog) actionHost.targetKey = null },
    )

    val deleteRemovedItems = remember(pendingDeleteKey, pendingDeleteIsCat, categories, accounts) {
        val k = pendingDeleteKey
        if (k == null) Pair(emptyList<CategoryItem>(), emptyList<AccountItem>())
        else if (pendingDeleteIsCat) Pair(expandDeletedCategories(categories, setOf(k)), emptyList<AccountItem>())
        else Pair(emptyList<CategoryItem>(), accounts.filter { it.name == k })
    }
    val deleteRelatedRuleCount = remember(deleteRemovedItems, rules) {
        relatedRuleIdsForRemoval(rules, deleteRemovedItems.first, deleteRemovedItems.second).size
    }

    GlassDialog(
        show = showDeleteDialog,
        onDismissRequest = {
            if (!deleteInFlight) {
                restoreActionSheetAfterDelete = true
                showDeleteDialog = false
            }
        },
        backdrop = backdrop,
        title = if (pendingDeleteIsCat) "删除本地分类？" else "删除本地账户？",
        summary = buildString {
            append("只删除本机数据，不会删除或修改钱迹 App 内数据。")
            if (pendingDeleteIsCat && deleteRemovedItems.first.size > 1) {
                append("该一级分类下的 ${deleteRemovedItems.first.size - 1} 个子分类会一并删除。")
            }
        },
        onDismissFinished = {
            if (!showDeleteDialog) {
                pendingDeleteKey = null
                deleteRulesChecked = false
                deleteInFlight = false
                if (restoreActionSheetAfterDelete) actionHost.sheetVisible = true
                restoreActionSheetAfterDelete = false
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(4.dp)) {
                SwitchPreference(
                    title = "同时删除关联识别规则",
                    summary = "默认保留规则，避免误删你的规则",
                    checked = deleteRulesChecked,
                    onCheckedChange = { if (!deleteInFlight) deleteRulesChecked = it },
                    enabled = !deleteInFlight,
                )
            }
            Text(
                text = "有 $deleteRelatedRuleCount 条本机规则引用了上述项，未勾选时将原样保留。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                GlassDialogButton(
                    onClick = { restoreActionSheetAfterDelete = true; showDeleteDialog = false },
                    enabled = !deleteInFlight,
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        if (deleteInFlight) return@GlassDialogButton
                        val key = pendingDeleteKey ?: return@GlassDialogButton
                        val isCat = pendingDeleteIsCat
                        val ruleIds = if (deleteRulesChecked) {
                            relatedRuleIdsForRemoval(rules, deleteRemovedItems.first, deleteRemovedItems.second)
                        } else emptySet()
                        deleteInFlight = true
                        restoreActionSheetAfterDelete = false
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                store.deleteLocalCategoriesNow(
                                    selectedCategoryKeys = if (isCat) setOf(key) else emptySet(),
                                    selectedAccountNames = if (isCat) emptySet() else setOf(key),
                                    deleteRuleIds = ruleIds,
                                )
                            }
                            deleteInFlight = false
                            if (ok) {
                                showDeleteDialog = false
                                actionHost.targetKey = null
                                actionHost.sheetVisible = false
                                store.emitMessage("已删除所选本地数据（钱迹 App 数据未改动）")
                            } else {
                                store.emitMessage("删除失败，本机数据未修改")
                            }
                        }
                    },
                    enabled = !deleteInFlight,
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Destructive,
                ) { Text("确认删除", style = MiuixTheme.textStyles.button) }
            }
        }
    }

    GlassDialog(
        show = showAutoMatchConfirm,
        onDismissRequest = { if (!autoMatchRunning) showAutoMatchConfirm = false },
        backdrop = backdrop,
        title = "自动匹配内置图标？",
        summary = if (tab == 2) {
            "将为当前本地账户自动匹配内置图标；只配未自定义项，跳过已锁定自定义图标的账户。"
        } else {
            "将为当前分段未自定义图标的分类自动匹配内置图标；已锁定图标（含手动选择过的）会自动跳过。"
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showAutoMatchConfirm = false },
                enabled = !autoMatchRunning,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    if (autoMatchRunning) return@GlassDialogButton
                    val currentTab = tab
                    autoMatchRunning = true
                    scope.launch {
                        val stats = withContext(Dispatchers.IO) {
                            if (currentTab == 2) {
                                val accs = store.accounts.value
                                val plan = planAccountIconOverrides(
                                    accs,
                                    AssetIconIndex.accounts(context),
                                    AssetIconIndex.banks(context),
                                    assetAvailableImageFiles(context),
                                )
                                val next = accs.map { a -> plan.overrides[a.name]?.let { a.copy(iconOverride = it) } ?: a }
                                val ok = store.commitLibraryUpdate(accounts = next)
                                Triple(ok, plan.matchedCount, plan.skippedCustomCount to plan.unmatchedCount)
                            } else {
                                val wantedType = if (currentTab == 0) BillType.EXPENSE else BillType.INCOME
                                val cats = store.categories.value
                                val targetCats = cats.filter { it.type == wantedType }
                                val plan = planCategoryIconOverrides(
                                    targetCats,
                                    AssetIconIndex.categories(context),
                                    assetAvailableImageFiles(context),
                                )
                                val next = cats.map { c -> plan.overrides[c.key]?.let { c.copy(iconOverride = it) } ?: c }
                                val ok = store.commitLibraryUpdate(categories = next)
                                Triple(ok, plan.matchedCount, plan.skippedCustomCount to plan.unmatchedCount)
                            }
                        }
                        autoMatchRunning = false
                        if (stats.first) {
                            showAutoMatchConfirm = false
                            store.emitMessage("自动配图完成：新配 ${stats.second}，跳过自定义 ${stats.third.first}，未匹配 ${stats.third.second}")
                        } else {
                            store.emitMessage("自动配图写入失败，未修改本机数据")
                        }
                    }
                },
                enabled = !autoMatchRunning,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            ) { Text("开始匹配", style = MiuixTheme.textStyles.button) }
        }
    }

    val currentTabEnum = when (tab) {
        0 -> LocalLibraryTab.EXPENSE
        1 -> LocalLibraryTab.INCOME
        else -> LocalLibraryTab.ACCOUNT
    }
    val clearScope = if (clearScopeIndex == 1) ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS else ClearLibraryScope.CURRENT_SEGMENT
    val clearPlan = remember(clearScope, currentTabEnum, clearBooksChecked, clearRulesChecked, categories, accounts, books, rules) {
        planLibraryClear(
            tab = currentTabEnum,
            scope = clearScope,
            clearBooks = clearBooksChecked,
            deleteRelatedRules = clearRulesChecked,
            categories = categories,
            accounts = accounts,
            books = books,
            rules = rules,
        )
    }
    val currentTabLabel = listOf("支出分类", "收入分类", "账户")[tab]

    GlassDialog(
        show = showClearDialog,
        onDismissRequest = { if (!clearInFlight) showClearDialog = false },
        backdrop = backdrop,
        title = "清除本地分类与账户",
        summary = "只清除本机数据，不会删除或修改钱迹 App 内数据。\n当前为「$currentTabLabel」，请选择清除范围。",
        onDismissFinished = { if (!showClearDialog) clearInFlight = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CapsuleSegmentedTabs(
                tabs = listOf("仅当前分段", "全部"),
                selectedIndex = clearScopeIndex,
                onSelect = { if (!clearInFlight) clearScopeIndex = it },
                backdrop = null,
            )
            GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                val mainLine = when (clearScope) {
                    ClearLibraryScope.CURRENT_SEGMENT -> when (currentTabEnum) {
                        LocalLibraryTab.EXPENSE -> "将清除本机 ${clearPlan.removedCategories.size} 项支出分类"
                        LocalLibraryTab.INCOME -> "将清除本机 ${clearPlan.removedCategories.size} 项收入分类"
                        LocalLibraryTab.ACCOUNT -> "将清除本机 ${clearPlan.removedAccounts.size} 个账户"
                    }
                    ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS ->
                        "将清除全部 ${clearPlan.removedCategories.size} 项分类与 ${clearPlan.removedAccounts.size} 个账户"
                }
                val subLine = when (clearScope) {
                    ClearLibraryScope.CURRENT_SEGMENT -> when (currentTabEnum) {
                        LocalLibraryTab.EXPENSE -> "一级 ${clearPlan.removedCategoryRootCount} 项 · 二级 ${clearPlan.removedCategorySubCount} 项 · 收入分类与账本保留"
                        LocalLibraryTab.INCOME -> "一级 ${clearPlan.removedCategoryRootCount} 项 · 二级 ${clearPlan.removedCategorySubCount} 项 · 支出分类与账本保留"
                        LocalLibraryTab.ACCOUNT -> "本地全部分类与账本保留"
                    }
                    ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS ->
                        if (clearBooksChecked) "识别规则与账本按下方开关处理" else "本地账本保留（${books.size} 个）"
                }
                Text(text = mainLine, style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    text = subLine,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(vertical = 2.dp)) {
                SwitchPreference(
                    title = "同时删除关联识别规则",
                    summary = "默认保留规则，避免误删你的规则",
                    checked = clearRulesChecked,
                    onCheckedChange = { if (!clearInFlight) clearRulesChecked = it },
                    enabled = !clearInFlight,
                )
                if (clearScope == ClearLibraryScope.ALL_CATEGORIES_AND_ACCOUNTS) {
                    SwitchPreference(
                        title = "同时清空本地账本",
                        summary = "默认保留本地账本与默认账本设置",
                        checked = clearBooksChecked,
                        onCheckedChange = { if (!clearInFlight) clearBooksChecked = it },
                        enabled = !clearInFlight,
                    )
                }
            }
            Text(
                text = "有 ${clearPlan.relatedRuleIds.size} 条本机规则引用了上述分类或账户，未勾选时将原样保留。不清除识别记录，不修改默认账本/账户设置。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                GlassDialogButton(
                    onClick = { showClearDialog = false },
                    enabled = !clearInFlight,
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        if (clearInFlight) return@GlassDialogButton
                        clearInFlight = true
                        val planSnapshot = clearPlan
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { store.applyLibraryClearPlan(planSnapshot) }
                            clearInFlight = false
                            if (ok) {
                                showClearDialog = false
                                store.emitMessage("已清除本地数据（钱迹 App 数据未改动）")
                            } else {
                                store.emitMessage("清除失败，本机数据未修改")
                            }
                        }
                    },
                    enabled = !clearInFlight,
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Destructive,
                ) { Text("确认清除", style = MiuixTheme.textStyles.button) }
            }
        }
    }

    val addType = if (addTypeIndex == 1) BillType.INCOME else BillType.EXPENSE
    val addParentRoots = remember(categories, addType) {
        categories.filter { it.type == addType && it.parentName.isNullOrBlank() }.map { it.name }.distinct()
    }
    val addParentOptions = remember(addParentRoots) { listOf("作为一级分类") + addParentRoots }

    GlassBottomSheet(
        show = showAddSheet,
        onDismissRequest = { if (!addSaving) showAddSheet = false },
        onDismissFinished = {
            if (!showAddSheet) {
                addError = null
                addSaving = false
            }
        },
        backdrop = backdrop,
        title = if (addIsCategory) "新增分类" else "新增账户",
        headerBottomContent = {
            Text(
                text = if (addIsCategory) "新增到本机分类库，重名不会覆盖已有项" else "账户名称需与钱迹资产名称一致，重名不会覆盖",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
    ) { sheetPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(sheetPadding)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (addIsCategory) {
                        CapsuleSegmentedTabs(
                            tabs = listOf("支出", "收入"),
                            selectedIndex = addTypeIndex,
                            onSelect = {
                                addTypeIndex = it
                                addParentIndex = 0
                                addError = null
                            },
                            backdrop = null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    TextField(
                        state = rememberLocalSyncedTextFieldState(addName) { addName = it; addError = null },
                        label = if (addIsCategory) "分类名称（与钱迹一致）" else "账户名称（必填）",
                        useLabelAsPlaceholder = true,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (addIsCategory) {
                        OverlayDropdownPreference(
                            items = addParentOptions,
                            selectedIndex = addParentIndex.coerceIn(0, (addParentOptions.size - 1).coerceAtLeast(0)),
                            title = "父级分类",
                            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            renderInRootScaffold = false,
                            onSelectedIndexChange = { addParentIndex = it; addError = null },
                        )
                    } else {
                        TextField(
                            state = rememberLocalSyncedTextFieldState(addAccType) { addAccType = it },
                            label = "账户类型（可选，如 储蓄卡）",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (addError != null) {
                        Text(text = addError.orEmpty(), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
                    }
                }
            }
            Button(
                onClick = {
                    if (addSaving) return@Button
                    val name = addName.trim()
                    if (name.isEmpty()) {
                        addError = "请输入名称"
                        return@Button
                    }
                    if (addIsCategory) {
                        val parent = addParentOptions.getOrElse(addParentIndex) { "作为一级分类" }
                            .takeIf { it != "作为一级分类" }
                        val exists = categories.any { it.type == addType && it.parentName == parent && it.name == name }
                        if (exists) {
                            addError = "已存在相同一级/二级分类（未覆盖）"
                            return@Button
                        }
                        addSaving = true
                        val item = CategoryItem(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            parentName = parent,
                            type = addType,
                            iconKey = IconMapping.forName(name, ""),
                            sourceSummary = "本地手动添加",
                            iconOverride = null,
                        )
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { store.saveCategoryNow(item) }
                            addSaving = false
                            if (ok) {
                                showAddSheet = false
                                store.emitMessage("已添加分类")
                            } else addError = "保存失败，请重试"
                        }
                    } else {
                        val exists = accounts.any { it.name == name }
                        if (exists) {
                            addError = "已存在同名账户（未覆盖）"
                            return@Button
                        }
                        addSaving = true
                        val item = AccountItem(
                            name = name,
                            typeLabel = addAccType.trim().ifBlank { null },
                            iconKey = IconMapping.forName(name, ""),
                            sourceSummary = "本地手动添加",
                            iconOverride = null,
                        )
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { store.saveAccountNow(item) }
                            addSaving = false
                            if (ok) {
                                showAddSheet = false
                                store.emitMessage("已添加账户")
                            } else addError = "保存失败，请重试"
                        }
                    }
                },
                enabled = !addSaving,
                modifier = Modifier.fillMaxWidth(),
                minHeight = 50.dp,
                cornerRadius = 16.dp,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("添加", style = MiuixTheme.textStyles.button) }
        }
    }
}

@Composable
fun AutomationDetailPage(
    store: LocalStore,
    settings: AppSettings,
    backdrop: Backdrop? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    SettingsDetailScaffold(title = "识别与自动化", onBack = onBack) {
        item(key = "au_title") { SmallTitle(text = "识别行为") }
        item(key = "au_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "支付后自动识别处理",
                    summary = "自动化行为配置：控制事件是否进入识别与 OCR 自动处理；需与首页「自动识别服务」总开关同时开启才会自动记账",
                    checked = settings.autoRecognize,
                    onCheckedChange = { store.updateSettings { s -> s.copy(autoRecognize = it) } },
                )
                val suppressLabels = listOf("10 秒", "30 秒", "1 分钟", "3 分钟", "10 分钟", "直到离开当前页面")
                val suppressValues = listOf(10, 30, 60, 180, 600, -1)
                GlassDropdownPreference(
                    items = suppressLabels,
                    selectedIndex = suppressValues.indexOf(settings.closeSuppressSeconds).let { if (it >= 0) it else 1 },
                    title = "关闭后不重弹时长",
                    summary = "关闭后同页不重弹时长；重进详情立即识别",
                    backdrop = backdrop,
                    insideMargin = CompactRowMargin,
                    onSelectedIndexChange = { idx ->
                        store.updateSettings { s -> s.copy(closeSuppressSeconds = suppressValues.getOrElse(idx) { 30 }) }
                    },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "无需确认直接提交",
                    summary = "默认关闭；开启后节点识别的账单直接排队提交，OCR 低置信或字段冲突仍需确认",
                    checked = settings.directSubmit,
                    onCheckedChange = { store.updateSettings { s -> s.copy(directSubmit = it) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "微信离线 OCR 截图兜底",
                    summary = "仅微信窗口有账单页特征或你主动点击截图时触发；完全离线、不联网、不上传",
                    checked = settings.wechatOcrFallbackEnabled,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(wechatOcrFallbackEnabled = checked) } },
                )
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "微信页显示截图识别小按钮",
                    summary = "仅在微信窗口显示的左侧手动截图浮标（与账单确认弹窗不同），离开微信立即消失",
                    checked = settings.wechatOcrAssistButton,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(wechatOcrAssistButton = checked) } },
                )
            }
        }
    }
}

@Composable
fun BackgroundRunDetailPage(
    store: LocalStore,
    permissionRefreshTick: Int,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val batteryIgnoring = remember(permissionRefreshTick) {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    SettingsDetailScaffold(title = "后台运行", onBack = onBack) {
        item(key = "bg_title") { SmallTitle(text = "电池与自启动") }
        item(key = "bg_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                BasicComponent(
                    insideMargin = CompactRowMargin,
                    title = "后台电池优化白名单",
                    summary = if (batteryIgnoring) "已忽略电池优化（有助于无障碍后台存活）" else "未加入忽略电池优化 · 点击前往设置（小米/红米建议同时开启自启动）",
                    onClick = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Exception) {
                            store.emitMessage("无法打开电池优化设置")
                        }
                    },
                )
                BasicComponent(
                    insideMargin = CompactRowMargin,
                    title = "HyperOS 自启动与后台存活说明",
                    summary = "1. 小米/红米 HyperOS 请在系统应用设置中开启「自启动」，并将省电策略设为「无限制」，避免后台识别进程被清理。\n2. 开启系统「支付保护/安全检测」时，支付页可能禁止外部悬浮窗，确认面板可从通知或 App 内打开。",
                )
            }
        }
    }
}

@Composable
fun AppearanceDetailPage(
    store: LocalStore,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val colorMode = normalizeColorMode(settings.colorMode)
    val isSystem = colorMode == 0
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val isDark = resolveDark(colorMode, systemDark)

    SettingsDetailScaffold(title = "外观", onBack = onBack) {
        item(key = "appearance_preview") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ThemeModePreview(
                    title = "浅色模式",
                    dark = false,
                    isSelected = !isDark,
                    onClick = { store.updateSettings { it.copy(colorMode = 1) } },
                    modifier = Modifier.weight(1f),
                )
                ThemeModePreview(
                    title = "深色模式",
                    dark = true,
                    isSelected = isDark,
                    onClick = { store.updateSettings { it.copy(colorMode = 2) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item(key = "appearance_follow_system") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "跟随系统",
                    summary = "开启后使用系统当前深浅色；点击上方另一模式预览将关闭跟随并切换固定模式",
                    checked = isSystem,
                    onCheckedChange = { followSystem ->
                        store.updateSettings { s ->
                            s.copy(colorMode = if (followSystem) 0 else if (isDark) 2 else 1)
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun DataPrivacyDetailPage(
    store: LocalStore,
    settings: AppSettings,
    backdrop: Backdrop? = null,
    onBack: () -> Unit,
) {
    var confirmClearType by remember { mutableStateOf<String?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showKeepHistoryConfirm by remember { mutableStateOf(false) }

    SettingsDetailScaffold(title = "数据与清理", onBack = onBack) {
        item(key = "dp_keep_title") { SmallTitle(text = "识别记录保留") }
        item(key = "dp_keep_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    insideMargin = CompactRowMargin,
                    title = "保留识别历史",
                    summary = "关闭后将永久删除本机已提交与已忽略记录",
                    checked = settings.keepHistory,
                    onCheckedChange = { checked ->
                        if (checked) {
                            store.updateSettings { it.copy(keepHistory = true) }
                        } else {
                            showKeepHistoryConfirm = true
                        }
                    },
                )
            }
        }
        item(key = "dp_clear_title") { SmallTitle(text = "数据清理") }
        item(key = "dp_clear_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                ArrowPreference(
                    title = "清除识别记录",
                    summary = "删除全部待确认、已提交与已忽略记录",
                    insideMargin = CompactRowMargin,
                    onClick = {
                        confirmClearType = "records"
                        showClearDialog = true
                    },
                )
                ArrowPreference(
                    title = "清理本地分类与账户",
                    summary = "删除本地已同步与手动添加项，不影响钱迹 App",
                    insideMargin = CompactRowMargin,
                    onClick = {
                        confirmClearType = "synced"
                        showClearDialog = true
                    },
                )
            }
        }
    }

    GlassDialog(
        show = showKeepHistoryConfirm,
        onDismissRequest = { showKeepHistoryConfirm = false },
        backdrop = backdrop,
        title = "关闭识别历史保留？",
        summary = "关闭后将立即永久删除本机已提交和已忽略的记录，仅保留待确认记录，此操作不可恢复。",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showKeepHistoryConfirm = false },
                modifier = Modifier.weight(1f),
                insideMargin = PaddingValues(horizontal = 8.dp),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    store.updateSettings { it.copy(keepHistory = false) }
                    showKeepHistoryConfirm = false
                    store.emitMessage("已关闭保留识别历史，已提交与已忽略记录已清理")
                },
                modifier = Modifier.weight(1f),
                insideMargin = PaddingValues(horizontal = 8.dp),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("确认关闭并删除", style = MiuixTheme.textStyles.button, maxLines = 1) }
        }
    }

    GlassDialog(
        show = showClearDialog,
        onDismissRequest = { showClearDialog = false },
        backdrop = backdrop,
        title = if (confirmClearType == "records") "清除识别记录" else "清理本地分类与账户",
        summary = if (confirmClearType == "records") {
            "将删除全部待确认、已提交、已忽略记录，同时清空去重缓存（已停留在屏幕上的支付页可能再次提示）。"
        } else {
            "将删除本地保存的全部分类与账户（含已同步和手动添加项，保留本地账本与规则），不影响钱迹 App 内数据。可稍后重新同步。"
        },
        onDismissFinished = { if (!showClearDialog) confirmClearType = null },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showClearDialog = false },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    if (confirmClearType == "records") store.clearRecords(clearDedupCache = true) else store.clearCategoriesAndAccounts(includeBooks = false)
                    showClearDialog = false
                    store.emitMessage("已清除所选本地数据")
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("确认清除", style = MiuixTheme.textStyles.button) }
        }
    }
}

@Composable
private fun ThemeModePreview(
    title: String,
    dark: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = isSelected
        },
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onClick,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(
                    width = 3.dp,
                    color = if (isSelected) MiuixTheme.colorScheme.primary else Color.Transparent,
                    cornerRadius = 26.dp,
                )
                .padding(6.dp),
        ) {
            ThemeModeIllustration(dark = dark)
        }
        Text(
            text = title,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            color = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceSecondary,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ThemeModeIllustration(dark: Boolean) {
    val squircleEnabled = isSquircleEnabled()
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .squircleClip(20.dp)
            .drawWithCache {
                val bgBrush = Brush.verticalGradient(ThemeIllustrationGradientColors)
                val panelColor = if (dark) ThemeIllustrationDarkPanelColor else ThemeIllustrationLightPanelColor
                val lineColor = if (dark) ThemeIllustrationDarkLineColor else ThemeIllustrationLightLineColor
                val unitX = size.width / 680f
                val unitY = size.height / 680f
                val cornerUnit = minOf(unitX, unitY)
                val panelPath = Path()
                val linePath = Path()
                val shapePath = Path()
                shapePath.addSquircleRect(584f * unitX, 176f * unitY, 44f * cornerUnit, squircleEnabled = squircleEnabled)
                for (top in ThemeIllustrationRowTops) {
                    panelPath.addPath(shapePath, Offset(48f * unitX, top * unitY))
                }
                for (j in ThemeIllustrationLineOffsets.indices) {
                    shapePath.rewind()
                    shapePath.addSquircleRect(ThemeIllustrationLineWidths[j] * unitX, 24f * unitY, 12f * cornerUnit, squircleEnabled = squircleEnabled)
                    for (top in ThemeIllustrationRowTops) {
                        linePath.addPath(shapePath, Offset(112f * unitX, (top + ThemeIllustrationLineOffsets[j]) * unitY))
                    }
                }
                onDrawBehind {
                    drawRect(brush = bgBrush)
                    drawPath(panelPath, panelColor)
                    drawPath(linePath, lineColor)
                }
            },
    )
}

private val ThemeIllustrationGradientColors = listOf(Color(0xFF406EFF), Color(0xFF55B9FA))
private val ThemeIllustrationLightPanelColor = Color.White.copy(alpha = 0.2f)
private val ThemeIllustrationDarkPanelColor = Color.Black.copy(alpha = 0.2f)
private val ThemeIllustrationLightLineColor = Color(0xFF285ABC).copy(alpha = 0.6f)
private val ThemeIllustrationDarkLineColor = Color.White.copy(alpha = 0.35f)
private val ThemeIllustrationRowTops = floatArrayOf(148f, 356f)
private val ThemeIllustrationLineOffsets = floatArrayOf(52f, 100f)
private val ThemeIllustrationLineWidths = floatArrayOf(460f, 312f)
