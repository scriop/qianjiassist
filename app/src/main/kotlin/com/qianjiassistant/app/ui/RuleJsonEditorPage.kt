package com.qianjiassistant.app.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.rules.RuleJsonValidation
import com.qianjiassistant.app.core.rules.RuleImportStrategy
import com.qianjiassistant.app.core.rules.buildPresetRuleGroupsTemplate
import com.qianjiassistant.app.core.rules.formatPackageJson
import com.qianjiassistant.app.core.rules.formatParsedGroups
import com.qianjiassistant.app.core.rules.formatSingleGroupJson
import com.qianjiassistant.app.core.rules.extractSingleGroupNameForEditor
import com.qianjiassistant.app.core.rules.isRuleEditorDirty
import com.qianjiassistant.app.core.rules.parseAndValidateRuleJson
import com.qianjiassistant.app.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

@OptIn(FlowPreview::class)
@Composable
fun RuleJsonEditorPage(
    store: LocalStore,
    groupId: String,
    mode: String,
    onConsumeDraft: () -> String?,
    onBack: () -> Unit,
    backdrop: Backdrop? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories by store.categories.collectAsState()
    val ruleGroups by store.ruleGroups.collectAsState()
    val records by store.records.collectAsState()

    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val editorScrollBehavior = MiuixScrollBehavior()
    val targetGroup = remember(ruleGroups, groupId, mode) {
        if (mode == "edit") ruleGroups.firstOrNull { it.id == groupId } else null
    }
    if (mode == "edit" && targetGroup == null) {
        Scaffold(
            containerColor = surfaceColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                SecondaryGlassTopBar(
                    title = "编辑规则组 JSON",
                    onBack = onBack,
                    isContentScrolled = false,
                    scrollBehavior = editorScrollBehavior,
                    backdrop = pageBackdrop,
                    expandable = true,
                )
            },
        ) { pad ->
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize().layerBackdrop(pageBackdrop).background(surfaceColor).padding(pad),
            ) {
                Card(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("该规则组已不存在", style = MiuixTheme.textStyles.body1, modifier = Modifier.padding(16.dp), color = MiuixTheme.colorScheme.onSurface)
                }
            }
        }
        return
    }

    val externalDraft = remember(groupId, mode) { onConsumeDraft().orEmpty() }
    val initialText = remember(groupId, mode) {
        when (mode) {
            "edit" -> targetGroup?.let { formatSingleGroupJson(it) }.orEmpty()
            "import" -> externalDraft
            else -> formatSingleGroupJson(
                RuleGroup(
                    id = UUID.randomUUID().toString(),
                    name = "新建规则组",
                    enabled = true,
                    rules = listOf(
                        RuleItem(id = UUID.randomUUID().toString(), keyword = "瑞幸咖啡", type = com.qianjiassistant.app.core.BillType.EXPENSE, categoryName = "餐饮"),
                        RuleItem(id = UUID.randomUUID().toString(), keyword = "星巴克", type = com.qianjiassistant.app.core.BillType.EXPENSE, categoryName = "餐饮"),
                    ),
                ),
            )
        }
    }
    var initialSnapshot by remember { mutableStateOf(initialText) }
    var exitApproved by remember { mutableStateOf(false) }
    val textState = rememberTextFieldState(initialText)
    var currentText by remember { mutableStateOf(initialText) }
    var validation by remember { mutableStateOf<RuleJsonValidation?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var busyAction by remember { mutableStateOf(false) }

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showExampleDialog by remember { mutableStateOf(false) }
    var pendingExampleText by remember { mutableStateOf<String?>(null) }
    var showIssuesDialog by remember { mutableStateOf(false) }
    var issuesDialogValidation by remember { mutableStateOf<RuleJsonValidation?>(null) }
    var previewValidation by remember { mutableStateOf<RuleJsonValidation?>(null) }
    var showPreview by remember { mutableStateOf(false) }
    var showAiRuleSheet by remember { mutableStateOf(false) }
    var showAiOverwriteDialog by remember { mutableStateOf(false) }
    var pendingAiPayload by remember { mutableStateOf<String?>(null) }

    val initialGroupName = remember(groupId, mode) {
        when {
            mode == "edit" -> targetGroup?.name.orEmpty()
            mode == "create" -> extractSingleGroupNameForEditor(externalDraft) ?: "新建规则组"
            else -> ""
        }
    }
    var groupName by remember(groupId, mode) { mutableStateOf(initialGroupName) }
    val groupNameFieldState = rememberRuleTextStateSync(groupName) { groupName = it; actionError = null }

    fun applyTextToEditor(txt: String) {
        textState.setTextAndPlaceCursorAtEnd(txt)
        if (mode != "import") {
            val n = extractSingleGroupNameForEditor(txt)
            if (n != null) groupName = n
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = readRuleJsonFromUri(context, uri)
                    applyTextToEditor(text)
                    store.emitMessage("已读取文件内容，请校验后保存")
                } catch (e: RuleJsonFileTooLargeException) {
                    store.emitMessage("文件过大，请选择不超过 2MB 的 JSON 文件")
                } catch (_: Exception) {
                    store.emitMessage("读取文件失败，请重试")
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { textState.text.toString() }.collect { currentText = it }
    }
    LaunchedEffect(categories, groupId, mode) {
        snapshotFlow { textState.text.toString() }
            .distinctUntilChanged()
            .debounce(300)
            .collect { txt ->
                val existing = store.ruleGroups.value
                val parsed = withContext(Dispatchers.Default) { parseAndValidateRuleJson(txt, categories, existing) }
                validation = parsed
            }
    }
    LaunchedEffect(Unit) {
        if (mode == "import" && initialText.isNotBlank()) {
            val parsed = withContext(Dispatchers.Default) { parseAndValidateRuleJson(initialText, categories, store.ruleGroups.value) }
            validation = parsed
            previewValidation = parsed
            showPreview = true
        }
    }

    fun markPersistedAndExit() {
        val current = textState.text.toString()
        initialSnapshot = current
        currentText = current
        showDiscardDialog = false
        exitApproved = true
        onBack()
    }

    fun attemptBack() {
        if (exitApproved) {
            onBack()
            return
        }
        if (isRuleEditorDirty(textState.text.toString(), initialSnapshot, false)) showDiscardDialog = true else onBack()
    }

    fun applyAiPayload(payload: String) {
        applyTextToEditor(payload)
        actionError = null
        showAiOverwriteDialog = false
        showAiRuleSheet = false
        scope.launch {
            validation = withContext(Dispatchers.Default) {
                parseAndValidateRuleJson(payload, categories, store.ruleGroups.value)
            }
        }
    }

    BackHandler(enabled = !exitApproved) { attemptBack() }

    val title = when (mode) {
        "edit" -> "编辑规则组 JSON"
        "import" -> "导入规则 JSON"
        else -> "新建规则组 JSON"
    }

    fun openImportPreview(v: RuleJsonValidation) {
        previewValidation = v
        showPreview = true
    }

    fun handleSave() {
        if (busyAction) return
        busyAction = true
        scope.launch {
            val res = withContext(Dispatchers.Default) { parseAndValidateRuleJson(textState.text.toString(), categories, store.ruleGroups.value) }
            validation = res
            actionError = null
            if (!res.isValid) {
                actionError = res.errors.firstOrNull()?.let { "${it.path}: ${it.message}" } ?: "校验未通过"
                busyAction = false
                return@launch
            }
            val finalGroupName = groupName.trim()
            if (mode != "import" && res.groups.size == 1) {
                if (finalGroupName.isEmpty()) {
                    actionError = "请填写规则组名称"
                    busyAction = false
                    return@launch
                }
                if (finalGroupName.length > 30) {
                    actionError = "规则组名称请控制在 30 个字以内"
                    busyAction = false
                    return@launch
                }
            }
            when (mode) {
                "edit" -> {
                    if (res.groups.size != 1) {
                        actionError = "编辑本组模式请保持单组 JSON（含 rules），不要写成整包 groups"
                    } else {
                        val p = res.groups.first()
                        val duplicateName = store.ruleGroups.value.any { it.id != groupId && it.name.trim() == finalGroupName }
                        if (duplicateName) {
                            actionError = "已存在同名规则组「$finalGroupName」，请更换组名"
                        } else {
                            val items = p.rules.map { pr -> toRuleItem(pr, store.ruleGroups.value) }
                            val groupEnabled = if (p.groupEnabledExplicit) p.enabled else targetGroup?.enabled ?: p.enabled
                            val ok = store.saveEditedRuleGroup(groupId, finalGroupName, groupEnabled, items)
                            if (ok) {
                                store.emitMessage("规则组已保存")
                                markPersistedAndExit()
                            } else actionError = "保存失败或存在同名规则组"
                        }
                    }
                }
                "create" -> {
                    if (res.groups.size == 1) {
                        val p = res.groups.first()
                        if (store.ruleGroups.value.any { it.name.trim() == finalGroupName }) {
                            actionError = "已存在同名规则组「$finalGroupName」，请更换组名"
                        } else {
                            val ok = store.saveEditedRuleGroup(null, finalGroupName, p.enabled, p.rules.map { toRuleItem(it, emptyList()) })
                            if (ok) {
                                store.emitMessage("已新建规则组")
                                markPersistedAndExit()
                            } else actionError = "新建规则组失败"
                        }
                    } else {
                        openImportPreview(res)
                    }
                }
                else -> openImportPreview(res)
            }
            busyAction = false
        }
    }

    val hasErrors = validation?.errors?.isNotEmpty() == true
    val hasChanges = isRuleEditorDirty(currentText, initialSnapshot, exitApproved)

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = title,
                onBack = { attemptBack() },
                isContentScrolled = false,
                scrollBehavior = editorScrollBehavior,
                backdrop = pageBackdrop,
                expandable = true,
                actions = {
                    TextButton(
                        text = "导入文件",
                        onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                        minWidth = 0.dp,
                        minHeight = 44.dp,
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(color = androidx.compose.ui.graphics.Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    )
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.Default) { parseAndValidateRuleJson(textState.text.toString(), categories, store.ruleGroups.value) }
                            validation = res
                            issuesDialogValidation = res
                            showIssuesDialog = true
                        }
                    },
                    modifier = Modifier.weight(1f),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                ) { Text("校验", style = MiuixTheme.textStyles.button) }
                Button(
                    onClick = { handleSave() },
                    enabled = !hasErrors && !busyAction,
                    modifier = Modifier.weight(2f),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(if (mode == "import") "校验并预览导入" else "保存并应用", style = MiuixTheme.textStyles.button, maxLines = 1) }
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .padding(top = paddingValues.calculateTopPadding(), bottom = paddingValues.calculateBottomPadding())
                .padding(horizontal = 12.dp),
        ) {
            if (mode == "create" || mode == "edit") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    TextField(
                        state = groupNameFieldState,
                        label = "规则组名称",
                        useLabelAsPlaceholder = true,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("单组含 rules，整包含 groups；category 必填，subCategory 可选", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Text("仅关键词包含匹配（忽略大小写），不支持正则、账户与账本字段", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 4.dp))
            }

            if (mode == "create" || mode == "import") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    ArrowPreference(
                        title = "用 AI 生成规则 JSON",
                        summary = "复制提示词给外部 AI，配合我的账单文件生成专属规则",
                        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        onClick = { showAiRuleSheet = true },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { pendingExampleText = null; showExampleDialog = true },
                    modifier = Modifier.weight(1f),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                ) { Text("载入示例", style = MiuixTheme.textStyles.button) }
                Button(
                    onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.Default) { parseAndValidateRuleJson(textState.text.toString(), categories, store.ruleGroups.value) }
                            validation = res
                            if (res.isValid) {
                                applyTextToEditor(formatParsedGroups(res.groups, single = !res.isPackage && res.groups.size == 1))
                                actionError = null
                            } else {
                                actionError = "格式化失败：" + (res.errors.firstOrNull()?.let { "${it.path}: ${it.message}" } ?: "JSON 不合法")
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                ) { Text("格式化", style = MiuixTheme.textStyles.button) }
            }

            TextField(
                state = textState,
                textStyle = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace),
                lineLimits = TextFieldLineLimits.Default,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            val v = validation
            val statusText = when {
                v == null -> "正在校验…"
                v.isValid -> {
                    val totalRules = v.groups.sumOf { it.rules.size }
                    val enabledRules = v.groups.sumOf { g -> g.rules.count { it.enabled } }
                    "语法有效 · ${v.groups.size} 个规则组 · 共 $totalRules 条规则（启用 $enabledRules 条）" + if (v.warnings.isNotEmpty()) " · ${v.warnings.size} 条警告" else ""
                }
                else -> "校验未通过：" + (v.errors.firstOrNull()?.let { "${it.path} ${it.message}" } ?: "") + (if (v.errors.size > 1) "（共 ${v.errors.size} 处问题）" else "")
            }
            Text(
                text = statusText,
                style = MiuixTheme.textStyles.footnote1,
                color = if (v != null && !v.isValid) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            val issuesToPreview = if (v != null && !v.isValid) v.errors.take(3) + v.warnings.take(2) else v?.warnings?.take(3).orEmpty()
            if (issuesToPreview.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 110.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    issuesToPreview.forEach { issue ->
                        val isErr = v?.errors?.contains(issue) == true
                        Text(
                            text = "${issue.path}: ${issue.message}",
                            style = MiuixTheme.textStyles.footnote2,
                            color = if (isErr) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            if (!actionError.isNullOrBlank()) {
                Text(
                    text = actionError.orEmpty(),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }

    RuleImportPreviewSheet(
        show = showPreview,
        validation = previewValidation,
        existingGroups = ruleGroups,
        backdrop = backdrop,
        onDismissRequest = { showPreview = false },
        onDismissFinished = { if (!showPreview) previewValidation = null },
        onConfirmed = { strategy ->
            val v = previewValidation
            if (v != null && v.isValid) {
                val result = store.importRuleGroups(v.groups, strategy)
                showPreview = false
                store.emitMessage(result.toastMessage)
                markPersistedAndExit()
            }
        },
    )

    RuleAiGuideSheet(
        show = showAiRuleSheet,
        onDismissRequest = { showAiRuleSheet = false },
        backdrop = backdrop,
        store = store,
        categories = categories,
        records = records,
        onPastePayload = { payload, nonJsonLike ->
            if (nonJsonLike) {
                applyAiPayload(payload)
                store.emitMessage("剪贴板内容不像标准 JSON，已填入供你检查")
            } else {
                val cur = textState.text.toString()
                if (cur.trim().isNotEmpty() && isRuleEditorDirty(cur, initialSnapshot, exitApproved)) {
                    pendingAiPayload = payload
                    showAiOverwriteDialog = true
                } else {
                    applyAiPayload(payload)
                }
            }
        },
    )

    AiOverwriteConfirmDialog(
        show = showAiOverwriteDialog,
        onDismissRequest = {
            showAiOverwriteDialog = false
            pendingAiPayload = null
        },
        onConfirm = {
            val p = pendingAiPayload
            showAiOverwriteDialog = false
            pendingAiPayload = null
            if (p != null) applyAiPayload(p)
        },
        backdrop = backdrop,
    )

    GlassDialog(
        show = showDiscardDialog,
        onDismissRequest = { showDiscardDialog = false },
        backdrop = backdrop,
        title = "放弃未保存的修改？",
        summary = "当前编辑器内容尚未保存，离开后本次修改将丢失。",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showDiscardDialog = false },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("继续编辑", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    exitApproved = true
                    showDiscardDialog = false
                    onBack()
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("放弃修改", style = MiuixTheme.textStyles.button) }
        }
    }

    GlassDialog(
        show = showExampleDialog,
        onDismissRequest = {
            if (pendingExampleText != null) pendingExampleText = null else showExampleDialog = false
        },
        backdrop = backdrop,
        title = if (pendingExampleText != null) "用示例覆盖当前编辑器内容？" else "选择示例模板",
        summary = if (pendingExampleText != null) "当前编辑器已有修改，覆盖后未保存的文本将丢失。" else null,
    ) {
        if (pendingExampleText != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                GlassDialogButton(
                    onClick = { pendingExampleText = null },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        val txt = pendingExampleText
                        pendingExampleText = null
                        showExampleDialog = false
                        if (txt != null) applyTextToEditor(txt)
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Destructive,
                ) { Text("确认覆盖", style = MiuixTheme.textStyles.button) }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassDialogButton(
                    onClick = {
                        val sample = if (mode == "import") {
                            formatPackageJson(
                                listOf(
                                    RuleGroup("", "咖啡与茶饮", true, listOf(RuleItem("", "瑞幸咖啡", categoryName = "餐饮", subCategoryName = "饮料"))),
                                    RuleGroup("", "日常通勤", true, listOf(RuleItem("", "地铁出行", categoryName = "交通"))),
                                ),
                            )
                        } else {
                            formatSingleGroupJson(RuleGroup("", "咖啡与茶饮", true, listOf(RuleItem("", "瑞幸咖啡", categoryName = "餐饮", subCategoryName = "饮料"), RuleItem("", "星巴克", categoryName = "餐饮", subCategoryName = "饮料"))))
                        }
                        if (hasChanges) pendingExampleText = sample else { showExampleDialog = false; applyTextToEditor(sample) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("简单示例", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        val template = formatPackageJson(buildPresetRuleGroupsTemplate(categories))
                        if (hasChanges) pendingExampleText = template else { showExampleDialog = false; applyTextToEditor(template) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("按我的分类生成预置词库模板", style = MiuixTheme.textStyles.button, maxLines = 1) }
                GlassDialogButton(
                    onClick = { showExampleDialog = false },
                    modifier = Modifier.fillMaxWidth(),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
            }
        }
    }

    GlassDialog(
        show = showIssuesDialog,
        onDismissRequest = { showIssuesDialog = false },
        backdrop = backdrop,
        title = "完整校验结果",
        summary = null,
    ) {
        val res = issuesDialogValidation
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (res == null) {
                Text("暂无校验结果", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            } else {
                if (res.errors.isEmpty()) {
                    Text("✓ 0 处阻断错误", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.primary)
                } else {
                    Text("共 ${res.errors.size} 处阻断错误（列前 ${minOf(30, res.errors.size)} 条）", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.error)
                }
                (res.errors.take(30).map { it to true } + res.warnings.take(30).map { it to false }).forEach { (issue, isErr) ->
                    Text(
                        text = "${issue.path}\n${issue.message}",
                        style = MiuixTheme.textStyles.footnote1,
                        color = if (isErr) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                if (res.warnings.size > 30 || res.errors.size > 30) {
                    Text("错误共 ${res.errors.size} 条，警告共 ${res.warnings.size} 条", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            GlassDialogButton(
                onClick = { showIssuesDialog = false },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                role = GlassDialogButtonRole.Primary,
            ) { Text("知道了", style = MiuixTheme.textStyles.button) }
        }
    }
}

private fun toRuleItem(pr: com.qianjiassistant.app.core.rules.ParsedRuleItem, existingGroups: List<RuleGroup>): RuleItem {
    val match = existingGroups.asSequence().flatMap { it.rules }.firstOrNull { it.type == pr.type && it.keyword.equals(pr.keyword, ignoreCase = true) }
    return RuleItem(
        id = match?.id ?: UUID.randomUUID().toString(),
        keyword = pr.keyword.trim(),
        type = pr.type,
        categoryName = pr.categoryName,
        subCategoryName = pr.subCategoryName,
        accountName = "",
        bookName = "",
        tags = match?.tags.orEmpty(),
        enabled = pr.enabled,
    )
}
