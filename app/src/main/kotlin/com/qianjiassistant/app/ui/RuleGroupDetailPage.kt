package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.buildRuleCategoryLookup
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RuleGroupDetailPage(
    store: LocalStore,
    groupId: String,
    onBack: () -> Unit,
    backdrop: Backdrop? = null,
    initialFilter: Int = 0,
    onOpenRoute: (AppRoute) -> Unit = {},
) {
    val ruleGroups by store.ruleGroups.collectAsState()
    val categories by store.categories.collectAsState()
    val group = ruleGroups.firstOrNull { it.id == groupId }

    var query by remember { mutableStateOf("") }
    var typeFilter by remember { mutableIntStateOf(initialFilter.coerceIn(0, 2)) }
    var showClearGroupRulesDialog by remember { mutableStateOf(false) }
    val itemEditor = rememberRuleItemEditorState()
    val focusManager = LocalFocusManager.current

    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)

    val filtered = remember(group?.rules, query, typeFilter) {
        val source = group?.rules.orEmpty()
        val q = query.trim().lowercase()
        source.filter { r ->
            val typeOk = when (typeFilter) {
                0 -> true
                1 -> r.type == BillType.EXPENSE
                else -> r.type == BillType.INCOME
            }
            typeOk && (q.isEmpty() || r.keyword.lowercase().contains(q) || r.categoryName.lowercase().contains(q) || r.subCategoryName.lowercase().contains(q))
        }
    }
    val ruleChunks = remember(filtered) { filtered.chunked(24) }
    val catLookup = remember(categories) { buildRuleCategoryLookup(categories) }

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = group?.name ?: "规则组详情",
                onBack = onBack,
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = pageBackdrop,
            )
        },
    ) { paddingValues ->
        val g = group
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .padding(top = paddingValues.calculateTopPadding()),
        ) {
            if (g == null) {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 12.dp)) {
                    BasicComponent(title = "该规则组已不存在", summary = "可能已被删除，请返回规则主页")
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Button(onClick = onBack, minHeight = 50.dp, cornerRadius = 16.dp, colors = ButtonDefaults.buttonColorsPrimary()) {
                            Text("返回规则主页", style = MiuixTheme.textStyles.button)
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                ) {
                    item(key = "group_search") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
                            SearchBar(
                                inputField = {
                                    InputField(
                                        query = query,
                                        onQueryChange = { query = it },
                                        onSearch = { focusManager.clearFocus() },
                                        expanded = false,
                                        onExpandedChange = {},
                                        label = "搜索本组关键词或分类",
                                    )
                                },
                                expanded = false,
                                onExpandedChange = {},
                                modifier = Modifier.fillMaxWidth(),
                            ) {}
                        }
                    }
                    item(key = "group_filter") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
                            CapsuleSegmentedTabs(
                                tabs = listOf("全部", "支出", "收入"),
                                selectedIndex = typeFilter,
                                onSelect = { typeFilter = it },
                                backdrop = backdrop,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = "rules_title") { SmallTitle(text = "组内规则（${filtered.size}）· 点击规则编辑或删除") }
                    if (filtered.isEmpty()) {
                        item(key = "rules_empty") {
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                                insideMargin = PaddingValues(0.dp),
                            ) {
                                Text(
                                    text = if (g.rules.isEmpty()) {
                                        "本组暂无规则，可通过规则组详情面板「编辑本组 JSON」批量添加"
                                    } else {
                                        "当前搜索或筛选条件下本组暂无规则"
                                    },
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    } else {
                        items(items = ruleChunks, key = { chunk -> "chunk_${chunk.first().id}" }) { chunk ->
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                                insideMargin = PaddingValues(0.dp),
                            ) {
                                chunk.forEachIndexed { idx, r ->
                                    val catLabel = if (r.subCategoryName.isNotBlank()) "${r.categoryName} / ${r.subCategoryName}" else r.categoryName.ifBlank { "未指定分类" }
                                    val catMissing = catLookup.isMissing(r)
                                    val summaryText = buildString {
                                        append(catLabel)
                                        if (!r.enabled) append(" · 已停用")
                                        if (catMissing) append(" · 本地未找到该分类")
                                    }
                                    val catItem = catLookup.findItem(r)
                                    BasicComponent(
                                        title = r.keyword,
                                        summary = summaryText,
                                        titleColor = BasicComponentDefaults.titleColor(
                                            color = if (r.enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        ),
                                        summaryColor = BasicComponentDefaults.summaryColor(
                                            color = if (catMissing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        ),
                                        insideMargin = CompactRowMargin,
                                        startAction = {
                                            ItemIcon(
                                                iconKey = catItem?.iconKey ?: "other",
                                                iconFileName = catItem?.iconFileName,
                                                size = 28.dp,
                                                applyTintToBitmap = true,
                                                categoryItem = catItem,
                                                tint = if (r.enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        },
                                        endActions = {
                                            Switch(
                                                checked = r.enabled,
                                                onCheckedChange = { checked -> store.setRuleItemEnabled(g.id, r.id, checked) },
                                            )
                                        },
                                        onClick = { itemEditor.open(g.id, g.name, r) },
                                    )
                                    if (idx < chunk.lastIndex) {
                                        HorizontalDivider(modifier = Modifier.padding(start = 56.dp), thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "priority_note") {
                        Text(
                            text = "匹配优先级：关键词更长的规则优先；同长度时按规则组与组内列表顺序匹配。账户与账本按设置中的默认规则处理。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                        )
                    }

                    item(key = "clear_group_rules") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            Button(
                                onClick = { if (g.rules.isNotEmpty()) showClearGroupRulesDialog = true },
                                enabled = g.rules.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                                minHeight = 50.dp,
                                cornerRadius = 16.dp,
                                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                            ) {
                                Text(
                                    text = "一键清空本组规则",
                                    style = MiuixTheme.textStyles.button,
                                    color = if (g.rules.isNotEmpty()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    RuleItemEditorHost(state = itemEditor, store = store, backdrop = backdrop)

    GlassDialog(
        show = showClearGroupRulesDialog,
        onDismissRequest = { showClearGroupRulesDialog = false },
        backdrop = backdrop,
        title = "清空本组全部规则？",
        summary = group?.let { g ->
            "将删除规则组「${g.name}」中的全部 ${g.rules.size} 条规则（含停用项），保留该规则组的名称与开关，方便之后重新导入。\n此操作不可恢复，不影响钱迹数据。"
        } ?: "将删除该规则组中的全部规则，此操作不可恢复。",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showClearGroupRulesDialog = false },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    val gid = group?.id
                    showClearGroupRulesDialog = false
                    if (gid != null && store.clearRuleGroupRules(gid)) {
                        store.emitMessage("已清空本组规则")
                    }
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("确认清空", style = MiuixTheme.textStyles.button) }
        }
    }
}

