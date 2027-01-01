package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.update.downloadFailureTitle
import com.qianjiassistant.app.core.update.formatDownloadSizeText
import com.qianjiassistant.app.data.UpdateController
import com.qianjiassistant.app.data.UpdateDownloadStatus
import com.qianjiassistant.app.data.UpdateUiState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun UpdateDownloadStatusCard(uiState: UpdateUiState, controller: UpdateController) {
    val dl = uiState.download ?: return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when (dl.status) {
                UpdateDownloadStatus.DOWNLOADING -> {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "正在下载 v${dl.release.versionName}",
                            style = MiuixTheme.textStyles.subtitle,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${dl.progress}%",
                            style = MiuixTheme.textStyles.subtitle,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (dl.progress.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val sizeText = formatDownloadSizeText(dl.downloadedBytes, dl.totalBytes)
                        Text(
                            text = if (sizeText.isNotEmpty()) "$sizeText · 完成后自动校验" else "完成后自动校验",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { controller.cancelDownload() },
                            modifier = Modifier.defaultMinSize(minWidth = 96.dp),
                            minHeight = 50.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                        ) { Text("取消", style = MiuixTheme.textStyles.button) }
                    }
                }
                UpdateDownloadStatus.COMPLETED -> {
                    Text(
                        text = "v${dl.release.versionName} 安装包已就绪",
                        style = MiuixTheme.textStyles.subtitle,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "已通过完整性校验，可安装",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    Button(
                        onClick = { controller.installDownload() },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("去安装", style = MiuixTheme.textStyles.button) }
                }
                UpdateDownloadStatus.FAILED -> {
                    Text(
                        text = downloadFailureTitle(dl.errorMessage),
                        style = MiuixTheme.textStyles.subtitle,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.error,
                    )
                    Text(
                        text = dl.errorMessage ?: "下载失败，请检查网络后重试",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = { controller.clearFinishedDownload() },
                            modifier = Modifier.weight(1f),
                            minHeight = 50.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryVariant),
                        ) { Text("取消", style = MiuixTheme.textStyles.button) }
                        Button(
                            onClick = { controller.startDownload(dl.release) },
                            modifier = Modifier.weight(1f),
                            minHeight = 50.dp,
                            cornerRadius = 16.dp,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) { Text("重新下载", style = MiuixTheme.textStyles.button) }
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingUpdateDownloadBar(uiState: UpdateUiState, controller: UpdateController, backdrop: Backdrop?) {
    val dl = uiState.download ?: return
    if (uiState.dialogVisible) return
    if (dl.status != UpdateDownloadStatus.DOWNLOADING && dl.status != UpdateDownloadStatus.COMPLETED) return

    GlassFloatingToolbar(
        modifier = Modifier.fillMaxWidth(),
        backdrop = backdrop,
        cornerRadius = 20.dp,
        outSidePadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    ) {
        when (dl.status) {
            UpdateDownloadStatus.DOWNLOADING -> {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Download),
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Button(
                            onClick = { controller.showDialog() },
                            modifier = Modifier.weight(1f),
                            minWidth = 0.dp,
                            minHeight = 44.dp,
                            cornerRadius = 12.dp,
                            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(color = Color.Transparent),
                        ) {
                            Text(
                                text = "下载新版本 v${dl.release.versionName}",
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val sizeText = formatDownloadSizeText(dl.downloadedBytes, dl.totalBytes)
                        if (sizeText.isNotEmpty()) {
                            Text(
                                text = sizeText,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        Text(
                            text = "${dl.progress}%",
                            style = MiuixTheme.textStyles.body2.copy(fontFeatureSettings = "tnum"),
                            color = MiuixTheme.colorScheme.primary,
                        )
                        IconButton(
                            onClick = { controller.cancelDownload() },
                            minWidth = 44.dp,
                            minHeight = 44.dp,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close),
                                contentDescription = "取消下载",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (dl.progress.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            UpdateDownloadStatus.COMPLETED -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Button(
                        onClick = { controller.showDialog() },
                        modifier = Modifier.weight(1f),
                        minHeight = 50.dp,
                        cornerRadius = 12.dp,
                        colors = ButtonDefaults.buttonColors(color = Color.Transparent),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "v${dl.release.versionName} 安装包已就绪",
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "校验通过 · 点卡片查看日志",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Button(
                        onClick = { controller.installDownload() },
                        modifier = Modifier.defaultMinSize(minWidth = 88.dp).padding(start = 8.dp),
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("去安装", style = MiuixTheme.textStyles.button) }
                }
            }
            UpdateDownloadStatus.FAILED -> Unit
        }
    }
}
