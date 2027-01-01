package com.qianjiassistant.app.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout

@Composable
fun GlassSelectorPopupHost(
    show: Boolean,
    onDismissRequest: () -> Unit,
    anchor: GlassPopupAnchor,
    anchorContent: @Composable () -> Unit,
    entry: DropdownEntry,
    backdrop: Backdrop?,
    maxHeight: Dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
) {
    val hostVisible = remember { mutableStateOf(true) }
    PopupLayout(
        visible = hostVisible,
        enterTransition = EnterTransition.None,
        exitTransition = ExitTransition.None,
        enableWindowDim = false,
        enableBackHandler = false,
        enableTouchBlocking = false,
        renderInRootScaffold = true,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            GlassIconDropdownMenu(
                show = show,
                onDismissRequest = onDismissRequest,
                anchor = anchor,
                anchorContent = anchorContent,
                entry = entry,
                backdrop = backdrop,
                sizing = GlassPopupSizing(maxHeight = maxHeight),
                horizontalAlignment = horizontalAlignment,
                collapseOnSelection = true,
            )
        }
    }
}
