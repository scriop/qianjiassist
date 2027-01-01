package com.qianjiassistant.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.core.accountOrUnset
import com.qianjiassistant.app.core.bookOrUnset
import com.qianjiassistant.app.core.filterRecognitionRecords
import com.qianjiassistant.app.core.recordAmountDisplay
import com.qianjiassistant.app.core.statusForFilterIndex
import com.qianjiassistant.app.core.toggleSelectedId
import com.qianjiassistant.app.core.toggleSelectAllIds
import com.qianjiassistant.app.data.LocalStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.glass.glassSearchBarTransition
import top.yukonga.miuix.kmp.glass.rememberGlassSearchBarAlpha
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val filterTabLabels = listOf("全部", "待确认", "已提交", "已忽略")

@Composable
fun RecognitionPage(
    store: LocalStore,
    records: List<BillRecord>,
    bottomContentPadding: Dp = 96.dp,
    backdrop: Backdrop? = null,
    onOpenRecord: (BillRecord) -> Unit,
) {
    val surfaceColor = MiuixTheme.colorScheme.surface
    val tabBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val blurSupported = isRuntimeShaderSupported()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    var filterIndex by remember { mutableIntStateOf(0) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }

    var searchExpanded by remember { mutableStateOf(false) }
    val searchQueryState = rememberTextFieldState()
    val searchListState = rememberLazyListState()
    val searchScope = rememberCoroutineScope()
    val searchBarAlpha = rememberGlassSearchBarAlpha(searchExpanded && !selectionMode)
    val currentOnOpenRecord by rememberUpdatedState(onOpenRecord)

    BackHandler(enabled = selectionMode && !showBatchDeleteDialog) {
        selectionMode = false
        selectedIds = emptySet()
    }

    val filtered = remember(records, filterIndex) {
        val targetStatus = statusForFilterIndex(filterIndex)
        if (targetStatus == null) records else records.filter { it.status == targetStatus }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.graphicsLayer { alpha = searchBarAlpha.value },
            containerColor = surfaceColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                MainTabGlassBar(
                    title = "识别记录",
                    subtitle = "${records.size} 条本地记录 · 仅本机",
                    isContentScrolled = listState.canScrollBackward,
                    scrollBehavior = scrollBehavior,
                    backdrop = tabBackdrop,
                    barModifier = if (!selectionMode) {
                        Modifier.glassSearchBarTransition(searchExpanded, blurEnabled = blurSupported) { 1f }
                    } else {
                        Modifier
                    },
                    centerTitleOverride = if (selectionMode) "已选择 ${selectedIds.size} 项" else null,
                    leadingSlot = if (selectionMode) {
                        {
                            GlassIconButton(onClick = { selectionMode = false; selectedIds = emptySet() }) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                                    contentDescription = "退出多选",
                                    modifier = Modifier.size(28.dp),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    expandedActions = {
                        GlassIconButton(
                            onClick = {
                                if (records.isNotEmpty()) {
                                    selectionMode = true
                                    selectedIds = emptySet()
                                }
                            },
                            surfaceAlpha = LocalMainTabActionSurfaceAlpha.current,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Delete),
                                contentDescription = "批量选择删除",
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        GlassIconButton(onClick = { searchExpanded = true }, surfaceAlpha = LocalMainTabActionSurfaceAlpha.current) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Search),
                                contentDescription = "搜索识别记录",
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    },
                )
            },
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(tabBackdrop)
                    .background(surfaceColor),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            top = paddingValues.calculateTopPadding() + 4.dp,
                            bottom = if (selectionMode) 12.dp else bottomContentPadding + 12.dp,
                        ),
                    ) {
                        item(key = "filter_tabs") {
                            CapsuleSegmentedTabs(
                                tabs = filterTabLabels,
                                selectedIndex = filterIndex,
                                onSelect = {
                                    filterIndex = it
                                    if (selectionMode) selectedIds = emptySet()
                                },
                                backdrop = backdrop,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                            )
                        }
                        if (filtered.isEmpty()) {
                            item(key = "empty_records") {
                                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                                    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (records.isEmpty()) "暂无识别记录。开启无障碍后完成一笔支付测试即可看到记录。" else "「${filterTabLabels[filterIndex.coerceIn(0, 3)]}」筛选下暂无记录",
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(filtered, key = { it.id }) { record ->
                                RecordCard(
                                    record = record,
                                    onClick = { onOpenRecord(record) },
                                    selectionMode = selectionMode,
                                    isSelected = record.id in selectedIds,
                                    onToggleSelect = { selectedIds = toggleSelectedId(selectedIds, record.id) },
                                )
                            }
                        }
                    }

                    if (selectionMode) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        val currentIds = remember(filtered) { filtered.map { it.id }.toSet() }
                        val allSelected = currentIds.isNotEmpty() && currentIds.all { it in selectedIds }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { selectedIds = toggleSelectAllIds(selectedIds, currentIds) },
                                enabled = currentIds.isNotEmpty(),
                                minHeight = 40.dp,
                                cornerRadius = 14.dp,
                                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                            ) {
                                Text(text = if (allSelected) "取消全选" else "全选", style = MiuixTheme.textStyles.button)
                            }
                            Text(
                                text = "已选择 ${selectedIds.size} 项",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                            Button(
                                onClick = { showBatchDeleteDialog = true },
                                enabled = selectedIds.isNotEmpty(),
                                minHeight = 40.dp,
                                cornerRadius = 14.dp,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text(text = "删除", style = MiuixTheme.textStyles.button)
                            }
                        }
                    }
                        Spacer(Modifier.height(bottomContentPadding))
                    }
                }
            }
        }

        GlassSearchOverlay(
            expanded = searchExpanded,
            onDismissRequest = { searchExpanded = false },
            scrollMaterialThreshold = GlassSearchOverlayDefaults.VerticalPadding + 8.dp,
            label = "搜索识别记录",
            scrollOffset = {
                when {
                    searchListState.layoutInfo.totalItemsCount == 0 -> 0f
                    searchListState.firstVisibleItemIndex > 0 -> Float.MAX_VALUE
                    else -> searchListState.firstVisibleItemScrollOffset.toFloat()
                }
            },
            topInsets = WindowInsets.statusBars,
            searchTopPadding = { 4.dp },
            blurEnabled = blurSupported,
            searchIcon = MiuixIcons.Symbol.Search.toImageVector(),
            closeIcon = MiuixIcons.Symbol.Close.toImageVector(),
            queryState = searchQueryState,
        ) { query ->
            LaunchedEffect(query) {
                if (searchListState.firstVisibleItemIndex != 0 || searchListState.firstVisibleItemScrollOffset != 0) {
                    searchListState.scrollToItem(0)
                }
            }
            val results = remember(records, query) { filterRecognitionRecords(records, query) }
            val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            LazyColumn(
                state = searchListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = statusBarTop + 4.dp + GlassSearchOverlayDefaults.BarHeight + GlassSearchOverlayDefaults.VerticalPadding * 2 + 12.dp,
                    bottom = bottomContentPadding + 16.dp,
                ),
            ) {
                if (query.isBlank()) {
                    item(key = "search_hint") {
                        Text(
                            text = "在全部记录中搜索，共 ${records.size} 条记录",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp),
                        )
                    }
                }
                if (results.isEmpty() && query.isNotBlank()) {
                    item(key = "search_empty") {
                        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "未找到匹配的识别记录",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
                items(results, key = { it.id }) { item ->
                    RecordCard(
                        record = item,
                        selectionMode = false,
                        onClick = {
                            val target = item
                            searchExpanded = false
                            searchScope.launch {
                                delay(400)
                                currentOnOpenRecord(target)
                            }
                        },
                    )
                }
            }
        }

        GlassDialog(
            show = showBatchDeleteDialog,
            onDismissRequest = { showBatchDeleteDialog = false },
            backdrop = backdrop,
            title = "删除选中的记录？",
            summary = "将删除选中的 ${selectedIds.size} 条识别记录，此操作不可恢复，不影响钱迹 App 内已有账单。删除后若对应支付页仍停留在屏幕，可能再次触发识别提示。",
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton(
                    onClick = { showBatchDeleteDialog = false },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) {
                    Text(text = "取消", style = MiuixTheme.textStyles.button)
                }
                GlassDialogButton(
                    onClick = {
                        val ids = selectedIds
                        showBatchDeleteDialog = false
                        val n = store.removeRecordsByIds(ids)
                        selectionMode = false
                        selectedIds = emptySet()
                        store.emitMessage("已删除 ${n} 条识别记录")
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Destructive,
                ) {
                    Text(text = "确认删除", style = MiuixTheme.textStyles.button)
                }
            }
        }
    }
}

