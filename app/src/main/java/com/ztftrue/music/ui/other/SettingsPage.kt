package com.ztftrue.music.ui.other

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.ztftrue.music.BuildConfig
import com.ztftrue.music.MainActivity
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.getCustomCoverModel
import com.ztftrue.music.setCustomCover
import com.ztftrue.music.setSoundFont
import com.ztftrue.music.PlayMusicWidget
import com.ztftrue.music.R
import com.ztftrue.music.ui.public.appTextFieldColors
import com.ztftrue.music.utils.trackManager.SongsUtils
import com.ztftrue.music.sqlData.model.ARTIST_TYPE
import com.ztftrue.music.sqlData.model.FilterFolder
import com.ztftrue.music.sqlData.model.LYRICS_TYPE
import com.ztftrue.music.sqlData.model.MainTab
import com.ztftrue.music.sqlData.model.StorageFolder
import com.ztftrue.music.sqlData.model.TRACKS_TYPE
import com.ztftrue.music.ui.public.AppSectionCard
import com.ztftrue.music.ui.public.BackTopBar
import com.ztftrue.music.ui.widget.WidgetConfigContent
import com.ztftrue.music.utils.LyricsSettings.FIRST_EMBEDDED_LYRICS
import com.ztftrue.music.utils.SharedPreferencesName.LYRICS_SETTINGS
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.openBrowser
import com.ztftrue.music.utils.model.FolderList
import com.ztftrue.music.utils.model.LanguageModel
import com.ztftrue.music.utils.trackManager.FolderManger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale


/**
 * show all music of playlist
 */
