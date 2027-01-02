package com.qianjiassistant.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.AutoSyncController
import com.qianjiassistant.app.service.AutoSyncUiState
import com.qianjiassistant.app.service.QianjiAccessibilityService
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SyncWizardContent(
    store: LocalStore,
    settings: AppSettings,
    state: AutoSyncUiState,
    permissionRefreshTick: Int,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val serviceRunning by QianjiAccessibilityService.runningState.collectAsState()
    val service = if (serviceRunning) QianjiAccessibilityService.instance else null
    val accessibilityReady = service != null && QianjiAccessibilityService.isEnabledInSettings(context) && permissionRefreshTick >= 0
    var showReplacePreviewDialog by remember { mutableStateOf(false) }

    fun startNow() {
        val svc = service
        if (svc == null) {
            store.emitMessage("无障碍服务未运行，请先在首页开启无障碍权限后再试")
        } else if (!AutoSyncController.start(svc, store)) {
            store.emitMessage("同步已在进行中")
        } else {
            store.emitMessage("自动同步已启动，脚本将自动遍历钱迹分类与账户")
            onClose()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (state.active) {
            GlassCard(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("正在自动遍历（暂存区，尚未修改本地数据）", style = MiuixTheme.textStyles.title4)
                    Text(
                        "当前阶段：${state.stateLabel}" + if (state.billTypeLabel.isNotBlank()) "（${state.billTypeLabel}）" else "",
                        style = MiuixTheme.textStyles.main,
                    )
                    Text(
                        buildString {
                            append("已暂存：分类 ${state.categoryCount} 项 · 账户 ${state.accountCount} 项")
                            state.currentParent?.let { append("\n当前一级分类：$it") }
                            append("\n总步骤数：${state.totalSteps} · 图标采集：" + if (state.iconCaptured) "已采到图标" else "尚未采到/回退本地图标")
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        text = state.statusMessage,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                    Text(
                        text = "期间请不要手动切换其他页面。底部只保留一个紧凑 Glass 悬浮栏（同步期间不弹 Toast 与通知横幅；点击左侧信息区收起/展开，支持上下左右拖动）。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = { AutoSyncController.requestStop(service) },
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 50.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("停止同步（部分结果默认不应用）") }
                    Button(
                        onClick = {
                            AutoSyncController.requestCancel()
                            store.emitMessage("已取消同步，原有分类和账户未修改")
                            onClose()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 50.dp,
                    ) { Text("取消同步（不修改数据）") }
                }
            }
        } else {
            GlassCard(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), insideMargin = PaddingValues(0.dp)) {
                SwitchPreference(
                    title = "同步时采集图标",
                    summary = "仅裁剪小图标，失败回退本地图标；截图批次期间悬浮条短暂隐藏",
                    checked = settings.collectIcons,
                    onCheckedChange = { checked -> store.updateSettings { s -> s.copy(collectIcons = checked) } },
                    insideMargin = CompactRowMargin,
                )
                HorizontalDivider(thickness = 0.5.dp, color = MiuixTheme.colorScheme.dividerLine)
                BasicComponent(
                    title = "无障碍与截屏能力",
                    summary = when {
                        !accessibilityReady -> "无障碍未连接，无法开始自动同步。请先在首页开启无障碍服务。"
                        settings.collectIcons -> "无障碍已运行；图标采集已开启（失败回退本地图标）"
                        else -> "无障碍已运行；图标采集未开启，将只同步名称与层级并使用本地图标"
                    },
                    insideMargin = CompactRowMargin,
                )
            }
            GlassCard(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.isPreview) {
                        Text(
                            text = "已有一份待核对的同步结果保留在暂存区。直接关闭本向导不会丢失它；只有开始新的同步并确认后才会替换。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    if (state.statusMessage.isNotBlank()) {
                        Text(state.statusMessage, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                    }
                    Text(
                        text = "流程说明：\n" +
                            "1. 点击下方按钮后，脚本自动拉起钱迹并遍历：支出一级/二级分类 → 切换收入一级/二级分类 → 资产账户与图标。\n" +
                            "2. 全程自动点击、展开（已展开不会重复折叠）和滚动（连续无变化自动停止），不点击新增/编辑/删除/保存。\n" +
                            "3. 底部保留紧凑 Glass 悬浮栏（不弹 Toast 打扰，支持拖动位置，点击信息区可收起或展开；仅图标采集批次临时隐藏），可随时点击「停止」按钮停止同步。\n" +
                            "4. 完成后自动打开「同步结果核对」全屏页展示完整结构与新增、更新和未返回保留项。只有点击「应用同步」才会更新本地；放弃、取消或异常都不会改动原有数据。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = {
                            if (state.isPreview) showReplacePreviewDialog = true else startNow()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 50.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("开始自动同步（一键完成）", style = MiuixTheme.textStyles.button) }
                }
            }
        }
    }

    GlassDialog(
        show = showReplacePreviewDialog,
        onDismissRequest = { showReplacePreviewDialog = false },
        backdrop = null,
        title = "替换当前未应用预览？",
        summary = "开始新的同步会替换当前未应用预览",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "旧的暂存结果尚未写入本地。确认后将丢弃这份旧预览并开始新的遍历；本地现有分类和账户在应用前不会改变。",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton(
                    onClick = { showReplacePreviewDialog = false },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Normal,
                ) { Text("取消", style = MiuixTheme.textStyles.button) }
                GlassDialogButton(
                    onClick = {
                        showReplacePreviewDialog = false
                        startNow()
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("开始新同步", style = MiuixTheme.textStyles.button) }
            }
        }
    }
}
