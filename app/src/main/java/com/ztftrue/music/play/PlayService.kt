package com.ztftrue.music.play

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.room.withTransaction
import com.ztftrue.music.utils.PlayListType
import kotlinx.coroutines.delay
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.decoder.ffmpeg.SafeFfmpegAudioRenderer
import androidx.media3.common.Format
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.ztftrue.music.effects.Studio
import com.ztftrue.music.MainActivity
import com.ztftrue.music.PlayMusicWidget
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.AudioEffectManager
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.play.manager.MusicLibraryRepository
import com.ztftrue.music.play.manager.PlaySessionCallback
import com.ztftrue.music.play.manager.SleepTimerManager
import com.ztftrue.music.play.manager.UsbDacManager
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.sqlData.model.CurrentList
import com.ztftrue.music.sqlData.model.MusicItem
import com.ztftrue.music.sqlData.model.PlayConfig
import com.ztftrue.music.utils.ReplayGainReader
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.model.AnyListBase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@UnstableApi
class PlayService : MediaLibraryService() {

    @Volatile private var currentOutput: android.media.AudioTrack? = null
    private val interaction = InteractionBuffer()
    private var outputGeneration = 0L
    private val routeListener = android.media.AudioRouting.OnRoutingChangedListener { output ->
        if (output !== currentOutput) return@OnRoutingChangedListener
        outputGeneration++
        interaction.update()
        output.routedDevice?.let { device ->
            headsetCallback?.routedTo(device)
            Studio.route(this, actual = device)
            usbDacManager.onActualRoute(device)
        }
    }
    @Volatile private var incomingGain: Pair<String,Float>? = null
    private var orderJob: Job? = null
    private var mediaSession: MediaLibrarySession? = null
    lateinit var exoPlayer: ExoPlayer

