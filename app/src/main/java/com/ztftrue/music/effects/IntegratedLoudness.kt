package com.ztftrue.music.effects

import java.nio.ByteBuffer
import kotlin.math.*

// BS.1770 K-weighting, 400 ms momentary, 3 s short-term, gated integrated LUFS, LRA (EBU Tech 3342),
// sample peak & 4x oversampled True Peak. Bounded 0.01 LU histogram bins prevent unbounded memory growth.
internal class IntegratedLoudness(private val rate: Int, private val channels: Int) {
    private class Section(rate: Int, shelf: Boolean) {
        private val k = tan(PI * (if (shelf) 1681.974450955533 else 38.13547087602444) / rate)
        private val q = if (shelf) .7071752369554196 else .5003270373238773
        private val d = 1 + k / q + k * k
        private val h = 10.0.pow(3.999843853973347 / 20)
        private val b = h.pow(.4996667741545416)
        private val b0 = if (shelf) (h + b * k / q + k * k) / d else 1.0
        private val b1 = if (shelf) 2 * (k * k - h) / d else -2.0
        private val b2 = if (shelf) (h - b * k / q + k * k) / d else 1.0
        private val a1 = 2 * (k * k - 1) / d
        private val a2 = (1 - k / q + k * k) / d
        private var x = 0.0
        private var y = 0.0
        fun run(v: Double): Double {
            val z = b0 * v + x
            x = b1 * v - a1 * z + y
            y = b2 * v - a2 * z
            return z
        }
        fun reset() {
            x = 0.0
            y = 0.0
        }
    }

    private val shelf = Array(channels) { Section(rate, true) }
    private val high = Array(channels) { Section(rate, false) }
    private val hop = (rate / 10).coerceAtLeast(1)

    // 400 ms momentary ring (4 x 100ms) & 3 s short-term ring (30 x 100ms)
    private val ring = DoubleArray(4)
    private val shortRing = DoubleArray(30)
    private val energy = DoubleArray(10001)
    private val counts = IntArray(energy.size)
    private val stEnergy = DoubleArray(10001)
    private val stCounts = IntArray(stEnergy.size)

    // 4-sample history per channel for 4x cubic Catmull-Rom True Peak reconstruction
    private val tpHist = Array(channels) { DoubleArray(4) }

    private var sum = 0.0
    private var samples = 0
    private var blocks = 0
    private var total = 0.0
    private var accepted = 0
    private var stTotal = 0.0
    private var stAccepted = 0

    @Volatile var lufs = Double.NEGATIVE_INFINITY
        private set
    @Volatile var momentaryLufs = Double.NEGATIVE_INFINITY
        private set
    @Volatile var shortTermLufs = Double.NEGATIVE_INFINITY
        private set
    @Volatile var lra = 0.0
        private set
    @Volatile var samplePeakLinear = 0.0
        private set
    @Volatile var truePeakLinear = 0.0
        private set

    val samplePeakDb: Double
        get() = if (samplePeakLinear > 1e-12) 20.0 * log10(samplePeakLinear) else Double.NEGATIVE_INFINITY
    val truePeakDb: Double
        get() = if (truePeakLinear > 1e-12) 20.0 * log10(truePeakLinear) else Double.NEGATIVE_INFINITY

    private fun loudness(power: Double) = if (power > 1e-15) -.691 + 10 * log10(power) else Double.NEGATIVE_INFINITY

    fun reset() {
        shelf.forEach { it.reset() }
        high.forEach { it.reset() }
        tpHist.forEach { it.fill(0.0) }
        ring.fill(0.0)
        shortRing.fill(0.0)
        energy.fill(0.0)
        counts.fill(0)
        stEnergy.fill(0.0)
        stCounts.fill(0)
        sum = 0.0
        samples = 0
        blocks = 0
        total = 0.0
        accepted = 0
        stTotal = 0.0
        stAccepted = 0
        lufs = Double.NEGATIVE_INFINITY
        momentaryLufs = Double.NEGATIVE_INFINITY
        shortTermLufs = Double.NEGATIVE_INFINITY
        lra = 0.0
        samplePeakLinear = 0.0
        truePeakLinear = 0.0
    }

