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


@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme.onBackground

    val items = listOf(
        AboutItem(
            title = stringResource(R.string.sourcecode),
            subtitle = "github.com/ZTFtrue/MonsterMusic",
            url = "https://github.com/ZTFtrue/MonsterMusic"
        ),
        AboutItem(
            title = stringResource(R.string.settings_thanks_for_translating),
            subtitle = "github.com/ZTFtrue/MonsterMusic/blob/master/readme.md#contribute-translate",
            url = "https://github.com/ZTFtrue/MonsterMusic/blob/master/readme.md#contribute-translate"
        ),
        AboutItem(
            title = stringResource(R.string.about_item_ffmpeg),
            subtitle = "ffmpeg.org",
            url = "https://ffmpeg.org/"
        ),
        AboutItem(
            title = stringResource(R.string.settings_link_media3),
            subtitle = "developer.android.com/media/media3",
            url = "https://developer.android.com/guide/topics/media/media3"
        ),
        AboutItem(
            title = stringResource(R.string.about_item_compose),
            subtitle = "developer.android.com/jetpack/compose",
            url = "https://developer.android.com/jetpack/compose"
        ),
        AboutItem(
            title = stringResource(R.string.about_item_coil),
            subtitle = "coil-kt.github.io/coil",
            url = "https://coil-kt.github.io/coil/"
        ),
        AboutItem(
            title = stringResource(R.string.about_item_room),
            subtitle = "developer.android.com/training/data-storage/room",
            url = "https://developer.android.com/training/data-storage/room"
        ),
        AboutItem(
            title = stringResource(R.string.settings_link_biquad_designer),
            subtitle = "arachnoid.com/BiQuadDesigner",
            url = "https://arachnoid.com/BiQuadDesigner/index.html"
        ),
        AboutItem(
            title = stringResource(R.string.about_item_cookbook),
            subtitle = "w3.org/TR/audio-eq-cookbook",
            url = "https://www.w3.org/TR/audio-eq-cookbook/"
        )
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp, horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(id = R.string.about_thanks),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )

                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp)
                ) {
                    items(items.size) { index ->
                        val item = items[index]
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .drawBehind {
                                    drawLine(
                                        color = color.copy(alpha = 0.2f),
                                        start = Offset(0f, size.height - 1.dp.toPx()),
                                        end = Offset(size.width, size.height - 1.dp.toPx()),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }
                                .clickable {
                                    openBrowser(item.url, context)
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column {
                                Text(
                                    text = item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(id = R.string.confirm),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable

fun SetListIndicatorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showSlideIndicator by remember { mutableStateOf(false) }
    var showTopIndicator by remember { mutableStateOf(false) }
    var showQueueIndicator by remember { mutableStateOf(false) }
    var showAlbumIndicator by remember { mutableStateOf(false) }
    var showArtistIndicator by remember { mutableStateOf(false) }
    val sharedPreferences =
        context.getSharedPreferences("list_indicator_config", Context.MODE_PRIVATE)
    LaunchedEffect(Unit) {
        showSlideIndicator = sharedPreferences.getBoolean("show_slide_indicator", false)
        showTopIndicator = sharedPreferences.getBoolean("show_top_indicator", false)
        showQueueIndicator = sharedPreferences.getBoolean("show_queue_indicator", false)
        showAlbumIndicator = sharedPreferences.getBoolean("show_album_indicator", false)
        showArtistIndicator = sharedPreferences.getBoolean("show_artist_indicator", false)
    }
    @SuppressLint("ApplySharedPref")
    fun onConfirmation() {
        sharedPreferences.edit {
            putBoolean("show_slide_indicator", showSlideIndicator)
                .putBoolean("show_top_indicator", showTopIndicator)
                .putBoolean("show_queue_indicator", showQueueIndicator)
                .putBoolean("show_album_indicator", showAlbumIndicator)
                .putBoolean("show_artist_indicator", showArtistIndicator)
        }
        onDismiss()
    }


    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = true, dismissOnBackPress = true,
            dismissOnClickOutside = true
        ),
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(color = MaterialTheme.colorScheme.background),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .background(color = MaterialTheme.colorScheme.background),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HorizontalDivider(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(color = MaterialTheme.colorScheme.onBackground)
                    )
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        item {
                            val showSlideDesc =
                                stringResource(R.string.content_description_show_slide_indicator)
                            val hideSlideDesc =
                                stringResource(R.string.content_description_hide_slide_indicator)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp, end = 10.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            )
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.show_slide_indicator),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Checkbox(
                                    checked = showSlideIndicator,
                                    onCheckedChange = { v ->
                                        showSlideIndicator = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (showSlideIndicator) {
                                                showSlideDesc
                                            } else {
                                                hideSlideDesc
                                            }
                                        }
                                )
                            }
                        }
                        item {
                            val showTopDesc =
                                stringResource(R.string.content_description_show_top_indicator)
                            val hideTopDesc =
                                stringResource(R.string.content_description_hide_top_indicator)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp, end = 10.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            )
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.show_top_indicator),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Checkbox(
                                    checked = showTopIndicator,
                                    onCheckedChange = { v ->
                                        showTopIndicator = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (showTopIndicator) {
                                                showTopDesc
                                            } else {
                                                hideTopDesc
                                            }
                                        }
                                )
                            }
                        }
                        item {
                            val showQueueDesc =
                                stringResource(R.string.content_description_show_indicator_in_queue)
                            val hideQueueDesc =
                                stringResource(R.string.content_description_hide_indicator_in_queue)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp, end = 10.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            )
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.show_indicator_in_queue),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Checkbox(
                                    checked = showQueueIndicator,
                                    onCheckedChange = { v ->
                                        showQueueIndicator = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (showQueueIndicator) {
                                                showQueueDesc
                                            } else {
                                                hideQueueDesc
                                            }
                                        }
                                )
                            }
                        }
                        item {
                            val showAlbumDesc =
                                stringResource(R.string.content_description_show_indicator_in_albums)
                            val hideAlbumDesc =
                                stringResource(R.string.content_description_hide_indicator_in_albums)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp, end = 10.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            )
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.show_indicator_in_albums),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Checkbox(
                                    checked = showAlbumIndicator,
                                    onCheckedChange = { v ->
                                        showAlbumIndicator = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (showAlbumIndicator) {
                                                showAlbumDesc
                                            } else {
                                                hideAlbumDesc
                                            }
                                        }
                                )
                            }
                        }
                        item {
                            val showArtistDesc =
                                stringResource(R.string.content_description_show_indicator_in_artists)
                            val hideArtistDesc =
                                stringResource(R.string.content_description_hide_indicator_in_artists)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 10.dp, end = 10.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            )
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.show_indicator_in_artists),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                Checkbox(
                                    checked = showArtistIndicator,
                                    onCheckedChange = { v ->
                                        showArtistIndicator = v
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (showArtistIndicator) {
                                                showArtistDesc
                                            } else {
                                                hideArtistDesc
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
                        onClick = { onDismiss() },
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(0.5f),
                    ) {
                        Text(
                            stringResource(R.string.cancel),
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
                            onConfirmation()
                        },
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),

                        ) {
                        Text(
                            stringResource(id = R.string.confirm),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    )
}

@UnstableApi
@Composable
fun SwitchLanguageDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current

    val language = remember { mutableStateListOf<LanguageModel>() }
    var size by remember { mutableIntStateOf(0) }
    var selectIndex by remember { mutableIntStateOf(0) }
    var locale by remember { mutableStateOf(Locale.getDefault().language) }
    val supportedLanguages = listOf(
        "en",
        "zh",
        "zh-TW",
        "ja",
        "fr",
        "ar",
        "de",
        "eo",
        "hu",
        "ru",
        "tr"
    ) // App-supported languages
    val currentLocale = LocalConfiguration.current.locales[0]
    val systemLanguage = if (currentLocale.country.equals(
            "TW",
            ignoreCase = true
        ) || currentLocale.script.equals("Hant", ignoreCase = true)
    ) {
        "zh-TW"
    } else {
        currentLocale.language
    }
    val followSystemText = stringResource(R.string.language_follow_system)

    LaunchedEffect(Unit) {
        locale = if (systemLanguage in supportedLanguages) {
            systemLanguage // Use system language if supported
        } else {
            "en" // Fallback to English
        }
        language.add(LanguageModel("English", "en"))
        language.add(LanguageModel("中文", "zh"))
        language.add(LanguageModel("繁體中文 (台灣)", "zh-TW"))
        language.add(LanguageModel("日本語", "ja"))
        language.add(LanguageModel("Français", "fr"))
        language.add(LanguageModel("العربية", "ar"))
        language.add(LanguageModel("Deutsch", "de"))
        language.add(LanguageModel("Esperanto", "eo"))
        language.add(LanguageModel("Magyar", "hu"))
        language.add(LanguageModel("Русский", "ru"))
        language.add(LanguageModel("Türkçe", "tr"))
        language.add(LanguageModel(followSystemText, ""))
        val savedLang = SharedPreferencesUtils.getCurrentLanguage(context)
        locale = if (savedLang.isNullOrEmpty()) {
            ""
        } else {
            savedLang
        }
        val foundIndex = language.indexOfFirst { it.code == locale }
        selectIndex = if (foundIndex != -1) foundIndex else language.indexOfFirst { it.code == "" }
            .coerceAtLeast(0)
        size = language.size
    }
    fun onConfirmation() {
        val activity = context as? Activity
        SharedPreferencesUtils.setCurrentLanguage(context, language[selectIndex].code)
        activity?.runOnUiThread {
            activity.recreate()
        }
//      Locale(language[selectIndex].code)
//        val localeList = LocaleListCompat.forLanguageTags("en-US")
//        AppCompatDelegate.setApplicationLocales(localeList)
//        val currentLocale = AppCompatDelegate.getApplicationLocales()[0]
//        Log.d("LanguageChange", "Current Language: $currentLocale")
        onDismiss()
    }


    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = true, dismissOnBackPress = true,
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
                        Text(
                            text = stringResource(R.string.set_language), modifier = Modifier
                                .padding(2.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    items(size) {
                        val item = language[it]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 10.dp, end = 10.dp
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        )
                        {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    modifier = Modifier.width(120.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.name,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                var isChecked by remember {
                                    mutableStateOf(false)
                                }
                                isChecked = it == selectIndex
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { v ->
                                        isChecked = v
                                        selectIndex = it
                                    },
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .semantics {
                                            contentDescription = if (isChecked) {
                                                "Show this language ${item.name}"
                                            } else {
                                                "Hide this language ${item.name}"
                                            }
                                        }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(color = MaterialTheme.colorScheme.onBackground)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(
                        onClick = { onDismiss() },
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(0.5f),
                    ) {
                        Text(
                            stringResource(R.string.cancel),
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
                            onConfirmation()
                        },
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),

                        ) {
                        Text(
                            stringResource(id = R.string.confirm),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

            }
        }
    )
}
