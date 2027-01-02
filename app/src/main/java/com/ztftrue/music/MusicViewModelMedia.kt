package com.ztftrue.music

import com.ztftrue.music.sqlData.model.EffectDefaults
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import com.ztftrue.music.play.CustomMetadataKeys
import com.ztftrue.music.play.MediaItemUtils
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.sqlData.model.Auxr
import com.ztftrue.music.sqlData.model.ARTIST_TYPE
import com.ztftrue.music.sqlData.model.DictionaryApp
import com.ztftrue.music.sqlData.model.FilterFolder
import androidx.media3.session.SessionCommand
import com.ztftrue.music.sqlData.model.GENRE_TYPE
import com.ztftrue.music.sqlData.model.LYRICS_TYPE
import com.ztftrue.music.sqlData.model.MainTab
import com.ztftrue.music.sqlData.model.MusicItem
import com.ztftrue.music.sqlData.model.StorageFolder
import com.ztftrue.music.sqlData.model.TRACKS_TYPE
import com.ztftrue.music.ui.play.Lyrics
import com.ztftrue.music.utils.CaptionUtils
import com.ztftrue.music.utils.CaptionUtils.getLyricsTypeFromExtension
import com.ztftrue.music.utils.CaptionUtils.splitStringIntoWordsAndSymbols
import com.ztftrue.music.utils.LyricsLoadResult
import com.ztftrue.music.utils.LyricsSettings.FIRST_EMBEDDED_LYRICS
import com.ztftrue.music.utils.LyricsType
import com.ztftrue.music.utils.PlayListType
import com.ztftrue.music.utils.SharedPreferencesName.LYRICS_SETTINGS
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.model.FolderList
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.detectCharset
import com.ztftrue.music.utils.Utils.getCover
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.ztftrue.music.utils.model.AnyListBase
import com.ztftrue.music.utils.model.Caption
import com.ztftrue.music.utils.model.EqualizerBand
import com.ztftrue.music.utils.model.ListStringCaption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds


fun MusicViewModel.getCurrentMusicCover(context: Context): ImageSource {
    val v = currentPlay.value
    if (v != null) {
        currentMusicCover.value = getCover(this, context, v.id, v.path)
    }
    if (themeSelected.intValue == 3) {
        needRefreshTheme.value = !needRefreshTheme.value
    }
    return currentMusicCover.value
}

fun MusicViewModel.getCustomCoverModel(): Any {
    return when (val c = customMusicCover.value) {
        is String -> File(c)
        else -> c
    }
}

suspend fun MusicViewModel.getVideoCover(context: Context, id: Long, path: String): Any {
    val cacheFile = Utils.getVideoCoverCacheFile(context, path)
    if (cacheFile.exists() && cacheFile.length() > 0) {
        return cacheFile
    }
    val bitmap = withContext(Dispatchers.IO) {
        Utils.extractVideoFrame(context, id, path)
    }
    if (bitmap != null && cacheFile.exists() && cacheFile.length() > 0) {
        return cacheFile
    }
    return getCustomCoverModel()
}

