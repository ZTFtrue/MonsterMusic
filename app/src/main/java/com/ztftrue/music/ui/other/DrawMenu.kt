package com.ztftrue.music.ui.other

import android.os.Bundle
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import com.ztftrue.music.ImageSource
import com.ztftrue.music.MainActivity
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.Router
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.utils.SharedPreferencesUtils
import com.ztftrue.music.utils.Utils
import kotlinx.coroutines.launch

@UnstableApi
@Composable
@Suppress("UNUSED")
fun DrawMenu(
    pagerState: PagerState,
    drawerState: DrawerState,
    navController: SnapshotStateList<Any>,
    musicViewModel: MusicViewModel,
    activity: MainActivity
) {
    val drawerWidth = 240.dp
    val scope = rememberCoroutineScope()
    val color = MaterialTheme.colorScheme.outlineVariant
    val context = LocalContext.current
    val imageModel: ImageSource by musicViewModel.currentMusicCover
    var disableAudioFocus by remember {
        mutableStateOf(!SharedPreferencesUtils.getAutoHandleAudioFocus(context))
    }

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .width(drawerWidth)
    ) {
        Column(
            Modifier
                .width(drawerWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .background(color = MaterialTheme.colorScheme.background)
                .padding(all = 0.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Top
        ) {
            ConstraintLayout(
                modifier = Modifier
                    .width(drawerWidth)
                    .height(180.dp)
            ) {
                val (bgImage, header) = createRefs()
                AsyncImage(
                    model = R.drawable.large_cover,
                    contentDescription = stringResource(id = R.string.album_cover),
                    modifier = Modifier
                        .width(drawerWidth)
                        .height(200.dp)
                        .background(MaterialTheme.colorScheme.onBackground)
                        .constrainAs(bgImage) {
                            top.linkTo(parent.top)
                            bottom.linkTo(parent.bottom)
                            start.linkTo(parent.start)
                            end.linkTo(parent.end)
                        },
                    contentScale = ContentScale.FillWidth,
                    alignment = Alignment.BottomStart
                )
                AsyncImage(
                    model = imageModel.asModel(),
                    contentDescription = stringResource(id = R.string.album_cover),
                    modifier = Modifier
                        .width(80.dp)
                        .height(80.dp)
                        .clip(CircleShape)
                        .constrainAs(header) {
                            top.linkTo(parent.top, margin = 30.dp)
                            start.linkTo(parent.start, margin = 30.dp)
                        },
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.Center
                )
            }
            Box(
                modifier = Modifier
                    .width(drawerWidth)
                    .height(50.dp)
                    .padding(0.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        scope.launch {
                            drawerState.close()
                        }
                        navController.add(
                            Router.SettingsPage
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.settings),
                    Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                    },
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.disable_audio_focus),
                    Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Checkbox(
                    checked = disableAudioFocus,
                    onCheckedChange = { v ->
                        disableAudioFocus = v
                        SharedPreferencesUtils.setAutoHandleAudioFocus(context, !disableAudioFocus)
                        musicViewModel.browser?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(C.USAGE_MEDIA)
                                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                                .build(),
                            !disableAudioFocus
                        )
                    },
                    modifier = Modifier
                        .padding(4.dp)
                )
            }
            var showFeedBackDialog by remember { mutableStateOf(false) }
            if (showFeedBackDialog) {
                FeedBackDialog {
                    showFeedBackDialog = false
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        scope.launch {
                            drawerState.close()
                        }
                        showFeedBackDialog = true
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.feedback),
                    Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(0.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        Utils.openBrowser(
                            "https://discord.gg/R9YbH9TBbJ",
                            context
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.join_discord),
                    Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clickable {
                        val url = "https://ko-fi.com/ztftrue"
                        try {
                            Utils.openBrowser(url, context)
                        } catch (_: android.content.ActivityNotFoundException) {
                            android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.support_on_kofi),
                    modifier = Modifier.padding(horizontal = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            androidx.compose.material3.HorizontalDivider(color = color)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_APP_EXIT,
                            Bundle.EMPTY
                        )
                        activity.finishAndRemoveTask() // 关闭应用
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.exit_app), Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        val url =
                            "https://github.com/ZTFtrue/MonsterMusic/blob/master/I_need_your_help.md"
                        val intent = CustomTabsIntent
                            .Builder()
                            .build()
                        intent.launchUrl(context, url.toUri())
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(R.string.i_need_your_help),
                    Modifier.padding(start = 10.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .drawBehind {
                        drawLine(
                            color = color,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .clickable {
                        musicViewModel.refreshAllTracks(context)
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = if (musicViewModel.isRefreshing.value)
                            stringResource(R.string.refreshing_tracks)
                        else
                            stringResource(R.string.refresh_tracks),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (musicViewModel.isRefreshing.value) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }

    }
}

@Composable
fun FeedBackDialog(onDismiss: () -> Unit) {

    val context = LocalContext.current

    fun onConfirmation() {
        onDismiss()
    }

    val color = MaterialTheme.colorScheme.outlineVariant
    val feedbackSubject = stringResource(R.string.monster_music_feedback_subject)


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
                Text(
                    text = stringResource(R.string.feedback),
                    modifier = Modifier
                        .padding(2.dp),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.star_share_tip),
                    modifier = Modifier
                        .padding(2.dp),
                    color = MaterialTheme.colorScheme.onBackground
                )

                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(color = MaterialTheme.colorScheme.onSurface)
                )


                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .padding(0.dp)
                                .drawBehind {
                                    drawLine(
                                        color = color,
                                        start = Offset(0f, size.height - 1.dp.toPx()),
                                        end = Offset(size.width, size.height - 1.dp.toPx()),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }
                                .clickable {
                                    onConfirmation()
                                    Utils.openBrowser(
                                        "https://github.com/ZTFtrue/MonsterMusic/issues",
                                        context
                                    )
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = stringResource(R.string.to_github),
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .padding(0.dp)
                                .drawBehind {
                                    drawLine(
                                        color = color,
                                        start = Offset(0f, size.height - 1.dp.toPx()),
                                        end = Offset(size.width, size.height - 1.dp.toPx()),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }
                                .clickable {
                                    onConfirmation()
                                    Utils.sendEmail(
                                        "ztftrue@gmail.com",
                                        feedbackSubject,
                                        context
                                    )
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = stringResource(R.string.send_email),
                                Modifier.padding(start = 10.dp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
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
                            onConfirmation()
                        },
                        modifier = Modifier
                            .padding(8.dp)
                            .fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(R.string.cancel),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    )
}
