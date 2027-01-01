package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.colorModeLabel
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SettingsPage(
    settings: AppSettings,
    categories: List<CategoryItem>,
    accounts: List<AccountItem>,
    permissionRefreshTick: Int,
    bottomContentPadding: Dp = 96.dp,
    onOpenSection: (AppRoute) -> Unit,
) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val tabBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val batteryIgnoring = remember(permissionRefreshTick) {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    fun onOff(value: Boolean) = if (value) "开" else "关"
    val versionName = remember(context) {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0" } catch (_: Exception) { "1.0.0" }
    }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MainTabGlassBar(
                title = "设置",
                subtitle = "偏好设置与本机数据 · 权限与监听开关在首页",
                isContentScrolled = listState.canScrollBackward,
                scrollBehavior = scrollBehavior,
                backdrop = tabBackdrop,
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
                top = paddingValues.calculateTopPadding() + 4.dp,
                bottom = bottomContentPadding + 12.dp,
            ),
        ) {
            item(key = "sec_qianji_title") { SmallTitle(text = "钱迹相关") }
            item(key = "sec_qianji_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "钱迹记账配置",
                        summary = if (settings.useLastAccountBook) {
                            "默认沿用上次账本与账户"
                        } else {
                            "账本 ${settings.defaultBook.ifBlank { "钱迹默认" }} · 账户 ${settings.defaultAccount.ifBlank { "未指定" }}"
                        },
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.QianjiConfig) },
                    )
                    ArrowPreference(
                        title = "同步钱迹数据",
                        summary = "本地分类 ${categories.size} 项 · 账户 ${accounts.size} 项 · 手动同步",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.QianjiData) },
                    )
                    ArrowPreference(
                        title = "本地分类与账户",
                        summary = "分类维护 · 账户查看与本地清理",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.LocalData) },
                    )
                }
            }

            item(key = "sec_run_title") { SmallTitle(text = "识别与运行") }
            item(key = "sec_run_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "识别与自动化",
                        summary = "自动识别${onOff(settings.autoRecognize)} · 直接提交${onOff(settings.directSubmit)} · OCR${onOff(settings.wechatOcrFallbackEnabled)}",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.Automation) },
                    )
                    ArrowPreference(
                        title = "后台运行",
                        summary = if (batteryIgnoring) "已加入电池优化白名单" else "未加入电池优化白名单",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.BackgroundRun) },
                    )
                }
            }

            item(key = "sec_common_title") { SmallTitle(text = "通用与数据") }
            item(key = "sec_common_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "外观",
                        summary = colorModeLabel(settings.colorMode),
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.Appearance) },
                    )
                    ArrowPreference(
                        title = "数据与清理",
                        summary = "历史保留${onOff(settings.keepHistory)} · 数据清理",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.DataPrivacy) },
                    )
                }
            }

            item(key = "sec_about_title") { SmallTitle(text = "关于") }
            item(key = "sec_about_card") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "关于本软件",
                        summary = "v$versionName",
                        insideMargin = CompactRowMargin,
                        onClick = { onOpenSection(AppRoute.About) },
                    )
                }
            }
        }
    }
}
