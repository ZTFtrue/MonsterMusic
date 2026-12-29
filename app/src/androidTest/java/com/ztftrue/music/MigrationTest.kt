package com.ztftrue.music

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.sqlData.Listen
import kotlinx.coroutines.runBlocking
import org.junit.*

class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val helper = MigrationTestHelper(instrumentation, MusicDatabase::class.java)

    @Test fun upgradeAndReopen() {
        val name = "migration-test"
        helper.createDatabase(name, 11).apply {
            execSQL("INSERT INTO CurrentList VALUES(1,88,'Albums')")
            close()
        }
        fun open() = Room.databaseBuilder(instrumentation.targetContext, MusicDatabase::class.java, name).build()
        runBlocking {
            val id = open().let { database ->
                check(database.CurrentListDao().findCurrentList()!!.listID == 88L)
                val dao = database.playback()
                val id = dao.save(0,"test",listOf(4L,5L,4L),2,120)
                dao.checkpoint(id,2,4,456)
                dao.record(Listen("abc",4,"title","artist",123,456,false))
                dao.clearHistory()
                database.close()
                id
            }
            open().let {
                check(it.playback().queue(id)!!.positionMs == 456L)
                check(it.playback().ids(id) == listOf(4L,5L,4L))
                val reopened = it
                it.openHelper.readableDatabase.query("SELECT COUNT(*) FROM Listen").use { c ->
                    check(c.moveToFirst() && c.getInt(0) == 0)
                }
                reopened.close()
            }
        }
    }
}
