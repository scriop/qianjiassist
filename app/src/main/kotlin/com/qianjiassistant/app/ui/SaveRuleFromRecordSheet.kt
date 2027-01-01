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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RuleItem
import com.qianjiassistant.app.core.resolveRuleCategoryForType
import com.qianjiassistant.app.core.rules.SaveRuleStatus
import com.qianjiassistant.app.core.rules.parseRecordCategoryPath
import com.qianjiassistant.app.data.LocalStore
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.theme.MiuixTheme

const val NEW_GROUP_OPTION_LABEL = "＋ 新建规则组"

@Composable
fun SaveRuleFromRecordSheet(
    show: Boolean,
    record: BillRecord?,
    store: LocalStore,
    backdrop: Backdrop?,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    val ruleGroups by store.ruleGroups.collectAsState()
    val categories by store.categories.collectAsState()

    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        backdrop = backdrop,
        title = "保存为规则",
        headerBottomContent = {
            Text(
                text = "来自识别记录 · 仅写入本机规则组",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        },
    ) { sheetPadding ->
        val r = record
        if (r != null) {
            key(r.id, r.merchant) {
                val initType = if (r.type == BillType.INCOME) BillType.INCOME else BillType.EXPENSE
                var type by remember { mutableStateOf(initType) }
                var keyword by remember { mutableStateOf(r.merchant.trim()) }
                val initialCat = remember {
                    val split = parseRecordCategoryPath(r.categoryPath)
                    resolveRuleCategoryForType(split.first, split.second, initType, categories)
                }
                var categoryName by remember { mutableStateOf(initialCat.first) }
                var subCategoryName by remember { mutableStateOf(initialCat.second) }

                val groupItems = remember(ruleGroups) { ruleGroups.map { it.name } + NEW_GROUP_OPTION_LABEL }
                val initGroupIdx = remember {
                    val initKw = r.merchant.trim()
                    val foundIdx = ruleGroups.indexOfFirst { g ->
                        g.rules.any { it.type == initType && it.keyword.equals(initKw, ignoreCase = true) }
                    }
                    if (foundIdx >= 0) foundIdx else 0
                }
                var groupIdx by remember { mutableIntStateOf(initGroupIdx) }
                var newGroupName by remember { mutableStateOf("") }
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
                        Text(
                            text = if (r.type == BillType.TRANSFER) "转账记录请手动选择收支类型后保存；账户与账本不参与规则。" else "默认取商户名，可精简为品牌词；账户与账本不参与规则。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 4.dp),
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
                            GlassDropdownPreference(
                                onSelectedIndexChange = { groupIdx = it; errorText = null },
                                items = groupItems,
                                selectedIndex = groupIdx.coerceIn(0, (groupItems.size - 1).coerceAtLeast(0)),
                                title = "所属规则组",
                                summary = "同名规则将更新分类，不重复添加",
                                backdrop = backdrop,
                                sizing = GlassPopupSizing(maxHeight = 260.dp),
                                renderInRootScaffold = false,
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            )
                            if (groupIdx >= ruleGroups.size) {
                                TextField(
                                    state = rememberRuleTextStateSync(newGroupName) { newGroupName = it; errorText = null },
                                    label = "新规则组名称",
                                    useLabelAsPlaceholder = true,
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    if (!errorText.isNullOrBlank()) {
                        Text(
                            text = errorText.orEmpty(),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = onDismissRequest,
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
                                    groupIdx >= ruleGroups.size && newGroupName.trim().isEmpty() -> errorText = "请填写新规则组名称"
                                    groupIdx >= ruleGroups.size && ruleGroups.any { it.name.trim() == newGroupName.trim() } ->
                                        errorText = "组名已存在，请直接选择上方已有规则组"
                                    else -> {
                                        val targetGroupId = if (groupIdx < ruleGroups.size) ruleGroups[groupIdx].id else null
                                        val result = store.saveRuleFromRecord(
                                            existingGroupId = targetGroupId,
                                            newGroupName = newGroupName,
                                            rule = RuleItem(
                                                id = "",
                                                keyword = k,
                                                type = type,
                                                categoryName = categoryName,
                                                subCategoryName = subCategoryName,
                                                accountName = "",
                                                bookName = "",
                                                tags = "",
                                                enabled = true,
                                            ),
                                        )
                                        if (result != null) {
                                            onDismissRequest()
                                            store.emitMessage(
                                                if (result.status == SaveRuleStatus.ADDED) "已添加到规则组「${result.groupName}」"
                                                else "已更新组内同名规则「${result.keyword}」"
                                            )
                                        } else {
                                            errorText = "保存失败，请检查规则组名称"
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(2f),
                            minHeight = 50.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) { Text("保存到规则组", style = MiuixTheme.textStyles.button, maxLines = 1) }
                    }
                }
            }
        }
    }
}