    // --- 组件管理器 ---
    lateinit var repository: MusicLibraryRepository
    lateinit var effectManager: AudioEffectManager
    lateinit var sleepManager: SleepTimerManager
    lateinit var usbDacManager: UsbDacManager
    @Volatile var isSleeping = false
    val isInitialized = CompletableDeferred<Unit>()
    private var errorCount = 0
    private val decoderRetry = DecoderRetry()
    private val stallRetry = StallRetry()
    private val wakeHandler = Handler(Looper.getMainLooper())
    private val focusWake = FocusWakePolicy(
        schedule = { task, delayMs -> wakeHandler.postDelayed(task, delayMs) },
        cancel = { wakeHandler.removeCallbacks(it) },
        setLocalWakeMode = { enabled ->
            exoPlayer.setWakeMode(if (enabled) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
        }
    )
    private val history by lazy { getSharedPreferences("listening_privacy", MODE_PRIVATE) }

    // --- 协程作用域 (核心补充) ---
    // SupervisorJob 确保一个子协程失败不会导致整个 Scope 取消
    private val serviceJob = SupervisorJob()

    // 默认使用 Main 线程，因为 Media3/ExoPlayer 的大多数操作需要在主线程执行
    // 耗时操作需使用 withContext(Dispatchers.IO)
    val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    // --- 播放状态数据 ---
    var musicQueue = ArrayList<MusicItem>()
    var playListCurrent: AnyListBase? = null
    var currentPlayTrack: MusicItem? = null
    private var autoHandleFocus = true

    // 数据库引用 (仅用于简单的状态保存，复杂查询走 Repository)
    private lateinit var db: MusicDatabase
    private val dbQueueWriteMutex = Mutex()
    private var trackSwitchJob: Job? = null
    private var preloadJob: Job? = null
    private val replayGainSwitch = ReplayGainSwitch()

    // 回调通知用
    private var mControllerInfo: MediaSession.ControllerInfo? = null
    private var headsetCallback: HeadsetConnectionCallback? = null
    private lateinit var audioManager: AudioManager

    private val listening = ListeningClock()
    private var hasListeningSession = false
    private var progressJob: Job? = null
    private var resumeCheck: Job? = null
    private var pausedReady = false

    private fun checkResumedPlayback() {
        resumeCheck?.cancel()
        if (!exoPlayer.isPlaying || !exoPlayer.isCurrentMediaItemSeekable ||
            exoPlayer.isCurrentMediaItemLive || exoPlayer.isPlayingAd) return
        val item = exoPlayer.currentMediaItem ?: return
        val index = exoPlayer.currentMediaItemIndex
        val clock = ResumeClock(exoPlayer.currentPosition)
        val outputClock = OutputClock()
        fun outputPosition(position: Long): Long? {
            val track = currentOutput
            if (track == null || track.state != android.media.AudioTrack.STATE_INITIALIZED ||
                exoPlayer.skipSilenceEnabled) return outputClock.sample(null, 0, 0, position)
            return try {
                // Hardware playback speed changes frames per second of wall time.
                // Each source frame still represents 1/sampleRate seconds of music.
                val speed = exoPlayer.playbackParameters.speed
                if (!OutputClock.matchesSpeed(speed, track.playbackParams.speed)) {
                    return outputClock.sample(null, 0, 0, position)
                }
                val frame = track.playbackHeadPosition.toLong() and 0xffffffffL
                outputClock.sample(track, frame, track.sampleRate, position, outputGeneration)
            } catch (_: IllegalStateException) {
                outputClock.sample(null, 0, 0, position)
            }
        }
        val initial = exoPlayer.currentPosition
        outputPosition(initial)
        resumeCheck = serviceScope.launch {
            // Media3 can cache the paused position for nearly a second. Align
            // the frame anchor with its first fresh update, not a periodic poll.
            for (attempt in 1..15) {
                delay(80)
                if (!exoPlayer.isPlaying) return@launch
                val fresh = exoPlayer.currentPosition
                if (fresh > initial) {
                    outputClock.refreshIfMoving()
                    outputPosition(fresh)
                    break
                }
            }
            repeat(46) { tick ->
                delay(1000)
                if (!exoPlayer.isPlaying || !exoPlayer.playWhenReady || exoPlayer.isPlayingAd ||
                    exoPlayer.currentMediaItemIndex != index || exoPlayer.currentMediaItem != item ||
                    !exoPlayer.isCurrentMediaItemSeekable || exoPlayer.isCurrentMediaItemLive ||
                    exoPlayer.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return@launch
                val position = exoPlayer.currentPosition
                val stoppedAt = outputPosition(position)
                if (stoppedAt != null || (tick % 2 == 1 && clock.frozen(position))) {
                    val resumeAt = stoppedAt ?: position
                    if (stallRetry.allow(resumeAt)) {
                        Log.w("PlayService", "Frozen after resume at ${position}ms, reopening item $index at ${resumeAt}ms")
                        exoPlayer.stop()
                        exoPlayer.seekTo(index, resumeAt)
                        exoPlayer.prepare()
                    }
                    return@launch
                }
            }
        }
    }
    private var savedOrdinals: List<Int>? = null
    private var restoredIndex: Int? = null
    private var restoredPosition: Long? = null
    private val savedQueueMutex = Mutex()

    private fun logPlayback(playing: Boolean) {
        if (!history.getBoolean("enabled", true)) return
        val entry = listening.tick(SystemClock.elapsedRealtime(), System.currentTimeMillis(), playing)
            ?: return
        // Serialize checkpoints even when serviceScope is cancelled during teardown.
        val database = db
        database.transactionExecutor.execute {
            try {
                database.playback().record(entry)
            } catch (e: android.database.sqlite.SQLiteException) {
                Log.e("PlayService", "Could not store listening time", e)
            }
        }
    }

    private var changingMode = false
    private fun activeQueueId() = playListCurrent?.takeIf { it.type == PlayListType.Queue && it.id > 0 }?.id
    private fun mode(id: Long) = queuePrefs().getString("mode/$id",null)?.let(QueueMode::parse)
    private fun storeMode(id: Long, fresh: Boolean = false): QueueMode {
        val old = if (fresh) null else mode(id)
        val state = QueueMode(exoPlayer.shuffleModeEnabled, exoPlayer.repeatMode,
            old?.seed ?: kotlin.random.Random.nextLong(),old?.anchor ?: if (SharedPreferencesUtils.getAutoToTopRandom(this)) exoPlayer.currentMediaItemIndex else -1)
        queuePrefs().edit().putString("mode/$id",state.encode()).apply()
        return state
    }

    private fun order(state: QueueMode) {
        orderJob?.cancel()
        val timeline = exoPlayer.currentTimeline
        if (!state.shuffle) {
            exoPlayer.shuffleOrder = NoShuffleOrder(timeline.windowCount)
            return
        }
        val spread = queuePrefs().getBoolean("spread",true)
        orderJob = serviceScope.launch {
            val result = withContext(Dispatchers.Default) {
                val window = Timeline.Window()
                val artists = List(timeline.windowCount) {
                    timeline.getWindow(it,window).mediaItem.mediaMetadata.artist?.toString().orEmpty()
                }
                val indices = shuffleIndices(artists,state.seed,state.anchor,spread)
                androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(indices,state.seed)
            }
            if (exoPlayer.shuffleModeEnabled && timeline.windowCount == exoPlayer.mediaItemCount)
                { orderJob = null; exoPlayer.shuffleOrder = result }
        }
    }

    private fun restoreMode(id: Long) {
        val state = mode(id) ?: QueueMode(false,Player.REPEAT_MODE_ALL,0L,-1)
        changingMode = true
        try {
            order(state)
            exoPlayer.repeatMode = state.repeat
            exoPlayer.shuffleModeEnabled = state.shuffle
            SharedPreferencesUtils.enableShuffle(this,state.shuffle)
        } finally { changingMode = false }
    }

    fun useQueueShuffle(enable: Boolean) {
        val id = activeQueueId() ?: 0L
        if (exoPlayer.shuffleModeEnabled != enable) exoPlayer.shuffleModeEnabled = enable
        else order(storeMode(id,true))
    }

    private val seekCheckpoint = Runnable { checkpointQueue() }

    private fun checkpointQueue() {
        wakeHandler.removeCallbacks(seekCheckpoint)
        val queue = playListCurrent?.takeIf { it.type == PlayListType.Queue && it.id > 0 } ?: return
        val index = exoPlayer.currentMediaItemIndex
        val ordinal = savedOrdinals?.getOrNull(index) ?: index
        val track = exoPlayer.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val position = exoPlayer.currentPosition.coerceAtLeast(0)
        val database = db
        database.transactionExecutor.execute {
            try {
                database.playback().checkpoint(queue.id, ordinal, track, position)
            } catch (e: android.database.sqlite.SQLiteException) {
                Log.e("PlayService", "Could not store queue position", e)
            }
        }
    }

    // Only the queue identifier crosses the session boundary, even for large libraries.
    suspend fun manageSavedQueue(args: Bundle): Bundle = savedQueueMutex.withLock {
        isInitialized.await()
        val dao = db.playback()
        val id = args.getLong("id")
        val result = Bundle()
        val name = args.getString("name").orEmpty().trim()
        val target = when (args.getString("operation")) {
            "smart" -> {
                val raw = queuePrefs().getString("rule/$name",null) ?: return@withLock result
                val rule = SmartRule.parse(raw)
                val counts = if (rule.kind in 2..3) dao.playCounts().associate { it.trackId to it.plays } else emptyMap()
                val items = withContext(Dispatchers.IO) {
                    rule.select(repository.getSongs(),counts).map(MediaItemUtils::musicItemToMediaItem)
                }
                if (items.isEmpty()) return@withLock result.apply { putBoolean("missing",true) }
                checkpointQueue()
                playListCurrent = AnyListBase(0L,PlayListType.Queue)
                savedOrdinals = null
                exoPlayer.shuffleModeEnabled = false
                SharedPreferencesUtils.enableShuffle(this,false)
                exoPlayer.setMediaItems(items,0,0L)
                exoPlayer.shuffleOrder = NoShuffleOrder(items.size)
                handleChangePlaylist(Bundle().apply { putParcelable("playList",playListCurrent) })
                exoPlayer.prepare()
                return@withLock result.apply { putInt("size",items.size) }
            }
            "delete" -> {
                val active = playListCurrent?.let { it.type == PlayListType.Queue && it.id == id } == true
                db.withTransaction {
                    dao.delete(id)
                    if (active) db.CurrentListDao().delete()
                }
                queuePrefs().edit().remove("mode/$id").apply()
                if (active && playListCurrent?.id == id && playListCurrent?.type == PlayListType.Queue) {
                    savedOrdinals = null
                    playListCurrent = null
                }
                return@withLock result.apply { putBoolean("deleted", true) }
            }
            "history", "erase" -> {
                val erase = args.getString("operation") == "erase"
                if (!erase) history.edit().putBoolean("enabled", args.getBoolean("enabled")).apply()
                val track = currentPlayTrack
                listening.select(track?.id, track?.name.orEmpty(), track?.artist.orEmpty(), track?.duration ?: 0)
                if (erase) dao.clearHistory()
                logPlayback(exoPlayer.isPlaying)
                return@withLock result.apply { putBoolean("enabled", history.getBoolean("enabled", true)) }
            }
            "save" -> {
                val ids = (0 until exoPlayer.mediaItemCount).map {
                    exoPlayer.getMediaItemAt(it).mediaId.toLongOrNull() ?: return@withLock result
                }
                val index = exoPlayer.currentMediaItemIndex
                if (index !in ids.indices || (id == 0L && name.isBlank())) return@withLock result
                checkpointQueue()
                val saved = dao.save(id, name, ids, index, exoPlayer.currentPosition.coerceAtLeast(0))
                if (saved <= 0) return@withLock result.apply { putBoolean("duplicate", id == 0L) }
                savedOrdinals = null
                order(storeMode(saved,true))
                saved
            }
            "open" -> {
                checkpointQueue()
                val (queue, ids) = dbQueueWriteMutex.withLock { db.withTransaction { dao.queue(id) to dao.ids(id) } }
                if (queue == null) return@withLock result
                val library = repository.allTracksLinkedHashMap
                val resume = resolveQueue(ids, queue.cursor, queue.positionMs, library::containsKey)
                    ?: return@withLock result.apply { putBoolean("missing", true) }
                val tracks = resume.ordinals.map { library.getValue(ids[it]) }
                val items = withContext(Dispatchers.Default) {
                    tracks.map(MediaItemUtils::musicItemToMediaItem)
                }
                val duration = tracks[resume.index].duration
                val position = if (duration > 0 && resume.positionMs >= duration) 0L else resume.positionMs
                savedOrdinals = resume.ordinals
                playListCurrent = AnyListBase(id, PlayListType.Queue)
                exoPlayer.setMediaItems(items, resume.index, position)
                restoreMode(id)
                result.putBoolean("shuffle",exoPlayer.shuffleModeEnabled)
                result.putInt("repeat",exoPlayer.repeatMode)
                if (items.size == ids.size) savedOrdinals = null
                exoPlayer.prepare()
                SharedPreferencesUtils.saveCurrentDuration(this, position)
                result.putInt("skipped", ids.size - items.size)
                id
            }
            else -> return@withLock result
        }
        handleChangePlaylist(Bundle().apply { putParcelable("playList", AnyListBase(target, PlayListType.Queue)) })
        result.apply { putLong("id", target) }
    }

    override fun onCreate() {
        super.onCreate()
        db = MusicDatabase.getDatabase(this)

        // 1. 初始化各功能模块
        repository = MusicLibraryRepository(this)
        effectManager = AudioEffectManager(this)
        usbDacManager = UsbDacManager(this, effectManager)
        sleepManager = SleepTimerManager(
            onTimerTick = { remaining -> broadcastSleepUpdate(remaining) },
            onTimerFinish = { playCompleted -> handleSleepFinish(playCompleted) }
        )

        // 2. 初始化播放器 (需要 effectManager 准备好)
        initExoPlayer()
        exoPlayerInstance = exoPlayer
        serviceScope.launch { activeEditors.collect { interaction.edit(it > 0) } }
        serviceScope.launch { lowLatencyEditor.collect { interaction.update() } }
        serviceScope.launch {
            editorActivity.collect { if (activeEditors.value > 0) interaction.parameterChanged() }
        }
        Studio.processor = effectManager.equalizerAudioProcessor
        Studio.route(this,true)
        usbDacManager.init(exoPlayer)
        usbDacManager.onStatusChanged = { status ->
            broadcastBitPerfectStatusUpdate(status)
        }

        // 3. 构建 Session
        val contentIntent = Intent(this, MainActivity::class.java)
        val pendingContentIntent = PendingIntent.getActivity(
            this, 0, contentIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaLibrarySession.Builder(
            this,
            exoPlayer,
            // 传入所有 Manager 给 Callback
            PlaySessionCallback(this, repository, effectManager, sleepManager, usbDacManager),
        ).setSessionActivity(pendingContentIntent)
            .build()

        // 4. 初始化其他系统服务
        setupSystemServices()

        // 5. 启动数据加载
        initializePlayerData()
    }

    private fun setupSystemServices() {
        // Disconnect protection must also work when connect-to-play is disabled.
        headsetCallback = HeadsetConnectionCallback(exoPlayer, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.registerAudioDeviceCallback(headsetCallback, Handler(Looper.getMainLooper()))
        headsetCallback?.routedTo(currentOutput?.routedDevice)
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this))

        // Widget 状态初始化
        if (com.ztftrue.music.utils.Utils.hasAppWidget(this, PlayMusicWidget::class.java)) {
            SharedPreferencesUtils.setWidgetEnable(this, true)
        } else {
            SharedPreferencesUtils.setWidgetEnable(this, false)
        }
    }

    private fun initializePlayerData() {
        val failureHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, error ->
            Log.e("PlayService", "Could not restore player state", error)
            exoPlayer.pause()
        }
        serviceScope.launch(failureHandler) {
            // 在 IO 线程并发加载数据
            withContext(Dispatchers.IO) {
                // 等待 Repository 和 EffectManager 加载完成
                if (PlaybackBackup.resume(this@PlayService,db)) withContext(Dispatchers.Main) { Studio.route(this@PlayService,force=true) }
                repository.loadAllData()
                loadLastQueue() // 加载上次播放队列 (确定 currentPlayTrack)
                loadPlayConfig() // 加载播放配置
                effectManager.initEffects(currentPlayTrack?.id, exoPlayer)
                updateGaplessMode()
            }
            // 回到主线程应用到播放器
            applyReplayGainForTrack()
            applyLoadedDataToPlayer()
            preloadNextGain()
            isInitialized.complete(Unit)
        }.invokeOnCompletion { failure ->
            if (failure != null) isInitialized.completeExceptionally(failure)
        }
    }

    private fun initExoPlayer() {
        val decoderMode = SharedPreferencesUtils.getDecoderMode(this)
        val platformSelector = AudioDecoderHelper.createMediaCodecSelector()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val interactive = InteractiveOutput(context.getSystemService(AudioManager::class.java))
                val au = DefaultAudioSink.Builder(context)
                    .setAudioTrackProvider { config, attributes, sessionId, ctx ->
                        val direct = effectManager.equalizerAudioProcessor.bitPerfectMode || usbDacManager.isEnabled
                        DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, sessionId, ctx).also { track ->
                            val eligible = interactive.configure(track, config, direct)
                            AudioDataRepository.attach(track, effectManager.equalizerAudioProcessor.blockStart)
                            currentOutput = track
                            serviceScope.launch {
                                if (currentOutput === track) {
                                    headsetCallback?.routedTo(track.routedDevice)
                                    interaction.attach(track.takeIf { eligible }, unavailable = !eligible)
                                }
                            }
                            track.addOnRoutingChangedListener(routeListener,Handler(Looper.getMainLooper()))
                        }
                    }
                    .setEnableFloatOutput(true)
                    // Float PCM bypasses Media3's 16-bit Sonic processor. Keep hardware
                    // speed support, but don't allocate eight seconds for an 8x ceiling.
                    .setEnableAudioOutputPlaybackParameters(true)
                    .setAudioTrackBufferSizeProvider { minimum, encoding, mode, frameBytes, rate, bitrate, maxSpeed ->
                        DefaultAudioSink.AudioTrackBufferSizeProvider.DEFAULT.getBufferSizeInBytes(
                            minimum, encoding, mode, frameBytes, rate, bitrate,
                            if (mode == DefaultAudioSink.OUTPUT_MODE_PCM) {
                                interactive.bufferScale(rate, encoding, frameBytes,
                                    effectManager.equalizerAudioProcessor.bitPerfectMode || usbDacManager.isEnabled)
                            } else maxSpeed
                        )
                    }
                    .build()

                return object : PcmSink(au, effectManager.equalizerAudioProcessor, effectManager::isBitPerfectMode,
                    { !isSleeping && !usbDacManager.isEnabled && !effectManager.trackEffectEnabled },
                    { path -> incomingGain?.takeIf { it.first == path }?.second ?: 0f }) {
                    override fun onSplitSupportChanged(supported: Boolean) {
                        serviceScope.launch { interaction.splitSupportChanged(supported) }
                    }

                    override fun shortBlocks() = interaction.shortBlocks
                    override fun splitEnabled() = interaction.splitEnabled
                    private val transition = OutputTransition()

                    private fun fadeQueuedAudio(pausing: Boolean = false) {
                        val track = currentOutput
                        interactive.checkUnderruns(track)
                        val direct = effectManager.equalizerAudioProcessor.bitPerfectMode
                        val refill = if (pausing && !direct && splitEnabled()) this::refillBeforeFade else null
                        transition.beforeStop(track, direct, refill)
                    }

                    override fun pause() {
                        fadeQueuedAudio(pausing = true)
                        super.pause()
                    }

                    override fun play() {
                        transition.beforePlay(currentOutput)
                        super.play()
                    }

                    override fun flush() {
                        fadeQueuedAudio()
                        try {
                            super.flush()
                        } finally {
                            transition.clear()
                        }
                    }

                    override fun reset() {
                        fadeQueuedAudio()
                        try {
                            super.reset()
                        } finally {
                            transition.clear()
                        }
                    }

                    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
                        serviceScope.launch {
                            SharedPreferencesUtils.saveCurrentDuration(
                                this@PlayService,
                                exoPlayer.currentPosition.coerceAtLeast(0)
                            )
                            usbDacManager.onAudioSinkConfigured(audioSinkConfig.format)
                        }
                        super.configure(audioSinkConfig)
                    }
                }
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                val pcm = audioSink as? PcmSink
                fun wakeup(defaultUs: Long): Long =
                    pcm?.writeDelayUs(interaction.nextWriteUs(defaultUs)) ?: defaultUs
                val mediaCodecAudioRenderer = object : MediaCodecAudioRenderer(
                    context,
                    codecAdapterFactory,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    audioSink
                ) {
                    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                        try {
                            if (pcm?.pumpDecoded() == true) return
                        } catch (e: AudioSink.WriteException) {
                            throw createRendererException(e, e.format, e.isRecoverable, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)
                        } catch (e: AudioSink.InitializationException) {
                            throw createRendererException(e, e.format, e.isRecoverable, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED)
                        }
                        super.render(positionUs, elapsedRealtimeUs)
                    }

