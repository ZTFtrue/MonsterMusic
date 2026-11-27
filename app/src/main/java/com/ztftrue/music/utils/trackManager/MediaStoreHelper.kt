package com.ztftrue.music.utils.trackManager

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import android.util.Log

object MediaStoreHelper {
    private const val TAG = "MediaStoreHelper"

    /**
     * Safely retrieves external volume names from MediaStore.
     */
    fun getSafeVolumeNames(context: Context): Set<String> {
        return try {
            MediaStore.getExternalVolumeNames(context)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get external volume names", e)
            emptySet()
        }
    }

    /**
     * Safely queries audio media. Tries [uri] first (defaults to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI).
     * If an IllegalArgumentException (such as "Volume external_primary not found"), SecurityException,
     * or any other exception occurs, it catches it and falls back to querying all available volumes
     * returned by [MediaStore.getExternalVolumeNames].
     */
    fun queryAudio(
        context: Context,
        uri: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        var success = false
        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                block(cursor)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query audio URI: $uri, attempting volume fallback", e)
        }

        if (!success && uri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
            queryAudioVolumes(context, projection, selection, selectionArgs, sortOrder, block)
        }
    }

    /**
     * Iterates over all mounted external volumes and queries audio on each.
     */
    fun queryAudioVolumes(
        context: Context,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        val volumeNames = getSafeVolumeNames(context)
        for (volume in volumeNames) {
            try {
                val volumeUri = MediaStore.Audio.Media.getContentUri(volume)
                context.contentResolver.query(volumeUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                    block(cursor)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to query audio on volume: $volume", e)
            }
        }
    }

    /**
     * Safely queries video media. Tries [uri] first, then falls back to available volumes if it fails.
     */
    fun queryVideo(
        context: Context,
        uri: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        var success = false
        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                block(cursor)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query video URI: $uri, attempting volume fallback", e)
        }

        if (!success && uri == MediaStore.Video.Media.EXTERNAL_CONTENT_URI) {
            val volumeNames = getSafeVolumeNames(context)
            for (volume in volumeNames) {
                try {
                    val volumeUri = MediaStore.Video.Media.getContentUri(volume)
                    context.contentResolver.query(volumeUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                        block(cursor)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to query video on volume: $volume", e)
                }
            }
        }
    }

    /**
     * Safely queries albums. Tries [uri] first, then falls back to available volumes if it fails.
     */
    fun queryAlbums(
        context: Context,
        uri: Uri = MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        var success = false
        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                block(cursor)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query albums URI: $uri, attempting volume fallback", e)
        }

        if (!success && uri == MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI) {
            val volumeNames = getSafeVolumeNames(context)
            for (volume in volumeNames) {
                try {
                    val volumeUri = MediaStore.Audio.Albums.getContentUri(volume)
                    context.contentResolver.query(volumeUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                        block(cursor)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to query albums on volume: $volume", e)
                }
            }
        }
    }

    /**
     * Safely queries artists. Tries [uri] first, then falls back to available volumes if it fails.
     */
    fun queryArtists(
        context: Context,
        uri: Uri = MediaStore.Audio.Artists.EXTERNAL_CONTENT_URI,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        var success = false
        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                block(cursor)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query artists URI: $uri, attempting volume fallback", e)
        }

        if (!success && uri == MediaStore.Audio.Artists.EXTERNAL_CONTENT_URI) {
            val volumeNames = getSafeVolumeNames(context)
            for (volume in volumeNames) {
                try {
                    val volumeUri = MediaStore.Audio.Artists.getContentUri(volume)
                    context.contentResolver.query(volumeUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                        block(cursor)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to query artists on volume: $volume", e)
                }
            }
        }
    }

    /**
     * Safely queries genres. Tries [uri] first, then falls back to available volumes if it fails.
     */
    fun queryGenres(
        context: Context,
        uri: Uri = MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
        projection: Array<String>?,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        sortOrder: String? = null,
        block: (Cursor) -> Unit
    ) {
        var success = false
        try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                block(cursor)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query genres URI: $uri, attempting volume fallback", e)
        }

        if (!success && uri == MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI) {
            val volumeNames = getSafeVolumeNames(context)
            for (volume in volumeNames) {
                try {
                    val volumeUri = MediaStore.Audio.Genres.getContentUri(volume)
                    context.contentResolver.query(volumeUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                        block(cursor)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to query genres on volume: $volume", e)
                }
            }
        }
    }
}
