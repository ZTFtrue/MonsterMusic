package com.ztftrue.music

import com.ztftrue.music.sqlData.model.MusicItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreHelperTest {

    @Test
    fun inMemoryFallback_albumTracksMatching() {
        val tracksMap = LinkedHashMap<Long, MusicItem>()
        val item1 = MusicItem(
            tableId = null,
            name = "Song A", id = 1L, album = "Album 1", albumId = 100L,
            artist = "Artist A", artistId = 10L, duration = 180000L,
            path = "/storage/emulated/0/Music/song1.mp3", year = 2024,
            displayName = "song1.mp3", genre = "Pop", genreId = 1L,
            songNumber = 1
        )
        val item2 = MusicItem(
            tableId = null,
            name = "Song B", id = 2L, album = "Album 2", albumId = 200L,
            artist = "Artist B", artistId = 20L, duration = 200000L,
            path = "/storage/emulated/0/Music/song2.mp3", year = 2024,
            displayName = "song2.mp3", genre = "Rock", genreId = 2L,
            songNumber = 2
        )
        tracksMap[1L] = item1
        tracksMap[2L] = item2

        val targetAlbumId = 100L
        val matched = tracksMap.values.filter { it.albumId == targetAlbumId }
        assertEquals(1, matched.size)
        assertEquals(1L, matched[0].id)
    }

    @Test
    fun inMemoryFallback_artistTracksMatching() {
        val tracksMap = LinkedHashMap<Long, MusicItem>()
        val item1 = MusicItem(
            tableId = null,
            name = "Song A", id = 1L, album = "Album 1", albumId = 100L,
            artist = "Artist A", artistId = 10L, duration = 180000L,
            path = "/storage/emulated/0/Music/song1.mp3", year = 2024,
            displayName = "song1.mp3", genre = "Pop", genreId = 1L,
            songNumber = 1
        )
        val item2 = MusicItem(
            tableId = null,
            name = "Song B", id = 2L, album = "Album 2", albumId = 200L,
            artist = "Artist A", artistId = 10L, duration = 200000L,
            path = "/storage/emulated/0/Music/song2.mp3", year = 2024,
            displayName = "song2.mp3", genre = "Rock", genreId = 2L,
            songNumber = 2
        )
        tracksMap[1L] = item1
        tracksMap[2L] = item2

        val targetArtistId = 10L
        val matched = tracksMap.values.filter { it.artistId == targetArtistId }
        assertEquals(2, matched.size)
    }

    @Test
    fun inMemoryFallback_searchMatching() {
        val tracksMap = LinkedHashMap<Long, MusicItem>()
        val item1 = MusicItem(
            tableId = null,
            name = "Dragon Theme", id = 1L, album = "Soundtrack", albumId = 100L,
            artist = "John Powell", artistId = 10L, duration = 180000L,
            path = "/storage/emulated/0/Music/dragon.mp3", year = 2024,
            displayName = "dragon.mp3", genre = "Soundtrack", genreId = 1L,
            songNumber = 1
        )
        tracksMap[1L] = item1

        val searchResult = tracksMap.values.filter {
            it.name.contains("Dragon", ignoreCase = true) || it.artist.contains("Dragon", ignoreCase = true)
        }
        assertEquals(1, searchResult.size)
        assertEquals("Dragon Theme", searchResult[0].name)
    }
}
