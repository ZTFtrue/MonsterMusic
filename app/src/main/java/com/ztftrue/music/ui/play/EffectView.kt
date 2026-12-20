package com.ztftrue.music.ui.play

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.ui.public.SaveProcessedAudioDialog
import com.ztftrue.music.utils.CustomSlider
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffectView(musicViewModel: MusicViewModel) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var selectedCategory by remember { mutableIntStateOf(0) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var showSaveAudioDialog by remember { mutableStateOf(false) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .collect { index ->
                if (!isProgrammaticScroll && listState.isScrollInProgress) {
                    selectedCategory = index.coerceAtMost(8)
                }
            }
    }

    // Categories in user specified order:
    // Preamp, Pitch Speed, Delay Effect, Reverb, Echo, Bass Boost, Spatial Audio, Chorus, Flanger, Polyphony
    val catPreamp = stringResource(R.string.preamp)
    val catPitch = stringResource(R.string.pitch).trimEnd(':', ' ') + " / " + stringResource(R.string.speed).trimEnd(':', ' ')
    val catDelay = stringResource(R.string.delay_effect)
    val catReverb = stringResource(R.string.reverb)
    val catEcho = stringResource(R.string.echo)
    val catBassBoost = stringResource(R.string.bass_boost)
    val catSpatial = stringResource(R.string.spatial_audio)
    val catChorus = stringResource(R.string.chorus)
    val catFlanger = stringResource(R.string.flanger)
    val catPolyphony = stringResource(R.string.polyphony)

    val categories = listOf(
        0 to catPreamp,
        1 to catPitch,
        2 to catDelay,
        3 to catReverb,
        4 to catEcho,
        5 to catBassBoost,
        6 to catSpatial,
        7 to catChorus,
        8 to catFlanger,
        9 to catPolyphony
    )

    // Local mutable states synced with ViewModel
    val pitch = remember { mutableFloatStateOf(musicViewModel.pitch.floatValue) }
    val speed = remember { mutableFloatStateOf(musicViewModel.speed.floatValue) }
    val showPitchFine = remember { mutableStateOf(musicViewModel.showPitchFine.value) }
    val showSpeedFine = remember { mutableStateOf(musicViewModel.showSpeedFine.value) }

    LaunchedEffect(musicViewModel.pitch.floatValue) {
        pitch.floatValue = musicViewModel.pitch.floatValue
    }
    LaunchedEffect(musicViewModel.speed.floatValue) {
        speed.floatValue = musicViewModel.speed.floatValue
    }
    LaunchedEffect(musicViewModel.showPitchFine.value) {
        showPitchFine.value = musicViewModel.showPitchFine.value
    }
    LaunchedEffect(musicViewModel.showSpeedFine.value) {
        showSpeedFine.value = musicViewModel.showSpeedFine.value
    }

    val enableDelay = remember { mutableStateOf(musicViewModel.enableDelay.value) }
    val delayEffectTime =
        remember { mutableFloatStateOf(musicViewModel.delayEffectTime.floatValue) }
    val delayEffectFeedback =
        remember { mutableFloatStateOf(musicViewModel.delayEffectFeedback.floatValue) }
    val delayEffectMix = remember { mutableFloatStateOf(musicViewModel.delayEffectMix.floatValue) }

    val enableReverb = remember { mutableStateOf(musicViewModel.enableReverb.value) }
    val reverbRoomSize = remember { mutableFloatStateOf(musicViewModel.reverbRoomSize.floatValue) }
    val reverbDamping = remember { mutableFloatStateOf(musicViewModel.reverbDamping.floatValue) }
    val reverbMix = remember { mutableFloatStateOf(musicViewModel.reverbMix.floatValue) }

    val enableEcho = remember { mutableStateOf(musicViewModel.enableEcho.value) }
    val delayTime = remember { mutableFloatStateOf(musicViewModel.delayTime.floatValue) }
    val decay = remember { mutableFloatStateOf(musicViewModel.decay.floatValue) }

    val enableBassBoost = remember { mutableStateOf(musicViewModel.enableBassBoost.value) }
    val bassBoostStrength = remember { mutableIntStateOf(musicViewModel.bassBoostStrength.intValue) }

    val enableVirtual = remember { mutableStateOf(musicViewModel.enableVirtual.value) }
    val virtualStrength = remember { mutableIntStateOf(musicViewModel.virtualStrength.intValue) }

    val enableChorus = remember { mutableStateOf(musicViewModel.enableChorus.value) }
    val chorusRate = remember { mutableFloatStateOf(musicViewModel.chorusRate.floatValue) }
    val chorusDepth = remember { mutableFloatStateOf(musicViewModel.chorusDepth.floatValue) }
    val chorusMix = remember { mutableFloatStateOf(musicViewModel.chorusMix.floatValue) }

    val enableFlanger = remember { mutableStateOf(musicViewModel.enableFlanger.value) }
    val flangerRate = remember { mutableFloatStateOf(musicViewModel.flangerRate.floatValue) }
    val flangerDepth = remember { mutableFloatStateOf(musicViewModel.flangerDepth.floatValue) }
    val flangerFeedback =
        remember { mutableFloatStateOf(musicViewModel.flangerFeedback.floatValue) }
    val flangerMix = remember { mutableFloatStateOf(musicViewModel.flangerMix.floatValue) }

    val enablePolyphony = remember { mutableStateOf(musicViewModel.enablePolyphony.value) }
    val polyphonySemitones =
        remember { mutableIntStateOf(musicViewModel.polyphonySemitones.intValue) }
    val polyphonyDetune =
        remember { mutableFloatStateOf(musicViewModel.polyphonyDetune.floatValue) }
    val polyphonyMix = remember { mutableFloatStateOf(musicViewModel.polyphonyMix.floatValue) }

    val enablePreamp = remember { mutableStateOf(musicViewModel.enablePreamp.value) }
    val preampGain = remember { mutableFloatStateOf(musicViewModel.preampGain.floatValue) }

    LaunchedEffect(key1 = musicViewModel.effectConfigVersion.intValue) {
        pitch.floatValue = musicViewModel.pitch.floatValue
        speed.floatValue = musicViewModel.speed.floatValue
        showPitchFine.value = musicViewModel.showPitchFine.value
        showSpeedFine.value = musicViewModel.showSpeedFine.value

        enableDelay.value = musicViewModel.enableDelay.value
        delayEffectTime.floatValue = musicViewModel.delayEffectTime.floatValue
        delayEffectFeedback.floatValue = musicViewModel.delayEffectFeedback.floatValue
        delayEffectMix.floatValue = musicViewModel.delayEffectMix.floatValue

        enableReverb.value = musicViewModel.enableReverb.value
        reverbRoomSize.floatValue = musicViewModel.reverbRoomSize.floatValue
        reverbDamping.floatValue = musicViewModel.reverbDamping.floatValue
        reverbMix.floatValue = musicViewModel.reverbMix.floatValue

        enableEcho.value = musicViewModel.enableEcho.value
        delayTime.floatValue = musicViewModel.delayTime.floatValue
        decay.floatValue = musicViewModel.decay.floatValue

        enableBassBoost.value = musicViewModel.enableBassBoost.value
        bassBoostStrength.intValue = musicViewModel.bassBoostStrength.intValue

        enableVirtual.value = musicViewModel.enableVirtual.value
        virtualStrength.intValue = musicViewModel.virtualStrength.intValue

        enableChorus.value = musicViewModel.enableChorus.value
        chorusRate.floatValue = musicViewModel.chorusRate.floatValue
        chorusDepth.floatValue = musicViewModel.chorusDepth.floatValue
        chorusMix.floatValue = musicViewModel.chorusMix.floatValue

        enableFlanger.value = musicViewModel.enableFlanger.value
        flangerRate.floatValue = musicViewModel.flangerRate.floatValue
        flangerDepth.floatValue = musicViewModel.flangerDepth.floatValue
        flangerFeedback.floatValue = musicViewModel.flangerFeedback.floatValue
        flangerMix.floatValue = musicViewModel.flangerMix.floatValue

        enablePolyphony.value = musicViewModel.enablePolyphony.value
        polyphonySemitones.intValue = musicViewModel.polyphonySemitones.intValue
        polyphonyDetune.floatValue = musicViewModel.polyphonyDetune.floatValue
        polyphonyMix.floatValue = musicViewModel.polyphonyMix.floatValue

        enablePreamp.value = musicViewModel.enablePreamp.value
        preampGain.floatValue = musicViewModel.preampGain.floatValue
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
    ) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (musicViewModel.trackEffectEnabled.value) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                }
            )
        ) {
            Text(
                text = if (musicViewModel.trackEffectEnabled.value) {
                    stringResource(R.string.track_sound_effect_enable)
                } else {
                    stringResource(R.string.track_sound_effect_global)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (musicViewModel.trackEffectEnabled.value) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        // Category Filter Chips Header - click to scroll position, not change page
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
//            OutlinedButton(
//                onClick = { showSaveAudioDialog = true },
//                enabled = musicViewModel.currentPlay.value != null,
//                modifier = Modifier.height(32.dp),
//                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
//            ) {
//                Text(
//                    text = stringResource(R.string.save_processed_audio),
//                    color = MaterialTheme.colorScheme.onBackground,
//                    style = MaterialTheme.typography.bodySmall
//                )
//            }
            categories.forEach { (id, label) ->
                FilterChip(
                    selected = selectedCategory == id,
                    onClick = {
                        selectedCategory = id
                        coroutineScope.launch {
                            isProgrammaticScroll = true
                            listState.animateScrollToItem(id)
                            isProgrammaticScroll = false
                        }
                    },
                    label = {
                        Text(
                            text = label,
                            fontWeight = if (selectedCategory == id) FontWeight.Medium else FontWeight.Light
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        labelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    border = null
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(color = MaterialTheme.colorScheme.outlineVariant)
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {


            // 1. Pitch & Speed
            item {
                val pitchHundredths = DualKnobHelper.toTotalHundredths(pitch.floatValue)
                val coarsePitch = DualKnobHelper.getBigValue(pitchHundredths)
                val speedHundredths = DualKnobHelper.toTotalHundredths(speed.floatValue)
                val coarseSpeed = DualKnobHelper.getBigValue(speedHundredths)

                EffectCard(
                    title = stringResource(R.string.pitch).trimEnd(':', ' ') + " & " + stringResource(R.string.speed).trimEnd(':', ' '),
                    onReset = {
                        musicViewModel.pitch.floatValue = 1f
                        pitch.floatValue = 1f
                        val bundleP = Bundle().apply { putFloat("pitch", 1f) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_CHANGE_PITCH,
                            bundleP
                        )

                        musicViewModel.speed.floatValue = 1f
                        speed.floatValue = 1f
                        musicViewModel.browser?.setPlaybackSpeed(1f)
                    }
                ) {
                    // Pitch Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pitch).trimEnd(':', ' ') + ": " + String.format(
                                Locale.ROOT,
                                if (showPitchFine.value || (pitchHundredths % 10 != 0)) "%.2fx" else "%.1fx",
                                pitch.floatValue
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.fine),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Switch(
                                checked = showPitchFine.value,
                                modifier = Modifier
                                    .scale(0.7f)
                                    .semantics {
                                        contentDescription = "Pitch Fine Switch"
                                    },
                                onCheckedChange = {
                                    showPitchFine.value = it
                                    musicViewModel.showPitchFine.value = it
                                    val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                                    musicViewModel.browser?.sendCustomCommand(
                                        MediaCommands.COMMAND_SET_SHOW_PITCH_FINE,
                                        bundle
                                    )
                                }
                            )
                        }
                    }

                    // Pitch Coarse Slider
                    CustomSlider(
                        modifier = Modifier
                            .semantics {
                                contentDescription = "Pitch Slider"
                            }
                            .fillMaxWidth(),
                        value = coarsePitch,
                        onValueChange = {
                            val newBigTenths = (it * 10f).roundToInt()
                            val v = if (showPitchFine.value) {
                                val offset = DualKnobHelper.getSmallOffset(pitchHundredths)
                                (newBigTenths * 10 + offset) / 100f
                            } else {
                                newBigTenths / 10f
                            }
                            pitch.floatValue = v
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14,
                        onValueChangeFinished = {
                            musicViewModel.pitch.floatValue = pitch.floatValue
                            val bundle = Bundle().apply { putFloat("pitch", pitch.floatValue) }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_CHANGE_PITCH,
                                bundle
                            )
                        }
                    )

                    // Pitch Fine Slider (Conditional)
                    if (showPitchFine.value) {
                        val smallMin = DualKnobHelper.getSmallMin(pitchHundredths)
                        val smallMax = DualKnobHelper.getSmallMax(pitchHundredths)

                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.fine) + ": " + String.format(
                                    Locale.ROOT,
                                    "%.2fx",
                                    pitch.floatValue
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = String.format(Locale.ROOT, "(%.2f ~ %.2f)", smallMin, smallMax),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        CustomSlider(
                            modifier = Modifier
                                .semantics {
                                    contentDescription = "Pitch Fine Slider"
                                }
                                .fillMaxWidth(),
                            value = pitch.floatValue.coerceIn(smallMin, smallMax),
                            onValueChange = {
                                pitch.floatValue = (it * 100f).roundToInt() / 100f
                            },
                            valueRange = smallMin..smallMax,
                            steps = 8,
                            onValueChangeFinished = {
                                musicViewModel.pitch.floatValue = pitch.floatValue
                                val bundle = Bundle().apply { putFloat("pitch", pitch.floatValue) }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_CHANGE_PITCH,
                                    bundle
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Speed Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.speed).trimEnd(':', ' ') + ": " + String.format(
                                Locale.ROOT,
                                if (showSpeedFine.value || (speedHundredths % 10 != 0)) "%.2fx" else "%.1fx",
                                speed.floatValue
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.fine),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Switch(
                                checked = showSpeedFine.value,
                                modifier = Modifier
                                    .scale(0.7f)
                                    .semantics {
                                        contentDescription = "Speed Fine Switch"
                                    },
                                onCheckedChange = {
                                    showSpeedFine.value = it
                                    musicViewModel.showSpeedFine.value = it
                                    val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                                    musicViewModel.browser?.sendCustomCommand(
                                        MediaCommands.COMMAND_SET_SHOW_SPEED_FINE,
                                        bundle
                                    )
                                }
                            )
                        }
                    }

                    // Speed Coarse Slider
                    CustomSlider(
                        modifier = Modifier
                            .semantics {
                                contentDescription = "Speed Slider"
                            }
                            .fillMaxWidth(),
                        value = coarseSpeed,
                        onValueChange = {
                            val newBigTenths = (it * 10f).roundToInt()
                            val v = if (showSpeedFine.value) {
                                val offset = DualKnobHelper.getSmallOffset(speedHundredths)
                                (newBigTenths * 10 + offset) / 100f
                            } else {
                                newBigTenths / 10f
                            }
                            speed.floatValue = v
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14,
                        onValueChangeFinished = {
                            musicViewModel.speed.floatValue = speed.floatValue
                            musicViewModel.browser?.setPlaybackSpeed(speed.floatValue)
                        }
                    )

                    // Speed Fine Slider (Conditional)
                    if (showSpeedFine.value) {
                        val smallMin = DualKnobHelper.getSmallMin(speedHundredths)
                        val smallMax = DualKnobHelper.getSmallMax(speedHundredths)

                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.fine) + ": " + String.format(
                                    Locale.ROOT,
                                    "%.2fx",
                                    speed.floatValue
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = String.format(Locale.ROOT, "(%.2f ~ %.2f)", smallMin, smallMax),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        CustomSlider(
                            modifier = Modifier
                                .semantics {
                                    contentDescription = "Speed Fine Slider"
                                }
                                .fillMaxWidth(),
                            value = speed.floatValue.coerceIn(smallMin, smallMax),
                            onValueChange = {
                                speed.floatValue = (it * 100f).roundToInt() / 100f
                            },
                            valueRange = smallMin..smallMax,
                            steps = 8,
                            onValueChangeFinished = {
                                musicViewModel.speed.floatValue = speed.floatValue
                                musicViewModel.browser?.setPlaybackSpeed(speed.floatValue)
                            }
                        )
                    }
                }
            }

            // 1. Delay Effect
            item {
                EffectCard(
                    title = stringResource(R.string.delay_effect),
                    enabled = enableDelay.value,
                    onCheckedChange = {
                        enableDelay.value = it
                        musicViewModel.enableDelay.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_DELAY_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        delayEffectTime.floatValue = 0.35f
                        delayEffectFeedback.floatValue = 0.4f
                        delayEffectMix.floatValue = 0.4f
                        musicViewModel.delayEffectTime.floatValue = 0.35f
                        musicViewModel.delayEffectFeedback.floatValue = 0.4f
                        musicViewModel.delayEffectMix.floatValue = 0.4f

                        val bundle = Bundle().apply {
                            putFloat(MediaCommands.KEY_DELAY, 0.35f)
                            putFloat(MediaCommands.KEY_FEEDBACK, 0.4f)
                            putFloat(MediaCommands.KEY_MIX, 0.4f)
                        }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_DELAY_SET_PARAMS,
                            bundle
                        )
                    }
                ) {
                    // Delay Time (0.01s - 2.00s)
                    Text(
                        text = stringResource(R.string.delay_time) + ": " + String.format(
                            Locale.ROOT,
                            "%.2f s",
                            delayEffectTime.floatValue
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = delayEffectTime.floatValue,
                        onValueChange = {
                            delayEffectTime.floatValue = (it * 100f).roundToInt() / 100f
                        },
                        enabled = enableDelay.value,
                        valueRange = 0.01f..2.0f,
                        steps = 198,
                        onValueChangeFinished = {
                            musicViewModel.delayEffectTime.floatValue = delayEffectTime.floatValue
                            sendDelayParams(
                                musicViewModel,
                                delayEffectTime.floatValue,
                                delayEffectFeedback.floatValue,
                                delayEffectMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Feedback (0% - 85%)
                    Text(
                        text = stringResource(R.string.delay_feedback) + ": " + (delayEffectFeedback.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = delayEffectFeedback.floatValue,
                        onValueChange = {
                            delayEffectFeedback.floatValue = (it * 100f).roundToInt() / 100f
                        },
                        enabled = enableDelay.value,
                        valueRange = 0.0f..0.85f,
                        steps = 16,
                        onValueChangeFinished = {
                            musicViewModel.delayEffectFeedback.floatValue =
                                delayEffectFeedback.floatValue
                            sendDelayParams(
                                musicViewModel,
                                delayEffectTime.floatValue,
                                delayEffectFeedback.floatValue,
                                delayEffectMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Wet/Dry Mix
                    DryWetMixSlider(
                        mix = delayEffectMix.floatValue,
                        onMixChange = { delayEffectMix.floatValue = it },
                        onMixChangeFinished = {
                            musicViewModel.delayEffectMix.floatValue = delayEffectMix.floatValue
                            sendDelayParams(
                                musicViewModel,
                                delayEffectTime.floatValue,
                                delayEffectFeedback.floatValue,
                                delayEffectMix.floatValue
                            )
                        },
                        enabled = enableDelay.value
                    )
                }
            }

            // 2. Reverb
            item {
                EffectCard(
                    title = stringResource(R.string.reverb),
                    enabled = enableReverb.value,
                    onCheckedChange = {
                        enableReverb.value = it
                        musicViewModel.enableReverb.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_REVERB_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        reverbRoomSize.floatValue = 0.5f
                        reverbDamping.floatValue = 0.5f
                        reverbMix.floatValue = 0.3f
                        musicViewModel.reverbRoomSize.floatValue = 0.5f
                        musicViewModel.reverbDamping.floatValue = 0.5f
                        musicViewModel.reverbMix.floatValue = 0.3f

                        val bundle = Bundle().apply {
                            putFloat(MediaCommands.KEY_ROOM_SIZE, 0.5f)
                            putFloat(MediaCommands.KEY_DAMPING, 0.5f)
                            putFloat(MediaCommands.KEY_MIX, 0.3f)
                        }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_REVERB_SET_PARAMS,
                            bundle
                        )
                    }
                ) {
                    // Room Size
                    Text(
                        text = stringResource(R.string.room_size) + ": " + (reverbRoomSize.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = reverbRoomSize.floatValue,
                        onValueChange = {
                            reverbRoomSize.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableReverb.value,
                        valueRange = 0.1f..1.0f,
                        steps = 17,
                        onValueChangeFinished = {
                            musicViewModel.reverbRoomSize.floatValue = reverbRoomSize.floatValue
                            sendReverbParams(
                                musicViewModel,
                                reverbRoomSize.floatValue,
                                reverbDamping.floatValue,
                                reverbMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Damping
                    Text(
                        text = stringResource(R.string.damping) + ": " + (reverbDamping.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = reverbDamping.floatValue,
                        onValueChange = {
                            reverbDamping.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableReverb.value,
                        valueRange = 0.0f..1.0f,
                        steps = 19,
                        onValueChangeFinished = {
                            musicViewModel.reverbDamping.floatValue = reverbDamping.floatValue
                            sendReverbParams(
                                musicViewModel,
                                reverbRoomSize.floatValue,
                                reverbDamping.floatValue,
                                reverbMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Wet/Dry Mix
                    DryWetMixSlider(
                        mix = reverbMix.floatValue,
                        onMixChange = { reverbMix.floatValue = it },
                        onMixChangeFinished = {
                            musicViewModel.reverbMix.floatValue = reverbMix.floatValue
                            sendReverbParams(
                                musicViewModel,
                                reverbRoomSize.floatValue,
                                reverbDamping.floatValue,
                                reverbMix.floatValue
                            )
                        },
                        enabled = enableReverb.value
                    )
                }
            }

            // 3. Echo
            item {
                EffectCard(
                    title = stringResource(R.string.echo),
                    enabled = enableEcho.value,
                    onCheckedChange = {
                        enableEcho.value = it
                        musicViewModel.enableEcho.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_ECHO_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        delayTime.floatValue = 0.5f
                        decay.floatValue = 0.5f
                        musicViewModel.delayTime.floatValue = 0.5f
                        musicViewModel.decay.floatValue = 0.5f

                        val bundleDelay = Bundle().apply { putFloat(MediaCommands.KEY_DELAY, 0.5f) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_ECHO_SET_DELAY,
                            bundleDelay
                        )

                        val bundleDecay = Bundle().apply { putFloat(MediaCommands.KEY_DECAY, 0.5f) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_ECHO_SET_DECAY,
                            bundleDecay
                        )
                    }
                ) {
                    Text(
                        text = stringResource(R.string.delay).trimEnd(':', ' ') + ": " + String.format(
                            Locale.ROOT,
                            "%.1f",
                            delayTime.floatValue
                        ) + " " + stringResource(R.string.seconds),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = delayTime.floatValue,
                        onValueChange = {
                            delayTime.floatValue = (it * 10f).roundToInt() / 10f
                        },
                        enabled = enableEcho.value,
                        valueRange = 0.1f..2.0f,
                        steps = 19,
                        onValueChangeFinished = {
                            musicViewModel.delayTime.floatValue = delayTime.floatValue
                            val bundle = Bundle().apply {
                                putFloat(
                                    MediaCommands.KEY_DELAY,
                                    delayTime.floatValue
                                )
                            }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_ECHO_SET_DELAY,
                                bundle
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.decay).trimEnd(':', ' ') + ": " + String.format(
                            Locale.ROOT,
                            "%.1f",
                            decay.floatValue
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = decay.floatValue,
                        onValueChange = {
                            decay.floatValue = (it * 10f).roundToInt() / 10f
                        },
                        enabled = enableEcho.value,
                        valueRange = 0.1f..1.0f,
                        steps = 9,
                        onValueChangeFinished = {
                            musicViewModel.decay.floatValue = decay.floatValue
                            val bundle = Bundle().apply {
                                putFloat(
                                    MediaCommands.KEY_DECAY,
                                    decay.floatValue
                                )
                            }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_ECHO_SET_DECAY,
                                bundle
                            )
                        }
                    )
                }
            }

            // 4. Bass Boost
            item {
                EffectCard(
                    title = stringResource(R.string.bass_boost),
                    enabled = enableBassBoost.value,
                    onCheckedChange = {
                        enableBassBoost.value = it
                        musicViewModel.enableBassBoost.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_BASS_BOOST_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        bassBoostStrength.intValue = 0
                        musicViewModel.bassBoostStrength.intValue = 0
                        val bundle = Bundle().apply { putInt(MediaCommands.KEY_STRENGTH, 0) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_BASS_BOOST_STRENGTH,
                            bundle
                        )
                    }
                ) {
                    val bassBoostStrengthText =
                        stringResource(R.string.strength_format, bassBoostStrength.intValue)
                    Text(
                        text = bassBoostStrengthText,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        modifier = Modifier.semantics { contentDescription = bassBoostStrengthText },
                        value = bassBoostStrength.intValue.toFloat(),
                        onValueChange = {
                            bassBoostStrength.intValue = it.roundToInt()
                        },
                        enabled = enableBassBoost.value,
                        valueRange = 0f..1000f,
                        steps = 100,
                        onValueChangeFinished = {
                            musicViewModel.bassBoostStrength.intValue = bassBoostStrength.intValue
                            val bundle =
                                Bundle().apply { putInt(MediaCommands.KEY_STRENGTH, bassBoostStrength.intValue) }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_BASS_BOOST_STRENGTH,
                                bundle
                            )
                        }
                    )
                }
            }

            // 5. Spatial Audio
            item {
                EffectCard(
                    title = stringResource(R.string.spatial_audio),
                    enabled = enableVirtual.value,
                    onCheckedChange = {
                        enableVirtual.value = it
                        musicViewModel.enableVirtual.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_VIRTUALIZER_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        virtualStrength.intValue = 0
                        musicViewModel.virtualStrength.intValue = 0
                        val bundle = Bundle().apply { putInt(MediaCommands.KEY_STRENGTH, 0) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_VIRTUALIZER_STRENGTH,
                            bundle
                        )
                    }
                ) {
                    val virtualStrengthText =
                        stringResource(R.string.strength_format, virtualStrength.intValue)
                    Text(
                        text = virtualStrengthText,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        modifier = Modifier.semantics { contentDescription = virtualStrengthText },
                        value = virtualStrength.intValue.toFloat(),
                        onValueChange = {
                            virtualStrength.intValue = it.roundToInt()
                        },
                        enabled = enableVirtual.value,
                        valueRange = 0f..1000f,
                        steps = 100,
                        onValueChangeFinished = {
                            musicViewModel.virtualStrength.intValue = virtualStrength.intValue
                            val bundle =
                                Bundle().apply { putInt(MediaCommands.KEY_STRENGTH, virtualStrength.intValue) }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_VIRTUALIZER_STRENGTH,
                                bundle
                            )
                        }
                    )
                }
            }
            // 0. Preamp
            item {
                EffectCard(
                    title = stringResource(R.string.preamp),
                    enabled = enablePreamp.value,
                    onCheckedChange = {
                        enablePreamp.value = it
                        musicViewModel.enablePreamp.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_PREAMP_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        preampGain.floatValue = 0.0f
                        musicViewModel.preampGain.floatValue = 0.0f
                        val bundle = Bundle().apply { putFloat(MediaCommands.KEY_PREAMP_GAIN, 0.0f) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_PREAMP_GAIN,
                            bundle
                        )
                    },
                    headerExtra = {
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.1f", preampGain.floatValue)} dB",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                ) {
                    val preampText = stringResource(R.string.preamp_gain_format, preampGain.floatValue)
                    CustomSlider(
                        modifier = Modifier.semantics { contentDescription = preampText },
                        value = preampGain.floatValue,
                        onValueChange = {
                            preampGain.floatValue = (it * 2f).roundToInt() / 2f
                        },
                        enabled = enablePreamp.value,
                        valueRange = -15.0f..15.0f,
                        steps = 59,
                        onValueChangeFinished = {
                            musicViewModel.preampGain.floatValue = preampGain.floatValue
                            val bundle = Bundle().apply {
                                putFloat(MediaCommands.KEY_PREAMP_GAIN, preampGain.floatValue)
                            }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_PREAMP_GAIN,
                                bundle
                            )
                        }
                    )
                }
            }
            // 6. Chorus
            item {
                EffectCard(
                    title = stringResource(R.string.chorus),
                    enabled = enableChorus.value,
                    onCheckedChange = {
                        enableChorus.value = it
                        musicViewModel.enableChorus.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_CHORUS_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        chorusRate.floatValue = 1.5f
                        chorusDepth.floatValue = 0.5f
                        chorusMix.floatValue = 0.5f
                        musicViewModel.chorusRate.floatValue = 1.5f
                        musicViewModel.chorusDepth.floatValue = 0.5f
                        musicViewModel.chorusMix.floatValue = 0.5f

                        val bundle = Bundle().apply {
                            putFloat(MediaCommands.KEY_RATE, 1.5f)
                            putFloat(MediaCommands.KEY_DEPTH, 0.5f)
                            putFloat(MediaCommands.KEY_MIX, 0.5f)
                        }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_CHORUS_SET_PARAMS,
                            bundle
                        )
                    }
                ) {
                    // Rate
                    Text(
                        text = stringResource(R.string.chorus_rate) + ": " + String.format(
                            Locale.ROOT,
                            "%.1f Hz",
                            chorusRate.floatValue
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = chorusRate.floatValue,
                        onValueChange = {
                            chorusRate.floatValue = (it * 10f).roundToInt() / 10f
                        },
                        enabled = enableChorus.value,
                        valueRange = 0.1f..5.0f,
                        steps = 48,
                        onValueChangeFinished = {
                            musicViewModel.chorusRate.floatValue = chorusRate.floatValue
                            sendChorusParams(
                                musicViewModel,
                                chorusRate.floatValue,
                                chorusDepth.floatValue,
                                chorusMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Depth
                    Text(
                        text = stringResource(R.string.chorus_depth) + ": " + (chorusDepth.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = chorusDepth.floatValue,
                        onValueChange = {
                            chorusDepth.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableChorus.value,
                        valueRange = 0.0f..1.0f,
                        steps = 19,
                        onValueChangeFinished = {
                            musicViewModel.chorusDepth.floatValue = chorusDepth.floatValue
                            sendChorusParams(
                                musicViewModel,
                                chorusRate.floatValue,
                                chorusDepth.floatValue,
                                chorusMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Mix
                    DryWetMixSlider(
                        mix = chorusMix.floatValue,
                        onMixChange = { chorusMix.floatValue = it },
                        onMixChangeFinished = {
                            musicViewModel.chorusMix.floatValue = chorusMix.floatValue
                            sendChorusParams(
                                musicViewModel,
                                chorusRate.floatValue,
                                chorusDepth.floatValue,
                                chorusMix.floatValue
                            )
                        },
                        enabled = enableChorus.value
                    )
                }
            }

            // 7. Flanger
            item {
                EffectCard(
                    title = stringResource(R.string.flanger),
                    enabled = enableFlanger.value,
                    onCheckedChange = {
                        enableFlanger.value = it
                        musicViewModel.enableFlanger.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_FLANGER_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        flangerRate.floatValue = 0.5f
                        flangerDepth.floatValue = 0.7f
                        flangerFeedback.floatValue = 0.5f
                        flangerMix.floatValue = 0.5f
                        musicViewModel.flangerRate.floatValue = 0.5f
                        musicViewModel.flangerDepth.floatValue = 0.7f
                        musicViewModel.flangerFeedback.floatValue = 0.5f
                        musicViewModel.flangerMix.floatValue = 0.5f

                        val bundle = Bundle().apply {
                            putFloat(MediaCommands.KEY_RATE, 0.5f)
                            putFloat(MediaCommands.KEY_DEPTH, 0.7f)
                            putFloat(MediaCommands.KEY_FEEDBACK, 0.5f)
                            putFloat(MediaCommands.KEY_MIX, 0.5f)
                        }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_FLANGER_SET_PARAMS,
                            bundle
                        )
                    }
                ) {
                    // Rate
                    Text(
                        text = stringResource(R.string.chorus_rate) + ": " + String.format(
                            Locale.ROOT,
                            "%.2f Hz",
                            flangerRate.floatValue
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = flangerRate.floatValue,
                        onValueChange = {
                            flangerRate.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableFlanger.value,
                        valueRange = 0.05f..3.0f,
                        steps = 29,
                        onValueChangeFinished = {
                            musicViewModel.flangerRate.floatValue = flangerRate.floatValue
                            sendFlangerParams(
                                musicViewModel,
                                flangerRate.floatValue,
                                flangerDepth.floatValue,
                                flangerFeedback.floatValue,
                                flangerMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Depth
                    Text(
                        text = stringResource(R.string.chorus_depth) + ": " + (flangerDepth.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = flangerDepth.floatValue,
                        onValueChange = {
                            flangerDepth.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableFlanger.value,
                        valueRange = 0.0f..1.0f,
                        steps = 19,
                        onValueChangeFinished = {
                            musicViewModel.flangerDepth.floatValue = flangerDepth.floatValue
                            sendFlangerParams(
                                musicViewModel,
                                flangerRate.floatValue,
                                flangerDepth.floatValue,
                                flangerFeedback.floatValue,
                                flangerMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Feedback
                    Text(
                        text = stringResource(R.string.flanger_feedback) + ": " + (flangerFeedback.floatValue * 100).roundToInt() + "%",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = flangerFeedback.floatValue,
                        onValueChange = {
                            flangerFeedback.floatValue = (it * 20f).roundToInt() / 20f
                        },
                        enabled = enableFlanger.value,
                        valueRange = -0.85f..0.85f,
                        steps = 33,
                        onValueChangeFinished = {
                            musicViewModel.flangerFeedback.floatValue = flangerFeedback.floatValue
                            sendFlangerParams(
                                musicViewModel,
                                flangerRate.floatValue,
                                flangerDepth.floatValue,
                                flangerFeedback.floatValue,
                                flangerMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Mix
                    DryWetMixSlider(
                        mix = flangerMix.floatValue,
                        onMixChange = { flangerMix.floatValue = it },
                        onMixChangeFinished = {
                            musicViewModel.flangerMix.floatValue = flangerMix.floatValue
                            sendFlangerParams(
                                musicViewModel,
                                flangerRate.floatValue,
                                flangerDepth.floatValue,
                                flangerFeedback.floatValue,
                                flangerMix.floatValue
                            )
                        },
                        enabled = enableFlanger.value
                    )
                }
            }

            // 8. Polyphony
            item {
                EffectCard(
                    title = stringResource(R.string.polyphony),
                    enabled = enablePolyphony.value,
                    onCheckedChange = {
                        enablePolyphony.value = it
                        musicViewModel.enablePolyphony.value = it
                        val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_POLYPHONY_ENABLE,
                            bundle
                        )
                    },
                    onReset = {
                        polyphonySemitones.intValue = 0
                        polyphonyDetune.floatValue = 0.0f
                        polyphonyMix.floatValue = 0.5f
                        musicViewModel.polyphonySemitones.intValue = 0
                        musicViewModel.polyphonyDetune.floatValue = 0.0f
                        musicViewModel.polyphonyMix.floatValue = 0.5f

                        val bundle = Bundle().apply {
                            putInt(MediaCommands.KEY_SEMITONES, 0)
                            putFloat(MediaCommands.KEY_DETUNE, 0.0f)
                            putFloat(MediaCommands.KEY_MIX, 0.5f)
                        }
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_POLYPHONY_SET_PARAMS,
                            bundle
                        )
                    }
                ) {
                    // Semitones (-12 .. +12)
                    val stVal = polyphonySemitones.intValue
                    val stDisplay = if (stVal > 0) "+$stVal" else "$stVal"
                    Text(
                        text = stringResource(R.string.pitch_shift_semitones) + ": $stDisplay",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = stVal.toFloat(),
                        onValueChange = {
                            polyphonySemitones.intValue = it.roundToInt()
                        },
                        enabled = enablePolyphony.value,
                        valueRange = -12f..12f,
                        steps = 23,
                        onValueChangeFinished = {
                            musicViewModel.polyphonySemitones.intValue = polyphonySemitones.intValue
                            sendPolyphonyParams(
                                musicViewModel,
                                polyphonySemitones.intValue,
                                polyphonyDetune.floatValue,
                                polyphonyMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Detune (-50 .. +50 cents)
                    val detuneVal = polyphonyDetune.floatValue.roundToInt()
                    val detuneDisplay = if (detuneVal > 0) "+$detuneVal" else "$detuneVal"
                    Text(
                        text = stringResource(R.string.detune) + ": $detuneDisplay",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CustomSlider(
                        value = polyphonyDetune.floatValue,
                        onValueChange = {
                            polyphonyDetune.floatValue = (it * 2f).roundToInt() / 2f
                        },
                        enabled = enablePolyphony.value,
                        valueRange = -50f..50f,
                        steps = 49,
                        onValueChangeFinished = {
                            musicViewModel.polyphonyDetune.floatValue = polyphonyDetune.floatValue
                            sendPolyphonyParams(
                                musicViewModel,
                                polyphonySemitones.intValue,
                                polyphonyDetune.floatValue,
                                polyphonyMix.floatValue
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Mix
                    DryWetMixSlider(
                        mix = polyphonyMix.floatValue,
                        onMixChange = { polyphonyMix.floatValue = it },
                        onMixChangeFinished = {
                            musicViewModel.polyphonyMix.floatValue = polyphonyMix.floatValue
                            sendPolyphonyParams(
                                musicViewModel,
                                polyphonySemitones.intValue,
                                polyphonyDetune.floatValue,
                                polyphonyMix.floatValue
                            )
                        },
                        enabled = enablePolyphony.value
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(300.dp))
            }
        }
    }
    if (showSaveAudioDialog && musicViewModel.currentPlay.value != null) {
        SaveProcessedAudioDialog(
            musicViewModel = musicViewModel,
            music = musicViewModel.currentPlay.value!!,
            onDismiss = {
                showSaveAudioDialog = false
            }
        )
    }
}

@Composable
fun EffectCard(
    title: String,
    enabled: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    headerExtra: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (enabled != null && onCheckedChange != null) {
                        Switch(
                            checked = enabled,
                            onCheckedChange = onCheckedChange,
                            modifier = Modifier.clip(MaterialTheme.shapes.small)
                        )
                    }
                    if (headerExtra != null) {
                        headerExtra()
                    }
                }

                if (onReset != null) {
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier.padding(0.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reset),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            content()
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DryWetMixSlider(
    mix: Float,
    onMixChange: (Float) -> Unit,
    onMixChangeFinished: () -> Unit,
    enabled: Boolean = true
) {
    val dryPct = ((1.0f - mix) * 100f).roundToInt()
    val wetPct = (mix * 100f).roundToInt()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.wet_dry_mix) + ": " + (mix * 100).roundToInt() + "%",
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "${stringResource(R.string.dry)}: $dryPct%  •  ${stringResource(R.string.wet)}: $wetPct%",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }

        CustomSlider(
            value = mix,
            onValueChange = {
                onMixChange((it * 20f).roundToInt() / 20f)
            },
            enabled = enabled,
            valueRange = 0.0f..1.0f,
            steps = 19,
            onValueChangeFinished = onMixChangeFinished
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = stringResource(R.string.dry_wet_tip),
            color = MaterialTheme.colorScheme.outline,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

private fun sendDelayParams(
    musicViewModel: MusicViewModel,
    time: Float,
    feedback: Float,
    mix: Float
) {
    val bundle = Bundle().apply {
        putFloat(MediaCommands.KEY_DELAY, time)
        putFloat(MediaCommands.KEY_FEEDBACK, feedback)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
    musicViewModel.browser?.sendCustomCommand(MediaCommands.COMMAND_DELAY_SET_PARAMS, bundle)
}

private fun sendReverbParams(
    musicViewModel: MusicViewModel,
    roomSize: Float,
    damping: Float,
    mix: Float
) {
    val bundle = Bundle().apply {
        putFloat(MediaCommands.KEY_ROOM_SIZE, roomSize)
        putFloat(MediaCommands.KEY_DAMPING, damping)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
    musicViewModel.browser?.sendCustomCommand(MediaCommands.COMMAND_REVERB_SET_PARAMS, bundle)
}

private fun sendChorusParams(
    musicViewModel: MusicViewModel,
    rate: Float,
    depth: Float,
    mix: Float
) {
    val bundle = Bundle().apply {
        putFloat(MediaCommands.KEY_RATE, rate)
        putFloat(MediaCommands.KEY_DEPTH, depth)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
    musicViewModel.browser?.sendCustomCommand(MediaCommands.COMMAND_CHORUS_SET_PARAMS, bundle)
}

private fun sendFlangerParams(
    musicViewModel: MusicViewModel,
    rate: Float,
    depth: Float,
    feedback: Float,
    mix: Float
) {
    val bundle = Bundle().apply {
        putFloat(MediaCommands.KEY_RATE, rate)
        putFloat(MediaCommands.KEY_DEPTH, depth)
        putFloat(MediaCommands.KEY_FEEDBACK, feedback)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
    musicViewModel.browser?.sendCustomCommand(MediaCommands.COMMAND_FLANGER_SET_PARAMS, bundle)
}

private fun sendPolyphonyParams(
    musicViewModel: MusicViewModel,
    semitones: Int,
    detune: Float,
    mix: Float
) {
    val bundle = Bundle().apply {
        putInt(MediaCommands.KEY_SEMITONES, semitones)
        putFloat(MediaCommands.KEY_DETUNE, detune)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
    musicViewModel.browser?.sendCustomCommand(MediaCommands.COMMAND_POLYPHONY_SET_PARAMS, bundle)
}
