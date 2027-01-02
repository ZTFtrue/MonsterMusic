package com.ztftrue.music.ui.public

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.ztftrue.music.ImageSource
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.Router
import com.ztftrue.music.sqlData.model.MusicItem

@UnstableApi
@Composable
fun Bottom(musicViewModel: MusicViewModel, navController: SnapshotStateList<Any>) {
    var currentMusic by remember { mutableStateOf<MusicItem?>(null) }
    val modifier = remember {
        Modifier.clickable {
            navController.remove(Router.MusicPlayerView)
            navController.add(Router.MusicPlayerView)
        }
    }
    LaunchedEffect(musicViewModel.currentPlay.value) {
        currentMusic = musicViewModel.currentPlay.value
    }
    val imageModel: ImageSource by musicViewModel.currentMusicCover

    val context = LocalContext.current




    if (currentMusic == null) return
    val durationMs = (currentMusic?.duration ?: 0L).coerceAtLeast(1L)
    val trackBgColor = MaterialTheme.colorScheme.surfaceVariant
    val trackActiveColor = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            0.5.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        shadowElevation = 4.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            ) {
                val progress = (musicViewModel.sliderPosition.floatValue / durationMs.toFloat()).coerceIn(0f, 1f)
                drawRect(color = trackBgColor)
                if (progress > 0f) {
                    drawRect(
                        color = trackActiveColor,
                        size = Size(width = size.width * progress, height = size.height)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .height(60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                key(musicViewModel.currentPlay.value) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imageModel.asModel())
                            .crossfade(true)
                            .size(120, 120)
                            .build(),
                        contentDescription = "song cover",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                    ) {
                        Text(
                            text = currentMusic?.name ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentMusic?.artist ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                key(Unit) {
                    Image(
                        painter = painterResource(R.drawable.play_previous_song),
                        contentDescription = "play previous song",
                        modifier = Modifier
                            .clickable {
                                musicViewModel.browser?.seekToPreviousMediaItem()
                            }
                            .size(48.dp)
                            .padding(10.dp),
                        colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onSurface)
                    )
                    Image(
                        painter = painterResource(
                            if (musicViewModel.playStatus.value) {
                                R.drawable.pause
                            } else {
                                R.drawable.play
                            }
                        ),
                        contentDescription = if (musicViewModel.playStatus.value) {
                            "pause"
                        } else {
                            "play"
                        },
                        modifier = Modifier
                            .clickable {
                                val pbState = musicViewModel.browser?.isPlaying ?: false
                                if (pbState) {
                                    musicViewModel.browser?.pause()
                                } else {
                                    musicViewModel.browser?.play()
                                }
                            }
                            .size(50.dp)
                            .padding(8.dp),
                        colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onSurface)
                    )
                    Image(
                        painter = painterResource(R.drawable.play_next_song),
                        contentDescription = "Play next song",
                        modifier = Modifier
                            .clickable {
                                musicViewModel.browser?.seekToNextMediaItem()
                            }
                            .size(48.dp)
                            .padding(10.dp),
                        colorFilter = ColorFilter.tint(color = MaterialTheme.colorScheme.onSurface)
                    )
                }
            }
        }
    }

}