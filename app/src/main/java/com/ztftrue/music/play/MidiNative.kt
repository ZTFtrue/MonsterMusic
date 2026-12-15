package com.ztftrue.music.play

object MidiNative {
    const val SAMPLE_RATE = 44100
    const val CHANNELS = 2

    init {
        try {
            System.loadLibrary("monster_audio")
        } catch (_: UnsatisfiedLinkError) {
        }
    }

    external fun nativeCreate(midiBytes: ByteArray, sf2Path: String?): Long
    external fun nativeGetTotalFrames(handle: Long): Long
    external fun nativeSeek(handle: Long, targetFrame: Long)
    external fun nativeRender(handle: Long, outBuffer: ByteArray, numFrames: Int): Int
    external fun nativeReloadSf2(handle: Long, sf2Path: String?): Boolean
    external fun nativeDestroy(handle: Long)
}
