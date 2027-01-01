package com.qianjiassistant.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.rules.buildMerchantSamples
import com.qianjiassistant.app.core.rules.buildPrompt
import com.qianjiassistant.app.core.rules.extractJsonPayload
import com.qianjiassistant.app.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RuleAiGuideSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    backdrop: Backdrop?,
    store: LocalStore,
    categories: List<CategoryItem>,
    records: List<BillRecord>,
    onPastePayload: (payload: String, nonJsonLike: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainPrompt = remember(categories) { buildPrompt(categories, emptyList(), expectBillFile = true) }

    fun copyPrompt(label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        backdrop = backdrop,
        title = "用 AI 生成规则",
    ) { sheetPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(sheetPadding)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "上传自己的账单导出文件给 AI 分析，比只给提示词生成的规则更贴合你的消费习惯。",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "① 复制规则生成提示词",
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Button(
                    onClick = {
                        copyPrompt("AI规则提示词", mainPrompt)
                        store.emitMessage("提示词已复制，请连同钱迹账单导出文件一起发给外部 AI")
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minHeight = 48.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("复制 AI 提示词（配合账单文件）", style = MiuixTheme.textStyles.button, maxLines = 1)
                }
                TextButton(
                    text = "不上传文件？改用我的高频商户样本生成",
                    onClick = {
                        scope.launch {
                            val samples = withContext(Dispatchers.Default) { buildMerchantSamples(records, 80) }
                            if (samples.isEmpty()) {
                                copyPrompt("AI规则提示词", mainPrompt)
                                store.emitMessage("暂无足够的本地商户样本，已复制配合账单文件的提示词")
                            } else {
                                val samplePrompt = withContext(Dispatchers.Default) {
                                    buildPrompt(categories, samples, expectBillFile = false)
                                }
                                copyPrompt("AI规则提示词", samplePrompt)
                                store.emitMessage("已复制含高频商户统计的提示词（含本地商户名，外发前请自行确认）")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minHeight = 36.dp,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    textStyle = MiuixTheme.textStyles.footnote1,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "② 上传账单文件给 AI",
                        style = MiuixTheme.textStyles.subtitle,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "关键步骤",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .background(MiuixTheme.colorScheme.tertiaryContainer, RoundedCornerShape(10.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = "在 Kimi、DeepSeek、Gemini 等支持文件上传的 AI 对话里，先粘贴刚复制的提示词，再点「+ / 附件」上传钱迹导出的账单文件后一起发送。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    text = "钱迹导出方法：【我的】→【账单管理】→【账单导出】→ 选 JSON（或 Excel/CSV），保存或分享后文件通常在 Download 目录（QianJi_*.txt）。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .background(MiuixTheme.colorScheme.secondaryVariant, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
                Text(
                    text = "隐私提示：账单含个人消费明细与商户信息，是否上传外部 AI 请自行确认；本 App 不会读取或联网上传你的账单文件。",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(0.dp),
            ) {
                ArrowPreference(
                    title = "③ 粘贴 AI 结果到编辑器",
                    summary = "自动去除代码围栏、填入并立即校验分类",
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    onClick = {
                        val clipText = try {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        } catch (_: Exception) { null }
                        if (clipText.isNullOrBlank()) {
                            store.emitMessage("剪贴板为空，请先复制 AI 返回的 JSON")
                        } else {
                            val payload = extractJsonPayload(clipText).trim()
                            if (payload.isBlank()) {
                                store.emitMessage("剪贴板为空，请先复制 AI 返回的 JSON")
                            } else if (!payload.startsWith("{") && !payload.startsWith("[")) {
                                onPastePayload(payload, true)
                            } else {
                                onPastePayload(payload, false)
                            }
                        }
                    },
                )
            }

            Text(
                text = "生成结果以本 App 校验提示为准；纯文本仅在本地处理，本 App 不会联网发送。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
fun AiOverwriteConfirmDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    backdrop: Backdrop?,
) {
    GlassDialog(
        show = show,
        onDismissRequest = onDismissRequest,
        backdrop = backdrop,
        title = "用 AI 返回的 JSON 覆盖当前内容？",
        summary = "当前编辑器已有修改，填入后将覆盖未保存的文本。自动去除代码围栏并立即执行分类校验。",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            GlassDialogButton(
                onClick = onDismissRequest,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            ) { Text("取消", style = MiuixTheme.textStyles.button) }
            GlassDialogButton(
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            ) { Text("填入", style = MiuixTheme.textStyles.button) }
        }
    }
}
