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


var SongsPlayList = AnyListBase(-1, PlayListType.Songs)
var QueuePlayList = AnyListBase(-1, PlayListType.Queue)

sealed class ImageSource {
    data class Resource(@param:DrawableRes val id: Int) : ImageSource()
    data class FilePath(val path: String) : ImageSource()
    data class BitmapFile(val bitmap: Bitmap) : ImageSource()

    fun asModel(): Any = when (this) {
        is Resource -> id
        is FilePath -> File(path)
        is BitmapFile -> bitmap
    }
}

class MusicViewModel : ViewModel() {

    var db: MusicDatabase? = null
    val refreshPlayList = mutableStateOf(false)
    val refreshAlbum = mutableStateOf(false)
    val refreshArtist = mutableStateOf(false)
    val refreshGenre = mutableStateOf(false)
    val refreshFolder = mutableStateOf(false)
    lateinit var navController: SnapshotStateList<Any>
    var themeSelected = mutableIntStateOf(0)
    var editTrackEnable = mutableStateOf(false)
    var loadingTracks = mutableStateOf(false)


    val folderViewTree = mutableStateOf(false)
    val folderViewShowPath = mutableStateOf(false)

    //    val albumItemsCount = mutableIntStateOf(2)
//    val genreItemsCount = mutableIntStateOf(2)
    @Volatile
    var isVisualizationActive: Boolean = false
        private set

    private val activeVisualizationTokens = mutableSetOf<String>()

    val dismissLyricsTrigger = mutableIntStateOf(0)

    var browser: MediaBrowser? = null
        set(value) {
            field = value
            if (value != null && isVisualizationActive) {
                value.sendCustomCommand(
                    MediaCommands.COMMAND_VISUALIZATION_CONNECTED,
                    Bundle()
                )
            }
        }

    fun setVisualizationActive(token: String, active: Boolean) {
        val wasActive: Boolean
        val isNowActive: Boolean
        synchronized(activeVisualizationTokens) {
            wasActive = activeVisualizationTokens.isNotEmpty()
            if (active) {
                activeVisualizationTokens.add(token)
            } else {
                activeVisualizationTokens.remove(token)
            }
            isNowActive = activeVisualizationTokens.isNotEmpty()
            isVisualizationActive = isNowActive
        }
        val b = browser
        if (b != null && b.isConnected) {
            if (active) {
                b.sendCustomCommand(MediaCommands.COMMAND_VISUALIZATION_CONNECTED, Bundle())
            } else if (wasActive && !isNowActive) {
                b.sendCustomCommand(MediaCommands.COMMAND_VISUALIZATION_DISCONNECTED, Bundle())
            }
        }
    }

    fun setVisualizationActive(active: Boolean) {
        if (!active) {
            val wasActive: Boolean
            synchronized(activeVisualizationTokens) {
                wasActive = activeVisualizationTokens.isNotEmpty()
                activeVisualizationTokens.clear()
                isVisualizationActive = false
            }
            if (wasActive) {
                val b = browser
                if (b != null && b.isConnected) {
                    b.sendCustomCommand(MediaCommands.COMMAND_VISUALIZATION_DISCONNECTED, Bundle())
                }
            }
        } else {
            setVisualizationActive("default", true)
        }
    }

    fun setVisualizationEnabled(context: Context, enabled: Boolean) {
        musicVisualizationEnable.value = enabled
        SharedPreferencesUtils.saveEnableMusicVisualization(context, enabled)
        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, enabled) }
        browser?.sendCustomCommand(MediaCommands.COMMAND_VISUALIZATION_ENABLE, bundle)
    }

    var currentInputFormat =
        mutableStateMapOf<String, String>()

    //    val albumScrollDirection = mutableStateOf(ScrollDirectionType.GRID_VERTICAL)
