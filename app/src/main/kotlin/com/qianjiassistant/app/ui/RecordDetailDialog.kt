package com.qianjiassistant.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.TimeFormats
import com.qianjiassistant.app.core.accountOrUnset
import com.qianjiassistant.app.core.bookOrUnset
import com.qianjiassistant.app.core.recordAmountDisplay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RecordDetailDialog(
    show: Boolean,
    record: BillRecord?,
    backdrop: Backdrop?,
    deleteConfirm: Boolean,
    busy: Boolean,
    onDeleteConfirmChange: (Boolean) -> Unit,
    onCopyReenter: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissRequest: () -> Unit,
    onDismissFinished: () -> Unit,
    onSaveAsRule: (() -> Unit)? = null,
) {
    GlassDialog(
        show = show,
        backdrop = backdrop,
        onDismissRequest = { if (!busy) onDismissRequest() },
        onDismissFinished = onDismissFinished,
        title = null,
        summary = null,
    ) {
        val r = record ?: return@GlassDialog

        AnimatedContent(
            targetState = deleteConfirm,
            modifier = Modifier.fillMaxWidth(),
        ) { confirm ->
            if (confirm) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "删除这条识别记录？",
                        style = MiuixTheme.textStyles.title4,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                    Text(
                        text = "仅删除本机记录，不影响钱迹已有账单，删除后不可恢复。",
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassDialogButton(
                            onClick = { onDeleteConfirmChange(false) },
                            enabled = !busy,
                            role = GlassDialogButtonRole.Normal,
                            modifier = Modifier.weight(1f),
                        ) { Text("取消", style = MiuixTheme.textStyles.button) }
                        GlassDialogButton(
                            onClick = onConfirmDelete,
                            enabled = !busy,
                            role = GlassDialogButtonRole.Destructive,
                            modifier = Modifier.weight(1f),
                        ) { Text("确认删除", style = MiuixTheme.textStyles.button) }
                    }
                }
            } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SourceAppIcon(source = r.source, size = 56.dp)

                Text(
                    text = r.merchant.ifBlank { "未命名商户" },
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = recordAmountDisplay(r.type, r.amountCents),
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.Medium,
                    color = amountColorForType(r.type),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                RecordStatusBadge(status = r.status)

                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        DetailFieldRow("时间", TimeFormats.format(r.timeMillis).substring(0, 16))
                        DetailFieldRow("识别源", r.source)
                        DetailFieldRow("账本", bookOrUnset(r.bookName))
                        DetailFieldRow("账户", accountOrUnset(r.accountName))
                    }
                }

                if (onSaveAsRule != null && r.merchant.isNotBlank()) {
                    GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                        ArrowPreference(
                            title = "保存为规则",
                            summary = if (r.categoryPath.isNullOrBlank()) "选择目标分类加入规则组" else "以分类「${r.categoryPath.replace("/::/", " / ")}」加入规则组",
                            onClick = { if (!busy) onSaveAsRule() },
                        )
                    }
                }
                if (r.status == RecordStatus.SUBMITTED) {
                    Text(
                        text = "已提交表示已调起钱迹，最终结果以钱迹账单为准。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassDialogButton(
                        onClick = onCopyReenter,
                        enabled = !busy,
                        role = GlassDialogButtonRole.Normal,
                        insideMargin = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("复制重记", style = MiuixTheme.textStyles.button, maxLines = 1)
                    }
                    GlassDialogButton(
                        onClick = onDismissRequest,
                        enabled = !busy,
                        role = GlassDialogButtonRole.Primary,
                        insideMargin = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("关闭", style = MiuixTheme.textStyles.button, maxLines = 1)
                    }
                }

                GlassDialogButton(
                    onClick = { onDeleteConfirmChange(true) },
                    enabled = !busy,
                    role = GlassDialogButtonRole.Destructive,
                    insideMargin = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("删除记录", style = MiuixTheme.textStyles.button, maxLines = 1)
                }
            }
        }
    }
    }
}

@Composable
private fun DetailFieldRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            modifier = Modifier.width(68.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
