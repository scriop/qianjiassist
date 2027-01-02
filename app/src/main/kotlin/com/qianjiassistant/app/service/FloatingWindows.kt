package com.qianjiassistant.app.service

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.qianjiassistant.app.core.BillDraft
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.toDraft
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.QianjiLauncher
import com.qianjiassistant.app.ui.ConfirmPanelContent
import com.qianjiassistant.app.ui.QianjiTheme
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class WindowHolder(
    val windowManager: WindowManager,
    val view: View,
    val owner: OverlayLifecycleOwner,
    val params: WindowManager.LayoutParams,
    var hiddenByGuard: Boolean = false,
) {
    fun removeSafely() {
        OverlayVisibilityGuard.unregister(this)
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Exception) {
        }
        try {
            owner.detach()
        } catch (_: Exception) {
        }
    }
}

private class OverlayNavDispatcherOwner : androidx.navigationevent.NavigationEventDispatcherOwner {
    override val navigationEventDispatcher = androidx.navigationevent.NavigationEventDispatcher()
}

private fun composeViewFor(context: android.content.Context, content: @Composable () -> Unit): ComposeView =
    ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        val navOwner = OverlayNavDispatcherOwner()
        setContent {
            QianjiTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner provides navOwner,
                ) {
                    content()
                }
            }
        }
    }

internal fun addOverlayOnService(
    service: QianjiAccessibilityService,
    params: WindowManager.LayoutParams,
    content: @Composable () -> Unit,
): WindowHolder? {
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        val types = mutableListOf(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        if (Settings.canDrawOverlays(service)) types.add(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        for (type in types) {
            val added = addInWindowContext(service, type, params, content)
            if (added != null) return added
        }
        return null
    }
    if (Settings.canDrawOverlays(service)) {
        return addDirectOverlay(service, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params, content)
    }
    return null
}

@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.S)
private fun addInWindowContext(
    service: QianjiAccessibilityService,
    type: Int,
    params: WindowManager.LayoutParams,
    content: @Composable () -> Unit,
): WindowHolder? {
    val owner = OverlayLifecycleOwner()
    return try {
        val displayObj = service.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val windowContext = service.createWindowContext(displayObj, type, null)
        val wm = windowContext.getSystemService(WindowManager::class.java) ?: return null
        val composeView = composeViewFor(windowContext, content)
        owner.attachTo(composeView)
        val lp = buildLayoutParams(params, type)
        wm.addView(composeView, lp)
        val holder = WindowHolder(wm, composeView, owner, lp)
        OverlayVisibilityGuard.register(holder)
        holder
    } catch (e: Exception) {
        try { owner.detach() } catch (_: Exception) {}
        null
    }
}

private fun addDirectOverlay(
    service: QianjiAccessibilityService,
    type: Int,
    params: WindowManager.LayoutParams,
    content: @Composable () -> Unit,
): WindowHolder? {
    val wm = service.getSystemService(WindowManager::class.java) ?: return null
    val owner = OverlayLifecycleOwner()
    return try {
        val composeView = composeViewFor(service, content)
        owner.attachTo(composeView)
        val lp = buildLayoutParams(params, type)
        wm.addView(composeView, lp)
        val holder = WindowHolder(wm, composeView, owner, lp)
        OverlayVisibilityGuard.register(holder)
        holder
    } catch (e: Exception) {
        try { owner.detach() } catch (_: Exception) {}
        null
    }
}

private fun buildLayoutParams(params: WindowManager.LayoutParams, type: Int): WindowManager.LayoutParams {
    val p = WindowManager.LayoutParams(
        params.width,
        params.height,
        type,
        params.flags,
        PixelFormat.TRANSLUCENT,
    )
    p.gravity = params.gravity
    p.y = params.y
    p.x = params.x
    p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    p.title = "QianjiAssistantOverlay"
    return p
}

