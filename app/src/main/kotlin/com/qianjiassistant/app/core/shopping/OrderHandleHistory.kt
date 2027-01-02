package com.qianjiassistant.app.core.shopping

class OrderHandleHistory private constructor(private val handledAt: MutableMap<String, Long>) {
    constructor() : this(mutableMapOf())

    fun mark(key: String, nowMs: Long = System.currentTimeMillis()) {
        handledAt[key] = nowMs
        trimToMax()
    }

    fun isHandled(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val ts = handledAt[key] ?: return false
        if (nowMs - ts > TTL_MS) {
            handledAt.remove(key)
            return false
        }
        return true
    }

    fun toStrings(): Set<String> = handledAt.map { "${it.key}|${it.value}" }.toSet()

    private fun trimToMax() {
        if (handledAt.size <= MAX_ENTRIES) return
        val keep = handledAt.entries.sortedByDescending { it.value }.take(MAX_ENTRIES).map { it.key }.toSet()
        val iterator = handledAt.keys.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() !in keep) iterator.remove()
        }
    }

    companion object {
        const val TTL_MS: Long = 7L * 24 * 3600 * 1000
        const val MAX_ENTRIES: Int = 500

        fun fromStrings(items: Collection<String>, nowMs: Long = System.currentTimeMillis()): OrderHandleHistory {
            val map = mutableMapOf<String, Long>()
            for (item in items) {
                val sep = item.lastIndexOf('|')
                if (sep <= 0) continue
                val key = item.substring(0, sep)
                val ts = item.substring(sep + 1).toLongOrNull() ?: continue
                if (nowMs - ts > TTL_MS) continue
                val prev = map[key]
                if (prev == null || ts > prev) map[key] = ts
            }
            val history = OrderHandleHistory(map)
            history.trimToMax()
            return history
        }
    }
}
