package com.ztftrue.music.play

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Test

class SharedAudioMixerTest {
    @Test fun irregularBlocksAndFlush() {
        val mixer = SharedAudioMixer(2,257)
        fun pcm(n: Int, x: Float) = ByteBuffer.allocate(n*8).order(ByteOrder.nativeOrder()).apply {
            repeat(n) { putFloat(x); putFloat(-x) }
            flip()
        }
        repeat(100) { round ->
            mixer.push(pcm(10,1f))
            mixer.reset()
            mixer.start(0f)
            val output = mutableListOf<Float>()
            fun read(buf: ByteBuffer) {
                while (buf.hasRemaining()) {
                    val left = buf.float
                    check(buf.float == -left)
                    output.add(left)
                }
            }
            read(mixer.push(pcm(600,.25f)))
            mixer.boundary(-6.0206f)
            read(mixer.push(pcm(round+1,-1f)))
            read(mixer.push(pcm(599-round,-1f)))
            read(mixer.drain())
            check(output.size == 943 && mixer.takeSkip()==257 && mixer.takeSkip()==0)
            output.forEachIndexed { i,x ->
                val w = ((i-343)/256f).coerceIn(0f,1f)
                check(abs(x-(.25f-.75f*w)) < 1e-6f)
            }
        }
    }
}
