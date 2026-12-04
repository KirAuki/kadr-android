package ru.kadr.mobile

import android.content.Context
import androidx.room.*

@Entity(tableName = "movies")
data class MovieRecord(@PrimaryKey val id: Int, val title: String, val year: Int, val genre: String, val popularity: Double)
@Entity(tableName = "neighbors", primaryKeys = ["source", "position"])
data class Neighbor(val source: Int, val position: Int, val target: Int, val similarity: Double)
@Entity(tableName = "personal")
data class Personal(@PrimaryKey val id: Int, val saved: Boolean = false, val rating: Int = 0)
@Entity(tableName = "settings")
data class Setting(@PrimaryKey val name: String, val value: String)

@Dao
interface CatalogDao {
    @Query("SELECT EXISTS(SELECT 1 FROM movies WHERE id >= 1000000)") fun hasMovieLens(): Boolean
    @Query("SELECT * FROM movies WHERE id >= 1000000 ORDER BY id") fun movies(): List<MovieRecord>
    @Query("SELECT * FROM neighbors ORDER BY source,position") fun edges(): List<Neighbor>
    @Query("SELECT * FROM personal WHERE id = :id") fun person(id: Int): Personal?
    @Query("SELECT * FROM personal") fun profile(): List<Personal>
    @Query("SELECT * FROM settings") fun settings(): List<Setting>
    @Query("SELECT value FROM settings WHERE name = :name") fun setting(name: String): String?
    @Insert fun insertMovies(rows: List<MovieRecord>)
    @Insert fun insertEdges(rows: List<Neighbor>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Personal)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Setting)
    @Query("DELETE FROM movies WHERE id >= 1000000") fun clearImported()
    @Query("DELETE FROM neighbors") fun clearEdges()
    @Query("DELETE FROM personal") fun clearPersonal()
}

@Database(entities = [MovieRecord::class, Neighbor::class, Personal::class, Setting::class], version = 1, exportSchema = false)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    companion object {
        @Volatile private var instance: CatalogDatabase? = null
        fun open(context: Context): CatalogDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, CatalogDatabase::class.java, "kadr.db").build().also { instance = it }
        }
    }
}
