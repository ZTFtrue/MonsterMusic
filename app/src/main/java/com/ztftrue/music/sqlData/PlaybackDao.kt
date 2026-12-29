package com.ztftrue.music.sqlData

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(indices = [Index(value = ["name"], unique = true)])
data class SavedQueue(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val size: Int,
    val cursor: Int,
    val positionMs: Long,
    val modified: Long
)

@Entity(
    primaryKeys = ["queueId", "ordinal"],
    foreignKeys = [ForeignKey(entity = SavedQueue::class, parentColumns = ["id"],
        childColumns = ["queueId"], onDelete = ForeignKey.CASCADE)]
)
data class QueueEntry(val queueId: Long, val ordinal: Int, val trackId: Long)

@Entity(indices = [Index("lastPlayed")])
data class Listen(
    @PrimaryKey val session: String,
    val trackId: Long,
    val title: String,
    val artist: String,
    val listenedMs: Long,
    val lastPlayed: Long,
    val counted: Boolean
)

data class ListeningTotals(val duration: Long, val plays: Long, val tracks: Int)
data class Ranking(val title: String, val subtitle: String, val duration: Long, val plays: Long, val latest: Long)

data class PlayCount(val trackId: Long, val plays: Long)

@Entity data class RestorePart(@PrimaryKey val ordinal: Int, val payload: String)

@Dao
abstract class PlaybackDao {
    @Insert abstract suspend fun stage(parts: List<RestorePart>)
    @Query("SELECT * FROM RestorePart ORDER BY ordinal") abstract suspend fun pending(): List<RestorePart>
    @Query("DELETE FROM RestorePart") abstract suspend fun finishRestore()
    @Query("SELECT trackId, SUM(counted) AS plays FROM Listen GROUP BY trackId")
    abstract suspend fun playCounts(): List<PlayCount>

    @Query("SELECT * FROM SavedQueue ORDER BY id")
    abstract suspend fun snapshots(): List<SavedQueue>

    @Query("DELETE FROM Listen")
    abstract suspend fun clearHistory()

    @Query("SELECT * FROM SavedQueue ORDER BY modified DESC, id DESC")
    abstract fun queues(): Flow<List<SavedQueue>>

    @Query("SELECT * FROM SavedQueue WHERE id=:id")
    abstract suspend fun queue(id: Long): SavedQueue?

    @Query("SELECT trackId FROM QueueEntry WHERE queueId=:id ORDER BY ordinal")
    abstract suspend fun ids(id: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(queue: SavedQueue): Long

    @Insert
    abstract suspend fun insert(entries: List<QueueEntry>)

    @Query("UPDATE OR IGNORE SavedQueue SET name=:name WHERE id=:id")
    abstract suspend fun rename(id: Long, name: String): Int

    @Query("DELETE FROM SavedQueue WHERE id=:id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM QueueEntry WHERE queueId=:id")
    abstract suspend fun clearEntries(id: Long)

    @Query("UPDATE SavedQueue SET size=:size, cursor=:index, positionMs=:position, modified=:now WHERE id=:id")
    abstract suspend fun replaceInfo(id: Long, size: Int, index: Int, position: Long, now: Long): Int

    @Transaction
    open suspend fun save(id: Long, name: String, ids: List<Long>, index: Int, position: Long): Long {
        require(index in ids.indices)
        val now = System.currentTimeMillis()
        val target = if (id == 0L) {
            require(name.isNotBlank())
            insert(SavedQueue(name = name, size = ids.size, cursor = index, positionMs = position, modified = now))
        } else {
            if (replaceInfo(id, ids.size, index, position, now) != 1) return -1
            clearEntries(id)
            id
        }
        if (target > 0) insert(ids.mapIndexed { i, track -> QueueEntry(target, i, track) })
        return target
    }

    @Query("""UPDATE SavedQueue SET cursor=:ordinal,positionMs=:position WHERE id=:id
        AND EXISTS(SELECT 1 FROM QueueEntry WHERE queueId=:id AND ordinal=:ordinal AND trackId=:track)""")
    abstract fun checkpoint(id: Long, ordinal: Int, track: Long, position: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun record(listen: Listen)

    @Query("""SELECT IFNULL(SUM(listenedMs),0) AS duration, IFNULL(SUM(counted),0) AS plays,
        COUNT(DISTINCT trackId) AS tracks FROM Listen WHERE lastPlayed >= :since""")
    abstract fun totals(since: Long): Flow<ListeningTotals>

    @Query("""SELECT title,artist AS subtitle,SUM(listenedMs) AS duration,SUM(counted) AS plays,
        MAX(lastPlayed) AS latest FROM Listen WHERE lastPlayed >= :since GROUP BY trackId
        ORDER BY CASE WHEN :recent THEN MAX(lastPlayed) ELSE SUM(listenedMs) END DESC, trackId LIMIT 30""")
    abstract fun songs(since: Long, recent: Boolean): Flow<List<Ranking>>

    @Query("""SELECT artist AS title,'' AS subtitle,SUM(listenedMs) AS duration,SUM(counted) AS plays,
        MAX(lastPlayed) AS latest FROM Listen WHERE lastPlayed >= :since GROUP BY artist
        ORDER BY duration DESC, artist LIMIT 30""")
    abstract fun artists(since: Long): Flow<List<Ranking>>
}
