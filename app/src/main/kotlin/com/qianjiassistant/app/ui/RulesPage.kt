package com.qianjiassistant.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.rules.formatPackageJson
import com.qianjiassistant.app.core.rules.formatSingleGroupJson
import com.qianjiassistant.app.core.rules.groupSummary
import com.qianjiassistant.app.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RulesPage(
    store: LocalStore,
    backdrop: Backdrop? = null,
    bottomContentPadding: Dp = 96.dp,
    onOpenSection: (AppRoute) -> Unit = {},
    onImportJsonText: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    val groups by store.ruleGroups.collectAsState()
    val activeRules by store.rules.collectAsState()

    var showIoSheet by remember { mutableStateOf(false) }
    var sheetGroupId by remember { mutableStateOf<String?>(null) }
    var pendingAfterSheet by remember { mutableStateOf<PendingGroupSheetAction?>(null) }
    var exportGroupId by remember { mutableStateOf<String?>(null) }
    var renameGroupId by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }
    var renameSession by remember { mutableIntStateOf(0) }
    var pendingDeleteGroupId by remember { mutableStateOf<String?>(null) }

    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = readRuleJsonFromUri(context, uri)
                    showIoSheet = false
                    onImportJsonText(text)
                } catch (e: RuleJsonFileTooLargeException) {
                    store.emitMessage("文件过大，请选择不超过 2MB 的 JSON 文件")
                } catch (_: Exception) {
                    store.emitMessage("读取文件失败，请重试")
                }
            }
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val jsonText = withContext(Dispatchers.Default) { formatPackageJson(store.ruleGroups.value) }
                val ok = writeRuleJsonToUri(context, uri, jsonText)
                store.emitMessage(if (ok) "已导出规则备份文件" else "导出失败，请重试")
            }
        }
    }

    val groupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val gid = exportGroupId
            scope.launch {
                val target = gid?.let { id -> store.ruleGroups.value.firstOrNull { it.id == id } }
                if (target == null) {
                    store.emitMessage("该规则组已不存在")
                    return@launch
                }
                val jsonText = withContext(Dispatchers.Default) { formatSingleGroupJson(target) }
                val ok = writeRuleJsonToUri(context, uri, jsonText)
                store.emitMessage(if (ok) "已导出规则组文件" else "导出失败，请重试")
            }
        }
    }

    val surfaceColor = MiuixTheme.colorScheme.surface
    val tabBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val groupChunks = remember(groups) { groups.chunked(24) }
    val sheetGroup = groups.firstOrNull { it.id == sheetGroupId }

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MainTabGlassBar(
                title = "识别规则",
                subtitle = "${groups.size} 个规则组 · ${activeRules.size} 条生效规则 · 仅本机离线匹配",
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = tabBackdrop,
                expandedActions = {
                    GlassIconButton(
                        onClick = { onOpenSection(AppRoute.RuleJsonEditor(groupId = "", mode = "create")) },
                        surfaceAlpha = LocalMainTabActionSurfaceAlpha.current,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                            contentDescription = "新建规则组",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(tabBackdrop)
                .background(surfaceColor)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding() + 4.dp,
                bottom = bottomContentPadding + 12.dp,
            ),
        ) {
            item(key = "tool_buttons") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { showIoSheet = true },
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                    ) { Text("导入 / 导出 JSON", style = MiuixTheme.textStyles.button, maxLines = 1) }
                    Button(
                        onClick = { onOpenSection(AppRoute.RuleTester) },
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                    ) { Text("规则试算", style = MiuixTheme.textStyles.button) }
                }
            }

            item(key = "groups_title") {
                SmallTitle(text = "规则组（${groups.size}）· 点击卡片查看与管理")
            }
            if (groups.isEmpty()) {
                item(key = "groups_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        Text(
                            text = "暂无规则组，点右上角「+」新建，或通过「导入 / 导出 JSON」导入规则",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                        )
                    }
                }
            } else {
                items(items = groupChunks, key = { chunk -> "gchunk_" + chunk.first().id }) { chunk ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        chunk.forEachIndexed { index, g ->
                            BasicComponent(
                                title = g.name,
                                summary = remember(g) { groupSummary(g) },
                                insideMargin = CompactRowMargin,
                                endActions = {
                                    Switch(
                                        checked = g.enabled,
                                        onCheckedChange = { checked -> store.setRuleGroupEnabled(g.id, checked) },
                                    )
                                },
                                onClick = {
                                    pendingAfterSheet = null
                                    sheetGroupId = g.id
                                },
                            )
                            if (index < chunk.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            }
                        }
                    }
                }
            }
        }
    }

    RuleGroupInfoSheet(
        show = sheetGroupId != null,
        group = sheetGroup,
        store = store,
        backdrop = backdrop,
        onDismissRequest = { sheetGroupId = null },
        onDismissFinished = {
            val action = pendingAfterSheet
            pendingAfterSheet = null
            sheetGroupId = null
            when (action) {
                is PendingGroupSheetAction.OpenItems -> onOpenSection(
                    AppRoute.RuleGroupDetail(groupId = action.groupId, initialFilter = action.filter),
                )
                is PendingGroupSheetAction.EditJson -> onOpenSection(
                    AppRoute.RuleJsonEditor(groupId = action.groupId, mode = "edit"),
                )
                is PendingGroupSheetAction.Rename -> {
                    val g = store.ruleGroups.value.firstOrNull { it.id == action.groupId }
                    if (g != null) {
                        renameInput = g.name
                        renameError = null
                        renameSession++
                        renameGroupId = action.groupId
                    }
                }
                is PendingGroupSheetAction.DeleteGroup -> {
                    if (store.ruleGroups.value.any { it.id == action.groupId }) {
                        pendingDeleteGroupId = action.groupId
                    }
                }
                null -> Unit
            }
        },
        onPendingAction = { action ->
            pendingAfterSheet = action
            sheetGroupId = null
        },
        onExportGroup = { g ->
            exportGroupId = g.id
            groupExportLauncher.launch("rule-group-" + g.id.take(8) + ".json")
        },
    )

    GlassBottomSheet(
        show = showIoSheet,
        onDismissRequest = { showIoSheet = false },
        backdrop = backdrop,
        title = "导入 / 导出 JSON 规则",
    ) { sheetPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(sheetPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .padding(bottom = 16.dp),
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                ArrowPreference(
                    title = "粘贴 JSON 导入",
                    summary = "打开导入编辑器（自动读取剪贴板文本）",
                    onClick = {
                        val clipText = try {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        } catch (_: Exception) { "" }
                        showIoSheet = false
                        onImportJsonText(clipText)
                    },
                )
                ArrowPreference(
                    title = "从 .json 文件导入",
                    summary = "选择本机 JSON 文件（不超过 2MB），解析后预览确认",
                    onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                )
                ArrowPreference(
                    title = "复制全部 JSON 到剪贴板",
                    summary = "导出全部规则组（含停用组）为整包 JSON",
                    onClick = {
                        scope.launch {
                            val jsonText = withContext(Dispatchers.Default) { formatPackageJson(store.ruleGroups.value) }
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("rules", jsonText))
                            store.emitMessage("已复制全部规则 JSON")
                            showIoSheet = false
                        }
                    },
                )
                ArrowPreference(
                    title = "导出全部 JSON 文件",
                    summary = "保存整包备份为 .json 文件",
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
                        exportFileLauncher.launch("rules-backup-$stamp.json")
                    },
                )
            }
        }
    }

    GlassDialog(
        show = renameGroupId != null,
        onDismissRequest = { renameGroupId = null },
        backdrop = backdrop,
        title = "修改规则组名称",
    ) {
        Column(modifier = Modifier.fillMaxWidth().imePadding()) {
            key(renameSession) {
                TextField(
                    state = rememberRuleTextStateSync(renameInput) {
                        renameInput = it
                        renameError = null
                    },
                    label = "规则组名称",
                    useLabelAsPlaceholder = true,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (renameError != null) {
                Text(
                    text = renameError.orEmpty(),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogButton(
                    onClick = { renameGroupId = null },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        val gid = renameGroupId
                        if (gid != null) {
                            val err = store.renameRuleGroup(gid, renameInput)
                            if (err == null) {
                                renameGroupId = null
                                store.emitMessage("规则组名称已修改")
                            } else {
                                renameError = err
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("保存", style = MiuixTheme.textStyles.button) }
            }
        }
    }

    val deleteTarget = groups.firstOrNull { it.id == pendingDeleteGroupId }
    GlassDialog(
        show = pendingDeleteGroupId != null,
        onDismissRequest = { pendingDeleteGroupId = null },
        backdrop = backdrop,
        title = "删除规则组？",
        summary = deleteTarget?.let { "将从本机删除规则组「${it.name}」及其中 ${it.rules.size} 条规则，不影响钱迹 App 内已有账单。" }
            ?: "将从本机删除该规则组及其中全部规则，不影响钱迹 App 内已有账单。",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { pendingDeleteGroupId = null },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    val id = pendingDeleteGroupId
                    pendingDeleteGroupId = null
                    if (id != null) {
                        store.deleteRuleGroup(id)
                        store.emitMessage("已删除规则组")
                    }
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("删除", style = MiuixTheme.textStyles.button) }
        }
    }
}
