package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.SyncReviewLogic
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.MagicWand
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class CategoryActionMode { PREVIEW_DRAFT, LOCAL_IMMEDIATE }

@androidx.compose.runtime.Stable
class CategoryActionHostState {
    var targetKey by androidx.compose.runtime.mutableStateOf<String?>(null)
    var isCategory by androidx.compose.runtime.mutableStateOf(true)
    var sheetVisible by androidx.compose.runtime.mutableStateOf(false)
    var busy by androidx.compose.runtime.mutableStateOf(false)
}

data class ActionSheetCategoryInfo(
    val item: CategoryItem,
    val iconSourceLabel: String,
)

data class ActionSheetAccountInfo(
    val item: AccountItem,
    val iconSourceLabel: String,
)

@Composable
fun CategoryItemActionSheet(
    show: Boolean,
    mode: CategoryActionMode,
    categoryInfo: ActionSheetCategoryInfo? = null,
    accountInfo: ActionSheetAccountInfo? = null,
    busy: Boolean = false,
    backdrop: Backdrop? = null,
    onAutoMatch: () -> Unit,
    onOpenIconLibrary: () -> Unit,
    onPickAlbum: () -> Unit,
    onDelete: () -> Unit,
    onResetOverride: () -> Unit,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit = {},
) {
    val isCategory = categoryInfo != null
    val override = categoryInfo?.item?.iconOverride ?: accountInfo?.item?.iconOverride
    val isLocked = !override.isNullOrBlank()

    GlassBottomSheet(
        show = show,
        onDismissRequest = { if (!busy) onDismiss() },
        onDismissFinished = onDismissFinished,
        backdrop = backdrop,
        title = if (isCategory) "管理分类" else "管理账户",
        headerBottomContent = {
            Text(
                text = if (mode == CategoryActionMode.PREVIEW_DRAFT) {
                    "本次调整先保存在核对草稿，点「应用同步」后生效"
                } else {
                    "修改立即保存在本机，不会修改钱迹 App 内数据"
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                insideMargin = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MiuixTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (categoryInfo != null) {
                            val c = categoryInfo.item
                            ItemIcon(
                                iconKey = c.iconKey,
                                iconFileName = c.iconFileName,
                                iconOverride = override,
                                size = 36.dp,
                                tint = MiuixTheme.colorScheme.primary,
                                applyTintToBitmap = true,
                                categoryItem = c,
                            )
                        } else if (accountInfo != null) {
                            val a = accountInfo.item
                            ItemIcon(
                                iconKey = a.iconKey,
                                iconFileName = a.iconFileName,
                                iconOverride = override,
                                brandHint = a.name,
                                size = 36.dp,
                                applyTintToBitmap = false,
                                accountItem = a,
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = categoryInfo?.item?.name ?: accountInfo?.item?.name.orEmpty(),
                            style = MiuixTheme.textStyles.title4,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (categoryInfo != null) {
                                val c = categoryInfo.item
                                val p = c.parentName
                                val parentText = if (p.isNullOrBlank()) "一级分类" else "父级：$p"
                                "$parentText · ${c.type.label}分类"
                            } else {
                                "${accountInfo?.item?.typeLabel.orEmpty().ifBlank { "账户" }} · 账户"
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = categoryInfo?.iconSourceLabel ?: accountInfo?.iconSourceLabel.orEmpty(),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isLocked) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MiuixTheme.colorScheme.tertiaryContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "已锁定",
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionGridButton(
                        label = "自动匹配",
                        icon = { tint -> Icon(MiuixIcons.Symbol.MagicWand.toImageVector(), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) },
                        onClick = onAutoMatch,
                        enabled = !busy,
                        color = MiuixTheme.colorScheme.tertiaryContainer,
                        contentColor = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    ActionGridButton(
                        label = "图标库选择",
                        icon = { tint -> Icon(MiuixIcons.Symbol.Photos.toImageVector(), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) },
                        onClick = onOpenIconLibrary,
                        enabled = !busy,
                        color = MiuixTheme.colorScheme.secondaryVariant,
                        contentColor = MiuixTheme.colorScheme.onSecondaryVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionGridButton(
                        label = "相册修改图片",
                        icon = { tint -> Icon(MiuixIcons.Symbol.Image.toImageVector(), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) },
                        onClick = onPickAlbum,
                        enabled = !busy,
                        color = MiuixTheme.colorScheme.secondaryVariant,
                        contentColor = MiuixTheme.colorScheme.onSecondaryVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ActionGridButton(
                        label = "删除",
                        icon = { tint -> Icon(MiuixIcons.Symbol.Delete.toImageVector(), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) },
                        onClick = onDelete,
                        enabled = !busy,
                        color = MiuixTheme.colorScheme.errorContainer,
                        contentColor = MiuixTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isLocked) "自定义图标已锁定，后续同步不会被覆盖" else "当前未锁定图标，后续同步可自动匹配更新",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
                if (isLocked) {
                    TextButton(
                        text = "恢复自动",
                        onClick = onResetOverride,
                        enabled = !busy,
                        minWidth = 0.dp,
                        minHeight = 44.dp,
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    )
                }
            }

            Button(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                minHeight = 50.dp,
                cornerRadius = 16.dp,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("完成", style = MiuixTheme.textStyles.button) }
        }
    }
}

@Composable
private fun ActionGridButton(
    label: String,
    icon: @Composable (tint: Color) -> Unit,
    onClick: () -> Unit,
    enabled: Boolean,
    color: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 50.dp,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(color = color, contentColor = contentColor),
    ) {
        icon(contentColor)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MiuixTheme.textStyles.button, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

fun defaultIconSourceLabel(iconFileName: String?, iconOverride: String?): String =
    SyncReviewLogic.iconSourceLabel(iconFileName, iconOverride)
