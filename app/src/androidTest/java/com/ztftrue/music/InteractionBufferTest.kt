package com.ztftrue.music

import android.media.AudioFormat
import android.media.AudioTrack
import androidx.test.filters.SdkSuppress
import com.ztftrue.music.play.InteractionBuffer
import com.ztftrue.music.play.requiresStandardOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test

@SdkSuppress(minSdkVersion = 31)
class InteractionBufferTest {
    @Test fun localQueueRestoresAfterBurstAndUnderrun() = runBlocking(Dispatchers.Main) {
        val output = AudioTrack.Builder()
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(48000 * 4 * 2)
            .build()
        val controller = InteractionBuffer()
        try {
            val full = output.bufferSizeInFrames
            val silence = ByteArray(full * 4)
            check(output.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING) > 0)
            output.play()
            withTimeout(3000) { while (output.routedDevice == null) delay(10) }
            assumeFalse(requiresStandardOutput(output.routedDevice!!.type))
            controller.attach(output)
            controller.edit(true)
            val small = output.bufferSizeInFrames
            assertTrue(small in 1 until full)
            controller.parameterChanged()
            controller.parameterChanged()
            assertTrue(output.bufferSizeInFrames in 1..small)
            controller.seek()
            controller.edit(false)
            assertTrue(output.bufferSizeInFrames in small until full)
            delay(1050)
            assertEquals(full, output.bufferSizeInFrames)
            controller.edit(true)
            repeat(12) { step ->
                if (step == 4) controller.edit(true)
                output.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
                delay(200)
            }
            repeat(10) {
                output.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
                delay(200)
            }
            // The renewal at 800 ms must keep the queue short past the initial timeout.
            assertEquals(small, output.bufferSizeInFrames)
            repeat(5) {
                output.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
                delay(200)
            }
            // Default standby retains its power-saving schedule.
            val standby = output.bufferSizeInFrames
            assertTrue(standby in (small + 1) until full)
            assertTrue(controller.nextWriteUs(300_000L) > 300_000L)
            com.ztftrue.music.play.lowLatencyEditor.value = true
            controller.update()
            assertFalse(controller.splitEnabled)
            assertEquals(48000 * com.ztftrue.music.play.UNSPLIT_EDITOR_MS / 1000, output.bufferSizeInFrames)
            controller.splitSupportChanged(true)
            controller.splitSupportChanged(false)
            assertFalse(controller.splitEnabled)
            assertEquals(48000 * com.ztftrue.music.play.UNSPLIT_EDITOR_MS / 1000, output.bufferSizeInFrames)
            controller.splitSupportChanged(true)
            assertTrue(controller.splitEnabled)
            assertTrue(output.bufferSizeInFrames in 1 until small)
            assertEquals(300_000L, controller.nextWriteUs(300_000L))
            com.ztftrue.music.play.lowLatencyEditor.value = false
            controller.speedChanged(1.5f)
            assertEquals(full, output.bufferSizeInFrames)
            assertEquals(300_000L, controller.nextWriteUs(300_000L))
            controller.speedChanged(1f)
            assertEquals(standby, output.bufferSizeInFrames)
            controller.edit(false)
            assertEquals(full, output.bufferSizeInFrames)
            assertEquals(300_000L, controller.nextWriteUs(300_000L))
            controller.edit(true)
            controller.speedChanged(1.5f)
            controller.parameterChanged()
            controller.parameterChanged()
            assertEquals(14400, output.bufferSizeInFrames)
            controller.speedChanged(3f)
            assertEquals(full, output.bufferSizeInFrames)
            controller.speedChanged(1f)
            controller.underrun()
            assertFalse(controller.splitEnabled)
            assertEquals(small, output.bufferSizeInFrames)
            controller.seek()
            assertEquals(full, output.bufferSizeInFrames)
            controller.edit(false)
            assertEquals(full, output.bufferSizeInFrames)
        } finally {
            com.ztftrue.music.play.lowLatencyEditor.value = false
            controller.close()
            output.release()
        }
    }
}
