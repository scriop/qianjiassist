package com.qianjiassistant.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Stop
import top.yukonga.miuix.kmp.icon.symbol.Up
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.qianjiassistant.app.core.AccountItem
import com.qianjiassistant.app.core.BookItem
import com.qianjiassistant.app.core.CategoryItem
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.SyncDiff
import com.qianjiassistant.app.core.SyncReviewLogic
import com.qianjiassistant.app.core.sync.AutoSyncMachine
import com.qianjiassistant.app.core.sync.AutoSyncState
import com.qianjiassistant.app.core.sync.IconCropReq
import com.qianjiassistant.app.core.sync.OverlayBox
import com.qianjiassistant.app.core.sync.OverlayPoint
import com.qianjiassistant.app.core.sync.SyncOverlayAvoidance
import com.qianjiassistant.app.core.sync.SyncCommand
import com.qianjiassistant.app.core.sync.SyncObservation
import com.qianjiassistant.app.core.sync.SyncTarget
import com.qianjiassistant.app.core.sync.labelZh
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.QianjiLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class AutoSyncUiState(
    val active: Boolean = false,
    val stateLabel: String = "空闲",
    val billTypeLabel: String = "",
    val categoryCount: Int = 0,
    val accountCount: Int = 0,
    val currentParent: String? = null,
    val totalSteps: Int = 0,
    val iconCaptured: Boolean = false,
    val partial: Boolean = false,
    val isPreview: Boolean = false,
    val previewSessionId: Long = 0L,
    val diff: SyncDiff? = null,
    val statusMessage: String = "",
    val stageShortLabel: String = "",
    val progressText: String = "",
    val partialFailureDetails: List<String> = emptyList(),
    val stagedCategories: List<CategoryItem> = emptyList(),
    val stagedAccounts: List<AccountItem> = emptyList(),
    val stagedBooks: List<BookItem> = emptyList(),
)

object AutoSyncBridge {
    private val _uiState = MutableStateFlow(AutoSyncUiState())
    val uiState: StateFlow<AutoSyncUiState> = _uiState

    fun update(state: AutoSyncUiState) {
        _uiState.value = state
    }
}

object AutoSyncStopOverlay {
    enum class Mode(val label: String) {
        VISIBLE("visible"),
        COMPACT("compact"),
        HIDDEN_FOR_CAPTURE("hiddenForCapture"),
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var holder: WindowHolder? = null
    private val modeState = mutableStateOf(Mode.VISIBLE)
    private var lastVisibleMode: Mode = Mode.VISIBLE
    @Volatile private var captureHidden: Boolean = false

    private val avoidMutex = Mutex()
    private var positionAnimator: ValueAnimator? = null
    private var abortPositionAnimation: (() -> Unit)? = null

    fun isShowing(): Boolean = holder != null

    fun currentModeName(): String = if (captureHidden) Mode.HIDDEN_FOR_CAPTURE.label else modeState.value.label

    private fun barWidthPx(service: QianjiAccessibilityService, mode: Mode): Int {
        val dp = if (mode == Mode.COMPACT) 104f else 154f
        return (dp * service.resources.displayMetrics.density).roundToInt()
    }

    private fun barHeightPx(service: QianjiAccessibilityService): Int =
        (48f * service.resources.displayMetrics.density).roundToInt()

    private fun safeAreaOverlayBox(service: QianjiAccessibilityService): OverlayBox {
        val density = service.resources.displayMetrics.density
        val marginPx = (8f * density).roundToInt()
        val wm = service.getSystemService(WindowManager::class.java)
        val metrics = wm?.currentWindowMetrics
        if (metrics != null) {
            val b = metrics.bounds
            val insets = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return OverlayBox(
                b.left + insets.left + marginPx,
                b.top + insets.top + marginPx,
                b.right - insets.right - marginPx,
                b.bottom - insets.bottom - marginPx,
            )
        }
        val dm = service.resources.displayMetrics
        return OverlayBox(marginPx, marginPx, (dm.widthPixels - marginPx).coerceAtLeast(marginPx), (dm.heightPixels - marginPx).coerceAtLeast(marginPx))
    }

