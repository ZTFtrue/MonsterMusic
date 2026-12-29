package com.ztftrue.music.play

import java.nio.ByteBuffer

enum class OutputBackendMode(val id: Int) {
    AUTO(0),
    AUDIOTRACK(1),
    AAUDIO(2),
    USB_UAC(3)
}

internal class NativeAudioBackend {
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
    }

    private external fun nativeCreate(sampleRate: Int, channels: Int, lowLatency: Boolean, ringFrames: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStart(handle: Long): Int
    private external fun nativePause(handle: Long): Int
    private external fun nativeFlush(handle: Long): Int
    private external fun nativeWriteDirectFloat(handle: Long, buf: ByteBuffer, byteOffset: Int, frames: Int): Int
    private external fun nativeGetSampleRate(handle: Long): Int
    private external fun nativeGetBufferSizeFrames(handle: Long): Int
    private external fun nativeGetXrunCount(handle: Long): Long
    private external fun nativeGetLatencyMs(handle: Long): Double
    private external fun nativeHasError(handle: Long): Boolean

    private var handle: Long = 0L
    var channels: Int = 2
        private set

    fun open(sampleRate: Int, channels: Int, lowLatency: Boolean = false, ringFrames: Int = 32768): Boolean {
        close()
        if (!nativeLoaded) return false
        this.channels = channels
        handle = nativeCreate(sampleRate, channels, lowLatency, ringFrames)
        if (handle == 0L) return false
        if (nativeStart(handle) != 0) {
            close()
            return false
        }
        return true
    }

    fun writeFloat(buf: ByteBuffer): Int {
        if (handle == 0L || !buf.isDirect || !buf.hasRemaining()) return 0
        val frames = buf.remaining() / (channels * 4)
        if (frames <= 0) return 0
        val written = nativeWriteDirectFloat(handle, buf, buf.position(), frames)
        if (written > 0) {
            buf.position(buf.position() + written * channels * 4)
        }
        return written
    }

    fun pause(): Boolean = handle != 0L && nativePause(handle) == 0
    fun start(): Boolean = handle != 0L && nativeStart(handle) == 0
    fun flush(): Boolean = handle != 0L && nativeFlush(handle) == 0
    fun sampleRate(): Int = if (handle != 0L) nativeGetSampleRate(handle) else 0
    fun bufferSizeFrames(): Int = if (handle != 0L) nativeGetBufferSizeFrames(handle) else 0
    fun xrunCount(): Long = if (handle != 0L) nativeGetXrunCount(handle) else 0L
    fun latencyMs(): Double = if (handle != 0L) nativeGetLatencyMs(handle) else -1.0
    fun hasError(): Boolean = handle == 0L || nativeHasError(handle)

    fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }
}