//    val artistScrollDirection = mutableStateOf(ScrollDirectionType.GRID_VERTICAL)
//    val genreScrollDirection = mutableStateOf(ScrollDirectionType.GRID_VERTICAL)
    var musicVisualizationEnable = mutableStateOf(false)
    var visualizationMode = mutableStateOf("Matrix")
    var showMusicCover = mutableStateOf(false)
    var customMusicCover = mutableStateOf<Any>(R.drawable.songs_thumbnail_cover)
    var soundFontPath = mutableStateOf<String?>(null)

    // 当前播放的列表，应该换数据结构存储，每个列表设置变量 播放状态，album和 genres 也是，艺术家跳转到 album， 然后在下一步处理
    // 每次播放仅设置当前列表的状态
    var musicQueue = mutableStateListOf<MusicItem>()

    var currentMusicCover =
        mutableStateOf<ImageSource>(ImageSource.Resource(R.drawable.songs_thumbnail_cover))
    var currentPlay = mutableStateOf<MusicItem?>(null)
    var needRefreshTheme = mutableStateOf(false)

    //    var currentPlayQueueIndex = mutableIntStateOf(-1)
    var songsList = mutableStateListOf<MusicItem>()
    var playListCurrent = mutableStateOf<AnyListBase?>(null)

    var delayTime = mutableFloatStateOf(0.5f)
    var decay = mutableFloatStateOf(1f)
    var echoFeedBack = mutableStateOf(false)
    var enableShuffleModel = mutableStateOf(false)
    var pitch = mutableFloatStateOf(1f)
    var equalizerQ = mutableFloatStateOf(Utils.Q)
    var speed = mutableFloatStateOf(1f)
    var showPitchFine = mutableStateOf(false)
    var showSpeedFine = mutableStateOf(false)

    var enableBassBoost = mutableStateOf(false)
    var bassBoostStrength = mutableIntStateOf(EffectDefaults.BASS)

    var virtualStrength = mutableIntStateOf(EffectDefaults.SPATIAL)
    var enableVirtual = mutableStateOf(false)

    // Preamp
    var enablePreamp = mutableStateOf(false)
    var preampGain = mutableFloatStateOf(0.0f)

    // Reverb
    var enableReverb = mutableStateOf(false)
    var reverbRoomSize = mutableFloatStateOf(0.5f)
    var reverbDamping = mutableFloatStateOf(0.5f)
    var reverbMix = mutableFloatStateOf(0.3f)

    // Chorus
    var enableChorus = mutableStateOf(false)
    var chorusRate = mutableFloatStateOf(1.5f)
    var chorusDepth = mutableFloatStateOf(0.5f)
    var chorusMix = mutableFloatStateOf(0.5f)

    // Flanger
    var enableFlanger = mutableStateOf(false)
    var flangerRate = mutableFloatStateOf(0.5f)
    var flangerDepth = mutableFloatStateOf(0.7f)
    var flangerFeedback = mutableFloatStateOf(0.5f)
    var flangerMix = mutableFloatStateOf(0.5f)

    // Polyphony
    var enablePolyphony = mutableStateOf(false)
    var polyphonySemitones = mutableIntStateOf(EffectDefaults.SEMITONES)
    var polyphonyDetune = mutableFloatStateOf(0.0f)
    var polyphonyMix = mutableFloatStateOf(EffectDefaults.MIX)

    // Delay Effect
    var enableDelay = mutableStateOf(false)
    var delayEffectTime = mutableFloatStateOf(0.35f)
    var delayEffectFeedback = mutableFloatStateOf(0.4f)
    var delayEffectMix = mutableFloatStateOf(0.4f)

    var mainTabList = mutableStateListOf<MainTab>()

    var sliderPosition = mutableFloatStateOf(0F)
    var sliderTouching = false
    var autoScroll = mutableStateOf(true)
    var autoHighLight = mutableStateOf(true)

    var dictionaryAppList = mutableStateListOf<DictionaryApp>()

    var enableEqualizer = mutableStateOf(false)
    var equalizerType = mutableIntStateOf(0)
    var selectedPreset = mutableStateOf(Utils.custom)
    var trackEffectEnabled = mutableStateOf(false)
    var effectConfigVersion = mutableIntStateOf(0)
    var enableEcho = mutableStateOf(false)
    var scanMode = mutableIntStateOf(SharedPreferencesUtils.SCAN_MODE_BLACKLIST)
    val whitelistFolders = mutableStateListOf<FilterFolder>()
    val blacklistFolders = mutableStateListOf<FilterFolder>()
    var exclusiveFolderPath = mutableStateOf<String?>(null)
    var isRefreshing = mutableStateOf(false)
    var showFirstScanSetupDialog = mutableStateOf(false)
    var videoSupportEnable = mutableStateOf(false)
    var decoderMode = mutableIntStateOf(1)
    var replayGainMode = mutableIntStateOf(0)
    var replayGainPreampDb = mutableFloatStateOf(0.0f)
    var gaplessPlaybackEnable = mutableStateOf(true)
    var bitPerfectUsbEnable = mutableStateOf(false)
    var bitPerfectActive = mutableStateOf(false)
    var bitPerfectStatus = mutableStateOf("")
    var connectedDacName = mutableStateOf<String?>(null)
    var connectedDacSampleRates = mutableStateListOf<Int>()

    var playStatus = mutableStateOf(false)
    var equalizerBands = mutableStateListOf<EqualizerBand>()
    var showIndicatorMap = mutableStateMapOf<String, Boolean>()

    var artistCover = mutableStateMapOf<String, Uri>()
    var genreCover = mutableStateMapOf<String, Uri>()

    // lyrics
    var itemDuration: Long = 1
    var lyricsType: LyricsType = LyricsType.TEXT
    var currentCaptionList = mutableStateListOf<ListStringCaption>()
    var currentCaptionListLoading = mutableStateOf(false)
    var isEmbeddedLyrics = mutableStateOf(false)
    var fontSize = mutableIntStateOf(18)
    var textAlign = mutableStateOf(TextAlign.Center)

    var showSlideIndicators = mutableStateOf(false)
    var showRightIndicator = mutableStateOf(true)

    // sleep time
    var sleepTime = mutableLongStateOf(0L)
    var remainTime = mutableLongStateOf(0L)
    var playCompleted = mutableStateOf(false)
    var autoDismissDicPop = mutableStateOf(false)
    var volume = mutableIntStateOf(100)
    var repeatModel = mutableIntStateOf(Player.REPEAT_MODE_ALL)

    fun reset() {
        if (currentPlay.value != null) {
            currentCaptionList.clear()
        }
        currentMusicCover.value = ImageSource.Resource(R.drawable.songs_thumbnail_cover)
        currentPlay.value = null
        playListCurrent.value = null
        musicQueue.clear()
        songsList.clear()
        mainTabList.clear()
        sliderPosition.floatValue = 0f
        sleepTime.longValue = 0
        remainTime.longValue = 0
        playCompleted.value = false
        repeatModel.intValue = Player.REPEAT_MODE_ALL
    }

    init {
        val band = ArrayList<EqualizerBand>()
        for ((index, element) in Utils.bandsCenter.withIndex()) {
            val hz = if (element < 1000) {
                "$element"
            } else {
                "${element / 1000}k"
            }
            band.add(EqualizerBand(index, hz, 0))
        }
        equalizerBands.addAll(band)
    }

    fun resetAudioEffectsToDefault() {
        pitch.floatValue = 1f
        speed.floatValue = 1f
        equalizerQ.floatValue = Utils.Q
        enableEqualizer.value = false
        equalizerType.intValue = 0
        selectedPreset.value = Utils.custom
        showPitchFine.value = false
        showSpeedFine.value = false
        equalizerBands.forEach { it.value = 0 }

        delayTime.floatValue = 0.2f
        decay.floatValue = 0.5f
        enableEcho.value = false
        echoFeedBack.value = false

        enableBassBoost.value = false
        bassBoostStrength.intValue = EffectDefaults.BASS

        enablePreamp.value = false
        preampGain.floatValue = 0.0f

        enableVirtual.value = false
        virtualStrength.intValue = EffectDefaults.SPATIAL

        enableReverb.value = false
        reverbRoomSize.floatValue = 0.5f
        reverbDamping.floatValue = 0.5f
        reverbMix.floatValue = 0.3f

        enableChorus.value = false
        chorusRate.floatValue = 1.5f
        chorusDepth.floatValue = 0.5f
        chorusMix.floatValue = 0.5f

        enableFlanger.value = false
        flangerRate.floatValue = 0.5f
        flangerDepth.floatValue = 0.7f
        flangerFeedback.floatValue = 0.5f
        flangerMix.floatValue = 0.5f

        enablePolyphony.value = false
        polyphonySemitones.intValue = EffectDefaults.SEMITONES
        polyphonyDetune.floatValue = 0.0f
        polyphonyMix.floatValue = EffectDefaults.MIX

        enableDelay.value = false
        delayEffectTime.floatValue = 0.35f
        delayEffectFeedback.floatValue = 0.4f
        delayEffectMix.floatValue = 0.4f

        effectConfigVersion.intValue++
    }

    fun applyAuxr(auxr: Auxr) {
        pitch.floatValue = auxr.pitch
        speed.floatValue = auxr.speed
        equalizerQ.floatValue = auxr.equalizerQ
        enableEqualizer.value = auxr.equalizer
        equalizerType.intValue = auxr.equalizerType
        selectedPreset.value = auxr.selectedPreset
        showPitchFine.value = auxr.showPitchFine
        showSpeedFine.value = auxr.showSpeedFine

        val bandLevels = auxr.equalizerBand
        equalizerBands.forEachIndexed { index, _ ->
            if (index < bandLevels.size) {
                equalizerBands[index].value = bandLevels[index]
            } else {
                equalizerBands[index].value = 0
            }
        }

        delayTime.floatValue = auxr.echoDelay
        decay.floatValue = auxr.echoDecay
        enableEcho.value = auxr.echo
        echoFeedBack.value = auxr.echoRevert

        enableBassBoost.value = auxr.bassBoostEnabled
        bassBoostStrength.intValue = auxr.bassBoostStrength

        enablePreamp.value = auxr.preampEnabled
        preampGain.floatValue = auxr.preampGain

        enableVirtual.value = auxr.virtualizerEnabled
        virtualStrength.intValue = auxr.virtualizerStrength

        enableReverb.value = auxr.reverbEnabled
        reverbRoomSize.floatValue = auxr.reverbRoomSize
        reverbDamping.floatValue = auxr.reverbDamping
        reverbMix.floatValue = auxr.reverbMix

        enableChorus.value = auxr.chorusEnabled
        chorusRate.floatValue = auxr.chorusRate
        chorusDepth.floatValue = auxr.chorusDepth
        chorusMix.floatValue = auxr.chorusMix

        enableFlanger.value = auxr.flangerEnabled
        flangerRate.floatValue = auxr.flangerRate
        flangerDepth.floatValue = auxr.flangerDepth
        flangerFeedback.floatValue = auxr.flangerFeedback
        flangerMix.floatValue = auxr.flangerMix

        enablePolyphony.value = auxr.polyphonyEnabled
        polyphonySemitones.intValue = auxr.polyphonySemitones
        polyphonyDetune.floatValue = auxr.polyphonyDetune
        polyphonyMix.floatValue = auxr.polyphonyMix

        enableDelay.value = auxr.delayEnabled
        delayEffectTime.floatValue = auxr.delayTime
        delayEffectFeedback.floatValue = auxr.delayFeedback
        delayEffectMix.floatValue = auxr.delayMix

        effectConfigVersion.intValue++
    }

    fun getCurrentActiveAuxr(trackId: Long = currentPlay.value?.id ?: 0L): Auxr {
        return Auxr(
            id = trackId,
            speed = speed.floatValue,
            pitch = pitch.floatValue,
            echo = enableEcho.value,
            echoDelay = delayTime.floatValue,
            echoDecay = decay.floatValue,
            echoRevert = echoFeedBack.value,
            equalizer = enableEqualizer.value,
            equalizerQ = equalizerQ.floatValue,
            equalizerBand = equalizerBands.map { it.value }.toIntArray(),
            virtualizerEnabled = enableVirtual.value,
            virtualizerStrength = virtualStrength.intValue,
            bassBoostEnabled = enableBassBoost.value,
            bassBoostStrength = bassBoostStrength.intValue,
            equalizerType = equalizerType.intValue,
            selectedPreset = selectedPreset.value,
            showPitchFine = showPitchFine.value,
            showSpeedFine = showSpeedFine.value,
            delayEnabled = enableDelay.value,
            delayTime = delayEffectTime.floatValue,
            delayFeedback = delayEffectFeedback.floatValue,
            delayMix = delayEffectMix.floatValue,
            reverbEnabled = enableReverb.value,
            reverbRoomSize = reverbRoomSize.floatValue,
            reverbDamping = reverbDamping.floatValue,
            reverbMix = reverbMix.floatValue,
            chorusEnabled = enableChorus.value,
            chorusRate = chorusRate.floatValue,
            chorusDepth = chorusDepth.floatValue,
            chorusMix = chorusMix.floatValue,
            flangerEnabled = enableFlanger.value,
            flangerRate = flangerRate.floatValue,
            flangerDepth = flangerDepth.floatValue,
            flangerFeedback = flangerFeedback.floatValue,
            flangerMix = flangerMix.floatValue,
            polyphonyEnabled = enablePolyphony.value,
            polyphonySemitones = polyphonySemitones.intValue,
            polyphonyDetune = polyphonyDetune.floatValue,
            polyphonyMix = polyphonyMix.floatValue,
            preampEnabled = enablePreamp.value,
            preampGain = preampGain.floatValue
        )
    }

    suspend fun getAuxrForTrack(context: Context, trackId: Long): Auxr = withContext(Dispatchers.IO) {
        if (trackEffectEnabled.value) {
            val dbInstance = getDb(context)
            val trackAux = dbInstance.AuxDao().findAuxById(trackId)
            if (trackAux != null) {
                return@withContext trackAux
            }
        }
        return@withContext getCurrentActiveAuxr(trackId)
    }

    fun applyAudioEffectBundle(resultData: Bundle) {
        if (resultData.containsKey("trackEffectEnabled")) {
            trackEffectEnabled.value = resultData.getBoolean("trackEffectEnabled", false)
        }
        val pitchVal = resultData.getFloat("pitch", 1f)
        val speedVal = resultData.getFloat("speed", 1f)
        val q = resultData.getFloat("Q", Utils.Q)
        equalizerQ.floatValue = q
        pitch.floatValue = pitchVal
        speed.floatValue = speedVal
        enableEqualizer.value = resultData.getBoolean("equalizerEnable")
        equalizerType.intValue = resultData.getInt("equalizerType", 0)
        selectedPreset.value = resultData.getString("selectedPreset", Utils.custom)
        showPitchFine.value = resultData.getBoolean("showPitchFine", false)
        showSpeedFine.value = resultData.getBoolean("showSpeedFine", false)
        val equalizerValue = resultData.getIntArray("equalizerValue") ?: intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0
        )
        equalizerBands.forEachIndexed { index1, _ ->
            if (index1 < equalizerValue.size) {
                equalizerBands[index1].value = equalizerValue[index1]
            }
        }
        delayTime.floatValue = resultData.getFloat("delayTime")
        decay.floatValue = resultData.getFloat("decay")
        enableEcho.value = resultData.getBoolean("echoActive")
        bassBoostStrength.intValue = resultData.getInt("bassBoostStrength", EffectDefaults.BASS)
        enableBassBoost.value = resultData.getBoolean("enableBassBoost", false)
        preampGain.floatValue = resultData.getFloat("preampGain", 0.0f)
        enablePreamp.value = resultData.getBoolean("enablePreamp", false)
        virtualStrength.intValue = resultData.getInt("virtualStrength", EffectDefaults.SPATIAL)
        enableVirtual.value = resultData.getBoolean("enableVirtual")
        echoFeedBack.value = resultData.getBoolean("echoFeedBack")

        enableReverb.value = resultData.getBoolean("enableReverb", false)
        reverbRoomSize.floatValue = resultData.getFloat("reverbRoomSize", 0.5f)
        reverbDamping.floatValue = resultData.getFloat("reverbDamping", 0.5f)
        reverbMix.floatValue = resultData.getFloat("reverbMix", 0.3f)

        enableChorus.value = resultData.getBoolean("enableChorus", false)
        chorusRate.floatValue = resultData.getFloat("chorusRate", 1.5f)
        chorusDepth.floatValue = resultData.getFloat("chorusDepth", 0.5f)
        chorusMix.floatValue = resultData.getFloat("chorusMix", 0.5f)

        enableFlanger.value = resultData.getBoolean("enableFlanger", false)
        flangerRate.floatValue = resultData.getFloat("flangerRate", 0.5f)
        flangerDepth.floatValue = resultData.getFloat("flangerDepth", 0.7f)
        flangerFeedback.floatValue = resultData.getFloat("flangerFeedback", 0.5f)
        flangerMix.floatValue = resultData.getFloat("flangerMix", 0.5f)

        enablePolyphony.value = resultData.getBoolean("enablePolyphony", false)
        polyphonySemitones.intValue = resultData.getInt("polyphonySemitones", EffectDefaults.SEMITONES)
        polyphonyDetune.floatValue = resultData.getFloat("polyphonyDetune", 0.0f)
        polyphonyMix.floatValue = resultData.getFloat("polyphonyMix", EffectDefaults.MIX)

        enableDelay.value = resultData.getBoolean("enableDelay", false)
        delayEffectTime.floatValue = resultData.getFloat("delayEffectTime", 0.35f)
        delayEffectFeedback.floatValue = resultData.getFloat("delayEffectFeedback", 0.4f)
        delayEffectMix.floatValue = resultData.getFloat("delayEffectMix", 0.4f)

        effectConfigVersion.intValue++
    }

    fun setTrackEffectEnabled(context: Context, enabled: Boolean) {
        trackEffectEnabled.value = enabled
        val bundle = Bundle().apply {
            putBoolean(MediaCommands.KEY_ENABLE, enabled)
        }
        browser?.sendCustomCommand(
            MediaCommands.COMMAND_SET_TRACK_EFFECT_ENABLE,
            bundle
        )
    }

    fun getDb(context: Context): MusicDatabase {
        if (db == null) {
            db = MusicDatabase.getDatabase(context)
        }
        return db!!
    }

    val tags = mutableStateMapOf<String, String>()
    internal var lyricsJob: Job? = null
    private var dealCurrentPlayJob: Job? = null

    fun scheduleDealCurrentPlay(context: Context, index: Int, mediaItem: MediaItem?, reason: Int) {
        currentCaptionListLoading.value = true
        dealCurrentPlayJob?.cancel()
        dealCurrentPlayJob = viewModelScope.launch {
            // when reason is Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
            // sometimes index is 0 but this is not the real index, because User click the item is not 0
            if (index == 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                delay(100.milliseconds)
            }
            sliderPosition.floatValue = 0f
            currentCaptionList.clear()
            if (mediaItem != null) {
                val music = MediaItemUtils.mediaItemToMusicItem(mediaItem)
                currentPlay.value = music
                if (music != null) {
                    dealLyrics(context, music)
                    getCurrentMusicCover(context)
                }
            }
        }
    }


    fun resolvePhysicalPath(context: Context, uri: Uri): String? {
        val docId = when {
            DocumentsContract.isTreeUri(uri) -> {
                DocumentsContract.getTreeDocumentId(uri)
            }

            DocumentsContract.isDocumentUri(context, uri) -> {
                DocumentsContract.getDocumentId(uri)
            }

            else -> {
                uri.path
            }
        } ?: return null

        val split = docId.split(":")
        val type = split[0]
        val relativePath = if (split.size > 1) split[1] else ""
        if ("primary".equals(type, ignoreCase = true)) {
            return if (relativePath.isNotEmpty()) {
                "${Environment.getExternalStorageDirectory()}/$relativePath"
            } else {
                Environment.getExternalStorageDirectory().absolutePath
            }
        } else {
            // 处理 SD 卡路径
            val storageManager =
                context.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
            val volumes = storageManager.storageVolumes
            for (volume in volumes) {
                val uuid = volume.uuid
                if (uuid != null && uuid.equals(type, ignoreCase = true)) {
                    return if (relativePath.isNotEmpty()) {
                        "/storage/$uuid/$relativePath"
                    } else {
                        "/storage/$uuid"
                    }
                }
            }
            return if (relativePath.isNotEmpty()) "/storage/$type/$relativePath" else "/storage/$type"
        }
    }

    fun setScanMode(context: Context, mode: Int) {
        scanMode.intValue = mode
        SharedPreferencesUtils.setScanMode(context, mode)
        refreshAllTracks(context)
    }

    fun addWhitelistFolder(context: Context, folder: FilterFolder) {
        if (SharedPreferencesUtils.addWhitelistFolder(context, folder)) {
            if (!whitelistFolders.any { it.id == folder.id }) {
                whitelistFolders.add(folder)
            }
            exclusiveFolderPath.value = folder.path
            refreshAllTracks(context)
        }
    }

    fun removeWhitelistFolder(context: Context, folderId: String) {
        SharedPreferencesUtils.removeWhitelistFolder(context, folderId)
        whitelistFolders.removeAll { it.id == folderId }
        exclusiveFolderPath.value = whitelistFolders.firstOrNull()?.path
        refreshAllTracks(context)
    }

    fun addBlacklistFolder(context: Context, folder: FilterFolder) {
        if (SharedPreferencesUtils.addBlacklistFolder(context, folder)) {
            if (!blacklistFolders.any { it.id == folder.id || (folder.bucketId != null && it.bucketId == folder.bucketId) }) {
                blacklistFolders.add(folder)
            }
            refreshAllTracks(context)
        }
    }

    fun ignoreFolder(context: Context, folderList: FolderList) {
        val folder = FilterFolder(
            path = folderList.path,
            name = folderList.name.ifBlank { folderList.path.substringAfterLast('/') },
            bucketId = folderList.id
        )
        if (SharedPreferencesUtils.addBlacklistFolder(context, folder)) {
            if (!blacklistFolders.any { it.id == folder.id || (folder.bucketId != null && it.bucketId == folder.bucketId) }) {
                blacklistFolders.add(folder)
            }
            refreshAllTracks(context)
            viewModelScope.launch(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    context.getString(R.string.folder_added_to_blacklist, folder.name),
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            viewModelScope.launch(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    context.getString(R.string.folder_already_added),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun removeBlacklistFolder(context: Context, folderId: String) {
        val target = blacklistFolders.firstOrNull { it.id == folderId }
        SharedPreferencesUtils.removeBlacklistFolder(context, folderId)
        if (target?.bucketId != null) {
            SharedPreferencesUtils.removeBlacklistFolderByBucketId(context, target.bucketId)
        }
        blacklistFolders.removeAll { it.id == folderId || (target?.bucketId != null && it.bucketId == target.bucketId) }
        refreshAllTracks(context)
    }

    fun setVideoSupportEnable(context: Context, enable: Boolean) {
        if (!BuildConfig.SUPPORT_VIDEO) return
        videoSupportEnable.value = enable
        SharedPreferencesUtils.saveVideoSupportEnable(context, enable)
        refreshAllTracks(context)
    }

    fun setDecoderMode(context: Context, mode: Int) {
        decoderMode.intValue = mode
        SharedPreferencesUtils.saveDecoderMode(context, mode)
    }

    fun sendCommand(command: SessionCommand, block: (Bundle.() -> Unit)? = null) {
        val bundle = Bundle()
        block?.invoke(bundle)
        browser?.sendCustomCommand(command, bundle)
    }

    fun setReplayGainConfig(context: Context, mode: Int, preampDb: Float) {
        replayGainMode.intValue = mode
        replayGainPreampDb.floatValue = preampDb.coerceIn(-12.0f, 12.0f)
        SharedPreferencesUtils.saveReplayGainMode(context, mode)
        SharedPreferencesUtils.saveReplayGainPreampDb(context, replayGainPreampDb.floatValue)
        sendCommand(MediaCommands.COMMAND_UPDATE_REPLAYGAIN) {
            putInt(MediaCommands.KEY_REPLAYGAIN_MODE, mode)
            putFloat(MediaCommands.KEY_REPLAYGAIN_PREAMP, replayGainPreampDb.floatValue)
        }
    }

    fun setGaplessPlayback(context: Context, enabled: Boolean) {
        gaplessPlaybackEnable.value = enabled
        SharedPreferencesUtils.saveGaplessPlayback(context, enabled)
        sendCommand(MediaCommands.COMMAND_UPDATE_GAPLESS) {
            putBoolean(MediaCommands.KEY_GAPLESS_ENABLE, enabled)
        }
    }

    fun setBitPerfectUsbEnable(context: Context, enable: Boolean) {
        bitPerfectUsbEnable.value = enable
        SharedPreferencesUtils.saveBitPerfectUsbEnabled(context, enable)
        sendCommand(MediaCommands.COMMAND_SET_BIT_PERFECT_ENABLE) {
            putBoolean(MediaCommands.KEY_BIT_PERFECT_ENABLE, enable)
        }
    }

    fun applyBitPerfectBundle(resultData: Bundle) {
        if (resultData.containsKey(MediaCommands.KEY_BIT_PERFECT_ENABLE)) {
            bitPerfectUsbEnable.value = resultData.getBoolean(MediaCommands.KEY_BIT_PERFECT_ENABLE, false)
        }
        if (resultData.containsKey(MediaCommands.KEY_BIT_PERFECT_ACTIVE)) {
            bitPerfectActive.value = resultData.getBoolean(MediaCommands.KEY_BIT_PERFECT_ACTIVE, false)
        }
        if (resultData.containsKey(MediaCommands.KEY_DAC_NAME)) {
            connectedDacName.value = resultData.getString(MediaCommands.KEY_DAC_NAME)
        }
        if (resultData.containsKey(MediaCommands.KEY_BIT_PERFECT_STATUS)) {
            bitPerfectStatus.value = resultData.getString(MediaCommands.KEY_BIT_PERFECT_STATUS, "")
        }
        if (resultData.containsKey(MediaCommands.KEY_DAC_SAMPLE_RATES)) {
            val rates = resultData.getIntArray(MediaCommands.KEY_DAC_SAMPLE_RATES)
            connectedDacSampleRates.clear()
            if (rates != null) {
                connectedDacSampleRates.addAll(rates.toList())
            }
        }
    }

    fun setMergeAlbum(context: Context, enable: Boolean) {
        SharedPreferencesUtils.setMergeAlbum(context, enable)
        browser?.sendCustomCommand(MediaCommands.COMMAND_CLEAR_ALBUM_CACHE, Bundle())
        refreshAlbum.value = !refreshAlbum.value
        refreshArtist.value = !refreshArtist.value
        refreshGenre.value = !refreshGenre.value
    }

    fun refreshAllTracks(context: Context) {
        if (isRefreshing.value) return
        isRefreshing.value = true
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(context, context.getString(R.string.refreshing_tracks), Toast.LENGTH_SHORT).show()
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pathsToScan = mutableListOf<String>()
                val scanMode = SharedPreferencesUtils.getScanMode(context)
                if (scanMode == SharedPreferencesUtils.SCAN_MODE_WHITELIST) {
                    val whitelist = SharedPreferencesUtils.getWhitelistFolders(context)
                    whitelist.forEach { filterFolder ->
                        val folderPath = filterFolder.path
                        val folderUri = filterFolder.uri
                        var foundFiles = false
                        if (folderPath.isNotEmpty()) {
                            val dir = File(folderPath)
                            if (dir.exists() && dir.canRead() && dir.listFiles() != null) {
                                dir.walk().maxDepth(15)
                                    .filter { it.isFile && isMusicFile(it.name) }
                                    .forEach { pathsToScan.add(it.absolutePath) }
                                foundFiles = true
                            }
                        }
                        if (!foundFiles && !folderUri.isNullOrEmpty()) {
                            fun walkDoc(docFile: DocumentFile, depth: Int = 0) {
                                if (depth > 15) return
                                docFile.listFiles().forEach { child ->
                                    if (child.isDirectory) {
                                        walkDoc(child, depth + 1)
                                    } else if (child.isFile && isMusicFile(child.name.orEmpty())) {
                                        val p = resolvePhysicalPath(context, child.uri)
                                        if (p != null) pathsToScan.add(p)
                                    }
                                }
                            }
                            val rootDoc = DocumentFile.fromTreeUri(context, folderUri.toUri())
                            if (rootDoc != null) {
                                walkDoc(rootDoc)
                            }
                        }
                    }
                } else {
                    val blacklist = SharedPreferencesUtils.getBlacklistFolders(context)
                    val blacklistPaths = blacklist.map { it.path.trimEnd('/') }.filter { it.isNotEmpty() }
                    fun isPathBlacklisted(p: String): Boolean {
                        return blacklistPaths.any { bp ->
                            p.startsWith("$bp/", ignoreCase = true) || p.equals(bp, ignoreCase = true)
                        }
                    }

                    val publicDirs = listOf(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS),
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_AUDIOBOOKS)
                    )
                    publicDirs.forEach { dir ->
                        if (dir.exists() && !isPathBlacklisted(dir.absolutePath)) {
                            dir.walk().maxDepth(5)
                                .filter { file ->
                                    !isPathBlacklisted(file.absolutePath) && file.isFile && isMusicFile(file.name)
                                }
                                .forEach { pathsToScan.add(it.absolutePath) }
                        }
                    }

                    val folderList = getDb(context).StorageFolderDao().findAllByType(TRACKS_TYPE)
                    folderList.forEach { storageFolder ->
                        val treeUri = storageFolder.uri.toUri()
                        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                        fun walkDoc(docFile: DocumentFile, depth: Int = 0) {
                            if (depth > 10) return
                            docFile.listFiles().forEach { child ->
                                val p = resolvePhysicalPath(context, child.uri)
                                if (p != null && isPathBlacklisted(p)) {
                                    return@forEach
                                }
                                if (child.isDirectory) {
                                    walkDoc(child, depth + 1)
                                } else if (child.isFile && isMusicFile(child.name.orEmpty())) {
                                    if (p != null) pathsToScan.add(p)
                                }
                            }
                        }
                        if (rootDoc != null) {
                            walkDoc(rootDoc)
                        }
                    }
                }

                // 3. 执行强制系统扫描并等待完成
                if (pathsToScan.isNotEmpty()) {
                    for (chunk in pathsToScan.chunked(200)) {
                        val latch = CountDownLatch(chunk.size)
                        MediaScannerConnection.scanFile(
                            context,
                            chunk.toTypedArray(),
                            null
                        ) { _, _ ->
                            latch.countDown()
                        }
                        try {
                            latch.await(5, TimeUnit.SECONDS)
                        } catch (_: InterruptedException) {
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    val futureResult: ListenableFuture<SessionResult>? =
                        browser?.sendCustomCommand(
                            MediaCommands.COMMAND_REFRESH_ALL,
                            Bundle().apply { },
                        )
                    if (futureResult == null) {
                        isRefreshing.value = false
                        return@withContext
                    }
                    futureResult.addListener({
                        try {
                            val sessionResult = futureResult.get()
                            if (sessionResult.resultCode == SessionResult.RESULT_SUCCESS) {
                                refreshPlayList.value = !refreshPlayList.value
                                refreshAlbum.value = !refreshAlbum.value
                                refreshArtist.value = !refreshArtist.value
                                refreshGenre.value = !refreshGenre.value
                                refreshFolder.value = !refreshFolder.value
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    sessionResult.extras.getParcelableArrayList(
                                        "songsList", MusicItem::class.java
                                    )?.also {
                                        songsList.clear()
                                        songsList.addAll(it)
                                    }
                                } else {
                                    @Suppress("DEPRECATION")
                                    sessionResult.extras.getParcelableArrayList<MusicItem>(
                                        "songsList"
                                    )?.also {
                                        songsList.clear()
                                        songsList.addAll(it)
                                    }
                                }
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.refresh_completed, songsList.size),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: Exception) {
                            Log.e("Client", "Failed to refresh tracks", e)
                        } finally {
                            isRefreshing.value = false
                        }
                    }, ContextCompat.getMainExecutor(context))
                }
            } catch (e: Exception) {
                Log.e("Client", "Error during refreshAllTracks", e)
                withContext(Dispatchers.Main) {
                    isRefreshing.value = false
                }
            }
        }
    }

    fun playShuffled(playListType: PlayListType, playListId: Long) {
        val browser = this.browser ?: return
        val args = Bundle().apply {
            putBoolean("queue", false)
            putBoolean("enable", true)
            putBoolean("autoPlay", true)
            putString("playListType", playListType.name)
            putLong("playListId", playListId)
        }
        browser.sendCustomCommand(MediaCommands.COMMAND_SMART_SHUFFLE, args)
    }
}
