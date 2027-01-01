package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.SyncReviewStatus
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.VerticalScrollBar
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.theme.MiuixTheme

data class GridCategoryCell(
    val item: CategoryItem,
    val status: SyncReviewStatus? = null,
)

data class GridCategoryGroup(
    val root: GridCategoryCell,
    val children: List<GridCategoryCell>,
)

private sealed interface HierarchyGridEntry {
    val key: String
    val fullSpan: Boolean

    data class Root(val group: GridCategoryGroup) : HierarchyGridEntry {
        override val key get() = group.root.item.key
        override val fullSpan = false
    }

    data class Panel(val group: GridCategoryGroup) : HierarchyGridEntry {
        override val key get() = "sub_${group.root.item.key}"
        override val fullSpan = true
    }

    data object OrphanHeader : HierarchyGridEntry {
        override val key = "orphan_header"
        override val fullSpan = true
    }

    data class OrphanRow(val item: CategoryItem) : HierarchyGridEntry {
        override val key get() = "orphan_${item.key}"
        override val fullSpan = true
    }

    data class FailureBlock(val details: List<String>) : HierarchyGridEntry {
        override val key get() = "failures_${details.size}"
        override val fullSpan = true
    }

    data object EmptyHint : HierarchyGridEntry {
        override val key = "grid_empty_hint"
        override val fullSpan = true
    }
}

