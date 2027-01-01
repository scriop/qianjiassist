package com.qianjiassistant.app.core

/**
 * Page-level session anti-repeat tracker (inspired by BillSessionTracker design; pure Kotlin for unit tests).
 *
 * Persistent order/feature deduplication is supplied via callbacks backed by LocalStore on device,
 * and never relies solely on short cooldown timers.
 */
class BillSessionTracker(
    private val maxSessions: Int = 64,
) {
    data class Session(
        val windowId: Int,
        val source: String,
        val fingerprint: String,
        val merchant: String,
        val amountCents: Long,
        var popupShown: Boolean = false,
        var handled: Boolean = false,
        var ignored: Boolean = false,
        var recordId: String? = null,
        var orderNo: String? = null,
        var lastPopupAtMs: Long = 0L,
        var lastTouchedAtMs: Long = 0L,
    )

    sealed class Decision {
        data class CreateNew(val orderNo: String?) : Decision()
        data class ReshowExisting(val recordId: String, val freshClickAtMs: Long) : Decision()
        data class EnrichExistingOrder(val recordId: String, val orderNo: String) : Decision()
        data object Silent : Decision()
    }

    private val sessions = LinkedHashMap<String, Session>()
    private var generation = 0L

    private fun key(source: String, windowId: Int): String = "$source|$windowId"

    val sessionCount: Int get() = synchronized(sessions) { sessions.size }

    fun clearAllSessions() = synchronized(sessions) { sessions.clear() }

    fun clearSession(source: String, windowId: Int) = synchronized(sessions) {
        sessions.remove(key(source, windowId))
    }

    fun getSession(source: String, windowId: Int): Session? = synchronized(sessions) { sessions[key(source, windowId)] }

    /**
     * System overlays (status bar, notification shade, IME, floating mini-window overlays) never clear sessions.
     */
    fun isSystemOverlayEvent(packageName: String?, isApplicationWindow: Boolean): Boolean {
        if (!isApplicationWindow) return true
        val pkg = packageName.orEmpty()
        return pkg == "com.android.systemui" || pkg == "android" ||
            pkg.contains("inputmethod", ignoreCase = true) || pkg.contains("sogou", ignoreCase = true) ||
            pkg.contains("baidu.input", ignoreCase = true)
    }

    fun onSystemOverlayEvent() {
        // Intentionally a no-op: system overlay appearances must not clear page sessions.
    }

    fun onListPage(source: String, windowId: Int, nowMs: Long) = synchronized(sessions) {
        // Keep prior popupShown / handled / ignored flags for this window so returning to list
        // and scrolling cannot resurrect already-handled or closed detail sessions.
        val existing = sessions[key(source, windowId)]
        if (existing != null) existing.lastTouchedAtMs = nowMs
    }

    fun onNonBillActivity(source: String) = synchronized(sessions) {
        sessions.entries.removeAll { it.value.source == source }
    }

    fun bindRecord(source: String, windowId: Int, recordId: String, orderNo: String?) {
        synchronized(sessions) {
            val s = sessions[key(source, windowId)] ?: return
            s.recordId = recordId
            s.orderNo = orderNo ?: s.orderNo
            s.popupShown = true
        }
    }

    fun markHandled(source: String, windowId: Int) = synchronized(sessions) {
        sessions[key(source, windowId)]?.let { it.handled = true; it.popupShown = true }
    }

    fun markIgnored(source: String, windowId: Int) = synchronized(sessions) {
        sessions[key(source, windowId)]?.let { it.ignored = true; it.popupShown = true }
    }

    fun markClosed(source: String, windowId: Int) = synchronized(sessions) {
        sessions[key(source, windowId)]?.let { it.popupShown = true }
    }

    fun evaluateDetail(
        payment: ParsedPayment,
        windowId: Int,
        nowMs: Long,
        candidate: RowCandidateContext?,
        isOrderNoFresh: (String) -> Boolean,
        isFeatureKeyFresh: (String) -> Boolean,
    ): Decision = synchronized(sessions) {
        val k = key(payment.source, windowId)
        val fp = PaymentRecognitionEngine.fingerprintOf(payment)
        val s = sessions[k]
        val touch = nowMs

        if (s != null) s.lastTouchedAtMs = touch

        if (s != null && s.fingerprint == fp) {
            // Same detail page in same window (e.g. user scrolled down exposing 订单号).
            val orderNoNow = payment.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
            if (orderNoNow != null && s.orderNo.isNullOrEmpty() &&
                s.merchant == payment.merchant.trim() && s.amountCents == payment.amountCents
            ) {
                isOrderNoFresh(orderNoNow)
                s.orderNo = orderNoNow
                val rid = s.recordId
                if (rid != null && !s.ignored) {
                    return Decision.EnrichExistingOrder(rid, orderNoNow)
                }
            }
            val freshClickAfterDismiss = candidate != null &&
                candidate.source == payment.source &&
                candidate.capturedAtMs > s.lastPopupAtMs + 150L &&
                (nowMs - candidate.capturedAtMs) in 0..30_000L

            if (freshClickAfterDismiss && !s.ignored && !s.handled && s.recordId != null) {
                s.lastPopupAtMs = nowMs
                return Decision.ReshowExisting(s.recordId!!, nowMs)
            }
            // Same windowId after close/dismiss and scrolling never re-pops.
            return Decision.Silent
        }

        // Different bill fingerprint (or new windowId): persistent order number dedup first.
        val cleanOrder = payment.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
        if (cleanOrder != null && !isOrderNoFresh(cleanOrder)) {
            return Decision.Silent
        }
        val dedupKey = Dedup.key(
            source = payment.source,
            type = payment.type,
            amountCents = payment.amountCents,
            merchant = payment.merchant,
            timeMillis = payment.timeMillis,
            orderNo = cleanOrder,
            hasExplicitTime = payment.hasExplicitTime,
        )
        if (cleanOrder == null && !isFeatureKeyFresh(dedupKey)) {
            return Decision.Silent
        }

        val newSession = Session(
            windowId = windowId,
            source = payment.source,
            fingerprint = fp,
            merchant = payment.merchant.trim(),
            amountCents = payment.amountCents,
            popupShown = true,
            handled = false,
            ignored = false,
            orderNo = cleanOrder,
            lastPopupAtMs = nowMs,
            lastTouchedAtMs = touch,
        )
        sessions[k] = newSession
        trimIfNeeded()
        return Decision.CreateNew(cleanOrder)
    }

    fun evaluatePaySuccessPage(
        payment: ParsedPayment,
        windowId: Int,
        nowMs: Long,
        isOrderNoFresh: (String) -> Boolean,
        isFeatureKeyFresh: (String) -> Boolean,
    ): Decision {
        val cleanOrder = payment.orderNo?.trim().takeUnless { it.isNullOrEmpty() }
        if (cleanOrder != null && !isOrderNoFresh(cleanOrder)) return Decision.Silent
        val dedupKey = Dedup.key(
            source = payment.source,
            type = payment.type,
            amountCents = payment.amountCents,
            merchant = payment.merchant,
            timeMillis = payment.timeMillis,
            orderNo = cleanOrder,
            hasExplicitTime = payment.hasExplicitTime,
        )
        if (!isFeatureKeyFresh(dedupKey)) return Decision.Silent
        val k = key(payment.source, windowId)
        val fp = PaymentRecognitionEngine.fingerprintOf(payment)
        synchronized(sessions) {
            val old = sessions[k]
            if (old != null && old.fingerprint == fp && old.popupShown) return Decision.Silent
            sessions[k] = Session(
                windowId = windowId, source = payment.source, fingerprint = fp,
                merchant = payment.merchant.trim(), amountCents = payment.amountCents,
                popupShown = true, orderNo = cleanOrder, lastPopupAtMs = nowMs, lastTouchedAtMs = nowMs,
            )
            trimIfNeeded()
        }
        return Decision.CreateNew(cleanOrder)
    }

    private fun trimIfNeeded() {
        while (sessions.size > maxSessions) {
            val oldest = sessions.entries.minByOrNull { it.value.lastTouchedAtMs } ?: break
            sessions.remove(oldest.key)
        }
    }
}

