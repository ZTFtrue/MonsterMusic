package com.ztftrue.music.play

import android.content.Context
import com.ztftrue.music.sqlData.model.MusicItem
import java.util.PriorityQueue
import kotlin.random.Random

internal fun Context.queuePrefs() = getSharedPreferences("queue_tools_v1",Context.MODE_PRIVATE)

internal data class QueueMode(val shuffle: Boolean, val repeat: Int, val seed: Long, val anchor: Int) {
    init { require(repeat in 0..2 && anchor >= -1) }
    fun encode() = "$shuffle,$repeat,$seed,$anchor"
    companion object {
        fun parse(raw: String): QueueMode {
            val parts = raw.split(',')
            require(parts.size == 4)
            return QueueMode(parts[0].toBooleanStrict(),parts[1].toInt(),parts[2].toLong(),parts[3].toInt())
        }
    }
}

// Work with occurrences, never IDs. Hold the previous artist out of the
// max heap for one round so a repeat is used only when unavoidable.
internal fun shuffleIndices(artists: List<String>, seed: Long, anchor: Int, spread: Boolean): IntArray {
    val random = Random(seed)
    val indices = artists.indices.filter { it != anchor }.shuffled(random)
    val result = IntArray(artists.size)
    var pos = 0
    if (anchor in artists.indices) result[pos++] = anchor
    if (!spread) {
        indices.forEach { result[pos++] = it }
        return result
    }
    val keys = artists.map { it.trim().lowercase() }
    val groups = indices.groupByTo(linkedMapOf()) { keys[it] }
    val heap = PriorityQueue<MutableList<Int>>(compareByDescending { it.size })
    var last = keys.getOrNull(anchor)?.let { groups.remove(it) }
    heap.addAll(groups.values)
    while (heap.isNotEmpty()) {
        val group = heap.remove()
        result[pos++] = group.removeAt(group.lastIndex)
        if (!last.isNullOrEmpty()) heap.add(last)
        last = group
    }
    last?.forEach { result[pos++] = it }
    return result
}

internal data class SmartRule(val kind: Int, val text: String, val limit: Int) {
    init { require(kind in 0..4 && limit in 1..10000 && text.length <= 120) }
    fun encode() = "$kind,$limit,$text"
    fun select(tracks: List<MusicItem>, counts: Map<Long,Long>): List<MusicItem> {
        val matching = tracks.asSequence().filter {
            text.isBlank() || it.artist.contains(text,true) || it.genre.contains(text,true) ||
                it.album.contains(text,true) || it.name.contains(text,true)
        }
        val filtered = when(kind) {
            1 -> matching.filter { it.duration >= 300000L }
            2 -> matching.filter { (counts[it.id] ?: 0) == 0L }
            3 -> matching.filter { (counts[it.id] ?: 0) > 0 }.sortedByDescending { counts[it.id] }
            4 -> matching.filter { it.year > 0 }.sortedByDescending { it.year }
            else -> matching
        }
        return filtered.take(limit).toList()
    }
    companion object {
        fun parse(value: String): SmartRule {
            val a = value.split(',',limit=3)
            return SmartRule(a[0].toInt(),a[2],a[1].toInt())
        }
    }
}