@Composable
internal fun amountColorForType(type: BillType): Color = when (type) {
    BillType.EXPENSE -> MiuixTheme.colorScheme.error
    BillType.INCOME -> MiuixTheme.colorScheme.primary
    BillType.TRANSFER -> MiuixTheme.colorScheme.onSurface
}

@Composable
internal fun RecordStatusBadge(status: RecordStatus) {
    val (bg, fg) = when (status) {
        RecordStatus.PENDING -> MiuixTheme.colorScheme.tertiaryContainer to MiuixTheme.colorScheme.primary
        RecordStatus.SUBMITTED -> MiuixTheme.colorScheme.primary to MiuixTheme.colorScheme.onPrimary
        RecordStatus.IGNORED -> MiuixTheme.colorScheme.secondary to MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = status.label,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecordCard(
    record: BillRecord,
    onClick: () -> Unit,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        onClick = if (selectionMode) onToggleSelect else onClick,
        showIndication = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 96.dp)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                )
            }

            SourceAppIcon(source = record.source, size = 40.dp)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = recordAmountDisplay(record.type, record.amountCents),
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.Medium,
                    color = amountColorForType(record.type),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = TimeFormats.format(record.timeMillis).substring(5, 16) + " · " + record.source,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = bookOrUnset(record.bookName) + " · " + accountOrUnset(record.accountName),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            RecordStatusBadge(status = record.status)
        }
    }
}
