package com.ztftrue.music.ui.play

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.ztftrue.music.effects.Studio
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.ui.public.SaveProcessedAudioDialog
import com.ztftrue.music.utils.CustomSlider
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.equalizerMax
import com.ztftrue.music.utils.Utils.equalizerMin
import com.ztftrue.music.utils.model.EqualizerBand
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun EqualizerView(musicViewModel: MusicViewModel) {
    val listState = rememberLazyListState()
    val bands = remember { musicViewModel.equalizerBands }
    val minEQLevel = remember { equalizerMin }
    val maxEQLevel = remember { equalizerMax }
    val equalizerQ = remember { mutableFloatStateOf(musicViewModel.equalizerQ.floatValue) }
    val enablePreamp = remember { mutableStateOf(musicViewModel.enablePreamp.value) }
    val studioProfile by Studio.profile.collectAsState()
    val preampRange = if (studioProfile.advanced) -15f..15f else -6f..3f
    val preampGain = remember { mutableFloatStateOf(musicViewModel.preampGain.floatValue) }
    val tempBandValue = ArrayList<MutableFloatState>(Utils.bandsCenter.size)
    bands.forEach { band ->
        val bandValue = remember { mutableFloatStateOf(band.value.toFloat()) }
        tempBandValue.add(bandValue)
    }
    var selectedIndex by remember {
        mutableStateOf(musicViewModel.selectedPreset.value)
    }
    var showSaveAudioDialog by remember { mutableStateOf(false) }
    LaunchedEffect(key1 = musicViewModel.selectedPreset.value) {
        selectedIndex = musicViewModel.selectedPreset.value
    }
    LaunchedEffect(key1 = musicViewModel.effectConfigVersion.intValue) {
        selectedIndex = musicViewModel.selectedPreset.value
        equalizerQ.floatValue = musicViewModel.equalizerQ.floatValue
        enablePreamp.value = musicViewModel.enablePreamp.value
        preampGain.floatValue = musicViewModel.preampGain.floatValue
        bands.forEachIndexed { index, band ->
            if (index < tempBandValue.size) {
                tempBandValue[index].floatValue = band.value.toFloat()
            }
        }
    }
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme.onBackground
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val containerHeightDp = with(density) { windowInfo.containerSize.height.toDp() }
    fun setGraphicEqEnabled(enabled: Boolean) {
        if (musicViewModel.enableEqualizer.value != enabled) {
            musicViewModel.enableEqualizer.value = enabled
            val bundle = Bundle()
            bundle.putBoolean("enable", enabled)
            musicViewModel.browser?.sendCustomCommand(
                MediaCommands.COMMAND_DSP_ENABLE,
                bundle
            )
        }
        if (enabled && studioProfile.enabled) {
            Studio.update(context, studioProfile.copy(enabled = false))
        }
    }

    val cardColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.38f)
    val cardBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f))
    var isSliderDragging by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        userScrollEnabled = !isSliderDragging,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(1) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardColor,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (musicViewModel.bitPerfectUsbEnable.value && musicViewModel.connectedDacName.value != null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = if (musicViewModel.bitPerfectActive.value) {
                                    stringResource(R.string.bit_perfect_active, musicViewModel.connectedDacName.value ?: "")
                                } else {
                                    stringResource(R.string.bit_perfect_dac_connected, musicViewModel.connectedDacName.value ?: "")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = musicViewModel.bitPerfectStatus.value,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp, start = 6.dp,top=6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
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
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                val graphicRange = if (studioProfile.advanced) minEQLevel.toFloat()..maxEQLevel.toFloat() else -6f..6f
                Row(
                    modifier = Modifier
                        .absolutePadding(
                            left = 0.dp,
                            top = 0.dp,
                            right = 0.dp,
                            bottom = 5.dp
                        )
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.equalizer),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Box(
                            modifier = Modifier
                                .width(10.dp)
                                .height(2.dp)
                        )
                        Switch(
                            modifier = Modifier.clip(MaterialTheme.shapes.small),
                            checked = musicViewModel.enableEqualizer.value,
                            onCheckedChange = {
                                setGraphicEqEnabled(it)
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(2.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = musicViewModel.enableEqualizer.value,
                            onClick = {
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_DSP_FLATTEN,
                                    Bundle().apply {
                                        putInt("value", 0)
                                    })
                                bands.forEach {
                                    it.value = 0
                                }
                                tempBandValue.forEach {
                                    it.floatValue = 0f
                                }
                                selectedIndex = Utils.custom
                                musicViewModel.selectedPreset.value = Utils.custom
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.flatten),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
//                        OutlinedButton(
//                            enabled = musicViewModel.currentPlay.value != null,
//                            onClick = {
//                                showSaveAudioDialog = true
//                            },
//                        ) {
//                            Text(
//                                text = stringResource(R.string.save_processed_audio),
//                                color = MaterialTheme.colorScheme.onBackground
//                            )
//                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Text(
                        text = stringResource(R.string.equalizer_type) + ": ",
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            if (musicViewModel.equalizerType.intValue != 0) {
                                musicViewModel.equalizerType.intValue = 0
                                val bundle = Bundle().apply {
                                    putInt(MediaCommands.KEY_EQUALIZER_TYPE, 0)
                                }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_SET_EQUALIZER_TYPE,
                                    bundle
                                )
                            }
                        }
                    ) {
                        RadioButton(
                            selected = musicViewModel.equalizerType.intValue == 0,
                            onClick = {
                                musicViewModel.equalizerType.intValue = 0
                                val bundle = Bundle().apply {
                                    putInt(MediaCommands.KEY_EQUALIZER_TYPE, 0)
                                }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_SET_EQUALIZER_TYPE,
                                    bundle
                                )
                            }
                        )
                        Text(
                            text = stringResource(R.string.equalizer_iir),
                            modifier = Modifier.padding(start = 2.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            if (musicViewModel.equalizerType.intValue != 1) {
                                musicViewModel.equalizerType.intValue = 1
                                val bundle = Bundle().apply {
                                    putInt(MediaCommands.KEY_EQUALIZER_TYPE, 1)
                                }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_SET_EQUALIZER_TYPE,
                                    bundle
                                )
                            }
                        }
                    ) {
                        RadioButton(
                            selected = musicViewModel.equalizerType.intValue == 1,
                            onClick = {
                                musicViewModel.equalizerType.intValue = 1
                                val bundle = Bundle().apply {
                                    putInt(MediaCommands.KEY_EQUALIZER_TYPE, 1)
                                }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_SET_EQUALIZER_TYPE,
                                    bundle
                                )
                            }
                        )
                        Text(
                            text = stringResource(R.string.equalizer_fft),
                            modifier = Modifier.padding(start = 2.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                LazyRow {
                    items(bands.size, key = { it }) { index ->
                        val band = bands[index]
                        Column {
                            Text(
                                text = " ${band.name} ",
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            VerticalEqSlider(
                                modifier = Modifier
                                    .width(60.dp)
                                    .height(220.dp),
                                enabled = musicViewModel.enableEqualizer.value,
                                value = tempBandValue[index].floatValue.coerceIn(graphicRange),
                                onValueChange = {
                                    tempBandValue[index].floatValue = it
                                },
                                onDragStateChange = { dragging ->
                                    isSliderDragging = dragging
                                },
                                valueRange = graphicRange,
                                steps = (graphicRange.endInclusive - graphicRange.start).toInt() - 1,
                                onValueChangeFinished = {
                                    isSliderDragging = false
                                    selectedIndex = Utils.custom
                                    musicViewModel.selectedPreset.value = Utils.custom
                                    band.value = tempBandValue[index].floatValue.roundToInt()
                                    musicViewModel.browser?.sendCustomCommand(
                                        MediaCommands.COMMAND_DSP_SET_BAND,
                                        Bundle().apply {
                                            putInt("index", index)
                                            putInt(
                                                "value",
                                                tempBandValue[index].floatValue.roundToInt()
                                            )
                                        })
                                },
                            )
                            Text(
                                text = "${tempBandValue[index].floatValue.coerceIn(graphicRange).roundToInt()} dB",
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically, modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                ) {
                    val offset = remember { mutableIntStateOf(200) }
                    var expanded by remember { mutableStateOf(false) }
                    BackHandler(enabled = expanded) {
                        if (expanded) {
                            expanded = false
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 5.dp)
                            .height(60.dp)
                            .clickable {
                                if (musicViewModel.enableEqualizer.value) {
                                    expanded = !expanded
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.preset),
                            Modifier.padding(start = 10.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (selectedIndex == Utils.custom) stringResource(
                                id = Utils.translateMap[selectedIndex] ?: R.string.app_name
                            ) else selectedIndex,
                            Modifier.padding(end = 10.dp),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(containerHeightDp / 2)
                            .background(
                                MaterialTheme.colorScheme.tertiaryContainer
                            ),
                        offset = DpOffset(
                            x = 0.dp,
                            y = with(LocalDensity.current) { offset.intValue.toDp() }
                        )
                    ) {
                        DropdownMenuItem(
                            modifier = Modifier.fillMaxWidth(),
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        stringResource(id = R.string.cancel),
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        textAlign = TextAlign.Center
                                    )
                                }

                            },
                            onClick = {
                                expanded = false
                            })
                        Utils.eqPreset.forEach { (key, value) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        key,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                },
                                onClick = {
                                    selectedIndex = key
                                    musicViewModel.selectedPreset.value = key
                                    expanded = false
                                    value.forEachIndexed { i, v ->
                                        tempBandValue[i].floatValue = v.toFloat()
                                        bands[i] = EqualizerBand(bands[i].id, bands[i].name, v)
                                    }
                                    musicViewModel.browser?.sendCustomCommand(
                                        MediaCommands.COMMAND_DSP_SET_BANDS,
                                        Bundle().apply {
                                            putIntArray(
                                                "value",
                                                value
                                            )
                                            putString(MediaCommands.KEY_PRESET, key)
                                        })
                                })
                        }

                    }
                }
            }
            }
        }
        items(1) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardColor,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.preamp),
                            color = MaterialTheme.colorScheme.onBackground,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = enablePreamp.value,
                            onCheckedChange = {
                                enablePreamp.value = it
                                musicViewModel.enablePreamp.value = it
                                val bundle = Bundle().apply { putBoolean(MediaCommands.KEY_ENABLE, it) }
                                musicViewModel.browser?.sendCustomCommand(
                                    MediaCommands.COMMAND_PREAMP_ENABLE,
                                    bundle
                                )
                            },
                            modifier = Modifier.scale(0.78f)
                        )
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.1f", preampGain.floatValue.coerceIn(preampRange))} dB",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(
                        enabled = enablePreamp.value,
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        onClick = {
                            preampGain.floatValue = 0.0f
                            musicViewModel.preampGain.floatValue = 0.0f
                            val bundle = Bundle().apply { putFloat(MediaCommands.KEY_PREAMP_GAIN, 0.0f) }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_PREAMP_GAIN,
                                bundle
                            )
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.reset),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                val preampDesc = stringResource(R.string.preamp_gain_format, preampGain.floatValue.coerceIn(preampRange))
                CustomSlider(
                    enabled = enablePreamp.value,
                    modifier = Modifier
                        .height(26.dp)
                        .semantics { contentDescription = preampDesc },
                    value = preampGain.floatValue.coerceIn(preampRange),
                    onValueChange = {
                        preampGain.floatValue = (it * 2f).roundToInt() / 2f
                    },
                    valueRange = preampRange,
                    steps = if (studioProfile.advanced) 59 else 17,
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
        }
        items(1) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardColor,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.equalizer_q) + (equalizerQ.floatValue).toString(),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    OutlinedButton(
                        enabled = musicViewModel.enableEqualizer.value,
                        modifier = Modifier.padding(0.dp),
                        onClick = {
                            musicViewModel.equalizerQ.floatValue = Utils.Q
                            equalizerQ.floatValue = Utils.Q
                            val bundle = Bundle()
                            bundle.putFloat("Q", musicViewModel.equalizerQ.floatValue)
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_CHANGE_Q,
                                bundle
                            )
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.reset),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                CustomSlider(
                    enabled = musicViewModel.enableEqualizer.value,
                    modifier = Modifier
                        .semantics {
                            contentDescription = "Q"
                        },
                    value = equalizerQ.floatValue,
                    onValueChange = {
                        equalizerQ.floatValue = (it * 10f).roundToInt() / 10f
                    },
                    valueRange = 0.7f..4.3f,
                    steps = 36,
                    onValueChangeFinished = {
                        musicViewModel.equalizerQ.floatValue = equalizerQ.floatValue
                        val bundle = Bundle()
                        bundle.putFloat("Q", musicViewModel.equalizerQ.floatValue)
                        musicViewModel.browser?.sendCustomCommand(
                            MediaCommands.COMMAND_CHANGE_Q,
                            bundle
                        )
                    },
                )
                if (equalizerQ.floatValue < 2.0f) {
                    Text(
                        text = stringResource(R.string.lower_q_values_will_lead_to_a_more_pronounced_effect_but_with_increased_noise),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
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

/**
 * Vertical EQ band slider that only initiates vertical drag when touched near the thumb
 * (while still allowing clean taps on the track), so swipes elsewhere scroll the parent page
 * or horizontal band list without gesture conflicts.
 */
@Composable
private fun VerticalEqSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onDragStateChange: (Boolean) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val sliderColors = SliderDefaults.colors()
    val thumbColor = if (enabled) sliderColors.thumbColor else sliderColors.disabledThumbColor
    val activeTrackColor = if (enabled) sliderColors.activeTrackColor else sliderColors.disabledActiveTrackColor
    val inactiveTrackColor = if (enabled) sliderColors.inactiveTrackColor else sliderColors.disabledInactiveTrackColor

    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    val currentOnDragStateChange by rememberUpdatedState(onDragStateChange)
    var isDraggingThumb by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val thumbHitRadiusPx = with(density) { 28.dp.toPx() }
    val trackPadPx = with(density) { 12.dp.toPx() }
    val thumbRadiusPx = with(density) { 10.dp.toPx() }
    val haloRadiusPx = with(density) { 16.dp.toPx() }
    val trackWidthPx = with(density) { 4.dp.toPx() }

    fun yToValue(y: Float, heightPx: Float): Float {
        val topY = trackPadPx
        val bottomY = (heightPx - trackPadPx).coerceAtLeast(topY + 1f)
        val fraction = ((bottomY - y) / (bottomY - topY)).coerceIn(0f, 1f)
        val raw = valueRange.start + fraction * (valueRange.endInclusive - valueRange.start)
        if (steps <= 0) return raw
        val stepCount = steps + 1
        val snappedIndex = (fraction * stepCount).roundToInt().coerceIn(0, stepCount)
        return valueRange.start + (snappedIndex.toFloat() / stepCount) * (valueRange.endInclusive - valueRange.start)
    }

    fun valueToY(v: Float, heightPx: Float): Float {
        val topY = trackPadPx
        val bottomY = (heightPx - trackPadPx).coerceAtLeast(topY + 1f)
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
        val fraction = ((v - valueRange.start) / span).coerceIn(0f, 1f)
        return bottomY - fraction * (bottomY - topY)
    }

    Canvas(
        modifier = modifier
            .pointerInput(enabled, valueRange, steps) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val heightPx = size.height.toFloat()
                    val thumbY = valueToY(currentValue, heightPx)
                    val nearThumb = abs(down.position.y - thumbY) <= thumbHitRadiusPx

                    var totalDx = 0f
                    var totalDy = 0f
                    var lastX = down.position.x
                    var lastY = down.position.y
                    var decided = false
                    var dragActive = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!decided) {
                                // Clean tap anywhere on track jumps to tapped dB value
                                currentOnValueChange(yToValue(change.position.y, heightPx))
                                currentOnFinished()
                            } else if (dragActive) {
                                isDraggingThumb = false
                                currentOnDragStateChange(false)
                                currentOnFinished()
                            }
                            break
                        }

                        val dx = change.position.x - lastX
                        val dy = change.position.y - lastY
                        lastX = change.position.x
                        lastY = change.position.y
                        totalDx += dx
                        totalDy += dy

                        if (!decided) {
                            val distSq = totalDx * totalDx + totalDy * totalDy
                            val slop = viewConfiguration.touchSlop
                            if (distSq >= slop * slop) {
                                decided = true
                                if (nearThumb && abs(totalDy) >= abs(totalDx)) {
                                    dragActive = true
                                    isDraggingThumb = true
                                    currentOnDragStateChange(true)
                                    change.consume()
                                    currentOnValueChange(yToValue(change.position.y, heightPx))
                                } else {
                                    // Vertical drag outside thumb or horizontal swipe: yield to parent scroll
                                    break
                                }
                            }
                        } else if (dragActive) {
                            change.consume()
                            currentOnValueChange(yToValue(change.position.y, heightPx))
                        }
                    }
                    if (dragActive && isDraggingThumb) {
                        isDraggingThumb = false
                        currentOnDragStateChange(false)
                    }
                }
            }
    ) {
        val centerX = size.width / 2f
        val topY = trackPadPx
        val bottomY = (size.height - trackPadPx).coerceAtLeast(topY + 1f)
        val thumbY = valueToY(currentValue, size.height)

        drawLine(
            color = inactiveTrackColor,
            start = Offset(centerX, topY),
            end = Offset(centerX, bottomY),
            strokeWidth = trackWidthPx,
            cap = StrokeCap.Round
        )
        drawLine(
            color = activeTrackColor,
            start = Offset(centerX, bottomY),
            end = Offset(centerX, thumbY),
            strokeWidth = trackWidthPx,
            cap = StrokeCap.Round
        )
        if (isDraggingThumb) {
            drawCircle(
                color = thumbColor.copy(alpha = 0.18f),
                radius = haloRadiusPx,
                center = Offset(centerX, thumbY)
            )
        }
        drawCircle(
            color = thumbColor,
            radius = thumbRadiusPx,
            center = Offset(centerX, thumbY)
        )
    }
}
