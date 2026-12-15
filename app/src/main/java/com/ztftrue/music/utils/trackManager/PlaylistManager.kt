package com.ztftrue.music.utils.trackManager

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import androidx.activity.result.IntentSenderRequest
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.google.gson.Gson
import com.ztftrue.music.MainActivity
import com.ztftrue.music.sqlData.model.MusicItem
import com.ztftrue.music.utils.OperateTypeInActivity
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.model.MusicPlayList
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader

@Suppress("UNUSED", "DEPRECATION")
@OptIn(UnstableApi::class)
object PlaylistManager {
    private val gson = Gson()

    data class InternalPlaylistData(
        var id: Long = 0L,
        var name: String = "",
        var tracks: ArrayList<String> = arrayListOf()
    )

    fun getInternalPlaylistDir(context: Context): File {
        val dir = File(context.filesDir, "playlists")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun isInternalMode(context: Context): Boolean {
        return SharedPreferencesUtils.getPlaylistStorageMode(context) == SharedPreferencesUtils.PLAYLIST_STORAGE_INTERNAL
    }

    fun isInternalPlaylist(context: Context, path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        val dirPath = getInternalPlaylistDir(context).absolutePath
        return path.startsWith(dirPath)
    }

    private fun getInternalPlaylistFile(context: Context, playlistId: Long): File {
        return File(getInternalPlaylistDir(context), "$playlistId.json")
    }

    private fun readInternalPlaylist(file: File): InternalPlaylistData? {
        return try {
            if (!file.exists()) return null
            gson.fromJson(file.readText(), InternalPlaylistData::class.java)
        } catch (e: Exception) {
            Log.e("PlaylistManager", "Error reading internal playlist: ${file.path}", e)
            null
        }
    }

    private fun writeInternalPlaylist(file: File, data: InternalPlaylistData): Boolean {
        return try {
            file.writeText(gson.toJson(data))
            true
        } catch (e: Exception) {
            Log.e("PlaylistManager", "Error writing internal playlist: ${file.path}", e)
            false
        }
    }

    private fun buildTrackPathMap(tracksHashMap: LinkedHashMap<Long, MusicItem>): LinkedHashMap<String, MusicItem> {
        val trackMapPath = LinkedHashMap<String, MusicItem>()
        tracksHashMap.values.forEach {
            try {
                trackMapPath[File(it.path).canonicalPath] = it
            } catch (e: Exception) {
                Log.w("PlaylistManager", "Invalid path in music library, skipping: ${it.path}", e)
            }
        }
        return trackMapPath
    }

    fun getPlaylists(
        context: Context,
        list: LinkedHashMap<Long, MusicPlayList>,
        tracksHashMap: LinkedHashMap<Long, MusicItem>,
        sortFiled: String?,
        sortMethod: String?
    ): List<MusicPlayList> {
        if (isInternalMode(context)) {
            val playList = ArrayList<MusicPlayList>()
            val trackMapPath = buildTrackPathMap(tracksHashMap)
            val dir = getInternalPlaylistDir(context)
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".json")) {
                    val data = readInternalPlaylist(file)
                    if (data != null) {
                        var count = 0
                        data.tracks.forEach { rawPath ->
                            try {
                                val canonical = File(rawPath.trim()).canonicalPath
                                if (trackMapPath.containsKey(canonical)) {
                                    count++
                                }
                            } catch (_: Exception) {
                            }
                        }
                        playList.add(
                            MusicPlayList(data.name, data.id, file.absolutePath, count)
                        )
                    }
                }
            }
            SongsUtils.sortPlayList(playList, sortFiled, sortMethod)
            playList.forEach {
                list[it.id] = it
            }
            return playList
        }

        val map: HashMap<Long, ArrayList<MusicItem>> = HashMap()
        val collection =
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA
        )
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.m3u' OR " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE '%.m3u8'"
        val selectionArgs = null
        val playList = ArrayList<MusicPlayList>()

        val contentResolver = context.contentResolver
        try {
            val cursor = contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                null
            )
            cursor?.use {
                val idColumn = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameColumn = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val pathColumn = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (it.moveToNext()) {
                    val id = it.getLong(idColumn)
                    val name = it.getString(nameColumn)
                    val path = it.getString(pathColumn)
                    val file = File(path)
                    if (file.exists()) {
                        // 获取文件的 Content URI
                        val contentUri: Uri = ContentUris.withAppendedId(
                            MediaStore.Files.getContentUri("external"), id
                        )
//                        contentResolver.notifyChange(contentUri, null)
                        val tracks =
                            getTracksByPlayListId(
                                context,
                                contentUri,
                                file.parent ?: "",
                                tracksHashMap,
                                sortFiled,
                                sortMethod
                            )
                        map[id] = tracks
                        playList.add(
                            MusicPlayList(name.substringBeforeLast("."), id, path, tracks.size)
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("PlaylistFinder", "Error finding playlist files", e)
        }
        SongsUtils.sortPlayList(playList, sortFiled, sortMethod)
        playList.forEach {
            list.put(it.id, it)
        }
        return playList
    }


    fun getInternalTracksByPlayListId(
        playlistPath: String,
        tracksHashMap: LinkedHashMap<Long, MusicItem>,
        sortFiled: String?,
        sortMethod: String?
    ): ArrayList<MusicItem> {
        val list = arrayListOf<MusicItem>()
        val trackMapPath = buildTrackPathMap(tracksHashMap)
        val data = readInternalPlaylist(File(playlistPath)) ?: return list
        data.tracks.forEach { rawPath ->
            try {
                val canonical = File(rawPath.trim()).canonicalPath
                val foundSong = trackMapPath[canonical]
                if (foundSong != null) {
                    list.add(foundSong)
                }
            } catch (e: Exception) {
                Log.w("PlaylistManager", "Failed to process internal playlist track: '$rawPath'", e)
            }
        }
        return SongsUtils.sortSongs(list, sortFiled, sortMethod)
    }

    fun getTracksByPlayListId(
        context: Context,
        playlistUri: Uri,
        playlistDir: String,
        tracksHashMap: LinkedHashMap<Long, MusicItem>,
        sortFiled: String?,
        sortMethod: String?
    ): ArrayList<MusicItem> {

        val list = arrayListOf<MusicItem>()
        val trackMapPath = LinkedHashMap<String, MusicItem>()

        tracksHashMap.values.forEach {
            try {
                val file = File(it.path)
                trackMapPath[file.canonicalPath] = it
            } catch (e: Exception) {
                Log.w("PlaylistManager", "Invalid path in music library, skipping: ${it.path}", e)
            }
        }

        try {
            context.contentResolver.openInputStream(playlistUri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).use { reader ->
                    reader.forEachLine { line ->
                        if (line.isNotBlank() && !line.startsWith("#")) {
                            try {
                                val rawSongPath = line.trim()
                                val songFile = File(rawSongPath)
                                val absoluteSongPath = if (songFile.isAbsolute) {
                                    songFile.canonicalPath
                                } else {
                                    File(playlistDir, rawSongPath).canonicalPath
                                }
                                val foundSong = trackMapPath[absoluteSongPath]
                                if (foundSong != null) {
                                    list.add(foundSong)
                                } else {
                                    Log.w(
                                        "PlaylistMatcher",
                                        "Path not found after resolving to absolute: $absoluteSongPath (from raw: $playlistUri)"
                                    )
                                }
                            } catch (e: Exception) {
                                Log.w(
                                    "PlaylistManager",
                                    "Failed to process playlist line: '$line'",
                                    e
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("PlaylistParser", "Error reading playlist file: $playlistUri", e)
        }

        return SongsUtils.sortSongs(list, sortFiled, sortMethod)
    }

    fun createPlaylist(
        context: Context,
        playlistName: String?,
        tracks: ArrayList<MusicItem>,
        removeDuplicate: Boolean
    ): Uri? {
        if (isInternalMode(context)) {
            val name = playlistName?.takeIf { it.isNotBlank() } ?: "Playlist"
            var newId = System.currentTimeMillis()
            var targetFile = getInternalPlaylistFile(context, newId)
            while (targetFile.exists()) {
                newId++
                targetFile = getInternalPlaylistFile(context, newId)
            }
            val paths = arrayListOf<String>()
            val seen = HashSet<String>()
            for (item in tracks) {
                if (!removeDuplicate || seen.add(item.path)) {
                    paths.add(item.path)
                }
            }
            val data = InternalPlaylistData(id = newId, name = name, tracks = paths)
            return if (writeInternalPlaylist(targetFile, data)) {
                Uri.fromFile(targetFile)
            } else {
                null
            }
        }
        return createM3uFileFromPaths(context, playlistName, tracks.map { it.path }, removeDuplicate)
    }

    fun exportPlaylistToM3u(
        context: Context,
        playlistId: Long,
        playlistName: String
    ): Uri? {
        val file = getInternalPlaylistFile(context, playlistId)
        val data = readInternalPlaylist(file) ?: return null
        return createM3uFileFromPaths(
            context,
            playlistName.ifBlank { data.name },
            data.tracks,
            false
        )
    }

    private fun createM3uFileFromPaths(
        context: Context,
        playlistName: String?,
        trackPaths: List<String>,
        removeDuplicate: Boolean
    ): Uri? {
        val fileNameWithExtension = "$playlistName.m3u"
        val contentResolver = context.contentResolver
        val playlistValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileNameWithExtension)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-mpegurl")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection =
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        var newPlaylistUri: Uri? = null
        try {
            newPlaylistUri = contentResolver.insert(collection, playlistValues)
            if (newPlaylistUri == null) {
                return null
            }
            val checkDuplicateMap = HashMap<String, Boolean>()
            contentResolver.openOutputStream(newPlaylistUri)?.use { outputStream ->
                outputStream.bufferedWriter().use { writer ->
                    writer.write("#EXTM3U\n")
                    for (path in trackPaths) {
                        if (removeDuplicate) {
                            if (checkDuplicateMap.put(path, true) == null) {
                                writer.write("$path\n")
                            }
                        } else {
                            writer.write("$path\n")
                        }
                    }
                }
            }
            playlistValues.clear()
            playlistValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(newPlaylistUri, playlistValues, null, null)
            return newPlaylistUri

        } catch (e: Exception) {
            Log.e("PlaylistCreator", "IOException while creating playlist", e)
            if (newPlaylistUri != null) {
                contentResolver.delete(newPlaylistUri, null, null)
            }
            return null
        }
    }

    fun addMusicsToPlaylist(
        context: Context,
        playlistId: Long,
        musicIds: ArrayList<MusicItem>,
        removeDuplicate: Boolean,
        permissionGranted: Boolean = false
    ): Boolean {
        if (musicIds.isEmpty()) {
            return true
        }
        val internalFile = getInternalPlaylistFile(context, playlistId)
        if (isInternalMode(context) || internalFile.exists()) {
            val data = readInternalPlaylist(internalFile) ?: return false
            if (removeDuplicate) {
                val existingSet = data.tracks.toHashSet()
                musicIds.forEach { item ->
                    if (existingSet.add(item.path)) {
                        data.tracks.add(item.path)
                    }
                }
            } else {
                data.tracks.addAll(musicIds.map { it.path })
            }
            return writeInternalPlaylist(internalFile, data)
        }
        val playlistUri = ContentUris.withAppendedId(
            MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            playlistId
        )
        val contentResolver: ContentResolver = context.contentResolver
        if (context.checkUriPermission(
                playlistUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED || permissionGranted
        ) {
            try {
                val existingPaths = if (removeDuplicate) {
                    mutableSetOf<String>()
                } else {
                    mutableListOf()
                }
                contentResolver.openInputStream(playlistUri)?.use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream)).use { reader ->
                        reader.forEachLine { line ->
                            if (line.isNotBlank() && !line.startsWith("#")) {
                                existingPaths.add(line.trim())
                            }
                        }
                    }
                }
                existingPaths.addAll(musicIds.map { it.path })
                contentResolver.openOutputStream(playlistUri, "w")?.use { outputStream ->
                    outputStream.bufferedWriter().use { writer ->
                        writer.write("#EXTM3U\n")
                        existingPaths.forEach { path ->
                            writer.write("$path\n")
                        }
                    }
                }
                return true
            } catch (e: IOException) {
                return false
            } catch (e: SecurityException) {
                Log.e(
                    "PlaylistEditor",
                    "SecurityException: Do not have permission to write to $playlistUri",
                    e
                )
                return false
            }
        } else {
            if (context is MainActivity) {
                val bundle = context.bundle
                bundle.putString("action", OperateTypeInActivity.InsertTrackToPlaylist.name)
                bundle.putParcelable("uri", playlistUri)
                bundle.putLong("id", playlistId)
                bundle.putParcelableArrayList("values", musicIds)
                bundle.putBoolean("removeDuplicate", removeDuplicate)
                SongsUtils.sendRequest(playlistUri, context)
            }
            return false
        }
    }

    fun cleanDuplicateTrackFromPlayList(
        context: Context,
        playListId: Long,
        playListPath: String,
        tracks: List<MusicItem>
    ): Boolean {
        if (isInternalPlaylist(context, playListPath)) {
            val file = File(playListPath)
            val data = readInternalPlaylist(file) ?: return false
            val seen = HashSet<String>()
            val deduped = arrayListOf<String>()
            data.tracks.forEach { rawPath ->
                val canonical = try {
                    File(rawPath.trim()).canonicalPath
                } catch (_: Exception) {
                    rawPath.trim()
                }
                if (seen.add(canonical)) {
                    deduped.add(rawPath)
                }
            }
            data.tracks = deduped
            return writeInternalPlaylist(file, data)
        }
        val list = arrayListOf<MusicItem>()
        val trackMapPath = LinkedHashMap<String, MusicItem>()
        tracks.forEach {
            trackMapPath[File(it.path).canonicalPath] = it
        }
        val hashMapAlreadyAdd = LinkedHashMap<Long, MusicItem>()
        try {
            val playlistUri: Uri = ContentUris.withAppendedId(
                MediaStore.Files.getContentUri("external"), playListId
            )
            val playListFile = File(playListPath)
            if (!playListFile.exists()) {
                return false
            }
            context.contentResolver.openInputStream(playlistUri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).use { reader ->
                    reader.forEachLine { line ->
                        if (line.isNotBlank() && !line.startsWith("#")) {
                            val rawSongPath = line.trim()
                            val songFile = File(rawSongPath)
                            val absoluteSongPath = if (songFile.isAbsolute) {
                                songFile.canonicalPath // canonicalPath可以解析 ".." 等
                            } else {
                                File(playListFile.parent ?: "", rawSongPath).canonicalPath
                            }
                            val foundSong = trackMapPath[absoluteSongPath]
                            if (foundSong != null && hashMapAlreadyAdd.get(foundSong.id) == null) {
                                list.add(foundSong)
                                hashMapAlreadyAdd.put(foundSong.id, foundSong)
                            } else {
                                Log.w(
                                    "PlaylistMatcher",
                                    "Path not found after resolving to absolute: $absoluteSongPath (from raw: $rawSongPath)"
                                )
                            }
                        }
                    }
                }
            }
            return resortOrRemoveTrackFromPlayList(
                context,
                playListId,
                list, playListPath
            ) != null
        } catch (e: Exception) {
//            Log.e("PlaylistParser", "Error reading playlist file: ${playlistUri}", e)
        }
        return false

    }

    fun resortOrRemoveTrackFromPlayList(
        context: Context,
        playListId: Long,
        arrayList: ArrayList<MusicItem>,
        playListPath: String
    ): String? {
        if (isInternalPlaylist(context, playListPath)) {
            val file = File(playListPath)
            val data = readInternalPlaylist(file) ?: return null
            data.tracks = ArrayList(arrayList.map { it.path })
            return if (writeInternalPlaylist(file, data)) playListPath else null
        }
        val playlistUri = ContentUris.withAppendedId(
            MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            playListId
        )
        if (context.checkUriPermission(
                playlistUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            SongsUtils.resortOrRemoveTrackFromM3U(context, playlistUri, playListPath, arrayList)
            return playListPath
        } else {
            if (context is MainActivity) {
                val bundle = context.bundle
                bundle.putString(
                    "action",
                    OperateTypeInActivity.ModifyTrackFromPlayList.name
                )
                bundle.putString("playListPath", playListPath)
                bundle.putString("uri", playlistUri.toString())
                bundle.putParcelableArrayList("list", arrayList)
                SongsUtils.sendRequest(playlistUri, context)
            }
            return null
        }
    }

    fun renamePlaylist(context: Context, playlistId: Long, newName: String?): Boolean {
        if (newName.isNullOrEmpty() || newName.isBlank()) {
            return false
        }
        val internalFile = getInternalPlaylistFile(context, playlistId)
        if (isInternalMode(context) || internalFile.exists()) {
            val data = readInternalPlaylist(internalFile) ?: return false
            data.name = newName.trim()
            return writeInternalPlaylist(internalFile, data)
        }
        val resolver: ContentResolver = context.contentResolver
        val values = ContentValues()
        values.put(MediaStore.Audio.Playlists.NAME, newName)
        var uri: Uri = MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        uri = ContentUris.withAppendedId(uri, playlistId)
        if (context.checkUriPermission(
                uri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            resolver.update(uri, values, null, null)
        } else {
            if (context is MainActivity) {
                val bundle = context.bundle
                bundle.putString("action", OperateTypeInActivity.RenamePlaylist.name)
                bundle.putParcelable("uri", uri)
                bundle.putParcelable("values", values)
                SongsUtils.sendRequest(uri, context)
            }
            return false
        }
        return true
    }


    fun deletePlaylist(context: Context, playlistId: Long): Boolean {
        val internalFile = getInternalPlaylistFile(context, playlistId)
        if (isInternalMode(context) || internalFile.exists()) {
            return if (internalFile.exists()) internalFile.delete() else false
        }
        val resolver: ContentResolver = context.contentResolver
        val contentUri: Uri = ContentUris.withAppendedId(
            MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            playlistId
        )
        if (context.checkUriPermission(
                contentUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            resolver.delete(contentUri, null, null)
        } else {
            if (context is MainActivity) {
                val bundle = (context).bundle
                bundle.putString("action", OperateTypeInActivity.DeletePlayList.name)
                bundle.putParcelable("uri", contentUri)
                try {
                    val pendingIntent =
                        MediaStore.createDeleteRequest(resolver, setOf(contentUri))
                    val intentSenderRequest: IntentSenderRequest =
                        IntentSenderRequest.Builder(pendingIntent.intentSender)
                            .setFlags(
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                            .build()
                    (context).modifyMediaLauncher.launch(intentSenderRequest)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            return false
        }
        return true
    }


}