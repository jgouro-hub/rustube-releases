package com.rustube.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert

/** Une ligne de synchronisation, telle qu'elle voyage (voir `Rec` dans `:core`). `raw` : la ligne entière, en JSON. */
@Entity(tableName = "records", primaryKeys = ["k", "id"])
data class RecordRow(
    val k: String,
    val id: String,
    val t: Long,
    val device: String,
    val gone: Boolean,
    val raw: String,
)

/** L'identifiant YouTube trouvé pour un morceau qui n'en avait pas. Ne quitte pas le téléphone. */
@Entity(tableName = "videos")
data class VideoRow(
    @PrimaryKey val track: String,
    val video: String,
)

@Dao
interface RecordDao {
    @Query("SELECT * FROM records")
    suspend fun all(): List<RecordRow>

    @Upsert
    suspend fun put(rows: List<RecordRow>)
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos")
    suspend fun all(): List<VideoRow>

    @Upsert
    suspend fun put(row: VideoRow)
}

@Database(entities = [RecordRow::class, VideoRow::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun records(): RecordDao
    abstract fun videos(): VideoDao
}
