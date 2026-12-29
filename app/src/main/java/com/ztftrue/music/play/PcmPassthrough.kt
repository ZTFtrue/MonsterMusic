package com.ztftrue.music.play

import androidx.media3.common.C
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object PcmPassthrough {
    fun isRawIntegerPcm(encoding: Int): Boolean {
        return encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_24BIT ||
            encoding == C.ENCODING_PCM_32BIT
    }

    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }

    fun passthroughCopy(
        src: ByteBuffer,
        encoding: Int,
        channels: Int,
        reusableDst: ByteBuffer? = null
    ): ByteBuffer {
        val bps = bytesPerSample(encoding)
        val frameBytes = bps * channels
        if (frameBytes <= 0 || src.remaining() < frameBytes) {
            return ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)
        }
        val completeBytes = (src.remaining() / frameBytes) * frameBytes
        val dst = if (reusableDst != null && reusableDst.capacity() >= completeBytes) {
            reusableDst
        } else {
            ByteBuffer.allocateDirect(completeBytes).order(ByteOrder.LITTLE_ENDIAN)
        }
        dst.clear()
        val oldLimit = src.limit()
        src.limit(src.position() + completeBytes)
        dst.put(src)
        src.limit(oldLimit)
        dst.flip()
        return dst
    }

    fun unpackSampleToInt32(buf: ByteBuffer, offset: Int, encoding: Int): Int {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val lo = buf.get(offset).toInt() and 0xFF
                val hi = buf.get(offset + 1).toInt()
                (hi shl 8) or lo
            }
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get(offset).toInt() and 0xFF
                val b1 = buf.get(offset + 1).toInt() and 0xFF
                val b2 = buf.get(offset + 2).toInt() // signed high byte for sign extension
                (b2 shl 16) or (b1 shl 8) or b0
            }
            C.ENCODING_PCM_32BIT -> {
                val b0 = buf.get(offset).toInt() and 0xFF
                val b1 = buf.get(offset + 1).toInt() and 0xFF
                val b2 = buf.get(offset + 2).toInt() and 0xFF
                val b3 = buf.get(offset + 3).toInt()
                (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
            }
            else -> 0
        }
    }

    fun packInt32ToBuffer(buf: ByteBuffer, sample: Int, encoding: Int) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                buf.put((sample and 0xFF).toByte())
                buf.put(((sample ushr 8) and 0xFF).toByte())
            }
            C.ENCODING_PCM_24BIT -> {
                buf.put((sample and 0xFF).toByte())
                buf.put(((sample ushr 8) and 0xFF).toByte())
                buf.put(((sample ushr 16) and 0xFF).toByte())
            }
            C.ENCODING_PCM_32BIT -> {
                buf.put((sample and 0xFF).toByte())
                buf.put(((sample ushr 8) and 0xFF).toByte())
                buf.put(((sample ushr 16) and 0xFF).toByte())
                buf.put(((sample ushr 24) and 0xFF).toByte())
            }
        }
    }
}
