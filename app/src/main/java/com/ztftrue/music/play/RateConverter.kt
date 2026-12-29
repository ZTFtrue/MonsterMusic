package com.ztftrue.music.play

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

// Streaming polyphase Blackman-windowed sinc. Integer phase avoids drift across
// short buffers. Wait for right-hand samples and pad only at the actual EOS.
internal class RateConverter(val from: Int, val to: Int, val channels: Int, val mix: Int) {
    companion object {
        private var nativeLoaded = false

        init {
            nativeLoaded = try {
                System.loadLibrary("monster_audio")
                true
            } catch (_: Throwable) {
                false
            }
        }

        @JvmStatic
        external fun nativeIsNeonAvailable(): Boolean
    }

    private external fun nativeCreate(fromRate: Int, toRate: Int, channels: Int, mixMode: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeReset(handle: Long)
    private external fun nativeSetSimdEnabled(handle: Long, enabled: Boolean)
    private external fun nativeMaxOutputFrames(handle: Long, inFrames: Int, flush: Boolean): Int
    private external fun nativeProcessDirect(
        handle: Long,
        inBuf: ByteBuffer?,
        inByteOffset: Int,
        inFrames: Int,
        isFloat: Boolean,
        outBuf: ByteBuffer,
        outCapacityFrames: Int,
        flush: Boolean
    ): Int

    val outChannels = if (mix != 0 && channels in listOf(6,8)) 2 else channels
    private var nativeHandle: Long = if (nativeLoaded) nativeCreate(from, to, channels, mix) else 0L
    private var directScratch = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private val useKotlinFallback: Boolean get() = nativeHandle == 0L

    private val cutoff = if (useKotlinFallback) .94 * min(1.0,to.toDouble()/from) else 1.0
    private val radius = if (!useKotlinFallback || from == to) 0 else ceil(48/cutoff).toInt()
    private val taps = radius*2+1
    private val kernels = Array(if (!useKotlinFallback || radius == 0) 0 else 1024) { phase ->
        val row = FloatArray(taps) { i ->
            val x = i-radius-phase/1024.0
            val t = PI*x/radius
            val win = .42 + .5*cos(t) + .08*cos(2*t)
            (if (x == 0.0) cutoff else sin(PI*x*cutoff)/(PI*x)*win).toFloat()
        }
        val sum = row.sum()
        for (i in row.indices) row[i] /= sum
        row
    }
    private val history = FloatArray(if (useKotlinFallback) 2*taps*outChannels else 0)
    private var seen = 0L
    private var phase = 0L
    private var buffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    fun reset() {
        if (nativeHandle != 0L) {
            nativeReset(nativeHandle)
            return
        }
        seen = 0
        phase = 0
        history.fill(0f)
    }
    fun release() {
        if (nativeHandle != 0L) {
            nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
    }
    fun setSimdEnabled(enabled: Boolean) {
        if (nativeHandle != 0L) {
            nativeSetSimdEnabled(nativeHandle, enabled)
        }
    }
    fun isNativeActive(): Boolean = nativeHandle != 0L
    fun process(src: ByteBuffer?, floating: Boolean): ByteBuffer {
        if (nativeHandle != 0L) {
            val width = if (floating) 4 else 2
            val n = (src?.remaining() ?: 0) / (channels * width)
            val flush = (src == null)
            val maxFrames = nativeMaxOutputFrames(nativeHandle, n, flush).coerceAtLeast(1)
            val neededBytes = maxFrames * outChannels * 4
            if (buffer.capacity() < neededBytes) {
                buffer = ByteBuffer.allocateDirect(neededBytes + 4096).order(ByteOrder.nativeOrder())
            }
            buffer.clear()
            val directIn = if (src == null || n == 0) {
                null
            } else if (src.isDirect) {
                src
            } else {
                val inBytes = n * channels * width
                if (directScratch.capacity() < inBytes) {
                    directScratch = ByteBuffer.allocateDirect(inBytes + 4096).order(ByteOrder.nativeOrder())
                }
                directScratch.clear()
                val oldLimit = src.limit()
                val oldPos = src.position()
                src.limit(oldPos + inBytes)
                directScratch.put(src)
                src.limit(oldLimit)
                directScratch.flip()
                directScratch
            }
            val inOffset = if (directIn === src && src != null) src.position() else 0
            val outFrames = nativeProcessDirect(
                nativeHandle,
                directIn,
                inOffset,
                n,
                floating,
                buffer,
                maxFrames,
                flush
            )
            if (directIn === src && src != null) {
                src.position(src.position() + n * channels * width)
            }
            buffer.limit(outFrames * outChannels * 4)
            return buffer
        }
        val width = if (floating) 4 else 2
        val n = (src?.remaining() ?: 0)/(channels*width)
        val stop = if (src == null) seen else (seen+n-radius).coerceAtLeast(0)
        val size = ((stop*to-phase+from-1)/from).coerceAtLeast(0).toInt()*outChannels*4
        if (buffer.capacity() < size) buffer = ByteBuffer.allocateDirect(size+4096).order(ByteOrder.nativeOrder())
        buffer.clear()
        val end = seen+n
        val limit = if (src == null) end+radius else end
        while (seen < limit) {
            val base = (seen % taps).toInt()*outChannels
            for (ch in 0 until outChannels) {
                var v = if (src == null) 0f else sample(src,ch,width)
                if (src != null && channels != outChannels) {
                    // Standard FL FR FC LFE BL BR [SL SR]. Omit LFE.
                    val center = if (mix == 2) 1f else .70710677f
                    val surrounds = if (channels == 8) (sample(src,4+ch,width)+sample(src,6+ch,width))*.5f
                        else sample(src,4+ch,width)*.70710677f
                    v = (v + center*sample(src,2,width) + surrounds) /
                        (1f + center + if (channels == 8) 1f else .70710677f)
                }
                history[base+ch] = v
                history[base+ch+taps*outChannels] = v
            }
            if (src != null) src.position(src.position()+channels*width)
            seen++
            while (phase / to < seen-radius) {
                val start = (seen % taps).toInt()*outChannels
                if (radius == 0) {
                    for (ch in 0 until outChannels) buffer.putFloat(history[start+ch])
                } else {
                    val row = kernels[((phase%to)*1024/to).toInt()]
                    for (ch in 0 until outChannels) {
                        var sum = 0.0
                        var idx = start+ch
                        for (weight in row) {
                            sum += history[idx]*weight
                            idx += outChannels
                        }
                        buffer.putFloat(sum.toFloat())
                    }
                }
                phase += from
            }
        }
        buffer.flip()
        return buffer
    }
    private fun sample(b: ByteBuffer,ch: Int,width: Int): Float {
        val i = b.position()+ch*width
        val v = if (width == 4) b.getFloat(i) else b.getShort(i)/32768f
        return if (v.isFinite()) v else 0f
    }
}
