package com.qianjiassistant.app.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SubmitQueue(
    private val minIntervalMs: Long = QianjiContract.MIN_INTERVAL_MS,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    private var lastStartAt: Long? = null

    suspend fun <T> submit(action: suspend () -> T): T = mutex.withLock {
        val last = lastStartAt
        if (last != null) {
            val elapsed = now() - last
            if (elapsed < minIntervalMs) {
                sleep(minIntervalMs - elapsed)
            }
        }
        lastStartAt = now()
        action()
    }
}