@Composable
private fun GridBadge(text: String?) {
    if (text.isNullOrBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(text = text, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.primary, maxLines = 1)
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun CategoryHierarchyGrid(
    title: String,
    groups: List<GridCategoryGroup>,
    expandedKey: String?,
    onExpandedChange: (String) -> Unit,
    onOpenCategory: (CategoryItem) -> Unit,
    modifier: Modifier = Modifier,
    onManageRoot: (() -> Unit)? = null,
    onAutoMatch: (() -> Unit)? = null,
    badgeText: ((CategoryItem) -> String?)? = null,
    showChildDot: Boolean = false,
    orphans: List<CategoryItem> = emptyList(),
    orphanSummary: (CategoryItem) -> String = { "原父级：${it.parentName.orEmpty()}" },
    failureDetails: List<String> = emptyList(),
    emptyHint: String = "当前分段没有分类",
    initialExpandedKey: String? = null,
    scrollBehavior: ScrollBehavior? = null,
) {
    val gridState = rememberLazyGridState()
    var localExpanded by rememberSaveable { mutableStateOf<String?>(initialExpandedKey) }
    val requestedKey = expandedKey ?: localExpanded
    val effectiveExpanded = groups.firstOrNull { it.root.item.key == requestedKey }?.root?.item?.key
        ?: groups.firstOrNull()?.root?.item?.key

    val entries = remember(groups, effectiveExpanded, orphans, failureDetails) {
        buildList {
            for (row in groups.chunked(5)) {
                for (g in row) add(HierarchyGridEntry.Root(g))
                val expandedRow = row.firstOrNull { it.root.item.key == effectiveExpanded }
                if (expandedRow != null) add(HierarchyGridEntry.Panel(expandedRow))
            }
            if (groups.isEmpty() && orphans.isEmpty()) add(HierarchyGridEntry.EmptyHint)
            if (orphans.isNotEmpty()) {
                add(HierarchyGridEntry.OrphanHeader)
                orphans.forEach { add(HierarchyGridEntry.OrphanRow(it)) }
            }
            if (failureDetails.isNotEmpty()) add(HierarchyGridEntry.FailureBlock(failureDetails))
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onManageRoot != null) {
                TextButton(
                    text = "管理一级",
                    onClick = onManageRoot,
                    enabled = groups.isNotEmpty(),
                    minWidth = 0.dp,
                    minHeight = 44.dp,
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                )
            }
            if (onAutoMatch != null) {
                TextButton(
                    text = "自动配图",
                    onClick = onAutoMatch,
                    minWidth = 0.dp,
                    minHeight = 44.dp,
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(8.dp),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (scrollBehavior != null) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(
                        items = entries,
                        key = { it.key },
                        span = { item -> GridItemSpan(if (item.fullSpan) maxLineSpan else 1) },
                    ) { entry ->
                        when (entry) {
                            is HierarchyGridEntry.Root -> {
                                val g = entry.group
                                val expanded = g.root.item.key == effectiveExpanded
                                GridRootCell(
                                    group = g,
                                    expanded = expanded,
                                    badgeText = badgeText?.invoke(g.root.item),
                                    showChildDot = showChildDot && (badgeText != null || g.root.status != null) &&
                                        g.children.any { it.status == SyncReviewStatus.ADDED || it.status == SyncReviewStatus.CHANGED },
                                    onClick = {
                                        localExpanded = g.root.item.key
                                        onExpandedChange(g.root.item.key)
                                    },
                                )
                            }
                            is HierarchyGridEntry.Panel -> {
                                GridSubPanel(
                                    children = entry.group.children,
                                    badgeText = badgeText,
                                    onOpenCategory = onOpenCategory,
                                )
                            }
                            HierarchyGridEntry.OrphanHeader -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .background(MiuixTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = "未找到所属一级分类 · ${orphans.size}",
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.error,
                                    )
                                }
                            }
                            is HierarchyGridEntry.OrphanRow -> {
                                Card(
                                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                    cornerRadius = 10.dp,
                                    insideMargin = PaddingValues(0.dp),
                                ) {
                                    BasicComponent(
                                        title = entry.item.name,
                                        summary = orphanSummary(entry.item),
                                        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.onSurface),
                                        endActions = {
                                            if (badgeText != null) GridBadge(badgeText(entry.item))
                                        },
                                        onClick = { onOpenCategory(entry.item) },
                                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            is HierarchyGridEntry.FailureBlock -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .background(MiuixTheme.colorScheme.secondaryVariant, RoundedCornerShape(12.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "未完成的阶段 / 失败明细（${entry.details.size}）",
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = entry.details.joinToString("\n") { "· $it" },
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            HierarchyGridEntry.EmptyHint -> {
                                Text(
                                    text = emptyHint,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(gridState),
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

@Composable
private fun GridRootCell(
    group: GridCategoryGroup,
    expanded: Boolean,
    badgeText: String?,
    showChildDot: Boolean,
    onClick: () -> Unit,
) {
    val item = group.root.item
    val contentAlpha = if (group.root.status == SyncReviewStatus.MISSING_KEPT) 0.55f else 1f
    val fg = if (expanded) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
    Box(modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "展开分类 ${item.name}" },
            minWidth = 0.dp,
            minHeight = 56.dp,
            cornerRadius = 14.dp,
            insideMargin = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg),
        ) {
            Column(
                modifier = Modifier.graphicsLayer { alpha = contentAlpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    if (expanded) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.tertiaryContainer),
                        )
                    }
                    ItemIcon(
                        iconKey = item.iconKey,
                        iconFileName = item.iconFileName,
                        size = 20.dp,
                        tint = fg,
                        applyTintToBitmap = true,
                        categoryItem = item,
                    )
                    if (showChildDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary),
                        )
                    }
                }
                Text(
                    text = item.name,
                    style = MiuixTheme.textStyles.footnote1,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badgeText != null) {
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp)) {
                GridBadge(badgeText)
            }
        }
    }
}

@Composable
private fun GridSubPanel(
    children: List<GridCategoryCell>,
    badgeText: ((CategoryItem) -> String?)?,
    onOpenCategory: (CategoryItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.secondaryVariant)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (children.isEmpty()) {
            Text(
                text = "当前没有符合筛选的子分类",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        for (row in children.chunked(5)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                for (child in row) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        val c = child.item
                        val fg = MiuixTheme.colorScheme.onSurface
                        Button(
                            onClick = { onOpenCategory(c) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "管理子分类 ${c.name}" },
                            minWidth = 0.dp,
                            minHeight = 52.dp,
                            cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 1.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg),
                        ) {
                            Column(
                                modifier = Modifier.graphicsLayer { alpha = if (child.status == SyncReviewStatus.MISSING_KEPT) 0.55f else 1f },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                ItemIcon(
                                    iconKey = c.iconKey,
                                    iconFileName = c.iconFileName,
                                    size = 20.dp,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    applyTintToBitmap = true,
                                    categoryItem = c,
                                )
                                Text(
                                    text = c.name,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (badgeText != null) {
                            Box(modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp)) {
                                GridBadge(badgeText(c))
                            }
                        }
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
