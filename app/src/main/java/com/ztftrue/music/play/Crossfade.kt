package com.ztftrue.music.play

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

// A single renderer feeds both sides. Retain a bounded tail until the first
// frame of the next stream, mix it once, then run the common DSP and limiter.
internal class SharedAudioMixer(private val channels: Int, private val frames: Int) {
    private val ring = FloatArray(channels*frames)
    private var head = 0
    private var held = 0
    private var overlap = 0
    private var progress = 0
    private var buffer = ByteBuffer.allocateDirect(0)
    private var gain = 1f
    var skipped = 0
        private set
    val pending get() = held > 0

    fun start(db: Float) {
        gain = 10f.pow((if (db.isFinite()) db.coerceIn(-24f,15f) else 0f)/20f)
    }

    fun boundary(db: Float) {
        overlap = held
        progress = 0
        start(db)
    }

    fun reset() {
        head = 0
        held = 0
        overlap = 0
        progress = 0
        skipped = 0
    }

    private fun output(bytes: Int) {
        if (buffer.capacity() < bytes) buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        buffer.clear()
    }

    fun push(src: ByteBuffer): ByteBuffer {
        output(src.remaining())
        while (src.remaining() >= channels*4) {
            val fading = progress < overlap
            val full = held == frames
            val w = if (fading) progress.toFloat()/(overlap-1).coerceAtLeast(1) else 0f
            val tail = (head+held)%frames
            for (c in 0 until channels) {
                val sample = src.float
                val x = if (sample.isFinite()) sample*gain else 0f
                if (fading) buffer.putFloat(ring[head*channels+c]*(1-w)+x*w)
                else {
                    if (full) buffer.putFloat(ring[head*channels+c])
                    ring[tail*channels+c] = x
                }
            }
            if (fading || full) head = (head+1)%frames
            if (fading) {
                held--
                if (++progress == overlap) skipped = overlap
            } else if (!full) held++
        }
        buffer.flip()
        return buffer
    }

    fun takeSkip(): Int = skipped.also { skipped = 0 }

    fun drain(): ByteBuffer {
        val count = minOf(held,4096)
        output(count*channels*4)
        repeat(count) {
            for (c in 0 until channels) buffer.putFloat(ring[head*channels+c])
            head = (head+1)%frames
            held--
        }
        buffer.flip()
        return buffer
    }
}
