package com.qianjiassistant.app.service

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
    private val lastParseAt = HashMap<String, Long>()
    private val pendingParseJobs = HashMap<String, kotlinx.coroutines.Job>()
    private val leftDetailWindows = HashSet<String>()
    private val pendingRejectJobs = HashMap<String, kotlinx.coroutines.Job>()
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
    }

    override fun onDestroy() {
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
        }

        val isSystemPkg = packageName == "com.android.systemui" || packageName == "android" ||
            packageName.contains("inputmethod", ignoreCase = true) || packageName.contains("sogou", ignoreCase = true)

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
        if (!settings.serviceEnabled || !settings.autoRecognize) return

        val enabled = when (packageName) {
            "com.tencent.mm" -> settings.enableWechat
            "com.eg.android.AlipayGphone" -> settings.enableAlipay
            else -> isSelfSimulation
        }
        if (!enabled) return

        val parsePackage = if (isSelfSimulation) SimGate.virtualPackage else packageName
        if (parsePackage != "com.tencent.mm" && parsePackage != "com.eg.android.AlipayGphone") return
        val source = if (parsePackage == "com.eg.android.AlipayGphone") "支付宝" else "微信"
        val windowId = event.windowId.takeIf { it >= 0 } ?: -1
        val isAppWindow = windows.firstOrNull { it.id == event.windowId }?.let {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        } ?: true

        // System status bar / notification shade / IME / non-app overlays never clear sessions or trigger parsing.
        if (billSessionTracker.isSystemOverlayEvent(packageName, isAppWindow) || isSystemPkg) {
            billSessionTracker.onSystemOverlayEvent()
            return
        }

        val now = System.currentTimeMillis()
        lastWeChatMissedEvent = event

        // Candidate row click capture (from bill list only). Never throttled by content-change throttle.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            captureCandidateIfOnList(source, parsePackage, event, windowId, now)
            return
        }

        val throttleKey = "$packageName|$windowId"
        val nowMs = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val interval = if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) 500L else 400L
            val runNow = synchronized(lastParseAt) {
                val last = lastParseAt[throttleKey] ?: 0L
                if (nowMs - last >= interval) {
                    lastParseAt[throttleKey] = nowMs
                    true
                } else {
                    false
                }
            }
            if (runNow) {
                captureAndRunRecognition(source, parsePackage, isSelfSimulation, windowId, event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED, false, store, settings)
            } else {
                val delayMs = synchronized(lastParseAt) { (interval - (System.currentTimeMillis() - (lastParseAt[throttleKey] ?: 0L))).coerceAtLeast(60L) }
                scheduleTrailingParse(throttleKey, delayMs, source, parsePackage, isSelfSimulation, windowId, false)
            }
            return
        }

        // Window state transitions run immediately, plus one coalesced trailing check for async H5 transitions.
        captureAndRunRecognition(source, parsePackage, isSelfSimulation, windowId, false, event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, store, settings, event)
        scheduleTrailingParse(throttleKey, 500L, source, parsePackage, isSelfSimulation, windowId, false)
    }

    private fun scheduleTrailingParse(
        throttleKey: String,
        delayMs: Long,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        isScrollEvent: Boolean,
    ) {
        synchronized(pendingParseJobs) {
            if (pendingParseJobs[throttleKey]?.isActive == true) return
            pendingParseJobs[throttleKey] = serviceScope.launch {
                try {
                    kotlinx.coroutines.delay(delayMs)
                } finally {
                    synchronized(pendingParseJobs) { pendingParseJobs.remove(throttleKey) }
                }
                synchronized(lastParseAt) { lastParseAt[throttleKey] = System.currentTimeMillis() }
                val store = LocalStore.get(this@QianjiAccessibilityService)
                if (AutoSyncController.isRunning()) return@launch
                val st = store.settings.value
                if (!st.serviceEnabled || !st.autoRecognize) return@launch
                val enabled = when (parsePackage) {
                    "com.tencent.mm" -> st.enableWechat
                    "com.eg.android.AlipayGphone" -> st.enableAlipay
                    else -> isSelfSimulation
                }
                if (!enabled) return@launch
                captureAndRunRecognition(source, parsePackage, isSelfSimulation, windowId, isScrollEvent, false, store, st)
            }
        }
    }

    private fun captureAndRunRecognition(
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        isScrollEvent: Boolean,
        isWindowStateChanged: Boolean,
        store: LocalStore,
        settings: com.qianjiassistant.app.core.AppSettings,
        event: android.view.accessibility.AccessibilityEvent? = null,
    ) {
        val expectedRootPkg = if (isSelfSimulation) applicationContext.packageName else parsePackage
        val root = findApplicationRoot(expectedRootPkg) ?: return
        if (root.packageName?.toString() != expectedRootPkg) {
            recycleQuietly(root)
            return
        }
        val snapshot = try {
            root.toSnapshot(0, intArrayOf(0))
        } finally {
            recycleQuietly(root)
        } ?: return
        val now = System.currentTimeMillis()
        val outcome = PaymentRecognitionEngine.analyze(
            source = source,
            root = snapshot,
            eventTimeMillis = now,
            isScrollEvent = isScrollEvent,
            candidate = candidatesBySource[source],
        )
        processRecognitionOutcome(outcome, source, parsePackage, isSelfSimulation, windowId, isWindowStateChanged, store, settings, snapshot.hashCode(), snapshot, isScrollEvent)
    }

    private fun windowKey(source: String, windowId: Int): String = "$source|$windowId"

    private fun scheduleRejectRecheck(
        key: String,
        source: String,
        parsePackage: String,
        isSelfSimulation: Boolean,
        windowId: Int,
        store: LocalStore,
    ) {
        synchronized(pendingRejectJobs) {
            if (pendingRejectJobs[key]?.isActive == true) return
            pendingRejectJobs[key] = serviceScope.launch {
                try {
                    kotlinx.coroutines.delay(900L)
                } finally {
                    synchronized(pendingRejectJobs) { pendingRejectJobs.remove(key) }
                }
                if (AutoSyncController.isRunning()) return@launch
                val st = store.settings.value
                if (!st.serviceEnabled || !st.autoRecognize) return@launch
                val expectedRootPkg = if (isSelfSimulation) applicationContext.packageName else parsePackage
                val root = findApplicationRoot(expectedRootPkg) ?: return@launch
                if (root.packageName?.toString() != expectedRootPkg) {
                    recycleQuietly(root)
                    return@launch
                }
                val snapshot = try {
                    root.toSnapshot(0, intArrayOf(0))
                } finally {
                    recycleQuietly(root)
                } ?: return@launch
                val outcome = PaymentRecognitionEngine.analyze(
                    source = source,
                    root = snapshot,
                    eventTimeMillis = System.currentTimeMillis(),
                    isScrollEvent = false,
                    candidate = candidatesBySource[source],
                )
                if (outcome is PageRecognition.Rejected) {
                    showRejectedPromptOnce(outcome, source, windowId, store)
                } else {
                    processRecognitionOutcome(outcome, source, parsePackage, isSelfSimulation, windowId, false, store, st)
                }
            }
        }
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

    private fun cancelRejectJob(key: String) {
        synchronized(pendingRejectJobs) {
            pendingRejectJobs.remove(key)?.cancel()
        }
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
        ConfirmOverlayManager.show(
            this, existing.id,
            onClosedByUser = { recordClosedHold(source, windowId, existing, store) },
            onIgnored = { billSessionTracker.markIgnored(source, windowId) },
        )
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
                // Transient H5 transition frames often miss fields briefly: verify after page settles before prompting user.
                scheduleRejectRecheck(wk, source, parsePackage, isSelfSimulation, windowId, store)
            }

            is PageRecognition.Parsed -> {
                cancelRejectJob(wk)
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
                handleSessionDecision(outcome.pageType, p, source, wid, decision, store, settings, now)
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
                    ConfirmOverlayManager.show(
                        this, existing.id,
                        onClosedByUser = { recordClosedHold(source, windowId, existing, store) },
                        onIgnored = { billSessionTracker.markIgnored(source, windowId) },
                    )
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
                    accountName2 = null,
                    bookName = match.bookName.ifBlank { settings.defaultBook },
                    tags = match.tags,
                    useCategoryPicker = settings.useQianjiCategoryPicker && match.useCategoryPicker,
                    updatedAt = now,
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
                    ConfirmOverlayManager.show(
                        this, record.id,
                        onClosedByUser = { recordClosedHold(source, windowId, record, store) },
                        onIgnored = { billSessionTracker.markIgnored(source, windowId) },
                    )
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
        val root = findApplicationRoot(expectedRootPkg) ?: return
        val rootSnap = try {
            root.toSnapshot(0, intArrayOf(0))
        } finally {
            recycleQuietly(root)
        } ?: return
        if (PaymentPageClassifier.classify(source, rootSnap, isScrollEvent = false) != PaymentPageType.BILL_LIST) return

        val srcNode = event.source ?: return
        try {
            val b = Rect()
            srcNode.getBoundsInScreen(b)
            val ownViewId = srcNode.viewIdResourceName?.toString().orEmpty()
            val ownText = srcNode.text?.toString().orEmpty()
            val ownDesc = srcNode.contentDescription?.toString().orEmpty()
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
            if (candidate != null && candidate.merchant.isNotBlank()) {
                candidatesBySource[source] = candidate
            }
        } finally {
            recycleQuietly(srcNode)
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
        val runningState = kotlinx.coroutines.flow.MutableStateFlow(false)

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
