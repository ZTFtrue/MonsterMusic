package com.ztftrue.music.effects

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal val types = listOf("LP", "HP", "BP", "PK", "NO", "LSC", "HSC")
internal data class Band(val type: Int = 3, val hz: Float = 1000f, val q: Float = 1f,
                         val gain: Float = 0f, val on: Boolean = true) {
    init {
        require(type in types.indices && hz in 10f..22000f && q in .1f..30f && gain in -24f..24f)
    }
}

internal data class Profile(
    val enabled: Boolean = false, val bands: List<Band> = listOf(Band()),
    val pre: Float = 0f, val peak: Float = -1f, val release: Float = 120f,
    val meter: Boolean = false, val mix: Int = 0, val rate: Int = 0, val fade: Int = 0, val protection: Int = 1,
    val channelLinked: Boolean = true,
    val rightBands: List<Band> = emptyList(),
    val advanced: Boolean = false
) {
    init {
        require(bands.size in 1..32 && (rightBands.isEmpty() || rightBands.size in 1..32) &&
            pre in -15f..15f && peak in -12f..-1f &&
            release in 60f..600f && mix in 0..2 &&
            rate in listOf(-2, -1, 0, 44100, 48000, 88200, 96000, 176400, 192000) &&
            fade in 0..8 && protection in 0..2)
    }
    fun encode() = JSONObject().apply {
        put("on",enabled); put("pre",pre); put("peak",peak); put("release",release)
        put("meter",meter); put("mix",mix); put("rate",rate); put("fade",fade); put("protection",protection)
        put("linked", channelLinked); put("advanced", advanced)
        put("bands", JSONArray().apply { bands.forEach { put(JSONArray(listOf(it.type,it.hz,it.q,it.gain,it.on))) } })
        if (rightBands.isNotEmpty()) {
            put("rightBands", JSONArray().apply { rightBands.forEach { put(JSONArray(listOf(it.type,it.hz,it.q,it.gain,it.on))) } })
        }
    }.toString()

    companion object {
        fun decode(raw: String) = JSONObject(raw).run {
            val rows = getJSONArray("bands")
            val rRows = optJSONArray("rightBands")
            val rList = if (rRows != null) List(rRows.length()) { i ->
                rRows.getJSONArray(i).run { Band(getInt(0),getDouble(1).toFloat(),getDouble(2).toFloat(),
                    getDouble(3).toFloat(),getBoolean(4)) }
            } else emptyList()
            Profile(getBoolean("on"), List(rows.length()) { i ->
                rows.getJSONArray(i).run { Band(getInt(0),getDouble(1).toFloat(),getDouble(2).toFloat(),
                    getDouble(3).toFloat(),getBoolean(4)) }
            },getDouble("pre").toFloat(),getDouble("peak").toFloat(),getDouble("release").toFloat(),
                getBoolean("meter"),getInt("mix"),getInt("rate"),getInt("fade"),optInt("protection",1),
                optBoolean("linked", true), rList, optBoolean("advanced", false))
        }
    }
}

// Simple controls use a shared dB budget per channel. Never apply a second
// preamp correction here: native response_gain already accounts for EQ boost.
internal fun Profile.guarded(): Profile {
    if (advanced) return this
    fun limit(list: List<Band>): List<Band> {
        val safe = list.map {
            it.copy(type = if (it.type in listOf(3,5,6)) it.type else 3,
                on = it.on && it.type in listOf(3,5,6),
                q = it.q.coerceIn(.5f,if (it.type == 3) 2f else .707f), gain = it.gain.coerceIn(-6f,6f))
        }
        val boost = safe.sumOf { if (it.on) it.gain.coerceAtLeast(0f).toDouble() else 0.0 }
        val cut = safe.sumOf { if (it.on) -it.gain.coerceAtMost(0f).toDouble() else 0.0 }
        return safe.map {
            val total = if (it.gain > 0) boost else cut
            if (it.on && total > 6.000001) it.copy(gain=(it.gain*6.0/total).toFloat()) else it
        }
    }
    return copy(bands=limit(bands), rightBands=limit(rightBands), pre=0f,
        protection=2, peak=-1f, release=120f)
}

