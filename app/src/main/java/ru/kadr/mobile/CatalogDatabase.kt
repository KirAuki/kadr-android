package ru.kadr.mobile

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "movies")
data class MovieRecord(@PrimaryKey val id: Int, val title: String, val year: Int, val genre: String, val popularity: Double)
@Entity(tableName = "neighbors", primaryKeys = ["source", "position"])
data class Neighbor(val source: Int, val position: Int, val target: Int, val similarity: Double)
/**
 * One row per film: the unique rating, watchlist entry and «Не интересно» mark of the single local profile.
 * [rating] is 0.5…5 in half stars, 0 = not rated. Times are epoch millis, 0 = unset.
 */
@Entity(tableName = "personal")
data class Personal(@PrimaryKey val id: Int, val saved: Boolean = false, val rating: Double = 0.0,
                    @ColumnInfo(defaultValue = "0") val ratedAt: Long = 0,
                    @ColumnInfo(defaultValue = "0") val savedAt: Long = 0,
                    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
                    @ColumnInfo(defaultValue = "0") val hiddenAt: Long = 0)
/** A favourite director, writer or actor, keyed by Wikidata QID. */
@Entity(tableName = "favorites")
data class FavoritePerson(@PrimaryKey val id: String, val name: String, @ColumnInfo(defaultValue = "0") val addedAt: Long = 0)
@Entity(tableName = "settings")
data class Setting(@PrimaryKey val name: String, val value: String)

@Dao
interface CatalogDao {
    /** A MovieLens catalogue in Room: an imported one, or the bundled one of builds up to 0.7. */
    @Query("SELECT EXISTS(SELECT 1 FROM movies WHERE id >= 1000000) OR EXISTS(SELECT 1 FROM neighbors)") fun hasCatalogue(): Boolean
    @Query("SELECT * FROM movies WHERE id >= 1000000 ORDER BY id") fun movies(): List<MovieRecord>
    @Query("SELECT * FROM neighbors ORDER BY source,position") fun edges(): List<Neighbor>
    @Query("SELECT * FROM personal WHERE id = :id") fun person(id: Int): Personal?
    @Query("SELECT * FROM personal") fun profile(): List<Personal>
    @Query("SELECT * FROM settings") fun settings(): List<Setting>
    @Query("SELECT value FROM settings WHERE name = :name") fun setting(name: String): String?
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC, id") fun favorites(): List<FavoritePerson>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: FavoritePerson)
    @Query("DELETE FROM favorites WHERE id = :id") fun removeFavorite(id: String)
    @Query("DELETE FROM favorites") fun clearFavorites()
    @Insert fun insertMovies(rows: List<MovieRecord>)
    @Insert fun insertEdges(rows: List<Neighbor>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Personal)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: Setting)
    @Query("DELETE FROM movies WHERE id >= 1000000") fun clearImported()
    @Query("DELETE FROM neighbors") fun clearEdges()
    @Query("DELETE FROM personal") fun clearPersonal()
    @Query("DELETE FROM settings WHERE name = :name") fun clearSetting(name: String)
}

/** Version 2 records when a rating or bookmark changed, so the collection lists the latest first. */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE personal ADD COLUMN ratedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE personal ADD COLUMN savedAt INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 3 adds «Не интересно» marks and favourite people. */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE personal ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE personal ADD COLUMN hiddenAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS favorites (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, addedAt INTEGER NOT NULL DEFAULT 0)")
    }
}

/** Version 4 stores half-star ratings: SQLite cannot change a column type, so the table is rebuilt. */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE personal_new (id INTEGER NOT NULL PRIMARY KEY, saved INTEGER NOT NULL, rating REAL NOT NULL, " +
            "ratedAt INTEGER NOT NULL DEFAULT 0, savedAt INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, " +
            "hiddenAt INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("INSERT INTO personal_new (id, saved, rating, ratedAt, savedAt, hidden, hiddenAt) " +
            "SELECT id, saved, rating, ratedAt, savedAt, hidden, hiddenAt FROM personal")
        db.execSQL("DROP TABLE personal")
        db.execSQL("ALTER TABLE personal_new RENAME TO personal")
    }
}

@Database(entities = [MovieRecord::class, Neighbor::class, Personal::class, Setting::class, FavoritePerson::class],
    version = 4, exportSchema = false)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    companion object {
        @Volatile private var instance: CatalogDatabase? = null
        internal fun builder(context: Context, name: String) =
            Room.databaseBuilder(context.applicationContext, CatalogDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun open(context: Context): CatalogDatabase = instance ?: synchronized(this) {
            instance ?: builder(context, "kadr.db").build().also { instance = it }
        }
    }
}
