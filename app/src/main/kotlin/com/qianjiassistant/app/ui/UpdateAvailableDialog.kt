package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.update.ReleaseNotesParser
import com.qianjiassistant.app.data.UpdateController
import com.qianjiassistant.app.data.UpdateDownloadStatus
import com.qianjiassistant.app.data.UpdateUiState
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable
fun UpdateAvailableDialog(
    uiState: UpdateUiState,
    controller: UpdateController,
    backdrop: Backdrop? = null,
) {
    val activeRelease = uiState.download?.release ?: uiState.available
    val titleText = activeRelease?.versionName?.let { "发现新版本 V $it" } ?: "发现新版本"

    GlassDialog(
        show = uiState.dialogVisible,
        onDismissRequest = { controller.dismissDialog() },
        backdrop = backdrop,
        title = titleText,
        summary = null,
    ) {
        if (activeRelease == null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                GlassDialogButton(
                    onClick = { controller.dismissDialog() },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("关闭", style = MiuixTheme.textStyles.button) }
            }
            return@GlassDialog
        }

        val sizeText = if (activeRelease.sizeBytes > 0) {
            String.format(Locale.ROOT, "%.1f MB", activeRelease.sizeBytes / 1048576.0)
        } else null
        val dateText = activeRelease.publishedAt?.substringBefore('T')?.take(10)?.takeIf { it.length == 10 }
        val infoLine = listOfNotNull(sizeText, dateText).joinToString(" · ")
        val sections = ReleaseNotesParser.parse(activeRelease.notes)
        val download = uiState.download

        Column(modifier = Modifier.fillMaxWidth()) {
            if (infoLine.isNotEmpty()) {
                Text(
                    text = infoLine,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }

            if (sections.isEmpty()) {
                Text("包含最新改进和修复。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    state = rememberLazyListState(),
                ) {
                    items(sections.size) { i ->
                        val s = sections[i]
                        if (!s.title.isNullOrBlank()) {
                            Text(
                                text = s.title,
                                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        s.items.forEach { note ->
                            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                Text("•", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
                                Spacer(Modifier.size(6.dp))
                                Text(note, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            when {
                download == null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassDialogButton(
                            onClick = { controller.dismissDialog() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Normal,
                        ) { Text("稍后", style = MiuixTheme.textStyles.button) }
                        GlassDialogButton(
                            onClick = { controller.startDownload(activeRelease) },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Primary,
                        ) { Text("下载", style = MiuixTheme.textStyles.button) }
                    }
                }
                download.status == UpdateDownloadStatus.DOWNLOADING -> {
                    LinearProgressIndicator(
                        progress = { (download.progress.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "下载中… ${download.progress}%",
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassDialogButton(
                            onClick = { controller.cancelDownload() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Normal,
                        ) { Text("取消下载", style = MiuixTheme.textStyles.button) }
                        GlassDialogButton(
                            onClick = { controller.dismissDialog() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Primary,
                        ) { Text("后台下载", style = MiuixTheme.textStyles.button) }
                    }
                }
                download.status == UpdateDownloadStatus.COMPLETED -> {
                    Text(
                        text = "下载完成，安装包已通过完整性校验",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassDialogButton(
                            onClick = { controller.dismissDialog() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Normal,
                        ) { Text("稍后", style = MiuixTheme.textStyles.button) }
                        GlassDialogButton(
                            onClick = { controller.installDownload() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Primary,
                        ) { Text("去安装", style = MiuixTheme.textStyles.button) }
                    }
                }
                else -> {
                    Text(
                        text = download.errorMessage ?: "下载失败，请检查网络后重试",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassDialogButton(
                            onClick = { controller.cancelDownload() },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Normal,
                        ) { Text("取消", style = MiuixTheme.textStyles.button) }
                        GlassDialogButton(
                            onClick = { controller.startDownload(activeRelease) },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Primary,
                        ) { Text("重试", style = MiuixTheme.textStyles.button) }
                    }
                }
            }
        }
    }
}
