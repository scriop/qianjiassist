package com.qianjiassistant.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.qianjiassistant.app.core.AboutLegalContent
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.parseLegalBlocks
import com.qianjiassistant.app.core.update.ReleaseNotesParser
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.UpdateDownloadStatus
import com.qianjiassistant.app.data.UpdateController
import com.qianjiassistant.app.service.OcrCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun appVersionName(context: android.content.Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
} catch (_: Exception) { "1.0.0" }

@Composable
private fun AboutGlassScaffold(
    title: String,
    onBack: () -> Unit,
    expandable: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val surfaceColor = MiuixTheme.colorScheme.surface

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = title,
                onBack = onBack,
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = pageBackdrop,
                expandable = expandable,
            )
        },
    ) { paddingValues ->
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = paddingValues.calculateTopPadding() + 4.dp,
                    bottom = navBottom + 16.dp,
                ),
                content = content,
            )
        }
    }
}

@Composable
fun AboutPage(
    store: LocalStore,
    settings: AppSettings,
    updateController: UpdateController,
    onOpenSection: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val versionName = remember(context) { appVersionName(context) }
    val uiState by updateController.uiState.collectAsState()
    val logoBitmap = remember(context) {
        try {
            context.packageManager.getApplicationIcon(context.packageName).toBitmap(192, 192).asImageBitmap()
        } catch (_: Exception) { null }
    }
    val isDebug = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    AboutGlassScaffold(title = "关于", onBack = onBack, expandable = true) {
        item(key = "brand") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (logoBitmap != null) {
                    Image(
                        bitmap = logoBitmap,
                        contentDescription = "应用图标",
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)),
                    )
                }
                Text(
                    text = androidx.compose.ui.res.stringResource(com.qianjiassistant.app.R.string.app_name),
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = "v$versionName",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        item(key = "ver_title") { SmallTitle(text = "版本与更新") }
        item(key = "ver_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                ArrowPreference(
                    title = if (uiState.checking) {
                        "正在检查更新"
                    } else if (uiState.download?.status == UpdateDownloadStatus.DOWNLOADING) {
                        "正在下载新版本（点击查看）"
                    } else {
                        "检查更新"
                    },
                    summary = null,
                    enabled = !uiState.checking,
                    onClick = {
                        if (uiState.download?.status == UpdateDownloadStatus.DOWNLOADING) {
                            updateController.showDialog()
                        } else {
                            updateController.checkForUpdate(currentVersion = versionName, automatic = false)
                        }
                    },
                )
                ArrowPreference(
                    title = "当前版本日志",
                    summary = null,
                    endActions = {
                        Text("v$versionName", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    },
                    onClick = { onOpenSection(AppRoute.CurrentVersionLog) },
                )
                SwitchPreference(
                    title = "自动检查更新",
                    summary = null,
                    checked = settings.autoCheckUpdate,
                    onCheckedChange = { checked -> store.updateSettings { it.copy(autoCheckUpdate = checked) } },
                )
            }
        }
        if (uiState.download != null) {
            item(key = "update_download_card") {
                UpdateDownloadStatusCard(uiState = uiState, controller = updateController)
            }
        }
        item(key = "ver_note") {
            Text(
                text = "安装包下载自 Gitee 发布仓库；匿名检测与下载，不读取账号 Cookie，下载后校验 SHA-256。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
            )
        }

        item(key = "info_title") { SmallTitle(text = "信息") }
        item(key = "info_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                ArrowPreference(
                    title = "识别与接口说明",
                    summary = "本地识别、钱迹公开接口与图标来源",
                    onClick = { onOpenSection(AppRoute.AboutDoc(AboutDocKind.RECOGNITION_INFO)) },
                )
                ArrowPreference(
                    title = "开放源代码许可",
                    summary = "Miuix、Compose、ONNX Runtime、OCR 模型",
                    onClick = { onOpenSection(AppRoute.AboutDoc(AboutDocKind.LICENSES)) },
                )
            }
        }

        item(key = "legal_title") { SmallTitle(text = "法律与隐私") }
        item(key = "legal_card") {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                ArrowPreference(
                    title = "用户协议",
                    summary = "使用条款与第三方权利说明",
                    onClick = { onOpenSection(AppRoute.AboutDoc(AboutDocKind.USER_AGREEMENT)) },
                )
                ArrowPreference(
                    title = "免责声明",
                    summary = "识别误差、接口限制与数据边界",
                    onClick = { onOpenSection(AppRoute.AboutDoc(AboutDocKind.DISCLAIMER)) },
                )
                ArrowPreference(
                    title = "隐私政策",
                    summary = "本地存储、无障碍与截屏、网络权限说明",
                    onClick = { onOpenSection(AppRoute.AboutDoc(AboutDocKind.PRIVACY)) },
                )
            }
        }

        if (isDebug) {
            item(key = "diag_title") { SmallTitle(text = "本地诊断") }
            item(key = "diag_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    SwitchPreference(
                        title = "调试保存 OCR 样本（仅脱敏测试）",
                        summary = "仅 Debug 包可见，默认关闭；仅用于脱敏测试样本排查",
                        checked = settings.debugSaveOcrSamples,
                        onCheckedChange = { store.updateSettings { s -> s.copy(debugSaveOcrSamples = it) } },
                    )
                    ArrowPreference(
                        title = "清除已保存的 OCR 调试样本",
                        summary = "仅删除本机调试样本目录中的文件，不影响识别与账单",
                        titleColor = top.yukonga.miuix.kmp.basic.BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                        onClick = {
                            OcrCoordinator.clearSavedDebugSamples(context)
                            store.emitMessage("已清除本地 OCR 调试样本目录中的文件")
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun CurrentVersionLogPage(versionName: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val rawNotes by produceState<String?>(initialValue = null, key1 = "release_notes/current.md") {
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open("release_notes/current.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: Exception) { "" }
        }
    }
    val notes = rawNotes.orEmpty()
    val date = remember(notes) { ReleaseNotesParser.extractDate(notes) }
    val sections = remember(notes) { ReleaseNotesParser.parse(notes) }

    AboutGlassScaffold(title = "当前版本日志", onBack = onBack, expandable = true) {
        item(key = "version_label") {
            SmallTitle(text = "v$versionName" + (date?.let { " · $it" } ?: ""))
        }
        when {
            rawNotes == null -> {
                item(key = "notes_loading") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text("正在加载版本日志…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    }
                }
            }
            sections.isEmpty() -> {
                item(key = "notes_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text("暂未找到当前版本日志内容", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
                    }
                }
            }
            else -> {
                item(key = "notes_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        sections.forEachIndexed { index, section ->
                            if (index > 0) Spacer(Modifier.height(14.dp))
                            Text(
                                text = section.title ?: "说明",
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                            section.items.forEach { itemText ->
                                Text(
                                    text = "· $itemText",
                                    style = MiuixTheme.textStyles.body2,
                                    lineHeight = 21.sp,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class LicenseItemSpec(
    val key: String,
    val title: String,
    val summary: String,
    val assetPath: String,
)

private val LICENSE_ITEMS = listOf(
    LicenseItemSpec("miuix", "Miuix 0.9.5-rc08", "Apache License 2.0", "licenses/Apache-2.0.txt"),
    LicenseItemSpec("compose", "Jetpack Compose / AndroidX", "Apache License 2.0", "licenses/Apache-2.0.txt"),
    LicenseItemSpec("onnx", "ONNX Runtime 1.22.0", "MIT License", "ocr/licenses/ONNXRuntime-LICENSE-MIT.txt"),
    LicenseItemSpec("paddleocr", "PaddleOCR PP-OCRv4 模型", "Apache License 2.0", "ocr/licenses/PaddleOCR-LICENSE-Apache-2.0.txt"),
    LicenseItemSpec("rapidocr", "RapidOCR", "Apache License 2.0", "ocr/licenses/RapidOCR-LICENSE-Apache-2.0.txt"),
)

@Composable
fun AboutDocPage(
    kind: AboutDocKind,
    onBack: () -> Unit,
    onOpenSection: (AppRoute) -> Unit = {},
) {
    val title = when (kind) {
        AboutDocKind.RECOGNITION_INFO -> AboutLegalContent.recognitionInfoTitle
        AboutDocKind.LICENSES -> AboutLegalContent.licensesTitle
        AboutDocKind.USER_AGREEMENT -> AboutLegalContent.userAgreementTitle
        AboutDocKind.DISCLAIMER -> AboutLegalContent.disclaimerTitle
        AboutDocKind.PRIVACY -> AboutLegalContent.privacyPolicyTitle
    }

    when (kind) {
        AboutDocKind.RECOGNITION_INFO -> {
            AboutGlassScaffold(title = title, onBack = onBack, expandable = true) {
                AboutLegalContent.recognitionInfo.forEachIndexed { index, pair ->
                    item(key = "ri_title_$index") { SmallTitle(text = pair.first) }
                    item(key = "ri_card_$index") {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                            insideMargin = PaddingValues(16.dp),
                        ) {
                            Text(
                                text = pair.second,
                                style = MiuixTheme.textStyles.body2,
                                lineHeight = 21.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
        AboutDocKind.LICENSES -> {
            AboutGlassScaffold(title = title, onBack = onBack, expandable = true) {
                item(key = "lic_list_title") { SmallTitle(text = "第三方组件（点击查看许可证原文）") }
                item(key = "lic_list_card") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        LICENSE_ITEMS.forEach { itemSpec ->
                            ArrowPreference(
                                title = itemSpec.title,
                                summary = itemSpec.summary,
                                onClick = { onOpenSection(AppRoute.LicenseDetail(itemSpec.key)) },
                            )
                        }
                    }
                }
                item(key = "lic_footer") {
                    Text(
                        text = "以上为第三方组件的开源许可证，与本软件自身许可条款不同。钱迹、微信、支付宝及相关银行标识的商标权归原权利人。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
                    )
                }
            }
        }
        AboutDocKind.USER_AGREEMENT -> LegalDocPageContent(title, AboutLegalContent.userAgreement, onBack)
        AboutDocKind.DISCLAIMER -> LegalDocPageContent(title, AboutLegalContent.disclaimer, onBack)
        AboutDocKind.PRIVACY -> LegalDocPageContent(title, AboutLegalContent.privacyPolicy, onBack)
    }
}

@Composable
private fun LegalDocPageContent(title: String, rawText: String, onBack: () -> Unit) {
    val blocks = remember(rawText) { parseLegalBlocks(rawText) }
    AboutGlassScaffold(title = title, onBack = onBack, expandable = true) {
        blocks.forEachIndexed { index, pair ->
            item(key = "legal_h_$index") { SmallTitle(text = pair.first) }
            item(key = "legal_c_$index") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = pair.second,
                            style = MiuixTheme.textStyles.body2,
                            lineHeight = 21.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LicenseDetailPage(licenseKey: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val itemSpec = LICENSE_ITEMS.firstOrNull { it.key == licenseKey }

    if (itemSpec == null) {
        AboutGlassScaffold(title = "许可证原文", onBack = onBack, expandable = true) {
            item(key = "missing_license") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Text("未找到对应许可证", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
                    Button(
                        onClick = onBack,
                        minHeight = 50.dp,
                        cornerRadius = 16.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    ) { Text("返回", style = MiuixTheme.textStyles.button) }
                }
            }
        }
        return
    }

    val text by produceState<Result<String>?>(initialValue = null, itemSpec.assetPath) {
        value = withContext(Dispatchers.IO) {
            try {
                Result.success(context.assets.open(itemSpec.assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() })
            } catch (_: Exception) {
                Result.failure(IllegalStateException("missing"))
            }
        }
    }

    AboutGlassScaffold(title = "许可证原文", onBack = onBack, expandable = true) {
        item(key = "lic_detail_title") {
            SmallTitle(text = "${itemSpec.title} · ${itemSpec.summary}")
        }
        item(key = "lic_detail_card") {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = when (val state = text) {
                            null -> "正在读取许可证原文…"
                            else -> state.getOrNull() ?: "未找到内置许可证文件"
                        },
                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        item(key = "lic_detail_footer") {
            Text(
                text = "以上为第三方组件的开源许可证，与本软件自身许可条款不同。钱迹、微信、支付宝及相关银行标识的商标权归原权利人。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
            )
        }
    }
}
