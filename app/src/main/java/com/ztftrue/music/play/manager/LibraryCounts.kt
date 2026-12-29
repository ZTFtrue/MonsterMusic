package com.ztftrue.music.play.manager

import com.ztftrue.music.sqlData.model.MusicItem

// Subtract intersections so a track matched by both album ID and name counts once.
internal class LibraryCounts(tracks: Collection<MusicItem>, private val merge: Boolean) {
    private val byId = HashMap<Long,Int>()
    private val byName = HashMap<Pair<String,String?>,Int>()
    private val overlap = HashMap<Pair<Long,Pair<String,String?>>,Int>()
    init {
        for (t in tracks) {
            byId[t.albumId] = (byId[t.albumId] ?: 0)+1
            if (!merge) continue
            val name = t.album.trim().lowercase()
            for (artist in listOf(null,t.artist.trim().lowercase())) {
                val key = name to artist
                val pair = t.albumId to key
                byName[key] = (byName[key] ?: 0)+1
                overlap[pair] = (overlap[pair] ?: 0)+1
            }
        }
    }
    fun count(ids: Set<Long>, album: String, artist: String): Int {
        val key = album.trim().lowercase() to artist.takeUnless { it.isBlank() || it.equals("Unknown",true) }?.trim()?.lowercase()
        return (byName[key] ?: 0) + ids.sumOf { (byId[it] ?: 0) - (overlap[it to key] ?: 0) }
    }
}
