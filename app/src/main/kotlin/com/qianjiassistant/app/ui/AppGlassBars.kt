package com.qianjiassistant.app.ui

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalMainTabActionSurfaceAlpha = compositionLocalOf { 0f }

@Composable
private fun CollapsingActionsRow(
    scrollBehavior: ScrollBehavior,
    actions: @Composable () -> Unit,
) {
    val actionsHeight = remember { mutableIntStateOf(0) }
    val actionsVisible by remember(scrollBehavior) {
        derivedStateOf {
            val raw = scrollBehavior.state.collapsedFraction
            (raw.isNaN() || raw < 0.99f)
        }
    }
    if (!actionsVisible) return

    Row(
        modifier = Modifier
            .statusBarsPadding()
            .padding(end = 12.dp)
            .height(TopAppBarDefaults.CollapsedHeight)
            .onSizeChanged { actionsHeight.intValue = it.height }
            .graphicsLayer {
                val raw = scrollBehavior.state.collapsedFraction
                val c = if (raw.isNaN()) 0f else raw.coerceIn(0f, 1f)
                translationY = -(TopAppBarDefaults.CollapsedHeight.toPx() + actionsHeight.intValue) / 2f * c
                alpha = 1f - c
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = { actions() },
    )
}

@SuppressLint("ModifierParameter")
@Composable
fun MainTabGlassBar(
    title: String,
    subtitle: String = "",
    isContentScrolled: Boolean,
    scrollBehavior: ScrollBehavior,
    backdrop: Backdrop?,
    barModifier: Modifier = Modifier,
    expandedActions: @Composable () -> Unit = {},
    leadingSlot: (@Composable () -> Unit)? = null,
    centerTitleOverride: String? = null,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        GlassTopAppBar(
            title = centerTitleOverride ?: title,
            isContentScrolled = isContentScrolled,
            largeTitle = title,
            expandable = centerTitleOverride == null,
            defaultWindowInsetsPadding = false,
            backdrop = backdrop,
            scrollBehavior = scrollBehavior,
            progressiveBlur = true,
            contentModifier = barModifier,
            navigationIcon = { leadingSlot?.invoke() },
            bottomContent = {
                if (subtitle.isNotEmpty() && centerTitleOverride == null) {
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 26.dp, end = 16.dp, bottom = 8.dp)
                            .graphicsLayer {
                                val raw = scrollBehavior.state.collapsedFraction
                                val c = if (raw.isNaN()) 0f else raw.coerceIn(0f, 1f)
                                alpha = 1f - c
                            },
                    )
                }
            },
        )
        if (centerTitleOverride == null) {
            val blurActive by remember(isContentScrolled, scrollBehavior) {
                derivedStateOf {
                    val raw = scrollBehavior.state.collapsedFraction
                    isContentScrolled || (!raw.isNaN() && raw > 0.01f) || scrollBehavior.state.overscrollOffset < -1f
                }
            }
            val surfaceAlpha by animateFloatAsState(targetValue = if (blurActive) 1f else 0f, label = "mainTabActionSurface")
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                CollapsingActionsRow(
                    scrollBehavior = scrollBehavior,
                    actions = {
                        CompositionLocalProvider(LocalMainTabActionSurfaceAlpha provides surfaceAlpha) {
                            expandedActions()
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun SecondaryGlassTopBar(
    title: String,
    onBack: () -> Unit,
    isContentScrolled: Boolean,
    scrollBehavior: ScrollBehavior,
    backdrop: Backdrop?,
    largeTitle: String = title,
    expandable: Boolean = true,
    actions: (@Composable () -> Unit)? = null,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        GlassTopAppBar(
            title = title,
            isContentScrolled = isContentScrolled,
            largeTitle = largeTitle,
            expandable = expandable,
            defaultWindowInsetsPadding = false,
            backdrop = backdrop,
            scrollBehavior = scrollBehavior,
            progressiveBlur = true,
            navigationIcon = {
                GlassIconButton(onClick = onBack) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
                        contentDescription = "返回",
                        modifier = Modifier.size(28.dp),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                }
            },
        )
        if (actions != null) {
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                CollapsingActionsRow(scrollBehavior = scrollBehavior, actions = actions)
            }
        }
    }
}

@Composable
fun AppGlassSecondaryScaffold(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = surfaceColor)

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
                actions = actions,
            )
        },
    ) { paddingValues ->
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
                    .navigationBarsPadding()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(top = paddingValues.calculateTopPadding() + 4.dp, bottom = 24.dp),
                content = content,
            )
        }
    }
}
