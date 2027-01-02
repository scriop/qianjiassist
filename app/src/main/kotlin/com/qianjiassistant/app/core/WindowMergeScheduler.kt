package com.qianjiassistant.app.core

object PayPassGate {
    fun shouldDeliver(
        expectedGeneration: Long,
        currentGeneration: Long,
        expectedWindowStateSeq: Long,
        currentWindowStateSeq: Long,
        targetPackageInForeground: Boolean,
        windowStillExists: Boolean,
        relaxForParsed: Boolean = false,
    ): Boolean {
        val passIdentityOk = relaxForParsed ||
            (expectedGeneration == currentGeneration && expectedWindowStateSeq == currentWindowStateSeq)
        return passIdentityOk && targetPackageInForeground && windowStillExists
    }
}

class WindowMergeScheduler(
    private val firstDelayMs: Long = 50L,
    private val contentDelayMs: Long = 60L,
    private val retryIntervalMs: Long = 120L,
    private val retryBudgetMs: Long = 1_200L,
) {
    class State(
        var latestSeq: Long = 0L,
        var generation: Long = 0L,
        var windowStateSeq: Long = 0L,
        var timerPending: Boolean = false,
        var timerDeadlineMs: Long = 0L,
        var timerIsRetry: Boolean = false,
        var running: Boolean = false,
        var runningPassToken: Long = 0L,
        var runningStartedAtMs: Long = 0L,
        var dirty: Boolean = false,
        var firstSeenAtMs: Long = 0L,
        var lastAttemptAtMs: Long = 0L,
        var retryStartedAtMs: Long = 0L,
        var retryAttempts: Int = 0,
        var suppressUntilWindowChange: Boolean = false,
    )

    data class RejectDecision(val retryDelayMs: Long?, val shouldPrompt: Boolean)
    data class PassTicket(val key: String, val generation: Long, val windowStateSeq: Long, val seq: Long, val passToken: Long = 0L)

    private val states = HashMap<String, State>()
    private var genCounter = 0L
    private var passTokenCounter = 0L

    fun peekState(key: String): State? = synchronized(this) { states[key] }

    fun onEvent(key: String, isWindowStateChanged: Boolean, nowMs: Long): Long? = synchronized(this) {
        val st = states.getOrPut(key) { State(firstSeenAtMs = nowMs, generation = nextGen(), windowStateSeq = 0L) }
        if (isWindowStateChanged) {
            st.windowStateSeq++
            st.suppressUntilWindowChange = false
            st.retryStartedAtMs = 0L
            st.retryAttempts = 0
            if (st.timerPending && st.timerIsRetry) {
                st.timerPending = false
                st.timerIsRetry = false
                st.generation = nextGen()
            }
        }
        st.latestSeq++
        if (st.suppressUntilWindowChange) return null
        if (st.timerPending || st.running) {
            st.dirty = true
            return null
        }
        val delay = if (isWindowStateChanged) firstDelayMs else contentDelayMs
        st.timerPending = true
        st.timerIsRetry = false
        st.timerDeadlineMs = nowMs + delay
        delay
    }

    private fun nextGen(): Long = ++genCounter

    fun onTimerFired(key: String, nowMs: Long): PassTicket? = synchronized(this) {
        val st = states[key] ?: return null
        if (!st.timerPending) return null
        st.timerPending = false
        st.timerIsRetry = false
        if (st.suppressUntilWindowChange) return null
        if (st.running) {
            st.dirty = true
            return null
        }
        st.running = true
        st.dirty = false
        st.lastAttemptAtMs = nowMs
        st.runningStartedAtMs = nowMs
        st.runningPassToken = ++passTokenCounter
        PassTicket(key, st.generation, st.windowStateSeq, st.latestSeq, st.runningPassToken)
    }

    private fun State.ownsRunning(passToken: Long): Boolean = passToken == 0L || runningPassToken == passToken

    fun onPassDropped(key: String, passToken: Long = 0L): Boolean = synchronized(this) {
        val st = states[key] ?: return false
        if (st.ownsRunning(passToken)) st.running = false
        val needFollowUp = st.dirty && !st.timerPending && !st.suppressUntilWindowChange
        if (st.ownsRunning(passToken) || passToken == 0L) st.dirty = false
        needFollowUp && passToken == 0L
    }

    fun ensureRunningCleared(key: String, passToken: Long) = synchronized(this) {
        val st = states[key] ?: return@synchronized
        if (st.running && st.runningPassToken == passToken) st.running = false
    }

    fun onWatchdogTimeout(key: String, passToken: Long, nowMs: Long, timeoutMs: Long = 3_500L): Boolean = synchronized(this) {
        val st = states[key] ?: return false
        if (!st.running || st.runningPassToken != passToken) return false
        if (nowMs - st.runningStartedAtMs < timeoutMs) return false
        st.running = false
        st.dirty = false
        st.timerPending = false
        st.generation = nextGen()
        true
    }

    fun scheduleVerificationPassIfIdle(key: String, delayMs: Long, nowMs: Long): Long? = synchronized(this) {
        val st = states[key] ?: return null
        if (st.timerPending || st.suppressUntilWindowChange) return null
        st.timerPending = true
        st.timerIsRetry = false
        st.timerDeadlineMs = nowMs + delayMs
        delayMs
    }

    fun isCurrentGeneration(key: String, generation: Long): Boolean =
        synchronized(this) { states[key]?.generation == generation }

    fun currentWindowStateSeq(key: String): Long = synchronized(this) { states[key]?.windowStateSeq ?: -1L }

    fun onWindowLeft(key: String) = synchronized(this) {
        val st = states[key]
        st?.generation = nextGen()
        st?.timerPending = false
        st?.timerIsRetry = false
        st?.dirty = false
        states.remove(key)
    }

    fun onTerminalOutcome(key: String, suppressMoreUntilWindowChange: Boolean, passToken: Long = 0L): Boolean = synchronized(this) {
        val st = states[key] ?: return false
        if (st.ownsRunning(passToken)) st.running = false
        st.dirty = false
        st.retryStartedAtMs = 0L
        st.retryAttempts = 0
        st.timerIsRetry = false
        if (suppressMoreUntilWindowChange) st.suppressUntilWindowChange = true
        val hadTimer = st.timerPending
        if (hadTimer) {
            st.timerPending = false
            st.generation = nextGen()
        }
        hadTimer
    }

    fun onRejectedOutcome(key: String, nowMs: Long, passToken: Long = 0L): RejectDecision = synchronized(this) {
        val st = states[key] ?: return RejectDecision(null, false)
        if (st.ownsRunning(passToken)) st.running = false
        if (st.retryStartedAtMs <= 0L) st.retryStartedAtMs = nowMs
        if (nowMs - st.retryStartedAtMs >= retryBudgetMs) {
            st.retryStartedAtMs = 0L
            st.retryAttempts = 0
            return RejectDecision(retryDelayMs = null, shouldPrompt = true)
        }
        st.retryAttempts++
        if (st.timerPending) return RejectDecision(retryDelayMs = null, shouldPrompt = false)
        st.timerPending = true
        st.timerIsRetry = true
        st.timerDeadlineMs = nowMs + retryIntervalMs
        RejectDecision(retryDelayMs = retryIntervalMs, shouldPrompt = false)
    }

    fun clearAll() = synchronized(this) {
        states.clear()
    }
}
