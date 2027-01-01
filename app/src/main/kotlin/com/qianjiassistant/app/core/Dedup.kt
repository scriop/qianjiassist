package com.qianjiassistant.app.core

object Dedup {
    fun key(
        source: String,
        type: BillType,
        amountCents: Long,
        merchant: String,
        timeMillis: Long,
        orderNo: String?,
        hasExplicitTime: Boolean = true,
    ): String {
        val cleanOrder = orderNo?.trim().orEmpty()
        return if (cleanOrder.isNotEmpty()) {
            "$source|ORDER|$cleanOrder"
        } else {
            val timePart = if (hasExplicitTime) TimeFormats.format(timeMillis) else TimeFormats.minuteKey(timeMillis)
            "$source|PAGE|${type.code}|$amountCents|${merchant.trim()}|$timePart"
        }
    }
}

class DedupTracker(initial: Collection<String> = emptyList(), private val maxEntries: Int = 10_000) {
    private val order = LinkedHashSet<String>()
    private val lock = Any()

    init {
        order.addAll(initial.toList().takeLast(maxEntries))
    }

    fun markIfNew(key: String): Boolean = synchronized(lock) {
        if (order.contains(key)) return false
        order.add(key)
        while (order.size > maxEntries) {
            val first = order.first()
            order.remove(first)
        }
        true
    }

    fun snapshot(): List<String> = synchronized(lock) { order.toList() }

    fun remove(key: String): Boolean = synchronized(lock) { order.remove(key) }

    fun clear() = synchronized(lock) { order.clear() }
}
