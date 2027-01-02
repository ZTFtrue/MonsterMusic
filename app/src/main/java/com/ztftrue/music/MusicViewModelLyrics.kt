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


fun MusicViewModel.getDocumentFileFromPath(
    context: Context,
    treeUri: Uri,
    relativePath: String
): DocumentFile? {
    val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
    val targetDocumentId = "$treeDocumentId/$relativePath"
    val targetFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocumentId)
    return DocumentFile.fromSingleUri(context, targetFileUri)
}

fun MusicViewModel.matchedExtension(fileName: String, musicName: String, ext: String): String? {
    val lowerName = fileName.lowercase()
    val lowerMusic = musicName.lowercase()
    val lowerExt = ext.lowercase()

    // 必须以扩展名结尾
    if (!lowerName.endsWith(lowerExt)) return null

    val baseName = lowerName.removeSuffix(lowerExt)

    // 完全匹配
    if (baseName == lowerMusic) return lowerExt

    // 带语言标记
    val regex = Regex("^${Regex.escape(lowerMusic)}\\.[a-z0-9]{2,8}(-[a-z0-9]{2,8})?$")
    return if (regex.matches(baseName)) lowerExt else null
}

fun MusicViewModel.loadLyrics(
    context: Context,
    storageFolder: StorageFolder,
    musicName: String,
    fileLyrics: MutableList<ListStringCaption>
): Boolean {
    val treeUri = storageFolder.uri.toUri()

    try {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    } catch (e: Exception) {
        e.printStackTrace()
        if (e is SecurityException) {
            storageFolder.id?.let { getDb(context).StorageFolderDao().deleteById(it) }
        }
    }

    // 这里假设 pickedDir 是 musicName 所在的目录
    // 我们直接构造出可能的歌词文件名并尝试匹配
    val extensions = listOf(".lrc", ".srt", ".vtt", ".txt")
    for (ext in extensions) {
        val relativePath = "$musicName$ext"
        val targetFile = getDocumentFileFromPath(context, treeUri, relativePath)
        if (targetFile != null && targetFile.isFile && targetFile.canRead()) {
            val type = getLyricsTypeFromExtension(ext)
            fileLyrics.addAll(
                fileRead(targetFile.uri, context, type)
            )
            return true
        }
    }
    // for vtt any language
    val pickedDir = DocumentFile.fromTreeUri(context, treeUri)
    pickedDir?.listFiles()?.forEach { file ->
        if (!file.isFile || !file.canRead()) return@forEach
        val name = file.name ?: return@forEach
        val match = matchedExtension(name, musicName, ".vtt")
        if (match != null) {
            fileLyrics.addAll(fileRead(file.uri, context, LyricsType.VTT))
            return true
        }
    }
    return false
}


fun MusicViewModel.dealLyrics(
    context: Context,
    currentPlay: MusicItem
) {
    // ---------------------------------------------------------
    // 取消上一首歌曲的歌词任务
    // ---------------------------------------------------------
    lyricsJob?.cancel()

    /*
     * 保存当前歌曲路径。
     *
     * 除了 Job cancellation 之外，
     * 再增加一层歌曲身份检查。
     *
     * 因为 detectCharset / readCaptions /
     * getEmbeddedLyrics 等可能包含普通阻塞 IO，
     * cancel() 不一定能够让它们立即停止。
     */
    val requestMusicPath = currentPlay.path

    val newJob = viewModelScope.launch {

        currentCaptionListLoading.value = true

        // 切歌以后立即清除上一首歌词
        currentCaptionList.clear()

        try {

            // =================================================
            // 真正的文件读取全部放到 IO 线程
            // =================================================

            val result = withContext(Dispatchers.IO) {
                loadLyricsData(
                    context = context,
                    currentPlay = currentPlay
                )
            }

            // 如果协程已经取消，这里直接停止
            currentCoroutineContext().ensureActive()


            // =================================================
            // 再次检查这是不是当前最新歌词任务
            // =================================================

            if (lyricsJob !== coroutineContext[Job]) {
                return@launch
            }

            /*
             * 这里可以继续使用 path 作为额外保护。
             *
             * 当前任务创建时对应的就是 requestMusicPath。
             */
            if (currentPlay.path != requestMusicPath) {
                return@launch
            }


            // =================================================
            // 回到 Main 后统一修改 UI / Compose State
            // =================================================

            currentCaptionList.clear()
            currentCaptionList.addAll(result.lyrics)

            tags.clear()
            tags.putAll(result.tags)

            lyricsType = result.lyricsType

            isEmbeddedLyrics.value =
                result.isEmbedded


            // =================================================
            // 每行歌词持续时间
            // =================================================

            itemDuration =
                currentPlay.duration /
                        currentCaptionList
                            .size
                            .coerceAtLeast(1)

        } catch (e: CancellationException) {

            // 协程取消不能吞掉
            throw e

        } catch (e: Exception) {

            e.printStackTrace()

            /*
             * 只有当前任务发生错误，
             * 才允许清除当前 UI。
             *
             * 避免已经过期的任务影响新任务。
             */
            if (lyricsJob === coroutineContext[Job]) {

                currentCaptionList.clear()

                tags.clear()

                isEmbeddedLyrics.value = false

                lyricsType = LyricsType.TEXT
            }

        } finally {

            /*
             * 非常重要：
             *
             * 只有最新任务才能关闭 loading。
             *
             * 否则：
             *
             * A 开始
             * B 开始并取消 A
             * A finally
             * A 把 loading=false
             *
             * 此时 B 明明还在加载。
             */
            if (lyricsJob === coroutineContext[Job]) {
                currentCaptionListLoading.value = false
            }
        }
    }

    lyricsJob = newJob
}


