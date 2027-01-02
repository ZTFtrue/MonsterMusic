package com.ztftrue.music.ui.public

import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.model.MusicItem
import com.ztftrue.music.utils.CustomSlider
import com.ztftrue.music.utils.OperateType
import com.ztftrue.music.utils.PlayListType
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.toPx
import com.ztftrue.music.utils.model.AnyListBase
import com.ztftrue.music.utils.trackManager.PlaylistManager
import com.ztftrue.music.utils.trackManager.SongsUtils
import kotlin.math.roundToLong

@Composable
fun MenuActionRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dividerColor: Color = MaterialTheme.colorScheme.outlineVariant,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .drawBehind {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, size.height - 1.dp.toPx()),
                    end = Offset(size.width, size.height - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

@Composable
fun AppSectionCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun appTextFieldColors(): TextFieldColors {
    return TextFieldDefaults.colors(
        errorTextColor = MaterialTheme.colorScheme.primary,
        focusedTextColor = MaterialTheme.colorScheme.primary,
        disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        unfocusedTextColor = MaterialTheme.colorScheme.primary,
        focusedContainerColor = MaterialTheme.colorScheme.background,
        unfocusedContainerColor = MaterialTheme.colorScheme.background,
        cursorColor = MaterialTheme.colorScheme.primary,
        errorCursorColor = MaterialTheme.colorScheme.error,
        focusedIndicatorColor = MaterialTheme.colorScheme.primary,
        unfocusedIndicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledIndicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        errorIndicatorColor = MaterialTheme.colorScheme.error,
        disabledLeadingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        errorLeadingIconColor = MaterialTheme.colorScheme.error,
        disabledTrailingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        errorTrailingIconColor = MaterialTheme.colorScheme.error,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        disabledLabelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        errorLabelColor = MaterialTheme.colorScheme.error,
        disabledPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun VolumeControlPopup(
    musicViewModel: MusicViewModel,
    onDismiss: () -> Unit
) {
    Popup(
        alignment = Alignment.TopCenter,
        properties = PopupProperties(),
        offset = IntOffset(0.dp.toPx(), 40.dp.toPx()),
        onDismissRequest = onDismiss
    ) {
        val windowInfo = LocalWindowInfo.current
        val density = LocalDensity.current
        val containerWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
        Column(
            modifier = Modifier
                .width(containerWidthDp - 20.dp)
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
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        CustomSlider(
                            modifier = Modifier.semantics { contentDescription = "Slider" },
                            value = musicViewModel.volume.intValue.toFloat(),
                            onValueChange = {
                                musicViewModel.volume.intValue = it.roundToLong().toInt()
                            },
                            valueRange = 0f..100f,
                            steps = 100,
                            onValueChangeFinished = {
                                musicViewModel.browser?.setVolume(
                                    musicViewModel.volume.intValue.toFloat() / 100
                                )
                            },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 0.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${musicViewModel.volume.intValue}%",
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.content_description_remove_folder),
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
        }
    }
}

@Composable
fun OperateMenuDialog(
    title: String = stringResource(id = R.string.operate),
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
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
                    text = title,
                    modifier = Modifier.padding(2.dp),
                    color = MaterialTheme.colorScheme.onBackground
                )
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(color = MaterialTheme.colorScheme.onBackground)
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            content = content
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    )
}

@Composable
fun AnyListOperateDialog(
    musicViewModel: MusicViewModel,
    playList: AnyListBase,
    onDismiss: (value: OperateType) -> Unit
) {
    OperateMenuDialog(
        onDismiss = { onDismiss(OperateType.No) }
    ) {
        if (!(musicViewModel.playListCurrent.value?.type?.equals(playList.type) == true
                    && musicViewModel.playListCurrent.value?.id?.equals(playList.id) == true)
        ) {
            MenuActionRow(
                text = stringResource(id = R.string.add_to_queue),
                onClick = {
                    musicViewModel.playListCurrent.value = null
                    onDismiss(OperateType.AddToQueue)
                }
            )
            MenuActionRow(
                text = stringResource(id = R.string.play_next),
                onClick = {
                    musicViewModel.playListCurrent.value = null
                    onDismiss(OperateType.PlayNext)
                }
            )
        }
        MenuActionRow(
            text = stringResource(id = R.string.add_to_playlist),
            onClick = { onDismiss(OperateType.AddToPlaylist) }
        )
    }
}

@Composable
fun PlaylistPickerDialogs(
    musicViewModel: MusicViewModel,
    show: Boolean,
    onDismiss: () -> Unit,
    music: MusicItem? = null,
    onSelectPlaylist: (playListId: Long, removeDuplicate: Boolean) -> Unit,
    onCreatePlaylist: (name: String) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    if (show) {
        AddMusicToPlayListDialog(musicViewModel, music) { playListId, removeDuplicate ->
            onDismiss()
            if (playListId != null) {
                if (playListId == -1L) {
                    showCreateDialog = true
                } else {
                    onSelectPlaylist(playListId, removeDuplicate)
                }
            }
        }
    }
    if (showCreateDialog) {
        CreatePlayListDialog(onDismiss = { name ->
            showCreateDialog = false
            if (!name.isNullOrEmpty()) {
                onCreatePlaylist(name)
            }
        })
    }
}

@Composable
fun ListPlaylistPickerDialogs(
    musicViewModel: MusicViewModel,
    show: Boolean,
    onDismiss: () -> Unit,
    listType: PlayListType,
    listId: Long
) {
    val context = LocalContext.current
    PlaylistPickerDialogs(
        musicViewModel = musicViewModel,
        show = show,
        onDismiss = onDismiss,
        onSelectPlaylist = { playListId, removeDuplicate ->
            Utils.addTracksToPlayList(
                playListId,
                context,
                listType,
                listId,
                musicViewModel,
                removeDuplicate
            )
        },
        onCreatePlaylist = { name ->
            Utils.createPlayListAddTracks(name, context, listType, listId, musicViewModel, false)
        }
    )
}

@UnstableApi
@Composable
fun TracksPlaylistPickerDialogs(
    musicViewModel: MusicViewModel,
    show: Boolean,
    onDismiss: () -> Unit,
    tracks: List<MusicItem>
) {
    val context = LocalContext.current
    PlaylistPickerDialogs(
        musicViewModel = musicViewModel,
        show = show,
        onDismiss = onDismiss,
        onSelectPlaylist = { playListId, removeDuplicate ->
            val ids = ArrayList<MusicItem>(tracks.size)
            tracks.forEach { ids.add(it) }
            if (PlaylistManager.addMusicsToPlaylist(context, playListId, ids, removeDuplicate)) {
                SongsUtils.refreshPlaylist(musicViewModel)
            }
        },
        onCreatePlaylist = { name ->
            val ids = ArrayList<MusicItem>(tracks.size)
            tracks.forEach { ids.add(it) }
            val idPlayList = PlaylistManager.createPlaylist(context, name, ids, false)
            if (idPlayList != null) {
                musicViewModel.sendCommand(MediaCommands.COMMAND_PlAY_LIST_CHANGE)
            } else {
                Toast.makeText(context, R.string.create_failed, Toast.LENGTH_SHORT).show()
            }
        }
    )
}

@Composable
fun TrackPlaylistPickerDialogs(
    musicViewModel: MusicViewModel,
    show: Boolean,
    onDismiss: () -> Unit,
    music: MusicItem,
    onAddedToPlaylist: (playListId: Long) -> Unit = {}
) {
    val context = LocalContext.current
    PlaylistPickerDialogs(
        musicViewModel = musicViewModel,
        show = show,
        onDismiss = onDismiss,
        music = music,
        onSelectPlaylist = { playListId, removeDuplicate ->
            val musics = ArrayList<MusicItem>(1)
            musics.add(music)
            if (PlaylistManager.addMusicsToPlaylist(context, playListId, musics, removeDuplicate)) {
                SongsUtils.refreshPlaylist(musicViewModel)
            }
            onAddedToPlaylist(playListId)
        },
        onCreatePlaylist = { name ->
            Utils.createPlayListAddTrack(name, context, music, musicViewModel, false)
        }
    )
}

@Composable
fun ActionPopup(
    offset: IntOffset = IntOffset(-10.dp.toPx(), 50.dp.toPx()),
    onDismiss: () -> Unit,
    content: LazyListScope.() -> Unit
) {
    Popup(
        alignment = Alignment.TopEnd,
        properties = PopupProperties(),
        offset = offset,
        onDismissRequest = onDismiss,
        content = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .wrapContentSize()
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
                    content = content
                )
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.wrapContentSize()
                ) {
                    IconButton(
                        modifier = Modifier.width(50.dp),
                        onClick = onDismiss
                    ) {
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
    )
}
