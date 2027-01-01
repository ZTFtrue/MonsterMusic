package com.ztftrue.music.ui.play

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.effects.Studio
import com.ztftrue.music.play.OutputRateStrategy
import kotlinx.coroutines.delay
import kotlin.math.log10

@UnstableApi
@Composable
internal fun AudioDiagnosticsView(
    sourceFormatInfo: Map<String, String> = emptyMap(),
    audioSessionId: Int = 0
) {
    val context = LocalContext.current
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun tr(c: String, e: String) = if (zh) c else e

    val diag by OutputRateStrategy.diagnostics.collectAsState()
    val profile by Studio.profile.collectAsState()

    var lufsI by remember { mutableStateOf<Double?>(null) }
    var lufsS by remember { mutableStateOf<Double?>(null) }
    var lufsM by remember { mutableStateOf<Double?>(null) }
    var lra by remember { mutableStateOf(0.0) }
    var samplePeakDb by remember { mutableStateOf<Double?>(null) }
    var truePeakDb by remember { mutableStateOf<Double?>(null) }
    var gainReductionDb by remember { mutableStateOf(0.0) }

    LaunchedEffect(Unit) {
        while (true) {
            val dsp = Studio.processor
            if (dsp != null) {
                val meter = dsp.loudness
                lufsI = meter?.lufs?.takeIf { it.isFinite() }
                lufsS = meter?.shortTermLufs?.takeIf { it.isFinite() }
                lufsM = meter?.momentaryLufs?.takeIf { it.isFinite() }
                lra = meter?.lra ?: 0.0
                samplePeakDb = meter?.samplePeakDb?.takeIf { it.isFinite() }
                truePeakDb = meter?.truePeakDb?.takeIf { it.isFinite() }
                gainReductionDb = 20.0 * log10(dsp.getLimiterEnvelope().coerceAtLeast(1f).toDouble())
            }
            delay(200)
        }
    }

    val dsp = Studio.processor
    val bypass = dsp?.bitPerfectMode == true || profile.protection == 0
    val resamplerActive = diag.sourceRate > 0 && diag.appliedOutputRate > 0 && diag.sourceRate != diag.appliedOutputRate

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        Text(
            text = tr("音频链路诊断 (真实可验证状态)", "Audio Pipeline Diagnostics (Verified)"),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))

        // Pipeline Chain
        val nodes = listOf(
            "Source",
            "Decoder",
            if (dsp?.isReplayGainActive() == true && !bypass) "ReplayGain" else "ReplayGain(Bypass)",
            if (profile.fade > 0 && !bypass) "Mixer/Crossfade" else "Mixer(Bypass)",
            if ((profile.enabled || dsp?.isSetActive() == true) && !bypass) "DSP/PEQ" else "DSP(Bypass)",
            if (resamplerActive && !bypass) "Resampler" else "Resampler(Bypass)",
            if (!bypass) "TruePeak/Limiter" else "Limiter(Bypass)",
            diag.backendName
        )
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Text(
                text = nodes.joinToString(" → "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(8.dp))

        Text(tr("【音源信息】", "[Source]"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
        DiagLine(tr("编码/格式", "Codec/Format"), sourceFormatInfo["MimeType"] ?: tr("未知", "Unknown"))
        DiagLine(tr("原始采样率 (声明)", "Source Rate (Declared)"), if (diag.sourceRate > 0) "${diag.sourceRate} Hz" else tr("未知", "Unknown"))
        DiagLine(tr("原始位深 (声明)", "Bit Depth (Declared)"), sourceFormatInfo["BitDepth"] ?: tr("未知", "Unknown"))
        DiagLine(tr("声道数", "Channels"), sourceFormatInfo["ChannelCount"] ?: tr("未知", "Unknown"))

        Spacer(Modifier.height(6.dp))
        Text(tr("【输出信息】", "[Output]"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
        DiagLine(tr("当前后端", "Backend"), diag.backendName)
        DiagLine(tr("输出设备", "Output Device"), "${diag.deviceName} (${diag.deviceKind.name})")
        DiagLine(tr("请求采样率", "Requested Rate"), if (diag.requestedRate > 0) "${diag.requestedRate} Hz" else tr("系统默认", "System Default"))
        DiagLine(tr("应用输出采样率", "Applied Rate"), if (diag.appliedOutputRate > 0) "${diag.appliedOutputRate} Hz" else tr("未知", "Unknown"))
        DiagLine(tr("硬件已验证采样率", "Hardware Verified Rate"), diag.verifiedDeviceRate?.let { "$it Hz" } ?: tr("未验证", "Unverified"))
        DiagLine(tr("Bit-Perfect / 原始直通", "Bit-Perfect / Passthrough"), if (diag.passthroughActive) tr("应用内直通 (硬件未验证)", "In-App Passthrough (HW Unverified)") else tr("未启用", "Inactive"))
        DiagLine(tr("Audio Session ID", "Audio Session ID"), if (audioSessionId > 0) audioSessionId.toString() else tr("未知", "Unknown"))
        if (!diag.fallbackReason.isNullOrBlank()) {
            DiagLine(tr("回退原因", "Fallback Reason"), diag.fallbackReason!!)
        }

        Spacer(Modifier.height(6.dp))
        Text(tr("【实时监测】", "[Real-Time Metering]"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
        DiagLine("LUFS-I / S / M", "${fmtLufs(lufsI)} / ${fmtLufs(lufsS)} / ${fmtLufs(lufsM)}")
        DiagLine("LRA", "%.2f LU".format(lra))
        DiagLine("Sample / True Peak", "${fmtDb(samplePeakDb)} dBFS / ${fmtDb(truePeakDb)} dBTP")
        DiagLine("Gain Reduction", "%.2f dB".format(gainReductionDb))
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
    }
}

private fun fmtLufs(v: Double?): String = if (v != null) "%.1f".format(v) else "--"
private fun fmtDb(v: Double?): String = if (v != null) "%.1f".format(v) else "--"