fun MusicViewModel.setCustomCover(context: Context, uri: Uri) {
    val appContext = context.applicationContext
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val mimeType = try {
                context.contentResolver.getType(uri)
            } catch (_: Exception) {
                try {
                    appContext.contentResolver.getType(uri)
                } catch (_: Exception) {
                    null
                }
            }
            val fileExtension = when (mimeType?.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "image/jpeg", "image/jpg" -> "jpg"
                "image/svg+xml" -> "svg"
                "image/bmp" -> "bmp"
                else -> {
                    val fileName = try {
                        Utils.getFileNameFromUri(context, uri)
                    } catch (_: Exception) {
                        null
                    } ?: "cover.jpg"
                    if (fileName.contains('.')) {
                        fileName.substringAfterLast('.').lowercase()
                    } else {
                        "jpg"
                    }
                }
            }
            val folder = context.getExternalFilesDir("cover")
                ?: appContext.getExternalFilesDir("cover")
                ?: File(context.filesDir, "cover")
            if (!folder.exists()) {
                folder.mkdirs()
            }

            // Delete old track covers
            listOfNotNull(
                context.getExternalFilesDir("cover"),
                File(context.filesDir, "cover")
            ).forEach { f ->
                f.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.startsWith("track_cover")) {
                        file.delete()
                    }
                }
            }

            val targetFile = File(folder, "track_cover_${System.currentTimeMillis()}.$fileExtension")
            val inputStream = try {
                context.contentResolver.openInputStream(uri)
            } catch (e: Exception) {
                Log.w("MusicViewModel", "context.contentResolver failed for $uri, trying appContext", e)
                appContext.contentResolver.openInputStream(uri)
            } ?: throw IllegalStateException("Cannot open input stream for $uri")

            inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }

            if (!targetFile.exists() || targetFile.length() <= 0L) {
                throw IllegalStateException("Failed to write cover image file")
            }

            withContext(Dispatchers.Main) {
                customMusicCover.value = targetFile.absolutePath
                SharedPreferencesUtils.setTrackCoverData(appContext, targetFile.absolutePath)
                getCurrentMusicCover(appContext)
                if (Utils.hasAppWidget(appContext, PlayMusicWidget::class.java)) {
                    val appWidgetManager = AppWidgetManager.getInstance(appContext)
                    val ids = appWidgetManager.getAppWidgetIds(
                        ComponentName(appContext, PlayMusicWidget::class.java)
                    )
                    for (id in ids) {
                        PlayMusicWidget.updateAppWidget(appContext, appWidgetManager, id)
                    }
                }
                Toast.makeText(appContext, R.string.save, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("MusicViewModel", "Failed to set custom cover", e)
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, "Failed: ${e.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

fun MusicViewModel.resetCustomCover(context: Context) {
    val appContext = context.applicationContext
    viewModelScope.launch(Dispatchers.IO) {
        try {
            listOfNotNull(
                context.getExternalFilesDir("cover"),
                File(context.filesDir, "cover")
            ).forEach { f ->
                f.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.startsWith("track_cover")) {
                        file.delete()
                    }
                }
            }
            withContext(Dispatchers.Main) {
                customMusicCover.value = R.drawable.songs_thumbnail_cover
                SharedPreferencesUtils.setTrackCoverData(appContext, "")
                getCurrentMusicCover(appContext)
                if (Utils.hasAppWidget(appContext, PlayMusicWidget::class.java)) {
                    val appWidgetManager = AppWidgetManager.getInstance(appContext)
                    val ids = appWidgetManager.getAppWidgetIds(
                        ComponentName(appContext, PlayMusicWidget::class.java)
                    )
                    for (id in ids) {
                        PlayMusicWidget.updateAppWidget(appContext, appWidgetManager, id)
                    }
                }
                Toast.makeText(appContext, R.string.default_cover_restored, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("MusicViewModel", "Failed to reset custom cover", e)
        }
    }
}

suspend fun MusicViewModel.getAlbumCover(id: Long, context: Context): Any {
    return withContext(Dispatchers.IO) {
        try {
            val folder = File(context.externalCacheDir, "album_cover")
            // 优化：只有当文件夹不存在时才调用 mkdirs
            if (!folder.exists()) {
                folder.mkdirs()
            }
            val coverPath = File(folder, "$id.jpg")
            if (coverPath.exists() && coverPath.length() > 0L) {
                Log.d("AlbumCover", "Loaded from cache: ${coverPath.path}")
                return@withContext coverPath.path
            }
            try {
                val albumUri = ContentUris.withAppendedId(
                    "content://media/external/audio/albumart".toUri(),
                    id
                )
                context.contentResolver.openInputStream(albumUri)?.use { s ->
                    Files.copy(s, coverPath.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    if (coverPath.exists() && coverPath.length() > 0L) {
                        Log.d("AlbumCover", "Loaded from MediaStore: ${coverPath.path}")
                        return@withContext coverPath.path
                    } else {
                        coverPath.delete()
                    }
                }
            } catch (e: Exception) {
                Log.e(
                    "AlbumCover",
                    "Error getting album art from MediaStore for ID $id: ${e.message}",
                    e
                )
            }
            val defaultCoverResId = customMusicCover.value
            if (defaultCoverResId is Int) {
//                    val bm = BitmapFactory.decodeResource(context.resources, defaultCoverResId)
//                    FileOutputStream(coverPath).use { outStream ->
//                        bm.compress(Bitmap.CompressFormat.JPEG, 100, outStream)
//                    }
//                    bm.recycle()
                return@withContext defaultCoverResId
            } else if (defaultCoverResId is String) {
                val sourceFile = File(defaultCoverResId)
                if (sourceFile.exists() && sourceFile.length() > 0L) {
//                        sourceFile.copyTo(coverPath, true)
                    return@withContext sourceFile
                }
//                    Files.copy(sourceFile.toPath(), coverPath.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return@withContext R.drawable.songs_thumbnail_cover
        } catch (e: Exception) {
            Log.e("AlbumCover", "Unexpected error in getAlbumCover for ID $id: ${e.message}", e)
            return@withContext R.drawable.songs_thumbnail_cover // 替换为你的默认封面资源
        }
    }
}

fun MusicViewModel.prepareArtistAndGenreCover(context: Context) {
    if (genreCover.isEmpty()) {
        viewModelScope.launch(Dispatchers.IO) {
            val files = getDb(context).StorageFolderDao().findAllByType(GENRE_TYPE)
            outer@ for ((_, uri) in files) {
                try {
                    val treeUri = uri.toUri()
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    val pickedDir = DocumentFile.fromTreeUri(context, treeUri)
                    val d = pickedDir?.listFiles()
                    if (d != null) {
                        for (it in d) {
                            if (it != null && it.isFile && it.canRead() && it.name != null
                                && (it.name?.endsWith(".jpg") == true
                                        || it.name?.endsWith(".jpeg") == true
                                        || it.name?.endsWith(".png") == true)
                            ) {

                                genreCover[it.name!!.lowercase().replace(".jpg", "")
                                    .replace(".jpeg", "")
                                    .replace(".png", "")
                                    .trimIndent().trimEnd()] = it.uri
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    if (artistCover.isEmpty()) {
        viewModelScope.launch(Dispatchers.IO) {
            val files = getDb(context).StorageFolderDao().findAllByType(ARTIST_TYPE)
            outer@ for ((_, uri) in files) {
                try {
                    val treeUri = uri.toUri()
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    val pickedDir = DocumentFile.fromTreeUri(context, treeUri)
                    val d = pickedDir?.listFiles()
                    if (d != null) {
                        for (it in d) {
                            if (it != null && it.isFile && it.canRead() && it.name != null
                                && (it.name?.endsWith(".jpg") == true
                                        || it.name?.endsWith(".jpeg") == true
                                        || it.name?.endsWith(".png") == true)
                            ) {
                                artistCover[it.name!!.lowercase().replace(".jpg", "")
                                    .replace(".jpeg", "")
                                    .replace(".png", "")
                                    .trimIndent().trimEnd()] = it.uri
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }
}

fun MusicViewModel.scanAndRefreshPlaylist(context: Context, playListPath: String) {
    if (com.ztftrue.music.utils.trackManager.PlaylistManager.isInternalPlaylist(context, playListPath)) {
        viewModelScope.launch(Dispatchers.Main) {
            val futureResult: ListenableFuture<SessionResult>? =
                browser?.sendCustomCommand(
                    MediaCommands.COMMAND_PlAY_LIST_CHANGE,
                    Bundle().apply {
                        putString(
                            CustomMetadataKeys.KEY_PATH,
                            playListPath
                        )
                    },
                )
            futureResult?.addListener({
                try {
                    val sessionResult = futureResult.get()
                    if (sessionResult.resultCode == SessionResult.RESULT_SUCCESS) {
                        refreshPlayList.value = !refreshPlayList.value
                    }
                } catch (e: Exception) {
                    Log.e("Client", "Failed to refresh internal playlist", e)
                }
            }, ContextCompat.getMainExecutor(context))
        }
        return
    }
    viewModelScope.launch {
        MediaScannerConnection.scanFile(
            context,
            arrayOf(playListPath),
            arrayOf("*/*"),
            object : MediaScannerConnection.MediaScannerConnectionClient {
                override fun onMediaScannerConnected() {}
                override fun onScanCompleted(path: String, uri: Uri) {
                    viewModelScope.launch(Dispatchers.Main) {
                        val futureResult: ListenableFuture<SessionResult>? =
                            browser?.sendCustomCommand(
                                MediaCommands.COMMAND_PlAY_LIST_CHANGE,
                                Bundle().apply {
                                    putString(
                                        CustomMetadataKeys.KEY_PATH,
                                        playListPath
                                    )
                                },
                            )
                        futureResult?.addListener({
                            try {
                                val sessionResult = futureResult.get()
                                if (sessionResult.resultCode == SessionResult.RESULT_SUCCESS) {
                                    refreshPlayList.value =
                                        !refreshPlayList.value
                                }
                            } catch (e: Exception) {
                                Log.e("Client", "Failed to toggle favorite status", e)
                            }
                        }, ContextCompat.getMainExecutor(context))
                    }

                }
            })
    }

}


fun MusicViewModel.setSoundFont(context: Context, uri: Uri) {
    val appContext = context.applicationContext
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val fileName = try {
                Utils.getFileNameFromUri(context, uri)
            } catch (_: Exception) {
                null
            }?.takeIf { it.isNotBlank() } ?: "custom.sf2"

            val folder = File(appContext.filesDir, "soundfont")
            if (!folder.exists()) {
                folder.mkdirs()
            }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetFile = File(folder, if (safeName.endsWith(".sf2", ignoreCase = true)) safeName else "$safeName.sf2")
            val tempFile = File(folder, "temp_sf2_${System.currentTimeMillis()}.sf2")

            val inputStream = try {
                context.contentResolver.openInputStream(uri)
            } catch (_: Exception) {
                appContext.contentResolver.openInputStream(uri)
            } ?: throw IllegalStateException("Cannot open SoundFont URI")

            inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }

            // Validate RIFF + sfbk header
            val header = ByteArray(12)
            val valid = tempFile.exists() && tempFile.length() >= 12 &&
                tempFile.inputStream().use { it.read(header) == 12 } &&
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 's'.code.toByte() && header[9] == 'f'.code.toByte() &&
                header[10] == 'b'.code.toByte() && header[11] == 'k'.code.toByte()

            if (!valid) {
                tempFile.delete()
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, R.string.soundfont_invalid_file, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            folder.listFiles()?.forEach { f ->
                if (f.isFile && f.absolutePath != tempFile.absolutePath) {
                    f.delete()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            SharedPreferencesUtils.saveSoundFontPath(appContext, targetFile.absolutePath)
            withContext(Dispatchers.Main) {
                soundFontPath.value = targetFile.absolutePath
                Toast.makeText(appContext, R.string.soundfont_saved, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("MusicViewModel", "Failed to set SoundFont", e)
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, "Failed: ${e.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

fun MusicViewModel.resetSoundFont(context: Context) {
    val appContext = context.applicationContext
    viewModelScope.launch(Dispatchers.IO) {
        try {
            File(appContext.filesDir, "soundfont").listFiles()?.forEach { it.delete() }
            SharedPreferencesUtils.saveSoundFontPath(appContext, null)
            withContext(Dispatchers.Main) {
                soundFontPath.value = null
                Toast.makeText(appContext, R.string.default_soundfont_restored, Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("MusicViewModel", "Failed to reset SoundFont", e)
        }
    }
}

fun MusicViewModel.isMusicFile(fileName: String?): Boolean {
    if (fileName == null) return false
    val extensions = listOf("mp3", "flac", "m4a", "wav", "ogg", "aac", "mid", "midi")
    if (extensions.any { fileName.endsWith(it, ignoreCase = true) }) return true
    if (videoSupportEnable.value && Utils.isVideoPath(fileName)) return true
    return false
}

fun MusicViewModel.getPathFromTreeUri(context: Context, uri: Uri): String? {
    return resolvePhysicalPath(context, uri)
}
