package com.ztftrue.music.ui.play

import android.os.Bundle
import com.ztftrue.music.play.prepareAudioEdit
import android.util.Log
import android.view.MotionEvent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Adjust
import androidx.compose.material.icons.outlined.CodeOff
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignJustify
import androidx.compose.material.icons.outlined.FormatShapes
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SwipeVertical
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.SessionResult
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import androidx.palette.graphics.Palette
import com.google.common.util.concurrent.ListenableFuture
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.Router
import com.ztftrue.music.play.MediaItemUtils
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.model.DictionaryApp
import com.ztftrue.music.sqlData.model.MusicItem
import com.ztftrue.music.ui.public.AddMusicToPlayListDialog
import com.ztftrue.music.ui.public.CreatePlayListDialog
import com.ztftrue.music.ui.public.DeleteTip
import com.ztftrue.music.ui.public.OperateDialog
import com.ztftrue.music.ui.public.SaveProcessedAudioDialog
import com.ztftrue.music.ui.public.TopBar
import com.ztftrue.music.utils.CustomSlider
import com.ztftrue.music.utils.DialogOperate
import com.ztftrue.music.utils.DialogOperate.openOpenArtistById
import com.ztftrue.music.utils.MutableListExtension.removeLastSafe
import com.ztftrue.music.utils.OperateType
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.deleteTrackUpdate
import com.ztftrue.music.utils.Utils.toPx
import com.ztftrue.music.utils.trackManager.PlaylistManager
import com.ztftrue.music.utils.trackManager.SongsUtils
import com.ztftrue.music.utils.trackManager.TracksManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

const val CoverID = 0
const val LyricsID = 1
const val EqualizerID = 2
const val EffectID = 3
const val VideoID = 4

data class PlayingViewTab(
    val name: String,
    val id: Int,
    var priority: Int,
)


