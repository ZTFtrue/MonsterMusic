package com.ztftrue.music.ui.play

import com.ztftrue.music.sqlData.model.EffectDefaults
import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.ztftrue.music.ui.public.AppSectionCard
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


@Composable
fun EffectCard(
    title: String,
    enabled: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    headerExtra: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    AppSectionCard(
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.38f),
        borderColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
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

internal fun sendDelayParams(
    musicViewModel: MusicViewModel,
    time: Float,
    feedback: Float,
    mix: Float
) {
    musicViewModel.sendCommand(MediaCommands.COMMAND_DELAY_SET_PARAMS) {
        putFloat(MediaCommands.KEY_DELAY, time)
        putFloat(MediaCommands.KEY_FEEDBACK, feedback)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
}

internal fun sendReverbParams(
    musicViewModel: MusicViewModel,
    roomSize: Float,
    damping: Float,
    mix: Float
) {
    musicViewModel.sendCommand(MediaCommands.COMMAND_REVERB_SET_PARAMS) {
        putFloat(MediaCommands.KEY_ROOM_SIZE, roomSize)
        putFloat(MediaCommands.KEY_DAMPING, damping)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
}

internal fun sendChorusParams(
    musicViewModel: MusicViewModel,
    rate: Float,
    depth: Float,
    mix: Float
) {
    musicViewModel.sendCommand(MediaCommands.COMMAND_CHORUS_SET_PARAMS) {
        putFloat(MediaCommands.KEY_RATE, rate)
        putFloat(MediaCommands.KEY_DEPTH, depth)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
}

internal fun sendFlangerParams(
    musicViewModel: MusicViewModel,
    rate: Float,
    depth: Float,
    feedback: Float,
    mix: Float
) {
    musicViewModel.sendCommand(MediaCommands.COMMAND_FLANGER_SET_PARAMS) {
        putFloat(MediaCommands.KEY_RATE, rate)
        putFloat(MediaCommands.KEY_DEPTH, depth)
        putFloat(MediaCommands.KEY_FEEDBACK, feedback)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
}

internal fun sendPolyphonyParams(
    musicViewModel: MusicViewModel,
    semitones: Int,
    detune: Float,
    mix: Float
) {
    musicViewModel.sendCommand(MediaCommands.COMMAND_POLYPHONY_SET_PARAMS) {
        putInt(MediaCommands.KEY_SEMITONES, semitones)
        putFloat(MediaCommands.KEY_DETUNE, detune)
        putFloat(MediaCommands.KEY_MIX, mix)
    }
}
