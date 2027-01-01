package com.ztftrue.music.play


import android.media.AudioTrack

/** Bounded spectrum history indexed by output frames, independent of decoder bursts. */
internal class SpectrumHistory {
    private val frames = LongArray(128)
    private val bands = Array(frames.size) { FloatArray(32) }
    private var count = 0
    private var next = 0

    fun reset() { count = 0; next = 0 }

    fun push(frame: Long, data: FloatArray) {
        frames[next] = frame
        data.copyInto(bands[next])
        next = (next + 1) % frames.size
        if (count < frames.size) count++
    }

    fun read(frame: Long, rate: Int, dest: FloatArray): Boolean {
        var i = next
        repeat(count) {
            val newer = i
            i = (i + frames.size - 1) % frames.size
            val age = frame - frames[i]
            if (age >= 0) {
                if (age > rate / 4) return false
                val span = frames[newer] - frames[i]
                val fraction = if (it == 0 || span !in 1L..(rate / 10).toLong()) 0f else age.toFloat() / span
                for (j in 0 until minOf(32, dest.size)) {
                    val a = bands[i][j]
                    dest[j] = a + (bands[newer][j] - a) * fraction
                }
                return true
            }
        }
        return false
    }
}

object AudioDataRepository {
    private val history = SpectrumHistory()
    @Volatile private var output: AudioTrack? = null
    private var origin = 0L
    private var lastHead = 0L
    private var wraps = 0L

    internal fun attach(track: AudioTrack?, firstFrame: Long) = synchronized(dataLock) {
        origin = firstFrame
        lastHead = 0
        wraps = 0
        output = track
        if (track == null) history.reset()
    }

    internal fun enqueue(frame: Long, data: FloatArray) = synchronized(dataLock) {
        history.push(frame, data)
    }

    private val dataLock = Any()
    private val latestFftData = FloatArray(32)
    @Volatile
    private var dataTimestampNs = 0L

    fun postVisualizationData(data: FloatArray) {
        synchronized(dataLock) {
            val len = minOf(data.size, latestFftData.size)
            System.arraycopy(data, 0, latestFftData, 0, len)
            dataTimestampNs = System.nanoTime()
        }

    }

    /**
     * 将最新的 FFT 频段数据复制到调用方提供的 [destination] 数组中，
     * 避免在渲染循环中产生任何堆对象分配和装箱开销（Zero-allocation）。
     * @return 如果成功复制了有效音频数据则返回 true，否则返回 false
     */
    fun getLatestVisualizationData(destination: FloatArray): Boolean {
        val track = output
        if (track != null) {
            destination.fill(0f)
            try {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) return false
                val head = track.playbackHeadPosition.toLong() and 0xffffffffL
                val rate = track.sampleRate
                synchronized(dataLock) {
                    if (track !== output) return false
                    if (lastHead - head > 0x80000000L) wraps += 1L shl 32
                    lastHead = head
                    return history.read(origin + wraps + head, rate, destination)
                }
            } catch (_: IllegalStateException) {
                return false
            }
        }
        synchronized(dataLock) {
            if (dataTimestampNs == 0L) {
                destination.fill(0f)
                return false
            }
            val nowNs = System.nanoTime()
            // If data is older than 250ms (silence, pause, or track transition), treat as stale
            if (nowNs - dataTimestampNs > 250_000_000L) {
                destination.fill(0f)
                return false
            }
            val len = minOf(destination.size, latestFftData.size)
            System.arraycopy(latestFftData, 0, destination, 0, len)
            return true
        }
    }

    /**
     * 清理缓存的可视化数据（如播放停止或重置时调用）。
     */
    fun clearVisualizationData() {
        synchronized(dataLock) {
            history.reset()
            latestFftData.fill(0f)
            dataTimestampNs = 0L
        }
    }
}