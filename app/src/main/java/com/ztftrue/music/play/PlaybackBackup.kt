package com.ztftrue.music.play

import android.content.Context
import android.provider.MediaStore
import com.ztftrue.music.sqlData.RestorePart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import com.ztftrue.music.effects.Profile
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.utils.SharedPreferencesUtils as Settings
import org.json.JSONArray
import org.json.JSONObject

// The archive is intentionally a whitelist. Never export credentials, listening
// history, Android permissions or audio files. Queue entries are MediaStore IDs.
internal object PlaybackBackup {
    const val MAX_BYTES = 16 * 1024 * 1024
    private const val FORMAT = "MonsterMusic/2"
    private fun profiles(c: Context) = c.getSharedPreferences("audio_profiles_v1",0)
    class UnverifiedMedia : IllegalArgumentException()
    private val lock = Mutex()

    private fun library(c: Context): Map<Long,String> = buildMap {
        for (video in listOf(false,true)) {
            val uri = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            try {
                c.contentResolver.query(uri,arrayOf("_id","_display_name","duration","_size"),null,null,null)?.use {
                    while (it.moveToNext()) {
                        if (it.getString(1).isNullOrBlank() || it.getLong(2)<=0 || it.getLong(3)<=0) continue
                        val id = it.getLong(0)
                        put(if (video) -id-1 else id, JSONArray(listOf(video,it.getString(1),it.getLong(2),it.getLong(3))).toString())
                    }
                }
            } catch (_: SecurityException) { /* Missing references fail closed below. */ }
        }
    }

    suspend fun export(c: Context, db: MusicDatabase, media: Map<Long,String> = library(c)): ByteArray = lock.withLock {
        replay(c,db)
        val keys = JSONObject()
        val prefs = c.queuePrefs()
        val rows = JSONArray()
        val dao = db.playback()
        db.withTransaction {
            for (q in dao.snapshots()) {
                rows.put(JSONObject().apply {
                    put("name",q.name)
                    val ids = dao.ids(q.id)
                    ids.forEach { keys.put(it.toString(),media[it] ?: throw UnverifiedMedia()) }
                    put("ids",JSONArray(ids))
                    put("cursor",q.cursor)
                    put("position",q.positionMs)
                    put("mode",prefs.getString("mode/${q.id}",null))
                })
            }
        }
        JSONObject().apply {
            put("keys",keys)
            put("format",FORMAT)
            put("queues",rows)
            put("rules",JSONObject(prefs.all.filterKeys { it.startsWith("rule/") }))
            put("profiles",JSONObject(profiles(c).all.filterKeys { it.startsWith("preset/") || it.startsWith("route/") }))
            put("spread",prefs.getBoolean("spread",true))
            put("gapless",Settings.getGaplessPlayback(c))
            put("gain",Settings.getReplayGainMode(c))
            put("preamp",Settings.getReplayGainPreampDb(c))
            put("first",Settings.getAutoToTopRandom(c))
        }.toString().toByteArray().also { require(it.size <= MAX_BYTES) }
    }

    private fun entries(json: JSONObject, validate: (String,String)->Unit): Map<String,String> =
        json.keys().asSequence().associateWith { key ->
            require(key.length in 1..512)
            json.getString(key).also { validate(key,it) }
        }

    suspend fun restore(c: Context, db: MusicDatabase, bytes: ByteArray, media: Map<Long,String> = library(c)): Int = lock.withLock {
        replay(c,db)
        require(bytes.size in 1..MAX_BYTES)
        val doc = JSONObject(String(bytes,Charsets.UTF_8))
        val legacy = doc.getString("format") == "MonsterMusic/1"
        require(legacy || doc.getString("format")==FORMAT)
        if (legacy && doc.getJSONArray("queues").length()>0) throw UnverifiedMedia()
        val matches = media.entries.groupBy({ it.value },{ it.key })
        val rules = entries(doc.getJSONObject("rules")) { key,value ->
            require(key.startsWith("rule/") && key.length > 5)
            SmartRule.parse(value)
        }
        entries(doc.getJSONObject("profiles")) { key,value ->
            require(key.startsWith("preset/") || key.startsWith("route/"))
            Profile.decode(value)
        }
        require(doc.getInt("gain") in 0..2 && doc.getDouble("preamp") in -12.0..12.0)
        doc.getBoolean("gapless")
        doc.getBoolean("first")
        doc.getBoolean("spread")
        val queue = JSONObject(rules)
        val rows = doc.getJSONArray("queues")
        val dao = db.playback()
        var added = 0
        db.withTransaction {
            for (i in 0 until rows.length()) {
                val q = rows.getJSONObject(i)
                val name = q.getString("name").trim()
                val list = q.getJSONArray("ids")
                val ids = List(list.length()) {
                    val key = doc.getJSONObject("keys").getString(list.getLong(it).toString())
                    matches[key]?.singleOrNull() ?: throw UnverifiedMedia()
                }
                val pos = q.getLong("position")
                val cursor = q.getInt("cursor")
                require(name.length in 1..512 && cursor in ids.indices && pos >= 0)
                val mode = if (q.has("mode")) QueueMode.parse(q.getString("mode")) else null
                val id = dao.save(0,name,ids,cursor,pos)
                if (id > 0) {
                    added++
                    if (mode != null) queue.put("mode/$id",mode.encode())
                }
            }
            val journal = JSONObject().put("queue",queue)
            for (key in listOf("profiles","gain","preamp","gapless","first","spread")) journal.put(key,doc.get(key))
            // Keep each row comfortably below Android's CursorWindow limit.
            val json = journal.toString()
            val parts = mutableListOf<RestorePart>()
            var start = 0
            while (start < json.length) {
                var end = minOf(start+64000,json.length)
                if (end < json.length && json[end-1].isHighSurrogate()) end--
                parts.add(RestorePart(parts.size,json.substring(start,end)))
                start = end
            }
            dao.stage(parts)
        }
        replay(c,db)
        added
    }

    suspend fun resume(c: Context, db: MusicDatabase) = lock.withLock { replay(c,db) }

    private suspend fun replay(c: Context, db: MusicDatabase): Boolean {
        val dao = db.playback()
        val parts = dao.pending()
        if (parts.isEmpty()) return false
        val doc = JSONObject(parts.joinToString("") { it.payload })
        fun write(editor: android.content.SharedPreferences.Editor, values: JSONObject) {
            values.keys().forEach { editor.putString(it,values.getString(it)) }
            check(editor.commit())
        }
        write(c.queuePrefs().edit().putBoolean("spread",doc.getBoolean("spread")),doc.getJSONObject("queue"))
        write(profiles(c).edit(),doc.getJSONObject("profiles"))
        check(c.getSharedPreferences("config",0).edit().putBoolean("auto_to_top_when_random",doc.getBoolean("first")).commit())
        check(c.getSharedPreferences("play_config",0).edit()
            .putInt("replaygain_mode",doc.getInt("gain"))
            .putFloat("replaygain_preamp_db",doc.getDouble("preamp").toFloat())
            .putBoolean("gapless_playback",doc.getBoolean("gapless")).commit())
        dao.finishRestore()
        return true
    }
}
