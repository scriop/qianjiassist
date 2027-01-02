package com.qianjiassistant.app.service

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.Money
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.ui.QianjiTheme
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

@SuppressLint("StaticFieldLeak")
object ShoppingNotePrompt {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDialog: ComponentDialog? = null
    private var activeOwner: OverlayLifecycleOwner? = null
    private var showState: androidx.compose.runtime.MutableState<Boolean>? = null
    @Volatile private var cleanedUp = true
    private var openSeq = 0L

    private val autoDismissRunnable = Runnable { dismissWithAnimation() }

    fun isShowing(): Boolean = activeDialog != null

    private fun teardownNow() {
        if (cleanedUp && activeDialog == null) return
        cleanedUp = true
        mainHandler.removeCallbacks(autoDismissRunnable)
        val d = activeDialog
        activeDialog = null
        showState = null
        try { d?.dismiss() } catch (_: Exception) {}
        try { activeOwner?.detach() } catch (_: Exception) {}
        activeOwner = null
    }

    fun show(
        service: QianjiAccessibilityService,
        productRemark: String,
        amountCents: Long,
        sourceLabel: String,
    ) {
        mainHandler.post {
            teardownNow()
            cleanedUp = false
            val seq = ++openSeq
            val store = LocalStore.get(service)
            val lifecycleOwner = OverlayLifecycleOwner()
            val winCtx = if (android.os.Build.VERSION.SDK_INT >= 31) {
                service.createWindowContext(
                    service.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    null,
                )
            } else {
                service
            }
            val dialog = ComponentDialog(winCtx, android.R.style.Theme_Translucent_NoTitleBar)
            dialog.setCancelable(true)
            dialog.window?.let { w ->
                w.attributes = w.attributes.apply {
                    type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    title = "ShoppingNoteDialog"
                }
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            }
            dialog.setOnDismissListener {
                if (!cleanedUp) teardownNow()
            }

            val summaryText = "「${productRemark}」（实付 ${Money.centsToString(amountCents)}）已补到本机识别记录；钱迹内已入账账单的备注需手动修改。"
            val composeView = androidx.compose.ui.platform.ComposeView(winCtx).apply {
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                val navOwner = NoteNavOwner()
                setContent {
                    QianjiTheme {
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner provides navOwner,
                        ) {
                            val show = androidx.compose.runtime.remember { mutableStateOf(true) }
                            showState = show
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                containerColor = Color.Transparent,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            ) { _ ->
                                GlassDialog(
                                    show = show.value,
                                    onDismissRequest = { show.value = false },
                                    backdrop = null,
                                    largeScreen = true,
                                    enableWindowDim = true,
                                    title = "已识别商品名称",
                                    summary = summaryText,
                                    onDismissFinished = {
                                        mainHandler.post { teardownNow() }
                                    },
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        GlassDialogButton(
                                            onClick = { show.value = false },
                                            modifier = Modifier.weight(1f),
                                            role = GlassDialogButtonRole.Normal,
                                        ) { Text("知道了", style = MiuixTheme.textStyles.button) }
                                        GlassDialogButton(
                                            onClick = {
                                                val cm = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("商品名称", productRemark))
                                                store.emitMessage("商品名已复制")
                                                android.widget.Toast.makeText(service, "商品名已复制", android.widget.Toast.LENGTH_SHORT).show()
                                                show.value = false
                                            },
                                            modifier = Modifier.weight(1f),
                                            role = GlassDialogButtonRole.Primary,
                                        ) { Text("复制商品名", style = MiuixTheme.textStyles.button) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            activeOwner = lifecycleOwner
            activeDialog = dialog
            try {
                dialog.setContentView(composeView)
                lifecycleOwner.attachTo(composeView)
                dialog.show()
                mainHandler.postDelayed(autoDismissRunnable, 15_000L)
            } catch (_: Exception) {
                teardownNow()
            }
            if (openSeq != seq) mainHandler.removeCallbacks(autoDismissRunnable)
        }
    }

    private fun dismissWithAnimation() {
        mainHandler.post {
            val s = showState
            val seq = openSeq
            if (activeDialog != null && !cleanedUp && s != null && s.value) {
                s.value = false
                mainHandler.postDelayed({
                    if (openSeq == seq && !cleanedUp) teardownNow()
                }, 800L)
            } else {
                teardownNow()
            }
        }
    }

    fun dismiss() {
        mainHandler.post { teardownNow() }
    }
}

private class NoteNavOwner : androidx.navigationevent.NavigationEventDispatcherOwner {
    override val navigationEventDispatcher = androidx.navigationevent.NavigationEventDispatcher()
}