    private fun cancelPositionAnimator() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelPositionAnimatorOnMain()
        } else {
            mainHandler.post { cancelPositionAnimatorOnMain() }
        }
    }

    private fun cancelPositionAnimatorOnMain() {
        val abort = abortPositionAnimation
        val anim = positionAnimator
        abortPositionAnimation = null
        positionAnimator = null
        abort?.invoke()
        if (anim != null) {
            try { anim.cancel() } catch (_: Exception) {}
        }
    }

    private fun setMode(service: QianjiAccessibilityService, target: Mode) {
        if (target != Mode.VISIBLE && target != Mode.COMPACT) return
        mainHandler.post {
            val h = holder ?: return@post
            cancelPositionAnimatorOnMain()
            val loc = IntArray(2)
            h.view.getLocationOnScreen(loc)
            val oldW = h.params.width.takeIf { it > 0 } ?: h.view.width.takeIf { it > 0 } ?: barWidthPx(service, modeState.value)
            val oldH = h.params.height.takeIf { it > 0 } ?: h.view.height.takeIf { it > 0 } ?: barHeightPx(service)
            val newW = barWidthPx(service, target)
            val newH = barHeightPx(service)
            val paramSafe = SyncOverlayAvoidance.shiftSafeAreaToParamOrigin(
                safeAreaOverlayBox(service),
                h.params.x - loc[0],
                h.params.y - loc[1],
            )
            val newTopLeft = SyncOverlayAvoidance.centeredTopLeftWithin(h.params.x, h.params.y, oldW, oldH, newW, newH, paramSafe)
            h.params.width = newW
            h.params.height = newH
            h.params.x = newTopLeft.x
            h.params.y = newTopLeft.y
            try {
                h.windowManager.updateViewLayout(h.view, h.params)
            } catch (_: Exception) {
            }
            modeState.value = target
            lastVisibleMode = target
        }
    }

    suspend fun enterHiddenForCapture(service: QianjiAccessibilityService): Boolean {
        val entered = withContext(Dispatchers.Main) {
            val h = holder ?: return@withContext false
            cancelPositionAnimatorOnMain()
            captureHidden = true
            try {
                h.view.visibility = View.INVISIBLE
            } catch (_: Exception) {
            }
            true
        }
        if (entered) delay(200)
        return entered
    }

    suspend fun exitHiddenForCapture(service: QianjiAccessibilityService, restoreVisible: Boolean) {
        withContext(Dispatchers.Main) {
            captureHidden = false
            val h = holder
            if (h != null) {
                try {
                    h.view.visibility = if (restoreVisible) View.VISIBLE else View.INVISIBLE
                } catch (_: Exception) {
                }
            }
        }
        delay(150)
    }

    suspend fun ensureBarAvoids(service: QianjiAccessibilityService, targetRect: Rect) {
        if (holder == null || captureHidden) return
        avoidMutex.withLock {
            withContext(Dispatchers.Main) {
                val h = holder ?: return@withContext
                if (captureHidden) return@withContext
                cancelPositionAnimatorOnMain()

                val loc = IntArray(2)
                h.view.getLocationOnScreen(loc)
                val bw = h.view.width.takeIf { it > 0 } ?: h.params.width.takeIf { it > 0 } ?: barWidthPx(service, modeState.value)
                val bh = h.view.height.takeIf { it > 0 } ?: h.params.height.takeIf { it > 0 } ?: barHeightPx(service)
                val currentScreenBar = OverlayBox(loc[0], loc[1], loc[0] + bw, loc[1] + bh)
                val targetBox = OverlayBox(targetRect.left, targetRect.top, targetRect.right, targetRect.bottom)
                val marginPx = (4f * service.resources.displayMetrics.density).roundToInt()
                val safeArea = safeAreaOverlayBox(service)

                val chosenScreen = SyncOverlayAvoidance.chooseAvoidancePosition(currentScreenBar, targetBox, bw, bh, safeArea, marginPx)
                if (chosenScreen.x == currentScreenBar.left && chosenScreen.y == currentScreenBar.top) return@withContext

                val startParamX = h.params.x
                val startParamY = h.params.y
                val endParam = SyncOverlayAvoidance.paramTopLeftForScreenTopLeft(
                    startParamX, startParamY, loc[0], loc[1], chosenScreen.x, chosenScreen.y,
                )

                val completedNormally: Boolean = kotlinx.coroutines.withTimeoutOrNull(800L) {
                    suspendCancellableCoroutine { cont ->
                    val animator = ValueAnimator.ofFloat(0f, 1f)
                    animator.duration = 190L
                    animator.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                    var done = false
                    lateinit var listener: AnimatorListenerAdapter
                    val finish: (Boolean) -> Unit = finish@{ normal ->
                        if (done) return@finish
                        done = true
                        try { animator.removeListener(listener) } catch (_: Exception) {}
                        if (positionAnimator === animator) {
                            positionAnimator = null
                            abortPositionAnimation = null
                        }
                        if (cont.isActive) cont.resume(normal)
                    }
                    listener = object : AnimatorListenerAdapter() {
                        private var cancelled = false
                        override fun onAnimationCancel(animation: Animator) {
                            cancelled = true
                            finish(false)
                        }
                        override fun onAnimationEnd(animation: Animator) {
                            finish(!cancelled)
                        }
                    }
                    positionAnimator = animator
                    abortPositionAnimation = { finish(false) }
                    animator.addUpdateListener { a ->
                        val frac = a.animatedValue as Float
                        val cur = holder ?: return@addUpdateListener
                        cur.params.x = (startParamX + (endParam.x - startParamX) * frac).roundToInt()
                        cur.params.y = (startParamY + (endParam.y - startParamY) * frac).roundToInt()
                        try {
                            cur.windowManager.updateViewLayout(cur.view, cur.params)
                        } catch (_: Exception) {
                        }
                    }
                    cont.invokeOnCancellation {
                        cancelPositionAnimator()
                    }
                    animator.addListener(listener)
                    try {
                        animator.start()
                    } catch (_: Exception) {
                        finish(false)
                    }
                    }
                } ?: false
                if (!completedNormally) return@withContext

                val cur = holder ?: return@withContext
                val loc2 = IntArray(2)
                cur.view.getLocationOnScreen(loc2)
                val bw2 = cur.params.width.takeIf { it > 0 } ?: bw
                val bh2 = cur.params.height.takeIf { it > 0 } ?: bh
                val finalScreenBar = OverlayBox(loc2[0], loc2[1], loc2[0] + bw2, loc2[1] + bh2)
                if (finalScreenBar.intersects(targetBox.inflated(marginPx))) {
                    val safe2 = safeAreaOverlayBox(service)
                    val snapScreen = SyncOverlayAvoidance.chooseAvoidancePosition(finalScreenBar, targetBox, bw2, bh2, safe2, marginPx)
                    val snapParam = SyncOverlayAvoidance.paramTopLeftForScreenTopLeft(
                        cur.params.x, cur.params.y, loc2[0], loc2[1], snapScreen.x, snapScreen.y,
                    )
                    cur.params.x = snapParam.x
                    cur.params.y = snapParam.y
                    try {
                        cur.windowManager.updateViewLayout(cur.view, cur.params)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun dragModifier(service: QianjiAccessibilityService): Modifier =
        Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { cancelPositionAnimator() },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val h = holder ?: return@detectDragGestures
                    val wPx = h.params.width.takeIf { it > 0 } ?: barWidthPx(service, modeState.value)
                    val hPx = h.params.height.takeIf { it > 0 } ?: barHeightPx(service)
                    val loc = IntArray(2)
                    h.view.getLocationOnScreen(loc)
                    val desiredScreen = OverlayPoint(loc[0] + dragAmount.x.roundToInt(), loc[1] + dragAmount.y.roundToInt())
                    val clampedScreen = SyncOverlayAvoidance.clampOverlayTopLeft(desiredScreen, wPx, hPx, safeAreaOverlayBox(service))
                    val newParam = SyncOverlayAvoidance.paramTopLeftForScreenTopLeft(
                        h.params.x, h.params.y, loc[0], loc[1], clampedScreen.x, clampedScreen.y,
                    )
                    h.params.x = newParam.x
                    h.params.y = newParam.y
                    try {
                        h.windowManager.updateViewLayout(h.view, h.params)
                    } catch (_: Exception) {
                    }
                },
            )
        }

    fun show(service: QianjiAccessibilityService) {
        mainHandler.post {
            if (holder != null) return@post
            cancelPositionAnimatorOnMain()
            val wPx = barWidthPx(service, Mode.VISIBLE)
            val hPx = barHeightPx(service)
            val safe = safeAreaOverlayBox(service)
            val screenBottom = service.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds?.bottom ?: safe.bottom
            val desiredTopScreen = SyncOverlayAvoidance.clampOverlayTopLeft(
                OverlayPoint(safe.left + (safe.width - wPx) / 2, (screenBottom - (68f * service.resources.displayMetrics.density).roundToInt() - hPx)),
                wPx, hPx, safe,
            )
            modeState.value = Mode.VISIBLE
            lastVisibleMode = Mode.VISIBLE
            captureHidden = false
            val params = WindowManager.LayoutParams(
                wPx,
                hPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = desiredTopScreen.x
                y = desiredTopScreen.y
            }
            val newHolder = addOverlayOnService(service, params) {
                val mode = modeState.value
                val uiState by AutoSyncBridge.uiState.collectAsState()
                GlassFloatingToolbar(
                    modifier = Modifier.fillMaxSize().then(dragModifier(service)),
                    backdrop = null,
                    cornerRadius = 24.dp,
                    outSidePadding = PaddingValues(0.dp),
                    shadow = null,
                ) {
                    if (mode == Mode.COMPACT) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { setMode(service, Mode.VISIBLE) },
                                minWidth = 44.dp,
                                minHeight = 44.dp,
                                backgroundColor = Color.Transparent,
                                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "展开同步状态" },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MiuixTheme.colorScheme.primary),
                                    )
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.Up.toImageVector(),
                                        contentDescription = "展开同步状态",
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                            StopButton(service)
                        }
                    } else {
                        val stageLabel = uiState.stageShortLabel.ifBlank { "同步中" }
                        val infoA11yLabel = "收起同步状态，当前 $stageLabel ${uiState.progressText}"
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Button(
                                onClick = { setMode(service, Mode.COMPACT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics(mergeDescendants = true) { contentDescription = infoA11yLabel },
                                minWidth = 0.dp,
                                minHeight = 44.dp,
                                cornerRadius = 22.dp,
                                insideMargin = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    color = Color.Transparent,
                                    contentColor = MiuixTheme.colorScheme.onSurface,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MiuixTheme.colorScheme.primary),
                                    )
                                    Text(
                                        text = stageLabel,
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = uiState.progressText,
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            StopButton(service)
                        }
                    }
                }
            }
            holder = newHolder
            if (newHolder != null) {
                newHolder.view.post {
                    val h = holder ?: return@post
                    val loc = IntArray(2)
                    h.view.getLocationOnScreen(loc)
                    if (loc[0] != 0 || loc[1] != 0) {
                        val corrected = SyncOverlayAvoidance.paramTopLeftForScreenTopLeft(
                            h.params.x, h.params.y, loc[0], loc[1], desiredTopScreen.x, desiredTopScreen.y,
                        )
                        if (corrected.x != h.params.x || corrected.y != h.params.y) {
                            h.params.x = corrected.x
                            h.params.y = corrected.y
                            try { h.windowManager.updateViewLayout(h.view, h.params) } catch (_: Exception) {}
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StopButton(service: QianjiAccessibilityService) {
        IconButton(
            onClick = { AutoSyncController.requestStop(service) },
            minWidth = 44.dp,
            minHeight = 44.dp,
            cornerRadius = 22.dp,
            backgroundColor = MiuixTheme.colorScheme.error,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Stop.toImageVector(),
                contentDescription = "停止同步",
                tint = MiuixTheme.colorScheme.onError,
                modifier = Modifier.size(16.dp),
            )
        }
    }

    fun dismissSync() {
        captureHidden = false
        cancelPositionAnimator()
        val h = holder ?: return
        h.removeSafely()
        holder = null
    }

    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) dismissSync() else mainHandler.post { dismissSync() }
    }
}

