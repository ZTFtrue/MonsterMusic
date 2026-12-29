package com.ztftrue.music

import android.content.ComponentName
import com.ztftrue.music.effects.Studio
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import com.ztftrue.music.play.PlayService
import com.ztftrue.music.play.QueueMode
import com.ztftrue.music.play.queuePrefs
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.MusicDatabase
import kotlinx.coroutines.*
import org.junit.Test
import java.util.concurrent.TimeUnit

@UnstableApi
class ServiceRecoveryTest {
    @Test fun reconnectAndEditQueue() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val token = SessionToken(context, ComponentName(context, PlayService::class.java))
        runBlocking {
            suspend fun connect() = withContext(Dispatchers.Main) {
                MediaBrowser.Builder(context, token).buildAsync()
            }.get(10,TimeUnit.SECONDS)
            suspend fun command(browser: MediaBrowser, operation: String, id: Long = 0) =
                withContext(Dispatchers.Main) {
                    browser.sendCustomCommand(MediaCommands.SAVED_QUEUE, Bundle().apply {
                        putString("operation",operation)
                        putString("name","test-${System.nanoTime()}")
                        putLong("id",id)
                    })
                }.get(10,TimeUnit.SECONDS).extras
            val browser = connect()
            val dao = MusicDatabase.getDatabase(context).playback()
            check(command(browser,"open",-99).getLong("id") == 0L)
            withContext(Dispatchers.Main) {
                val player = checkNotNull(PlayService.exoPlayerInstance)
                player.setMediaItems(listOf(41,42,41).map {
                    MediaItem.Builder().setMediaId(it.toString()).setUri("file:///missing-$it").build()
                },2,321)
            }
            val id = command(browser,"save").getLong("id")
            check(id > 0)
            withContext(Dispatchers.Main) { PlayService.exoPlayerInstance!!.moveMediaItem(1,0) }
            withTimeout(5000) {
                while (dao.ids(id) != listOf(42L,41L,41L)) delay(50)
            }
            withContext(Dispatchers.Main) {
                PlayService.exoPlayerInstance!!.apply {
                    shuffleModeEnabled = true
                    repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                }
            }
            val second = command(browser,"save").getLong("id")
            check(second > 0 && second != id)
            withContext(Dispatchers.Main) {
                PlayService.exoPlayerInstance!!.apply {
                    shuffleModeEnabled = false
                    repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
                }
            }
            fun mode(key: Long) = QueueMode.parse(context.queuePrefs().getString("mode/$key",null)!!)
            check(mode(id).shuffle && mode(id).repeat==1)
            check(!mode(second).shuffle && mode(second).repeat==0)
            check(dao.ids(id)==dao.ids(second))
            check(command(browser,"delete",second).getBoolean("deleted"))
            withContext(Dispatchers.Main) { browser.release() }
            withTimeout(5000) {
                while (withContext(Dispatchers.Main) { PlayService.exoPlayerInstance != null }) delay(50)
            }
            val again = connect()
            check(command(again,"open",id).getBoolean("missing"))
            check(dao.ids(id) == listOf(42L,41L,41L))
            check(command(again,"delete",id).getBoolean("deleted"))
            // Decode and render a low-level WAV through the actual service and AudioTrack.
            val wav = java.io.File(context.cacheDir,"sink-test.wav")
            val size = 48000 * 3 * 3
            val bytes = java.nio.ByteBuffer.allocate(44 + size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(48000).putInt(144000)
                .putShort(3).putShort(24).put("data".toByteArray()).putInt(size)
            repeat(size/3) {
                val sample = (8192 * kotlin.math.sin(2*kotlin.math.PI*it/48)).toInt()
                bytes.put(sample.toByte()).put((sample shr 8).toByte()).put((sample shr 16).toByte())
            }
            wav.writeBytes(bytes.array())
            val old = Studio.profile.value
            Studio.update(context,old.copy(fade=1,rate=44100,enabled=true))
            var overlap = false
            var firstPosition = -1L
            try {
                withContext(Dispatchers.Main) {
                    val player = PlayService.exoPlayerInstance!!
                    player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
                    player.setMediaItems(listOf("98","99").map {
                        MediaItem.Builder().setMediaId(it).setUri(android.net.Uri.fromFile(wav)).build()
                    })
                    player.prepare()
                    player.play()
                }
                val start = android.os.SystemClock.elapsedRealtime()
                withTimeout(10000) {
                    while (withContext(Dispatchers.Main) {
                        val player = PlayService.exoPlayerInstance!!
                        if (player.currentMediaItemIndex == 1 && firstPosition < 0) {
                            firstPosition = player.currentPosition
                            overlap = firstPosition in 600..1400
                        }
                        player.playerError?.let { throw it }
                        player.playbackState != androidx.media3.common.Player.STATE_ENDED
                    }) delay(50)
                }
                val elapsed = android.os.SystemClock.elapsedRealtime()-start
                android.util.Log.i("PcmCompare","2 x 3s, 1s overlap: $elapsed ms first=$firstPosition")
                // Use the incoming playback position, independent of device startup latency.
                check(overlap) { "incoming position=$firstPosition, elapsed=$elapsed" }
                val originalDevice = Studio.device.value
                val prefs = context.getSharedPreferences("audio_profiles_v1",0)
                val bt = "${android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP} · test-${System.nanoTime()}"
                prefs.edit().putString("route/$bt",old.copy(fade=1,rate=48000,enabled=true).encode()).commit()
                withContext(Dispatchers.Main) {
                    val player = PlayService.exoPlayerInstance!!
                    try {
                        repeat(12) { i ->
                            player.pause()
                            player.seekTo(i%2,100L*i)
                            Studio.selectRoute(context,if (i%2==0) bt else originalDevice)
                            check(Studio.profile.value.rate == if (i%2==0) 48000 else 44100)
                            player.play()
                            delay(85)
                            player.playerError?.let { throw it }
                        }
                    } finally {
                        player.pause()
                        Studio.selectRoute(context,originalDevice,true)
                        prefs.edit().remove("route/$bt").apply()
                    }
                }
            } finally {
                Studio.update(context,old)
                withContext(Dispatchers.Main) { again.release() }
                wav.delete()
            }
        }
    }
}
