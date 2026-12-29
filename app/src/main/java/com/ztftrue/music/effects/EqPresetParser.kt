package com.ztftrue.music.effects

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class EqPresetFormat {
    APO_AUTOEQ,
    GRAPHIC_EQ,
    WAVELET,
    POWERAMP,
    CSV,
    MONSTER_MUSIC
}

internal class EqParseException(val lineNumber: Int, val reason: String) :
    IllegalArgumentException("Line $lineNumber: $reason")

internal data class EqImportResult(
    val format: EqPresetFormat,
    val profile: Profile,
    val suggestedPreampDb: Float,
    val fittingRmseDb: Float? = null,
    val fittingMaxErrorDb: Float? = null,
    val approximationNote: String? = null,
    val rawGraphicPoints: List<Pair<Float, Float>>? = null
)

internal object EqPresetParser {
    private val NUMBER_PATTERN = """([+-]?\d+(?:\.\d+)?)"""
    private val APO_FILTER_REGEX = Regex(
        """Filter\s+\d+\s*:\s*(ON|OFF)\s+([A-Za-z0-9_]+)\s+Fc\s+$NUMBER_PATTERN\s*Hz(?:\s+Gain\s+$NUMBER_PATTERN\s*dB)?(?:\s+Q\s+$NUMBER_PATTERN)?""",
        RegexOption.IGNORE_CASE
    )
    private val APO_PREAMP_REGEX = Regex("""Preamp\s*:\s*$NUMBER_PATTERN\s*dB""", RegexOption.IGNORE_CASE)

    fun detectFormat(rawText: String): EqPresetFormat {
        val trimmed = rawText.removePrefix("\uFEFF").trim()
        if (trimmed.startsWith("{")) {
            if (trimmed.contains("\"bands\"") && trimmed.contains("\"on\"")) return EqPresetFormat.MONSTER_MUSIC
            if (trimmed.contains("\"bands\"") || trimmed.contains("\"preamp\"")) return EqPresetFormat.POWERAMP
        }
        val lines = trimmed.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        if (lines.any { it.startsWith("GraphicEQ:", ignoreCase = true) }) {
            return if (lines.any { it.contains(";") }) EqPresetFormat.GRAPHIC_EQ else EqPresetFormat.WAVELET
        }
        if (lines.any { it.startsWith("Filter ", ignoreCase = true) || it.startsWith("Preamp:", ignoreCase = true) }) {
            return EqPresetFormat.APO_AUTOEQ
        }
        return EqPresetFormat.CSV
    }

    fun parse(rawText: String, baseProfile: Profile = Profile(), maxBands: Int = 32): EqImportResult {
        val clean = rawText.removePrefix("\uFEFF")
        val format = detectFormat(clean)
        return when (format) {
            EqPresetFormat.MONSTER_MUSIC -> parseMonsterJson(clean)
            EqPresetFormat.POWERAMP -> parsePowerampJson(clean, baseProfile, maxBands)
            EqPresetFormat.APO_AUTOEQ -> parseApo(clean, baseProfile, maxBands)
            EqPresetFormat.GRAPHIC_EQ, EqPresetFormat.WAVELET -> parseGraphicEq(clean, format, baseProfile, maxBands)
            EqPresetFormat.CSV -> parseCsv(clean, baseProfile, maxBands)
        }
    }

    private fun parseMonsterJson(text: String): EqImportResult {
        val profile = try {
            Profile.decode(text.trim())
        } catch (t: Throwable) {
            throw EqParseException(1, "Invalid MonsterMusic JSON: ${t.message}")
        }
        val suggested = computeSuggestedPreampDb(profile.bands, 48000)
        return EqImportResult(EqPresetFormat.MONSTER_MUSIC, profile, suggested)
    }

