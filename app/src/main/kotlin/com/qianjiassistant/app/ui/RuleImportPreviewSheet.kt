package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.rules.RuleImportStrategy
import com.qianjiassistant.app.core.rules.RuleJsonIssue
import com.qianjiassistant.app.core.rules.RuleJsonValidation
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RuleImportPreviewSheet(
    show: Boolean,
    validation: RuleJsonValidation?,
    existingGroups: List<RuleGroup>,
    backdrop: Backdrop?,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onConfirmed: (strategy: RuleImportStrategy) -> Unit,
) {
    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        backdrop = backdrop,
        title = "导入预览",
        headerBottomContent = {
            Text(
                text = if (validation?.isPackage == true) "识别为整包规则 JSON · 确认无误后一次写入" else "识别为单组 / 整包规则 JSON · 确认无误后一次写入",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        },
    ) { sheetPadding ->
        var strategyIndex by remember(show) { mutableIntStateOf(0) }
        val existingNames = existingGroups.map { it.name.trim() }.toSet()
        val incomingGroups = validation?.groups.orEmpty()
        val newGroupCount = incomingGroups.count { it.name.trim() !in existingNames }
        val updateGroupCount = incomingGroups.count { it.name.trim() in existingNames }
        val importedRuleCount = incomingGroups.sumOf { it.rules.size }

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
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        StatColumn("新增规则组", newGroupCount, Modifier.weight(1f))
                        StatColumn("更新规则组", updateGroupCount, Modifier.weight(1f))
                        StatColumn("规则总数", importedRuleCount, Modifier.weight(1f))
                    }
                }

                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("同名规则组处理方式", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.onSurface)
                        CapsuleSegmentedTabs(
                            tabs = listOf("合并追加", "替换同名组"),
                            selectedIndex = strategyIndex,
                            onSelect = { strategyIndex = it },
                            backdrop = null,
                        )
                        Text(
                            text = if (strategyIndex == 0) "按「收支类型 + 关键词」更新或新增，不删除组内其他旧规则。" else "同名组内规则将完全以本次 JSON 为准替换（组名与列表位置不变）。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                SmallTitle(text = "校验结果", modifier = Modifier.padding(horizontal = 8.dp))
                GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
                    val errors = validation?.errors.orEmpty()
                    val warnings = validation?.warnings.orEmpty()
                    if (validation == null) {
                        Text("暂无校验数据", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(14.dp))
                    } else {
                        if (errors.isEmpty()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("✓", style = MiuixTheme.textStyles.title4, color = MiuixTheme.colorScheme.primary)
                                Spacer(Modifier.weight(0.04f))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("语法与字段校验通过", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                                    Text("${incomingGroups.size} 个规则组共 $importedRuleCount 条规则，0 处阻断错误", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                            }
                        } else {
                            Text("存在 ${errors.size} 处阻断错误，请修正后重新校验", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.error, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                            val shownErrors = errors.take(30)
                            shownErrors.forEachIndexed { i, issue ->
                                IssueRow(issue, isError = true)
                                HorizontalDivider(modifier = Modifier.padding(start = 14.dp), thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            }
                            if (errors.size > shownErrors.size) {
                                Text("… 其余 ${errors.size - shownErrors.size} 处错误请点页面「校验」查看", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(14.dp))
                            }
                        }

                        if (warnings.isNotEmpty()) {
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            val shownWarnings = warnings.take(30)
                            shownWarnings.forEach { issue ->
                                IssueRow(issue, isError = false)
                            }
                            if (warnings.size > shownWarnings.size) {
                                Text("… 另有 ${warnings.size - shownWarnings.size} 条警告未列出", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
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
                        val strat = if (strategyIndex == 1) RuleImportStrategy.REPLACE_SAME_NAME else RuleImportStrategy.MERGE_APPEND
                        onConfirmed(strat)
                    },
                    enabled = validation?.isValid == true,
                    modifier = Modifier.weight(2f),
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("确认导入 $importedRuleCount 条", style = MiuixTheme.textStyles.button, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value.toString(), style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
        Text(text = label, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun IssueRow(issue: RuleJsonIssue, isError: Boolean) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Text(
            text = if (isError) "✕" else "!",
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Bold,
            color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
        )
        Spacer(Modifier.weight(0.03f))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = issue.path,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
                color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = issue.message,
                style = MiuixTheme.textStyles.body2,
                color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
