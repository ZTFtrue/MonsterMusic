package com.ztftrue.music.play

internal data class GainKey(val path: String, val mode: Int, val preamp: Float)

// Main-thread confined. Tag I/O may finish after a seek or a settings change.
internal class ReplayGainSwitch {
    private var generation = 0L
    private var current: GainKey? = null
    private var next: Pair<GainKey, Float>? = null

    suspend fun select(key: GainKey?, read: suspend (GainKey) -> Float, apply: (Float) -> Unit) {
        val ticket = ++generation
        val cached = next?.takeIf { it.first == key }
        next = null
        val changed = current?.path != key?.path
        current = key
        if (key == null || cached != null) {
            apply(cached?.second ?: 0f)
            return
        }
        // Never leave an unrelated track's boost active during a cache miss.
        if (changed) apply(0f)
        val gain = read(key)
        if (ticket == generation) apply(gain)
    }

    suspend fun preload(key: GainKey, read: suspend (GainKey) -> Float) {
        val ticket = generation
        val gain = read(key)
        if (ticket == generation) next = key to gain
    }
}