internal fun Profile.importEq(text: String): Profile {
    val number = """([+-]?\d+(?:\.\d+)?)"""
    val filter = Regex("""Filter\s+\d+:\s*(ON|OFF)\s+(\w+)\s+Fc\s+$number\s*Hz(?:\s+Gain\s+$number\s*dB)?\s+Q\s+$number""",RegexOption.IGNORE_CASE)
    val preamp = Regex("""Preamp:\s*$number\s*dB""", RegexOption.IGNORE_CASE)
    var level = 0f
    val list = mutableListOf<Band>()
    for (line in text.lineSequence().map { it.trim().removePrefix("\uFEFF") }) {
        if (line.startsWith("Preamp:",true)) level = requireNotNull(preamp.matchEntire(line)).groupValues[1].toFloat()
        if (line.isBlank() || line.startsWith("#") || line.startsWith("Preamp:",true)) continue
        if (line.endsWith(": OFF",true)) continue
        val g = requireNotNull(filter.matchEntire(line)).groupValues
        val type = when(val key = g[2].uppercase()) {
            "LS" -> 5
            "HS" -> 6
            else -> types.indexOf(key)
        }
        require(type !in listOf(3,5,6) || g[4].isNotEmpty())
        list += Band(type,g[3].toFloat(),g[5].toFloat(),g[4].ifEmpty { "0" }.toFloat(),g[1].equals("on",true))
    }
    return copy(enabled=true,bands=list,pre=level)
}

@UnstableApi
internal object Studio {
    val profile = MutableStateFlow(Profile().guarded())
    val device = MutableStateFlow("Default")
    @Volatile var processor: EqualizerAudioProcessor? = null
    private fun prefs(c: Context) = c.getSharedPreferences("audio_profiles_v1",0)
    fun names(c: Context) = prefs(c).all.keys.filter { it.startsWith("preset/") }.map { it.drop(7) }.sorted()
    fun save(c: Context, name: String) = prefs(c).edit().putString("preset/$name",profile.value.encode()).apply()
    fun load(c: Context, name: String) = update(c, Profile.decode(prefs(c).getString("preset/$name",null)!!).copy(advanced=profile.value.advanced))
    private val writer by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var pendingSave: Runnable? = null

    internal fun flushEdits() {
        pendingSave?.let {
            writer.removeCallbacks(it)
            it.run()
        }
    }

    fun update(c: Context, value: Profile) {
        com.ztftrue.music.play.notifyAudioEdit()
        val key = "route/" + device.value
        val storage = prefs(c)
        publish(value)
        pendingSave?.let { writer.removeCallbacks(it) }
        val save = Runnable {
            pendingSave = null
            storage.edit().putString(key, value.encode()).apply()
        }
        if (com.ztftrue.music.play.activeEditors.value > 0) {
            pendingSave = save
            writer.postDelayed(save, 650L)
        } else save.run()
    }
    private external fun downmix(mode: Int)
    private fun publish(value: Profile) {
        val effective = value.guarded()
        processor?.applyStudio(effective)
        profile.value = effective
        if (processor != null) runCatching { downmix(value.mix) }
    }
    fun route(c: Context, force: Boolean = false, actual: AudioDeviceInfo? = null) {
        val manager = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val output = actual ?: if (Build.VERSION.SDK_INT >= 33) runCatching {
            manager.getAudioDevicesForAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA).build()).firstOrNull()
        }.getOrNull() else null
        val key = output?.let { "${it.type} · ${it.productName}" } ?: "Default"
        val summary = com.ztftrue.music.play.OutputRateStrategy.inspectActiveOutputDevice(c)
        com.ztftrue.music.play.OutputRateStrategy.updateDiagnostics {
            it.copy(
                deviceName = summary.name,
                deviceKind = summary.kind,
                deviceSupportedRates = summary.supportedRates
            )
        }
        selectRoute(c,key,force)
    }

    internal fun selectRoute(c: Context, key: String, force: Boolean = false) {
        if (!force && key == device.value) return
        flushEdits()
        device.value = key
        val raw = prefs(c).getString("route/$key",null)
        publish(raw?.let { runCatching { Profile.decode(it) }.getOrNull() } ?: Profile())
    }
    external fun response(params: FloatArray, rate: Int): FloatArray
}
