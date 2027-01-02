package com.qianjiassistant.app.service

import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillSessionTracker
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.Dedup
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.PageRecognition
import com.qianjiassistant.app.core.PaymentPageClassifier
import com.qianjiassistant.app.core.PaymentPageType
import com.qianjiassistant.app.core.PaymentRecognitionEngine
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.RowCandidateContext
import com.qianjiassistant.app.core.RowCandidateParser
import com.qianjiassistant.app.core.RuleMatcher
import com.qianjiassistant.app.core.toDraft
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.QianjiLauncher
import java.util.UUID

class QianjiAccessibilityService : AccessibilityService() {
    val serviceScope: kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
    )
    private val leftDetailWindows = HashSet<String>()
    private val payMainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val payExecutor = java.util.concurrent.Executors.newFixedThreadPool(4) { r ->
        Thread(r, "pay-recog-pool").apply { isDaemon = true }
    }
    private val payDebugIoExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "pay-debug-io").apply { isDaemon = true }
    }
    private val watchdogRunnables = HashMap<Long, Runnable>()
    private val payScheduler = com.qianjiassistant.app.core.WindowMergeScheduler(
        firstDelayMs = 50L, contentDelayMs = 60L, retryIntervalMs = 120L, retryBudgetMs = 1_200L,
    )
    private val windowTimerRunnables = HashMap<String, Runnable>()
    private val windowTimerIsRetry = HashMap<String, Boolean>()
    private val windowTimerIsStateChange = HashMap<String, Boolean>()
    private val windowTriggerAtMs = HashMap<String, Long>()
    private val windowLastIsScroll = HashMap<String, Boolean>()
    private val windowDropRetryAt = HashMap<String, Long>()
    private var activePayTimingForProcess: PayPassTiming? = null
    private val recogTimingLock = Any()

    private val wechatLauncherGate = com.qianjiassistant.app.core.wechat.WechatLauncherGate()
    @Volatile private var lastWechatLabeledCount: Int = -1
    @Volatile private var lastWechatTotalNodes: Int = -1
    @Volatile private var lastWechatWindowDiag: String = ""
    @Volatile private var lastWechatViaOcr: Boolean = false
    @Volatile private var lastWechatOcrSpanCount: Int = 0
    @Volatile private var lastWechatOcrDurationMs: Long = 0L
    @Volatile private var lastWechatEmptyOcrAtMs: Long = 0L
    private val wechatEmptyOcrRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var wechatParseGen: Long = 0L
    private var wechatParseJob: kotlinx.coroutines.Job? = null
    private val wechatDedupGuard = com.qianjiassistant.app.core.wechat.WechatDedupGuard()

    private class PayPassTiming(
        val eventAtMs: Long,
        val dispatchAtMs: Long,
        var snapshotMs: Long = 0L,
        var analyzeMs: Long = 0L,
        var bgDoneAtMs: Long = 0L,
        var mainReceiveAtMs: Long = 0L,
        var processStartAtMs: Long = 0L,
        var recordMs: Long = 0L,
        var showCallAtMs: Long = 0L,
        var passToken: Long = 0L,
    )
    @Volatile private var lastWeChatMissedEvent: android.view.accessibility.AccessibilityEvent? = null
    @Volatile private var lastWeChatActivityClass: String? = null
    @Volatile private var wechatWindowChangedAtMs: Long = 0L
    private val billSessionTracker = BillSessionTracker()
    private val closedPageSuppression = com.qianjiassistant.app.core.ClosedPageSuppression()
    private val candidatesBySource = HashMap<String, RowCandidateContext>()
    private val lastRejectPromptAt = HashMap<String, Long>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        runningState.value = true
        val info = serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        info.eventTypes = info.eventTypes or android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED
        serviceInfo = info
        LocalStore.get(this).onLocalRecordsRemoved = { billSessionTracker.clearAllSessions() }
        serviceScope.launch {
            kotlinx.coroutines.delay(700L)
            scanForegroundShoppingNow()
        }
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val s = LocalStore.get(this@QianjiAccessibilityService)
                com.qianjiassistant.app.ui.prewarmCategoryIconsCache(applicationContext, s.categories.value)
            } catch (_: Exception) {
            }
        }
    }

    private fun scanForegroundShoppingNow() {
        try {
            if (AutoSyncController.isRunning()) return
            val store = LocalStore.get(this)
            val st = store.settings.value
            if (!st.serviceEnabled) return
            val isSim = SimGate.virtualPackage != null
            val fgPkg = if (isSim) SimGate.virtualPackage else currentForegroundAppPackage()
            val platform = fgPkg?.let { com.qianjiassistant.app.core.shopping.platformForPackage(it) } ?: return
            if (!com.qianjiassistant.app.core.shopping.isShoppingEnabled(platform, st)) return
            val activeWinId = try {
                val r = rootInActiveWindow
                if (r != null) { val wid = r.windowId; recycleQuietly(r); wid } else -1
            } catch (_: Exception) { -1 }
            handleShoppingWindow(platform, if (isSim) applicationContext.packageName else platform.pkg, isSim, activeWinId, store)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            LocalStore.get(this).flushRecordsBlocking(600L)
        } catch (_: Exception) {
        }
        windowTimerRunnables.values.forEach { payMainHandler.removeCallbacks(it) }
        windowTimerRunnables.clear()
        payScheduler.clearAll()
        watchdogRunnables.values.forEach { payMainHandler.removeCallbacks(it) }
        watchdogRunnables.clear()
        payExecutor.shutdownNow()
        payDebugIoExecutor.shutdownNow()
        OcrCoordinator.cancel(serviceScope)
        serviceScope.cancel()
        if (instance === this) {
            AutoSyncController.onServiceDestroy()
            instance = null
            runningState.value = false
        }
        ConfirmOverlayManager.dismiss()
        OcrFallbackPrompt.dismiss()
        WeChatAssistPill.dismiss()
        ShoppingNotePrompt.dismiss()
        synchronized(shoppingParseJobs) {
            shoppingParseJobs.values.forEach { it.cancel() }
            shoppingParseJobs.clear()
            shoppingTimerJobs.values.forEach { it.cancel() }
            shoppingTimerJobs.clear()
            shoppingMergeCoordinator.clearAll()
        }
        OverlayVisibilityGuard.clearRegistry()
        LocalStore.get(this).onLocalRecordsRemoved = null
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
            runningState.value = false
        }
        return super.onUnbind(intent)
    }

    override fun onRebind(intent: android.content.Intent?) {
        super.onRebind(intent)
        instance = this
        runningState.value = true
        serviceScope.launch {
            kotlinx.coroutines.delay(700L)
            scanForegroundShoppingNow()
        }
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val packageName = event.packageName?.toString() ?: return
        AutoSyncController.onForegroundPackage(
            packageName,
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) event.className?.toString() else null,
        )
        if (packageName == "com.tencent.mm" && event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.className?.toString()?.takeIf { it.isNotBlank() }?.let { lastWeChatActivityClass = it }
            // 仅记录最近窗口 className 供 debug 观测；微信 Fragment 常盖在 LauncherUI 上，绝不按 className 硬锁事件。
            wechatLauncherGate.onWindowStateChanged(packageName, event.className?.toString().orEmpty())
        }

        val isSystemPkg = packageName == "com.android.systemui" || packageName == "android" ||
            packageName.contains("inputmethod", ignoreCase = true) || packageName.contains("sogou", ignoreCase = true)

        if (packageName != "com.tencent.mm" && packageName != applicationContext.packageName && !isSystemPkg &&
            event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            wechatParseJob?.cancel()
        }

        if (!isSystemPkg && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            packageName != "com.mutangtech.qianji" &&
            com.qianjiassistant.app.core.shopping.platformForPackage(packageName) == null
        ) {
            if (packageName != applicationContext.packageName || SimGate.virtualPackage != null) {
                shoppingObservationAccumulator.clearAll()
            }
            onExitedShoppingAppsCleanup()
        }

        if (packageName != "com.tencent.mm" && packageName != applicationContext.packageName &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !isSystemPkg
        ) {
            // Only real foreground app switches dismiss WeChat OCR overlays; system shade/IME do not.
            OcrCoordinator.onLeftWeChat()
        }

        val store = LocalStore.get(this)
        val settings = store.settings.value
        val isSelfSimulation = packageName == applicationContext.packageName
        if (isSelfSimulation && SimGate.virtualPackage == null) return
        if (AutoSyncController.isRunning()) return
        if (!settings.serviceEnabled) return

        val parsePackage: String = (if (isSelfSimulation) SimGate.virtualPackage else packageName) ?: return
        val shoppingPlatform = com.qianjiassistant.app.core.shopping.platformForPackage(parsePackage)
        val enabled = when (parsePackage) {
            "com.tencent.mm" -> settings.enableWechat
            "com.eg.android.AlipayGphone" -> settings.enableAlipay
            else -> shoppingPlatform?.let { com.qianjiassistant.app.core.shopping.isShoppingEnabled(it, settings) } == true
        }
        if (!enabled) return
        if (parsePackage != "com.tencent.mm" && parsePackage != "com.eg.android.AlipayGphone" && shoppingPlatform == null) return
        val source = shoppingPlatform?.sourceLabel ?: if (parsePackage == "com.eg.android.AlipayGphone") "支付宝" else "微信"
        val windowId = event.windowId.takeIf { it >= 0 } ?: -1
        val isAppWindow = windows.firstOrNull { it.id == event.windowId }?.let {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        } ?: true

        // System status bar / notification shade / IME / non-app overlays never clear sessions or trigger parsing.
        if (billSessionTracker.isSystemOverlayEvent(packageName, isAppWindow) || isSystemPkg) {
            billSessionTracker.onSystemOverlayEvent()
            return
        }

        val clsForPay = event.className?.toString().orEmpty()
        val isImeOrKeyWindow = packageName.contains("securityinput", ignoreCase = true) ||
            packageName.contains("inputmethod", ignoreCase = true) || packageName.contains("sogou", ignoreCase = true) ||
            clsForPay.contains("InputMethod", ignoreCase = true) || clsForPay.contains("SecurityInput", ignoreCase = true)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isAppWindow && !isImeOrKeyWindow &&
            packageName != "com.tencent.mm" && packageName != "com.eg.android.AlipayGphone" &&
            packageName != applicationContext.packageName && packageName != "com.mutangtech.qianji"
        ) {
            cancelAllPayWindowWork()
        }

        if (shoppingPlatform != null) {
            synchronized(shoppingEventSeq) {
                shoppingEventSeq[shoppingPlatform.pkg] = (shoppingEventSeq[shoppingPlatform.pkg] ?: 0L) + 1L
            }
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                synchronized(shoppingWindowStateSeq) {
                    val prevWid = lastShoppingWindowIds[shoppingPlatform.pkg]
                    if (prevWid == null || prevWid != windowId) {
                        lastShoppingWindowIds[shoppingPlatform.pkg] = windowId
                        shoppingWindowStateSeq[shoppingPlatform.pkg] = (shoppingWindowStateSeq[shoppingPlatform.pkg] ?: 0L) + 1L
                    }
                }
            }
            handleShoppingWindow(
                shoppingPlatform, parsePackage, isSelfSimulation, windowId, store,
                isWindowStateChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            )
            return
        }

        if (parsePackage == "com.tencent.mm") {
            scheduleWechatNodeParse(parsePackage, isSelfSimulation, windowId, store)
            return
        }

        val now = System.currentTimeMillis()
        lastWeChatMissedEvent = event

        // Candidate row click capture (from bill list only). Never throttled by content-change throttle.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            captureCandidateIfOnList(source, parsePackage, event, windowId, now)
            return
        }

        val key = windowKey(source, windowId)
        windowLastIsScroll[key] = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        val isWindowStateChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val delayMs = payScheduler.onEvent(key, isWindowStateChanged, now)
        if (delayMs != null) {
            schedulePayWindowTimer(key, source, parsePackage, isSelfSimulation, windowId, delayMs, now, isRetry = false, isStateChange = isWindowStateChanged)
        }
    }

    private fun windowKey(source: String, windowId: Int): String = "$source|$windowId"

    private fun schedulePayWindowTimer(
        key: String,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        delayMs: Long,
        triggerAtMs: Long,
        isRetry: Boolean,
        isStateChange: Boolean,
    ) {
        windowTimerRunnables.remove(key)?.let { payMainHandler.removeCallbacks(it) }
        if (!isRetry && !windowTriggerAtMs.containsKey(key)) windowTriggerAtMs[key] = triggerAtMs
        windowTimerIsRetry[key] = isRetry
        windowTimerIsStateChange[key] = isStateChange
        val r = Runnable {
            windowTimerRunnables.remove(key)
            val ticket = payScheduler.onTimerFired(key, System.currentTimeMillis()) ?: return@Runnable
            val retry = windowTimerIsRetry[key] ?: false
            val stChg = windowTimerIsStateChange[key] ?: false
            val isScroll = if (retry || stChg) false else (windowLastIsScroll[key] ?: false)
            val trigAt = windowTriggerAtMs.remove(key) ?: System.currentTimeMillis()
            try {
                submitPaySnapshotPass(ticket, source, parsePackage, isSelfSimulation, windowId, isScroll, !retry && stChg, trigAt)
            } catch (_: Exception) {
                payScheduler.ensureRunningCleared(ticket.key, ticket.passToken)
                handlePayPassDroppedOnMain(ticket.key, source, parsePackage, isSelfSimulation, windowId, ticket.passToken)
            }
        }
        windowTimerRunnables[key] = r
        payMainHandler.postDelayed(r, delayMs)
    }

    private fun cancelPayTimerRunnable(key: String) {
        windowTimerRunnables.remove(key)?.let { payMainHandler.removeCallbacks(it) }
        windowTimerIsRetry.remove(key)
        windowTimerIsStateChange.remove(key)
        windowTriggerAtMs.remove(key)
    }

    private fun cancelAllPayWindowWork() {
        windowTimerRunnables.values.forEach { payMainHandler.removeCallbacks(it) }
        windowTimerRunnables.clear()
        windowTimerIsRetry.clear()
        windowTimerIsStateChange.clear()
        windowTriggerAtMs.clear()
        windowDropRetryAt.clear()
        payScheduler.clearAll()
    }

    private fun isPayTargetInForeground(parsePackage: String, isSelfSimulation: Boolean): Boolean {
        val fg = currentForegroundAppPackage()
        if (fg != null) {
            if (fg == parsePackage) return true
            if (isSelfSimulation && fg == applicationContext.packageName && SimGate.virtualPackage == parsePackage) return true
            if (fg != applicationContext.packageName) return false
        }
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive) continue
            val r = w.root ?: continue
            try {
                val p = r.packageName?.toString()
                if (p == parsePackage || (isSelfSimulation && p == applicationContext.packageName && SimGate.virtualPackage == parsePackage)) return true
            } finally {
                recycleQuietly(r)
            }
        }
        return false
    }

    private fun isPayWindowStillPresent(windowId: Int, expectedRootPkg: String): Boolean {
        if (windowId < 0) return true
        for (w in windows) {
            if (w.id == windowId && w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) return true
        }
        return false
    }

    private fun findWindowRootForPass(expectedRootPkg: String, windowId: Int): AccessibilityNodeInfo? {
        if (windowId >= 0) {
            for (w in windows) {
                if (w.id == windowId && w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val r = w.root
                    if (r != null && r.packageName?.toString() == expectedRootPkg) return r
                    if (r != null) recycleQuietly(r)
                }
            }
        }
        return findApplicationRoot(expectedRootPkg)
    }

    private fun cancelPayWatchdog(passToken: Long) {
        watchdogRunnables.remove(passToken)?.let { payMainHandler.removeCallbacks(it) }
    }

    private fun schedulePayWatchdog(
        ticket: com.qianjiassistant.app.core.WindowMergeScheduler.PassTicket,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
    ) {
        val r = Runnable {
            watchdogRunnables.remove(ticket.passToken)
            val reset = payScheduler.onWatchdogTimeout(ticket.key, ticket.passToken, System.currentTimeMillis(), 3_500L)
            if (reset) {
                writePayLastState("watchdog_running_reset", passOk = false, running = false, runningResetByWatchdog = true)
                handlePayPassDroppedOnMain(ticket.key, source, parsePackage, isSelfSimulation, windowId, ticket.passToken, allowThrottledRetry = false)
                val now = System.currentTimeMillis()
                val delay = payScheduler.scheduleVerificationPassIfIdle(ticket.key, 120L, now)
                if (delay != null && isPayTargetInForeground(parsePackage, isSelfSimulation)) {
                    schedulePayWindowTimer(ticket.key, source, parsePackage, isSelfSimulation, -1, delay, now, isRetry = false, isStateChange = false)
                }
            }
        }
        watchdogRunnables[ticket.passToken] = r
        payMainHandler.postDelayed(r, 3_600L)
    }

    private fun submitPaySnapshotPass(
        ticket: com.qianjiassistant.app.core.WindowMergeScheduler.PassTicket,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        isScrollEvent: Boolean,
        isWindowStateChanged: Boolean,
        eventAtMs: Long,
    ) {
        if (AutoSyncController.isRunning()) {
            payScheduler.onPassDropped(ticket.key, ticket.passToken)
            writePayLastState("skip_autosync_submit", autoSync = true, running = payScheduler.peekState(ticket.key)?.running == true)
            return
        }
        val timing = PayPassTiming(eventAtMs = eventAtMs, dispatchAtMs = System.currentTimeMillis(), passToken = ticket.passToken)
        val candidateSnapshot = candidatesBySource[source]
        val store = LocalStore.get(this)
        val expectedRootPkg = if (isSelfSimulation) applicationContext.packageName else parsePackage
        schedulePayWatchdog(ticket, source, parsePackage, isSelfSimulation, windowId)
        writePayLastState("pass_submitted", running = true)
        val onDropFromBg: (String) -> Unit = { dropCode ->
            payMainHandler.post {
                cancelPayWatchdog(ticket.passToken)
                payScheduler.onPassDropped(ticket.key, ticket.passToken)
                writePayLastState(dropCode, passOk = false, running = payScheduler.peekState(ticket.key)?.running == true)
            }
        }
        try {
            payExecutor.execute {
                try {
                    if (AutoSyncController.isRunning()) {
                        onDropFromBg("drop_bg_autosync")
                        return@execute
                    }
                    if (!payScheduler.isCurrentGeneration(ticket.key, ticket.generation)) {
                        onDropFromBg("drop_bg_stale_gen_before_ipc")
                        return@execute
                    }
                    val root = findWindowRootForPass(expectedRootPkg, windowId)
                    if (root == null || root.packageName?.toString() != expectedRootPkg) {
                        if (root != null) recycleQuietly(root)
                        onDropFromBg("drop_bg_root_missing")
                        return@execute
                    }
                    val snapStart = System.currentTimeMillis()
                    val snapshot = try {
                        root.toSnapshot(0, intArrayOf(0))
                    } finally {
                        recycleQuietly(root)
                    }
                    timing.snapshotMs = System.currentTimeMillis() - snapStart
                    if (snapshot == null || AutoSyncController.isRunning() ||
                        !payScheduler.isCurrentGeneration(ticket.key, ticket.generation)
                    ) {
                        onDropFromBg("drop_bg_after_snapshot")
                        return@execute
                    }
                    val analyzeStart = System.currentTimeMillis()
                    val outcome = PaymentRecognitionEngine.analyze(
                        source = source,
                        root = snapshot,
                        eventTimeMillis = System.currentTimeMillis(),
                        isScrollEvent = isScrollEvent,
                        candidate = candidateSnapshot,
                    )
                    timing.analyzeMs = System.currentTimeMillis() - analyzeStart
                    timing.bgDoneAtMs = System.currentTimeMillis()
                    payMainHandler.post {
                        cancelPayWatchdog(ticket.passToken)
                        timing.mainReceiveAtMs = System.currentTimeMillis()
                        val targetFg = isPayTargetInForeground(parsePackage, isSelfSimulation)
                        val winExists = isPayWindowStillPresent(windowId, expectedRootPkg)
                        val curGenMatches = payScheduler.isCurrentGeneration(ticket.key, ticket.generation)
                        val curWsSeqMatches = payScheduler.currentWindowStateSeq(ticket.key) == ticket.windowStateSeq
                        val relax = outcome is PageRecognition.Parsed
                        val passOk = com.qianjiassistant.app.core.PayPassGate.shouldDeliver(
                            expectedGeneration = ticket.generation,
                            currentGeneration = if (curGenMatches) ticket.generation else Long.MIN_VALUE,
                            expectedWindowStateSeq = ticket.windowStateSeq,
                            currentWindowStateSeq = payScheduler.currentWindowStateSeq(ticket.key),
                            targetPackageInForeground = targetFg,
                            windowStillExists = winExists,
                            relaxForParsed = relax,
                        ) && !AutoSyncController.isRunning()
                        if (!passOk) {
                            writePayLastState(
                                "drop_delivery", outcomeTag = outcome.javaClass.simpleName,
                                passOk = false,
                                failGen = !curGenMatches && !relax, failWinSeq = !curWsSeqMatches && !relax,
                                failFg = !targetFg, failWinExists = !winExists,
                                autoSync = AutoSyncController.isRunning(),
                                running = payScheduler.peekState(ticket.key)?.running == true,
                            )
                            handlePayPassDroppedOnMain(ticket.key, source, parsePackage, isSelfSimulation, windowId, ticket.passToken, allowThrottledRetry = true)
                            return@post
                        }
                        timing.processStartAtMs = System.currentTimeMillis()
                        activePayTimingForProcess = timing
                        var processThrew = false
                        try {
                            processRecognitionOutcome(
                                outcome, source, parsePackage, isSelfSimulation, windowId,
                                isWindowStateChanged, store, store.settings.value,
                                snapshot.hashCode(), snapshot, isScrollEvent,
                            )
                        } catch (t: Throwable) {
                            processThrew = true
                            writePayLastState("process_error", outcomeTag = outcome.javaClass.simpleName, passOk = true, running = payScheduler.peekState(ticket.key)?.running == true)
                        } finally {
                            payScheduler.ensureRunningCleared(ticket.key, ticket.passToken)
                            activePayTimingForProcess = null
                        }
                        if (!processThrew) {
                            writePayLastState(
                                "delivered", outcomeTag = outcome.javaClass.simpleName, passOk = true,
                                reason = (outcome as? PageRecognition.Rejected)?.reason.orEmpty(),
                                running = payScheduler.peekState(ticket.key)?.running == true,
                            )
                            if (timing.showCallAtMs == 0L && outcome !is PageRecognition.Rejected) {
                                recordRecogTiming(timing, -1L)
                            }
                        }
                    }
                } catch (ce: java.util.concurrent.CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    onDropFromBg("drop_bg_exception")
                }
            }
        } catch (_: Exception) {
            cancelPayWatchdog(ticket.passToken)
            payScheduler.ensureRunningCleared(ticket.key, ticket.passToken)
            writePayLastState("pool_reject_running_cleared", passOk = false, running = payScheduler.peekState(ticket.key)?.running == true)
        }
    }

    private fun writePayLastState(
        code: String,
        outcomeTag: String = "",
        passOk: Boolean? = null,
        failGen: Boolean = false,
        failWinSeq: Boolean = false,
        failFg: Boolean = false,
        failWinExists: Boolean = false,
        autoSync: Boolean = false,
        running: Boolean = false,
        reason: String = "",
        runningResetByWatchdog: Boolean = false,
    ) {
        try {
            val json = org.json.JSONObject()
                .put("time", System.currentTimeMillis())
                .put("code", code)
                .put("outcome", outcomeTag)
                .put("passOk", passOk ?: org.json.JSONObject.NULL)
                .put("failGen", failGen)
                .put("failWinSeq", failWinSeq)
                .put("failFg", failFg)
                .put("failWinExists", failWinExists)
                .put("autoSync", autoSync)
                .put("running", running)
                .put("reason", reason.take(40))
                .put("runningResetByWatchdog", runningResetByWatchdog)
            val str = json.toString()
            val prefs = applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
            payDebugIoExecutor.execute {
                try {
                    prefs.edit().putString("debug_pay_last_state", str).commit()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun handlePayPassDroppedOnMain(
        key: String,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        passToken: Long = 0L,
        allowThrottledRetry: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        val needDirtyFollowUp = payScheduler.onPassDropped(key, passToken)
        if (!allowThrottledRetry || !isPayTargetInForeground(parsePackage, isSelfSimulation)) return
        val lastRetry = windowDropRetryAt[key] ?: 0L
        if (needDirtyFollowUp || now - lastRetry >= 450L) {
            val delay = payScheduler.scheduleVerificationPassIfIdle(key, 140L, now) ?: return
            windowDropRetryAt[key] = now
            schedulePayWindowTimer(key, source, parsePackage, isSelfSimulation, -1, delay, now, isRetry = false, isStateChange = false)
        }
    }

    private fun handleRejectedInScheduler(
        key: String,
        outcome: PageRecognition.Rejected,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        store: LocalStore,
    ) {
        val now = System.currentTimeMillis()
        val decision = payScheduler.onRejectedOutcome(key, now)
        val retryMs = decision.retryDelayMs
        when {
            retryMs != null -> schedulePayWindowTimer(key, source, parsePackage, isSelfSimulation, windowId, retryMs, now, isRetry = true, isStateChange = false)
            decision.shouldPrompt -> showRejectedPromptOnce(outcome, source, windowId, store)
        }
    }

    private fun recordRecogTiming(timing: PayPassTiming, overlayPostToFirstDrawMs: Long) {
        try {
            val now = System.currentTimeMillis()
            val obj = org.json.JSONObject()
                .put("tEventToDispatchMs", (timing.dispatchAtMs - timing.eventAtMs).coerceAtLeast(0L))
                .put("snapshotMs", timing.snapshotMs)
                .put("analyzeMs", timing.analyzeMs)
                .put("backToMainWaitMs", (timing.mainReceiveAtMs - timing.bgDoneAtMs).coerceAtLeast(0L))
                .put("outcomeToShowMs", if (timing.showCallAtMs > 0L) (timing.showCallAtMs - timing.processStartAtMs).coerceAtLeast(0L) else -1L)
                .put("recordMs", timing.recordMs)
                .put("overlayPostToFirstDrawMs", overlayPostToFirstDrawMs)
                .put("totalMs", if (overlayPostToFirstDrawMs >= 0L) (now - timing.eventAtMs).coerceAtLeast(0L) else (timing.mainReceiveAtMs - timing.eventAtMs).coerceAtLeast(0L))
                .put("path", "node")
            val prefs = applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
            val arrStr = synchronized(recogTimingLock) {
                val prevRaw = prefs.getString("debug_recog_timings", "[]") ?: "[]"
                val prev = try { org.json.JSONArray(prevRaw) } catch (_: Exception) { org.json.JSONArray() }
                val a = org.json.JSONArray()
                val start = (prev.length() - 9).coerceAtLeast(0)
                for (i in start until prev.length()) a.put(prev.optJSONObject(i) ?: continue)
                a.put(obj)
                a.toString()
            }
            payDebugIoExecutor.execute {
                try {
                    prefs.edit().putString("debug_recog_timings", arrStr).commit()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showMeasuredPaymentOverlay(record: BillRecord, source: String, windowId: Int, store: LocalStore) {
        val timing = activePayTimingForProcess
        if (timing != null) timing.showCallAtMs = System.currentTimeMillis()
        ConfirmOverlayManager.show(
            this, record.id,
            onClosedByUser = { recordClosedHold(source, windowId, record, store) },
            onIgnored = { billSessionTracker.markIgnored(source, windowId) },
            onFirstDrawMs = if (timing != null) ({ overlayMs -> recordRecogTiming(timing, overlayMs) }) else null,
        )
    }

    private fun showRejectedPromptOnce(
        outcome: PageRecognition.Rejected,
        source: String,
        windowId: Int,
        store: LocalStore,
    ) {
        candidatesBySource.remove(source)
        val rejectKey = "$source|$windowId|" + outcome.reason.take(8)
        val last = lastRejectPromptAt[rejectKey] ?: 0L
        val now = System.currentTimeMillis()
        if (now - last > 30_000L) {
            lastRejectPromptAt[rejectKey] = now
            val preM = outcome.prefillMerchant
            val preA = outcome.prefillAmountCents
            OcrFallbackPrompt.show(
                service = this,
                reasonSummary = outcome.reason + "。可点下方按钮手动核对录入，不会自动建单或扣款。",
                primaryText = "手动确认",
                onRetryCapture = {
                    OcrFallbackPrompt.dismiss()
                    ConfirmOverlayManager.showManual(this, source, preM, preA)
                },
                onManual = {
                    OcrFallbackPrompt.dismiss()
                    ConfirmOverlayManager.showManual(this, source, preM, preA)
                },
            )
        }
    }

    private fun cancelRejectJob(key: String, suppressMoreUntilWindowChange: Boolean = false) {
        payScheduler.onTerminalOutcome(key, suppressMoreUntilWindowChange)
        cancelPayTimerRunnable(key)
    }

    private fun recordClosedHold(source: String, windowId: Int, record: BillRecord, store: LocalStore) {
        billSessionTracker.markClosed(source, windowId)
        val secs = store.settings.value.closeSuppressSeconds
        val cooldownMs = if (secs < 0) -1L else secs * 1000L
        closedPageSuppression.markClosed(source, record.dedupKey, record.orderNo, windowId, System.currentTimeMillis(), cooldownMs)
    }

    private fun showPendingOverlayForRecord(recordId: String, source: String, windowId: Int, store: LocalStore) {
        val existing = store.records.value.firstOrNull { it.id == recordId && it.status == RecordStatus.PENDING } ?: return
        WeChatAssistPill.dismiss()
        OcrFallbackPrompt.dismiss()
        showMeasuredPaymentOverlay(existing, source, windowId, store)
    }

    private fun scheduleWechatNodeParse(
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        store: LocalStore,
    ) {
        // 仅使用 150ms 事件去抖与 120s billMark 内存判重，不用跨页面共享 windowId 的 HashSet 抑制（微信 Fragment 共用 windowId）。
        wechatParseJob?.cancel()
        val gen = ++wechatParseGen
        val expectedRootPkg = if (isSelfSimulation) applicationContext.packageName else parsePackage
        wechatParseJob = serviceScope.launch {
            kotlinx.coroutines.delay(150L)
            if (gen != wechatParseGen || AutoSyncController.isRunning()) return@launch
            if (!store.settings.value.enableWechat || !isPayTargetInForeground(parsePackage, isSelfSimulation)) return@launch

            val computed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runWechatSnapshotCandidates(expectedRootPkg, gen, store, sourceTag = "bg")
            } ?: return@launch

            if (gen != wechatParseGen || AutoSyncController.isRunning()) return@launch
            if (isSelfSimulation && SimGate.virtualPackage != "com.tencent.mm") return@launch
            if (!isPayTargetInForeground(parsePackage, isSelfSimulation)) return@launch
            if (!isPayWindowStillPresent(windowId, expectedRootPkg)) return@launch

            var finalBundle = computed
            var combinedDiag = computed.third.second
            if (computed.second == 0) {
                // 后台线程 IPC 读到 0 文字节点时，在主线程同步再读一次候选窗口（排除后台树查询差异）。
                kotlinx.coroutines.delay(80L)
                if (gen == wechatParseGen && isPayTargetInForeground(parsePackage, isSelfSimulation)) {
                    val mainRetry = try {
                        runWechatSnapshotCandidates(expectedRootPkg, gen, store, sourceTag = "main")
                    } catch (_: Exception) {
                        null
                    }
                    if (mainRetry != null) {
                        combinedDiag = (computed.third.second + " || M:" + mainRetry.third.second).take(300)
                        if (mainRetry.second > computed.second) finalBundle = mainRetry
                    }
                }
            }

            lastWechatLabeledCount = finalBundle.second
            lastWechatTotalNodes = finalBundle.third.first
            lastWechatWindowDiag = combinedDiag
            processWechatEvaluation(evalResult = finalBundle.first ?: return@launch, windowId = windowId, store = store, settings = store.settings.value)

            if (finalBundle.second == 0) {
                scheduleWechatEmptyNodeOcrFallback(parsePackage, isSelfSimulation, windowId, store)
            }
        }
    }

    private data class WxOcrShot(
        val spans: List<com.qianjiassistant.app.core.ocr.OcrSpan> = emptyList(),
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
        val errorReason: String? = null,
    )

    private fun scheduleWechatEmptyNodeOcrFallback(
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        store: LocalStore,
    ) {
        val settings = store.settings.value
        if (!settings.enableWechat || !settings.wechatOcrFallbackEnabled) {
            lastWechatViaOcr = false
            writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_switch_off", -1L, "", "")
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastWechatEmptyOcrAtMs < 8_000L) {
            if (!ConfirmOverlayManager.isShowing()) {
                lastWechatViaOcr = false
                writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_cooldown_skip", -1L, "", "")
            }
            return
        }
        if (!wechatEmptyOcrRunning.compareAndSet(false, true)) {
            if (!ConfirmOverlayManager.isShowing()) {
                lastWechatViaOcr = false
                writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_running_skip", -1L, "", "")
            }
            return
        }
        lastWechatEmptyOcrAtMs = now

        // 独立协程运行，不挂到 wechatParseJob 上，避免后续节点事件取消正在执行的截图 OCR。
        serviceScope.launch {
            try {
                for (attempt in 0..1) {
                    if (attempt > 0) {
                        kotlinx.coroutines.delay(2_500L)
                    }
                    if (AutoSyncController.isRunning() || !isPayTargetInForeground(parsePackage, isSelfSimulation) || ConfirmOverlayManager.isShowing()) {
                        lastWechatViaOcr = true
                        writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_state_block_before_${attempt}", -1L, "", "")
                        break
                    }

                    // 独立 SupervisorJob scope 隔离阻塞型 native OCR：超时时外层立即返回并释放 running 锁，不被 runLock 永久卡死。
                    val workScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
                    val deferred = workScope.async { captureWechatOcrShot() }
                    val out = try {
                        kotlinx.coroutines.withTimeoutOrNull(18_000L) { deferred.await() }
                    } finally {
                        deferred.cancel()
                    }
                    if (out == null) {
                        lastWechatViaOcr = true
                        lastWechatOcrSpanCount = 0
                        lastWechatOcrDurationMs = 0L
                        writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_timeout_18s_${attempt}", -1L, "", "")
                        break
                    }
                    lastWechatViaOcr = true
                    lastWechatOcrSpanCount = out.spans.size
                    lastWechatOcrDurationMs = out.durationMs
                    if (out.errorReason != null) {
                        writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_${out.errorReason}_${attempt}", -1L, "", "")
                        if (attempt == 0 && !out.errorReason.contains("sec") && !out.errorReason.startsWith("cap_fail_2_")) continue else break
                    }

                    if (ConfirmOverlayManager.isShowing() || !isPayTargetInForeground(parsePackage, isSelfSimulation)) {
                        writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_ocr_state_changed_after_${attempt}", -1L, "", "")
                        break
                    }

                    val eval = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        com.qianjiassistant.app.core.wechat.WechatBillRecognizer.evaluateOcrSpans(
                            out.spans, out.width, out.height, System.currentTimeMillis(), store.settings.value,
                        )
                    }
                    processWechatEvaluation(
                        evalResult = eval, windowId = windowId, store = store, settings = store.settings.value,
                        viaOcr = true, ocrSpanCount = out.spans.size, ocrDurationMs = out.durationMs,
                    )
                    val r = eval.result
                    val hardStop = r is PageRecognition.Parsed ||
                        (r is PageRecognition.SilentSkip && (r.reason in setOf("wechat_main_tabs", "ocr_password_guard", "password_keyboard_blocked") || r.reason.startsWith("子开关"))) ||
                        eval.skipAction == "blocked_by_switch"
                    if (hardStop || ConfirmOverlayManager.isShowing()) break
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastWechatViaOcr = true
                writeWechatLastDebug("UNKNOWN", "silent_skip", "wx_empty_ocr_error:${t.javaClass.simpleName}", -1L, "", "")
            } finally {
                wechatEmptyOcrRunning.set(false)
            }
        }
    }

    private suspend fun captureWechatOcrShot(): WxOcrShot {
        return try {
            val cap = OcrCapture.takeScreenshotOnce(this, timeoutMs = 4_500L)
            if (cap !is CaptureOutcome.Success) {
                val f = cap as CaptureOutcome.Failure
                val err = "cap_fail_${f.errorCode ?: -1}${if (f.isTimeout) "_timeout" else ""}${if (f.isSecurityException) "_sec" else ""}"
                return WxOcrShot(errorReason = err)
            }
            val fullBmp = cap.fullBitmap
            try {
                if (OcrCapture.isBlackOrBlank(fullBmp)) return WxOcrShot(errorReason = "black_blank")
                val topCrop = if (fullBmp.height >= 600) minOf((fullBmp.height * 0.045f).toInt(), 170) else 0
                val ocrIn = if (topCrop > 0) {
                    android.graphics.Bitmap.createBitmap(fullBmp, 0, topCrop, fullBmp.width, fullBmp.height - topCrop)
                } else fullBmp
                val run = try {
                    val curJob = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                    com.qianjiassistant.app.ocr.PaddleOcrEngine.get(this).recognize(
                        ocrIn,
                        cancelCheck = { curJob?.isActive != true },
                    )
                } finally {
                    if (ocrIn !== fullBmp && !ocrIn.isRecycled) ocrIn.recycle()
                }
                val mapped = run.spans.map { s -> s.copy(t = s.t + topCrop, b = s.b + topCrop) }
                WxOcrShot(mapped, run.durationMs, fullBmp.width, fullBmp.height)
            } finally {
                if (!fullBmp.isRecycled) fullBmp.recycle()
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            WxOcrShot(errorReason = "ocr_err_${t.javaClass.simpleName}")
        }
    }

    private fun runWechatSnapshotCandidates(
        expectedRootPkg: String,
        gen: Long,
        store: LocalStore,
        sourceTag: String,
    ): Triple<com.qianjiassistant.app.core.wechat.WechatEvaluation, Int, Pair<Int, String>>? {
        val rootsToTry = ArrayList<Triple<android.view.accessibility.AccessibilityNodeInfo, Boolean, Int>>()
        val seenWids = HashSet<Int>()
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val r = try { w.root } catch (_: Exception) { null }
            if (r == null) continue
            if (r.packageName?.toString() == expectedRootPkg) {
                if (seenWids.add(w.id)) rootsToTry.add(Triple(r, w.isActive, w.id)) else recycleQuietly(r)
            } else {
                recycleQuietly(r)
            }
        }
        try {
            val activeRoot = rootInActiveWindow
            if (activeRoot != null) {
                if (activeRoot.packageName?.toString() == expectedRootPkg) {
                    rootsToTry.add(Triple(activeRoot, true, -99))
                } else {
                    recycleQuietly(activeRoot)
                }
            }
        } catch (_: Exception) {
        }

        if (rootsToTry.isEmpty()) return null

        var bestSnap: com.qianjiassistant.app.core.NodeSnapshot? = null
        var bestScore = Long.MIN_VALUE
        var bestLc = 0
        var bestTotal = 0
        val diagParts = ArrayList<String>()
        for ((r, active, wid) in rootsToTry) {
            try {
                val rawCc = try { r.childCount } catch (_: Exception) { -1 }
                val tag = if (wid == -99) "actRoot" else "w${wid % 100}"
                val bRect = android.graphics.Rect()
                try { r.getBoundsInScreen(bRect) } catch (_: Exception) {}
                val area = ((bRect.width().toLong() * bRect.height().toLong()).coerceAtLeast(1L) / 100_000L).coerceAtMost(500L).toInt()
                val snap = try {
                    r.toSnapshot(0, intArrayOf(0))
                } catch (_: Exception) {
                    null
                }
                if (snap == null) {
                    diagParts.add("$tag|act=$active|rawCC=$rawCc|snapNull")
                    continue
                }
                val flat = snap.flatten()
                val lc = flat.count { it.isVisibleToUser && !it.isPassword && it.label.isNotBlank() }
                diagParts.add("$tag|act=$active|rawCC=$rawCc|lc=$lc|tot=${flat.size}")
                val texts = flat.map { it.label }.filter { it.isNotEmpty() }.take(30)
                if (texts.any { it == "确认账单" || it == "已识别商品名称" }) continue
                val sc = com.qianjiassistant.app.core.shopping.scoreShoppingWindow(lc, active, area)
                if (sc > bestScore) {
                    bestScore = sc
                    bestSnap = snap
                    bestLc = lc
                    bestTotal = flat.size
                }
            } finally {
                recycleQuietly(r)
            }
        }
        val snap = bestSnap ?: return null
        if (gen != wechatParseGen) return null
        val eval = try {
            com.qianjiassistant.app.core.wechat.WechatBillRecognizer.evaluate(
                snap, System.currentTimeMillis(), store.settings.value,
            )
        } catch (_: Exception) {
            null
        } ?: return null
        return Triple(eval, bestLc, bestTotal to (sourceTag + ":" + diagParts.joinToString(", ")).take(300))
    }

    private fun processWechatEvaluation(
        evalResult: com.qianjiassistant.app.core.wechat.WechatEvaluation,
        windowId: Int,
        store: LocalStore,
        settings: com.qianjiassistant.app.core.AppSettings,
        viaOcr: Boolean = false,
        ocrSpanCount: Int = 0,
        ocrDurationMs: Long = 0L,
    ) {
        lastWechatViaOcr = viaOcr
        lastWechatOcrSpanCount = ocrSpanCount
        lastWechatOcrDurationMs = ocrDurationMs
        val now = System.currentTimeMillis()
        when (val res = evalResult.result) {
            is PageRecognition.SilentSkip -> {
                if (OcrFallbackPrompt.isShowing()) OcrFallbackPrompt.dismiss()
                // SilentSkip 不弹面板、不弹手动录入提示（仅外层 labeledCount==0 时才单独调起一次空节点 OCR 兜底）。
                writeWechatLastDebug(
                    pageType = evalResult.wechatPageType.name,
                    action = if (evalResult.skipAction == "blocked_by_switch") "blocked_by_switch" else "silent_skip",
                    reason = res.reason,
                    amountCents = -1L,
                    typeStr = "",
                    remark = "",
                )
            }

            is PageRecognition.Parsed -> {
                val p = res.payment
                val typeStr = when (p.type) {
                    com.qianjiassistant.app.core.BillType.EXPENSE -> "expense"
                    com.qianjiassistant.app.core.BillType.INCOME -> "income"
                    com.qianjiassistant.app.core.BillType.TRANSFER -> "transfer"
                }
                val safeRemark = p.remark.take(30)
                val dup = wechatDedupGuard.checkDuplicate(p, windowId, now, store.records.value)
                if (dup != null) {
                    val action = when (dup) {
                        "submitted_exists" -> "submitted_exists"
                        "no_time_amount_dedup" -> "no_time_amount_dedup"
                        else -> "dedup_120s"
                    }
                    writeWechatLastDebug(evalResult.wechatPageType.name, action, dup, p.amountCents, typeStr, safeRemark)
                    return
                }

                val cleanOrder = p.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
                val existingPending = store.records.value.firstOrNull {
                    it.source == "微信" && it.status == RecordStatus.PENDING &&
                        ((cleanOrder != null && it.orderNo == cleanOrder) ||
                            (it.amountCents == p.amountCents && it.type == p.type && it.remark == p.remark && it.timeMillis == p.timeMillis))
                }
                if (existingPending != null) {
                    wechatDedupGuard.markAccepted(p, windowId, now)
                    if (!ConfirmOverlayManager.isShowing()) {
                        showPendingOverlayForRecord(existingPending.id, "微信", windowId, store)
                        writeWechatLastDebug(evalResult.wechatPageType.name, "parsed_show", "reshow_pending_order", p.amountCents, typeStr, safeRemark)
                    } else {
                        writeWechatLastDebug(evalResult.wechatPageType.name, "silent_skip", "overlay_already_showing", p.amountCents, typeStr, safeRemark)
                    }
                    return
                }
                if (ConfirmOverlayManager.isShowing()) {
                    writeWechatLastDebug(evalResult.wechatPageType.name, "silent_skip", "overlay_already_showing", p.amountCents, typeStr, safeRemark)
                    return
                }

                val match = RuleMatcher.match(
                    rules = store.rules.value,
                    merchant = p.merchant,
                    remark = p.remark,
                    type = p.type,
                    settings = settings,
                    payMethodAccount = p.payMethod.orEmpty(),
                    lastBook = store.lastBookName(),
                    lastAccount = store.lastAccountName(),
                )
                val dedupKey = Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, p.orderNo, p.hasExplicitTime)
                val acc1 = if (p.type == com.qianjiassistant.app.core.BillType.TRANSFER) {
                    p.payMethod?.trim()?.takeIf { it.isNotBlank() } ?: com.qianjiassistant.app.core.RuleMatcher.resolveAccountName(
                        p.payMethod.orEmpty(), p.payMethod, "零钱", settings, store.accounts.value,
                    )
                } else {
                    com.qianjiassistant.app.core.RuleMatcher.resolveAccountName(match.accountName, p.payMethod, "微信", settings, store.accounts.value)
                }
                val record = BillRecord(
                    id = UUID.randomUUID().toString(),
                    dedupKey = dedupKey,
                    source = p.source,
                    type = p.type,
                    amountCents = p.amountCents,
                    merchant = p.merchant,
                    payMethod = p.payMethod,
                    remark = p.remark,
                    orderNo = p.orderNo,
                    timeMillis = p.timeMillis,
                    status = RecordStatus.PENDING,
                    categoryPath = if (p.type == com.qianjiassistant.app.core.BillType.TRANSFER) null else match.categoryPath,
                    accountName = acc1,
                    accountName2 = p.accountName2,
                    bookName = match.bookName.ifBlank { settings.defaultBook },
                    tags = match.tags,
                    useCategoryPicker = p.type != com.qianjiassistant.app.core.BillType.TRANSFER && settings.useQianjiCategoryPicker && match.useCategoryPicker,
                    updatedAt = now,
                    couponCents = p.couponCents,
                )
                if (!store.addRecord(record)) {
                    writeWechatLastDebug(evalResult.wechatPageType.name, "dedup_120s", "local_dedup_key_exists", p.amountCents, typeStr, safeRemark)
                    return
                }
                wechatDedupGuard.markAccepted(p, windowId, now)
                billSessionTracker.bindRecord("微信", windowId, record.id, p.orderNo)
                if (settings.directSubmit) {
                    QianjiLauncher.submitRecord(this, record.id, record.toDraft()) { message ->
                        store.emitMessage(message)
                        Notifier.notifyMessage(this, "自动提交结果", message)
                    }
                } else {
                    Notifier.notifyPending(this, record)
                    showMeasuredPaymentOverlay(record, "微信", windowId, store)
                }
                writeWechatLastDebug(evalResult.wechatPageType.name, "parsed_show", "ok", p.amountCents, typeStr, safeRemark)
            }

            else -> {
                writeWechatLastDebug(evalResult.wechatPageType.name, "silent_skip", "unexpected_outcome", -1L, "", "")
            }
        }
    }

    private fun writeWechatLastDebug(
        pageType: String,
        action: String,
        reason: String,
        amountCents: Long,
        typeStr: String,
        remark: String,
    ) {
        try {
            val safeReason = reason.replace(Regex("""\d{5,}"""), "#").take(60)
            val safeRemark = remark.take(30)
            val json = org.json.JSONObject()
                .put("time", System.currentTimeMillis())
                .put("pageType", pageType)
                .put("action", action)
                .put("reason", safeReason)
                .put("amountCents", amountCents)
                .put("type", typeStr)
                .put("remark", safeRemark)
                .put("labeledCount", lastWechatLabeledCount)
                .put("blockedByTab", reason == "wechat_main_tabs" || reason.contains("四tab"))
                .put("totalNodes", lastWechatTotalNodes)
                .put("winCands", lastWechatWindowDiag.take(300))
                .put("viaOcr", lastWechatViaOcr)
                .put("ocrSpanCount", lastWechatOcrSpanCount)
                .put("ocrDurationMs", lastWechatOcrDurationMs)
                .toString()
            applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
                .edit().putString("debug_wechat_last", json).apply()
        } catch (_: Exception) {
        }
    }

    private fun processRecognitionOutcome(
        outcome: PageRecognition,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        isWindowStateChanged: Boolean,
        store: LocalStore,
        settings: com.qianjiassistant.app.core.AppSettings,
        windowIdFallbackHash: Int = 0,
        snapshot: com.qianjiassistant.app.core.NodeSnapshot? = null,
        isScrollEvent: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val wk = windowKey(source, windowId)
        when (outcome) {
            is PageRecognition.SilentSkip -> {
                // 仅防御兜底（微信新路径走独立协程直接处理 SilentSkip，不经旧 payScheduler）。
                cancelRejectJob(wk)
                if (OcrFallbackPrompt.isShowing()) OcrFallbackPrompt.dismiss()
            }

            PageRecognition.ListSilent -> {
                closedPageSuppression.onListOrNonBillPage(source, isWindowStateChanged, now)
                synchronized(leftDetailWindows) { leftDetailWindows.add(wk) }
                cancelRejectJob(wk)
                if (OcrFallbackPrompt.isShowing()) OcrFallbackPrompt.dismiss()
                val pendingCandidate = candidatesBySource[source]
                if (pendingCandidate != null && now - pendingCandidate.capturedAtMs > 45_000L) {
                    candidatesBySource.remove(source)
                }
                billSessionTracker.onListPage(source, windowId, now)
            }

            PageRecognition.NonBill -> {
                closedPageSuppression.onListOrNonBillPage(source, isWindowStateChanged, now)
                synchronized(leftDetailWindows) { leftDetailWindows.add(wk) }
                cancelRejectJob(wk)
                if (isWindowStateChanged) {
                    billSessionTracker.onNonBillActivity(source)
                    if (parsePackage == "com.tencent.mm") wechatWindowChangedAtMs = now
                }
                if (parsePackage == "com.tencent.mm" && snapshot != null && snapshot.allTexts().isEmpty() && !isScrollEvent) {
                    val ev = lastWeChatMissedEvent
                    if (ev != null) OcrCoordinator.onNodeParseMissed(
                        this, ev, snapshot, settings, store, serviceScope, isSelfSimulation,
                        allowAuto = true, isWindowStateChanged = isWindowStateChanged, windowId = windowId,
                        activityClassName = lastWeChatActivityClass,
                    )
                }
            }

            is PageRecognition.Rejected -> {
                handleRejectedInScheduler(wk, outcome, source, parsePackage, isSelfSimulation, windowId, store)
            }

            is PageRecognition.Parsed -> {
                cancelRejectJob(wk, suppressMoreUntilWindowChange = true)
                val p = outcome.payment
                val wid = if (windowId >= 0) windowId else (if (windowIdFallbackHash != 0) windowIdFallbackHash else (snapshot?.hashCode() ?: 0))
                val candidate = candidatesBySource[source]
                val pBillKey = Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, p.orderNo, true)
                val hadClosedHold = closedPageSuppression.hasHold(source)
                if (closedPageSuppression.shouldSuppress(source, pBillKey, p.orderNo, wid, candidate, now)) {
                    return
                }
                if (hadClosedHold) billSessionTracker.clearSession(source, wid)
                if (OcrFallbackPrompt.isShowing()) OcrFallbackPrompt.dismiss()
                val existingInStore = PaymentRecognitionEngine.findExistingSameBill(store.records.value, p)
                val leftBefore = synchronized(leftDetailWindows) { leftDetailWindows.remove(wk) }

                if (existingInStore == null) {
                    billSessionTracker.clearSession(source, wid)
                    store.removeOrderNoFromCache(p.orderNo)
                    store.removeDedupKeyFromCache(Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, null, true))
                    store.removeDedupKeyFromCache(Dedup.key(p.source, p.type, p.amountCents, p.merchant, p.timeMillis, p.orderNo, true))
                }

                if (outcome.pageType == PaymentPageType.BILL_DETAIL &&
                    existingInStore != null &&
                    existingInStore.status == RecordStatus.PENDING &&
                    (leftBefore || isWindowStateChanged)
                ) {
                    billSessionTracker.bindRecord(source, wid, existingInStore.id, p.orderNo)
                    showPendingOverlayForRecord(existingInStore.id, source, wid, store)
                    return
                }

                val decision = if (outcome.pageType == PaymentPageType.BILL_DETAIL) {
                    candidatesBySource.remove(source)
                    billSessionTracker.evaluateDetail(
                        payment = p,
                        windowId = wid,
                        nowMs = now,
                        candidate = candidate,
                        isOrderNoFresh = { no -> store.markOrderNoNew(no) },
                        isFeatureKeyFresh = { k -> store.markDedupNew(k) },
                    )
                } else {
                    billSessionTracker.evaluatePaySuccessPage(
                        payment = p,
                        windowId = wid,
                        nowMs = now,
                        isOrderNoFresh = { no -> store.markOrderNoNew(no) },
                        isFeatureKeyFresh = { k -> store.markDedupNew(k) },
                    )
                }
                val decisionStartMs = System.currentTimeMillis()
                handleSessionDecision(outcome.pageType, p, source, wid, decision, store, settings, now)
                activePayTimingForProcess?.let { it.recordMs = System.currentTimeMillis() - decisionStartMs }
            }
        }
    }


    private fun handleSessionDecision(
        pageType: PaymentPageType,
        payment: com.qianjiassistant.app.core.ParsedPayment,
        source: String,
        windowId: Int,
        decision: BillSessionTracker.Decision,
        store: LocalStore,
        settings: com.qianjiassistant.app.core.AppSettings,
        now: Long,
    ) {
        when (decision) {
            BillSessionTracker.Decision.Silent -> Unit

            is BillSessionTracker.Decision.EnrichExistingOrder -> {
                val target = store.records.value.firstOrNull { it.id == decision.recordId } ?: return
                if (target.merchant.trim() == payment.merchant.trim() && target.amountCents == payment.amountCents) {
                    store.updateRecord(target.id) { r ->
                        if (r.orderNo.isNullOrBlank()) {
                            r.copy(
                                orderNo = decision.orderNo,
                                dedupKey = Dedup.key(r.source, r.type, r.amountCents, r.merchant, r.timeMillis, decision.orderNo, true),
                                updatedAt = System.currentTimeMillis(),
                            )
                        } else r
                    }
                }
            }

            is BillSessionTracker.Decision.ReshowExisting -> {
                val existing = store.records.value.firstOrNull { it.id == decision.recordId && it.status == RecordStatus.PENDING }
                if (existing != null) {
                    WeChatAssistPill.dismiss()
                    OcrFallbackPrompt.dismiss()
                    showMeasuredPaymentOverlay(existing, source, windowId, store)
                }
            }

            is BillSessionTracker.Decision.CreateNew -> {
                WeChatAssistPill.dismiss()
                OcrFallbackPrompt.dismiss()
                val sameBill = PaymentRecognitionEngine.findExistingSameBill(store.records.value, payment)
                if (sameBill != null) {
                    val cleanOrder = payment.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
                    if (cleanOrder != null && sameBill.orderNo.isNullOrBlank()) {
                        store.markOrderNoNew(cleanOrder)
                        store.updateRecord(sameBill.id) { r ->
                            if (r.orderNo.isNullOrBlank()) {
                                r.copy(
                                    orderNo = cleanOrder,
                                    dedupKey = Dedup.key(r.source, r.type, r.amountCents, r.merchant, r.timeMillis, cleanOrder, true),
                                    updatedAt = now,
                                )
                            } else r
                        }
                    }
                    billSessionTracker.bindRecord(source, windowId, sameBill.id, payment.orderNo)
                    if (sameBill.status == RecordStatus.PENDING) {
                        showPendingOverlayForRecord(sameBill.id, source, windowId, store)
                    } else {
                        billSessionTracker.markHandled(source, windowId)
                    }
                    return
                }
                val match = RuleMatcher.match(
                    rules = store.rules.value,
                    merchant = payment.merchant,
                    remark = payment.remark,
                    type = payment.type,
                    settings = settings,
                    payMethodAccount = payment.payMethod ?: source,
                    lastBook = store.lastBookName(),
                    lastAccount = store.lastAccountName(),
                )
                val dedupKey = Dedup.key(
                    source = payment.source,
                    type = payment.type,
                    amountCents = payment.amountCents,
                    merchant = payment.merchant,
                    timeMillis = payment.timeMillis,
                    orderNo = payment.orderNo,
                    hasExplicitTime = payment.hasExplicitTime,
                )
                val record = BillRecord(
                    id = UUID.randomUUID().toString(),
                    dedupKey = dedupKey,
                    source = payment.source,
                    type = payment.type,
                    amountCents = payment.amountCents,
                    merchant = payment.merchant,
                    payMethod = payment.payMethod,
                    remark = payment.remark,
                    orderNo = payment.orderNo,
                    timeMillis = payment.timeMillis,
                    status = RecordStatus.PENDING,
                    categoryPath = match.categoryPath,
                    accountName = com.qianjiassistant.app.core.RuleMatcher.resolveAccountName(match.accountName, payment.payMethod, source, settings, store.accounts.value),
                    accountName2 = payment.accountName2,
                    bookName = match.bookName.ifBlank { settings.defaultBook },
                    tags = match.tags,
                    useCategoryPicker = settings.useQianjiCategoryPicker && match.useCategoryPicker,
                    updatedAt = now,
                    couponCents = payment.couponCents,
                )
                if (!store.addRecord(record)) {
                    billSessionTracker.markHandled(source, windowId)
                    return
                }
                billSessionTracker.bindRecord(source, windowId, record.id, payment.orderNo)
                if (settings.directSubmit) {
                    QianjiLauncher.submitRecord(this, record.id, record.toDraft()) { message ->
                        store.emitMessage(message)
                        Notifier.notifyMessage(this, "自动提交结果", message)
                    }
                } else {
                    Notifier.notifyPending(this, record)
                    showMeasuredPaymentOverlay(record, source, windowId, store)
                }
            }
        }
    }

    private fun captureCandidateIfOnList(
        source: String,
        parsePackage: String,
        event: AccessibilityEvent,
        windowId: Int,
        now: Long,
    ) {
        val expectedRootPkg = if (parsePackage != packageName) applicationContext.packageName else parsePackage
        val srcNode = event.source ?: return
        val b = Rect()
        val ownViewId: String
        val ownText: String
        val ownDesc: String
        try {
            srcNode.getBoundsInScreen(b)
            ownViewId = srcNode.viewIdResourceName?.toString().orEmpty()
            ownText = srcNode.text?.toString().orEmpty()
            ownDesc = srcNode.contentDescription?.toString().orEmpty()
        } finally {
            recycleQuietly(srcNode)
        }
        try {
            payExecutor.execute {
                try {
                    if (AutoSyncController.isRunning()) return@execute
                    val root = findWindowRootForPass(expectedRootPkg, windowId) ?: return@execute
                    val rootSnap = try {
                        root.toSnapshot(0, intArrayOf(0))
                    } finally {
                        recycleQuietly(root)
                    } ?: return@execute
                    if (PaymentPageClassifier.classify(source, rootSnap, isScrollEvent = false) != PaymentPageType.BILL_LIST) return@execute
                    val cx = (b.left + b.right) / 2
                    val cy = (b.top + b.bottom) / 2
                    val flat = rootSnap.flatten().filter { it.isVisibleToUser && !it.isPassword }
                    val wrapper = flat.filter { n ->
                        n.viewId.matches(Regex("""^\d{16,32}$""")) &&
                            cx in n.left..n.right && cy in n.top..n.bottom && (n.right - n.left) > 0
                    }.minByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top).toLong() }
                    val merged = if (wrapper != null) {
                        val inner = wrapper.flatten().map { it.desc.ifBlank { it.text } }.firstOrNull { it.contains("元") } ?: ownDesc.ifBlank { ownText }
                        NodeSnapshot(text = "", desc = inner, viewId = wrapper.viewId, left = b.left, top = b.top, right = b.right, bottom = b.bottom)
                    } else {
                        NodeSnapshot(text = ownText, desc = ownDesc, viewId = ownViewId, left = b.left, top = b.top, right = b.right, bottom = b.bottom)
                    }
                    val candidate = RowCandidateParser.fromRowNode(source, merged, windowId, now)
                    payMainHandler.post {
                        if (!AutoSyncController.isRunning() && LocalStore.get(this).settings.value.serviceEnabled) {
                            if (candidate != null && candidate.merchant.isNotBlank()) {
                                candidatesBySource[source] = candidate
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private val shoppingParseJobs = HashMap<String, kotlinx.coroutines.Job>()
    private val shoppingTimerJobs = HashMap<String, kotlinx.coroutines.Job>()
    private val shoppingMergeCoordinator = com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator()
    private val shoppingEventSeq = HashMap<String, Long>()
    private val shoppingWindowStateSeq = HashMap<String, Long>()
    private val lastShoppingWindowIds = HashMap<String, Int>()
    private val simShoppingAppWindowIds = HashSet<Int>()
    private val shoppingOcrCooldownWindowMs = HashMap<String, Long>()
    private val shoppingOcrFinishAtMs = HashMap<String, Long>()
    private val shoppingRecentRing = ArrayList<org.json.JSONObject>()
    @Volatile private var lastDebugWriteSig: String = ""
    @Volatile private var lastDebugWriteAtMs: Long = 0L
    @Volatile private var lastOcrDurationMs: Long = -1L
    @Volatile private var lastShoppingLabeledCount: Int = -1
    @Volatile private var lastShoppingNodeSample: String = ""
    private val shoppingOcrBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastShoppingOcrAtMs: Long = 0L
    @Volatile private var lastShoppingOcrCooldownLogAtMs: Long = 0L
    @Volatile private var lastOcrSpansDump: String = ""

    private val shoppingShortCooldownUntil = HashMap<String, Long>()
    private val shoppingObservationAccumulator = com.qianjiassistant.app.core.shopping.ShoppingObservationAccumulator(ttlMs = 11_000L)
    @Volatile private var shoppingConfirmShowing = false
    private var shoppingAutoDismissInFlight = 0

    private fun consumeShoppingAutoDismissFlag(): Boolean = synchronized(this) {
        if (shoppingAutoDismissInFlight > 0) {
            shoppingAutoDismissInFlight--
            true
        } else {
            false
        }
    }

    private var shoppingExitCleanupJob: kotlinx.coroutines.Job? = null

    private val windowPkgCache = HashMap<Int, String>()

    private fun isTrackedShoppingWindow(w: android.view.accessibility.AccessibilityWindowInfo): Boolean {
        if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) return false
        val cached = synchronized(windowPkgCache) { windowPkgCache[w.id] }
        if (cached != null) return matchesShoppingPkg(w.id, cached)
        val r = w.root ?: return false
        try {
            val p = r.packageName?.toString() ?: return false
            synchronized(windowPkgCache) {
                if (windowPkgCache.size > 120) windowPkgCache.clear()
                windowPkgCache[w.id] = p
            }
            return matchesShoppingPkg(w.id, p)
        } finally {
            recycleQuietly(r)
        }
    }

    private fun matchesShoppingPkg(windowId: Int, pkg: String): Boolean {
        if (com.qianjiassistant.app.core.shopping.platformForPackage(pkg) != null) return true
        if (SimGate.virtualPackage != null && pkg == applicationContext.packageName) {
            return synchronized(simShoppingAppWindowIds) { windowId in simShoppingAppWindowIds }
        }
        return false
    }

    private fun hasActiveShoppingWindow(): Boolean {
        // 弹窗抢焦点后购物窗口 isActive 会变 false，但仍在 windows 的 TYPE_APPLICATION 列表中；HOME 后它从列表移除。
        for (w in windows) {
            if (isTrackedShoppingWindow(w)) return true
        }
        return false
    }

    @Volatile private var shoppingExitRecheckRequested = false

    private fun onExitedShoppingAppsCleanup() {
        if (shoppingExitCleanupJob?.isActive == true) {
            shoppingExitRecheckRequested = true
            return
        }
        shoppingExitCleanupJob = serviceScope.launch {
            do {
                shoppingExitRecheckRequested = false
                var consecutiveMisses = 0
                for (attempt in 0 until 8) {
                    kotlinx.coroutines.delay(500L)
                    if (hasActiveShoppingWindow()) {
                        consecutiveMisses = 0
                    } else {
                        consecutiveMisses++
                        if (consecutiveMisses >= 3) break
                    }
                }
                if (consecutiveMisses >= 3) {
                    synchronized(shoppingParseJobs) {
                        shoppingParseJobs.values.forEach { it.cancel() }
                        shoppingParseJobs.clear()
                        shoppingTimerJobs.values.forEach { it.cancel() }
                        shoppingTimerJobs.clear()
                        shoppingMergeCoordinator.clearAll()
                    }
                    shoppingObservationAccumulator.clearAll()
                    synchronized(shoppingShortCooldownUntil) { shoppingShortCooldownUntil.clear() }
                    ShoppingNotePrompt.dismiss()
                    if (ConfirmOverlayManager.isShowing() && shoppingConfirmShowing) {
                        synchronized(this@QianjiAccessibilityService) { shoppingAutoDismissInFlight++ }
                        ConfirmOverlayManager.dismiss()
                        writeShoppingExitDebugNote("切离购物App，自动收起面板（不记忽略）")
                    }
                    break
                }
            } while (shoppingExitRecheckRequested)
        }
    }

    private fun currentForegroundAppPackage(): String? {
        val actives = ArrayList<Pair<String, Boolean>>()
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive) continue
            val r = w.root ?: continue
            try {
                val p = r.packageName?.toString()
                if (!p.isNullOrBlank()) actives.add(p to w.isFocused)
            } finally {
                recycleQuietly(r)
            }
        }
        val picked = actives.firstOrNull { it.second }?.first
            ?: actives.firstOrNull { it.first != applicationContext.packageName }?.first
            ?: actives.firstOrNull()?.first
        if (picked != null) return picked
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            recycleQuietly(root)
        }
    }

    private fun writeShoppingExitDebugNote(note: String) {
        try {
            val p = applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
            val prev = p.getString("debug_shopping_state", null)
            val json = if (!prev.isNullOrBlank()) org.json.JSONObject(prev) else org.json.JSONObject()
            json.put("lastExitNote", note).put("exitAt", System.currentTimeMillis())
            p.edit().putString("debug_shopping_state", json.toString()).commit()
        } catch (_: Exception) {
        }
    }

    private fun isInShoppingShortCooldown(hKey: String, now: Long): Boolean = synchronized(shoppingShortCooldownUntil) {
        if (shoppingShortCooldownUntil.size > 200) {
            shoppingShortCooldownUntil.entries.removeAll { now >= it.value }
        }
        val until = shoppingShortCooldownUntil[hKey] ?: 0L
        if (now >= until) {
            shoppingShortCooldownUntil.remove(hKey)
            false
        } else {
            true
        }
    }

    private fun markShoppingShortCooldown(hKey: String, now: Long, durationMs: Long) {
        synchronized(shoppingShortCooldownUntil) {
            shoppingShortCooldownUntil[hKey] = now + durationMs
        }
    }

    private fun currentShoppingEventSeq(pkg: String): Long =
        synchronized(shoppingEventSeq) { shoppingEventSeq[pkg] ?: 0L }

    private fun currentShoppingWindowStateSeq(pkg: String): Long =
        synchronized(shoppingWindowStateSeq) { shoppingWindowStateSeq[pkg] ?: 0L }

    private fun handleShoppingWindow(
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        store: LocalStore,
        isWindowStateChanged: Boolean = false,
    ) {
        if (isSelfSimulation && windowId >= 0) {
            val isAppWin = windows.any { it.id == windowId && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            if (isAppWin) {
                synchronized(simShoppingAppWindowIds) {
                    simShoppingAppWindowIds.add(windowId)
                    if (simShoppingAppWindowIds.size > 32) {
                        val keep = simShoppingAppWindowIds.filter { id -> windows.any { it.id == id } }.toSet()
                        simShoppingAppWindowIds.clear()
                        simShoppingAppWindowIds.addAll(keep)
                    }
                }
            }
        }
        val coordKey = if (windowId >= 0) "${platform.pkg}|$windowId" else platform.pkg
        val effects = shoppingMergeCoordinator.onEvent(coordKey, windowId, isWindowStateChanged)
        synchronized(shoppingParseJobs) {
            applyShoppingCoordEffectsLocked(coordKey, effects, platform, parsePackage, isSelfSimulation, store)
        }
    }

    private fun applyShoppingCoordEffectsLocked(
        coordKey: String,
        effects: List<com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator.Effect>,
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        parsePackage: String,
        isSelfSimulation: Boolean,
        store: LocalStore,
    ) {
        for (eff in effects) {
            when (eff) {
                is com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator.Effect.CancelTimer -> {
                    shoppingTimerJobs.remove(coordKey)?.cancel()
                }
                is com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator.Effect.CancelBurst -> {
                    shoppingParseJobs.remove(coordKey)?.cancel()
                }
                is com.qianjiassistant.app.core.shopping.ShoppingMergeCoordinator.Effect.ScheduleTimer -> {
                    shoppingTimerJobs.remove(coordKey)?.cancel()
                    val job = serviceScope.launch {
                        kotlinx.coroutines.delay(eff.delayMs)
                        handleShoppingTimerFired(coordKey, eff.timerId, platform, parsePackage, isSelfSimulation, store)
                    }
                    shoppingTimerJobs[coordKey] = job
                }
            }
        }
    }

    private fun handleShoppingTimerFired(
        coordKey: String,
        timerId: Long,
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        parsePackage: String,
        isSelfSimulation: Boolean,
        store: LocalStore,
    ) {
        synchronized(shoppingParseJobs) { shoppingTimerJobs.remove(coordKey) }
        val passId = shoppingMergeCoordinator.onTimerFired(coordKey, timerId) ?: return
        startShoppingBurstJob(coordKey, passId, platform, parsePackage, isSelfSimulation, store)
    }

    private fun startShoppingBurstJob(
        coordKey: String,
        firstPassId: Long,
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        parsePackage: String,
        isSelfSimulation: Boolean,
        store: LocalStore,
    ) {
        var burstJobRef: kotlinx.coroutines.Job? = null
        val job = serviceScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var currentPassId = firstPassId
            var passHandedToCoordinator = false
            try {
                while (true) {
                    passHandedToCoordinator = false
                    val passCont = runOneShoppingPass(coordKey, currentPassId, platform, parsePackage, isSelfSimulation, store)
                    val canContinue = passCont && !ConfirmOverlayManager.isShowing() &&
                        isShoppingPlatformInForeground(platform) && !AutoSyncController.isRunning()
                    val nextPassId = shoppingMergeCoordinator.onPassFinished(coordKey, currentPassId, canContinue)
                    passHandedToCoordinator = true
                    if (nextPassId == null) break
                    currentPassId = nextPassId
                    kotlinx.coroutines.delay(60L)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                writeShoppingDebugState("worker_error", platform, sourceTag = "node", note = "${t.javaClass.simpleName}:${t.message}".take(80))
            } finally {
                if (!passHandedToCoordinator) shoppingMergeCoordinator.releaseIfStillCurrent(coordKey, currentPassId)
                synchronized(shoppingParseJobs) {
                    if (burstJobRef == null || shoppingParseJobs[coordKey] === burstJobRef) {
                        shoppingParseJobs.remove(coordKey)
                    }
                }
            }
        }
        burstJobRef = job
        synchronized(shoppingParseJobs) {
            shoppingParseJobs[coordKey]?.cancel()
            shoppingParseJobs[coordKey] = job
        }
        job.start()
    }

    private suspend fun runOneShoppingPass(
        coordKey: String,
        passId: Long,
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        parsePackage: String,
        isSelfSimulation: Boolean,
        store: LocalStore,
    ): Boolean {
        if (!isShoppingPlatformInForeground(platform)) {
            writeShoppingDebugState("worker_not_fg", platform, sourceTag = "node", note = "worker前台校验非当前平台")
            return false
        }
        val st0 = store.settings.value
        if (!st0.serviceEnabled || AutoSyncController.isRunning() ||
            !com.qianjiassistant.app.core.shopping.isShoppingEnabled(platform, st0)
        ) {
            writeShoppingDebugState("worker_disabled", platform, sourceTag = "node", note = "总开关/平台开关关闭或正在同步")
            return false
        }

        val expectedRootPkg = if (isSelfSimulation) applicationContext.packageName else platform.pkg
        val triple = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val snap = readShoppingSnapshot(expectedRootPkg, isSelfSimulation)
            if (snap == null) null else {
                val lc = snap.flatten().count { it.isVisibleToUser && it.label.isNotBlank() }
                Triple(snap, lc, com.qianjiassistant.app.core.shopping.OrderDetailEngine.parse(platform, snap, System.currentTimeMillis()))
            }
        }
        if (triple == null) {
            writeShoppingDebugState("snapshot_null", platform, sourceTag = "node", note = "readShoppingSnapshot未取到快照")
            return false
        }
        if (!isShoppingPlatformInForeground(platform)) {
            writeShoppingDebugState("worker_not_fg", platform, sourceTag = "node", note = "快照读取后前台已离开")
            return false
        }
        val snapshot = triple.first
        val labeledCount = triple.second
        lastShoppingLabeledCount = labeledCount
        val hiddenHints = snapshot.flatten().filter { !it.isVisibleToUser && (it.label.contains("实付") || it.label.contains("优惠后") || it.label == "完成" || it.label == "已完成") }
            .take(8).joinToString(" | ") { "${it.label.trim()}@${it.top}-${it.bottom}INV" }
        lastShoppingNodeSample = ("root[${snapshot.left},${snapshot.top},${snapshot.right},${snapshot.bottom}] " +
            snapshot.flatten().filter { it.isVisibleToUser && it.label.isNotBlank() }.take(50)
                .joinToString(" | ") { "${it.label.trim()}@${it.top}-${it.bottom}" } +
            (if (hiddenHints.isNotEmpty()) " || HIDDEN: $hiddenHints" else "")).take(3800)
        val outcome = triple.third

        if (platform == com.qianjiassistant.app.core.shopping.ShoppingPlatform.VIP) {
            val flatNodes = snapshot.flatten().filter { it.isVisibleToUser && it.label.isNotEmpty() }
            val sw = snapshot.right.takeIf { it > 0 } ?: (flatNodes.maxOfOrNull { it.right } ?: 1280)
            val sh = (snapshot.bottom - snapshot.top).takeIf { it > 0 }
                ?: resources.displayMetrics.heightPixels
            val decision = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                shoppingObservationAccumulator.onFrame(platform, flatNodes, sw, sh, System.currentTimeMillis())
            }
            when (decision) {
                is com.qianjiassistant.app.core.shopping.ObservationDecision.Waiting -> {
                    writeShoppingDebugState(
                        "observation_waiting", platform, sourceTag = "node",
                        note = "无实付静默观察中，已暂存完整商品块${decision.storedBlocks}件",
                    )
                    return false
                }
                is com.qianjiassistant.app.core.shopping.ObservationDecision.Ready -> {
                    applyShoppingOutcome(platform, decision.outcome, store, store.settings.value, sourceTag = "node")
                    return false
                }
                com.qianjiassistant.app.core.shopping.ObservationDecision.NotApplicable -> Unit
            }
        }

        val stMiss = store.settings.value
        if ((platform == com.qianjiassistant.app.core.shopping.ShoppingPlatform.TB ||
                platform == com.qianjiassistant.app.core.shopping.ShoppingPlatform.JD) &&
            stMiss.serviceEnabled && !AutoSyncController.isRunning() &&
            com.qianjiassistant.app.core.shopping.isShoppingEnabled(platform, stMiss) &&
            com.qianjiassistant.app.core.shopping.OrderDetailEngine.shouldRunNodeMissOcrFallback(
                platform, outcome, ALLOW_ORDER_CONTAINER_OCR_FALLBACK,
            )
        ) {
            runShoppingOcrFallback(platform, store, isSelfSimulation, expectedRootPkg, skipFreshNodeOverride = true)
            return false
        }

        if (outcome is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed ||
            outcome is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Skip
        ) {
            applyShoppingOutcome(platform, outcome, store, store.settings.value, sourceTag = "node")
            return false
        }

        val st = store.settings.value
        if (!st.serviceEnabled || AutoSyncController.isRunning() ||
            !com.qianjiassistant.app.core.shopping.isShoppingEnabled(platform, st)
        ) return false

        val reason = (outcome as com.qianjiassistant.app.core.shopping.OrderParseOutcome.Reject).reason
        if (com.qianjiassistant.app.core.shopping.OrderDetailEngine.shouldRunSparseOcr(labeledCount, reason, ALLOW_SPARSE_NODE_OCR_FALLBACK)) {
            // 仅节点文本几乎为零的页面做一次稀疏 OCR 兜底，绝不外层 2.6s 循环重试。
            runShoppingOcrFallback(platform, store, isSelfSimulation, expectedRootPkg)
            return false
        }
        if (platform == com.qianjiassistant.app.core.shopping.ShoppingPlatform.VIP && reason == "未找到实付金额标签") {
            writeShoppingDebugState("reject", platform, sourceTag = "node", note = "无实付标签纯只读静默等待：$reason")
            return false
        }
        applyShoppingOutcome(platform, outcome, store, st, sourceTag = "node")
        return true
    }

    private fun isShoppingPlatformInForeground(platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform): Boolean {
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (SimGate.virtualPackage == platform.pkg) {
                if (synchronized(simShoppingAppWindowIds) { w.id in simShoppingAppWindowIds }) return true
            }
            val r = w.root ?: continue
            try {
                if (r.packageName?.toString() == platform.pkg) return true
            } finally {
                recycleQuietly(r)
            }
        }
        return false
    }

    @Volatile private var lastShoppingWindowCands: String = ""

    private fun readShoppingSnapshot(expectedRootPkg: String, isSelfSimulation: Boolean): NodeSnapshot? {
        val candidates = ArrayList<Triple<android.view.accessibility.AccessibilityWindowInfo, android.view.accessibility.AccessibilityNodeInfo, Boolean>>()
        val candNotes = ArrayList<String>()
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val r = try { w.root } catch (_: Exception) { null }
            if (r == null) {
                candNotes.add("id=${w.id % 100}|rootNull")
                continue
            }
            if (r.packageName?.toString() == expectedRootPkg) {
                candidates.add(Triple(w, r, w.isActive))
            } else {
                recycleQuietly(r)
            }
        }
        if (candidates.isEmpty()) {
            lastShoppingWindowCands = (candNotes.joinToString(", ") + " noneMatch").take(300).ifBlank { "noneMatch" }
            val fallbackRoot = findApplicationRoot(expectedRootPkg) ?: return null
            return try {
                val snap = toSnapshotRoot(fallbackRoot)
                val texts = snap?.allTexts().orEmpty()
                if (texts.any { it == "确认账单" || it == "已识别商品名称" }) null else snap
            } finally {
                recycleQuietly(fallbackRoot)
            }
        }
        var bestSnap: NodeSnapshot? = null
        var bestScore = Long.MIN_VALUE
        try {
            for ((w, r, active) in candidates) {
                try {
                    val snap = toSnapshotRoot(r)
                    val lc = snap?.flatten()?.count { it.isVisibleToUser && it.label.isNotBlank() } ?: 0
                    val pkgShort = r.packageName?.toString()?.substringAfterLast('.') ?: ""
                    candNotes.add("pkg=$pkgShort|act=$active|lc=$lc|id=${w.id % 100}")
                    if (snap == null) continue
                    val texts = snap.allTexts()
                    if (texts.any { it == "确认账单" || it == "已识别商品名称" }) continue
                    val bRect = android.graphics.Rect()
                    r.getBoundsInScreen(bRect)
                    val area = ((bRect.width().toLong() * bRect.height().toLong()).coerceAtLeast(1L) / 100_000L).coerceAtMost(500L).toInt()
                    val score = com.qianjiassistant.app.core.shopping.scoreShoppingWindow(lc, active, area)
                    if (score > bestScore) {
                        bestScore = score
                        bestSnap = snap
                    }
                } catch (_: Exception) {
                    candNotes.add("id=${w.id % 100}|readErr")
                } finally {
                    recycleQuietly(r)
                }
            }
            lastShoppingWindowCands = candNotes.joinToString(", ").take(300)
            return bestSnap
        } catch (t: Throwable) {
            candidates.forEach { (_, r, _) -> recycleQuietly(r) }
            lastShoppingWindowCands = candNotes.joinToString(", ").take(300)
            return bestSnap
        }
    }

    private suspend fun runShoppingOcrFallback(
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        store: LocalStore,
        isSelfSimulation: Boolean,
        expectedRootPkg: String,
        skipFreshNodeOverride: Boolean = false,
    ): Boolean {
        val now = System.currentTimeMillis()
        if (ConfirmOverlayManager.isShowing()) return true
        val lastFin = synchronized(shoppingOcrFinishAtMs) { shoppingOcrFinishAtMs[platform.pkg] ?: 0L }
        val cdWindowMs = synchronized(shoppingOcrFinishAtMs) { shoppingOcrCooldownWindowMs[platform.pkg] ?: 2_500L }
        if (now - lastFin < cdWindowMs) {
            if (now - lastShoppingOcrCooldownLogAtMs >= 10_000L) {
                lastShoppingOcrCooldownLogAtMs = now
                writeShoppingDebugState("ocr_cooldown_skipped", platform, sourceTag = "ocr", note = "OCR冷却期内跳过（${(now - lastFin) / 1000}秒），不排队截图")
            }
            return false
        }
        if (!shoppingOcrBusy.compareAndSet(false, true)) {
            if (now - lastShoppingOcrCooldownLogAtMs >= 10_000L) {
                lastShoppingOcrCooldownLogAtMs = now
                writeShoppingDebugState("ocr_busy_skipped", platform, sourceTag = "ocr", note = "另一帧OCR仍在运行，本轮直接跳过不阻塞")
            }
            return false
        }
        var shortenCooldown = false
        var wasCancelled = false
        try {
            ShoppingNotePrompt.dismiss()
            OcrFallbackPrompt.dismiss()
            WeChatAssistPill.dismiss()
            kotlinx.coroutines.delay(120L)
            if (!isShoppingPlatformInForeground(platform)) {
                shortenCooldown = true
                writeShoppingDebugState("not_in_foreground", platform, sourceTag = "ocr", note = "截图前前台已非当前购物App")
                return true
            }
            val capture = OcrCapture.takeScreenshotOnce(this, timeoutMs = 3500L)
            if (capture !is CaptureOutcome.Success) {
                shortenCooldown = true
                writeShoppingDebugState("ocr_capture_failed", platform, sourceTag = "ocr", note = "errorCode=${(capture as? CaptureOutcome.Failure)?.errorCode}")
                return false
            }
            val fullBmp = capture.fullBitmap
            try {
                if (OcrCapture.isBlackOrBlank(fullBmp)) {
                    shortenCooldown = true
                    writeShoppingDebugState("ocr_blank_bitmap", platform, sourceTag = "ocr")
                    return false
                }
                val statusBarCropTop = if (fullBmp.height >= 600) minOf((fullBmp.height * 0.045f).toInt(), 170) else 0
                val ocrInput = if (statusBarCropTop > 0) {
                    android.graphics.Bitmap.createBitmap(fullBmp, 0, statusBarCropTop, fullBmp.width, fullBmp.height - statusBarCropTop)
                } else fullBmp
                val run = try {
                    kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                        val innerJob = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            com.qianjiassistant.app.ocr.PaddleOcrEngine.get(this@QianjiAccessibilityService).recognize(
                                ocrInput,
                                cancelCheck = { innerJob?.isActive != true },
                            )
                        }
                    }
                } finally {
                    if (ocrInput !== fullBmp && !ocrInput.isRecycled) ocrInput.recycle()
                }
                if (run == null) {
                    lastOcrDurationMs = 15_000L
                    synchronized(shoppingOcrFinishAtMs) { shoppingOcrCooldownWindowMs[platform.pkg] = 2_500L }
                    writeShoppingDebugState("ocr_timeout", platform, sourceTag = "ocr", note = "OCR超过15秒已在批次间中断")
                    return false
                }
                lastOcrDurationMs = run.durationMs
                val mappedSpans = run.spans
                    .map { s -> s.copy(t = s.t + statusBarCropTop, b = s.b + statusBarCropTop) }
                    .filter { s ->
                        val t = s.text.trim()
                        !(s.confidence < 0.35f && t.length <= 1 && t.none { c -> c.isDigit() })
                    }
                lastOcrSpansDump = mappedSpans.joinToString(" ; ") { s -> "${s.text}@[${s.l},${s.t},${s.r},${s.b}]" }.take(12000)
                lastShoppingNodeSample = "ocr[${fullBmp.width},${fullBmp.height}] " +
                    mappedSpans.take(60).joinToString(" | ") { s -> "${s.text.trim()}@${s.t}-${s.b}" }
                val st = store.settings.value
                if (!com.qianjiassistant.app.core.shopping.isShoppingEnabled(platform, st)) return true
                if (!isShoppingPlatformInForeground(platform)) {
                    shortenCooldown = true
                    writeShoppingDebugState("not_in_foreground", platform, sourceTag = "ocr", note = "OCR完成时前台已离开购物App")
                    return true
                }
                val freshCheck = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val fs = readShoppingSnapshot(expectedRootPkg, isSelfSimulation)
                    if (fs == null) null else {
                        val lc = fs.flatten().count { it.isVisibleToUser && it.label.isNotBlank() }
                        Pair(lc, com.qianjiassistant.app.core.shopping.OrderDetailEngine.parse(platform, fs, System.currentTimeMillis()))
                    }
                }
                if (!skipFreshNodeOverride && freshCheck != null && freshCheck.first >= 6 &&
                    (freshCheck.second is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed ||
                        freshCheck.second is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Skip)
                ) {
                    return applyShoppingOutcome(platform, freshCheck.second, store, st, sourceTag = "node_after_ocr")
                }

                val nodes = mappedSpans.filter { it.text.isNotBlank() }.map { s ->
                    NodeSnapshot(text = s.text, left = s.l, top = s.t, right = s.r, bottom = s.b)
                }
                if (platform == com.qianjiassistant.app.core.shopping.ShoppingPlatform.VIP) {
                    val decision = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        shoppingObservationAccumulator.onFrame(platform, nodes, fullBmp.width, fullBmp.height, System.currentTimeMillis())
                    }
                    when (decision) {
                        is com.qianjiassistant.app.core.shopping.ObservationDecision.Waiting -> {
                            writeShoppingDebugState(
                                "observation_waiting", platform, sourceTag = "ocr",
                                note = "OCR无实付静默观察中，已暂存完整商品块${decision.storedBlocks}件",
                            )
                            return false
                        }
                        is com.qianjiassistant.app.core.shopping.ObservationDecision.Ready -> {
                            return applyShoppingOutcome(platform, decision.outcome, store, st, sourceTag = "ocr")
                        }
                        com.qianjiassistant.app.core.shopping.ObservationDecision.NotApplicable -> Unit
                    }
                }
                val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.qianjiassistant.app.core.shopping.OrderDetailEngine.parseNodes(
                        platform, nodes, System.currentTimeMillis(), screenHeightHint = fullBmp.height,
                    )
                }
                return applyShoppingOutcome(platform, outcome, store, st, sourceTag = "ocr")
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                shortenCooldown = true
                writeShoppingDebugState("ocr_error", platform, sourceTag = "ocr", note = "${t.javaClass.simpleName}: ${t.message}".take(80))
                return false
            } finally {
                if (!fullBmp.isRecycled) fullBmp.recycle()
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            wasCancelled = true
            throw ce
        } catch (t: Throwable) {
            shortenCooldown = true
            writeShoppingDebugState("ocr_outer_error", platform, sourceTag = "ocr", note = "${t.javaClass.simpleName}: ${t.message}".take(80))
            return false
        } finally {
            val finNow = System.currentTimeMillis()
            // 被取消的半途 OCR 不算完成一趟，绝不刷新冷却时间戳（否则窗口状态事件反复取消会导致永久冷却饥饿）。
            if (!wasCancelled) {
                lastShoppingOcrAtMs = finNow
                synchronized(shoppingOcrFinishAtMs) {
                    shoppingOcrFinishAtMs[platform.pkg] = if (shortenCooldown) finNow - 4_000L else finNow
                }
            }
            shoppingOcrBusy.set(false)
        }
    }

    private fun applyShoppingOutcome(
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        outcome: com.qianjiassistant.app.core.shopping.OrderParseOutcome,
        store: LocalStore,
        settings: com.qianjiassistant.app.core.AppSettings,
        sourceTag: String,
    ): Boolean {
        val now = System.currentTimeMillis()
        var terminal = true
        when (outcome) {
            is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Skip -> {
                writeShoppingDebugState("skip", platform, sourceTag = sourceTag, note = outcome.reason)
            }
            is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Reject -> {
                terminal = false
                synchronized(shoppingOcrFinishAtMs) { shoppingOcrCooldownWindowMs[platform.pkg] = 2_500L }
                writeShoppingDebugState("reject", platform, sourceTag = sourceTag, note = outcome.reason)
            }
            is com.qianjiassistant.app.core.shopping.OrderParseOutcome.Parsed -> {
                val candidate = outcome.candidate
                if (!isShoppingPlatformInForeground(platform)) {
                    writeShoppingDebugState("not_in_foreground", platform, candidate, sourceTag, note = "前台非当前购物App，放弃弹窗")
                    return true
                }
                val historyStore = com.qianjiassistant.app.data.ShoppingHistoryStore.get(this)
                val hKey = com.qianjiassistant.app.data.ShoppingHistoryStore.keyFor(platform, candidate)
                if (isInShoppingShortCooldown(hKey, now)) {
                    writeShoppingDebugState("short_cooldown", platform, candidate, sourceTag, decision = "ShortCooldown")
                    return false
                }
                val cleanOrder = candidate.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
                val existingByOrder = com.qianjiassistant.app.core.shopping.OrderMergeLogic.findShoppingRecordByOrder(
                    store.records.value, candidate.source, cleanOrder,
                )
                val hasLocalRecord = com.qianjiassistant.app.core.shopping.OrderMergeLogic.hasLocalRecordForCandidate(
                    candidate, store.records.value,
                )
                if (!hasLocalRecord) historyStore.removeKey(hKey)
                val decision = when {
                    com.qianjiassistant.app.core.shopping.OrderMergeLogic.isShoppingAlreadyHandledByHistoryOrSubmitted(
                        historyStore.isHandled(hKey, now), hasLocalRecord, existingByOrder?.status,
                    ) -> {
                        com.qianjiassistant.app.core.shopping.OrderMergeDecision.SkipAlreadyHandled
                    }
                    existingByOrder?.status == RecordStatus.PENDING -> {
                        com.qianjiassistant.app.core.shopping.OrderMergeDecision.MergeIntoPending(existingByOrder.id)
                    }
                    else -> com.qianjiassistant.app.core.shopping.OrderMergeLogic.decide(
                        candidate = candidate,
                        alwaysShowConfirm = settings.shoppingAlwaysShowConfirm,
                        recentRecords = store.records.value,
                        handledBefore = false,
                        nowMs = now,
                    )
                }
                when (decision) {
                    is com.qianjiassistant.app.core.shopping.OrderMergeDecision.SkipAlreadyHandled -> {
                        shoppingObservationAccumulator.clear(platform.pkg)
                        writeShoppingDebugState("SkipAlreadyHandled", platform, candidate, sourceTag, decision = "SkipAlreadyHandled")
                    }
                    is com.qianjiassistant.app.core.shopping.OrderMergeDecision.CreatePendingAndShow -> {
                        if (sourceTag.startsWith("ocr")) synchronized(shoppingOcrFinishAtMs) { shoppingOcrCooldownWindowMs[platform.pkg] = 6_000L }
                        if (ConfirmOverlayManager.isDialogShowing()) {
                            writeShoppingDebugState("create_blocked_overlay_open", platform, candidate, sourceTag)
                            return true
                        }
                        shoppingObservationAccumulator.clear(platform.pkg)
                        ShoppingNotePrompt.dismiss()
                        OcrFallbackPrompt.dismiss()
                        WeChatAssistPill.dismiss()
                        val match = RuleMatcher.match(
                            rules = store.rules.value,
                            merchant = candidate.merchant,
                            remark = candidate.remark,
                            type = BillType.EXPENSE,
                            settings = settings,
                            payMethodAccount = candidate.payMethod.orEmpty(),
                            lastBook = store.lastBookName(),
                            lastAccount = store.lastAccountName(),
                        )
                        val dedupKey = Dedup.key(
                            source = candidate.source,
                            type = BillType.EXPENSE,
                            amountCents = candidate.amountCents,
                            merchant = candidate.merchant,
                            timeMillis = candidate.timeMillis,
                            orderNo = candidate.orderNo,
                            hasExplicitTime = !candidate.timeEstimated,
                        )
                        val shopAccountName: String = com.qianjiassistant.app.core.ShoppingAccountResolver.resolve(
                            payMethodRaw = candidate.payMethod,
                            lastAccount = store.lastAccountName(),
                            defaultAccount = settings.defaultAccount,
                            accounts = store.accounts.value,
                            settings = settings,
                        )
                        val record = BillRecord(
                            id = UUID.randomUUID().toString(),
                            dedupKey = dedupKey,
                            source = candidate.source,
                            type = BillType.EXPENSE,
                            amountCents = candidate.amountCents,
                            merchant = candidate.merchant,
                            payMethod = candidate.payMethod,
                            remark = candidate.remark,
                            orderNo = candidate.orderNo,
                            timeMillis = candidate.timeMillis,
                            status = RecordStatus.PENDING,
                            categoryPath = match.categoryPath,
                            accountName = shopAccountName,
                            accountName2 = null,
                            bookName = match.bookName.ifBlank { settings.defaultBook },
                            tags = match.tags,
                            useCategoryPicker = settings.useQianjiCategoryPicker && match.useCategoryPicker,
                            updatedAt = now,
                        )
                        val added = store.addRecord(record)
                        val targetRecord = if (added) record else store.records.value.firstOrNull { it.dedupKey == dedupKey && it.status == RecordStatus.PENDING }
                        if (targetRecord == null) {
                            writeShoppingDebugState("create_dedup_skipped", platform, candidate, sourceTag, decision = "addRecordFalse")
                            return true
                        }
                        markShoppingShortCooldown(hKey, now, 20_000L)
                        shoppingConfirmShowing = true
                        ConfirmOverlayManager.show(
                            this, targetRecord.id,
                            onClosedByUser = {
                                shoppingConfirmShowing = false
                                shoppingObservationAccumulator.clear(platform.pkg)
                                val autoClosed = consumeShoppingAutoDismissFlag()
                                if (!autoClosed) {
                                    markShoppingShortCooldown(hKey, System.currentTimeMillis(), 20_000L)
                                }
                            },
                            onIgnored = {
                                shoppingConfirmShowing = false
                                shoppingObservationAccumulator.clear(platform.pkg)
                                historyStore.markHandled(hKey, System.currentTimeMillis())
                            },
                        )
                        writeShoppingDebugState("parsed_created_pending", platform, candidate, sourceTag, targetRecord.id, "CreatePendingAndShow")
                    }
                    is com.qianjiassistant.app.core.shopping.OrderMergeDecision.MergeIntoPending -> {
                        val target = store.records.value.firstOrNull { it.id == decision.targetRecordId && it.status == RecordStatus.PENDING }
                        if (target == null) {
                            writeShoppingDebugState("merge_target_missing", platform, candidate, sourceTag)
                            return false
                        }
                        if (sourceTag.startsWith("ocr")) synchronized(shoppingOcrFinishAtMs) { shoppingOcrCooldownWindowMs[platform.pkg] = 6_000L }
                        val isSameShopSource = target.source == candidate.source
                        val mergedRemark = com.qianjiassistant.app.core.shopping.OrderMergeLogic.resolveShoppingMergeRemark(
                            target.source, candidate.source, target.remark, candidate.remark,
                        )
                        val mergeMatch = RuleMatcher.match(
                            rules = store.rules.value,
                            merchant = candidate.merchant,
                            remark = mergedRemark,
                            type = BillType.EXPENSE,
                            settings = settings,
                            payMethodAccount = candidate.payMethod.orEmpty(),
                            lastBook = store.lastBookName(),
                            lastAccount = store.lastAccountName(),
                        )
                        store.updateRecord(target.id) { r ->
                            r.copy(
                                remark = mergedRemark,
                                amountCents = if (isSameShopSource && candidate.amountCents > 0L) candidate.amountCents else r.amountCents,
                                categoryPath = mergeMatch.categoryPath ?: r.categoryPath,
                                updatedAt = now,
                            )
                        }
                        if (ConfirmOverlayManager.isDialogShowing()) {
                            markShoppingShortCooldown(hKey, now, 8_000L)
                        } else {
                            shoppingObservationAccumulator.clear(platform.pkg)
                            shoppingConfirmShowing = true
                            ConfirmOverlayManager.show(
                                this, target.id,
                                onClosedByUser = {
                                    shoppingConfirmShowing = false
                                    shoppingObservationAccumulator.clear(platform.pkg)
                                    val autoClosed = consumeShoppingAutoDismissFlag()
                                    if (!autoClosed) {
                                        markShoppingShortCooldown(hKey, System.currentTimeMillis(), 20_000L)
                                    }
                                },
                                onIgnored = {
                                    shoppingConfirmShowing = false
                                    shoppingObservationAccumulator.clear(platform.pkg)
                                    historyStore.markHandled(hKey, System.currentTimeMillis())
                                },
                            )
                        }
                        writeShoppingDebugState("merged_into_pending", platform, candidate, sourceTag, target.id, "MergeIntoPending")
                    }
                    is com.qianjiassistant.app.core.shopping.OrderMergeDecision.BackfillSubmittedLocal -> {
                        shoppingObservationAccumulator.clear(platform.pkg)
                        val target = store.records.value.firstOrNull { it.id == decision.targetRecordId }
                        if (target == null) {
                            writeShoppingDebugState("backfill_target_missing", platform, candidate, sourceTag)
                            return false
                        }
                        val mergedRemark = com.qianjiassistant.app.core.shopping.OrderMergeLogic.mergeRemark(target.remark, platform.sourceLabel, candidate.remark)
                        store.updateRecord(target.id) { r -> r.copy(remark = mergedRemark, updatedAt = now) }
                        markShoppingShortCooldown(hKey, now, 120_000L)
                        if (mergedRemark != target.remark) {
                            ShoppingNotePrompt.show(this, candidate.remark, candidate.amountCents, platform.sourceLabel)
                        }
                        writeShoppingDebugState("backfilled_submitted_local", platform, candidate, sourceTag, target.id, "BackfillSubmittedLocal")
                    }
                }
            }
        }
        return terminal
    }

    private fun writeShoppingDebugState(
        result: String,
        platform: com.qianjiassistant.app.core.shopping.ShoppingPlatform,
        candidate: com.qianjiassistant.app.core.shopping.OrderCandidate? = null,
        sourceTag: String = "node",
        recordId: String? = null,
        decision: String = "",
        note: String = "",
    ) {
        try {
            val prefs = applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
            val transientResults = setOf(
                "worker_not_fg", "not_in_foreground", "snapshot_null", "worker_disabled",
                "ocr_cooldown_skipped", "ocr_busy_skipped", "ocr_blank_bitmap", "ocr_capture_failed",
            )
            if (result !in transientResults) {
                try {
                    val mapRaw = prefs.getString("debug_shopping_last_by_platform", null)
                    val mapObj = if (!mapRaw.isNullOrBlank()) org.json.JSONObject(mapRaw) else org.json.JSONObject()
                    val reasonText = note.ifBlank { decision }.take(80)
                    val entry = org.json.JSONObject()
                        .put("time", System.currentTimeMillis())
                        .put("platform", platform.name)
                        .put("result", result)
                        .put("reason", reasonText)
                        .put("amountCents", candidate?.amountCents ?: -1L)
                        .put("remark", (candidate?.remark ?: "").take(40))
                        .put("labeledCount", lastShoppingLabeledCount)
                        .put("cands", lastShoppingWindowCands.take(300))
                        .put("nodeSample", lastShoppingNodeSample.replace(Regex("""\d{8,}"""), "#").take(900))
                    mapObj.put(platform.name, entry)
                    prefs.edit().putString("debug_shopping_last_by_platform", mapObj.toString()).apply()
                } catch (_: Exception) {
                }
            }

            val nowMs = System.currentTimeMillis()
            val sig = "$platform|$result|$sourceTag|$note|${candidate?.amountCents ?: -1}"
            synchronized(shoppingRecentRing) {
                if (sig == lastDebugWriteSig && nowMs - lastDebugWriteAtMs < 3_000L) return
                lastDebugWriteSig = sig
                lastDebugWriteAtMs = nowMs
            }
            val store = LocalStore.get(this)
            val json = org.json.JSONObject()
                .put("time", System.currentTimeMillis())
                .put("platform", platform.name)
                .put("result", result)
                .put("sourceTag", sourceTag)
                .put("decision", decision)
                .put("note", note)
                .put("ocrSpans", lastOcrSpansDump)
                .put("recordId", recordId ?: "")
                .put("amountCents", candidate?.amountCents ?: -1L)
                .put("remark", candidate?.remark ?: "")
                .put("orderNo", candidate?.orderNo ?: "")
                .put("timeEstimated", candidate?.timeEstimated ?: true)
                .put("confirmShowing", ConfirmOverlayManager.isShowing())
                .put("notePromptShowing", ShoppingNotePrompt.isShowing())
                .put("ocrDurationMs", lastOcrDurationMs)
                .put("labeledCount", lastShoppingLabeledCount)
                .put("nodeSample", lastShoppingNodeSample)
                .put("recordCount", store.records.value.size)
                .put("pddCount", store.records.value.count { it.source == "拼多多" })
                .put("jdCount", store.records.value.count { it.source == "京东" })
                .put("recentRecords", org.json.JSONArray().apply {
                    store.records.value.take(12).forEach { r ->
                        put(org.json.JSONObject().put("id", r.id).put("source", r.source).put("amountCents", r.amountCents).put("remark", r.remark).put("status", r.status.name).put("accountName", r.accountName).put("orderNo", r.orderNo ?: ""))
                    }
                })
            val ringEntry = org.json.JSONObject()
                .put("time", System.currentTimeMillis())
                .put("platform", platform.name)
                .put("result", result)
                .put("sourceTag", sourceTag)
                .put("note", note.take(60))
                .put("amt", candidate?.amountCents ?: -1L)
                .put("rm", (candidate?.remark ?: "").take(12))
                .put("ocrMs", lastOcrDurationMs)
                .put("lc", lastShoppingLabeledCount)
            val ringArray = synchronized(shoppingRecentRing) {
                shoppingRecentRing.add(ringEntry)
                while (shoppingRecentRing.size > 20) shoppingRecentRing.removeAt(0)
                val arr = org.json.JSONArray()
                shoppingRecentRing.forEach { arr.put(it) }
                arr
            }
            applicationContext.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
                .edit().putString("debug_shopping_state", json.toString())
                .putString("debug_shopping_recent_log", ringArray.toString()).apply()
            val jsonStr = json.toString()
            serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    java.io.File(getExternalFilesDir("sim"), "debug_state.json").let { f ->
                        f.parentFile?.mkdirs()
                        f.writeText(jsonStr, Charsets.UTF_8)
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun findApplicationRoot(expectedPkg: String?): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (active != null) {
            if (expectedPkg == null || active.packageName?.toString() == expectedPkg) return active
            recycleQuietly(active)
        }
        for (w in windows) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val r = w.root ?: continue
            if (expectedPkg == null || r.packageName?.toString() == expectedPkg) return r
            recycleQuietly(r)
        }
        return null
    }

    private fun recycleQuietly(node: AccessibilityNodeInfo) {
        try {
            @Suppress("DEPRECATION")
            node.recycle()
        } catch (_: Exception) {
        }
    }

    fun toSnapshotRoot(root: AccessibilityNodeInfo): NodeSnapshot? = root.toSnapshot(0, intArrayOf(0))



    internal fun AccessibilityNodeInfo.toSnapshot(depth: Int, count: IntArray): NodeSnapshot? {
        if (depth > 24 || count[0] >= 1500) return null
        count[0]++
        if (isPassword) {
            return NodeSnapshot(isPassword = true)
        }
        val bounds = Rect()
        getBoundsInScreen(bounds)
        val kids = ArrayList<NodeSnapshot>(childCount.coerceAtMost(80))
        for (i in 0 until childCount) {
            if (kids.size >= 80) break
            val child = try {
                getChild(i)
            } catch (_: Exception) {
                null
            } ?: continue
            try {
                val snap = child.toSnapshot(depth + 1, count)
                if (snap != null) kids.add(snap)
            } finally {
                recycleQuietly(child)
            }
        }
        return NodeSnapshot(
            text = text?.toString().orEmpty(),
            desc = contentDescription?.toString().orEmpty(),
            viewId = viewIdResourceName.orEmpty(),
            left = bounds.left,
            top = bounds.top,
            right = bounds.right,
            bottom = bounds.bottom,
            isSelected = isSelected,
            isChecked = isChecked,
            isPassword = false,
            isClickable = isClickable,
            isScrollable = isScrollable,
            isExpanded = if (actionList.any { it.id == android.view.accessibility.AccessibilityNodeInfo.ACTION_COLLAPSE }) {
                true
            } else if (actionList.any { it.id == android.view.accessibility.AccessibilityNodeInfo.ACTION_EXPAND }) {
                false
            } else {
                null
            },
            isEnabled = isEnabled,
            className = className?.toString().orEmpty(),
            children = kids,
            isVisibleToUser = isVisibleToUser,
        )
    }

    companion object {
        // 购物稀疏节点页单次 OCR 兜底总开关：改为 false 即可彻底关闭购物自动 OCR。
        private const val ALLOW_SPARSE_NODE_OCR_FALLBACK = true
        // 淘宝 H5 详情盖背景列表 / 京东容器页节点判列表或未找到实付时的 OCR 兜底开关（PDD/VIP 不受影响）。
        private const val ALLOW_ORDER_CONTAINER_OCR_FALLBACK = true

        val runningState = kotlinx.coroutines.flow.MutableStateFlow(false)

        internal fun clearShoppingShortCooldowns() {
            instance?.let { svc ->
                synchronized(svc.shoppingShortCooldownUntil) { svc.shoppingShortCooldownUntil.clear() }
            }
        }

        @Volatile
        var instance: QianjiAccessibilityService? = null
            private set

        fun isEnabledInSettings(context: android.content.Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return enabled.split(':').any { part ->
                val cn = android.content.ComponentName.unflattenFromString(part)
                cn != null && cn.packageName == context.packageName &&
                    cn.className == QianjiAccessibilityService::class.java.name
            }
        }
    }
}