@UnstableApi
@Composable
fun SettingsPage(
    musicViewModel: MusicViewModel,
    navController: SnapshotStateList<Any>,
) {
    val context = LocalContext.current
    val videoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            musicViewModel.setVideoSupportEnable(context, true)
        } else {
            Toast.makeText(context, R.string.video_support_enable, Toast.LENGTH_SHORT).show()
        }
    }
    val coverImagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            musicViewModel.setCustomCover(context, uri)
        }
    }
    val soundFontPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            musicViewModel.setSoundFont(context, uri)
        }
    }
    var showSoundFontDialog by remember { mutableStateOf(false) }
    var durationValue by remember { mutableStateOf("0") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var expanded by remember { mutableStateOf(false) }
    var showClearAlbumCache by remember { mutableStateOf(false) }
    var preferEmbedded by remember {
        mutableStateOf(
            context.getSharedPreferences(
                LYRICS_SETTINGS, Context.MODE_PRIVATE
            )
                .getBoolean(FIRST_EMBEDDED_LYRICS, false)
        )
    }
    var autoToTopRandom by remember {
        mutableStateOf(
            SharedPreferencesUtils.getAutoToTopRandom(context)
        )
    }
    var mergeAlbum by remember {
        mutableStateOf(
            SharedPreferencesUtils.getMergeAlbum(context)
        )
    }

    var showDialog by remember { mutableStateOf(false) }
    var showScanModeDialog by remember { mutableStateOf(false) }
    var showManageFilterFoldersDialog by remember { mutableStateOf(false) }
    var showLyricsFolderDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showSetListIndicatorDialog by remember { mutableStateOf(false) }
    var showReplaceCoverDialog by remember { mutableStateOf(false) }
    var showSetLanguageDialog by remember { mutableStateOf(false) }
    var showSetWidgetDialog by remember { mutableStateOf(false) }
    var showAutoPlaySetDialog by remember { mutableStateOf(false) }
    var showReplayGainDialog by remember { mutableStateOf(false) }
    val openDecoderDialog = remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        durationValue = SharedPreferencesUtils.getIgnoreDuration(context).toString()
    }

    if (showDialog) {
        ManageTabDialog(musicViewModel, onDismiss = { showDialog = false })
    }
    if (showScanModeDialog) {
        ScanModeDialog(musicViewModel = musicViewModel, onDismiss = { showScanModeDialog = false })
    }
    if (showManageFilterFoldersDialog) {
        val isWhitelist =
            musicViewModel.scanMode.intValue == SharedPreferencesUtils.SCAN_MODE_WHITELIST
        ManageFilterFoldersDialog(
            musicViewModel = musicViewModel,
            isWhitelist = isWhitelist,
            onDismiss = { showManageFilterFoldersDialog = false })
    }
    if (showLyricsFolderDialog) {
        ManageLyricsFolderDialog(musicViewModel, onDismiss = { showLyricsFolderDialog = false })
    }
    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
    if (showSetListIndicatorDialog) {
        SetListIndicatorDialog(onDismiss = { showSetListIndicatorDialog = false })
    }
    if (showReplaceCoverDialog) {
        ReplaceCoverDialog(
            musicViewModel = musicViewModel,
            onPickImage = {
                if (context is MainActivity) {
                    context.roseImagPicker()
                } else {
                    coverImagePickerLauncher.launch("image/*")
                }
            },
            onDismiss = { showReplaceCoverDialog = false }
        )
    }
    if (showSetLanguageDialog) {
        SwitchLanguageDialog(onDismiss = { showSetLanguageDialog = false })
    }
    if (showClearAlbumCache) {
        ClearAlbumCoverDialog(onDismiss = { showClearAlbumCache = false })
    }
    if (showSetWidgetDialog) {
        SetWidgetDialog(musicViewModel, onDismiss = { showSetWidgetDialog = false })
    }
    if (showAutoPlaySetDialog) {
        ManageAutoPlayDialog(onDismiss = { showAutoPlaySetDialog = false })
    }
    if (openDecoderDialog.value) {
        AudioDecoderModeDialog(
            musicViewModel = musicViewModel,
            onDismiss = { openDecoderDialog.value = false })
    }
    if (showSoundFontDialog) {
        SoundFontDialog(
            musicViewModel = musicViewModel,
            onPickSoundFont = {
                soundFontPickerLauncher.launch(arrayOf("*/*"))
            },
            onDismiss = { showSoundFontDialog = false }
        )
    }
    if (showReplayGainDialog) {
        ReplayGainDialog(
            musicViewModel = musicViewModel,
            onDismiss = { showReplayGainDialog = false }
        )
    }

    Scaffold(
        modifier = Modifier.padding(start = 0.dp, top = 0.dp, end = 0.dp, bottom = 10.dp),
        topBar = {
            Column {
                BackTopBar(navController, stringResource(id = R.string.settings))
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f)
                )
            }
        },
        bottomBar = { },
        floatingActionButton = {},
        content = {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(it)
            ) {
                // Section 1: Appearance & Interface
                item {
                    SettingsCategoryHeader(stringResource(R.string.settings_category_appearance))
                    SettingsSectionCard {
                    var selectedIndex by remember { musicViewModel.themeSelected }
                    val offset = remember { mutableIntStateOf(0) }
                    val selectedText = if (selectedIndex >= 0) {
                        Utils.items[selectedIndex]
                    } else {
                        R.string.app_name
                    }
                    val themeSubtitle = if (selectedIndex == 3) {
                        "${stringResource(id = selectedText)}\n${stringResource(R.string.theme_follow_music_cover_hint)}"
                    } else {
                        stringResource(id = selectedText)
                    }
                    SettingsItem(
                        title = stringResource(R.string.select_theme),
                        subtitle = themeSubtitle,
                        onClick = { expanded = !expanded },
                        trailingContent = {
                            Box {
                                DropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false },
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                                    offset = DpOffset(
                                        x = 0.dp,
                                        y = with(LocalDensity.current) { offset.intValue.toDp() }
                                    )
                                ) {
                                    Utils.items.forEachIndexed { index, item ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(id = item),
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            },
                                            onClick = {
                                                selectedIndex = index
                                                expanded = false
                                                context.getSharedPreferences(
                                                    "SelectedTheme",
                                                    Context.MODE_PRIVATE
                                                ).edit { putInt("SelectedTheme", index) }
                                                if (index == 3) {
                                                    Toast.makeText(
                                                        context,
                                                        R.string.theme_follow_music_cover_hint,
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                    SettingsItem(
                        title = stringResource(R.string.set_language),
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                try {
                                    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS)
                                    intent.data =
                                        Uri.fromParts("package", context.packageName, null)
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    Log.e("SettingsPage", "Failed to open language settings", e)
                                    Toast.makeText(
                                        context,
                                        R.string.failed_to_open_language_settings,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            } else {
                                showSetLanguageDialog = true
                            }
                        }
                    )
                    SettingsItem(
                        title = stringResource(R.string.manage_tab_items),
                        onClick = { showDialog = true }
                    )
                    SettingsItem(
                        title = stringResource(R.string.set_list_indicator),
                        onClick = { showSetListIndicatorDialog = true }
                    )
                    SettingsItem(
                        title = stringResource(R.string.settings_set_widget_background),
                        onClick = { showSetWidgetDialog = true }
                    )
                    val isCustom = musicViewModel.customMusicCover.value !is Int
                    SettingsItem(
                        title = stringResource(R.string.replace_cover_the_rose),
                        subtitle = stringResource(if (isCustom) R.string.custom_cover else R.string.default_cover),
                        onClick = { showReplaceCoverDialog = true },
                        trailingContent = {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(musicViewModel.getCustomCoverModel())
                                    .crossfade(true)
                                    .size(100, 100)
                                    .build(),
                                contentDescription = stringResource(R.string.cover),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(
                                        width = 0.5.dp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                            )
                        }
                    )
                    }
                }

                // Section 2: Library & Scanning
                item {
                    SettingsCategoryHeader(stringResource(R.string.settings_category_library))
                    SettingsSectionCard {
                    val isWhitelist =
                        musicViewModel.scanMode.intValue == SharedPreferencesUtils.SCAN_MODE_WHITELIST
                    SettingsItem(
                        title = stringResource(R.string.folder_scan_mode),
                        subtitle = if (isWhitelist) stringResource(R.string.scan_mode_whitelist) else stringResource(
                            R.string.scan_mode_blacklist
                        ),
                        onClick = { showScanModeDialog = true }
                    )
                    val isWhitelistFolders =
                        musicViewModel.scanMode.intValue == SharedPreferencesUtils.SCAN_MODE_WHITELIST
                    val folderSubtitle = if (isWhitelistFolders) {
                        if (musicViewModel.whitelistFolders.isEmpty()) stringResource(R.string.no_folders_added)
                        else stringResource(
                            R.string.whitelist_mode_summary,
                            musicViewModel.whitelistFolders.size
                        )
                    } else {
                        if (musicViewModel.blacklistFolders.isEmpty()) stringResource(R.string.no_folders_added)
                        else stringResource(
                            R.string.blacklist_mode_summary,
                            musicViewModel.blacklistFolders.size
                        )
                    }
                    SettingsItem(
                        title = stringResource(
                            if (isWhitelistFolders) R.string.manage_whitelist_folders
                            else R.string.manage_blacklist_folders
                        ),
                        subtitle = folderSubtitle,
                        onClick = { showManageFilterFoldersDialog = true }
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        val saveIgnoreDurationSuccess =
                            stringResource(R.string.ignore_tracks_duration_less_than_s_set_successfully_please_restart_the_app_to_take_effect)
                        Text(
                            text = stringResource(R.string.ignore_tracks_duration_less_than),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = durationValue,
                            onValueChange = { s ->
                                if (!s.contains(".")) {
                                    durationValue = s
                                }
                            },
                            keyboardOptions = KeyboardOptions.Default.copy(
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Number
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    saveIgnoreDuration(
                                        durationValue, context,
                                        String.format(saveIgnoreDurationSuccess, durationValue),
                                        focusRequester,
                                        keyboardController
                                    )
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
                            suffix = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.s),
                                        Modifier.padding(end = 12.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(
                                        onClick = {
                                            saveIgnoreDuration(
                                                durationValue, context,
                                                String.format(
                                                    saveIgnoreDurationSuccess,
                                                    durationValue
                                                ),
                                                focusRequester,
                                                keyboardController
                                            )
                                        },
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.save),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                        thickness = 0.5.dp
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.merge_same_album),
                        subtitle = stringResource(R.string.merge_same_album_desc),
                        checked = mergeAlbum,
                        onCheckedChange = { value ->
                            mergeAlbum = value
                            musicViewModel.setMergeAlbum(context, value)
                        }
                    )
                    SettingsItem(
                        title = stringResource(R.string.clear_album_cover_cache),
                        onClick = { showClearAlbumCache = true }
                    )
                    var playlistStorageMode by remember {
                        mutableIntStateOf(SharedPreferencesUtils.getPlaylistStorageMode(context))
                    }
                    var playlistStorageExpanded by remember { mutableStateOf(false) }
                    val storageOptions = listOf(
                        SharedPreferencesUtils.PLAYLIST_STORAGE_M3U to R.string.playlist_storage_m3u,
                        SharedPreferencesUtils.PLAYLIST_STORAGE_INTERNAL to R.string.playlist_storage_internal
                    )
                    val currentLabel = storageOptions.firstOrNull { it.first == playlistStorageMode }?.second
                        ?: R.string.playlist_storage_m3u
                    SettingsItem(
                        title = stringResource(R.string.playlist_storage_mode),
                        subtitle = "${stringResource(currentLabel)}\n${stringResource(R.string.playlist_storage_desc)}",
                        onClick = { playlistStorageExpanded = !playlistStorageExpanded },
                        trailingContent = {
                            Box {
                                DropdownMenu(
                                    expanded = playlistStorageExpanded,
                                    onDismissRequest = { playlistStorageExpanded = false },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.tertiaryContainer)
                                ) {
                                    storageOptions.forEach { (mode, labelRes) ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(id = labelRes),
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            },
                                            onClick = {
                                                playlistStorageMode = mode
                                                playlistStorageExpanded = false
                                                SharedPreferencesUtils.savePlaylistStorageMode(context, mode)
                                                SongsUtils.refreshPlaylist(musicViewModel)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                    }
                }

                // Section 3: Playback & Audio
                item {
                    SettingsCategoryHeader(stringResource(R.string.settings_category_playback))
                    SettingsSectionCard {
                    SettingsItem(
                        title = stringResource(R.string.settings_set_auto_play),
                        onClick = { showAutoPlaySetDialog = true }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.auto_switch_current_track_to_top_when_random),
                        checked = autoToTopRandom,
                        onCheckedChange = { value ->
                            autoToTopRandom = value
                            SharedPreferencesUtils.setAutoToTopRandom(context, value)
                        }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.track_sound_effect_enable),
                        subtitle = stringResource(R.string.track_sound_effect_enable_desc),
                        checked = musicViewModel.trackEffectEnabled.value,
                        onCheckedChange = { value ->
                            musicViewModel.setTrackEffectEnabled(context, value)
                        }
                    )
                    SettingsSwitchItem(
                        title = stringResource(R.string.gapless_playback),
                        subtitle = stringResource(R.string.gapless_playback_desc),
                        checked = musicViewModel.gaplessPlaybackEnable.value,
                        onCheckedChange = { value ->
                            musicViewModel.setGaplessPlayback(context, value)
                        }
                    )
                    val rgMode = musicViewModel.replayGainMode.intValue
                    val rgPreamp = musicViewModel.replayGainPreampDb.floatValue
                    val rgModeLabel = when (rgMode) {
                        SharedPreferencesUtils.REPLAYGAIN_MODE_TRACK -> stringResource(R.string.replaygain_track)
                        SharedPreferencesUtils.REPLAYGAIN_MODE_ALBUM -> stringResource(R.string.replaygain_album)
                        else -> stringResource(R.string.replaygain_off)
                    }
                    val rgSubtitle = if (rgMode == SharedPreferencesUtils.REPLAYGAIN_MODE_OFF) {
                        "$rgModeLabel\n${stringResource(R.string.replaygain_desc)}"
                    } else {
                        "$rgModeLabel (${String.format("%.1f", rgPreamp)} dB)\n${stringResource(R.string.replaygain_desc)}"
                    }
                    SettingsItem(
                        title = stringResource(R.string.replaygain),
                        subtitle = rgSubtitle,
                        onClick = { showReplayGainDialog = true }
                    )
                    val currentMode = musicViewModel.decoderMode.intValue
                    val modeText = when (currentMode) {
                        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER -> stringResource(R.string.decoder_mode_software)
                        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF -> stringResource(R.string.decoder_mode_hardware)
                        else -> stringResource(R.string.decoder_mode_auto)
                    }
                    SettingsItem(
                        title = stringResource(R.string.audio_decoder),
                        subtitle = modeText,
                        onClick = { openDecoderDialog.value = true }
                    )
                    val sfPath = musicViewModel.soundFontPath.value
                    val sfName = sfPath?.substringAfterLast('/')
                        ?: stringResource(R.string.midi_soundfont_default)
                    SettingsItem(
                        title = stringResource(R.string.midi_soundfont),
                        subtitle = "$sfName\n${stringResource(R.string.midi_soundfont_desc)}",
                        onClick = { showSoundFontDialog = true }
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !musicViewModel.bitPerfectUsbEnable.value
                                musicViewModel.setBitPerfectUsbEnable(context, next)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.bit_perfect_usb),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.bit_perfect_usb_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                )
                            }
                            Switch(
                                checked = musicViewModel.bitPerfectUsbEnable.value,
                                onCheckedChange = {
                                    musicViewModel.setBitPerfectUsbEnable(context, it)
                                }
                            )
                        }
                        if (musicViewModel.connectedDacName.value != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.bit_perfect_dac_connected,
                                        musicViewModel.connectedDacName.value ?: ""
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (musicViewModel.bitPerfectStatus.value.isNotEmpty()) {
                                    Text(
                                        text = musicViewModel.bitPerfectStatus.value,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (musicViewModel.connectedDacSampleRates.isNotEmpty()) {
                                    val ratesText = musicViewModel.connectedDacSampleRates
                                        .sorted()
                                        .joinToString(", ") { "${it / 1000.0}k" }
                                    Text(
                                        text = "Supported: $ratesText Hz",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = 0.7f
                                        )
                                    )
                                }
                                if (musicViewModel.bitPerfectActive.value) {
                                    Text(
                                        text = stringResource(R.string.bit_perfect_volume_notice),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = 0.7f
                                        )
                                    )
                                }
                            }
                        } else if (musicViewModel.bitPerfectUsbEnable.value) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.bit_perfect_dac_not_connected),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                        thickness = 0.5.dp
                    )
                if (BuildConfig.SUPPORT_VIDEO) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.video_support_enable),
                            subtitle = stringResource(R.string.video_support_enable_desc),
                            checked = musicViewModel.videoSupportEnable.value,
                            onCheckedChange = { target ->
                                if (target) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        if (ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.READ_MEDIA_VIDEO
                                            ) == PackageManager.PERMISSION_GRANTED
                                        ) {
                                            musicViewModel.setVideoSupportEnable(context, true)
                                        } else {
                                            videoPermissionLauncher.launch(Manifest.permission.READ_MEDIA_VIDEO)
                                        }
                                    } else {
                                        musicViewModel.setVideoSupportEnable(context, true)
                                    }
                                } else {
                                    musicViewModel.setVideoSupportEnable(context, false)
                                }
                            }
                        )
                }
                    }
                }

                // Section 4: Lyrics
                item {
                    SettingsCategoryHeader(stringResource(R.string.settings_category_lyrics))
                    SettingsSectionCard {
                    SettingsSwitchItem(
                        title = stringResource(R.string.prefer_embedded_lyrics),
                        checked = preferEmbedded,
                        onCheckedChange = { value ->
                            preferEmbedded = value
                            context.getSharedPreferences(
                                LYRICS_SETTINGS,
                                Context.MODE_PRIVATE
                            ).edit { putBoolean(FIRST_EMBEDDED_LYRICS, value) }
                        }
                    )
                    SettingsItem(
                        title = stringResource(R.string.manage_lyrics_folders),
                        onClick = { showLyricsFolderDialog = true }
                    )
                    }
                }

                // Section 5: About
                item {
                    SettingsCategoryHeader(stringResource(R.string.settings_category_about))
                    SettingsSectionCard {
                    SettingsItem(
                        title = stringResource(R.string.about),
                        onClick = { showAboutDialog = true }
                    )
                    }
                }
            }
        }
    )
}

@Composable
fun SettingsSectionCard(content: @Composable ColumnScope.() -> Unit) {
    AppSectionCard(
        modifier = Modifier.padding(horizontal = 12.dp),
        content = content
    )
}

@Composable
fun SettingsCategoryHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
fun SettingsItem(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null
) {
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else Modifier

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(clickableModifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = if (trailingContent != null) 12.dp else 0.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                    )
                }
            }
            if (trailingContent != null) {
                trailingContent()
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
            thickness = 0.5.dp
        )
    }
}

@Composable
fun SettingsSwitchItem(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingsItem(
        title = title,
        subtitle = subtitle,
        onClick = { onCheckedChange(!checked) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    )
}

fun saveIgnoreDuration(
    durationValue: String,
    context: Context,
    successMessage: String,
    focusRequester: FocusRequester,
    keyboardController: SoftwareKeyboardController?
) {
    if (durationValue.isEmpty()) {
        return
    }
    // -1 don't ignore any,0 ignore duration less than or equal 0s,
    SharedPreferencesUtils.setIgnoreDuration(context, durationValue.toLong())
    Toast.makeText(
        context,
        successMessage,
        Toast.LENGTH_SHORT
    ).show()
    focusRequester.freeFocus()
    keyboardController?.hide()
}
