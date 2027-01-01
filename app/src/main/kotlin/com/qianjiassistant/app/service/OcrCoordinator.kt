package com.qianjiassistant.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityEvent
import com.qianjiassistant.app.core.AppSettings
import com.qianjiassistant.app.core.BillRecord
import com.qianjiassistant.app.core.BillType
import com.qianjiassistant.app.core.NodeSnapshot
import com.qianjiassistant.app.core.RecordStatus
import com.qianjiassistant.app.core.RuleMatcher
import com.qianjiassistant.app.core.ocr.AutoOcrThrottle
import com.qianjiassistant.app.core.ocr.OcrAutoPopPolicy
import com.qianjiassistant.app.core.ocr.OcrBillExtraction
import com.qianjiassistant.app.core.ocr.OcrBillParser
import com.qianjiassistant.app.core.ocr.OcrImageHashDedup
import com.qianjiassistant.app.core.ocr.OcrRecordGate
import com.qianjiassistant.app.core.ocr.OcrSpan
import com.qianjiassistant.app.core.toDraft
import com.qianjiassistant.app.data.LocalStore
import com.qianjiassistant.app.data.QianjiLauncher
import com.qianjiassistant.app.ocr.PaddleOcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object OcrCoordinator {
    private enum class Trigger { AUTO, MANUAL }

    private val busy = AtomicBoolean(false)
    private val imageDedup = OcrImageHashDedup(maxEntries = 32, cooldownMs = 8_000L)
    private val autoThrottle = AutoOcrThrottle(perWindowCooldownMs = 1_500L, globalIntervalMs = 1_200L)
    private var activeJob: Job? = null
    private val autoWorkerLock = Any()
    private var autoWorkerJob: Job? = null
    private val autoDirty = AtomicBoolean(false)
    @Volatile private var autoWindowId: Int = 0
    @Volatile private var autoActivityClass: String? = null
    @Volatile private var lastAutoStartMs: Long = 0L
    @Volatile private var dismissedOcrBillKey: String? = null
    @Volatile private var dismissedOcrPageSig: IntArray? = null
    @Volatile private var dismissedOcrAtMs: Long = 0L
    @Volatile private var dismissedOcrCooldownMs: Long = 0L

    @Volatile
    var lastFailureReasonForDebug: String = ""
        private set

    @Volatile
    var lastExtractionDebug: String = ""
        private set

    @Volatile
    var lastOcrDurationMs: Long = 0L
        private set

    @Volatile
    var lastPromptReason: String = ""
        private set

    private val promptShownTimestamps = HashMap<String, Long>()
    @Volatile private var lastSpecificFailurePromptAt: Long = 0L

    fun isBusy(): Boolean = busy.get()

    fun onLeftWeChat() {
        synchronized(autoWorkerLock) { autoWorkerJob?.cancel(); autoWorkerJob = null }
        autoDirty.set(false)
        WeChatAssistPill.dismiss()
        OcrFallbackPrompt.dismiss()
        dismissedOcrBillKey = null
        dismissedOcrPageSig = null
    }

    fun onNodeParseMissed(
        service: QianjiAccessibilityService,
        event: AccessibilityEvent,
        snapshot: NodeSnapshot?,
        settings: AppSettings,
        store: LocalStore,
        scope: CoroutineScope,
        isDebugSimulation: Boolean,
        allowAuto: Boolean = true,
        isWindowStateChanged: Boolean = false,
        windowId: Int = 0,
        activityClassName: String? = null,
    ) {
        if (ConfirmOverlayManager.isShowing()) return
        autoActivityClass = activityClassName
        if (com.qianjiassistant.app.core.BillTriggerValidator.isNonPaymentWeChatActivity(activityClassName) ||
            com.qianjiassistant.app.core.BillTriggerValidator.hasChatWindowNodes(snapshot)
        ) {
            autoDirty.set(false)
            lastExtractionDebug = "skipped_chat_or_main_activity"
            return
        }
        val now = System.currentTimeMillis()
        val windowKey = "wechat_$windowId"

        val positiveHint = hasPositiveBillHint(event, snapshot)
        val nodeTextsBlank = snapshot == null || snapshot.allTexts().isEmpty()
        if (settings.wechatOcrFallbackEnabled && (positiveHint || nodeTextsBlank) && allowAuto) {
            autoWindowId = windowId
            autoDirty.set(true)
            if (!busy.get() && now - lastAutoStartMs >= 1_200L && autoThrottle.allow(windowKey, now)) {
                startAutoRunNow(service, scope, store, windowId, isDebugSimulation)
            }
            ensureAutoWorker(service, scope, store, isDebugSimulation)
            return
        }

        if (!positiveHint) return
        if (!OcrFallbackPrompt.isShowing() && now - lastSpecificFailurePromptAt > 15_000L) {
            val lastShown = promptShownTimestamps[windowKey] ?: 0L
            if (now - lastShown > 25_000L) {
                promptShownTimestamps[windowKey] = now
                OcrFallbackPrompt.show(
                    service = service,
                    reasonSummary = "微信未向无障碍提供页面文字，未自动截屏。可点「截图识别」主动离线识别当前页，或「手动记账」。",
                    onRetryCapture = {
                        OcrFallbackPrompt.dismiss()
                        requestScreenshotOcr(service, service.serviceScope, store, manualClick = true)
                    },
                    onManual = {
                        OcrFallbackPrompt.dismiss()
                        ConfirmOverlayManager.showManual(service, "微信")
                    },
                )
            }
        }
    }

    private fun startAutoRunNow(
        service: QianjiAccessibilityService,
        scope: CoroutineScope,
        store: LocalStore,
        windowId: Int,
        isDebugSimulation: Boolean,
    ): Job? {
        lastAutoStartMs = System.currentTimeMillis()
        autoDirty.set(false)
        return launchScreenshotOcr(service, scope, store, Trigger.AUTO, isDebugSimulation, windowId)
    }

    private fun ensureAutoWorker(
        service: QianjiAccessibilityService,
        scope: CoroutineScope,
        store: LocalStore,
        isDebugSimulation: Boolean,
    ) {
        synchronized(autoWorkerLock) {
            if (autoWorkerJob?.isActive == true) return
            autoWorkerJob = scope.launch {
                var rounds = 0
                while (rounds < 6 && autoDirty.get()) {
                    val waitMs = (1_200L - (System.currentTimeMillis() - lastAutoStartMs)).coerceIn(350L, 1_200L)
                    delay(waitMs)
                    if (!autoDirty.get()) break
                    if (ConfirmOverlayManager.isShowing() || AutoSyncController.isRunning()) {
                        autoDirty.set(false)
                        break
                    }
                    if (busy.get()) continue
                    val rootNode = try { service.rootInActiveWindow } catch (_: Exception) { null }
                    val pkg = try { rootNode?.packageName?.toString() } catch (_: Exception) { null } finally { try { rootNode?.recycle() } catch (_: Exception) {} }
                    if (pkg != "com.tencent.mm") {
                        autoDirty.set(false)
                        break
                    }
                    val st = store.settings.value
                    if (!st.wechatOcrFallbackEnabled || !st.serviceEnabled || !st.autoRecognize ||
                        com.qianjiassistant.app.core.BillTriggerValidator.isNonPaymentWeChatActivity(autoActivityClass)
                    ) {
                        autoDirty.set(false)
                        break
                    }
                    if (System.currentTimeMillis() - lastAutoStartMs < 1_200L) continue
                    rounds++
                    val wid = autoWindowId
                    autoThrottle.allow("wechat_$wid", System.currentTimeMillis())
                    val job = startAutoRunNow(service, scope, store, wid, isDebugSimulation)
                    job?.join()
                }
                autoDirty.set(false)
            }
        }
    }

    fun requestScreenshotOcr(
        service: QianjiAccessibilityService,
        scope: CoroutineScope,
        store: LocalStore,
        manualClick: Boolean,
    ) {
        if (busy.get()) return
        autoDirty.set(false)
        if (manualClick) lastAutoStartMs = System.currentTimeMillis()
        launchScreenshotOcr(service, scope, store, if (manualClick) Trigger.MANUAL else Trigger.AUTO, false, 0)
    }

    private fun hasEnoughTextPixels(roi: Bitmap): Boolean {
        val step = 12
        var dark = 0
        var total = 0
        val yStart = (roi.height * 0.12f).toInt()
        for (y in yStart until roi.height step step) {
            for (x in step until (roi.width - step) step step) {
                val p = roi.getPixel(x, y)
                val luma = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                total++
                if (luma < 160) dark++
            }
        }
        return total > 0 && dark.toFloat() / total >= 0.004f
    }

    private fun launchScreenshotOcr(
        service: QianjiAccessibilityService,
        scope: CoroutineScope,
        store: LocalStore,
        trigger: Trigger,
        isDebugSimulation: Boolean,
        windowId: Int = 0,
    ): Job? {
        if (!busy.compareAndSet(false, true)) return null
        if (trigger == Trigger.AUTO) lastAutoStartMs = System.currentTimeMillis()

        val job = scope.launch {
            var roiToRecycle: Bitmap? = null
            var innerJob: Deferred<Triple<List<OcrSpan>, Long, Int>>? = null
            var innerCompletedNormally = false
            try {
                if (OcrFallbackPrompt.isShowing() || WeChatAssistPill.isShowing()) {
                    OcrFallbackPrompt.dismiss()
                    WeChatAssistPill.dismiss()
                    delay(420)
                } else {
                    delay(250)
                }
                val capture = OcrCapture.takeScreenshotOnce(service, timeoutMs = 4500L)
                if (capture is CaptureOutcome.Failure) {
                    lastFailureReasonForDebug = when {
                        capture.isTimeout -> "截图超时"
                        capture.isSecurityException -> "安全异常/支付保护拦截"
                        capture.errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "安全窗口禁止截屏"
                        else -> "系统或支付保护限制截图"
                    }
                    if (trigger == Trigger.MANUAL) {
                        handleFailure(service, trigger, "未获取到可用截图（${lastFailureReasonForDebug}）。安全窗口与系统支付保护不会被绕过。")
                    }
                    return@launch
                }

                val fullBmp = (capture as CaptureOutcome.Success).fullBitmap
                val roi: Bitmap = try {
                    if (OcrCapture.isBlackOrBlank(fullBmp)) {
                        lastFailureReasonForDebug = "黑屏或空白"
                        if (trigger == Trigger.MANUAL) {
                            handleFailure(service, trigger, "截图为黑屏或空白（可能被系统遮蔽）。未进行 OCR。")
                        }
                        return@launch
                    }
                    val top = (fullBmp.height * 0.07f).toInt().coerceAtLeast(0)
                    val bottom = (fullBmp.height * 0.75f).toInt().coerceAtMost(fullBmp.height)
                    Bitmap.createBitmap(fullBmp, 0, top, fullBmp.width, bottom - top)
                } finally {
                    if (!fullBmp.isRecycled) fullBmp.recycle()
                }
                roiToRecycle = roi
                if (trigger == Trigger.AUTO && !hasEnoughTextPixels(roi)) {
                    lastExtractionDebug = "skipped_loading_frame"
                    return@launch
                }
                val pageSig = roiSignature(roi)
                if (dismissedOcrBillKey != null) {
                    val oldSig = dismissedOcrPageSig
                    if (oldSig == null || !samePageSignature(oldSig, pageSig)) {
                        dismissedOcrBillKey = null
                        dismissedOcrPageSig = null
                    }
                }
                val imgHash = denseRoiHash(roi)
                if (trigger == Trigger.AUTO && imageDedup.shouldSkipImage(imgHash, System.currentTimeMillis())) {
                    lastExtractionDebug = "skipped_image_dedup"
                    return@launch
                }

                val settings = store.settings.value
                if (settings.debugSaveOcrSamples && (service.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                    kotlinx.coroutines.withContext(Dispatchers.IO) { saveDebugSample(roi) }
                }

                val nowMillis = System.currentTimeMillis()
                val ocrDeferred = async(Dispatchers.Default) {
                    try {
                        val run = PaddleOcrEngine.get(service).recognize(roi)
                        Triple(run.spans, run.durationMs, roi.height)
                    } finally {
                        if (!roi.isRecycled) roi.recycle()
                    }
                }
                innerJob = ocrDeferred

                val result = withTimeoutOrNull(10_000L) { ocrDeferred.await() }
                if (result == null) {
                    lastFailureReasonForDebug = "OCR超时"
                    if (trigger == Trigger.MANUAL) {
                        handleFailure(service, trigger, "离线 OCR 识别超时（10 秒），未生成账单。")
                    }
                    return@launch
                }
                innerCompletedNormally = true
                roiToRecycle = null

                val (spans, ocrMs, roiH) = result
                lastOcrDurationMs = ocrMs
                val extracted = OcrBillParser.parseWeChat(spans, nowMillis, roiHeightPx = roiH)
                lastExtractionDebug = if (extracted == null) "null" else "ok:amount=${extracted.amountCents},timeSet=${extracted.timeMillis != null},orderLen=${extracted.orderNo?.length ?: 0},conf=${"%.2f".format(extracted.confidence)}"
                if (extracted == null || !extracted.pageConfirmed) {
                    lastFailureReasonForDebug = "非支持账单页"
                    if (trigger == Trigger.AUTO) {
                        return@launch
                    }
                    handleFailure(
                        service, trigger,
                        "OCR 离线识别完成，但未识别到完整的账单字段（金额、商户、交易时间或交易终态），已丢弃结果。可点「手动记账」录入。",
                    )
                    return@launch
                }

                if (trigger == Trigger.AUTO && com.qianjiassistant.app.core.BillTriggerValidator.isNonPaymentWeChatActivity(autoActivityClass)) {
                    lastExtractionDebug = "skipped_chat_activity_before_show"
                    return@launch
                }

                lastFailureReasonForDebug = ""
                handleOcrBillSuccess(service, store, extracted, ocrMs, trigger, windowId, pageSig)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastFailureReasonForDebug = "异常"
                if (trigger == Trigger.MANUAL) {
                    handleFailure(service, trigger, "离线 OCR 运行异常（${e.javaClass.simpleName}），已安全回退。")
                }
            } finally {
                val r = roiToRecycle
                if (r != null && !r.isRecycled) r.recycle()
                val ij = innerJob
                if (ij != null && !innerCompletedNormally && !ij.isCompleted) {
                    ij.invokeOnCompletion { busy.set(false) }
                } else {
                    busy.set(false)
                }
            }
        }
        activeJob = job
        return job
    }

    private fun roiSignature(roi: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(roi, 96, 216, true)
        return try {
            val pixels = IntArray(96 * 216)
            small.getPixels(pixels, 0, 96, 0, 0, 96, 216)
            pixels
        } finally {
            small.recycle()
        }
    }

    private fun samePageSignature(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size || a.isEmpty()) return false
        var sumDiff = 0L
        for (i in a.indices) {
            val pa = a[i]; val pb = b[i]
            val la = (((pa shr 16) and 0xFF) * 299 + ((pa shr 8) and 0xFF) * 587 + (pa and 0xFF) * 114) / 1000
            val lb = (((pb shr 16) and 0xFF) * 299 + ((pb shr 8) and 0xFF) * 587 + (pb and 0xFF) * 114) / 1000
            sumDiff += kotlin.math.abs(la - lb)
        }
        return sumDiff.toDouble() / a.size <= 6.0
    }

    private fun markDismissedOcrHold(key: String, pageSig: IntArray, store: LocalStore) {
        dismissedOcrBillKey = key
        dismissedOcrPageSig = pageSig
        dismissedOcrAtMs = System.currentTimeMillis()
        val secs = store.settings.value.closeSuppressSeconds
        dismissedOcrCooldownMs = if (secs < 0) -1L else secs * 1000L
    }

    private fun denseRoiHash(roi: Bitmap): String {
        val small = Bitmap.createScaledBitmap(roi, 96, 216, true)
        return try {
            val pixels = IntArray(96 * 216)
            small.getPixels(pixels, 0, 96, 0, 0, 96, 216)
            val md = java.security.MessageDigest.getInstance("MD5")
            val buf = java.nio.ByteBuffer.allocate(pixels.size * 4)
            for (p in pixels) buf.putInt(p)
            val bytes = buf.array()
            md.digest(bytes).joinToString("") { "%02x".format(it) }
        } finally {
            small.recycle()
        }
    }

    private fun handleOcrBillSuccess(
        service: QianjiAccessibilityService,
        store: LocalStore,
        ex: OcrBillExtraction,
        ocrMs: Long,
        trigger: Trigger,
        windowId: Int,
        pageSig: IntArray,
    ) {
        val nowForKey = System.currentTimeMillis()
        val existingSameBill = OcrAutoPopPolicy.findExisting(store.records.value, ex)
        val tMillis = OcrAutoPopPolicy.anchoredTimeMillis(ex.timeMillis, existingSameBill, nowForKey)
        val dedupKey = OcrAutoPopPolicy.dedupKey(ex, existingSameBill, nowForKey)
        if (dismissedOcrBillKey != null && dismissedOcrBillKey != dedupKey) {
            dismissedOcrBillKey = null
            dismissedOcrPageSig = null
        }
        if (trigger == Trigger.AUTO && dismissedOcrBillKey == dedupKey) {
            val cd = dismissedOcrCooldownMs
            val expired = cd >= 0L && (System.currentTimeMillis() - dismissedOcrAtMs) >= cd
            if (!expired) {
                lastExtractionDebug = "skipped_dismissed_session:$windowId"
                return
            }
            dismissedOcrBillKey = null
            dismissedOcrPageSig = null
        }
        val settings = store.settings.value
        when (OcrAutoPopPolicy.resolveAction(existingSameBill, trigger == Trigger.AUTO)) {
            OcrAutoPopPolicy.ExistingAction.BLOCK_AUTO_POP -> {
                lastExtractionDebug = "skipped_existing_${existingSameBill!!.status.name}_auto"
                return
            }
            OcrAutoPopPolicy.ExistingAction.REOPEN_PENDING -> {
                ConfirmOverlayManager.show(
                    service, existingSameBill!!.id,
                    onClosedByUser = { markDismissedOcrHold(existingSameBill.dedupKey, pageSig, store) },
                    onIgnored = { markDismissedOcrHold(existingSameBill.dedupKey, pageSig, store) },
                )
                return
            }
            OcrAutoPopPolicy.ExistingAction.REPORT_ALREADY_RECORDED -> {
                store.emitMessage("该账单已有${existingSameBill!!.status.label}记录，未重复生成")
                return
            }
            OcrAutoPopPolicy.ExistingAction.CREATE_AND_SHOW -> Unit
        }
        store.removeOrderNoFromCache(ex.orderNo)
        store.removeDedupKeyFromCache(dedupKey)
        store.markOrderNoNew(ex.orderNo)
        store.markDedupNew(dedupKey)

        val match = RuleMatcher.match(
            rules = store.rules.value,
            merchant = ex.merchant,
            remark = ex.merchant,
            type = BillType.EXPENSE,
            settings = settings,
            payMethodAccount = "微信",
            lastBook = store.lastBookName(),
            lastAccount = store.lastAccountName(),
        )
        val forceConfirm = OcrRecordGate.mustForceConfirm(ex.confidence, ex.hasConflict || ex.timeMillis == null)
        val noteParts = ArrayList<String>()
        ex.conflictNote?.let { noteParts.add(it) }
        if (ex.timeMillis == null) noteParts.add("页面未识别到支付时间，已禁止静默提交，请核对时间")
        if (forceConfirm && ex.conflictNote.isNullOrBlank()) {
            noteParts.add("OCR 置信度 ${(ex.confidence * 100).toInt()}% 偏低，已禁止静默提交，请核对金额与商户")
        } else if (forceConfirm && ex.conflictNote != null) {
            noteParts.add("已禁止静默提交，请核对后手动保存")
        }

        val now = System.currentTimeMillis()
        val record = BillRecord(
            id = UUID.randomUUID().toString(),
            dedupKey = dedupKey,
            source = "微信",
            type = BillType.EXPENSE,
            amountCents = ex.amountCents,
            merchant = ex.merchant,
            payMethod = ex.payMethod,
            remark = ex.merchant,
            orderNo = ex.orderNo,
            timeMillis = tMillis,
            status = RecordStatus.PENDING,
            categoryPath = match.categoryPath,
            accountName = com.qianjiassistant.app.core.RuleMatcher.resolveAccountName(match.accountName.ifBlank { ex.payMethod.orEmpty() }, ex.payMethod, "微信", settings, store.accounts.value),
            accountName2 = null,
            bookName = match.bookName,
            tags = match.tags,
            useCategoryPicker = settings.useQianjiCategoryPicker && match.useCategoryPicker,
            updatedAt = now,
            sourceChannel = "OCR",
            ocrConfidence = ex.confidence,
            conflictNote = noteParts.joinToString("；").ifBlank { null },
        )
        if (!store.addRecord(record)) return

        if (settings.directSubmit && !forceConfirm) {
            QianjiLauncher.submitRecord(service, record.id, record.toDraft()) { msg ->
                store.emitMessage(msg)
                Notifier.notifyMessage(service, "OCR 自动提交结果", msg)
            }
        } else {
            Notifier.notifyPending(service, record)
            ConfirmOverlayManager.show(
                service, record.id,
                onClosedByUser = { markDismissedOcrHold(dedupKey, pageSig, store) },
                onIgnored = { markDismissedOcrHold(dedupKey, pageSig, store) },
            )
        }
        store.emitMessage("OCR 离线识别完成（${ocrMs}ms，置信度 ${(ex.confidence * 100).toInt()}%）")
    }

    private fun handleFailure(service: QianjiAccessibilityService, trigger: Trigger, message: String) {
        lastSpecificFailurePromptAt = System.currentTimeMillis()
        lastPromptReason = message
        OcrFallbackPrompt.show(
            service = service,
            reasonSummary = message,
            onRetryCapture = {
                OcrFallbackPrompt.dismiss()
                val svc = QianjiAccessibilityService.instance
                if (svc != null) {
                    requestScreenshotOcr(svc, svc.serviceScope, LocalStore.get(svc), manualClick = true)
                }
            },
            onManual = {
                OcrFallbackPrompt.dismiss()
                val svc = QianjiAccessibilityService.instance
                if (svc != null) {
                    ConfirmOverlayManager.showManual(svc, "微信")
                }
            },
        )
    }

    private fun hasPositiveBillHint(event: AccessibilityEvent, snapshot: NodeSnapshot?): Boolean {
        val texts = ArrayList<String>()
        event.text?.forEach { if (it != null) texts.add(it.toString()) }
        event.contentDescription?.let { texts.add(it.toString()) }
        event.className?.let { texts.add(it.toString()) }
        snapshot?.let {
            texts.add(it.viewId)
            texts.add(it.className)
            texts.addAll(it.allTexts().take(60))
        }
        return texts.any { t ->
            t.contains("支付成功") || t.contains("付款成功") || (t.length < 40 && (t.contains("交易成功") || t.contains("账单详情") || t.contains("交易详情"))) ||
                (t.length < 120 && (t.contains("收银台") || t.contains("支付结果") || t.contains("付款结果") || t.contains("PaySuccess")))
        }
    }

    private fun saveDebugSample(roi: Bitmap) {
        try {
            val svc = QianjiAccessibilityService.instance ?: return
            val dir = File(svc.filesDir, "ocr_debug").apply { mkdirs() }
            dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(4)?.forEach { it.delete() }
            val out = File(dir, "sample_${System.currentTimeMillis()}.png")
            FileOutputStream(out).use { roi.compress(Bitmap.CompressFormat.PNG, 90, it) }
        } catch (_: Exception) {
        }
    }

    fun writeDebugState(context: android.content.Context) {
        val json = org.json.JSONObject()
            .put("busy", busy.get())
            .put("promptShowing", OcrFallbackPrompt.isShowing())
            .put("promptReason", lastPromptReason)
            .put("lastFailure", lastFailureReasonForDebug)
            .put("confirmShowing", ConfirmOverlayManager.isShowing())
            .put("convertError", OcrCapture.lastConvertError)
            .put("extraction", lastExtractionDebug)
            .put("ocrMs", lastOcrDurationMs)
            .put("dismissHold", dismissedOcrBillKey != null)
            .toString()
        context.getSharedPreferences("qianji_assistant_store", android.content.Context.MODE_PRIVATE)
            .edit().putString("debug_ocr_state", json).commit()
    }

    fun clearSavedDebugSamples(context: android.content.Context) {
        File(context.filesDir, "ocr_debug").listFiles()?.forEach { it.delete() }
    }

    fun cancel(scope: CoroutineScope) {
        synchronized(autoWorkerLock) { autoWorkerJob?.cancel(); autoWorkerJob = null }
        autoDirty.set(false)
        activeJob?.cancel()
        activeJob = null
        OcrFallbackPrompt.dismiss()
        WeChatAssistPill.dismiss()
    }
}
