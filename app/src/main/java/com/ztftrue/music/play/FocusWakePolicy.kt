package com.ztftrue.music.play

/** Main-thread only. Media3 still owns the lock and handles pause, idle and offload. */
internal class FocusWakePolicy(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val setLocalWakeMode: (Boolean) -> Unit
) {
    private var pending: Runnable? = null
    private var disabled = false

    fun onSuppressionChanged(transientLoss: Boolean) {
        if (!transientLoss) {
            clearTimer()
            if (disabled) {
                disabled = false
                setLocalWakeMode(true)
            }
            return
        }
        if (pending != null || disabled) return
        val timeout = object : Runnable {
            override fun run() {
                if (pending !== this) return
                pending = null
                disabled = true
                setLocalWakeMode(false)
            }
        }
        pending = timeout
        schedule(timeout, 3_000L)
    }

    fun clearTimer() {
        val timeout = pending ?: return
        pending = null
        cancel(timeout)
    }
}
