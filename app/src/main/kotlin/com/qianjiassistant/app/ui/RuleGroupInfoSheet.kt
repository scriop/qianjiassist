package com.qianjiassistant.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.RuleGroup
import com.qianjiassistant.app.core.rules.formatSingleGroupJson
import com.qianjiassistant.app.core.rules.groupSummary
import com.qianjiassistant.app.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal sealed interface PendingGroupSheetAction {
    data class OpenItems(val groupId: String, val filter: Int) : PendingGroupSheetAction
    data class Rename(val groupId: String) : PendingGroupSheetAction
    data class EditJson(val groupId: String) : PendingGroupSheetAction
}

@Composable
internal fun RuleGroupInfoSheet(
    show: Boolean,
    group: RuleGroup?,
    store: LocalStore,
    backdrop: Backdrop?,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onPendingAction: (PendingGroupSheetAction) -> Unit,
    onExportGroup: (RuleGroup) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lastGroup by remember { mutableStateOf<RuleGroup?>(group) }
    if (group != null) lastGroup = group
    var deleteConfirm by remember(group?.id) { mutableStateOf(false) }

    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        backdrop = backdrop,
        title = null,
        onDismissFinished = {
            deleteConfirm = false
            onDismissFinished()
        },
    ) { sheetPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(sheetPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .padding(bottom = 10.dp),
        ) {
            val g = group ?: lastGroup
            if (g == null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    Text(
                        text = "该规则组已不存在",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                return@Column
            }

            AnimatedContent(
                targetState = deleteConfirm,
                modifier = Modifier.fillMaxWidth(),
            ) { confirm ->
                if (confirm) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(
                            text = "删除规则组？",
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        )
                        Text(
                            text = "将从本机删除规则组「${g.name}」及其中 ${g.rules.size} 条规则，不影响钱迹 App 内已有账单。",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlassDialogButton(
                                onClick = { deleteConfirm = false },
                                modifier = Modifier.weight(1f),
                                role = GlassDialogButtonRole.Normal,
                            ) { Text("取消", style = MiuixTheme.textStyles.button) }
                            GlassDialogButton(
                                onClick = {
                                    store.deleteRuleGroup(g.id)
                                    store.emitMessage("已删除规则组")
                                    onDismissRequest()
                                },
                                modifier = Modifier.weight(1f),
                                role = GlassDialogButtonRole.Destructive,
                            ) { Text("确认删除", style = MiuixTheme.textStyles.button) }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = g.name,
                            style = MiuixTheme.textStyles.title2,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val summary = remember(g) { groupSummary(g) }
                        val expenseCount = remember(g.rules) { g.rules.count { it.type == BillType.EXPENSE } }
                        val incomeCount = remember(g.rules) { g.rules.count { it.type == BillType.INCOME } }
                        Text(
                            text = "$summary · 本地规则组",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            ArrowPreference(
                                title = "全部规则",
                                summary = "共 ${g.rules.size} 条规则",
                                onClick = { onPendingAction(PendingGroupSheetAction.OpenItems(g.id, 0)) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            ArrowPreference(
                                title = "支出规则",
                                summary = "共 ${expenseCount} 条支出规则",
                                onClick = { onPendingAction(PendingGroupSheetAction.OpenItems(g.id, 1)) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            ArrowPreference(
                                title = "收入规则",
                                summary = "共 ${incomeCount} 条收入规则",
                                onClick = { onPendingAction(PendingGroupSheetAction.OpenItems(g.id, 2)) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            ArrowPreference(
                                title = "复制本组 JSON",
                                summary = "复制格式化 JSON 到系统剪贴板",
                                onClick = {
                                    scope.launch {
                                        val json = withContext(Dispatchers.Default) { formatSingleGroupJson(g) }
                                        val cm = context.getSystemService(ClipboardManager::class.java)
                                        cm?.setPrimaryClip(ClipData.newPlainText("rule_group", json))
                                        store.emitMessage("已复制本组 JSON")
                                    }
                                },
                            )
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            ArrowPreference(
                                title = "修改组名",
                                summary = "修改当前规则组的名称",
                                onClick = { onPendingAction(PendingGroupSheetAction.Rename(g.id)) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            ArrowPreference(
                                title = "编辑本组 JSON",
                                summary = "批量查看或修改本组全部规则 JSON",
                                onClick = { onPendingAction(PendingGroupSheetAction.EditJson(g.id)) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                            ArrowPreference(
                                title = "导出 JSON 文件",
                                summary = "保存为 .json 文件到本机，便于备份分享",
                                onClick = { onExportGroup(g) },
                            )
                        }

                        Button(
                            onClick = { deleteConfirm = true },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            minHeight = 50.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                        ) {
                            Text(
                                text = "删除规则组",
                                style = MiuixTheme.textStyles.button,
                                color = MiuixTheme.colorScheme.error,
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