@SuppressLint("StaticFieldLeak")
object ConfirmOverlayManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDialog: androidx.activity.ComponentDialog? = null
    private var activeOwner: OverlayLifecycleOwner? = null
    private var currentCloseHook: (() -> Unit)? = null
    private var currentIgnoreHook: (() -> Unit)? = null
    private var sheetShowMutable: androidx.compose.runtime.MutableState<Boolean>? = null
    private var activeBackCallback: android.window.OnBackInvokedCallback? = null
    private var activeDialogWindow: android.view.Window? = null
    @Volatile private var cleanedUp = true
    private var ignoreOnClose = false
    @Volatile private var openSeq = 0L

    fun isShowing(): Boolean = activeDialog != null

    fun isDialogShowing(): Boolean = activeDialog != null && !cleanedUp && (sheetShowMutable?.value == true)

    fun show(
        service: QianjiAccessibilityService,
        recordId: String,
        onClosedByUser: (() -> Unit)? = null,
        onIgnored: (() -> Unit)? = null,
        onFirstDrawMs: ((Long) -> Unit)? = null,
    ) {
        openOverlay(service, recordId, defaultSourceForRecord(service, recordId), onClosedByUser = onClosedByUser, onIgnored = onIgnored, onFirstDrawMs = onFirstDrawMs)
    }

    private fun defaultSourceForRecord(service: QianjiAccessibilityService, recordId: String): String {
        return LocalStore.get(service).records.value.firstOrNull { it.id == recordId }?.source ?: "微信"
    }

    fun showManual(
        service: QianjiAccessibilityService,
        sourceLabel: String = "微信",
        prefillMerchant: String? = null,
        prefillAmountCents: Long? = null,
    ) {
        openOverlay(service, null, sourceLabel, prefillMerchant = prefillMerchant, prefillAmountCents = prefillAmountCents)
    }

    private fun teardownNow(ignore: Boolean, runHooks: Boolean = true) {
        if (cleanedUp && activeDialog == null) return
        cleanedUp = true
        val d = activeDialog
        activeDialog = null
        sheetShowMutable = null
        try {
            val cb = activeBackCallback
            val w = activeDialogWindow
            if (cb != null && w != null && android.os.Build.VERSION.SDK_INT >= 33) {
                w.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
            }
        } catch (_: Exception) {
        }
        activeBackCallback = null
        activeDialogWindow = null
        try {
            d?.dismiss()
        } catch (_: Exception) {
        }
        try {
            activeOwner?.detach()
        } catch (_: Exception) {
        }
        activeOwner = null
        val ih = currentIgnoreHook
        val ch = currentCloseHook
        currentIgnoreHook = null
        currentCloseHook = null
        if (runHooks) {
            if (ignore) ih?.invoke()
            ch?.invoke()
        }
    }

    private fun openOverlay(
        service: QianjiAccessibilityService,
        recordId: String?,
        defaultSourceLabel: String,
        prefillMerchant: String? = null,
        prefillAmountCents: Long? = null,
        onClosedByUser: (() -> Unit)? = null,
        onIgnored: (() -> Unit)? = null,
        onFirstDrawMs: ((Long) -> Unit)? = null,
    ) {
        val openInvokedAtMs = System.currentTimeMillis()
        mainHandler.post {
            teardownNow(ignore = false, runHooks = false)
            cleanedUp = false
            ignoreOnClose = false
            openSeq += 1L
            currentCloseHook = onClosedByUser
            currentIgnoreHook = onIgnored
            OcrFallbackPrompt.dismiss()
            WeChatAssistPill.dismiss()
            ShoppingNotePrompt.dismiss()
            val store = LocalStore.get(service)
            val record = recordId?.let { id -> store.records.value.firstOrNull { it.id == id && it.status == RecordStatus.PENDING } }
            val settings = store.settings.value
            val categories = store.categories.value
            val accounts = store.accounts.value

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
            val dialog = androidx.activity.ComponentDialog(winCtx, android.R.style.Theme_Translucent_NoTitleBar)
            dialog.setCancelable(true)
            if (android.os.Build.VERSION.SDK_INT < 33) {
                dialog.onBackPressedDispatcher.addCallback(
                    object : androidx.activity.OnBackPressedCallback(true) {
                        override fun handleOnBackPressed() {
                            sheetShowMutable?.value = false
                        }
                    },
                )
            }
            dialog.window?.let { w ->
                w.attributes = w.attributes.apply {
                    type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    title = "QianjiAssistantConfirmDialog"
                }
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
            val dialogSeq = openSeq
            dialog.setOnDismissListener {
                // If dismissed externally without sheet animation, ensure cleanup & hooks once (only current dialog).
                if (!cleanedUp && openSeq == dialogSeq && activeDialog === dialog) teardownNow(ignore = ignoreOnClose)
            }

            val composeView = androidx.compose.ui.platform.ComposeView(winCtx).apply {
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                val navOwner = OverlayNavDispatcherOwner()
                setContent {
                    QianjiTheme {
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner provides navOwner,
                        ) {
                            val booksList by store.books.collectAsState()
                            val currentRecord: BillRecord? = record
                            val sheetShow = remember { mutableStateOf(true) }
                            sheetShowMutable = sheetShow

                            val fallbackAccount = settings.defaultAccount.ifBlank {
                                if (defaultSourceLabel == "微信" || defaultSourceLabel == "支付宝") defaultSourceLabel else "微信"
                            }
                            val baseDraft: BillDraft = currentRecord?.toDraft() ?: BillDraft(
                                type = com.qianjiassistant.app.core.BillType.EXPENSE,
                                amountCents = prefillAmountCents,
                                timeMillis = System.currentTimeMillis(),
                                remark = prefillMerchant.orEmpty(),
                                categoryPath = null,
                                useCategoryPicker = settings.useQianjiCategoryPicker,
                                accountName = fallbackAccount,
                                bookName = settings.defaultBook,
                            )

                            Scaffold(
                                modifier = Modifier.fillMaxSize().edgeBackSwipeDetector {
                                    if (sheetShow.value) sheetShow.value = false
                                },
                                containerColor = Color.Transparent,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            ) { _ ->
                                Box(Modifier.fillMaxSize())
                                GlassBottomSheet(
                                    show = sheetShow.value,
                                    onDismissRequest = { sheetShow.value = false },
                                    backdrop = null,
                                    insideMargin = androidx.compose.ui.unit.DpSize(0.dp, 0.dp),
                                    defaultWindowInsetsPadding = false,
                                    enableWindowDim = true,
                                    onDismissFinished = {
                                        mainHandler.post {
                                            if (openSeq == dialogSeq && activeDialog === dialog && !cleanedUp) {
                                                teardownNow(ignore = ignoreOnClose)
                                            }
                                        }
                                    },
                                ) { _ ->
                                    ConfirmPanelContent(
                                        record = currentRecord,
                                        initialDraft = baseDraft,
                                        sourceLabel = currentRecord?.source ?: defaultSourceLabel,
                                        categories = categories,
                                        accounts = accounts,
                                        books = booksList,
                                        qianjiPickerEnabled = settings.useQianjiCategoryPicker,
                                        inGlassSheet = true,
                                        onDismiss = { sheetShow.value = false },
                                        onIgnore = currentRecord?.let { target ->
                                            {
                                                ignoreOnClose = true
                                                store.updateRecord(target.id) {
                                                    it.copy(status = RecordStatus.IGNORED, updatedAt = System.currentTimeMillis())
                                                }
                                                sheetShow.value = false
                                            }
                                        },
                                        onSubmit = { draft ->
                                            val targetId = currentRecord?.id ?: recordId
                                            QianjiLauncher.submitRecord(
                                                context = service,
                                                recordId = targetId,
                                                draft = draft,
                                                manualEntry = targetId == null,
                                            )
                                            sheetShow.value = false
                                        },
                                    )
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
                if (onFirstDrawMs != null) {
                    composeView.post {
                        val drawnOnce = java.util.concurrent.atomic.AtomicBoolean(false)
                        val targetView: android.view.View = if (composeView.viewTreeObserver.isAlive) composeView else (dialog.window?.decorView ?: composeView)
                        val listener = object : android.view.ViewTreeObserver.OnDrawListener {
                            override fun onDraw() {
                                if (drawnOnce.compareAndSet(false, true)) {
                                    try {
                                        targetView.viewTreeObserver.removeOnDrawListener(this)
                                    } catch (_: Exception) {
                                    }
                                    try {
                                        onFirstDrawMs.invoke(System.currentTimeMillis() - openInvokedAtMs)
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                        try {
                            targetView.viewTreeObserver.addOnDrawListener(listener)
                        } catch (_: Exception) {
                        }
                    }
                }
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    dialog.window?.let { w ->
                        val cb = android.window.OnBackInvokedCallback { sheetShowMutable?.value = false }
                        w.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb,
                        )
                        activeBackCallback = cb
                        activeDialogWindow = w
                    }
                }
            } catch (_: Exception) {
                teardownNow(ignore = false)
            }
        }
    }

    fun dismiss(markIgnoredId: String? = null) {
        val appContext: android.content.Context? = QianjiAccessibilityService.instance ?: activeDialog?.context
        if (markIgnoredId != null && appContext != null) {
            LocalStore.get(appContext).updateRecord(markIgnoredId) {
                it.copy(status = RecordStatus.IGNORED, updatedAt = System.currentTimeMillis())
            }
        }
        mainHandler.post {
            if (activeDialog == null || cleanedUp) return@post
            if (markIgnoredId != null) ignoreOnClose = true
            val mySeq = openSeq
            val s = sheetShowMutable
            if (s != null && s.value) {
                s.value = false
                mainHandler.postDelayed({
                    if (openSeq == mySeq && !cleanedUp) teardownNow(ignore = ignoreOnClose)
                }, 800L)
            } else {
                teardownNow(ignore = ignoreOnClose)
            }
        }
    }
}

private fun Modifier.edgeBackSwipeDetector(onBack: () -> Unit): Modifier = this.pointerInput(onBack) {
    val edgeWidthPx = 32.dp.toPx()
    val minDxPx = 48.dp.toPx()
    val touchSlopPx = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val startX = down.position.x
        val fromLeft = startX <= edgeWidthPx
        val fromRight = startX >= size.width - edgeWidthPx
        if (!fromLeft && !fromRight) return@awaitEachGesture
        val dir = if (fromLeft) 1f else -1f
        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val dx = (change.position.x - startX) * dir
            val dy = kotlin.math.abs(change.position.y - down.position.y)
            if (!change.pressed) {
                if (dx >= minDxPx && dx > dy * 1.2f) onBack()
                break
            }
            if (dy > touchSlopPx * 1.5f && dy > kotlin.math.abs(dx) * 1.3f) break
            if (dx >= minDxPx && dx > dy * 1.2f) {
                onBack()
                change.consume()
                do {
                    val rest = awaitPointerEvent(pass = PointerEventPass.Initial)
                    rest.changes.forEach { it.consume() }
                } while (rest.changes.any { it.pressed })
                break
            }
        }
    }
}
