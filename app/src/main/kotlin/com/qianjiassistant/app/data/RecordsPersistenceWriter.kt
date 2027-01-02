package com.qianjiassistant.app.data

import com.qianjiassistant.app.core.BillRecord
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

internal class RecordsPersistenceWriter(
    private val debounceMs: Long = 400L,
    private val maxCoalesceWaitMs: Long = 1_200L,
    private val latestListProvider: () -> List<BillRecord>,
    private val sink: (String) -> Unit,
) {
    private val ioLock = Any()
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "localstore-records-io").apply { isDaemon = true }
    }
    private var timerScheduled = false
    private var firstDirtyAtMs = 0L
    private var persistedGeneration = 0L
    private var generation = 0L
    private var closed = false

    fun onRecordsChanged() {
        synchronized(ioLock) {
            if (closed) return
            generation++
            if (timerScheduled) return
            timerScheduled = true
            val now = System.currentTimeMillis()
            firstDirtyAtMs = now
            executor.schedule({ runCoalescedWrite() }, debounceMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun runCoalescedWrite() {
        synchronized(ioLock) {
            timerScheduled = false
            if (closed) return
        }
        writeLatestSnapshot()
    }

    private fun writeLatestSnapshot(): Boolean {
        val pair = synchronized(ioLock) {
            if (closed) return false
            val gen = generation
            if (gen <= persistedGeneration) return true
            Pair(gen, latestListProvider())
        }
        val gen = pair.first
        val json = billRecordsToJson(pair.second)
        val alreadyNewer = synchronized(ioLock) {
            if (closed || gen < persistedGeneration) true else {
                persistedGeneration = gen
                if (generation <= gen) firstDirtyAtMs = 0L
                false
            }
        }
        if (alreadyNewer) return true
        sink(json)
        return true
    }

    fun executeIo(task: () -> Unit) {
        synchronized(ioLock) {
            if (closed) return
            executor.execute {
                try {
                    task()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun flushBlocking(timeoutMs: Long = 800L): Boolean {
        val f = try {
            synchronized(ioLock) {
                if (closed) return false
                executor.submit(java.util.concurrent.Callable {
                    writeLatestSnapshot()
                    true
                })
            }
        } catch (_: Exception) {
            return false
        }
        return try {
            f.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            false
        }
    }

    fun close(timeoutMs: Long = 800L) {
        flushBlocking(timeoutMs)
        synchronized(ioLock) { closed = true }
        executor.shutdown()
    }
}