    private fun parsePowerampJson(text: String, base: Profile, maxBands: Int): EqImportResult {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw EqParseException(1, "Invalid Poweramp JSON object")
        }
        val preampMatch = Regex(""""preamp"\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(trimmed)
        val preamp = (preampMatch?.groupValues?.get(1)?.toFloatOrNull() ?: 0.0f).coerceIn(-15f, 15f)
        val bandsBlock = Regex(""""bands"\s*:\s*\[(.*)]""", RegexOption.DOT_MATCHES_ALL).find(trimmed)?.groupValues?.get(1)
            ?: throw EqParseException(1, "Missing 'bands' array in Poweramp preset")
        val objMatches = Regex("""\{([^}]*)}""").findAll(bandsBlock).toList()
        if (objMatches.isEmpty()) throw EqParseException(1, "Empty 'bands' array")

        val bands = mutableListOf<Band>()
        for ((idx, m) in objMatches.take(maxBands).withIndex()) {
            val body = m.groupValues[1]
            val hz = Regex(""""(?:frequency|freq)"\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 1000f
            val gain = Regex(""""gain"\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
            val q = Regex(""""q"\s*:\s*([+-]?\d+(?:\.\d+)?)""").find(body)?.groupValues?.get(1)?.toFloatOrNull() ?: 1.0f
            val typeStr = Regex(""""type"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: "PK"
            val enabledStr = Regex(""""enabled"\s*:\s*(true|false)""").find(body)?.groupValues?.get(1) ?: "true"
            val typeInt = mapFilterType(typeStr)
            validateBand(idx + 1, typeInt, hz, q, gain)
            bands += Band(typeInt, hz, q, gain, enabledStr.toBoolean())
        }
        val note = if (objMatches.size > maxBands) "Poweramp preset had ${objMatches.size} bands; capped to $maxBands" else null
        val outProfile = base.copy(enabled = true, bands = bands, pre = preamp)
        return EqImportResult(EqPresetFormat.POWERAMP, outProfile, computeSuggestedPreampDb(bands, 48000), approximationNote = note)
    }

    private fun parseApo(text: String, base: Profile, maxBands: Int): EqImportResult {
        var preamp = 0f
        val bands = mutableListOf<Band>()
        text.lines().forEachIndexed { idx, rawLine ->
            val lineNo = idx + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//") || line.startsWith(";")) return@forEachIndexed
            if (line.startsWith("Preamp:", ignoreCase = true)) {
                val m = APO_PREAMP_REGEX.matchEntire(line)
                    ?: throw EqParseException(lineNo, "Malformed Preamp line: $line")
                val v = m.groupValues[1].toFloatOrNull()
                    ?: throw EqParseException(lineNo, "Invalid Preamp value")
                if (v !in -24f..24f) throw EqParseException(lineNo, "Preamp out of range [-24, 24]: $v")
                preamp = v.coerceIn(-15f, 15f)
                return@forEachIndexed
            }
            if (line.startsWith("Filter", ignoreCase = true)) {
                val m = APO_FILTER_REGEX.matchEntire(line)
                    ?: throw EqParseException(lineNo, "Malformed APO Filter line: $line")
                val enabled = m.groupValues[1].equals("ON", ignoreCase = true)
                val typeInt = mapFilterType(m.groupValues[2])
                if (typeInt < 0) throw EqParseException(lineNo, "Unsupported filter type: ${m.groupValues[2]}")
                val hz = m.groupValues[3].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid frequency")
                val gain = if (m.groupValues[4].isNotEmpty()) m.groupValues[4].toFloat() else 0f
                val q = if (m.groupValues[5].isNotEmpty()) m.groupValues[5].toFloat() else 0.707f
                validateBand(lineNo, typeInt, hz, q, gain)
                if (bands.size >= maxBands) {
                    throw EqParseException(lineNo, "Exceeds maximum supported $maxBands PEQ bands")
                }
                bands += Band(typeInt, hz, q, gain, enabled)
                return@forEachIndexed
            }
            throw EqParseException(lineNo, "Unrecognized APO directive: $line")
        }
        if (bands.isEmpty()) throw EqParseException(1, "No filter bands found in APO preset")
        val outProfile = base.copy(enabled = true, bands = bands, pre = preamp)
        return EqImportResult(EqPresetFormat.APO_AUTOEQ, outProfile, computeSuggestedPreampDb(bands, 48000))
    }

    private fun parseGraphicEq(
        text: String,
        format: EqPresetFormat,
        base: Profile,
        maxBands: Int
    ): EqImportResult {
        val points = mutableListOf<Pair<Float, Float>>()
        text.lines().forEachIndexed { idx, rawLine ->
            val lineNo = idx + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val payload = if (line.startsWith("GraphicEQ:", ignoreCase = true)) {
                line.substringAfter(":").trim()
            } else line
            val entries = payload.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            for (entry in entries) {
                val parts = entry.split(Regex("""[\s,:]+""")).filter { it.isNotEmpty() }
                if (parts.size < 2) throw EqParseException(lineNo, "Invalid GraphicEQ pair: '$entry'")
                val hz = parts[0].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid frequency '${parts[0]}'")
                val db = parts[1].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid gain '${parts[1]}'")
                if (hz !in 10f..22000f) throw EqParseException(lineNo, "Frequency out of range [10, 22000]: $hz")
                if (db !in -24f..24f) throw EqParseException(lineNo, "Gain out of range [-24, 24]: $db")
                points += hz to db
            }
        }
        if (points.isEmpty()) throw EqParseException(1, "Empty GraphicEQ curve")
        val sorted = points.sortedBy { it.first }
        val (fitted, rmse, maxErr) = fitGraphicPointsToPeq(sorted, maxBands.coerceAtMost(20))
        val note = "Fitted ${sorted.size} GraphicEQ points into ${fitted.size} PEQ bands (RMSE=${"%.2f".format(rmse)} dB, Max=${"%.2f".format(maxErr)} dB)"
        val outProfile = base.copy(enabled = true, bands = fitted, pre = computeSuggestedPreampDb(fitted, 48000))
        return EqImportResult(
            format = format,
            profile = outProfile,
            suggestedPreampDb = outProfile.pre,
            fittingRmseDb = rmse,
            fittingMaxErrorDb = maxErr,
            approximationNote = note,
            rawGraphicPoints = sorted
        )
    }

    private fun parseCsv(text: String, base: Profile, maxBands: Int): EqImportResult {
        val bands = mutableListOf<Band>()
        text.lines().forEachIndexed { idx, rawLine ->
            val lineNo = idx + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed
            val cols = line.split(Regex("""[,;\t]""")).map { it.trim() }
            if (idx == 0 && cols.firstOrNull()?.lowercase()?.contains("freq") == true) return@forEachIndexed
            if (cols.size < 2) throw EqParseException(lineNo, "CSV row needs at least frequency and gain")
            val hz = cols[0].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid frequency '${cols[0]}'")
            val gain = cols[1].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid gain '${cols[1]}'")
            val q = if (cols.size >= 3 && cols[2].isNotEmpty()) {
                cols[2].toFloatOrNull() ?: throw EqParseException(lineNo, "Invalid Q '${cols[2]}'")
            } else 1.41f
            val typeInt = if (cols.size >= 4 && cols[3].isNotEmpty()) {
                val mapped = mapFilterType(cols[3])
                if (mapped < 0) throw EqParseException(lineNo, "Unknown filter type '${cols[3]}'")
                mapped
            } else 3
            val enabled = if (cols.size >= 5 && cols[4].isNotEmpty()) {
                when (cols[4].lowercase()) {
                    "1", "true", "on", "yes" -> true
                    "0", "false", "off", "no" -> false
                    else -> throw EqParseException(lineNo, "Invalid enabled flag '${cols[4]}'")
                }
            } else true
            validateBand(lineNo, typeInt, hz, q, gain)
            if (bands.size >= maxBands) throw EqParseException(lineNo, "Exceeds maximum supported $maxBands bands")
            bands += Band(typeInt, hz, q, gain, enabled)
        }
        if (bands.isEmpty()) throw EqParseException(1, "CSV contains no EQ bands")
        val outProfile = base.copy(enabled = true, bands = bands)
        return EqImportResult(EqPresetFormat.CSV, outProfile, computeSuggestedPreampDb(bands, 48000))
    }

    private fun mapFilterType(token: String): Int = when (token.trim().uppercase()) {
        "LP", "LPF", "LOWPASS" -> 0
        "HP", "HPF", "HIGHPASS" -> 1
        "BP", "BPF", "BANDPASS" -> 2
        "PK", "PEAK", "PEAKING" -> 3
        "NO", "NOTCH" -> 4
        "LS", "LSC", "LOWSHELF" -> 5
        "HS", "HSC", "HIGHSHELF" -> 6
        else -> -1
    }

    private fun validateBand(lineNo: Int, type: Int, hz: Float, q: Float, gain: Float) {
        if (type !in types.indices) throw EqParseException(lineNo, "Invalid filter type index $type")
        if (!hz.isFinite() || hz !in 10f..22000f) throw EqParseException(lineNo, "Frequency out of range [10, 22000]: $hz")
        if (!q.isFinite() || q !in 0.1f..30f) throw EqParseException(lineNo, "Q out of range [0.1, 30]: $q")
        if (!gain.isFinite() || gain !in -24f..24f) throw EqParseException(lineNo, "Gain out of range [-24, 24]: $gain")
    }

    /**
     * Fits dense GraphicEQ (freq, gain) points into N logarithmically-spaced peaking bands,
     * returning the fitted bands along with measured RMSE and max error against the original curve.
     */
    fun fitGraphicPointsToPeq(
        points: List<Pair<Float, Float>>,
        targetBands: Int
    ): Triple<List<Band>, Float, Float> {
        if (points.size <= targetBands) {
            val direct = points.map { (hz, db) -> Band(3, hz.coerceIn(10f, 22000f), 2.0f, db.coerceIn(-24f, 24f), true) }
            return Triple(direct, 0f, 0f)
        }
        val minHz = points.first().first.coerceAtLeast(20f)
        val maxHz = points.last().first.coerceAtMost(20000f)
        val count = targetBands.coerceIn(1, 32)
        val centers = FloatArray(count) { i ->
            val frac = if (count == 1) 0.5f else i.toFloat() / (count - 1)
            (minHz * (maxHz / minHz).toDouble().pow(frac.toDouble())).toFloat()
        }

        // Initial gain by log-frequency interpolation
        val gains = FloatArray(count) { i -> interpolateGain(points, centers[i]) }
        val qVal = (count / 6.0f).coerceIn(1.2f, 4.5f)

        // 4 coordinate-descent refinement passes against biquad response at sample points
        for (pass in 0 until 4) {
            for (b in 0 until count) {
                val cHz = centers[b]
                val targetDb = interpolateGain(points, cHz)
                val currentList = List(count) { k -> Band(3, centers[k], qVal, gains[k], true) }
                val actualDb = evaluateResponseDb(currentList, cHz, 48000)
                gains[b] = (gains[b] + (targetDb - actualDb) * 0.65f).coerceIn(-24f, 24f)
            }
        }

        val bands = List(count) { i -> Band(3, centers[i], qVal, gains[i], true) }
        var sqErr = 0.0
        var maxErr = 0f
        for ((hz, target) in points) {
            val pred = evaluateResponseDb(bands, hz, 48000)
            val err = abs(pred - target)
            sqErr += err * err
            if (err > maxErr) maxErr = err
        }
        val rmse = sqrt(sqErr / points.size).toFloat()
        return Triple(bands, rmse, maxErr)
    }

    private fun interpolateGain(sortedPoints: List<Pair<Float, Float>>, hz: Float): Float {
        if (hz <= sortedPoints.first().first) return sortedPoints.first().second
        if (hz >= sortedPoints.last().first) return sortedPoints.last().second
        for (i in 0 until sortedPoints.size - 1) {
            val (f0, g0) = sortedPoints[i]
            val (f1, g1) = sortedPoints[i + 1]
            if (hz in f0..f1) {
                val t = if (f1 > f0) (ln(hz) - ln(f0)) / (ln(f1) - ln(f0)) else 0f
                return g0 + (g1 - g0) * t
            }
        }
        return 0f
    }

    fun evaluateResponseDb(bands: List<Band>, hz: Float, sampleRate: Int): Float {
        var totalDb = 0.0
        val w = 2.0 * PI * hz.coerceAtLeast(10f) / sampleRate.coerceAtLeast(8000)
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)
        for (band in bands) {
            if (!band.on) continue
            if (band.type == 3 && abs(band.gain) < 0.01f) continue
            val maxSafe = sampleRate * 0.45f
            val fc = if (band.hz > maxSafe) {
                if (band.type in listOf(2, 3, 4)) continue else maxSafe
            } else band.hz.coerceAtLeast(10f)

            val gainAbs = 10.0.pow(band.gain / 40.0)
            val omega = 2.0 * PI * fc / sampleRate
            val sn = sin(omega)
            val cs = cos(omega)
            val q = band.q.coerceAtLeast(0.1f).toDouble()
            val alpha = sn / (2.0 * q)
            val beta = sqrt(gainAbs + gainAbs)

            var a0 = 1.0; var a1 = 0.0; var a2 = 0.0
            var b0 = 1.0; var b1 = 0.0; var b2 = 0.0
            when (band.type) {
                0 -> { b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = b0; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha }
                1 -> { b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = b0; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha }
                2 -> { b0 = alpha; b1 = 0.0; b2 = -alpha; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha }
                3 -> { b0 = 1 + alpha * gainAbs; b1 = -2 * cs; b2 = 1 - alpha * gainAbs; a0 = 1 + alpha / gainAbs; a1 = -2 * cs; a2 = 1 - alpha / gainAbs }
                4 -> { b0 = 1.0; b1 = -2 * cs; b2 = 1.0; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha }
                5 -> {
                    b0 = gainAbs * ((gainAbs + 1) - (gainAbs - 1) * cs + beta * sn)
                    b1 = 2 * gainAbs * ((gainAbs - 1) - (gainAbs + 1) * cs)
                    b2 = gainAbs * ((gainAbs + 1) - (gainAbs - 1) * cs - beta * sn)
                    a0 = (gainAbs + 1) + (gainAbs - 1) * cs + beta * sn
                    a1 = -2 * ((gainAbs - 1) + (gainAbs + 1) * cs)
                    a2 = (gainAbs + 1) + (gainAbs - 1) * cs - beta * sn
                }
                6 -> {
                    b0 = gainAbs * ((gainAbs + 1) + (gainAbs - 1) * cs + beta * sn)
                    b1 = -2 * gainAbs * ((gainAbs - 1) + (gainAbs + 1) * cs)
                    b2 = gainAbs * ((gainAbs + 1) + (gainAbs - 1) * cs - beta * sn)
                    a0 = (gainAbs + 1) - (gainAbs - 1) * cs + beta * sn
                    a1 = 2 * ((gainAbs - 1) - (gainAbs + 1) * cs)
                    a2 = (gainAbs + 1) - (gainAbs - 1) * cs - beta * sn
                }
            }
            val numRe = (b0 + b1 * cosW + b2 * cos2W) / a0
            val numIm = (-b1 * sinW - b2 * sin2W) / a0
            val denRe = 1.0 + (a1 * cosW + a2 * cos2W) / a0
            val denIm = (-a1 * sinW - a2 * sin2W) / a0
            val magSq = (numRe * numRe + numIm * numIm) / max(1e-12, denRe * denRe + denIm * denIm)
            totalDb += 10.0 * log10(max(1e-12, magSq))
        }
        return totalDb.toFloat()
    }

    fun computeSuggestedPreampDb(bands: List<Band>, sampleRate: Int): Float {
        var peakDb = 0f
        for (i in 0..64) {
            val hz = (20.0 * (20000.0 / 20.0).pow(i / 64.0)).toFloat()
            val db = evaluateResponseDb(bands, hz, sampleRate)
            if (db > peakDb) peakDb = db
        }
        return if (peakDb > 0.1f) (-peakDb).coerceIn(-15f, 0f) else 0f
    }

    fun exportToApo(profile: Profile): String = buildString {
        appendLine("Preamp: ${"%.2f".format(profile.pre)} dB")
        profile.bands.forEachIndexed { idx, b ->
            val state = if (b.on) "ON" else "OFF"
            val typeStr = types.getOrElse(b.type) { "PK" }
            appendLine("Filter ${idx + 1}: $state $typeStr Fc ${"%.1f".format(b.hz)} Hz Gain ${"%.2f".format(b.gain)} dB Q ${"%.2f".format(b.q)}")
        }
    }

    fun exportToCsv(profile: Profile): String = buildString {
        appendLine("frequency,gain,q,type,enabled")
        profile.bands.forEach { b ->
            val typeStr = types.getOrElse(b.type) { "PK" }
            appendLine("${b.hz},${b.gain},${b.q},$typeStr,${b.on}")
        }
    }

    fun exportToGraphicEq(profile: Profile): String {
        val freqs = listOf(25, 31, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000)
        val pairs = freqs.joinToString("; ") { f ->
            "$f ${"%.2f".format(evaluateResponseDb(profile.bands, f.toFloat(), 48000))}"
        }
        return "GraphicEQ: $pairs"
    }
}