/**
 * 在 Dispatchers.IO 中执行真正的歌词读取。
 *
 * 这里尽可能只操作局部变量。
 *
 * 不直接修改：
 *
 * currentCaptionList
 * tags
 * lyricsType
 * isEmbeddedLyrics
 * currentCaptionListLoading
 */
internal suspend fun MusicViewModel.loadLyricsData(
    context: Context,
    currentPlay: MusicItem
): LyricsLoadResult {

    // =========================================================
    // 文件名非法字符处理
    // =========================================================

    val regexPattern =
        Regex("[<>\"/~'{}?,+=)(^&*%!@#$]")


    // =========================================================
    // App 自己的歌词目录
    // Lyrics/歌手/歌曲
    // =========================================================

    val artistsFolder =
        currentPlay.artist.replace(
            regexPattern,
            "_"
        )

    val folderPath =
        "$Lyrics/$artistsFolder"

    val folder =
        context.getExternalFilesDir(
            folderPath
        )

    folder?.mkdirs()

    val lyricsId =
        currentPlay.name.replace(
            regexPattern,
            "_"
        )

    val internalLyricsPath =
        folder?.let {
            File(
                it,
                lyricsId
            ).absolutePath
        }


    // =========================================================
    // 是否优先读取内嵌歌词
    // =========================================================

    val firstEmbeddedLyrics =
        context
            .getSharedPreferences(
                LYRICS_SETTINGS,
                Context.MODE_PRIVATE
            )
            .getBoolean(
                FIRST_EMBEDDED_LYRICS,
                false
            )


    // =========================================================
    // 所有临时状态均为局部变量
    // =========================================================

    val embeddedLyrics =
        ArrayList<ListStringCaption>()

    val fileLyrics =
        ArrayList<ListStringCaption>()

    /*
     * 后台线程不要直接操作：
     *
     * mutableStateMapOf<String, String>()
     *
     * 使用普通 MutableMap。
     */
    val localTags =
        mutableMapOf<String, String>()


    var resultLyricsType =
        LyricsType.TEXT


    // =========================================================
    // 第一阶段：
    //
    // 如果设置成 Embedded Lyrics 优先，
    // 首先读取音乐文件中的内嵌歌词。
    // =========================================================

    if (firstEmbeddedLyrics) {

        currentCoroutineContext()
            .ensureActive()

        try {

            embeddedLyrics.addAll(
                CaptionUtils.getEmbeddedLyrics(
                    currentPlay.path,
                    context,
                    localTags
                )
            )

        } catch (e: CancellationException) {

            throw e

        } catch (e: Exception) {

            e.printStackTrace()
        }
    }


    // =========================================================
    // 如果 Embedded Lyrics 已经找到，
    // 就不继续寻找外部歌词。
    // =========================================================

    if (embeddedLyrics.isNotEmpty()) {

        resultLyricsType =
            LyricsType.TEXT

    } else {

        // =====================================================
        // 第二阶段：
        //
        // 查找 App 自己保存的歌词文件
        // =====================================================

        currentCoroutineContext()
            .ensureActive()

        if (internalLyricsPath != null) {

            val fileInternal =
                try {

                    Utils.checkLyrics(
                        internalLyricsPath
                    )

                } catch (e: Exception) {

                    e.printStackTrace()
                    null
                }


            if (fileInternal != null) {

                resultLyricsType =
                    fileInternal.type

                val file =
                    File(fileInternal.path)

                try {

                    // -----------------------------------------
                    // 检测编码
                    // -----------------------------------------

                    val charset =
                        file.inputStream().use { input ->

                            detectCharset(
                                input
                            )
                        }


                    currentCoroutineContext()
                        .ensureActive()


                    // -----------------------------------------
                    // 读取歌词
                    // -----------------------------------------

                    file
                        .bufferedReader(charset)
                        .use { reader ->

                            fileLyrics.addAll(
                                readCaptions(
                                    reader,
                                    fileInternal.type,
                                    context
                                )
                            )
                        }


                    /*
                     * 如果这是你需要保存的歌词实际路径，
                     * 就记录到 tags。
                     */
                    localTags["lyricsPath"] =
                        fileInternal.path

                } catch (e: CancellationException) {

                    throw e

                } catch (e: Exception) {

                    e.printStackTrace()
                }
            }
        }


        // =====================================================
        // 第三阶段：
        //
        // 查找歌曲同目录歌词：
        //
        // abc.mp3
        // abc.lrc
        //
        // 不再使用 substring + lastIndexOf(".")
        // =====================================================

        if (fileLyrics.isEmpty()) {

            currentCoroutineContext()
                .ensureActive()


            val musicFile =
                File(currentPlay.path)

            val parentFolder =
                musicFile.parentFile


            if (parentFolder != null) {

                val musicPathWithoutExtension =
                    File(
                        parentFolder,
                        musicFile.nameWithoutExtension
                    ).absolutePath


                val fileR =
                    try {

                        Utils.checkLyrics(
                            musicPathWithoutExtension
                        )

                    } catch (e: Exception) {

                        e.printStackTrace()
                        null
                    }


                if (fileR != null) {

                    resultLyricsType =
                        fileR.type

                    val file =
                        File(fileR.path)


                    try {

                        val charset =
                            file
                                .inputStream()
                                .use { input ->

                                    detectCharset(
                                        input
                                    )
                                }


                        currentCoroutineContext()
                            .ensureActive()


                        file
                            .bufferedReader(charset)
                            .use { reader ->

                                fileLyrics.addAll(
                                    readCaptions(
                                        reader,
                                        fileR.type,
                                        context
                                    )
                                )
                            }


                        localTags["lyricsPath"] =
                            fileR.path

                    } catch (e: CancellationException) {

                        throw e

                    } catch (e: Exception) {

                        e.printStackTrace()
                    }
                }
            }
        }


        // =====================================================
        // 第四阶段：
        //
        // 查找用户配置的歌词目录
        // =====================================================

        if (fileLyrics.isEmpty()) {

            currentCoroutineContext()
                .ensureActive()


            val musicName =
                File(
                    currentPlay.path
                ).nameWithoutExtension


            val storageFolders =
                try {

                    getDb(context)
                        .StorageFolderDao()
                        .findAllByType(
                            LYRICS_TYPE
                        )

                } catch (e: Exception) {

                    e.printStackTrace()

                    emptyList()
                }


            for (storageFolder in storageFolders) {

                currentCoroutineContext()
                    .ensureActive()

                try {

                    val loaded =
                        loadLyrics(
                            context,
                            storageFolder,
                            musicName,
                            fileLyrics
                        )


                    if (loaded) {

                        /*
                         * 这里没有直接得到实际歌词文件 path，
                         * 因此暂时不写 lyricsPath。
                         *
                         * 如果你的 loadLyrics() 能返回路径，
                         * 后面可以进一步优化。
                         */

                        break
                    }

                } catch (e: CancellationException) {

                    throw e

                } catch (e: Exception) {

                    e.printStackTrace()


                    // -----------------------------------------
                    // 原来的逻辑：
                    //
                    // 读取失效目录后删除数据库记录
                    // -----------------------------------------

                    try {

                        storageFolder.id?.let { id ->

                            getDb(context)
                                .StorageFolderDao()
                                .deleteById(id)
                        }

                    } catch (dbException: Exception) {

                        dbException.printStackTrace()
                    }


                    // Toast 必须在 Main
                    withContext(Dispatchers.Main) {

                        Toast.makeText(
                            context,
                            "There has error, can't read some lyrics. " +
                                    "Most of times, this occur after you reinstall app.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }


    // =========================================================
    // 第五阶段：
    //
    // 如果：
    //
    // 1. 没找到文件歌词
    // 2. Embedded Lyrics 不是第一优先级
    //
    // 最后尝试 Embedded Lyrics
    // =========================================================

    if (
        fileLyrics.isEmpty() &&
        !firstEmbeddedLyrics
    ) {

        currentCoroutineContext()
            .ensureActive()

        try {

            embeddedLyrics.addAll(
                CaptionUtils.getEmbeddedLyrics(
                    currentPlay.path,
                    context,
                    localTags
                )
            )

        } catch (e: CancellationException) {

            throw e

        } catch (e: Exception) {

            e.printStackTrace()
        }
    }


    // =========================================================
    // 确定最终歌词
    // =========================================================

    val finalLyrics: List<ListStringCaption>

    val isEmbedded: Boolean


    if (fileLyrics.isNotEmpty()) {

        // 文件歌词
        finalLyrics =
            fileLyrics

        isEmbedded =
            false

    } else if (embeddedLyrics.isNotEmpty()) {

        // 内嵌歌词
        finalLyrics =
            embeddedLyrics

        isEmbedded =
            true

        resultLyricsType =
            LyricsType.TEXT

    } else {

        // 完全没有歌词
        finalLyrics =
            emptyList()

        isEmbedded =
            false
    }


    if (!localTags.containsKey("bitsPerSample")) {
        CaptionUtils.readAudioTagsAndHeader(currentPlay.path, localTags)
    }

    // =========================================================
    // 基本歌曲信息
    //
    // 如果 Embedded Lyrics 自己已经解析出了：
    //
    // artist
    // title
    //
    // putIfAbsent 不会覆盖它们。
    // =========================================================

    localTags.putIfAbsent(
        "artist",
        currentPlay.artist
    )

    localTags.putIfAbsent(
        "title",
        currentPlay.name
    )

    localTags.putIfAbsent(
        "musicPath",
        currentPlay.path
    )


    currentCoroutineContext()
        .ensureActive()


    // =========================================================
    // 返回结果
    // =========================================================

    return LyricsLoadResult(
        lyrics = finalLyrics,
        lyricsType = resultLyricsType,
        isEmbedded = isEmbedded,
        tags = localTags
    )
}


internal fun MusicViewModel.fileRead(
    uri: Uri,
    context: Context,
    captionType: LyricsType
): ArrayList<ListStringCaption> {
    lyricsType = captionType
    val inputStream =
        context.contentResolver.openInputStream(uri)
    val charset = detectCharset(inputStream)
    val i = InputStreamReader(inputStream, charset)
    val reader =
        BufferedReader(i)
    val r = readCaptions(reader, lyricsType, context)
    reader.close()
    i.close()
    inputStream?.close()
    return r
}

internal fun MusicViewModel.readCaptions(
    bufferedReader: BufferedReader,
    captionType: LyricsType,
    context: Context
): ArrayList<ListStringCaption> {
    val captions = arrayListOf<Caption>()
    when (captionType) {
        LyricsType.SRT -> {
            captions.addAll(CaptionUtils.parseSrtFile(bufferedReader))
        }

        LyricsType.VTT -> {
            captions.addAll(CaptionUtils.parseVttFile(bufferedReader))
        }

        LyricsType.LRC -> {
            captions.addAll(CaptionUtils.parseLrcFile(bufferedReader, context))
        }

        LyricsType.TEXT -> {
            captions.addAll(CaptionUtils.parseTextFile(bufferedReader, context))
        }
    }
    val arrayList = arrayListOf<ListStringCaption>()
    captions.forEach {
        val an = ListStringCaption(
            text = splitStringIntoWordsAndSymbols(it.text), //ArrayList(it.text.split(Regex("[\\n\\r\\s]+"))),
            timeStart = it.timeStart,
            timeEnd = it.timeEnd
        )
        arrayList.add(an)
    }
    bufferedReader.close()
    return arrayList
}