class ClosedPageSuppression {
    data class Hold(val billKey: String, val orderNo: String?, val windowId: Int, val closedAtMs: Long, val cooldownMs: Long)
    private val holds = HashMap<String, Hold>()

    @Synchronized
    fun markClosed(source: String, billKey: String, orderNo: String?, windowId: Int, nowMs: Long, cooldownMs: Long) {
        holds[source] = Hold(billKey, orderNo?.trim().takeUnless { it.isNullOrEmpty() }, windowId, nowMs, cooldownMs)
    }

    @Synchronized
    fun hasHold(source: String): Boolean = holds.containsKey(source)

    @Synchronized
    fun onListOrNonBillPage(source: String, isWindowStateChanged: Boolean, nowMs: Long) {
        val h = holds[source] ?: return
        if (isWindowStateChanged && nowMs - h.closedAtMs > 1_200L) holds.remove(source)
    }

    @Synchronized
    fun shouldSuppress(source: String, billKey: String, orderNo: String?, windowId: Int, candidate: RowCandidateContext?, nowMs: Long): Boolean {
        val h = holds[source] ?: return false
        val cleanOrder = orderNo?.trim().takeUnless { it.isNullOrEmpty() }
        val sameBill = h.billKey == billKey || (h.orderNo != null && h.orderNo == cleanOrder)
        val freshClick = candidate != null && candidate.source == source &&
            candidate.capturedAtMs > h.closedAtMs + 150L && (nowMs - candidate.capturedAtMs) in 0..30_000L
        val newWindow = windowId >= 0 && windowId != h.windowId
        if (!sameBill || freshClick || newWindow) {
            holds.remove(source)
            return false
        }
        if (h.cooldownMs < 0L || nowMs - h.closedAtMs < h.cooldownMs) return true
        holds.remove(source)
        return false
    }

    @Synchronized
    fun clear(source: String) {
        holds.remove(source)
    }
}

/**
 * Persistent FIFO string set with snapshot/restore for process restarts; pure Kotlin.
 */
class PersistentStringSet(initial: Collection<String> = emptyList(), private val maxEntries: Int = 5000) {
    private val items = LinkedHashSet<String>()
    private val lock = Any()

    init { items.addAll(initial.toList().takeLast(maxEntries)) }

    fun markIfNew(value: String): Boolean = synchronized(lock) {
        if (value.isBlank()) return true
        if (!items.add(value)) return false
        while (items.size > maxEntries) items.remove(items.first())
        true
    }

    fun contains(value: String): Boolean = synchronized(lock) { items.contains(value) }
    fun snapshot(): List<String> = synchronized(lock) { items.toList() }
}
