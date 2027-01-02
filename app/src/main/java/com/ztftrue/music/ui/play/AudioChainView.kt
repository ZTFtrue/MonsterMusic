package com.ztftrue.music.ui.play

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.utils.AudioPathHelper
import com.ztftrue.music.utils.Utils
import org.jaudiotagger.tag.FieldKey

private data class ChainStage(
    val title: String,
    val icon: ImageVector,
    val items: List<Pair<String, String>>
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioChainView(
    musicViewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentPlay = musicViewModel.currentPlay.value
    val formatMap = musicViewModel.currentInputFormat
    val tags = musicViewModel.tags
    val equalizerType = musicViewModel.equalizerType.intValue
    val enableEqualizer = musicViewModel.enableEqualizer.value
    val virtualStrength = musicViewModel.virtualStrength.intValue

    // --- 1. Track Info ---
    val filePath = currentPlay?.path ?: ""
    val rawMime = formatMap["MimeType"] ?: ""
    val rawCodec = formatMap["Codec"] ?: ""
    val tagFormat = tags["audioFormat"] ?: ""
    val formatName = AudioPathHelper.formatFormatName(
        rawMime.ifEmpty { rawCodec },
        filePath,
        tagFormat
    )

    val tagBits = tags["bitsPerSample"] ?: ""
    val mapBits = formatMap["BitDepth"] ?: ""
    val bitDepth = AudioPathHelper.formatBitDepth(tagBits, formatName, mapBits)

    val sampleRateInt = formatMap["SampleRate"]?.toIntOrNull()
        ?: tags["audioSampleRate"]?.toIntOrNull()
        ?: 48000
    val sampleRateStr = "$sampleRateInt Hz"

    val rawBitrate = formatMap["Bitrate"]?.toLongOrNull() ?: 0L
    val tagBitrate = tags["audioBitRate"]
    val bitrateStr = AudioPathHelper.formatBitrate(rawBitrate, tagBitrate)

    val channelCount = formatMap["ChannelCount"]?.toIntOrNull()
        ?: tags["audioChannels"]?.toIntOrNull()
        ?: 2
    val channelsStr = AudioPathHelper.formatChannels(channelCount)

    // --- 2. Decoder ---
    val decoderName = AudioPathHelper.resolveDecoderName(
        rawMime.ifEmpty { rawCodec },
        formatName
    )

    // --- 3. Resampler ---
    val hwRate = AudioPathHelper.getHardwareSampleRate(context)
    val ioRateStr = "In: $sampleRateInt Hz Out: $hwRate Hz"
    val resamplerType = "Hardware (HAL)"
    val cutoffStr = "${minOf(sampleRateInt, hwRate) / 2} Hz, 25%"
    val qualityStr = "HAL Native"

    // --- 4. DSP ---
    val filterTypeStr = if (equalizerType == 0) "IIR" else "FFT"
    val pcmFormatStr = "PCM 16-bit"
    val dspSampleRateStr = "$sampleRateInt Hz"
    val eqPresetName = if (!enableEqualizer) {
        "Bypassed"
    } else {
        val preset = musicViewModel.selectedPreset.value
        if (preset == Utils.custom) {
            stringResource(Utils.translateMap[preset] ?: R.string.app_name)
        } else {
            preset
        }
    }
    val stereoExpandStr = "${virtualStrength / 10}%"
    val buffersStr = AudioPathHelper.calculateBuffers(sampleRateInt)
    val latencyStr = "~255 ms"
    val visualizerLatencyStr = "~255 ms"
    val outputApiStr = "AudioTrack"

    // --- 5. Output Device ---
    val deviceNameStr = AudioPathHelper.getActiveOutputDeviceName(context)
    val outputBitDepthStr = "In: $bitDepth Out: 16-bit"
    val outputSampleRateStr = "$hwRate Hz"

    val stages = listOf(
        ChainStage(
            title = stringResource(R.string.track_info),
            icon = Icons.Default.MusicNote,
            items = buildList {
                if (!currentPlay?.name.isNullOrEmpty()) {
                    add(stringResource(R.string.title) to currentPlay.name)
                }
                if (!currentPlay?.artist.isNullOrEmpty()) {
                    add(stringResource(R.string.artist_label) to currentPlay.artist)
                }
                if (!currentPlay?.album.isNullOrEmpty()) {
                    add(stringResource(R.string.album_label) to currentPlay.album)
                }
                val year = tags[FieldKey.YEAR.name] ?: ""
                if (year.isNotEmpty()) {
                    add(stringResource(R.string.year_label) to year)
                }
                val comment = tags[FieldKey.COMMENT.name] ?: ""
                if (comment.isNotEmpty()) {
                    add(stringResource(R.string.comment_label) to comment)
                }
                if (filePath.isNotEmpty()) {
                    add(stringResource(R.string.path_label) to filePath)
                }
                add(stringResource(R.string.format_label) to formatName)
                add(stringResource(R.string.bit_depth) to bitDepth)
                add(stringResource(R.string.sample_rate_label) to sampleRateStr)
                add(stringResource(R.string.bitrate_label) to bitrateStr)
                add(stringResource(R.string.channels_label) to channelsStr)
            }
        ),
        ChainStage(
            title = stringResource(R.string.decoder),
            icon = Icons.Default.Memory,
            items = listOf(
                stringResource(R.string.decoder_name) to decoderName
            )
        ),
        ChainStage(
            title = stringResource(R.string.resampler),
            icon = Icons.Default.GraphicEq,
            items = listOf(
                stringResource(R.string.io_rate) to ioRateStr,
                stringResource(R.string.type_label) to resamplerType,
                stringResource(R.string.cutoff) to cutoffStr,
                stringResource(R.string.quality) to qualityStr
            )
        ),
        ChainStage(
            title = stringResource(R.string.dsp),
            icon = Icons.Default.Equalizer,
            items = listOf(
                stringResource(R.string.type_label) to if (musicViewModel.trackEffectEnabled.value) {
                    stringResource(R.string.track_sound_effect_enable)
                } else {
                    stringResource(R.string.track_sound_effect_global)
                },
                stringResource(R.string.pcm_format) to pcmFormatStr,
                stringResource(R.string.sample_rate_label) to dspSampleRateStr,
                stringResource(R.string.equalizer_type) to filterTypeStr,
                stringResource(R.string.eq_preset) to eqPresetName,
                stringResource(R.string.stereo_expand) to stereoExpandStr,
                stringResource(R.string.buffers) to buffersStr,
                stringResource(R.string.latency) to latencyStr,
                stringResource(R.string.visualizer_latency) to visualizerLatencyStr,
                stringResource(R.string.output_api) to outputApiStr
            )
        ),
        ChainStage(
            title = stringResource(R.string.output_device),
            icon = Icons.AutoMirrored.Outlined.VolumeUp,
            items = listOf(
                stringResource(R.string.device_name) to deviceNameStr,
                stringResource(R.string.bit_depth) to outputBitDepthStr,
                stringResource(R.string.sample_rate_label) to outputSampleRateStr
            )
        )
    )

    val cardColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.36f)
    val cardBorder = BorderStroke(
        0.5.dp,
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f)
    )
    val specBadges = listOf(formatName, bitDepth, sampleRateStr, bitrateStr, channelsStr)
        .filter { it.isNotBlank() && it != "Unknown" }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        stages.forEachIndexed { index, stage ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardColor,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = stage.icon,
                                contentDescription = stage.title,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = stage.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    if (index == 0 && specBadges.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            specBadges.forEach { badge ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
                                ) {
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        stage.items.forEach { (key, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f),
                                    modifier = Modifier.width(88.dp)
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
