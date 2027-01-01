package com.qianjiassistant.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.ServiceRunState
import com.qianjiassistant.app.core.computeTodayOverview
import com.qianjiassistant.app.core.resolveServiceRunState
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.service.QianjiAccessibilityService
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun HomePage(
    store: LocalStore,
    settings: AppSettings,
    records: List<BillRecord>,
    permissionRefreshTick: Int,
    bottomContentPadding: Dp = 96.dp,
    onRequestNotificationPermission: () -> Unit,
    onManualAdd: () -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val tabBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    val serviceConnected by QianjiAccessibilityService.runningState.collectAsState()
    val accessibilityGranted = remember(permissionRefreshTick, serviceConnected) {
        QianjiAccessibilityService.isEnabledInSettings(context)
    }
    val overlayGranted = remember(permissionRefreshTick) { Settings.canDrawOverlays(context) }
    val notificationGranted = remember(permissionRefreshTick) {
        val runtimeOk = android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        runtimeOk && androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    val runState = resolveServiceRunState(settings.serviceEnabled, accessibilityGranted, serviceConnected)
    val runSummary = when (runState) {
        ServiceRunState.PAUSED -> "已暂停识别新的支付页面，监听应用设置保留"
        ServiceRunState.NEED_ACCESSIBILITY -> "缺少无障碍权限，无法读取支付页面"
        ServiceRunState.DISCONNECTED -> "无障碍已授权，但服务连接中断，自动识别暂不可用"
        ServiceRunState.RUNNING -> when {
            !overlayGranted && !notificationGranted -> "核心识别正常；悬浮窗与通知补充权限未全部开启"
            !overlayGranted -> "核心识别正常；悬浮窗补充权限未开启"
            !notificationGranted -> "核心识别正常；通知补充权限未开启"
            else -> "正在监听下方已启用的支付应用"
        }
    }
    val runStatusColor = when (runState) {
        ServiceRunState.RUNNING -> MiuixTheme.colorScheme.primary
        ServiceRunState.PAUSED -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        ServiceRunState.NEED_ACCESSIBILITY, ServiceRunState.DISCONNECTED -> MiuixTheme.colorScheme.error
    }

    val todayOverview = remember(records, settings.serviceEnabled) {
        computeTodayOverview(records)
    }

    val hasPermissionIssue = !accessibilityGranted || (accessibilityGranted && !serviceConnected) || !overlayGranted || !notificationGranted

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MainTabGlassBar(
                title = "首页",
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = tabBackdrop,
                expandedActions = {
                    GlassIconButton(onClick = onManualAdd, surfaceAlpha = LocalMainTabActionSurfaceAlpha.current) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                            contentDescription = "手动记账",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(tabBackdrop)
                .background(MiuixTheme.colorScheme.surface)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding(),
                bottom = bottomContentPadding + 12.dp,
            ),
        ) {
            item(key = "title_service") { SmallTitle(text = "自动识别服务") }
            item(key = "card_service") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    SwitchPreference(
                        insideMargin = CompactRowMargin,
                        title = "自动识别服务",
                        summary = if (settings.serviceEnabled) "开启后监听下方已启用的支付应用" else "已暂停识别新的支付页面（保留监听应用设置）",
                        checked = settings.serviceEnabled,
                        onCheckedChange = { store.updateSettings { s -> s.copy(serviceEnabled = it) } },
                    )
                    BasicComponent(
                        insideMargin = CompactRowMargin,
                        title = "运行状态",
                        summary = runSummary,
                        endActions = {
                            Text(
                                text = runState.label,
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                                color = runStatusColor,
                            )
                        },
                    )
                }
            }

            item(key = "title_overview") { SmallTitle(text = "今日概览") }
            item(key = "card_overview") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("今日识别", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("${todayOverview.todayCount} 笔", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("待确认", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("${todayOverview.pendingCount} 笔", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.primary)
                        }
                    }
                }
            }

            item(key = "title_listening") { SmallTitle(text = "正在监听") }
            item(key = "card_listening") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    SwitchPreference(
                        insideMargin = CompactRowMargin,
                        title = "微信支付",
                        summary = "识别微信支付成功页与已支持的交易详情支出",
                        checked = settings.enableWechat,
                        enabled = settings.serviceEnabled,
                        onCheckedChange = { store.updateSettings { s -> s.copy(enableWechat = it) } },
                    )
                    SwitchPreference(
                        insideMargin = CompactRowMargin,
                        title = "支付宝支付",
                        summary = "识别支付宝支付成功页与已完成账单详情支出",
                        checked = settings.enableAlipay,
                        enabled = settings.serviceEnabled,
                        onCheckedChange = { store.updateSettings { s -> s.copy(enableAlipay = it) } },
                    )
                    if (!settings.serviceEnabled) {
                        Text(
                            text = "总开关关闭期间暂停监听，重新开启后自动恢复原开关设置。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp),
                        )
                    }
                }
            }

            if (hasPermissionIssue) {
                item(key = "title_perm_fix") { SmallTitle(text = "权限异常与修复") }
                item(key = "card_perm_fix") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        if (!accessibilityGranted) {
                            BasicComponent(
                                insideMargin = CompactRowMargin,
                                title = "开启无障碍服务",
                                summary = "未授权无障碍将无法读取支付页与账单详情，自动识别无法运行。点击前往系统无障碍设置开启本助手。",
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    } catch (_: Exception) {
                                        store.emitMessage("无法打开系统无障碍设置")
                                    }
                                },
                                endActions = {
                                    Text("去开启", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.subtitle)
                                },
                            )
                        } else if (!serviceConnected) {
                            BasicComponent(
                                insideMargin = CompactRowMargin,
                                title = "重新连接无障碍服务",
                                summary = "无障碍已授权但服务未连接，自动识别可能暂停。点击前往系统无障碍设置，将本助手开关关闭后重新开启。",
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    } catch (_: Exception) {
                                        store.emitMessage("无法打开系统无障碍设置")
                                    }
                                },
                                endActions = {
                                    Text("去修复", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.subtitle)
                                },
                            )
                        }
                        if (!overlayGranted) {
                            BasicComponent(
                                insideMargin = CompactRowMargin,
                                title = "开启悬浮窗权限（补充能力）",
                                summary = "缺失不影响无障碍读取账单，但部分场景外部悬浮确认面板显示受限。点击前往悬浮窗权限设置开启。",
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()),
                                        )
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                                    }
                                },
                                endActions = {
                                    Text("去授权", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.subtitle)
                                },
                            )
                        }
                        if (!notificationGranted) {
                            BasicComponent(
                                insideMargin = CompactRowMargin,
                                title = "开启通知权限（补充能力）",
                                summary = "缺失不影响支付页识别，但确认面板未悬浮时缺少兜底提醒。点击申请通知权限或前往系统通知设置。",
                                onClick = {
                                    if (android.os.Build.VERSION.SDK_INT >= 33 && !notificationGranted) {
                                        onRequestNotificationPermission()
                                    } else {
                                        try {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                            )
                                        } catch (_: Exception) {
                                            store.emitMessage("请前往系统应用通知设置开启通知权限")
                                        }
                                    }
                                },
                                endActions = {
                                    Text("去开启", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.subtitle)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