    fun feed(data: ByteBuffer, floating: Boolean) {
        var pos = data.position()
        val width = if (floating) 4 else 2
        while (pos + channels * width <= data.limit()) {
            for (ch in 0 until channels) {
                val raw = if (floating) data.getFloat(pos).toDouble() else data.getShort(pos) / 32768.0
                pos += width
                val v = if (raw.isFinite()) raw else 0.0

                val absV = abs(v)
                if (absV > samplePeakLinear) samplePeakLinear = absV
                if (absV > truePeakLinear) truePeakLinear = absV

                val h = tpHist[ch]
                h[0] = h[1]; h[1] = h[2]; h[2] = h[3]; h[3] = v
                // 4x oversampled Catmull-Rom cubic interpolation between h[1] and h[2]
                for (step in 1..3) {
                    val t = step * 0.25
                    val t2 = t * t
                    val t3 = t2 * t
                    val interp = 0.5 * (
                        (2.0 * h[1]) +
                        (-h[0] + h[2]) * t +
                        (2.0 * h[0] - 5.0 * h[1] + 4.0 * h[2] - h[3]) * t2 +
                        (-h[0] + 3.0 * h[1] - 3.0 * h[2] + h[3]) * t3
                    )
                    val absTp = abs(interp)
                    if (absTp > truePeakLinear) truePeakLinear = absTp
                }

                if (channels >= 6 && ch == 3) continue // Exclude LFE per BS.1770
                val z = high[ch].run(shelf[ch].run(v))
                sum += z * z * if (ch >= (if (channels >= 6) 4 else 3)) 1.41 else 1.0
            }
            if (++samples < hop) continue
            val hopPower = sum / hop
            ring[blocks % 4] = hopPower
            shortRing[blocks % 30] = hopPower
            blocks++
            samples = 0
            sum = 0.0

            if (blocks >= 4) {
                val power = ring.sum() / 4
                val level = loudness(power)
                momentaryLufs = level
                if (level >= -70.0) {
                    val bin = ((level + 70.0) * 100.0).toInt().coerceIn(0, energy.lastIndex)
                    energy[bin] += power
                    counts[bin]++
                    total += power
                    val first = ((loudness(total / ++accepted) + 60.0) * 100.0).roundToInt().coerceIn(0, energy.lastIndex)
                    var kept = 0
                    var gated = 0.0
                    for (i in first..energy.lastIndex) {
                        gated += energy[i]
                        kept += counts[i]
                    }
                    if (kept > 0) lufs = loudness(gated / kept)
                }
            }

            if (blocks >= 30) {
                val stPower = shortRing.sum() / 30
                val stLevel = loudness(stPower)
                shortTermLufs = stLevel
                if (stLevel >= -70.0) {
                    val bin = ((stLevel + 70.0) * 100.0).toInt().coerceIn(0, stEnergy.lastIndex)
                    stEnergy[bin] += stPower
                    stCounts[bin]++
                    stTotal += stPower
                    stAccepted++
                    val stMean = loudness(stTotal / stAccepted)
                    val first = ((stMean + 50.0) * 100.0).roundToInt().coerceIn(0, stEnergy.lastIndex) // -20 LU relative gate
                    var kept = 0
                    for (i in first..stCounts.lastIndex) kept += stCounts[i]
                    if (kept >= 2) {
                        val p10Idx = (kept * 0.10).toInt().coerceAtLeast(0)
                        val p95Idx = (kept * 0.95).toInt().coerceAtMost(kept - 1)
                        var acc = 0
                        var p10 = -70.0
                        var p95 = -70.0
                        var found10 = false
                        for (i in first..stCounts.lastIndex) {
                            val c = stCounts[i]
                            if (c == 0) continue
                            if (!found10 && acc + c > p10Idx) {
                                p10 = (i / 100.0) - 70.0
                                found10 = true
                            }
                            if (acc + c > p95Idx) {
                                p95 = (i / 100.0) - 70.0
                                break
                            }
                            acc += c
                        }
                        lra = (p95 - p10).coerceAtLeast(0.0)
                    }
                }
            }
        }
    }
}
