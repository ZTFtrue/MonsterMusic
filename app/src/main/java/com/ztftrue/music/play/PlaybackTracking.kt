package com.ztftrue.music.play

import com.ztftrue.music.sqlData.Listen
import java.util.UUID

internal data class QueueResume(val ordinals: List<Int>, val index: Int, val positionMs: Long)

// Preserve duplicate occurrences. If the saved item disappeared, start the
// next available song at zero, falling back to the first at the end.
internal fun resolveQueue(ids: List<Long>, cursor: Int, position: Long, exists: (Long) -> Boolean): QueueResume? {
    val ordinals = ids.indices.filter { exists(ids[it]) }
    if (ordinals.isEmpty()) return null
    val index = ordinals.indexOfFirst { it >= cursor }.coerceAtLeast(0)
    return QueueResume(ordinals, index, if (ordinals[index] == cursor) position.coerceAtLeast(0) else 0)
}

internal class ListeningClock {
    private var session: Listen? = null
    private var started: Long? = null
    private var threshold = 30000L

    fun select(id: Long?, title: String, artist: String, duration: Long) {
        started = null
        session = id?.let { Listen(UUID.randomUUID().toString(), it, title, artist, 0, 0, false) }
        threshold = if (duration > 0) minOf(30000L, (duration + 1) / 2) else 30000L
    }

    // Accumulate elapsed real time, never the media position or seek distance.
    fun tick(now: Long, wallTime: Long, playing: Boolean): Listen? {
        val previous = started
        started = if (playing) now else null
        val item = session ?: return null
        if (previous == null || now <= previous) return null
        val total = item.listenedMs + (now - previous)
        return item.copy(listenedMs = total, lastPlayed = wallTime, counted = total >= threshold)
            .also { session = it }
    }
}
