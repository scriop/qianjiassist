package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.resolveRuleCategoryForType
import com.qianjiassistant.app.core.ruleRootCategories
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

@Composable
internal fun rememberRuleTextStateSync(value: String, onValueChange: (String) -> Unit): TextFieldState {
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
internal fun RuleCategoryDropdownFields(
    type: BillType,
    categoryName: String,
    subCategoryName: String,
    categories: List<CategoryItem>,
    backdrop: Backdrop?,
    onCategoryChange: (String, String) -> Unit,
) {
    val roots = ruleRootCategories(categories, type)
    val rootItems = remember(roots) { listOf("请选择一级分类") + roots.map { it.name } }
    val rootIdx = if (categoryName.isBlank()) 0 else rootItems.indexOf(categoryName).coerceAtLeast(0)
    val sizing = GlassPopupSizing(maxHeight = 260.dp)

    GlassDropdownPreference(
        onSelectedIndexChange = { idx ->
            if (idx == 0) {
                onCategoryChange("", "")
            } else {
                val nextRoot = roots.getOrNull(idx - 1)?.name.orEmpty()
                val cleaned = resolveRuleCategoryForType(nextRoot, subCategoryName, type, categories)
                onCategoryChange(cleaned.first, cleaned.second)
            }
        },
        items = rootItems,
        selectedIndex = rootIdx,
        title = "一级分类",
        backdrop = backdrop,
        sizing = sizing,
        renderInRootScaffold = false,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    )

    val kids = remember(categories, categoryName, type) {
        if (categoryName.isBlank()) emptyList()
        else categories.filter { it.type == type && it.parentName == categoryName }
    }
    val kidItems = remember(kids) { listOf("不指定二级分类") + kids.map { it.name } }
    val kidIdx = if (subCategoryName.isBlank()) 0 else kidItems.indexOf(subCategoryName).coerceAtLeast(0)
    GlassDropdownPreference(
        onSelectedIndexChange = { idx ->
            if (categoryName.isBlank()) return@GlassDropdownPreference
            val nextSub = if (idx == 0) "" else kids.getOrNull(idx - 1)?.name.orEmpty()
            onCategoryChange(categoryName, nextSub)
        },
        items = kidItems,
        selectedIndex = kidIdx,
        title = "二级分类（可选）",
        backdrop = backdrop,
        enabled = categoryName.isNotBlank(),
        sizing = sizing,
        renderInRootScaffold = false,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    )
}

class RuleItemEditorState {
    var show by mutableStateOf(false)
    var sessionId by mutableIntStateOf(0)
    var groupId by mutableStateOf("")
    var groupName by mutableStateOf("")
    var initial by mutableStateOf<RuleItem?>(null)

    fun open(groupId: String, groupName: String, rule: RuleItem? = null) {
        this.groupId = groupId
        this.groupName = groupName
        this.initial = rule
        sessionId++
        show = true
    }
}

@Composable
fun rememberRuleItemEditorState(): RuleItemEditorState = remember { RuleItemEditorState() }

@Composable
fun RuleItemEditorHost(
    state: RuleItemEditorState,
    store: LocalStore,
    backdrop: Backdrop?,
) {
    val categories by store.categories.collectAsState()
    var pendingDeleteRule by remember { mutableStateOf<RuleItem?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    GlassBottomSheet(
        show = state.show,
        onDismissRequest = { state.show = false },
        onDismissFinished = {
            if (!state.show) {
                if (pendingDeleteRule != null) {
                    showDeleteConfirm = true
                } else {
                    state.initial = null
                }
            }
        },
        backdrop = backdrop,
        title = if (state.initial == null) "添加识别规则" else "编辑识别规则",
        headerBottomContent = {
            Text(
                text = "所属规则组：${state.groupName} · 账户账本走默认配置",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        },
    ) { sheetPadding ->
        key(state.sessionId) {
            val initial = state.initial
            var keyword by remember { mutableStateOf(initial?.keyword.orEmpty()) }
            var type by remember { mutableStateOf(if (initial?.type == BillType.INCOME) BillType.INCOME else BillType.EXPENSE) }
            val initialClean = remember {
                resolveRuleCategoryForType(initial?.categoryName.orEmpty(), initial?.subCategoryName.orEmpty(), type, categories)
            }
            var categoryName by remember { mutableStateOf(initialClean.first) }
            var subCategoryName by remember { mutableStateOf(initialClean.second) }
            var errorText by remember { mutableStateOf<String?>(null) }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(sheetPadding)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextField(
                        state = rememberRuleTextStateSync(keyword) { keyword = it; errorText = null },
                        label = "商户关键词",
                        useLabelAsPlaceholder = true,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CapsuleSegmentedTabs(
                        tabs = listOf("支出", "收入"),
                        selectedIndex = if (type == BillType.INCOME) 1 else 0,
                        onSelect = { idx ->
                            val nextType = if (idx == 1) BillType.INCOME else BillType.EXPENSE
                            type = nextType
                            val cleaned = resolveRuleCategoryForType(categoryName, subCategoryName, nextType, categories)
                            categoryName = cleaned.first
                            subCategoryName = cleaned.second
                            errorText = null
                        },
                        backdrop = backdrop,
                    )
                    GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(vertical = 4.dp)) {
                        RuleCategoryDropdownFields(
                            type = type,
                            categoryName = categoryName,
                            subCategoryName = subCategoryName,
                            categories = categories,
                            backdrop = backdrop,
                            onCategoryChange = { c, s -> categoryName = c; subCategoryName = s; errorText = null },
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { state.show = false },
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                    ) { Text("取消", style = MiuixTheme.textStyles.button) }
                    Button(
                        onClick = {
                            val k = keyword.trim()
                            when {
                                k.isEmpty() -> errorText = "请填写商户关键词"
                                categoryName.isBlank() -> errorText = "请选择一级分类"
                                else -> {
                                    val newRule = RuleItem(
                                        id = initial?.id ?: UUID.randomUUID().toString(),
                                        keyword = k,
                                        type = type,
                                        categoryName = categoryName,
                                        subCategoryName = subCategoryName,
                                        accountName = "",
                                        bookName = "",
                                        tags = initial?.tags.orEmpty(),
                                        enabled = initial?.enabled ?: true,
                                    )
                                    val ok = store.upsertRuleInGroup(state.groupId, newRule)
                                    if (ok) {
                                        state.show = false
                                        store.emitMessage("规则已保存")
                                    } else {
                                        errorText = "该关键词在此规则组中已存在或保存失败"
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(2f),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("保存", style = MiuixTheme.textStyles.button) }
                }

                if (initial != null) {
                    GlassDialogButton(
                        onClick = {
                            pendingDeleteRule = initial
                            state.show = false
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        role = GlassDialogButtonRole.Destructive,
                    ) { Text("删除此规则", style = MiuixTheme.textStyles.button, maxLines = 1) }
                }
            }
        }
    }

    GlassDialog(
        show = showDeleteConfirm,
        onDismissRequest = { showDeleteConfirm = false },
        backdrop = backdrop,
        title = "删除识别规则？",
        summary = pendingDeleteRule?.let { "将从规则组中删除关键词「${it.keyword}」，不影响钱迹 App 内数据。" },
        onDismissFinished = {
            if (!showDeleteConfirm) {
                pendingDeleteRule = null
                if (!state.show) state.initial = null
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = { showDeleteConfirm = false },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = {
                    val target = pendingDeleteRule
                    if (target != null) store.deleteRule(target.id)
                    showDeleteConfirm = false
                    store.emitMessage("已删除规则")
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Destructive,
            ) { Text("删除", style = MiuixTheme.textStyles.button) }
        }
    }
}
