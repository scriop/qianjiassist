package com.qianjiassistant.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Export
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal sealed interface PendingGroupSheetAction {
    data class OpenItems(val groupId: String, val filter: Int) : PendingGroupSheetAction
    data class Rename(val groupId: String) : PendingGroupSheetAction
    data class EditJson(val groupId: String) : PendingGroupSheetAction
    data class DeleteGroup(val groupId: String) : PendingGroupSheetAction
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

    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        backdrop = backdrop,
        title = null,
        onDismissFinished = onDismissFinished,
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

            val summary = remember(g) { groupSummary(g) }
            val expenseCount = remember(g.rules) { g.rules.count { it.type == BillType.EXPENSE } }
            val incomeCount = remember(g.rules) { g.rules.count { it.type == BillType.INCOME } }

            Text(
                text = g.name,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { onPendingAction(PendingGroupSheetAction.Rename(g.id)) },
                    minWidth = 48.dp,
                    minHeight = 48.dp,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Edit.toImageVector(),
                        contentDescription = "修改规则组名称",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = { onPendingAction(PendingGroupSheetAction.EditJson(g.id)) },
                    minWidth = 48.dp,
                    minHeight = 48.dp,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Document.toImageVector(),
                        contentDescription = "编辑本组 JSON",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = { onExportGroup(g) },
                    minWidth = 48.dp,
                    minHeight = 48.dp,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Export.toImageVector(),
                        contentDescription = "导出 .json 文件",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = { onPendingAction(PendingGroupSheetAction.DeleteGroup(g.id)) },
                    minWidth = 48.dp,
                    minHeight = 48.dp,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                        contentDescription = "删除规则组",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}