object AutoSyncController {
    fun isBackgroundStartAllowed(context: android.content.Context): Boolean {
        return try {
            val aom = context.getSystemService(android.content.Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            val candidates = listOf("android:background_start_activity", "miui:background_start_activity", "background_start_activity", "10021")
            candidates.any { op ->
                try {
                    aom.checkOpNoThrow(op, android.os.Process.myUid(), context.packageName) == android.app.AppOpsManager.MODE_ALLOWED
                } catch (_: Throwable) {
                    false
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private val machine = AutoSyncMachine()
    private var loopJob: Job? = null

    @Volatile private var pendingIconToken: Long = 0L
    @Volatile private var pendingIconAttempted: Boolean = false
    @Volatile private var pendingIconResults: Map<String, String> = emptyMap()
    @Volatile private var lastEventPackage: String = ""
    @Volatile private var lastEventClass: String? = null

    @Volatile private var lastCommandOk: Boolean = true
    @Volatile private var lastObservedPage: String = "UNKNOWN"
    @Volatile private var lastObservedPkg: String = ""
    private val cmdHistory = java.util.ArrayDeque<String>()
    private var previewNotified = false
    private var previewSessionCounter = 0L
    private var lastPublishedSig: String = ""

    fun isRunning(): Boolean = machine.isActive

    fun onServiceDestroy() {
        loopJob?.cancel()
        loopJob = null
        AutoSyncStopOverlay.dismissSync()
        if (machine.isActive) {
            machine.cancel()
            machine.resetToIdle()
            lastPublishedSig = ""
            AutoSyncBridge.update(AutoSyncUiState(stateLabel = "空闲", statusMessage = "无障碍服务被系统重启，同步已停止，本地数据未修改"))
            writeDebugStateSnapshot()
        }
    }

    fun requestStop(service: QianjiAccessibilityService? = null) {
        machine.requestStop()
        AutoSyncStopOverlay.dismiss()
        publishMachineState()
        onEnteredPreview()
    }

    fun requestCancel() {
        loopJob?.cancel()
        loopJob = null
        machine.cancel()
        machine.resetToIdle()
        AutoSyncStopOverlay.dismiss()
        lastPublishedSig = ""
        AutoSyncBridge.update(AutoSyncUiState(stateLabel = "空闲", statusMessage = "已取消同步，本地数据未修改"))
        writeDebugStateSnapshot()
    }

    fun applySync(store: LocalStore, confirmPartial: Boolean = false): Boolean {
        if (!SyncReviewLogic.canApplyReview(machine.partial, machine.orphanCategoriesSnapshot().isNotEmpty(), confirmPartial)) {
            return false
        }
        val merged = machine.applySync(confirmPartial) ?: return false
        val booksToWrite = machine.mergedBooks.takeIf { it.isNotEmpty() }
        store.replaceSyncedData(merged.first, merged.second, booksToWrite)
        val realDefaultBook = machine.defaultBookFromSync
        if (!realDefaultBook.isNullOrBlank()) {
            store.updateSettings { it.copy(defaultBook = realDefaultBook) }
        }
        loopJob = null
        machine.resetToIdle()
        AutoSyncStopOverlay.dismiss()
        lastPublishedSig = ""
        AutoSyncBridge.update(AutoSyncUiState(stateLabel = "空闲", statusMessage = "已应用同步，缺失项已保留"))
        writeDebugStateSnapshot()
        return true
    }

    private data class ReviewApplyInput(
        val existingCategories: List<CategoryItem>,
        val existingAccounts: List<AccountItem>,
        val existingBooks: List<BookItem>,
        val stagedCategories: List<CategoryItem>,
        val stagedAccounts: List<AccountItem>,
        val stagedBooks: List<BookItem>,
        val partial: Boolean,
    )

    suspend fun applyReviewedSync(
        store: LocalStore,
        confirmPartial: Boolean,
        edits: com.qianjiassistant.app.core.ReviewCategoryEdits,
    ): Boolean {
        val input = withContext(Dispatchers.Main) {
            if (machine.state != AutoSyncState.PREVIEW) return@withContext null
            ReviewApplyInput(
                existingCategories = store.categories.value,
                existingAccounts = store.accounts.value,
                existingBooks = store.books.value,
                stagedCategories = machine.stagedCategoriesSnapshot(),
                stagedAccounts = machine.stagedAccountsSnapshot(),
                stagedBooks = machine.stagedBooksSnapshot(),
                partial = machine.partial,
            )
        } ?: return false

        val result = withContext(Dispatchers.Default) {
            com.qianjiassistant.app.core.mergeWithReviewEdits(
                existingCategories = input.existingCategories,
                existingAccounts = input.existingAccounts,
                existingBooks = input.existingBooks,
                stagedCategories = input.stagedCategories,
                stagedAccounts = input.stagedAccounts,
                stagedBooks = input.stagedBooks,
                edits = edits,
            )
        }
        val hasOrphans = withContext(Dispatchers.Default) {
            SyncReviewLogic.findOrphansIn(result.categories).isNotEmpty()
        }
        if (!SyncReviewLogic.canApplyReview(input.partial, hasOrphans, confirmPartial)) return false

        val defaultBook = input.stagedBooks.firstOrNull { it.isDefault }?.name
        val committed = withContext(Dispatchers.IO) {
            store.applyReviewedLibrary(result.categories, result.accounts, result.books, defaultBook)
        }
        if (!committed) return false

        withContext(Dispatchers.Main) {
            machine.completeAppliedReview(result.books, defaultBook)
            machine.resetToIdle()
            loopJob = null
            AutoSyncStopOverlay.dismiss()
            lastPublishedSig = ""
            AutoSyncBridge.update(AutoSyncUiState(stateLabel = "空闲", statusMessage = "已应用同步，缺失项已保留"))
            writeDebugStateSnapshot()
        }
        return true
    }

    fun onForegroundPackage(pkg: String, cls: String? = null) {
        lastEventPackage = pkg
        if (cls != null) lastEventClass = cls
    }

    fun start(service: QianjiAccessibilityService, store: LocalStore): Boolean {
        if (machine.isActive) return false
        val ok = machine.start(
            existingCategories = store.categories.value,
            existingAccounts = store.accounts.value,
            captureIcons = store.settings.value.collectIcons,
            existingBooks = store.books.value,
        )
        if (!ok) return false

        previewNotified = false
        lastPublishedSig = ""
        pendingIconAttempted = false
        pendingIconToken = 0L
        pendingIconResults = emptyMap()
        synchronized(cmdHistory) { cmdHistory.clear() }
        AutoSyncStopOverlay.show(service)
        publishMachineState()

        loopJob = service.serviceScope.launch {
            try {
                while (isActive && machine.isActive) {
                    val fg = findActiveForegroundRoot(service)
                    val fgPkg = fg?.pkg
                    val fgNode = fg?.node
                    val isFgQianji = fgPkg == QianjiLauncher.QIANJI_PACKAGE || fg?.isSim == true
                    val snap = if (isFgQianji && fgNode != null) {
                        try {
                            service.toSnapshotRoot(fgNode)
                        } finally {
                            recycleNode(fgNode)
                        }
                    } else {
                        if (fgNode != null) recycleNode(fgNode)
                        null
                    }
                    val obsPkg = when {
                        fgPkg != null && fgPkg.isNotEmpty() && fgPkg != "android" && fgPkg != "com.android.systemui" -> fgPkg
                        rootInfoFallbackPkg(service) != null -> rootInfoFallbackPkg(service)!!
                        else -> "unknown.foreground"
                    }

                    val metrics = service.resources.displayMetrics
                    val obs = SyncObservation(
                        packageName = obsPkg,
                        root = snap,
                        timestampMs = System.currentTimeMillis(),
                        screenW = metrics.widthPixels,
                        screenH = metrics.heightPixels,
                        iconCaptureAttempted = pendingIconAttempted,
                        iconBatchToken = pendingIconToken,
                        iconResults = pendingIconResults,
                        commandOk = lastCommandOk,
                        activityClassName = lastEventClass,
                    )
                    pendingIconAttempted = false
                    pendingIconToken = 0L
                    pendingIconResults = emptyMap()

                    lastObservedPkg = obs.packageName
                    if (snap != null && obs.packageName == QianjiLauncher.QIANJI_PACKAGE) {
                        lastObservedPage = com.qianjiassistant.app.core.sync.QianjiPageClassifier.classify(obs, metrics.heightPixels).name
                    } else {
                        lastObservedPage = if (snap == null) "NO_ROOT" else "NON_QIANJI"
                    }
                    val cmds = machine.step(obs)
                    publishMachineState()

                    var executedCommands = 0
                    for (cmd in cmds) {
                        if (!machine.isActive) break
                        val label = when (cmd) {
                            is SyncCommand.ClickParentRow -> "ClickParentRow(${cmd.target.l},${cmd.target.t},${cmd.target.r},${cmd.target.b})"
                            is SyncCommand.ClickNode -> "ClickNode(${cmd.target.l},${cmd.target.t},${cmd.target.r},${cmd.target.b},g=${cmd.forceGesture})"
                            else -> cmd.toString()
                        }.take(90)
                        lastCommandOk = try {
                            executeCommand(service, cmd)
                        } catch (t: Throwable) {
                            synchronized(cmdHistory) { cmdHistory.addLast("$label !! ${t.javaClass.simpleName}:${t.message?.take(80)}"); if (cmdHistory.size > 14) cmdHistory.removeFirst() }
                            throw t
                        }
                        executedCommands++
                        synchronized(cmdHistory) { cmdHistory.addLast("$label -> $lastCommandOk"); if (cmdHistory.size > 40) cmdHistory.removeFirst() }
                        publishMachineState()
                        if (!machine.isActive) break
                    }
                    if (machine.state == AutoSyncState.PREVIEW) {
                        onEnteredPreview()
                        break
                    }
                    if (machine.state == AutoSyncState.CANCEL) {
                        machine.resetToIdle()
                        publishMachineState()
                        break
                    }
                    delay(if (executedCommands > 0) 90L else 150L)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (coroutineContext.isActive && machine.isActive) {
                    machine.cancel()
                    machine.resetToIdle()
                    publishMachineState()
                    AutoSyncStopOverlay.dismissSync()
                }
                throw e
            } catch (e: Exception) {
                machine.requestStop()
                publishMachineState()
                onEnteredPreview()
            } finally {
                if (loopJob === coroutineContext[Job]) loopJob = null
                if (!machine.isActive) AutoSyncStopOverlay.dismiss()
            }
        }
        return true
    }

    private fun publishMachineState() {
        val prev = AutoSyncBridge.uiState.value
        val diff = machine.diff ?: prev.diff
        val isPreviewNow = machine.state == AutoSyncState.PREVIEW
        val previewId = if (isPreviewNow) (prev.previewSessionId.takeIf { it != 0L && prev.isPreview } ?: ++previewSessionCounter) else 0L
        val stagedCategories = if (isPreviewNow) machine.stagedCategoriesSnapshot() else emptyList()
        val stagedAccounts = if (isPreviewNow) machine.stagedAccountsSnapshot() else emptyList()
        val stagedBooks = if (isPreviewNow) machine.stagedBooksSnapshot() else emptyList()
        val st = AutoSyncUiState(
            active = machine.isActive,
            stateLabel = machine.state.labelZh,
            billTypeLabel = machine.billType?.label.orEmpty(),
            categoryCount = machine.stagedCategoryCount,
            accountCount = machine.stagedAccountCount,
            currentParent = machine.currentParent,
            totalSteps = machine.totalSteps,
            iconCaptured = machine.iconCaptured,
            partial = machine.partial,
            isPreview = isPreviewNow,
            previewSessionId = previewId,
            diff = diff,
            statusMessage = machine.statusMessage,
            stageShortLabel = machine.overlayStageLabel,
            progressText = machine.overlayProgressText,
            partialFailureDetails = machine.partialFailures,
            stagedCategories = stagedCategories,
            stagedAccounts = stagedAccounts,
            stagedBooks = stagedBooks,
        )
        AutoSyncBridge.update(st)
        writeDebugStateSnapshot()
    }

    private fun writeDebugStateSnapshot() {
        val svc = QianjiAccessibilityService.instance ?: return
        if ((svc.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
        try {
            val st = AutoSyncBridge.uiState.value
            val json = JSONObject()
                .put("active", st.active)
                .put("stateLabel", st.stateLabel)
                .put("stateEnum", machine.state.name)
                .put("categoryCount", st.categoryCount)
                .put("accountCount", st.accountCount)
                .put("totalSteps", st.totalSteps)
                .put("iconCaptured", st.iconCaptured)
                .put("partial", st.partial)
                .put("partialFailures", org.json.JSONArray().apply { st.partialFailureDetails.forEach { put(it) } })
                .put("previewCategorySnapshotCount", st.stagedCategories.size)
                .put("previewAccountSnapshotCount", st.stagedAccounts.size)
                .put("previewOrphanCount", if (st.isPreview) machine.orphanCategoriesSnapshot().size else 0)
                .put("isPreview", st.isPreview)
                .put("statusMessage", st.statusMessage)
                .put("processedKeysCount", machine.processedKeys.size)
                .put("skippedAlreadyExpanded", machine.skippedAlreadyExpandedCount)
                .put("booksStagedCount", machine.stagedBookCount)
                .put("mergedBooksCount", machine.mergedBooks.size)
                .put("defaultBookFromSync", machine.defaultBookFromSync ?: JSONObject.NULL)
                .put("overlayMode", AutoSyncStopOverlay.currentModeName())
                .put("observedPage", lastObservedPage)
                .put("observedPkg", lastObservedPkg)
                .put("cmdHistory", org.json.JSONArray().apply { synchronized(cmdHistory) { cmdHistory.forEach { put(it) } } })
            svc.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
                .edit().putString("debug_sync_state", json.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun onEnteredPreview() {
        AutoSyncStopOverlay.dismiss()
        if (previewNotified) return
        previewNotified = true
        writeDebugStateSnapshot()
        val svc = QianjiAccessibilityService.instance ?: return
        try {
            val intent = svc.packageManager.getLaunchIntentForPackage(svc.packageName)?.apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(Notifier.EXTRA_OPEN_SYNC, true)
            }
            if (intent != null) svc.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private suspend fun executeCommand(service: QianjiAccessibilityService, cmd: SyncCommand): Boolean {
        return when (cmd) {
            is SyncCommand.LaunchQianji -> {
                if (machine.isActive) QianjiLauncher.openApp(service) else false
            }
            is SyncCommand.LaunchMainActivityDirect -> {
                try {
                    val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                        component = android.content.ComponentName(
                            QianjiLauncher.QIANJI_PACKAGE,
                            "com.mutangtech.qianji.ui.main.MainActivity",
                        )
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    service.startActivity(intent)
                    delay(700)
                    true
                } catch (_: Exception) {
                    false
                }
            }
            is SyncCommand.OpenUri -> {
                try {
                    val intent = if (cmd.uri.startsWith("qianji://com.mutangtech.qianji/common/addbill")) {
                        android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                            component = android.content.ComponentName(
                                QianjiLauncher.QIANJI_PACKAGE,
                                "com.mutangtech.qianji.bill.add.AddBillActivity",
                            )
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    } else {
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(cmd.uri)).apply {
                            `package` = QianjiLauncher.QIANJI_PACKAGE
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                    service.startActivity(intent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
            is SyncCommand.OpenCategoryDirectActivity -> {
                val ok = try {
                    val parts = cmd.componentClass
                    val cn = android.content.ComponentName(QianjiLauncher.QIANJI_PACKAGE, parts)
                    val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
                        component = cn
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    service.startActivity(intent)
                    true
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
                delay(350)
                ok
            }
            is SyncCommand.ClickNode -> {
                if (isStillTargetPage(service)) {
                    if (!cmd.forceGesture) {
                        AutoSyncStopOverlay.ensureBarAvoids(service, Rect(cmd.target.l, cmd.target.t, cmd.target.r, cmd.target.b))
                    }
                    if (cmd.forceGesture) tapNodeBoundsOnly(service, cmd.target) else performSafeClick(service, cmd.target)
                } else false
            }
            is SyncCommand.ClickParentRow -> {
                if (isStillTargetPage(service)) performParentRowClick(service, cmd.target) else false
            }
            is SyncCommand.ClickByViewId -> {
                if (isStillTargetPage(service)) performClickByViewId(service, cmd.viewIdSuffix) else false
            }
            is SyncCommand.ClickExactLabel -> {
                if (isStillTargetPage(service)) performClickExactLabel(service, cmd.label, cmd.topBarOnly) else false
            }
            is SyncCommand.ScrollForward -> {
                if (isStillTargetPage(service)) {
                    performScroll(service)
                    delay(380)
                    true
                } else false
            }
            is SyncCommand.ScrollBackward -> {
                if (isStillTargetPage(service)) {
                    val ok = performScrollBackward(service)
                    delay(320)
                    ok
                } else false
            }
            is SyncCommand.PressBack -> {
                if (machine.isActive) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                delay(320)
                true
            }
            is SyncCommand.CaptureIcons -> {
                val results = captureIconsSafely(service, cmd.requests)
                pendingIconResults = results
                pendingIconToken = cmd.batchToken
                pendingIconAttempted = true
                true
            }
            is SyncCommand.EnterPreview -> {
                AutoSyncStopOverlay.dismiss()
                true
            }
            is SyncCommand.CancelSync -> {
                AutoSyncStopOverlay.dismiss()
                true
            }
        }
    }

    private suspend fun captureIconsSafely(service: QianjiAccessibilityService, requests: List<IconCropReq>): Map<String, String> {
        var enteredHidden = false
        try {
            enteredHidden = AutoSyncStopOverlay.enterHiddenForCapture(service)
            writeDebugStateSnapshot()
            if (!machine.isActive) return emptyMap()
            val shot = OcrCapture.takeScreenshotOnce(service, timeoutMs = 4000L)
            if (shot !is CaptureOutcome.Success) return emptyMap()
            val full: Bitmap = shot.fullBitmap
            val targets = requests.map { r ->
                IconTarget(r.itemKey, r.fileName, Rect(r.l, r.t, r.r, r.b))
            }
            return withContext(Dispatchers.IO) {
                try {
                    IconCapture.saveCropsFromBitmap(full, File(service.filesDir, "icons"), targets)
                } finally {
                    if (!full.isRecycled) full.recycle()
                }
            }
        } catch (_: Exception) {
            return emptyMap()
        } finally {
            if (enteredHidden) {
                AutoSyncStopOverlay.exitHiddenForCapture(service, restoreVisible = machine.isActive)
                writeDebugStateSnapshot()
            }
        }
    }

    private data class FoundRoot(val realPkg: String, val isSim: Boolean, val node: AccessibilityNodeInfo)
    private data class ActiveFg(val pkg: String, val isSim: Boolean, val node: AccessibilityNodeInfo?)

    private fun isSimWindow(pkg: String, title: String): Boolean =
        pkg == "com.qianjiassistant.app" && (SimGate.qianjiSimActive || title.contains("SimulatedQianjiSyncActivity"))

    private fun findActiveForegroundRoot(service: QianjiAccessibilityService): ActiveFg? {
        val active = try { service.rootInActiveWindow } catch (_: Exception) { null }
        if (active != null) {
            val pkg = active.packageName?.toString().orEmpty()
            if (pkg.isNotEmpty() && pkg != "com.android.systemui" && pkg != "android") {
                val sim = isSimWindow(pkg, "")
                return ActiveFg(if (sim) QianjiLauncher.QIANJI_PACKAGE else pkg, sim, active)
            }
            recycleNode(active)
        }
        val wins = try { service.windows } catch (_: Exception) { emptyList() }
        var chosen: ActiveFg? = null
        var fallback: ActiveFg? = null
        for (w in wins) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val r = try { w.root } catch (_: Exception) { null } ?: continue
            val pkg = r.packageName?.toString().orEmpty()
            if (pkg.isEmpty() || pkg == "com.android.systemui") {
                recycleNode(r)
                continue
            }
            val title = w.title?.toString().orEmpty()
            val sim = isSimWindow(pkg, title)
            val item = ActiveFg(if (sim) QianjiLauncher.QIANJI_PACKAGE else pkg, sim, r)
            when {
                w.isActive && chosen == null -> chosen = item
                w.isFocused && fallback == null -> fallback = item
                fallback == null -> fallback = item
                else -> recycleNode(r)
            }
            if (w.isActive) break
        }
        val picked = chosen ?: fallback
        return picked ?: try { service.rootInActiveWindow?.let { ActiveFg(it.packageName?.toString().orEmpty(), false, it) } } catch (_: Exception) { null }
    }

    private fun rootInfoFallbackPkg(service: QianjiAccessibilityService): String? {
        val f = findTargetRootWindow(service) ?: return null
        val p = f.realPkg
        recycleNode(f.node)
        return p
    }

    private fun findTargetRootWindow(service: QianjiAccessibilityService): FoundRoot? {
        val fg = findActiveForegroundRoot(service)
        if (fg != null) {
            if (fg.pkg == QianjiLauncher.QIANJI_PACKAGE || fg.isSim) {
                val n = fg.node
                if (n != null) return FoundRoot(fg.pkg, fg.isSim, n)
            } else if (fg.node != null) {
                recycleNode(fg.node)
            }
        }
        return null
    }

    private fun isQianjiForeground(service: QianjiAccessibilityService): Boolean =
        findTargetRootWindow(service)?.also { recycleNode(it.node) } != null

    private fun isStillTargetPage(service: QianjiAccessibilityService): Boolean =
        findTargetRootWindow(service)?.also { recycleNode(it.node) } != null

    private fun safeTapPoint(sh: Int, r: Rect): Pair<Int, Int>? {
        if (r.width() <= 0 || r.height() <= 0) return null
        val cx = (r.left + r.right) / 2
        val cy = (r.top + r.bottom) / 2
        if (cy !in (sh * 0.06).toInt()..(sh * 0.90).toInt()) return null
        return cx to cy
    }

    private suspend fun tapNodeBoundsOnly(service: QianjiAccessibilityService, target: SyncTarget): Boolean {
        // Pure coordinate gesture at target bounds center: never climbs to clickable parent (used for expand arrows).
        val sh = service.resources.displayMetrics.heightPixels
        val r = Rect(target.l, target.t, target.r, target.b)
        AutoSyncStopOverlay.ensureBarAvoids(service, r)
        if (target.cy !in (sh * 0.06).toInt()..(sh * 0.97).toInt()) return false
        val ok = tapGesture(service, target.cx, target.cy)
        delay(260)
        return ok
    }

    private suspend fun performClickByViewId(service: QianjiAccessibilityService, suffix: String): Boolean {
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val node = all.firstOrNull { n ->
                val v = n.viewIdResourceName?.toString().orEmpty()
                n.isVisibleToUser && v.isNotEmpty() && (v == suffix || v.endsWith(":$suffix") || v.endsWith("/$suffix") || v.endsWith("/id/$suffix"))
            } ?: return false
            if (!node.isEnabled) return false
            val r = Rect()
            node.getBoundsInScreen(r)
            AutoSyncStopOverlay.ensureBarAvoids(service, r)
            val ownOk = if (node.isClickable) try { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false } else false
            if (ownOk) { delay(350); return true }
            // If node itself not clickable but is an ImageView action without clickable flag, tap its center directly (do not climb onto unknown row).
            val sh = service.resources.displayMetrics.heightPixels
            val pt = safeTapPoint(sh, r) ?: return false
            val ok = tapGesture(service, pt.first, pt.second)
            delay(350)
            return ok
        } finally {
            for (n in all.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private suspend fun performClickExactLabel(service: QianjiAccessibilityService, label: String, topBarOnly: Boolean): Boolean {
        val sh = service.resources.displayMetrics.heightPixels
        val forbidden = listOf("删除", "编辑", "保存", "新增", "添加", "清空", "重置", "新建")
        if (forbidden.any { label.contains(it) }) return false
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        val parentsAdded = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val candidates = all.filter { n ->
                val t = n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                val r = Rect().also { n.getBoundsInScreen(it) }
                n.isVisibleToUser && (t == label || d == label) && (!topBarOnly || (r.top + r.bottom) / 2 < sh * 0.20) && r.width() > 0
            }
            if (candidates.isEmpty()) return false
            val directClickable = candidates.firstOrNull { it.isClickable }
            if (directClickable != null) {
                val ok = try { directClickable.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false }
                if (ok) return true
            }
            val base = candidates.first()
            var cursor: AccessibilityNodeInfo? = base
            var targetNode: AccessibilityNodeInfo? = null
            var depth = 0
            while (cursor != null && depth < 4) {
                if (cursor.isClickable) { targetNode = cursor; break }
                val parent = try { cursor.parent } catch (_: Exception) { null } ?: break
                parentsAdded.add(parent)
                cursor = parent
                depth++
            }
            if (targetNode != null) {
                val ok = try { targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false }
                if (ok) return true
            }
            val r = Rect().also { base.getBoundsInScreen(it) }
            val pt = safeTapPoint(sh, r) ?: return false
            return tapGesture(service, pt.first, pt.second)
        } finally {
            for (n in parentsAdded) recycleNode(n)
            for (n in all.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private suspend fun performParentRowClick(service: QianjiAccessibilityService, target: SyncTarget): Boolean {
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        val extraParents = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val screenW = service.resources.displayMetrics.widthPixels
            val hasCatList = all.any { n ->
                n.isVisibleToUser && n.viewIdResourceName?.toString()?.endsWith("manage_category_recyclerview") == true
            }
            if (!hasCatList) return false

            fun insideSubRv(n: AccessibilityNodeInfo): Boolean {
                var cur: AccessibilityNodeInfo? = n
                var depth = 0
                while (cur != null && depth < 12) {
                    val vid = try { cur.viewIdResourceName?.toString() } catch (_: Exception) { null }
                    if (vid?.endsWith("category_item_sub_rv") == true) return true
                    val p = try { cur.parent } catch (_: Exception) { null }
                    if (p != null) extraParents.add(p)
                    cur = p
                    depth++
                }
                return false
            }

            val candidates = all.filter { n ->
                if (!n.isVisibleToUser || insideSubRv(n)) return@filter false
                val r = Rect()
                n.getBoundsInScreen(r)
                r.width() >= screenW * 0.55f && kotlin.math.abs(r.top - target.t) <= 45 && kotlin.math.abs(r.bottom - target.b) <= 45
            }.sortedBy { n ->
                val r = Rect().also { n.getBoundsInScreen(it) }
                kotlin.math.abs(r.top - target.t) + kotlin.math.abs(r.bottom - target.b)
            }

            val rowNode = candidates.firstOrNull()
            if (rowNode == null) return false
            var clickNode: AccessibilityNodeInfo? = if (rowNode.isClickable) rowNode else null
            var cursor: AccessibilityNodeInfo? = rowNode
            var depth = 0
            while (clickNode == null && cursor != null && depth < 4) {
                val p = try { cursor.parent } catch (_: Exception) { null } ?: break
                extraParents.add(p)
                val vid = try { p.viewIdResourceName?.toString().orEmpty() } catch (_: Exception) { "" }
                if (vid.endsWith("manage_category_recyclerview")) break
                val pr = Rect().also { p.getBoundsInScreen(it) }
                if (p.isClickable && pr.width() >= screenW * 0.55f && !insideSubRv(p)) clickNode = p
                cursor = p
                depth++
            }
            val cn = clickNode ?: return false
            val ok = try { cn.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false }
            delay(80)
            return ok
        } finally {
            for (n in all.distinct()) recycleNode(n)
            for (n in extraParents.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private suspend fun performSafeClick(service: QianjiAccessibilityService, target: SyncTarget): Boolean {
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        val parentsAdded = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val match = (if (target.viewId.isNotEmpty()) {
                all.firstOrNull { n -> n.viewIdResourceName?.toString() == target.viewId }
            } else null) ?: all.firstOrNull { n ->
                val r = Rect()
                n.getBoundsInScreen(r)
                val label = n.text?.toString()?.trim().orEmpty().ifBlank { n.contentDescription?.toString()?.trim().orEmpty() }
                labelMatches(label, target.label) && kotlin.math.abs((r.left + r.right) / 2 - target.cx) <= 90 &&
                    kotlin.math.abs((r.top + r.bottom) / 2 - target.cy) <= 80
            } ?: all.firstOrNull { n ->
                val r = Rect()
                n.getBoundsInScreen(r)
                r.contains(target.cx, target.cy)
            } ?: return false

            var clickableNode: AccessibilityNodeInfo? = match
            var cursor: AccessibilityNodeInfo? = match
            var depth = 0
            while (cursor != null && depth < 4) {
                if (cursor.isClickable) {
                    clickableNode = cursor
                    break
                }
                val parent = try { cursor.parent } catch (_: Exception) { null } ?: break
                parentsAdded.add(parent)
                cursor = parent
                depth++
            }

            val cn = clickableNode
            val ownText = (cn?.text?.toString() ?: "") + " " + (cn?.contentDescription?.toString() ?: "")
            val forbidden = listOf("删除", "编辑", "保存", "新增", "添加", "清空", "重置", "新建")
            if (forbidden.any { it in ownText } && target.label !in setOf("分类管理", "资产管理", "我的", "支出", "收入")) {
                return false
            }

            if (cn != null) {
                val r = Rect()
                cn.getBoundsInScreen(r)
                val ok = try { cn.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false }
                if (ok) return true
                val pt = safeTapPoint(service.resources.displayMetrics.heightPixels, r)
                if (pt != null) return tapGesture(service, pt.first, pt.second)
            }
            return false
        } finally {
            for (n in parentsAdded) recycleNode(n)
            for (n in all.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private fun labelMatches(nodeLabel: String, targetLabel: String): Boolean {
        if (targetLabel.isEmpty()) return nodeLabel.isEmpty()
        return nodeLabel == targetLabel
    }

    private suspend fun performScroll(service: QianjiAccessibilityService): Boolean {
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val catRv = all.firstOrNull { n ->
                n.isVisibleToUser && n.viewIdResourceName?.toString()?.endsWith("manage_category_recyclerview") == true
            }
            if (catRv != null) {
                val ok = try { catRv.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) } catch (_: Exception) { false }
                if (ok) return true
            }
            val scrollables = all.filter { n ->
                val r = Rect()
                val vid = n.viewIdResourceName?.toString().orEmpty()
                n.isVisibleToUser && n.isScrollable && r.height() > 400 && !vid.endsWith("category_item_sub_rv") &&
                    (n.className?.toString()?.contains("RecyclerView") == true || vid.contains("recyclerview", true))
            }
            for (s in scrollables) {
                if (try { s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) } catch (_: Exception) { false }) return true
            }
            val metrics = service.resources.displayMetrics
            val cx = (metrics.widthPixels * 0.42f).toInt()
            val startY = (metrics.heightPixels * 0.72f).toInt()
            val endY = (metrics.heightPixels * 0.36f).toInt()
            return swipeGesture(service, cx, startY, cx, endY, 360L)
        } finally {
            for (n in all.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private suspend fun performScrollBackward(service: QianjiAccessibilityService): Boolean {
        val pair = findTargetRootWindow(service) ?: return false
        val root = pair.node
        val all = ArrayList<AccessibilityNodeInfo>()
        try {
            collectNodes(root, all, intArrayOf(0), 0)
            val catRv = all.firstOrNull { n ->
                n.isVisibleToUser && n.viewIdResourceName?.toString()?.endsWith("manage_category_recyclerview") == true
            }
            if (catRv != null) {
                return try { catRv.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) } catch (_: Exception) { false }
            }
            val scrollables = all.filter { n ->
                val r = Rect()
                val vid = n.viewIdResourceName?.toString().orEmpty()
                n.isVisibleToUser && n.isScrollable && r.height() > 400 && !vid.endsWith("category_item_sub_rv") &&
                    (n.className?.toString()?.contains("RecyclerView") == true || vid.contains("recyclerview", true))
            }
            for (s in scrollables) {
                if (try { s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) } catch (_: Exception) { false }) return true
            }
            val metrics = service.resources.displayMetrics
            val cx = (metrics.widthPixels * 0.42f).toInt()
            val startY = (metrics.heightPixels * 0.36f).toInt()
            val endY = (metrics.heightPixels * 0.72f).toInt()
            return swipeGesture(service, cx, startY, cx, endY, 360L)
        } finally {
            for (n in all.distinct()) recycleNode(n)
            recycleNode(root)
        }
    }

    private suspend fun tapGesture(service: AccessibilityService, x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 130L)
        return runGestureAwait(service, GestureDescription.Builder().addStroke(stroke).build())
    }

    private suspend fun swipeGesture(service: AccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return runGestureAwait(service, GestureDescription.Builder().addStroke(stroke).build())
    }

    private suspend fun runGestureAwait(service: AccessibilityService, gesture: GestureDescription): Boolean {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            kotlinx.coroutines.withTimeoutOrNull(1500L) {
                kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
                    val cb = object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resumeWith(kotlin.Result.success(true))
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resumeWith(kotlin.Result.success(false))
                        }
                    }
                    val started = try {
                        service.dispatchGesture(gesture, cb, null)
                    } catch (_: Exception) {
                        false
                    }
                    if (!started && cont.isActive) {
                        cont.resume(false) {}
                    }
                    cont.invokeOnCancellation { }
                }
            } ?: false
        }
    }

    private fun collectNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, count: IntArray, depth: Int) {
        if (depth > 24 || count[0] > 1200) return
        count[0]++
        out.add(node)
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            collectNodes(child, out, count, depth + 1)
        }
    }

    private fun recycleNode(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            @Suppress("DEPRECATION")
            node.recycle()
        } catch (_: Exception) {
        }
    }
}
