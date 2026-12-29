package com.ztftrue.music

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.ztftrue.music.play.*
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.sqlData.Listen
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test

class BackupTest {
    @Test fun archiveRoundTripAndRollback() {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(c,MusicDatabase::class.java).build()
        val dao = db.playback()
        val prefs = c.queuePrefs()
        val key = "rule/test-${System.nanoTime()}"
        val saved = prefs.getString("mode/1",null)
        val restored = prefs.getString("mode/2",null)
        try {
            runBlocking {
                val id = dao.save(0,"mix",listOf(5L,-8L,5L),2,321)
                dao.record(Listen("private",8,"SECRET_TITLE","artist",60000,1,true))
                val mode = QueueMode(true,1,987,2)
                val rule = SmartRule(3,"rock",33)
                prefs.edit().putString("mode/$id",mode.encode()).putString(key,rule.encode()).apply()
                val media = mapOf(5L to "song",-8L to "video")
                val bytes = PlaybackBackup.export(c,db,media)
                val moved = mapOf(5L to "unrelated",99L to "song",-8L to "video")
                check(!String(bytes).contains("SECRET_TITLE"))
                dao.delete(id)
                check(runCatching { PlaybackBackup.restore(c,db,bytes,moved-99L) }.exceptionOrNull() is PlaybackBackup.UnverifiedMedia)
                check(runCatching { PlaybackBackup.restore(c,db,bytes,moved+(7L to "song")) }.isFailure)
                check(dao.snapshots().isEmpty())
                prefs.edit().remove(key).apply()
                check(PlaybackBackup.restore(c,db,bytes,moved)==1)
                val q = dao.snapshots().single()
                check(dao.ids(q.id)==listOf(99L,-8L,99L) && q.cursor==2 && q.positionMs==321L)
                check(prefs.getString("mode/${q.id}",null)==mode.encode())
                check(prefs.getString(key,null)==rule.encode())
                check(PlaybackBackup.restore(c,db,bytes,moved)==0)
                val doc = JSONObject(String(bytes))
                val journal = JSONObject(String(bytes)).put("queue",JSONObject().put(key,rule.encode()))
                prefs.edit().remove(key).commit()
                dao.stage(listOf(com.ztftrue.music.sqlData.RestorePart(0,journal.toString())))
                check(PlaybackBackup.resume(c,db))
                check(prefs.getString(key,null)==rule.encode() && dao.pending().isEmpty())
                check(!PlaybackBackup.resume(c,db))
                val rows = doc.getJSONArray("queues")
                rows.getJSONObject(0).put("name","new")
                rows.put(JSONObject(rows.getJSONObject(0).toString()).put("name","bad").put("cursor",1000))
                check(runCatching { PlaybackBackup.restore(c,db,doc.toString().toByteArray(),moved) }.isFailure)
                check(dao.snapshots().single()==q)
            }
        } finally {
            prefs.edit().remove(key).putString("mode/1",saved).putString("mode/2",restored).apply()
            db.close()
        }
    }
}