@OptIn(
    ExperimentalMaterial3Api::class
)
@Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
@UnstableApi
@Composable
fun PlayingPage(
    navController: SnapshotStateList<Any>,
    musicViewModel: MusicViewModel,
) {
    val context = LocalContext.current
    val currentTrack = musicViewModel.currentPlay.value
    val isCurrentTrackVideo = musicViewModel.videoSupportEnable.value &&
        currentTrack != null &&
        (Utils.isVideoPath(currentTrack.path) || currentTrack.id < 0)

    val playViewTab: Array<PlayingViewTab> = remember(isCurrentTrackVideo) {
        if (isCurrentTrackVideo) {
            arrayOf(
                PlayingViewTab("Cover", CoverID, 1),
                PlayingViewTab("Lyrics", LyricsID, 1),
                PlayingViewTab("Equalizer", EqualizerID, 1),
                PlayingViewTab("Effect", EffectID, 1),
                PlayingViewTab("Video", VideoID, 1),
            )
        } else {
            arrayOf(
                PlayingViewTab("Cover", CoverID, 1),
                PlayingViewTab("Lyrics", LyricsID, 1),
                PlayingViewTab("Equalizer", EqualizerID, 1),
                PlayingViewTab("Effect", EffectID, 1),
            )
        }
    }
    val pagerTabState = rememberPagerState { playViewTab.size }
    when (playViewTab.getOrNull(pagerTabState.currentPage)?.id) {
        EqualizerID, EffectID -> com.ztftrue.music.play.MonitorAudioEdits()
    }
    val coroutineScope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    var isCheckedAudoDismissDicPop by remember {
        musicViewModel.autoDismissDicPop
    }

    @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
    var showAddPlayListDialog by remember { mutableStateOf(false) }
    var showCreatePlayListDialog by remember { mutableStateOf(false) }
    var repeatModel by remember { mutableIntStateOf(musicViewModel.repeatModel.intValue) }
    var music: MusicItem? = musicViewModel.currentPlay.value

    @Suppress("ASSIGNED_VALUE_IS_NEVER_READ")
    var showDeleteTip by remember { mutableStateOf(false) }
    var showSaveAudioDialog by remember { mutableStateOf(false) }

    LaunchedEffect(playViewTab.size) {
        if (pagerTabState.currentPage >= playViewTab.size) {
            pagerTabState.scrollToPage(0)
        }
    }

    LaunchedEffect(music) {
        if (music == null) {
            navController.removeLastSafe()
        }
    }

    LaunchedEffect(pagerTabState.currentPage) {
        if (playViewTab.getOrNull(pagerTabState.currentPage)?.id != LyricsID) {
            musicViewModel.dismissLyricsTrigger.intValue++
        }
    }

    if (showDeleteTip && music != null) {
        DeleteTip(music.name, onDismiss = {
            showDeleteTip = false
            if (it) {
                if (TracksManager.removeMusicById(context, music!!.id)) {
                    val bundle = Bundle()
                    bundle.putLong("id", music!!.id)
                    val futureResult: ListenableFuture<SessionResult>? =
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_TRACK_DELETE,
                            bundle
                        )
                    futureResult?.addListener({
                        try {
                            // a. 获取 SessionResult
                            val sessionResult = futureResult.get()
                            // b. 检查操作是否成功
                            if (sessionResult.resultCode == SessionResult.RESULT_SUCCESS) {
                                deleteTrackUpdate(musicViewModel)
                                navController.removeLastSafe()
                            }
                        } catch (e: Exception) {
                            // 处理在获取结果过程中可能发生的异常 (如 ExecutionException)
                            Log.e("Client", "Failed to toggle favorite status", e)
                        }
                    }, ContextCompat.getMainExecutor(context)) // 或者使用主线程的 Executor
                }

            }
        })
    }
    if (showDialog) {
        music = musicViewModel.currentPlay.value
        if (music != null) {
            OperateDialog(
                musicViewModel,
                music = music,
                null,
                onDismiss = { operateType ->
                    showDialog = false
                    when (operateType) {
                        OperateType.AddToQueue -> {
                            musicViewModel.musicQueue.add(music)
                            val mediaItem = MediaItemUtils.musicItemToMediaItem(music)
                            musicViewModel.browser?.addMediaItem(
                                mediaItem
                            )
                        }

                        OperateType.PlayNext -> {
                            val l = musicViewModel.browser?.mediaItemCount
                            val i = if (l == null || l <= 0) {
                                C.INDEX_UNSET
                            } else {
                                musicViewModel.browser?.currentMediaItemIndex
                            }
                            val position = if (i != null) {
                                if (i == C.INDEX_UNSET) {
                                    0
                                } else {
                                    i + 1
                                }
                            } else {
                                0
                            }
                            musicViewModel.musicQueue.add(
                                position,
                                music
                            )
                            val mediaItem = MediaItemUtils.musicItemToMediaItem(music)
                            musicViewModel.browser?.addMediaItem(
                                position,
                                mediaItem
                            )
                        }

                        OperateType.AddToPlaylist -> {
                            showAddPlayListDialog = true
                        }

                        OperateType.RemoveFromPlaylist -> {

                        }

                        OperateType.AddToFavorite -> {
                            // create playlist name is  MY favorite
                        }

                        OperateType.Artist -> {
                            openOpenArtistById(music.artistId, musicViewModel.navController)
//                        viewModel.navController.clearExceptFirst()
//                            musicViewModel.navController.replaceCurrent(Router.PlayListView(artistList))
//                            musicViewModel.navController?.navigate(
//                                Router.PlayListView.withArgs(
//                                    "id" to "${music.artistId}",
//                                    "itemType" to enumToStringForPlayListType(PlayListType.Artists)
//                                ),
//                            ) {
//                                popUpTo(Router.MainView.route) {
//                                    // Inclusive means the start destination is also popped
//                                    inclusive = false
//                                }
//                            }
                        }

                        OperateType.Album -> {
                            DialogOperate.openOpenAlbumById(music, musicViewModel.navController)
                        }

                        OperateType.RemoveFromQueue -> {
                            val index = musicViewModel.musicQueue.indexOfFirst { it.id == music.id }
                            if (index == -1) return@OperateDialog
                            musicViewModel.musicQueue.removeAt(index)
                            musicViewModel.browser?.removeMediaItem(index)
//                            if (musicViewModel.currentPlay.value?.id == music.id) {
//                                musicViewModel.currentMusicCover.value = null
//                                musicViewModel.currentPlay.value =
//                                    musicViewModel.musicQueue[(index) % (musicViewModel.musicQueue.size + 1)]
//                            }
                        }

                        OperateType.EditMusicInfo -> {
                            musicViewModel.navController.add(Router.EditTrackPage(music))
                        }

                        OperateType.DeleteFromStorage -> {
                            showDeleteTip = true
                        }

                        OperateType.SaveProcessedAudio -> {
                            showSaveAudioDialog = true
                        }

                        OperateType.No -> {

                        }

                        else -> {

                        }
                    }
                },
            )
        }

    }
    if (showSaveAudioDialog && music != null) {
        SaveProcessedAudioDialog(
            musicViewModel = musicViewModel,
            music = music,
            onDismiss = {
                showSaveAudioDialog = false
            }
        )
    }
    if (showAddPlayListDialog) {
        if (music != null) {
            AddMusicToPlayListDialog(
                musicViewModel,
                music,
                onDismiss = { playListId, removeDuplicate ->
                    showAddPlayListDialog = false
                    if (playListId != null) {
                        if (playListId == -1L) {
                            showCreatePlayListDialog = true
                        } else {
                            val musics = java.util.ArrayList<MusicItem>(1)
                            musics.add(music)
                            if (PlaylistManager.addMusicsToPlaylist(
                                    context,
                                    playListId,
                                    musics,
                                    removeDuplicate
                                )
                            ) {
                                SongsUtils.refreshPlaylist(musicViewModel)
                            }
                        }
                    }
                })
        }
    }
    if (showCreatePlayListDialog) {
        CreatePlayListDialog(onDismiss = {
            showCreatePlayListDialog = false
            if (!it.isNullOrEmpty()) {
                if (music != null) {
                    Utils.createPlayListAddTrack(it, context, music, musicViewModel, false)
                }
            }
        })
    }
    var popupWindow by remember {
        mutableStateOf(false)
    }
    var visualizationPopupWindow by remember {
        mutableStateOf(false)
    }
    var popupWindowDictionary by remember {
        mutableStateOf(false)
    }
    var isVisualizerFullscreen by remember {
        mutableStateOf(false)
    }
    var isVideoFullscreen by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(showDialog, popupWindow, visualizationPopupWindow, popupWindowDictionary, showAddPlayListDialog, showCreatePlayListDialog, showDeleteTip, isVisualizerFullscreen, isVideoFullscreen) {
        if (showDialog || popupWindow || visualizationPopupWindow || popupWindowDictionary || showAddPlayListDialog || showCreatePlayListDialog || showDeleteTip || isVisualizerFullscreen || isVideoFullscreen) {
            musicViewModel.dismissLyricsTrigger.intValue++
        }
    }

    LaunchedEffect(isCurrentTrackVideo) {
        if (!isCurrentTrackVideo && isVideoFullscreen) {
            isVideoFullscreen = false
        }
    }

    if (isVisualizerFullscreen) {
        VisualizerFullscreenView(
            musicViewModel = musicViewModel,
            onDismiss = {
                isVisualizerFullscreen = false
            }
        )
        return
    }

    if (isVideoFullscreen) {
        VideoFullscreenView(
            musicViewModel = musicViewModel,
            onDismiss = {
                isVideoFullscreen = false
            }
        )
        return
    }
    if (popupWindow) {
        Popup(
            // on below line we are adding
            // alignment and properties.
            alignment = Alignment.TopCenter,
            properties = PopupProperties(),
            offset = IntOffset(
                0.dp.toPx(),
                40.dp.toPx()
            ),
            onDismissRequest = {
                popupWindow = false
            }
        ) {
            val color = MaterialTheme.colorScheme.secondary
            val windowInfo = LocalWindowInfo.current
            val density = LocalDensity.current
            val containerWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
            Column(
                modifier = Modifier
                    .width(
                        (containerWidthDp - 20.dp)
                    )
                    .padding(top = 5.dp)
                    .background(
                        color = MaterialTheme.colorScheme.background,
                        RoundedCornerShape(10.dp)
                    )
                    .border(
                        1.dp,
                        color = MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(10.dp)
                    )
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(60.dp), // Number of columns in the grid
                    contentPadding = PaddingValues(5.dp),
                    state = rememberLazyGridState(),
                    modifier = Modifier
                ) {
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.textAlign.value =
                                    TextAlign.Start
                                SharedPreferencesUtils.saveDisplayAlign(
                                    context,
                                    TextAlign.Start
                                )
                            }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.FormatAlignLeft,
                                contentDescription = "Set lyrics display align left",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp)
                                    .drawBehind {
                                        if (musicViewModel.textAlign.value == TextAlign.Start) {
                                            drawRect(
                                                color = color,
                                                topLeft = Offset(
                                                    0f,
                                                    0f
                                                ),
                                                size = Size(
                                                    size.width,
                                                    size.height
                                                ),
                                                style = Stroke(4f)
                                            )
                                        }
                                    },
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.textAlign.value =
                                    TextAlign.Center
                                SharedPreferencesUtils.saveDisplayAlign(
                                    context,
                                    TextAlign.Center
                                )
                            }) {
                            Icon(
                                imageVector = Icons.Outlined.FormatAlignCenter,
                                contentDescription = "Set lyrics display  align center",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp)
                                    .drawBehind {
                                        if (musicViewModel.textAlign.value == TextAlign.Center) {
                                            drawRect(
                                                color = color,
                                                topLeft = Offset(
                                                    0f,
                                                    0f
                                                ),
                                                size = Size(
                                                    size.width,
                                                    size.height
                                                ),
                                                style = Stroke(4f)
                                            )
                                        }
                                    },
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.textAlign.value =
                                    TextAlign.End
                                SharedPreferencesUtils.saveDisplayAlign(
                                    context,
                                    TextAlign.End
                                )
                            }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.FormatAlignRight,
                                contentDescription = "Set lyrics display align right",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp)
                                    .drawBehind {
                                        if (musicViewModel.textAlign.value == TextAlign.End) {
                                            drawRect(
                                                color = color,
                                                topLeft = Offset(
                                                    0f,
                                                    0f
                                                ),
                                                size = Size(
                                                    size.width,
                                                    size.height
                                                ),
                                                style = Stroke(4f)
                                            )
                                        }
                                    },
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.textAlign.value =
                                    TextAlign.Justify
                                SharedPreferencesUtils.saveDisplayAlign(
                                    context,
                                    TextAlign.Justify
                                )
                            }) {
                            Icon(
                                imageVector = Icons.Outlined.FormatAlignJustify,
                                contentDescription = "Set lyrics display align justify",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp)
                                    .drawBehind {
                                        if (musicViewModel.textAlign.value == TextAlign.Justify)
                                            drawRect(
                                                color = color,
                                                topLeft = Offset(
                                                    0f,
                                                    0f
                                                ),
                                                size = Size(
                                                    size.width,
                                                    size.height
                                                ),
                                                style = Stroke(4f)
                                            )
                                    },
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }

                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.fontSize.intValue -= 1
                                SharedPreferencesUtils.saveFontSize(
                                    context,
                                    musicViewModel.fontSize.intValue
                                )
                            }) {
                            Icon(
                                imageVector = Icons.Outlined.TextDecrease,
                                contentDescription = "Font size decrease",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp),
                            onClick = {
                                musicViewModel.fontSize.intValue += 1
                                SharedPreferencesUtils.saveFontSize(
                                    context,
                                    musicViewModel.fontSize.intValue
                                )
                            }) {
                            Icon(
                                imageVector = Icons.Outlined.TextIncrease,
                                contentDescription = "Font size increase",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .combinedClickable(onLongClick = {
                                    Toast
                                        .makeText(
                                            context,
                                            "Switch auto scroll",
                                            Toast.LENGTH_SHORT
                                        )
                                        .show()
                                }) {
                                    musicViewModel.autoScroll.value =
                                        !musicViewModel.autoScroll.value
                                    SharedPreferencesUtils.saveAutoScroll(
                                        context,
                                        musicViewModel.autoScroll.value
                                    )
                                }
                                .padding(0.dp)
                                .height(50.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.scroll),
                                modifier = Modifier.padding(0.dp),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = TextUnit(
                                    12f,
                                    TextUnitType.Sp
                                ),
                                lineHeight = TextUnit(
                                    12f,
                                    TextUnitType.Sp
                                ),
                            )
                            Switch(
                                checked = musicViewModel.autoScroll.value,
                                modifier = Modifier
                                    .scale(0.5f)
                                    .padding(0.dp),
                                onCheckedChange = {
                                    musicViewModel.autoScroll.value = it
                                    SharedPreferencesUtils.saveAutoScroll(
                                        context,
                                        it
                                    )
                                }
                            )
                        }
                    }
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .combinedClickable(onLongClick = {
                                    Toast
                                        .makeText(
                                            context,
                                            "Switch auto high light",
                                            Toast.LENGTH_SHORT
                                        )
                                        .show()
                                }) {
                                    musicViewModel.autoHighLight.value =
                                        !musicViewModel.autoHighLight.value
                                    SharedPreferencesUtils.saveAutoHighLight(
                                        context,
                                        musicViewModel.autoHighLight.value
                                    )
                                }
                                .padding(0.dp)
                                .height(50.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.highlight),
                                modifier = Modifier.padding(0.dp),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = TextUnit(
                                    12f,
                                    TextUnitType.Sp
                                ),
                                lineHeight = TextUnit(
                                    12f,
                                    TextUnitType.Sp
                                ),
                            )
                            Switch(
                                checked = musicViewModel.autoHighLight.value,
                                modifier = Modifier
                                    .scale(0.5f)
                                    .padding(0.dp),
                                onCheckedChange = {
                                    musicViewModel.autoHighLight.value = it
                                    SharedPreferencesUtils.saveAutoHighLight(
                                        context,
                                        it
                                    )
                                }
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp), onClick = {
                                if (!popupWindowDictionary) {
                                    popupWindowDictionary = true
                                    popupWindow = false
                                }
                            }) {
                            Image(
                                painter = painterResource(
                                    R.drawable.ic_dictionary
                                ),
                                contentDescription = "Set lyrics display format",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp),
                                colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onBackground)
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp), onClick = {
                                musicViewModel.showSlideIndicators.value =
                                    !musicViewModel.showSlideIndicators.value
                                SharedPreferencesUtils.setShowSlideIndicators(
                                    context,
                                    musicViewModel.showSlideIndicators.value
                                )
                            }) {
                            Icon(
                                imageVector = Icons.Outlined.Adjust,
                                contentDescription = "Set show slider indicator",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp),
                                tint = if (musicViewModel.showSlideIndicators.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        IconButton(
                            modifier = Modifier.width(50.dp), onClick = {
                                musicViewModel.showRightIndicator.value =
                                    !musicViewModel.showRightIndicator.value
                                SharedPreferencesUtils.setShowRightIndicator(
                                    context,
                                    musicViewModel.showRightIndicator.value
                                )
                            }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowLeft,
                                contentDescription = "Set show right indicator",
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(24.dp),
                                tint = if (musicViewModel.showRightIndicator.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        modifier = Modifier.width(50.dp),
                        onClick = {
                            popupWindow = false
                        }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close display set popup",
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

            }
        }
    }
    val list = remember {
        mutableStateListOf<DictionaryApp>()
    }
    if (visualizationPopupWindow) {
        Popup(
            // on below line we are adding
            // alignment and properties.
            alignment = Alignment.TopCenter,
            properties = PopupProperties(),
            offset = IntOffset(
                0.dp.toPx(),
                40.dp.toPx()
            ),
            onDismissRequest = {
                visualizationPopupWindow = false
            }
        ) {
            val windowInfo = LocalWindowInfo.current
            val density = LocalDensity.current
            val containerWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
            Column(
                modifier = Modifier
                    .width(
                        (containerWidthDp - 20.dp)
                    )
                    .padding(top = 5.dp)
                    .background(
                        color = MaterialTheme.colorScheme.background,
                        RoundedCornerShape(10.dp)
                    )
                    .border(
                        1.dp,
                        color = MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(10.dp)
                    )
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(5.dp),
                    modifier = Modifier
                ) {
                    item {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Visualization ${if (musicViewModel.musicVisualizationEnable.value) "ON" else "OFF"}",
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = musicViewModel.musicVisualizationEnable.value,
                                onCheckedChange = {
                                    musicViewModel.setVisualizationEnabled(context, it)
                                }
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Cover ${if (musicViewModel.showMusicCover.value) "Show" else "Hide"}",
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                enabled = musicViewModel.musicVisualizationEnable.value,
                                checked = musicViewModel.showMusicCover.value,
                                onCheckedChange = {
                                    musicViewModel.showMusicCover.value = it
                                    SharedPreferencesUtils.saveShowMusicCover(context, it)
                                }
                            )
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                enabled = musicViewModel.musicVisualizationEnable.value,
                                selected = musicViewModel.visualizationMode.value == "Matrix",
                                onClick = {
                                    musicViewModel.visualizationMode.value = "Matrix"
                                    SharedPreferencesUtils.saveVisualizationMode(context, "Matrix")
                                }
                            )
                            Text(
                                text = stringResource(R.string.matrix),
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                enabled = musicViewModel.musicVisualizationEnable.value,
                                selected = musicViewModel.visualizationMode.value == "Spectrum",
                                onClick = {
                                    musicViewModel.visualizationMode.value = "Spectrum"
                                    SharedPreferencesUtils.saveVisualizationMode(context, "Spectrum")
                                }
                            )
                            Text(
                                text = stringResource(R.string.spectrum),
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                enabled = musicViewModel.musicVisualizationEnable.value,
                                selected = musicViewModel.visualizationMode.value == "Milkdrop",
                                onClick = {
                                    musicViewModel.visualizationMode.value = "Milkdrop"
                                    SharedPreferencesUtils.saveVisualizationMode(context, "Milkdrop")
                                }
                            )
                            Text(
                                text = stringResource(R.string.milkdrop),
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                enabled = musicViewModel.musicVisualizationEnable.value,
                                onClick = {
                                    visualizationPopupWindow = false
                                    isVisualizerFullscreen = true
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.fullscreen))
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        modifier = Modifier.width(50.dp),
                        onClick = {
                            visualizationPopupWindow = false
                        }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close display popup",
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

            }
        }
    }
    LaunchedEffect(Unit) {
        val hashMap = HashMap<String, DictionaryApp>()
        musicViewModel.dictionaryAppList.forEach {
            hashMap[it.packageName] = it
        }
        list.addAll(musicViewModel.dictionaryAppList)
        Utils.getAllDictionaryActivity(context)
            .forEachIndexed { index, it ->
                if (hashMap[it.activityInfo.packageName] == null) {
                    list.add(
                        DictionaryApp(
                            index,
                            it.activityInfo.name,
                            it.activityInfo.packageName,
                            it.loadLabel(context.packageManager).toString(),
                            isShow = false,
                            autoGo = false
                        )
                    )
                }
            }
    }
    if (popupWindowDictionary) {
        if (list.isEmpty()) {
            Toast.makeText(
                context,
                stringResource(R.string.no_dictionary_app_tip),
                Toast.LENGTH_SHORT
            ).show()
            popupWindowDictionary = false
        } else {
            Dialog(
                onDismissRequest = {
                    popupWindowDictionary = false
                },
                properties = DialogProperties(
                    usePlatformDefaultWidth = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                ),
                content = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(color = MaterialTheme.colorScheme.background),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.manage_dictionary_app),
                            modifier = Modifier
                                .padding(2.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        HorizontalDivider(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(color = MaterialTheme.colorScheme.onBackground)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        )
                        {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .width(140.dp)
                                    .padding(start = 5.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.auto_dismiss),
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState(0)),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1
                                )
                                Checkbox(
                                    checked = isCheckedAudoDismissDicPop,
                                    onCheckedChange = { v ->
                                        isCheckedAudoDismissDicPop = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                        }
                                )
                            }
                            Text(
                                text = stringResource(R.string.show),
                                modifier = Modifier.width(50.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = stringResource(R.string.auto_go),
                                modifier = Modifier.width(80.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                        ) {

                            items(list.size) { listIndex ->
                                val item = list[listIndex]
                                val itemHeightPx = with(LocalDensity.current) { 60.dp.roundToPx() }
                                var offset by remember { mutableFloatStateOf(0f) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(60.dp)
                                        .graphicsLayer(
                                            translationY = offset,
                                        ),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                )
                                {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .height(60.dp)
                                                .draggable(
                                                    orientation = Orientation.Vertical,
                                                    state = rememberDraggableState { delta ->
                                                        offset += delta
                                                    },
                                                    onDragStopped = { _ ->
                                                        var position =
                                                            listIndex + (offset / itemHeightPx).toInt()
                                                        if (position < 0) {
                                                            position = 0
                                                        }
                                                        if (position > list.size - 1) {
                                                            position = list.size - 1
                                                        }
                                                        if (position != listIndex) {
                                                            list.remove(item)
                                                            list.add(position, item)
                                                        }
                                                        offset = 0f
                                                    }
                                                )) {
                                            Icon(
                                                imageVector = Icons.Outlined.SwipeVertical,
                                                contentDescription = "Down ${item.label} app priority",
                                                modifier = Modifier
                                                    .size(60.dp)
                                                    .padding(15.dp)
                                                    .clip(
                                                        CircleShape
                                                    ),
                                                tint = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                        Box(modifier = Modifier.width(80.dp)) {
                                            Text(
                                                text = item.label,
                                                modifier = Modifier
                                                    .horizontalScroll(rememberScrollState(0)),
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1
                                            )
                                        }

                                    }
                                    var isChecked by remember {
                                        mutableStateOf(false)
                                    }
                                    isChecked = item.isShow
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { v ->
                                            isChecked = v
                                            item.isShow = v
                                        },
                                        modifier = Modifier
                                            .padding(8.dp)
                                            .semantics {
                                                contentDescription =
                                                    if (isChecked) {
                                                        "Show this ${item.name}"
                                                    } else {
                                                        "Hide this ${item.name}"
                                                    }
                                            }
                                    )
                                    var autoGo by remember {
                                        mutableStateOf(false)
                                    }
                                    autoGo = item.autoGo
                                    Column {
                                        Checkbox(
                                            checked = autoGo,
                                            onCheckedChange = { v ->
                                                for ((index, it) in list.withIndex()) {
                                                    if (it.autoGo) {
                                                        list.removeAt(index)
                                                        it.autoGo = false
                                                        list.add(index, it)
                                                        break
                                                    }
                                                }
                                                autoGo = v
                                                item.autoGo = v
                                            },
                                            modifier = Modifier
                                                .padding(8.dp)
                                                .semantics {
                                                    contentDescription =
                                                        if (isChecked) {
                                                            "Auto go ${item.label}"
                                                        } else {
                                                            "Don't auto go ${item.label}"
                                                        }
                                                }
                                        )
                                    }

                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            TextButton(
                                onClick = {
                                    popupWindowDictionary = false
                                },
                                modifier = Modifier
                                    .padding(8.dp)
                                    .fillMaxWidth(0.5f),
                            ) {
                                Text(
                                    stringResource(id = R.string.cancel),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.onBackground)
                                    .width(1.dp)
                                    .height(50.dp)
                            )
                            TextButton(
                                onClick = {
                                    val result =
                                        ArrayList<DictionaryApp>()
                                    list.forEach {
                                        if (it.isShow) {
                                            result.add(it)
                                        }
                                    }
                                    result.forEachIndexed { index, item ->
                                        item.id = index
                                    }
                                    coroutineScope.launch(Dispatchers.IO) {
                                        musicViewModel.getDb(context).DictionaryAppDao()
                                            .deleteAll()
                                        musicViewModel.getDb(context).DictionaryAppDao()
                                            .insertAll(result)
                                    }
                                    musicViewModel.dictionaryAppList.clear()
                                    musicViewModel.dictionaryAppList.addAll(
                                        result
                                    )
                                    popupWindowDictionary = false
                                    musicViewModel.autoDismissDicPop.value =
                                        isCheckedAudoDismissDicPop
                                    SharedPreferencesUtils.setAutoDismissDicPop(
                                        context,
                                        isCheckedAudoDismissDicPop
                                    )
                                },
                                modifier = Modifier
                                    .padding(8.dp)
                                    .fillMaxWidth(),
                            ) {
                                Text(
                                    "Ok",
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            )
        }

    }

    val currentCoverModel by musicViewModel.currentMusicCover
    val fallbackTint = MaterialTheme.colorScheme.primary
    var coverAmbientTint by remember { mutableStateOf(fallbackTint) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        key(musicViewModel.currentPlay.value) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(currentCoverModel.asModel())
                    .allowHardware(false)
                    .crossfade(true)
                    .size(128, 128)
                    .listener(
                        onSuccess = { _, result ->
                            val bmp = result.image.toBitmap()
                            Palette.from(bmp).generate { palette ->
                                val swatch = palette?.vibrantSwatch
                                    ?: palette?.mutedSwatch
                                    ?: palette?.dominantSwatch
                                if (swatch != null) {
                                    coverAmbientTint = Color(swatch.rgb)
                                } else {
                                    coverAmbientTint = fallbackTint
                                }
                            }
                        }
                    )
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.45f,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(56.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.56f),
                            coverAmbientTint.copy(alpha = 0.14f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.90f)
                        )
                    )
                )
        )
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                            musicViewModel.dismissLyricsTrigger.intValue++
                        }
                    }
            ) {
                key(Unit, pagerTabState.currentPage) {
                    TopBar(navController, musicViewModel, containerColor = Color.Transparent, content = {
                        val currentTabId = playViewTab.getOrNull(pagerTabState.currentPage)?.id
                        if (currentTabId == CoverID) {
                            IconButton(
                                modifier = Modifier.width(50.dp), onClick = {
                                    visualizationPopupWindow = !visualizationPopupWindow
                                }) {
                                Icon(
                                    imageVector = Icons.Outlined.Equalizer,
                                    contentDescription = "Set music visualization",
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(24.dp),
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                        if (currentTabId == LyricsID) {
                            IconButton(
                                modifier = Modifier.width(50.dp), onClick = {
                                    popupWindow = !popupWindow
                                }) {
                                Icon(
                                    imageVector = Icons.Outlined.FormatShapes,
                                    contentDescription = "Set lyrics display format",
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(24.dp),
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                        if (currentTabId == VideoID) {
                            IconButton(
                                modifier = Modifier.width(50.dp), onClick = {
                                    isVideoFullscreen = true
                                }) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = stringResource(R.string.fullscreen),
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(24.dp),
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                        IconButton(
                            modifier = Modifier.width(50.dp), onClick = {
                                showDialog = true
                            }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More operate",
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    })
                }
                key(musicViewModel.currentPlay.value) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp)
                    ) {
                        musicViewModel.currentPlay.value?.let { it1 ->
                            Text(
                                text = it1.name,
                                modifier = Modifier
                                    .padding(0.dp)
                                    .horizontalScroll(rememberScrollState(0))
                                    .fillMaxWidth(),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = MaterialTheme.typography.titleSmall.fontSize
                            )
                        }
                    }
                }

                key(Unit) {
                    val currentTab = pagerTabState.currentPage.coerceIn(0, (playViewTab.size - 1).coerceAtLeast(0))
                    SecondaryScrollableTabRow(
                        selectedTabIndex = currentTab,
                        containerColor = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        divider = {},
                        indicator = {
                            TabRowDefaults.SecondaryIndicator(
                                Modifier
                                    .tabIndicatorOffset(currentTab)
                                    .padding(horizontal = 14.dp)
                                    .height(3.0.dp)
                                    .clip(RoundedCornerShape(50)),
                                height = 3.0.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        },
                    ) {
                        playViewTab.forEachIndexed { index, item ->
                            Tab(selected = pagerTabState.currentPage == index, onClick = {
                                coroutineScope.launch {
                                    pagerTabState.animateScrollToPage(index)
                                }
                            }, text = {
                                Text(
                                    text = stringResource(
                                        id = Utils.translateMap[item.name] ?: R.string.app_name
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontSize = 14.sp,
                                )
                            })
                        }
                    }
                }
            }
        },
        content =
            {
                HorizontalPager(
                    state = pagerTabState,
                    beyondViewportPageCount = playViewTab.size,
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(it)
                        .prepareAudioEdit(),
                    userScrollEnabled = false
                ) { id ->
                    when (playViewTab.getOrNull(id)?.id) {
                        CoverID -> {
                            CoverView(
                                musicViewModel = musicViewModel,
                                isSelected = (pagerTabState.currentPage == id && !isVisualizerFullscreen && !isVideoFullscreen),
                                onEnterFullscreen = {
                                    isVisualizerFullscreen = true
                                }
                            )
                        }

                        LyricsID -> {
                            LyricsView(musicViewModel)
                        }

                        EqualizerID -> {
                            key(musicViewModel.currentPlay.value?.id) {
                                EqualizerView(musicViewModel)
                            }
                        }

                        EffectID -> {
                            key(musicViewModel.currentPlay.value?.id) {
                                EffectView(musicViewModel)
                            }
                        }

                        VideoID -> {
                            key(musicViewModel.currentPlay.value?.id) {
                                VideoView(
                                    musicViewModel = musicViewModel,
                                    isSelected = (pagerTabState.currentPage == id && !isVideoFullscreen),
                                    onEnterFullscreen = {
                                        isVideoFullscreen = true
                                    }
                                )
                            }
                        }
                    }

                }
            },
        bottomBar =
            {
                BottomAppBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(
                            (150.dp + WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                                .asPaddingValues().calculateBottomPadding())
                        )
                        .padding(0.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                                musicViewModel.dismissLyricsTrigger.intValue++
                            }
                        },
                    containerColor = Color.Transparent, // 透明背景
                    tonalElevation = 0.dp, // 阴影去掉（可选）
                    contentPadding = PaddingValues(0.dp), // 内容也没有内边距
                    actions = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.82f),
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.96f)
                                        )
                                    )
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .height(
                                    (140.dp + WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                                        .asPaddingValues().calculateBottomPadding())
                                )
                        ) {
                            if ((musicViewModel.currentPlay.value?.duration ?: 0) > 0) {
                                CustomSlider(
                                    modifier = Modifier
                                        .semantics { contentDescription = "Slider" }
                                        .motionEventSpy {
                                            when (it.action) {
                                                MotionEvent.ACTION_DOWN -> {
                                                    musicViewModel.sliderTouching = true
                                                }

                                                MotionEvent.ACTION_MOVE -> {
                                                }

                                                MotionEvent.ACTION_UP -> {
                                                }
                                            }
                                        },
                                    value = musicViewModel.sliderPosition.floatValue,
                                    onValueChange = {
                                        musicViewModel.sliderPosition.floatValue =
                                            it.roundToLong().toFloat()
                                    },
                                    valueRange = 0f..(musicViewModel.currentPlay.value?.duration?.toFloat()
                                        ?: 0f),
                                    steps = 100,
                                    onValueChangeFinished = {
                                        musicViewModel.browser?.seekTo(musicViewModel.sliderPosition.floatValue.toLong())
                                        musicViewModel.sliderTouching = false
                                    },
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = Utils.formatTime(musicViewModel.sliderPosition.floatValue.toLong()),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = Utils.formatTime(
                                            musicViewModel.currentPlay.value?.duration ?: 0
                                        ),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            } else {
                                if (musicViewModel.currentPlay.value != null) {
                                    Text(
                                        text = stringResource(R.string.get_duration_failed),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                            ConstraintLayout(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp),
                            ) {
                                val (playIndicator, playIndicator2, playIndicator3) = createRefs()
                                Row(
                                    modifier = Modifier
                                        .constrainAs(playIndicator) {
                                            bottom.linkTo(anchor = parent.bottom, margin = 0.dp)
                                            start.linkTo(anchor = parent.start, margin = 0.dp)
                                            top.linkTo(anchor = parent.top, margin = 0.dp)
                                        }
                                        .height(60.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    key(musicViewModel.enableShuffleModel.value) {
                                        IconButton(onClick = {
                                            musicViewModel.enableShuffleModel.value =
                                                !musicViewModel.enableShuffleModel.value
                                            val args = Bundle().apply {
                                                putBoolean("queue", true)
                                                putBoolean(
                                                    "enable",
                                                    musicViewModel.enableShuffleModel.value
                                                )
                                                val startId = musicViewModel.currentPlay.value?.id
                                                if (startId != null) {
                                                    putLong(
                                                        MediaCommands.KEY_START_MEDIA_ID,
                                                        startId
                                                    )
                                                }
                                            }
                                            musicViewModel.browser?.sendCustomCommand(
                                                MediaCommands.COMMAND_SMART_SHUFFLE,
                                                args
                                            )
                                        }) {
                                            Icon(
                                                imageVector = if (musicViewModel.enableShuffleModel.value) Icons.Outlined.Shuffle else Icons.Outlined.Shuffle,
                                                contentDescription = "shuffle model",
                                                modifier = Modifier
                                                    .width(50.dp)
                                                    .height(50.dp)
                                                    .padding(5.dp),
                                                tint = if (musicViewModel.enableShuffleModel.value) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(
                                                    alpha = 0.5f
                                                )
                                            )
                                        }
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.constrainAs(playIndicator2) {
                                        bottom.linkTo(anchor = parent.bottom, margin = 0.dp)
                                        start.linkTo(anchor = parent.start, margin = 0.dp)
                                        end.linkTo(anchor = parent.end, margin = 0.dp)
                                        top.linkTo(anchor = parent.top, margin = 0.dp)
                                    }
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.play_previous_song),
                                        contentDescription = "play previous song",
                                        modifier = Modifier
                                            .clickable {
                                                musicViewModel.browser?.seekToPreviousMediaItem()
                                            }
                                            .width(50.dp)
                                            .height(50.dp)
                                            .padding(10.dp),
                                        colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onBackground)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(60.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                val pbState =
                                                    musicViewModel.browser?.isPlaying ?: false
                                                if (pbState) {
                                                    musicViewModel.browser?.pause()
                                                } else {
                                                    musicViewModel.browser?.play()
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            painter = painterResource(
                                                if (musicViewModel.playStatus.value) {
                                                    R.drawable.pause
                                                } else {
                                                    R.drawable.play
                                                }
                                            ),
                                            contentDescription = "Pause",
                                            modifier = Modifier.size(54.dp),
                                            colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onBackground)
                                        )
                                    }
                                    Image(
                                        painter = painterResource(R.drawable.play_next_song),
                                        contentDescription = "Play next song",
                                        modifier = Modifier
                                            .clickable {
                                                musicViewModel.browser?.seekToNextMediaItem()
                                            }
                                            .width(50.dp)
                                            .height(50.dp)
                                            .padding(10.dp),
                                        colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onBackground)
                                    )
                                }
                                Icon(
                                    imageVector = when (repeatModel) {

                                        Player.REPEAT_MODE_ALL -> {
                                            Icons.Outlined.Repeat
                                        }

                                        Player.REPEAT_MODE_ONE -> {
                                            Icons.Outlined.RepeatOne
                                        }

                                        else -> {
                                            Icons.Outlined.CodeOff
                                        }
                                    },
                                    contentDescription = "Repeat model",
                                    modifier = Modifier
                                        .clickable {
                                            when (repeatModel) {
                                                Player.REPEAT_MODE_ALL -> {
                                                    repeatModel = Player.REPEAT_MODE_ONE
                                                    musicViewModel.repeatModel.intValue =
                                                        Player.REPEAT_MODE_ONE
                                                    musicViewModel.browser?.setRepeatMode(
                                                        Player.REPEAT_MODE_ONE
                                                    )
                                                }

                                                Player.REPEAT_MODE_ONE -> {
                                                    repeatModel = Player.REPEAT_MODE_OFF
                                                    musicViewModel.repeatModel.intValue =
                                                        Player.REPEAT_MODE_OFF
                                                    musicViewModel.browser?.setRepeatMode(
                                                        Player.REPEAT_MODE_OFF
                                                    )
                                                }

                                                else -> {
                                                    repeatModel = Player.REPEAT_MODE_ALL
                                                    musicViewModel.repeatModel.intValue =
                                                        Player.REPEAT_MODE_ALL
                                                    musicViewModel.browser?.setRepeatMode(
                                                        Player.REPEAT_MODE_ALL
                                                    )
                                                }
                                            }
                                        }
                                        .width(50.dp)
                                        .height(50.dp)
                                        .padding(10.dp)
                                        .constrainAs(playIndicator3) {
                                            bottom.linkTo(anchor = parent.bottom, margin = 0.dp)
                                            end.linkTo(anchor = parent.end, margin = 0.dp)
                                            top.linkTo(anchor = parent.top, margin = 0.dp)
                                        },
                                    tint = if (repeatModel == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onBackground.copy(
                                        alpha = 0.5f
                                    ) else MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                )

            }
    )
    }

}