                    override fun getDurationToProgressUs(
                        positionUs: Long, elapsedRealtimeUs: Long, isOnBufferAvailableListenerRegistered: Boolean
                    ): Long = wakeup(super.getDurationToProgressUs(
                        positionUs, elapsedRealtimeUs, isOnBufferAvailableListenerRegistered
                    ))

                    override fun getDecoderInfos(
                        mediaCodecSelector: MediaCodecSelector,
                        format: Format,
                        requiresSecureDecoder: Boolean
                    ): List<MediaCodecInfo> {
                        if (decoderRetry.skipPlatform(format.sampleMimeType, requiresSecureDecoder))
                            return emptyList()
                        val decoderInfos = super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder)
                        return AudioDecoderHelper.filterDecodersForFormat(decoderInfos, format)
                    }
                }
                out.add(mediaCodecAudioRenderer)

                if (extensionRendererMode == EXTENSION_RENDERER_MODE_OFF) return
                if (!FfmpegLibrary.isAvailable()) return

                val ffmpegRenderer = object : SafeFfmpegAudioRenderer(
                    eventHandler,
                    eventListener,
                    audioSink
                ) {
                    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                        try {
                            if (pcm?.pumpDecoded() == true) return
                        } catch (e: AudioSink.WriteException) {
                            throw createRendererException(e, e.format, e.isRecoverable, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)
                        } catch (e: AudioSink.InitializationException) {
                            throw createRendererException(e, e.format, e.isRecoverable, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED)
                        }
                        super.render(positionUs, elapsedRealtimeUs)
                    }

                    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long): Long =
                        wakeup(super.getDurationToProgressUs(positionUs, elapsedRealtimeUs))
                }
                if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
                    out.add(0, ffmpegRenderer)
                } else {
                    out.add(ffmpegRenderer)
                }
            }
        }
            // MediaCodecAudioRenderer checks capability through its static helper
            // before invoking the overridable decoder lookup.
            .setMediaCodecSelector(MediaCodecSelector { mime, secure, tunneling ->
                if (decoderRetry.skipPlatform(mime, secure)) emptyList()
                else platformSelector.getDecoderInfos(mime, secure, tunneling)
            })
            .setExtensionRendererMode(decoderMode)
            .setEnableDecoderFallback(true)
            .setEnableAudioFloatOutput(true)

        if (FfmpegLibrary.isAvailable()) {
            Log.i("PlayService", "FFmpeg extension loaded: v${FfmpegLibrary.getVersion()}, decoderMode=$decoderMode")
            NativeFfmpegFix.installFix(this)
        } else {
            Log.w("PlayService", "FFmpeg extension native library not available, decoderMode=$decoderMode")
        }

        val defaultExtractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        val extractorsFactory = ExtractorsFactory {
            arrayOf(MidiExtractor(this@PlayService), *defaultExtractorsFactory.createExtractors())
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(this, extractorsFactory)

        val trackSelector = DefaultTrackSelector(this, AdaptiveTrackSelection.Factory())

        // Local media can start while the loader continues to fill the queue.
        // Keep the standard refill margin and leave network playback unchanged.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForLocalPlayback(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                120,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS
            )
            .build()
        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .build()

        exoPlayer.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true // 初始 focus 处理
        )
        exoPlayer.setHandleAudioBecomingNoisy(true)
        exoPlayer.pauseAtEndOfMediaItems = false
        exoPlayer.shuffleOrder = NoShuffleOrder(0)
        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioUnderrun(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long
            ) {
                interaction.underrun()
            }
        })
    }

    // --- Player Listener (精简版，主要逻辑保持不变) ---
    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            headsetCallback?.cancel()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                headsetCallback?.cancel()
            }
            focusWake.onSuppressionChanged(
                playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                errorCount = 0
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) headsetCallback?.routedTo(currentOutput?.routedDevice)
            interaction.playbackChanged(isPlaying)
            if (!isPlaying) {
                resumeCheck?.cancel()
                pausedReady = exoPlayer.playbackState == Player.STATE_READY
            } else if (pausedReady) {
                pausedReady = false
                checkResumedPlayback()
            }
            logPlayback(isPlaying)
            checkpointQueue()
            progressJob?.cancel()
            if (isPlaying) progressJob = serviceScope.launch {
                while (exoPlayer.isPlaying) {
                    delay(15000)
                    logPlayback(exoPlayer.isPlaying)
                    checkpointQueue()
                }
            }
            updateWidget(isPlaying)
            SharedPreferencesUtils.saveCurrentDuration(this@PlayService, exoPlayer.currentPosition)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            decoderRetry.reset()
            resumeCheck?.cancel()
            pausedReady = false
            stallRetry.reset()
            // A playlist update can arrive before the queue mirror catches up.
            val nextTrack = mediaItem?.let { item ->
                musicQueue.getOrNull(exoPlayer.currentMediaItemIndex)
                    ?.takeIf { it.id.toString() == item.mediaId }
                    ?: MediaItemUtils.mediaItemToMusicItem(item)
            }
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                currentPlayTrack?.id != nextTrack?.id || !hasListeningSession) {
                logPlayback(false)
                listening.select(nextTrack?.id, nextTrack?.name.orEmpty(),
                    nextTrack?.artist.orEmpty(), nextTrack?.duration ?: 0L)
                hasListeningSession = nextTrack != null
                logPlayback(exoPlayer.isPlaying)
            }
            checkpointQueue()
            if (nextTrack != null && currentPlayTrack?.id == nextTrack.id &&
                currentPlayTrack?.path == nextTrack.path) {
                // Repeat and playlist notifications must not cancel an in-flight effect switch.
                preloadNextGain()
                return
            }
            trackSwitchJob?.cancel()
            preloadJob?.cancel()
            currentPlayTrack = nextTrack
            if (nextTrack == null) {
                trackSwitchJob = serviceScope.launch(Dispatchers.Main.immediate) { applyReplayGainForTrack() }
                return
            }
            SharedPreferencesUtils.saveCurrentPlayMusicId(this@PlayService, nextTrack.id)
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                SharedPreferencesUtils.saveCurrentDuration(this@PlayService, 0)
                if (isSleeping) {
                    isSleeping = false
                    exoPlayer.pause()
                }
            }
            updateWidget(exoPlayer.isPlaying)
            trackSwitchJob = serviceScope.launch(Dispatchers.Main.immediate) {
                applyReplayGainForTrack()
                preloadNextGain()
                effectManager.switchTrack(nextTrack.id, exoPlayer)
                if (effectManager.trackEffectEnabled) broadcastAudioEffectUpdate()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                resumeCheck?.cancel()
                // Track changes already flush the sink. Avoid resizing the outgoing track.
                if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) interaction.seek()
                // Coalesce queued database writes during continuous scrubbing.
                wakeHandler.removeCallbacks(seekCheckpoint)
                wakeHandler.postDelayed(seekCheckpoint, 250L)
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && orderJob?.isActive == true) {
                orderJob?.cancel()
                if (!timeline.isEmpty && exoPlayer.shuffleModeEnabled)
                    mode(activeQueueId() ?: 0L)?.let(::order)
            }
            if (!timeline.isEmpty && Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED == reason) {
                syncQueueWithPlayer(timeline)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e("PlayService", "Player Error: ${error.errorCodeName} (${error.errorCode})", error)
            // Media3 stops the player before reporting a stalled playback clock.
            // Reopen the same item without overriding pause or audio focus.
            if (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT &&
                (error.cause as? StuckPlayerException)?.stuckType ==
                    StuckPlayerException.STUCK_PLAYING_NO_PROGRESS) {
                val index = exoPlayer.currentMediaItemIndex
                val position = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (exoPlayer.currentMediaItem != null && exoPlayer.playWhenReady &&
                    exoPlayer.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    !exoPlayer.isPlayingAd && stallRetry.allow(position)) {
                    Log.w("PlayService", "Reopening stalled item $index at ${position}ms")
                    if (exoPlayer.isCurrentMediaItemSeekable) exoPlayer.seekTo(index, position)
                    exoPlayer.prepare()
                } else {
                    Log.w("PlayService", "Stalled at ${position}ms, keeping current item")
                    exoPlayer.pause()
                }
                return
            }
            val format = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat
            val mime = format?.sampleMimeType
            if (error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED &&
                mime != null &&
                mime.startsWith("audio/") && format.drmInitData == null &&
                SharedPreferencesUtils.getDecoderMode(this@PlayService) == DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON &&
                FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(mime) &&
                exoPlayer.currentMediaItem != null) {
                decoderRetry.begin(mime, exoPlayer.currentMediaItemIndex, exoPlayer.currentPosition,
                    exoPlayer.playWhenReady)?.let { resume ->
                    exoPlayer.seekTo(resume.index, resume.position)
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = resume.play
                    return
                }
            }
            val totalItems = exoPlayer.mediaItemCount
            if (totalItems <= 1 || errorCount >= minOf(5, totalItems - 1)) {
                Toast.makeText(
                    this@PlayService,
                    "Many times play error, Play paused",
                    Toast.LENGTH_SHORT
                ).show()
                errorCount = 0
                exoPlayer.pause()
            } else {
                Toast.makeText(
                    this@PlayService,
                    "Play error, auto play next",
                    Toast.LENGTH_SHORT
                ).show()
                errorCount++
                if (exoPlayer.hasNextMediaItem()) exoPlayer.seekToNextMediaItem()
                else exoPlayer.seekToDefaultPosition(0)
                exoPlayer.prepare()
            }
        }

        override fun onVolumeChanged(volume: Float) {
            usbDacManager.onPlaybackSettingsChanged()
            SharedPreferencesUtils.saveVolume(this@PlayService, (volume * 100).toInt())
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (changingMode || !isInitialized.isCompleted) return
            SharedPreferencesUtils.enableShuffle(this@PlayService,shuffleModeEnabled)
            order(storeMode(activeQueueId() ?: 0L,true))
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (changingMode || !isInitialized.isCompleted) return
            activeQueueId()?.let { storeMode(it); return }
            super.onRepeatModeChanged(repeatMode)
            serviceScope.launch {
                withContext(Dispatchers.IO) {
                    val config = db.PlayConfigDao().findConfig()
                    val trackEffect = config?.trackEffectEnabled ?: false
                    db.PlayConfigDao().upsert(PlayConfig(id = 0, repeatModel = repeatMode, trackEffectEnabled = trackEffect))
                    db.PlayConfigDao().cleanupDuplicateConfigs()
                }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            usbDacManager.onPlaybackSettingsChanged()
            interaction.speedChanged(playbackParameters.speed)
            super.onPlaybackParametersChanged(playbackParameters)
            effectManager.changedPlaPlaybackParameters(playbackParameters)
        }
    }

    // --- 供 Callback 调用的 Bridge 方法 ---

    fun setControllerInfo(controller: MediaSession.ControllerInfo) {
        this.mControllerInfo = controller
    }

    fun setAutoHandleAudioFocus(autoHandle: Boolean) {
        this.autoHandleFocus = autoHandle
        SharedPreferencesUtils.setAutoHandleAudioFocus(this, autoHandle)
        exoPlayer.setAudioAttributes(exoPlayer.audioAttributes, autoHandle)
    }

    fun fillAudioEffectData(bundle: Bundle) {
        bundle.putBoolean("trackEffectEnabled", effectManager.trackEffectEnabled)
        bundle.putFloat("pitch", effectManager.auxr.pitch)
        bundle.putFloat("speed", effectManager.auxr.speed)
        bundle.putFloat("Q", effectManager.auxr.equalizerQ)
        bundle.putBoolean("equalizerEnable", effectManager.equalizerAudioProcessor.isSetActive())
        bundle.putIntArray("equalizerValue", effectManager.equalizerAudioProcessor.getBandLevels())
        bundle.putInt("equalizerType", effectManager.auxr.equalizerType)
        bundle.putString("selectedPreset", effectManager.auxr.selectedPreset)
        bundle.putBoolean("showPitchFine", effectManager.auxr.showPitchFine)
        bundle.putBoolean("showSpeedFine", effectManager.auxr.showSpeedFine)
        bundle.putFloat("delayTime", effectManager.auxr.echoDelay)
        bundle.putFloat("decay", effectManager.auxr.echoDecay)
        bundle.putBoolean("echoActive", effectManager.auxr.echo)
        bundle.putBoolean("echoFeedBack", effectManager.auxr.echoRevert)
        bundle.putInt("bassBoostStrength", effectManager.auxr.bassBoostStrength)
        bundle.putBoolean("enableBassBoost", effectManager.auxr.bassBoostEnabled)
        bundle.putFloat("preampGain", effectManager.auxr.preampGain)
        bundle.putBoolean("enablePreamp", effectManager.auxr.preampEnabled)
        bundle.putInt("virtualStrength", effectManager.auxr.virtualizerStrength)
        bundle.putBoolean("enableVirtual", effectManager.auxr.virtualizerEnabled)

        // Reverb
        bundle.putBoolean("enableReverb", effectManager.auxr.reverbEnabled)
        bundle.putFloat("reverbRoomSize", effectManager.auxr.reverbRoomSize)
        bundle.putFloat("reverbDamping", effectManager.auxr.reverbDamping)
        bundle.putFloat("reverbMix", effectManager.auxr.reverbMix)

        // Chorus
        bundle.putBoolean("enableChorus", effectManager.auxr.chorusEnabled)
        bundle.putFloat("chorusRate", effectManager.auxr.chorusRate)
        bundle.putFloat("chorusDepth", effectManager.auxr.chorusDepth)
        bundle.putFloat("chorusMix", effectManager.auxr.chorusMix)

        // Flanger
        bundle.putBoolean("enableFlanger", effectManager.auxr.flangerEnabled)
        bundle.putFloat("flangerRate", effectManager.auxr.flangerRate)
        bundle.putFloat("flangerDepth", effectManager.auxr.flangerDepth)
        bundle.putFloat("flangerFeedback", effectManager.auxr.flangerFeedback)
        bundle.putFloat("flangerMix", effectManager.auxr.flangerMix)

        // Polyphony
        bundle.putBoolean("enablePolyphony", effectManager.auxr.polyphonyEnabled)
        bundle.putInt("polyphonySemitones", effectManager.auxr.polyphonySemitones)
        bundle.putFloat("polyphonyDetune", effectManager.auxr.polyphonyDetune)
        bundle.putFloat("polyphonyMix", effectManager.auxr.polyphonyMix)

        // Delay Effect
        bundle.putBoolean("enableDelay", effectManager.auxr.delayEnabled)
        bundle.putFloat("delayEffectTime", effectManager.auxr.delayTime)
        bundle.putFloat("delayEffectFeedback", effectManager.auxr.delayFeedback)
        bundle.putFloat("delayEffectMix", effectManager.auxr.delayMix)
    }

    fun broadcastAudioEffectUpdate() {
        val bundle = Bundle()
        fillAudioEffectData(bundle)
        mediaSession?.connectedControllers?.forEach { controller ->
            mediaSession?.sendCustomCommand(controller, MediaCommands.COMMAND_AUDIO_EFFECT_UPDATE, bundle)
        }
    }

    fun broadcastBitPerfectStatusUpdate(status: UsbDacManager.UsbDacStatus? = null) {
        val s = status ?: usbDacManager.getStatus()
        val bundle = Bundle().apply {
            putBoolean(MediaCommands.KEY_BIT_PERFECT_ENABLE, s.isEnabled)
            putBoolean(MediaCommands.KEY_BIT_PERFECT_ACTIVE, s.isBitPerfectActive)
            putString(MediaCommands.KEY_DAC_NAME, s.dacName)
            putString(MediaCommands.KEY_BIT_PERFECT_STATUS, s.statusText)
            putIntArray(MediaCommands.KEY_DAC_SAMPLE_RATES, s.supportedSampleRates.toIntArray())
        }
        mediaSession?.connectedControllers?.forEach { controller ->
            mediaSession?.sendCustomCommand(controller, MediaCommands.COMMAND_BIT_PERFECT_STATUS_UPDATE, bundle)
        }
    }

    fun fillInitializedData(bundle: Bundle) {
        // --- 1. 播放器基础状态 ---
        bundle.putInt("volume", (exoPlayer.volume * 100).toInt())
        bundle.putBoolean("isPlaying", exoPlayer.isPlaying)
        bundle.putInt("index", exoPlayer.currentMediaItemIndex)
        bundle.putInt("repeat", exoPlayer.repeatMode)
        bundle.putLong("playListID", playListCurrent?.id ?: -1)
        bundle.putString("playListType", playListCurrent?.type?.name)
        bundle.putSerializable("playListCurrent", playListCurrent)

        // --- 2. 播放队列与当前歌曲 ---
        bundle.putParcelableArrayList("musicQueue", musicQueue)
        bundle.putParcelable("musicItem", currentPlayTrack)

        // --- 3. 音效设置 (来自 AudioEffectManager) ---
        fillAudioEffectData(bundle)

        // --- 4. 睡眠定时器 (来自 SleepTimerManager) ---
        bundle.putLong("sleepTime", sleepManager.sleepTime)
        bundle.putLong("remaining", sleepManager.remainingTime)
        // 补充：告知前端是否要在播放完成后暂停
        bundle.putBoolean("play_completed", sleepManager.playCompleted)

        // --- 5. USB DAC / Bit-Perfect 状态 ---
        val dacStatus = usbDacManager.getStatus()
        bundle.putBoolean(MediaCommands.KEY_BIT_PERFECT_ENABLE, dacStatus.isEnabled)
        bundle.putBoolean(MediaCommands.KEY_BIT_PERFECT_ACTIVE, dacStatus.isBitPerfectActive)
        bundle.putString(MediaCommands.KEY_DAC_NAME, dacStatus.dacName)
        bundle.putString(MediaCommands.KEY_BIT_PERFECT_STATUS, dacStatus.statusText)
        bundle.putIntArray(MediaCommands.KEY_DAC_SAMPLE_RATES, dacStatus.supportedSampleRates.toIntArray())

        // --- 5. UI 配置与列表数据 (来自 MusicLibraryRepository) ---
        // 【补充】首页标签列表
        bundle.putParcelableArrayList("mainTabList", repository.mainTabList)
        // 【补充】排序指示器列表
        bundle.putParcelableArrayList("showIndicatorList", repository.showIndicatorList)

    }

    fun handleSortQueue(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return

        // 这里的逻辑稍微复杂，ExoPlayer 的 moveMediaItem 会触发 TimelineChange，
        // 从而触发 syncQueueWithPlayer。
        // 但为了保持 musicQueue 状态的一致性，通常先更新 UI 队列，再更新 Player
        if (exoPlayer.currentMediaItemIndex in 0 until musicQueue.size) {
            // 直接操作 Player，依赖 onTimelineChanged 同步回 musicQueue
            exoPlayer.moveMediaItem(fromIndex, toIndex)
        }
    }

    fun handleClearQueue() {
        checkpointQueue()
        savedOrdinals = null
        exoPlayer.pause()
        exoPlayer.clearMediaItems()
        playListCurrent = null
        currentPlayTrack = null
        musicQueue.clear()
        SharedPreferencesUtils.saveCurrentPlayMusicId(this, -1)

        serviceScope.launch {
            dbQueueWriteMutex.withLock {
                db.withTransaction {
                    db.QueueDao().deleteAllQueue()
                    db.CurrentListDao().delete()
                }
            }
        }
    }

    fun handleChangePlaylist(args: Bundle) {
        val playList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            args.getParcelable("playList", AnyListBase::class.java)
        } else {
            @Suppress("deprecation")
            args.getParcelable("playList")
        }

        if (playList != null) {
            if (playList.type != PlayListType.Queue || playList.id <= 0) {
                checkpointQueue()
                savedOrdinals = null
                if (activeQueueId() != null) exoPlayer.shuffleOrder = NoShuffleOrder(exoPlayer.mediaItemCount)
            }
            playListCurrent = playList
            serviceScope.launch {
                db.withTransaction {
                    val currentList = db.CurrentListDao().findCurrentList()
                    if (currentList == null) {
                        db.CurrentListDao().insert(CurrentList(null, playList.id, playList.type.name))
                    } else {
                        currentList.listID = playList.id
                        currentList.type = playList.type.name
                        db.CurrentListDao().update(currentList)
                    }
                }
            }
        }
    }

    fun removeTrackFromPlayer(id: Long) {
        // 查找队列中所有匹配该 ID 的索引 (倒序删除防止索引偏移)
        val indicesToRemove = mutableListOf<Int>()
        for (i in 0 until exoPlayer.mediaItemCount) {
            if (exoPlayer.getMediaItemAt(i).mediaId == id.toString()) {
                indicesToRemove.add(i)
            }
        }
        // ExoPlayer 没有 removeMediaItems(indices)，只能逐个删或删范围
        // 简单处理：找到第一个删除
        if (indicesToRemove.isNotEmpty()) {
            exoPlayer.removeMediaItem(indicesToRemove[0])
        }

        if (exoPlayer.mediaItemCount == 0) {
            playListCurrent = null
        }
    }

    fun createTopLevelCategories(): List<MediaItem> {
        return listOf(
            createBrowsableItem("songs_root", getString(R.string.tab_songs)),
            createBrowsableItem("albums_root", getString(R.string.tab_albums)),
            createBrowsableItem("artists_root", getString(R.string.tab_artists)),
            createBrowsableItem("playlists_root", getString(R.string.tab_playLists)),
            createBrowsableItem("genres_root", getString(R.string.tab_genres)),
            createBrowsableItem("folders_root", getString(R.string.tab_folders))
        )
    }

    // --- 内部辅助方法 ---

    private fun createBrowsableItem(id: String, title: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
    }

    private fun syncQueueWithPlayer(timeline: Timeline) {
        if (timeline.isEmpty) return
        val newQueue = mutableListOf<MusicItem>()
        for (i in 0 until timeline.windowCount) {
            val window = timeline.getWindow(i, Timeline.Window())
            val mediaItem = window.mediaItem
            MediaItemUtils.mediaItemToMusicItem(mediaItem)?.let {
                // 【关键】同步时，必须根据当前 Timeline 的位置重置 tableId
                it.tableId = i.toLong()
                newQueue.add(it)
            }
        }
        // 简单的 Diff 检查
        // 注意：如果我们在 handleSortQueue 中已经更新了 musicQueue，
        // 这里的 newQueue 应该和 musicQueue 内容一致（除了对象引用可能不同）。
        // 我们主要比较 ID 序列是否一致。
        val currentIds = musicQueue.map { it.id }
        val newIds = newQueue.map { it.id }

        if (currentIds != newIds) {
            val active = playListCurrent?.takeIf { it.type == PlayListType.Queue && it.id > 0 }
            val index = exoPlayer.currentMediaItemIndex
            val position = exoPlayer.currentPosition.coerceAtLeast(0)
            val saveId = active?.id?.takeIf { savedOrdinals == null && index in newIds.indices &&
                newIds.size == timeline.windowCount }
            musicQueue.clear()
            musicQueue.addAll(newQueue)

            val snapshot = newQueue.toList()
            serviceScope.launch {
                dbQueueWriteMutex.withLock {
                    db.withTransaction {
                        db.QueueDao().deleteAllQueue()
                        db.QueueDao().insertAll(snapshot)
                        if (saveId != null) db.playback().save(saveId, "", newIds, index, position)
                    }
                }
            }
        }
    }

    private fun broadcastSleepUpdate(remaining: Long) {
        val bundle = Bundle().apply { putLong("remaining", remaining) }
        mControllerInfo?.let {
            mediaSession?.sendCustomCommand(it, MediaCommands.COMMAND_SLEEP_STATE_UPDATE, bundle)
        }
    }

    private fun handleSleepFinish(playCompleted: Boolean) {
        if (playCompleted) {
            isSleeping = true
        } else {
            exoPlayer.pause()
        }
        // 如果 playCompleted 为 true，则等待当前歌曲播放完毕 (逻辑需在 onMediaItemTransition 中处理标记位)
        broadcastSleepUpdate(0)
    }

    fun updateGaplessMode() {
        effectManager.equalizerAudioProcessor.gaplessMode =
            SharedPreferencesUtils.getGaplessPlayback(this)
    }

    private fun gainKey(path: String?): GainKey? {
        val mode = SharedPreferencesUtils.getReplayGainMode(this)
        if (mode == SharedPreferencesUtils.REPLAYGAIN_MODE_OFF || path.isNullOrBlank()) return null
        return GainKey(path, mode, SharedPreferencesUtils.getReplayGainPreampDb(this))
    }

    private suspend fun readGain(key: GainKey) = withContext(Dispatchers.IO) {
        ReplayGainReader.computeGainDb(key.path, key.mode, key.preamp)
    }

    suspend fun applyReplayGainForTrack() = withContext(Dispatchers.Main.immediate) {
        replayGainSwitch.select(gainKey(currentPlayTrack?.path), ::readGain) {
            effectManager.equalizerAudioProcessor.setReplayGain(it)
        }
    }

    private fun preloadNextGain() {
        preloadJob?.cancel()
        incomingGain = null
        val index = exoPlayer.nextMediaItemIndex
        if (index !in 0 until exoPlayer.mediaItemCount) return
        val next = exoPlayer.getMediaItemAt(index)
        val key = gainKey(next.mediaMetadata.extras?.getString("PATH")) ?: return
        preloadJob = serviceScope.launch { replayGainSwitch.preload(key) { readGain(it).also { gain -> incomingGain = key.path to gain } } }
    }

    private fun updateWidget(isPlaying: Boolean) {
        if (!SharedPreferencesUtils.getWidgetEnable(this)) return

        val intent = Intent(this, PlayMusicWidget::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra("source", packageName)
            putExtra("playingStatus", isPlaying)
            putExtra("title", currentPlayTrack?.name ?: "")
            putExtra("author", currentPlayTrack?.artist ?: "")
            putExtra("path", currentPlayTrack?.path ?: "")
            putExtra("id", currentPlayTrack?.id ?: 0L)

            val ids = AppWidgetManager.getInstance(application)
                .getAppWidgetIds(ComponentName(application, PlayMusicWidget::class.java))
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        }

        SharedPreferencesUtils.setWidgetData(this, isPlaying, currentPlayTrack)
        sendBroadcast(intent)
    }

    private suspend fun loadLastQueue() {
        val plaC = db.CurrentListDao().findCurrentList()
        val named = plaC?.type == PlayListType.Queue.name && plaC.listID > 0
        val queue = if (!named && mode(0L)==null && SharedPreferencesUtils.getEnableShuffle(this)) {
            db.QueueDao().findQueueShuffle()
        } else {
            db.QueueDao().findQueue()
        }
        musicQueue.clear()

        // 过滤有效歌曲
        queue.forEach {
            if (repository.allTracksLinkedHashMap.containsKey(it.id)) {
                musicQueue.add(it)
            }
        }

        if (musicQueue.isNotEmpty()) {
            val idCurrent = SharedPreferencesUtils.getCurrentPlayId(this)
            currentPlayTrack = repository.allTracksLinkedHashMap[idCurrent]

            if (plaC != null) {
                playListCurrent = PlayListType.entries.firstOrNull { it.name == plaC.type }?.let { AnyListBase(plaC.listID, it) }
                if (plaC.type == PlayListType.Queue.name && plaC.listID > 0) {
                    val queueInfo = db.playback().queue(plaC.listID)
                    val ids = db.playback().ids(plaC.listID)
                    val available = ids.indices.filter { repository.allTracksLinkedHashMap.containsKey(ids[it]) }
                    if (queueInfo != null && available.map { ids[it] } == musicQueue.map { it.id }) {
                        savedOrdinals = available.takeIf { it.size != ids.size }
                        restoredIndex = available.indexOf(queueInfo.cursor).takeIf {
                            it >= 0 && musicQueue[it].id == idCurrent
                        }
                        if (restoredIndex != null) restoredPosition = queueInfo.positionMs.coerceAtLeast(0)
                    } else {
                        playListCurrent = null
                    }
                }
            }
        }
    }

    private suspend fun loadPlayConfig() {
        val config = db.PlayConfigDao().findConfig()
        autoHandleFocus = SharedPreferencesUtils.getAutoHandleAudioFocus(this)
        // 应用到 Player (需切换回主线程)
        withContext(Dispatchers.Main) {
            exoPlayer.repeatMode = config?.repeatModel ?: Player.REPEAT_MODE_ALL
            setAutoHandleAudioFocus(autoHandleFocus)
        }
    }

    private fun applyLoadedDataToPlayer() {
        // 音量
        val volume = SharedPreferencesUtils.getVolume(this)
        exoPlayer.volume = volume / 100f

        // 应用音效参数
        effectManager.applyPlaybackParameters(exoPlayer)

        // 恢复队列
        // A reconnected controller may have supplied a new queue while Room was loading.
        if (musicQueue.isNotEmpty() && exoPlayer.mediaItemCount == 0) {
            val mediaItems = musicQueue.map { MediaItemUtils.musicItemToMediaItem(it) }

            exoPlayer.shuffleModeEnabled = SharedPreferencesUtils.getEnableShuffle(this)
//            exoPlayer.setMediaItems(mediaItems)

            // 恢复位置
            val currentIndex = restoredIndex ?: musicQueue.indexOfFirst { it.id == currentPlayTrack?.id }
                .let { if (it == -1) 0 else it }
            var position = restoredPosition ?: SharedPreferencesUtils.getCurrentPosition(this).coerceAtLeast(0)
            if ((currentPlayTrack?.duration ?: 0L) > 0 && position >= currentPlayTrack!!.duration) position = 0

//            exoPlayer.seekTo(currentIndex, position)
            exoPlayer.setMediaItems(mediaItems, currentIndex, position)
            val id = activeQueueId()
            if (id != null) restoreMode(id)
            else if (exoPlayer.shuffleModeEnabled) mode(0L)?.let(::order)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = false // 默认不自动播放
        }
    }

    /**
     * 处理歌曲信息更新
     * 1. 更新 Repository 缓存
     * 2. 更新播放队列 musicQueue
     * 3. 如果是当前播放歌曲，刷新 UI/Widget
     * 4. 更新队列数据库
     */
    suspend fun handleTrackUpdate(id: Long): MusicItem? {
        // 1. 获取最新数据
        val updatedItem = repository.reloadTrack(id) ?: return null

        // 2. 更新播放队列 (在主线程操作以避免并发问题，因为 musicQueue 是 UI 数据源)
        // 需切换到 Main，因为 musicQueue 可能正在被 Adapter 或 ExoPlayer 访问
        withContext(Dispatchers.Main) {
            var isCurrentTrackUpdated = false

            // 遍历队列，找到所有 ID 匹配的项进行更新
            // (队列中可能存在重复的同一首歌，所以要遍历整个列表)
            musicQueue.forEach { item ->
                if (item.id == id) {
                    // 逐个属性复制，保持对象引用不变，或者直接替换对象
                    // 这里推荐更新属性，这样引用的地方都能感知
                    item.name = updatedItem.name
                    item.path = updatedItem.path
                    item.duration = updatedItem.duration
                    item.displayName = updatedItem.displayName
                    item.album = updatedItem.album
                    item.albumId = updatedItem.albumId
                    item.artist = updatedItem.artist
                    item.artistId = updatedItem.artistId
                    item.genre = updatedItem.genre
                    item.genreId = updatedItem.genreId
                    item.year = updatedItem.year
                    item.songNumber = updatedItem.songNumber
                    // tableId 和 priority 不需要变
                }
            }

            // 3. 检查是否需要更新当前播放信息
            if (currentPlayTrack?.id == id) {
                // 更新 currentPlayTrack 的引用或属性
                currentPlayTrack?.let {
                    it.name = updatedItem.name
                    it.artist = updatedItem.artist
                    it.album = updatedItem.album
                    // ... 其他属性
                }
                isCurrentTrackUpdated = true

                // 刷新 Widget 和 通知栏
                updateWidget(exoPlayer.isPlaying)
                // 如果你需要刷新系统媒体通知的 Metadata，Media3 通常会自动读取
                // 但如果属性变了，可能需要 invalidate
//                mediaSession?.player?.invalidateMediaLibraryInformation()
            }

            // 4. 持久化更新到数据库 (切换回 IO)
            serviceScope.launch(Dispatchers.IO) {
                // 如果 QueueDao 支持 update(item)，则直接更新
                // 考虑到队列中该 ID 可能有多条，且我们已经修改了内存对象
                // 最简单暴力且安全的方法是重写队列 (或者 updateAll)
                dbQueueWriteMutex.withLock {
                    // 方法 A: update 单个对象 (如果 Room Entity 主键是 tableId 而不是 songId，这样做很难)
                    // 方法 B: 既然 musicQueue 已经在内存中更新了，直接覆盖保存
                    // 考虑到性能，如果队列很长，最好是 QueueDao().update(musicItem) WHERE songId = :id
                    // 但为了保持一致性，这里沿用之前的全量保存逻辑
                    db.QueueDao().deleteAllQueue()
                    if (musicQueue.isNotEmpty()) {
                        db.QueueDao().insertAll(musicQueue)
                    }
                }
            }
        }

        return updatedItem
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaSession
    }

    override fun onDestroy() {
        focusWake.clearTimer()
        Studio.flushEdits()
        interaction.close()
        headsetCallback?.close()
        logPlayback(false)
        checkpointQueue()
        exoPlayer.removeListener(playerListener)
        // 取消所有协程
        trackSwitchJob?.cancel()
        serviceJob.cancel()

        stopForeground(STOP_FOREGROUND_REMOVE)
        sleepManager.stopTimer()

        SharedPreferencesUtils.saveCurrentDuration(this, exoPlayer.currentPosition)

        currentOutput?.removeOnRoutingChangedListener(routeListener)
        AudioDataRepository.attach(null, 0)
        currentOutput = null
        Studio.processor = null
        effectManager.release()
        if (this::usbDacManager.isInitialized) {
            usbDacManager.release()
        }
        mediaSession?.release()
        exoPlayerInstance = null
        exoPlayer.release()

        if (this::audioManager.isInitialized && headsetCallback != null) {
            audioManager.unregisterAudioDeviceCallback(headsetCallback)
        }
        super.onDestroy()
    }

    companion object {
        var exoPlayerInstance: ExoPlayer? = null
            private set
    }
}