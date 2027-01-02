package com.qianjiassistant.app.core.shopping

internal fun scoreShoppingWindow(labeledCount: Int, active: Boolean, areaScore: Int): Long =
    labeledCount.coerceAtMost(600).toLong() * 10_000L + (if (active) 500L else 0L) + areaScore.coerceAtLeast(0)

class ShoppingMergeCoordinator(
    private val debounceMs: Long = 300L,
    private val maxDirtyPasses: Int = 5,
) {
    data class State(
        val running: Boolean,
        val timerPending: Boolean,
        val timerId: Long,
        val passId: Long,
        val dirty: Boolean,
        val dirtyStreak: Int,
        val windowId: Int,
    )

    sealed interface Effect {
        data class CancelTimer(val timerId: Long) : Effect
        data class CancelBurst(val passId: Long) : Effect
        data class ScheduleTimer(val timerId: Long, val delayMs: Long) : Effect
    }

    private val states = HashMap<String, State>()
    private var seq = 0L

    @Synchronized
    fun onEvent(key: String, windowId: Int, isWindowStateChanged: Boolean): List<Effect> {
        val prev = states[key]
        if (isWindowStateChanged) {
            val newTimerId = ++seq
            states[key] = State(
                running = true,
                timerPending = true,
                timerId = newTimerId,
                passId = prev?.passId ?: 0L,
                dirty = false,
                dirtyStreak = 0,
                windowId = windowId,
            )
            val effects = ArrayList<Effect>()
            if (prev != null) {
                effects.add(Effect.CancelTimer(prev.timerId))
                effects.add(Effect.CancelBurst(prev.passId))
            }
            effects.add(Effect.ScheduleTimer(newTimerId, debounceMs))
            return effects
        }
        if (prev == null || !prev.running) {
            val newTimerId = ++seq
            states[key] = State(
                running = true,
                timerPending = true,
                timerId = newTimerId,
                passId = prev?.passId ?: 0L,
                dirty = false,
                dirtyStreak = 0,
                windowId = windowId,
            )
            return listOf(Effect.ScheduleTimer(newTimerId, debounceMs))
        }
        if (prev.timerPending) {
            states[key] = prev.copy(windowId = windowId)
            return emptyList()
        }
        states[key] = prev.copy(dirty = true, windowId = windowId)
        return emptyList()
    }

    @Synchronized
    fun onTimerFired(key: String, timerId: Long): Long? {
        val st = states[key] ?: return null
        if (!st.timerPending || st.timerId != timerId) return null
        val newPassId = ++seq
        states[key] = st.copy(timerPending = false, passId = newPassId)
        return newPassId
    }

    @Synchronized
    fun onPassFinished(key: String, passId: Long, continueBurst: Boolean): Long? {
        val st = states[key] ?: return null
        if (st.passId != passId) return null
        if (st.dirty && continueBurst && st.dirtyStreak < maxDirtyPasses) {
            val nextPassId = ++seq
            states[key] = st.copy(dirty = false, dirtyStreak = st.dirtyStreak + 1, passId = nextPassId)
            return nextPassId
        }
        states[key] = st.copy(running = false, timerPending = false, dirty = false, dirtyStreak = 0)
        return null
    }

    @Synchronized
    fun releaseIfStillCurrent(key: String, passId: Long) {
        val st = states[key] ?: return
        if (st.passId == passId && !st.timerPending) {
            states[key] = st.copy(running = false, timerPending = false, dirty = false, dirtyStreak = 0)
        }
    }

    @Synchronized
    fun peek(key: String): State? = states[key]

    @Synchronized
    fun clearAll() {
        states.clear()
    }
}
