package com.qianjiassistant.app.data

import android.content.Context
import com.qianjiassistant.app.core.shopping.OrderCandidate
import com.qianjiassistant.app.core.shopping.OrderHandleHistory
import com.qianjiassistant.app.core.shopping.ShoppingPlatform

class ShoppingHistoryStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean(KEY_RESET_LEGACY_AUTO_MARKS, false)) {
            prefs.edit().remove(KEY_HANDLED).putBoolean(KEY_RESET_LEGACY_AUTO_MARKS, true).commit()
        }
    }

    fun load(nowMs: Long = System.currentTimeMillis()): OrderHandleHistory {
        val raw = prefs.getStringSet(KEY_HANDLED, emptySet()) ?: emptySet()
        return OrderHandleHistory.fromStrings(raw, nowMs)
    }

    fun markHandled(key: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val history = load(nowMs)
            history.mark(key, nowMs)
            prefs.edit().putStringSet(KEY_HANDLED, history.toStrings()).apply()
        }
    }

    fun isHandled(key: String, nowMs: Long = System.currentTimeMillis()): Boolean = load(nowMs).isHandled(key, nowMs)

    fun removeKey(key: String) {
        synchronized(lock) {
            val raw = prefs.getStringSet(KEY_HANDLED, emptySet()) ?: emptySet()
            val filtered = raw.filterNot { it.startsWith("$key|") }.toSet()
            if (filtered.size != raw.size) prefs.edit().putStringSet(KEY_HANDLED, filtered).apply()
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_HANDLED).apply()
    }

    companion object {
        private const val PREFS_NAME = "qianji_shopping_history"
        private const val KEY_HANDLED = "handled_keys"
        private const val KEY_RESET_LEGACY_AUTO_MARKS = "reset_legacy_auto_marks_v2_done"
        private val lock = Any()

        @Volatile
        private var instance: ShoppingHistoryStore? = null

        fun get(context: Context): ShoppingHistoryStore = instance ?: synchronized(this) {
            instance ?: ShoppingHistoryStore(context.applicationContext).also { instance = it }
        }

        fun keyFor(platform: ShoppingPlatform, candidate: OrderCandidate): String {
            val orderNo = candidate.orderNo?.trim().orEmpty()
            return if (orderNo.isNotEmpty()) {
                "${platform.pkg}|ORDER|$orderNo"
            } else {
                "${platform.pkg}|FP|${candidate.amountCents}|${candidate.remark.take(16)}"
            }
        }
    }
}
