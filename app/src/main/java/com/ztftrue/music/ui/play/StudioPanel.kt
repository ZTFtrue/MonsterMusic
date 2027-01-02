package com.ztftrue.music.ui.play

import androidx.compose.ui.platform.LocalConfiguration
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.effects.*
import kotlinx.coroutines.*
import kotlin.math.*

@UnstableApi
@Composable
internal fun StudioPanel(
    graphicEnabled: Boolean,
    embeddedTab: Boolean = false,
    onDisableGraphicEq: () -> Unit = {}
) {
    val context = LocalContext.current
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun tr(c: String,e: String) = if (zh) c else e
    val p by Studio.profile.collectAsState()
    val device by Studio.device.collectAsState()
    var show by rememberSaveable { mutableStateOf(embeddedTab) }
    var selected by remember(device) { mutableIntStateOf(0) }
    var editingRight by remember(device) { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    val activeList = if (!p.channelLinked && editingRight) p.rightBands.ifEmpty { p.bands } else p.bands
    val idx = selected.coerceIn(activeList.indices)
    val band = activeList[idx]
    fun update(value: Profile) {
        if (value.enabled && !p.enabled) {
            onDisableGraphicEq()
        }
        Studio.update(context, value)
    }
    fun edit(request: Band) {
        // Repeated slider events must not ratchet down the other bands.
        val b = if (p.advanced || !request.on) request else {
            var low = -6f
            var high = 6f
            activeList.forEachIndexed { i, other ->
                if (i != idx && other.on) {
                    low -= minOf(0f,other.gain)
                    high -= maxOf(0f,other.gain)
                }
            }
            request.copy(gain=request.gain.coerceIn(minOf(low,0f),maxOf(high,0f)))
        }
        if (!p.channelLinked && editingRight) {
            val baseRight = p.rightBands.ifEmpty { p.bands }.toMutableList().apply { set(idx, b) }
            update(p.copy(rightBands = baseRight))
        } else {
            update(p.copy(bands = p.bands.toMutableList().apply { set(idx, b) }))
        }
    }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
                        val b = ByteArray(65537)
                        var n = 0
                        while (n < b.size) {
                            val count = input.read(b,n,b.size-n)
                            if (count <= 0) break
                            n += count
                        }
                        require(n < b.size)
                        String(b,0,n,Charsets.UTF_8)
                    }
                    EqPresetParser.parse(bytes, p, maxBands = 32)
                }
            }
            if (result.isSuccess && Studio.device.value == device) {
                val res = result.getOrThrow()
                selected = 0
                update(res.profile.copy(advanced=p.advanced))
                res.approximationNote?.let {
                    Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                }
            } else {
                val msg = result.exceptionOrNull()?.message ?: tr("导入失败，请检查预设格式", "Import failed, check preset format")
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }
    val contentPadding = if (embeddedTab) PaddingValues(horizontal = 16.dp, vertical = 10.dp)
        else PaddingValues(horizontal = 16.dp, vertical = 6.dp)

    var bypassed by remember(device) { mutableStateOf(Studio.processor?.bitPerfectMode == true) }
    LaunchedEffect(device) {
        while (true) {
            bypassed = Studio.processor?.bitPerfectMode == true
            delay(500)
        }
    }
    val raw = p.protection == 0 || bypassed

    val cardBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    val cardColor = MaterialTheme.colorScheme.surface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header & Quick Controls Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val status = when {
                    raw -> tr("原始输出 · 音效旁路", "Raw output · DSP bypassed")
                    p.enabled -> tr("参数均衡器已开启 · 普通 EQ 已暂停", "Parametric EQ on · Graphic EQ paused")
                    graphicEnabled -> tr("普通均衡器运行中", "Graphic EQ active")
                    else -> tr("均衡器已关闭", "EQ off")
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .then(if (!embeddedTab) Modifier.clickable { show = !show } else Modifier)
                    ) {
                        Text(
                            tr("Studio · 参数均衡器", "Studio · Parametric EQ"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Switch(
                        checked = p.enabled && !raw,
                        enabled = !raw,
                        onCheckedChange = {
                            update(p.copy(enabled = it))
                            if (it) show = true
                        },
                        modifier = Modifier.semantics {
                            contentDescription = tr("参数均衡器开关", "Parametric EQ")
                        }
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        if (raw) tr("保护已旁路", "Protection bypassed")
                        else if (p.advanced) tr("专业模式", "Advanced mode")
                        else tr("安全模式 · 峰值上限 −1 dBTP", "Safe mode · −1 dBTP ceiling"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!embeddedTab) {
                        TextButton({ show = !show }) {
                            Text(if (show) tr("收起", "Collapse") else tr("调节", "Adjust"))
                        }
                    }
                }
                if (!embeddedTab && !show) return@Surface

                // Live device & metering summary
                var meter by remember { mutableStateOf("") }
                LaunchedEffect(p.protection) {
                    while (true) {
                        val dsp = Studio.processor
                        if (dsp != null) {
                            val gain = 20 * log10(dsp.getLimiterEnvelope().coerceAtLeast(1f))
                            val level = dsp.loudness?.lufs
                            meter = (if (dsp.bitPerfectMode || p.protection == 0) "Bypass · " else "") +
                                "GR %.2f dB".format(gain) +
                                if (level?.isFinite() == true) "  ·  %.1f LUFS-I".format(level) else ""
                        }
                        delay(200)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        device,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (meter.isNotEmpty()) {
                        Text(
                            meter,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                var confirmAdvanced by remember(device) { mutableStateOf(false) }
                if (confirmAdvanced) AlertDialog(
                    onDismissRequest = { confirmAdvanced = false },
                    title = { Text(tr("开启专业调节？", "Enable advanced controls?")) },
                    text = { Text(tr("大幅增益或关闭保护可能导致音量突变。请先调低设备音量。", "High gain or bypassing protection can cause sudden volume changes. Lower device volume first.")) },
                    confirmButton = {
                        TextButton({ confirmAdvanced = false; update(p.copy(advanced = true)) }) {
                            Text(tr("开启", "Enable"))
                        }
                    },
                    dismissButton = {
                        TextButton({ confirmAdvanced = false }) { Text(tr("取消", "Cancel")) }
                    }
                )
                var details by rememberSaveable { mutableStateOf(false) }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    FilterChip(p.meter, { update(p.copy(meter = !p.meter)) }, { Text("LUFS-I") })
                    FilterChip(p.advanced, {
                        if (p.advanced) update(p.copy(advanced = false)) else confirmAdvanced = true
                    }, { Text(tr("专业调节", "Advanced")) })
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("text/*", "application/octet-stream")) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(tr("导入预设", "Import EQ"), style = MaterialTheme.typography.labelMedium)
                    }
                    if (!p.advanced && !raw) {
                        TextButton({ details = !details }) {
                            Text(if (details) tr("隐藏说明", "Hide limits") else tr("保护范围", "Limits"))
                        }
                    }
                }
                if (details && !p.advanced && !raw) {
                    Text(
                        tr(
                            "安全模式 · 始终限峰，PEQ 前级固定 0 dB，普通前级 −6 至 +3 dB。普通 EQ 每段 ±6 dB，低音增强最高 +6 dB。混响等音效保留干声。PEQ 仅支持峰值和搁架。",
                            "Safe mode · Peak protection on, PEQ preamp 0 dB, master −6 to +3 dB. Graphic EQ ±6 dB per band, bass up to +6 dB. Time effects retain dry audio. Only peak and shelf filters are active."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (!embeddedTab && !show) return@Column

        var name by remember { mutableStateOf("") }
        var names by remember { mutableStateOf(Studio.names(context)) }
        var rate by remember { mutableIntStateOf(48000) }
        LaunchedEffect(Unit) {
            while (true) {
                Studio.processor?.let { rate = it.studioRate.coerceAtLeast(8000) }
                delay(500)
            }
        }

        // 2. Parametric EQ Curve & Band Editor Card
        if (p.enabled && !raw) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = cardColor,
                border = cardBorder
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val span = if (p.advanced) 24f else 6f
                    val curve = remember(activeList, rate) {
                        runCatching {
                            System.loadLibrary("monster_audio")
                            Studio.response(
                                activeList.filter { it.on }
                                    .flatMap { listOf(it.type.toFloat(), it.hz, it.q, it.gain) }
                                    .toFloatArray(),
                                rate
                            )
                        }.getOrNull()
                    }
                    val line = MaterialTheme.colorScheme.primary
                    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    val zeroGrid = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                    val latest by rememberUpdatedState<(Float, Float) -> Unit> { hz, db ->
                        edit(band.copy(hz = hz, gain = db))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            tr("频段", "Band") + " ${idx + 1} · %.0f Hz · %+.1f dB · Q %.2f".format(band.hz, band.gain, band.q),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "±${span.toInt()} dB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val fillBrush = remember(line) {
                        Brush.verticalGradient(listOf(line.copy(alpha = 0.22f), Color.Transparent))
                    }
                    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
                    val strokePath = remember { Path() }
                    val fillPath = remember { Path() }
                    val gridFreqs = remember { floatArrayOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f) }
                    Canvas(
                        Modifier
                            .fillMaxWidth()
                            .height(184.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .pointerInput(span) {
                                detectTapGestures {
                                    latest(
                                        20f * 1000f.pow((it.x / size.width).coerceIn(0f, 1f)),
                                        span * (1 - 2 * it.y / size.height).coerceIn(-1f, 1f)
                                    )
                                }
                            }
                            .pointerInput(span) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    val x = (change.position.x / size.width).coerceIn(0f, 1f)
                                    val y = (change.position.y / size.height).coerceIn(0f, 1f)
                                    latest(20f * 1000f.pow(x), span * (1 - 2 * y))
                                }
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        fun y(db: Float) = (span - db.coerceIn(-span, span)) * h / (2 * span)
                        // Logarithmic frequency vertical grid
                        for (gf in gridFreqs) {
                            val gx = w * log10(gf / 20f) / 3f
                            drawLine(grid, Offset(gx, 0f), Offset(gx, h), pathEffect = dashEffect)
                        }
                        // Horizontal dB lines
                        val dbLines = if (span > 12f) listOf(-12f, -6f, 6f, 12f) else listOf(-3f, 3f)
                        for (dl in dbLines) {
                            val ly = y(dl)
                            drawLine(grid, Offset(0f, ly), Offset(w, ly), pathEffect = dashEffect)
                        }
                        drawLine(zeroGrid, Offset(0f, h / 2), Offset(w, h / 2), strokeWidth = 1.5f)
                        if (curve != null) {
                            strokePath.reset()
                            fillPath.reset()
                            val y0 = y(curve[0])
                            strokePath.moveTo(0f, y0)
                            fillPath.moveTo(0f, h / 2)
                            fillPath.lineTo(0f, y0)
                            for (i in 1..200) {
                                val px = w * i / 200f
                                val py = y(curve[i])
                                strokePath.lineTo(px, py)
                                fillPath.lineTo(px, py)
                            }
                            fillPath.lineTo(w, h / 2)
                            fillPath.close()
                            drawPath(fillPath, brush = fillBrush)
                            drawPath(strokePath, color = line, style = Stroke(width = 3.5f))
                        }
                        activeList.forEachIndexed { i, point ->
                            if (point.on && i != idx) {
                                drawCircle(
                                    line.copy(alpha = 0.45f),
                                    4.5.dp.toPx(),
                                    Offset(w * log10(point.hz.coerceIn(20f, 20000f) / 20) / 3, y(point.gain))
                                )
                            }
                        }
                        val selCenter = Offset(w * log10(band.hz.coerceIn(20f, 20000f) / 20) / 3, y(band.gain))
                        drawCircle(line.copy(alpha = 0.20f), 14.dp.toPx(), selCenter)
                        drawCircle(line, 6.5.dp.toPx(), selCenter)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("20 Hz", "200", "2k", "20k").forEach {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // L/R Channel mode + Band selector
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(p.channelLinked, { update(p.copy(channelLinked = true)) }, { Text(tr("L/R 联动", "L/R Linked")) })
                        FilterChip(!p.channelLinked, {
                            val rInit = p.rightBands.ifEmpty { p.bands }
                            update(p.copy(channelLinked = false, rightBands = rInit))
                        }, { Text(tr("L/R 独立", "L/R Split")) })
                        if (!p.channelLinked) {
                            FilterChip(!editingRight, { editingRight = false; selected = 0 }, { Text("L") })
                            FilterChip(editingRight, { editingRight = true; selected = 0 }, { Text("R") })
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        activeList.indices.forEach { i ->
                            FilterChip(i == idx, { selected = i }, { Text("${i + 1}") })
                        }
                        FilledTonalIconButton(
                            onClick = {
                                selected = activeList.size
                                if (!p.channelLinked && editingRight) {
                                    update(p.copy(rightBands = activeList + Band()))
                                } else {
                                    update(p.copy(bands = p.bands + Band()))
                                }
                            },
                            enabled = activeList.size < 32,
                            modifier = Modifier.size(34.dp)
                        ) { Text("+") }
                        FilledTonalIconButton(
                            onClick = {
                                val trimmed = activeList.filterIndexed { i, _ -> i != idx }
                                if (!p.channelLinked && editingRight) {
                                    update(p.copy(rightBands = trimmed))
                                } else {
                                    update(p.copy(bands = trimmed))
                                }
                            },
                            enabled = activeList.size > 1,
                            modifier = Modifier.size(34.dp)
                        ) { Text("−") }
                    }

                    // Band active + filter type
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(tr("启用频段", "Active"), style = MaterialTheme.typography.labelMedium)
                        Switch(band.on, { edit(band.copy(on = it)) })
                        types.forEachIndexed { i, t ->
                            if (p.advanced || i in listOf(3, 5, 6)) {
                                FilterChip(i == band.type, { edit(band.copy(type = i)) }, {
                                    Text(
                                        when (i) {
                                            3 -> tr("峰值", "Peak")
                                            5 -> tr("低频搁架", "Low shelf")
                                            6 -> tr("高频搁架", "High shelf")
                                            else -> t
                                        }
                                    )
                                })
                            }
                        }
                    }

                    ValueSlider(
                        label = tr("频率", "Frequency"),
                        valueText = "%.0f Hz".format(band.hz),
                        value = log10(band.hz),
                        range = 1f..log10(22000f)
                    ) { edit(band.copy(hz = 10f.pow(it).coerceIn(10f, 22000f))) }

                    ValueSlider(
                        label = "Q",
                        valueText = "%.2f".format(band.q),
                        value = log10(band.q),
                        range = if (p.advanced) -1f..log10(30f) else log10(.5f)..log10(if (band.type == 3) 2f else .707f)
                    ) { edit(band.copy(q = 10f.pow(it).coerceIn(.1f, 30f))) }

                    if (band.type in listOf(3, 5, 6)) {
                        ValueSlider(
                            label = tr("增益", "Gain"),
                            valueText = "%+.1f dB".format(band.gain),
                            value = band.gain,
                            range = -span..span,
                            onReset = { edit(band.copy(gain = 0f)) }
                        ) { edit(band.copy(gain = it)) }
                    }

                    if (p.advanced) {
                        val suggestedPreamp = remember(activeList, rate) {
                            EqPresetParser.computeSuggestedPreampDb(activeList, rate)
                        }
                        ValueSlider(
                            label = tr("前级增益", "Preamp"),
                            valueText = "%+.1f dB".format(p.pre),
                            value = p.pre,
                            range = -15f..15f,
                            onReset = { update(p.copy(pre = 0f)) }
                        ) { update(p.copy(pre = it)) }
                        if (suggestedPreamp < -0.1f && kotlin.math.abs(p.pre - suggestedPreamp) > 0.2f) {
                            TextButton(onClick = { update(p.copy(pre = suggestedPreamp)) }) {
                                Text(tr("应用建议负前级 (${"%.1f".format(suggestedPreamp)} dB)", "Apply suggested preamp (${"%.1f".format(suggestedPreamp)} dB)"))
                            }
                        }
                    }
                }
            }
        }

        // 3. Peak Protection (Advanced)
        if (p.advanced) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = cardColor,
                border = cardBorder
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr("峰值保护 · 原始输出会旁路音效", "Peak protection · Raw bypasses effects"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(tr("原始输出", "Raw"), tr("自动保护", "Auto"), tr("始终保护", "Always")).forEachIndexed { i, label ->
                            FilterChip(p.protection == i, { update(p.copy(protection = i)) }, { Text(label) })
                        }
                    }
                    ValueSlider("True Peak", "%.1f dBTP".format(p.peak), p.peak, -12f..-1f) { update(p.copy(peak = it)) }
                    ValueSlider("Release", "%.0f ms".format(p.release), p.release, 60f..600f) { update(p.copy(release = it)) }
                }
            }
        }

        // 4. Output, Crossfade & Diagnostics
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var outputExpanded by rememberSaveable { mutableStateOf(embeddedTab) }
                Row(
                    Modifier.fillMaxWidth().clickable { outputExpanded = !outputExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        tr("输出、交叉淡化与诊断", "Output, crossfade & diagnostics"),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(if (outputExpanded) "−" else "+", style = MaterialTheme.typography.titleMedium)
                }
                if (outputExpanded) {
                    ValueSlider("Crossfade", "${p.fade} s", p.fade.toFloat(), 0f..8f) {
                        update(p.copy(fade = it.roundToInt()))
                    }
                    Text(
                        tr("下次配置音频流生效 · 输出采样率 / 多声道", "Next stream configuration · Sample rate / multichannel"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val rateOptions = listOf(
                            0 to tr("系统默认", "Default"),
                            -1 to tr("匹配音源", "Match Source"),
                            -2 to tr("匹配设备", "Match Device"),
                            44100 to "44.1k",
                            48000 to "48k",
                            88200 to "88.2k",
                            96000 to "96k",
                            176400 to "176.4k",
                            192000 to "192k"
                        )
                        rateOptions.forEach { (r, label) ->
                            FilterChip(p.rate == r, { update(p.copy(rate = r)) }, { Text(label) })
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Auto", tr("立体声", "Stereo"), tr("突出对白", "Dialogue")).forEachIndexed { i, t ->
                            FilterChip(p.mix == i, { update(p.copy(mix = i)) }, { Text(t) })
                        }
                    }
                    TextButton({ showDiagnostics = !showDiagnostics }) {
                        Text((if (showDiagnostics) "− " else "+ ") + tr("音频链路诊断", "Audio Pipeline Diagnostics"))
                    }
                    if (showDiagnostics) {
                        AudioDiagnosticsView()
                    }
                }
            }
        }

        // 5. Headphone Profiles Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = cardColor,
            border = cardBorder
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(tr("耳机预设", "Headphone profiles"), style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("耳机预设名称", "Headphone profile")) }
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { Studio.save(context, name.trim()); names = Studio.names(context) },
                        enabled = name.isNotBlank() && name.trim() !in names
                    ) { Text(tr("另存", "Save as")) }
                    OutlinedButton(onClick = { update(Profile()) }) {
                        Text(tr("恢复默认", "Reset"))
                    }
                    names.forEach { n ->
                        FilterChip(selected = n == name, onClick = { Studio.load(context, n); name = n }, label = { Text(n) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ValueSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onReset: (() -> Unit)? = null,
    change: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Text(
                        valueText,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (onReset != null) {
                    IconButton(onClick = onReset, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = "Reset",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Slider(value = value, onValueChange = change, valueRange = range)
    }
}
