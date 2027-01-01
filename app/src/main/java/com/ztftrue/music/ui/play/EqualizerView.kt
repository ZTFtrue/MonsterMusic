package com.ztftrue.music.ui.play

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.ztftrue.music.effects.Studio
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.dp
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.ui.public.SaveProcessedAudioDialog
import com.ztftrue.music.utils.CustomSlider
import com.ztftrue.music.utils.Utils
import com.ztftrue.music.utils.Utils.equalizerMax
import com.ztftrue.music.utils.Utils.equalizerMin
import com.ztftrue.music.utils.model.EqualizerBand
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

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .drawBehind {
                drawLine(
                    color = color,
                    start = Offset(0f, size.height - 1.dp.toPx()),
                    end = Offset(size.width, size.height - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
    ) {
        items(1) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(color = MaterialTheme.colorScheme.primary)
            )

            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)) {
                AudioPreviewSwitch(musicViewModel.bitPerfectUsbEnable.value && musicViewModel.connectedDacName.value != null)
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
                            CustomSlider(
                                modifier = Modifier
                                    .graphicsLayer {
                                        rotationZ = 270f
                                        transformOrigin = TransformOrigin(0f, 0f)
                                    }
                                    .layout { measurable, constraints ->
                                        val placeable = measurable.measure(
                                            Constraints(
                                                minWidth = constraints.minHeight,
                                                maxWidth = constraints.maxHeight,
                                                minHeight = constraints.minWidth,
                                                maxHeight = constraints.maxHeight,
                                            )
                                        )
                                        layout(placeable.height, placeable.width) {
                                            placeable.place(-placeable.width, 0)
                                        }
                                    }
                                    .width(220.dp)
                                    .height(60.dp),
                                enabled = musicViewModel.enableEqualizer.value,
                                value = tempBandValue[index].floatValue.coerceIn(graphicRange),
                                onValueChange = {
                                    tempBandValue[index].floatValue = it
                                },
                                valueRange = graphicRange,
                                steps = (graphicRange.endInclusive-graphicRange.start).toInt()-1,
                                onValueChangeFinished = {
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
                        .height(1.dp)
                        .padding(top = 5.dp, bottom = 5.dp)
                        .background(color = MaterialTheme.colorScheme.onBackground)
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
        items(1) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 2.dp)) {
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
        items(1) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 1.dp, bottom = 10.dp)) {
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
