package com.ztftrue.music.play

/** One software retry per media transition. Read by the codec thread. */
internal class DecoderRetry {
    @Volatile private var retryMime: String? = null

    fun reset() { retryMime = null }

    fun skipPlatform(mime: String?, secure: Boolean) =
        !secure && mime != null && mime == retryMime

    fun begin(mime: String, index: Int, position: Long, play: Boolean): Resume? {
        if (retryMime != null || index < 0 || !mime.startsWith("audio/")) return null
        retryMime = mime
        return Resume(index, position.coerceAtLeast(0), play)
    }

    data class Resume(val index: Int, val position: Long, val play: Boolean)
}
