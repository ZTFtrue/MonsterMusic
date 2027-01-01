package com.ztftrue.music.ui.play

import androidx.compose.ui.platform.LocalConfiguration
import android.widget.Toast
import com.ztftrue.music.play.PreviewStatus
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.geometry.Offset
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            var bypassed by remember(device) { mutableStateOf(Studio.processor?.bitPerfectMode == true) }
            LaunchedEffect(device) {
                while (true) {
                    bypassed = Studio.processor?.bitPerfectMode == true
                    delay(500)
                }
            }
            val raw = p.protection == 0 || bypassed
            val status = when {
                raw -> tr("原始输出 · 音效旁路","Raw output · DSP bypassed")
                p.enabled -> tr("参数均衡器 · 普通 EQ 已暂停","Parametric EQ · Graphic EQ paused")
                graphicEnabled -> tr("普通均衡器已开启","Graphic EQ on")
                else -> tr("均衡器已关闭","EQ off")
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { show = !show }.padding(vertical=8.dp)) {
                    Text(tr("Studio · 参数均衡器","Studio · Parametric EQ"), style=MaterialTheme.typography.titleMedium)
                    Text(status, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.primary)
                }
                Switch(checked=p.enabled && !raw, enabled=!raw, onCheckedChange={
                    update(p.copy(enabled=it))
                    if (it) show=true
                }, modifier=Modifier.semantics { contentDescription=tr("参数均衡器开关","Parametric EQ") })
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text(if (raw) tr("保护已旁路","Protection bypassed") else if (p.advanced) tr("专业模式","Advanced") else tr("安全模式 · 峰值上限 −1 dBTP","Safe · −1 dBTP ceiling"),
                    style=MaterialTheme.typography.labelMedium)
                if (!embeddedTab) {
                    TextButton({ show = !show }) { Text(if (show) tr("收起","Collapse") else tr("调节","Adjust")) }
                }
            }
            if (!embeddedTab && !show) return@Column
            AudioPreviewSwitch(raw)
        var name by remember { mutableStateOf("") }
        var names by remember { mutableStateOf(Studio.names(context)) }
        var meter by remember { mutableStateOf("") }
        var rate by remember { mutableIntStateOf(48000) }
        LaunchedEffect(p.protection) {
            while (true) {
                val dsp = Studio.processor
                if (dsp != null) {
                    rate = dsp.studioRate.coerceAtLeast(8000)
                    val gain = 20*log10(dsp.getLimiterEnvelope().coerceAtLeast(1f))
                    val level = dsp.loudness?.lufs
                    meter = (if (dsp.bitPerfectMode || p.protection == 0) "Bypass · " else "") + "GR %.2f dB".format(gain) + if (level?.isFinite() == true) "    %.1f LUFS-I".format(level) else ""
                }
                delay(150)
            }
        }
        var confirmAdvanced by remember(device) { mutableStateOf(false) }
        if (confirmAdvanced) AlertDialog(
            onDismissRequest = { confirmAdvanced = false },
            title = { Text(tr("开启专业调节？","Enable advanced controls?")) },
            text = { Text(tr("大幅增益或关闭保护可能导致音量突变。请先调低设备音量。","High gain or bypassing protection can cause sudden volume changes. Lower device volume first.")) },
            confirmButton = { TextButton({ confirmAdvanced=false; update(p.copy(advanced=true)) }) { Text(tr("开启","Enable")) } },
            dismissButton = { TextButton({ confirmAdvanced=false }) { Text(tr("取消","Cancel")) } }
        )
        var details by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(p.advanced, {
            if (p.advanced) update(p.copy(advanced=false)) else confirmAdvanced=true
        }, { Text(tr("专业调节","Advanced controls")) })
        if (!p.advanced && !raw) TextButton({ details = !details }) {
            Text(if (details) tr("隐藏保护说明","Hide limits") else tr("查看保护范围","View limits"))
        }
        }
        if (details && !p.advanced && !raw) Text(tr("安全模式 · 始终限峰，PEQ 前级固定 0 dB，普通前级 −6 至 +3 dB。普通 EQ 每段 ±6 dB，低音增强最高 +6 dB。混响等音效保留干声。PEQ 仅支持峰值和搁架。",
            "Safe mode · Peak protection on, PEQ preamp 0 dB, master −6 to +3 dB. Graphic EQ ±6 dB per band, bass up to +6 dB. Time effects retain dry audio. Only peak and shelf filters are active."))
        Text(device, style=MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(meter, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(p.meter,{ update(p.copy(meter=!p.meter)) },{ Text("LUFS-I") })
            TextButton({ picker.launch(arrayOf("text/*","application/octet-stream")) }) { Text(tr("导入预设","Import EQ")) }
        }
        if (p.enabled && !raw) {
            if (p.advanced) Text(tr("PEQ 替代普通均衡器和前级。点击或拖动曲线调整选中频段。","PEQ replaces graphic EQ and preamp. Tap or drag to place the selected band."))
            else Text(tr("PEQ 替代普通均衡器，保留普通前级。","PEQ replaces graphic EQ and keeps the master preamp."))
            val span = if (p.advanced) 24f else 6f
            val curve = remember(activeList,rate) {
                runCatching {
                    System.loadLibrary("monster_audio")
                    Studio.response(activeList.filter { it.on }.flatMap { listOf(it.type.toFloat(),it.hz,it.q,it.gain) }.toFloatArray(),rate)
                }.getOrNull()
            }
            val line = MaterialTheme.colorScheme.primary
            val grid = MaterialTheme.colorScheme.outline
            val latest by rememberUpdatedState<(Float,Float)->Unit> { hz,db -> edit(band.copy(hz=hz,gain=db)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
                Text(tr("频段","Band")+" ${idx+1}   %.0f Hz   %+.1f dB".format(band.hz,band.gain),
                    style=MaterialTheme.typography.labelLarge)
                Text("±${span.toInt()} dB",style=MaterialTheme.typography.labelSmall)
            }
            Canvas(Modifier.fillMaxWidth().height(164.dp).background(MaterialTheme.colorScheme.surface,androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).pointerInput(span) {
                detectTapGestures { latest(20f*1000f.pow((it.x/size.width).coerceIn(0f,1f)),span*(1-2*it.y/size.height).coerceIn(-1f,1f)) }
            }.pointerInput(span) {
                detectDragGestures { change,_ ->
                    change.consume()
                    val x = (change.position.x/size.width).coerceIn(0f,1f)
                    val y = (change.position.y/size.height).coerceIn(0f,1f)
                    latest(20f*1000f.pow(x),span*(1-2*y))
                }
            }) {
                val w = size.width
                val h = size.height
                fun y(db: Float) = (span-db.coerceIn(-span,span))*h/(2*span)
                for (i in 0..3) drawLine(grid,Offset(w*i/3,0f),Offset(w*i/3,h))
                drawLine(grid,Offset(0f,h/2),Offset(w,h/2))
                if (curve != null) for (i in 1..200) drawLine(line,Offset(w*(i-1)/200,y(curve[i-1])),Offset(w*i/200,y(curve[i])),3f)
                activeList.forEachIndexed { i, point ->
                    if (point.on && i != idx) drawCircle(line.copy(alpha=.45f),4.dp.toPx(),
                        Offset(w*log10(point.hz.coerceIn(20f,20000f)/20)/3,y(point.gain)))
                }
                drawCircle(line,6.dp.toPx(),Offset(w*log10(band.hz.coerceIn(20f,20000f)/20)/3,y(band.gain)))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                listOf("20 Hz","200","2k","20k").forEach { Text(it) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(p.channelLinked, { update(p.copy(channelLinked = true)) }, { Text(tr("L/R 联动", "L/R Linked")) })
                Spacer(Modifier.width(6.dp))
                FilterChip(!p.channelLinked, {
                    val rInit = p.rightBands.ifEmpty { p.bands }
                    update(p.copy(channelLinked = false, rightBands = rInit))
                }, { Text(tr("L/R 独立", "L/R Split")) })
                if (!p.channelLinked) {
                    Spacer(Modifier.width(6.dp))
                    FilterChip(!editingRight, { editingRight = false; selected = 0 }, { Text("L") })
                    Spacer(Modifier.width(4.dp))
                    FilterChip(editingRight, { editingRight = true; selected = 0 }, { Text("R") })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                activeList.indices.forEach { i -> FilterChip(i==idx,{selected=i},{Text(" ${i+1} ")}) }
                TextButton({
                    selected = activeList.size
                    if (!p.channelLinked && editingRight) {
                        update(p.copy(rightBands = activeList + Band()))
                    } else {
                        update(p.copy(bands = p.bands + Band()))
                    }
                }, enabled = activeList.size < 32) { Text("+") }
                TextButton({
                    val trimmed = activeList.filterIndexed { i, _ -> i != idx }
                    if (!p.channelLinked && editingRight) {
                        update(p.copy(rightBands = trimmed))
                    } else {
                        update(p.copy(bands = trimmed))
                    }
                }, enabled = activeList.size > 1) { Text("−") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text(tr("启用频段","Band active"),style=MaterialTheme.typography.labelMedium)
                Switch(band.on,{edit(band.copy(on=it))})
                types.forEachIndexed { i,t -> if (p.advanced || i in listOf(3,5,6)) FilterChip(i==band.type,{edit(band.copy(type=i))},{Text(when(i) {
                    3 -> tr("峰值","Peak")
                    5 -> tr("低频搁架","Low shelf")
                    6 -> tr("高频搁架","High shelf")
                    else -> t
                })}) }
            }
            ValueSlider("%.0f Hz".format(band.hz),log10(band.hz),1f..log10(22000f)){edit(band.copy(hz=10f.pow(it).coerceIn(10f,22000f)))}
            ValueSlider("Q %.2f".format(band.q),log10(band.q),if (p.advanced) -1f..log10(30f) else log10(.5f)..log10(if (band.type==3) 2f else .707f)){edit(band.copy(q=10f.pow(it).coerceIn(.1f,30f)))}
            if (band.type in listOf(3,5,6)) ValueSlider("%.1f dB".format(band.gain),band.gain,-span..span){edit(band.copy(gain=it))}
            if (p.advanced) ValueSlider("Preamp %.1f dB".format(p.pre),p.pre,-15f..15f){update(p.copy(pre=it))}
        }
        if (p.advanced) {
        Text(tr("峰值保护 · 原始输出会旁路音效","Peak protection · Raw bypasses effects"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(tr("原始输出","Raw"),tr("自动保护","Auto"),tr("始终保护","Always")).forEachIndexed { i,label ->
                FilterChip(p.protection==i,{update(p.copy(protection=i))},{Text(label)})
            }
        }
        ValueSlider("True Peak %.1f dBTP".format(p.peak),p.peak,-12f..-1f){update(p.copy(peak=it))}
        ValueSlider("Release %.0f ms".format(p.release),p.release,60f..600f){update(p.copy(release=it))}
        }
        HorizontalDivider()
        var outputExpanded by rememberSaveable { mutableStateOf(false) }
        TextButton({ outputExpanded = !outputExpanded }) {
            Text((if (outputExpanded) "−  " else "+  ")+tr("输出、交叉淡化与诊断","Output, crossfade and diagnostics"))
        }
        if (outputExpanded) {
        ValueSlider("Crossfade ${p.fade} s",p.fade.toFloat(),0f..8f){update(p.copy(fade=it.roundToInt()))}
        Text(tr("下次配置音频流生效 · 输出采样率 / 多声道", "Next stream configuration · Sample rate / multichannel"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        TextButton({ showDiagnostics = !showDiagnostics }) {
            Text((if (showDiagnostics) "− " else "+ ") + tr("音频链路诊断", "Audio Pipeline Diagnostics"))
        }
        if (showDiagnostics) {
            AudioDiagnosticsView()
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Auto",tr("立体声","Stereo"),tr("突出对白","Dialogue")).forEachIndexed { i,t ->
                FilterChip(p.mix==i,{update(p.copy(mix=i))},{Text(t)})
            }
        }
        }
        HorizontalDivider()
        Text(tr("耳机预设","Headphone profiles"),style=MaterialTheme.typography.titleSmall)
        OutlinedTextField(name,{name=it.take(64)},singleLine=true,label={Text(tr("耳机预设名称","Headphone profile"))})
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton({Studio.save(context,name.trim()); names=Studio.names(context)},enabled=name.isNotBlank() && name.trim() !in names){Text(tr("另存","Save as"))}
            TextButton({update(Profile())}) { Text(tr("恢复默认","Reset")) }
            names.forEach { n -> TextButton({Studio.load(context,n);name=n}){Text(n)} }
        }
        }
    }
}

@Composable
private fun ValueSlider(title: String,value: Float,range: ClosedFloatingPointRange<Float>,change: (Float)->Unit) {
    Text(title,style=MaterialTheme.typography.labelMedium)
    Slider(value,change,valueRange=range)
}

@UnstableApi
@Composable
internal fun AudioPreviewSwitch(bypassed: Boolean = false) {
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun tr(c: String, e: String) = if (zh) c else e
    val profile by Studio.profile.collectAsState()
    val preview = com.ztftrue.music.play.lowLatencyEditor
    val requested by preview.collectAsState()
    val status by com.ztftrue.music.play.previewStatus.collectAsState()
    val raw = bypassed || profile.protection == 0
    val title = tr("低延迟试听", "Low-latency preview")
    val detail = when {
        raw -> tr("原始输出，音效已旁路", "Raw output · effects bypassed")
        !requested -> tr("仅本次编辑，可能增加耗电", "For this session only. May increase battery use.")
        else -> when (status) {
            PreviewStatus.SPLIT -> tr("已启用 · 分离处理", "Active · separate DSP queue")
            PreviewStatus.STANDARD -> tr("当前音频配置使用兼容缓冲", "Compatibility buffer for this audio format")
            PreviewStatus.RECOVERY -> tr("检测到欠载，已增加缓冲", "Buffer increased after an underrun")
            PreviewStatus.SEEK -> tr("正在定位，暂缓低延迟试听", "Suspended while seeking")
            PreviewStatus.SPEED -> tr("变速播放，使用安全缓冲", "Speed-adjusted buffer")
            PreviewStatus.EXTERNAL -> tr("当前输出不支持低延迟试听", "Unavailable on this output")
            PreviewStatus.REJECTED -> tr("设备未接受请求，使用原缓冲", "Device declined the change · original buffer")
            PreviewStatus.RESTORE_FAILED -> tr("设备未能恢复原缓冲", "Could not restore the original buffer")
            else -> tr("等待可用的音频输出", "Waiting for audio output")
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(requested, { preview.value = it }, enabled = !raw || requested,
            modifier = Modifier.semantics { contentDescription = title })
    }
}
