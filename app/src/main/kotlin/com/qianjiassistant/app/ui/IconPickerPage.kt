package com.qianjiassistant.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.IconIndexEntry
import com.qianjiassistant.app.core.IconMapping
import com.qianjiassistant.app.core.categoryIconPickerGroups
import com.qianjiassistant.app.core.accountIconPickerGroups
import com.qianjiassistant.app.core.iconEntriesForSelection
import com.qianjiassistant.app.core.initialGroupIndexForEntry
import com.qianjiassistant.app.core.IconPickerGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.VerticalScrollBar
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

class IconPickerSession(
    val requestId: String,
    val isCategory: Boolean,
    val targetKey: String,
    val initialAssetFile: String?,
    val onSelected: (assetOverride: String) -> Unit,
)

@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun IconPickerPage(
    session: IconPickerSession?,
    onUseImageFile: (String) -> Unit,
    onCancel: () -> Unit,
    backdrop: Backdrop? = null,
) {
    val context = LocalContext.current
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)
    val pageScrollBehavior = MiuixScrollBehavior()

    Scaffold(
        containerColor = surfaceColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SecondaryGlassTopBar(
                title = "选择内置图标",
                onBack = onCancel,
                isContentScrolled = false,
                scrollBehavior = pageScrollBehavior,
                backdrop = pageBackdrop,
            )
        },
    ) { innerPadding ->
        if (session == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(pageBackdrop)
                    .background(surfaceColor)
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "图标选择会话已失效（可能因进程重建丢失），请返回后重新进入图标选择。",
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Button(
                    onClick = onCancel,
                    minHeight = 50.dp,
                    cornerRadius = 16.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("返回", style = MiuixTheme.textStyles.button) }
            }
            return@Scaffold
        }

        val loadedIndexes by produceState<IconPickerIndexData?>(initialValue = null, key1 = session.requestId, key2 = session.isCategory) {
            value = withContext(Dispatchers.IO) {
                IconPickerIndexData(
                    categories = AssetIconIndex.categories(context),
                    accounts = AssetIconIndex.accounts(context),
                    banks = AssetIconIndex.banks(context),
                )
            }
        }
        val data = loadedIndexes
        val groups = remember(data, session.isCategory) {
            if (data == null) emptyList()
            else if (session.isCategory) categoryIconPickerGroups(data.categories)
            else accountIconPickerGroups(data.accounts, data.banks)
        }

        var selectedImageFile by rememberSaveable(session.requestId) { mutableStateOf(session.initialAssetFile) }
        var groupIndex by rememberSaveable(session.requestId) { mutableIntStateOf(0) }
        var groupInitialized by rememberSaveable(session.requestId) { mutableStateOf(false) }
        var query by rememberSaveable(session.requestId) { mutableStateOf("") }
        val groupListState = rememberLazyListState()
        val gridState = rememberLazyGridState()
        val focusManager = LocalFocusManager.current

        LaunchedEffect(groups) {
            if (!groupInitialized && groups.isNotEmpty()) {
                groupIndex = initialGroupIndexForEntry(groups, selectedImageFile)
                groupInitialized = true
            }
        }
        LaunchedEffect(groupIndex, groups.size) {
            if (groupIndex !in groups.indices) groupIndex = 0
        }

        val currentGroup = groups.getOrNull(groupIndex)
        val entries = remember(groups, currentGroup, query) {
            if (currentGroup == null) emptyList()
            else iconEntriesForSelection(currentGroup, groups, query)
        }
        val selectedEntry = remember(groups, selectedImageFile) {
            if (selectedImageFile == null) null
            else groups.asSequence().flatMap { it.entries }.firstOrNull { it.imageFile == selectedImageFile }
        }
        val isSearching = query.trim().isNotEmpty()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .background(surfaceColor)
                .padding(top = innerPadding.calculateTopPadding())
                .padding(horizontal = 12.dp),
        ) {
            PreviewCard(selectedEntry = selectedEntry, isCategory = session.isCategory)

            SearchBar(
                inputField = {
                    InputField(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = { focusManager.clearFocus() },
                        expanded = false,
                        onExpandedChange = {},
                        label = "搜索内置图标名称",
                    )
                },
                expanded = false,
                onExpandedChange = {},
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {}

            Row(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Card(
                    modifier = Modifier.width(88.dp).fillMaxSize(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(4.dp),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = groupListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(groups, key = { _, g -> g.label }) { idx, g ->
                                val selected = !isSearching && idx == groupIndex
                                val fg = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                                Button(
                                    onClick = {
                                        groupIndex = idx
                                        query = ""
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    minWidth = 0.dp,
                                    minHeight = 50.dp,
                                    cornerRadius = 16.dp,
                                    insideMargin = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    colors = if (selected) {
                                        ButtonDefaults.buttonColors(
                                            color = MiuixTheme.colorScheme.tertiaryContainer,
                                            contentColor = fg,
                                        )
                                    } else {
                                        ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg)
                                    },
                                ) {
                                    Text(
                                        text = g.label,
                                        style = MiuixTheme.textStyles.body2,
                                        color = fg,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        VerticalScrollBar(
                            adapter = rememberScrollBarAdapter(groupListState),
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isSearching) "搜索结果" else currentGroup?.label.orEmpty(),
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${entries.size} 个图标",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            items(items = entries, key = { "${it.group}|${it.name}|${it.imageFile}" }) { entry ->
                                val isSel = entry.imageFile == selectedImageFile
                                val fg = if (isSel) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                                Button(
                                    onClick = { selectedImageFile = entry.imageFile },
                                    modifier = Modifier.fillMaxWidth(),
                                    minWidth = 0.dp,
                                    minHeight = 64.dp,
                                    cornerRadius = 12.dp,
                                    insideMargin = PaddingValues(horizontal = 1.dp, vertical = 3.dp),
                                    colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = fg),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(if (isSel) MiuixTheme.colorScheme.tertiaryContainer else Color.Transparent),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            ItemIcon(
                                                iconKey = IconMapping.forName(entry.name),
                                                size = 24.dp,
                                                tint = fg,
                                                applyTintToBitmap = session.isCategory,
                                                iconOverride = "asset:${entry.imageFile}",
                                            )
                                        }
                                        Text(
                                            text = entry.name,
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = fg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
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
                    if (entries.isEmpty() && data != null) {
                        Text(
                            text = "没有找到匹配的内置图标",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }

            Button(
                onClick = { selectedImageFile?.let(onUseImageFile) },
                enabled = selectedImageFile != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
                minHeight = 50.dp,
                cornerRadius = 16.dp,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("使用此图标", style = MiuixTheme.textStyles.button) }
        }
    }
}

private data class IconPickerIndexData(
    val categories: List<IconIndexEntry>,
    val accounts: List<IconIndexEntry>,
    val banks: List<IconIndexEntry>,
)

@Composable
private fun PreviewCard(selectedEntry: IconIndexEntry?, isCategory: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MiuixTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (selectedEntry != null) {
                    ItemIcon(
                        iconKey = IconMapping.forName(selectedEntry.name),
                        size = 34.dp,
                        tint = MiuixTheme.colorScheme.primary,
                        applyTintToBitmap = isCategory,
                        iconOverride = "asset:${selectedEntry.imageFile}",
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = selectedEntry?.name ?: "请选择一个内置图标",
                    style = MiuixTheme.textStyles.title4,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (selectedEntry != null) "${selectedEntry.group}分组 · 钱迹内置图标" else "在下方网格中挑选图标，或按名称搜索",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selectedEntry != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "已选择",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
