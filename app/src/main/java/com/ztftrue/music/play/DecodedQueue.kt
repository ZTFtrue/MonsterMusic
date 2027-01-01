package com.ztftrue.music.play

import java.nio.ByteBuffer
import java.nio.ByteOrder

// Compute once per active sink configuration, never per decoded block.
internal fun supportsSplitPcm(
    sampleRate: Int, channels: Int, bytesPerFrame: Int,
    direct: Boolean, mixing: Boolean, resampling: Boolean
) = !direct && !mixing && !resampling && sampleRate in 44100..96000 &&
    channels == 2 && bytesPerFrame in 4..8

/** Playback-thread FIFO. A codec buffer can be released as soon as it is copied.
 * The front block stays owned here until every processed byte has been accepted. */
internal class DecodedQueue {
    private val blocks = arrayOfNulls<ByteBuffer>(64)
    private val times = LongArray(blocks.size)
    private var read = 0
    private var count = 0
    var bytes = 0
        private set
    val empty get() = count == 0
    val front get() = checkNotNull(blocks[read])
    val timeUs get() = times[read]

    fun offer(source: ByteBuffer, timeUs: Long, limit: Int): Boolean {
        val size = source.remaining()
        if (size == 0 || count == blocks.size || size > limit - bytes) return false
        val index = (read + count) % blocks.size
        val block = blocks[index]?.takeIf { it.capacity() >= size }
            ?: ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder()).also { blocks[index] = it }
        block.clear()
        block.put(source)
        block.flip()
        times[index] = timeUs
        count++
        bytes += size
        return true
    }

    fun pop() {
        bytes -= front.limit()
        read = (read + 1) % blocks.size
        count--
    }

    fun reset() {
        blocks.fill(null)
        read = 0
        count = 0
        bytes = 0
    }
}

// On a partial AudioTrack write the device queue is full. Budget from that
// instant, including subsequent codec work. Late callbacks increase the reserve.
internal class RefillClock {
    private var deadline = 0L
    private var reserve = 25_000L

    private var lastFrame = -1L
    private var lastTime = 0L
    private var earliest = Long.MAX_VALUE
    private var latest = Long.MIN_VALUE
    private var observations = 0

    // At backpressure, the change in accepted PCM between two full writes
    // measures the mixer consumption, without polling AudioTrack. Only lock to
    // a 40 ms mixer after observing both its cadence and enough of its phase.
    fun observeFull(nowUs: Long, frame: Long, rate: Int) {
        val delta = frame - lastFrame
        val elapsed = nowUs - lastTime
        val tick = rate / 25
        val phase = nowUs - frame * 1_000_000L / rate
        if (lastFrame < 0 || elapsed !in 30_000L..88_000L ||
            (delta != tick.toLong() && delta != 2L * tick) ||
            phase < latest - 41_000L || phase > earliest + 41_000L) {
            earliest = phase
            latest = phase
            observations = 0
        } else {
            earliest = minOf(earliest, phase)
            latest = maxOf(latest, phase)
            observations++
        }
        lastTime = nowUs
        lastFrame = frame
        if (observations < 6 || latest - earliest < 30_000L || reserve > 25_000L) return

        // Refill between pulls. With two full pulls buffered, keep the third
        // pull clear even at the uncertainty bound of the phase estimate.
        val next = 92_000L - (phase - earliest)
        deadline = nowUs + if (next > 82_000L) next - 40_000L else next
    }

    fun retry(startUs: Long, advanced: Boolean, completedUs: Long = startUs) {
        if (!advanced && deadline != 0L) {
            // Keep an outstanding deadline. If already due, retry within half
            // a 40 ms mixer period without spinning on a paused/full sink.
            if (startUs >= deadline) deadline = startUs + 20_000L
            return
        }
        onRender(startUs)
        // Only successful writes establish a new full-buffer timestamp.
        blocked(completedUs)
    }

    fun drained() {
        deadline = 0L
    }

    fun onRender(nowUs: Long) {
        if (deadline == 0L || nowUs < deadline) return
        val late = nowUs - deadline
        reserve = if (late > 4_000L) minOf(45_000L, reserve + late)
                  else maxOf(24_000L, reserve - 1_000L)
        deadline = 0L
    }

    fun blocked(nowUs: Long) {
        deadline = nowUs + SPLIT_OUTPUT_MS * 1000L - reserve
    }

    fun delayUs(nowUs: Long) = maxOf(0L, deadline - nowUs)

    fun reset() {
        lastFrame = -1L
        deadline = 0L
        reserve = 25_000L
    }
}
