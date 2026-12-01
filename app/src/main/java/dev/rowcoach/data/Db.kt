package dev.rowcoach.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Insert suspend fun insert(s: SessionEntity): Long
    @Update suspend fun update(s: SessionEntity)
    @Insert suspend fun insertSamples(s: List<SampleEntity>)
    @Insert suspend fun insertPiece(p: PieceEntity)

    @Query("SELECT * FROM pieces WHERE sessionId = :id ORDER BY startElapsedSec")
    suspend fun pieces(id: Long): List<PieceEntity>

    @Query("SELECT * FROM sessions ORDER BY startMs DESC")
    fun sessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun session(id: Long): SessionEntity?

    @Query("SELECT * FROM samples WHERE sessionId = :id ORDER BY tMs")
    suspend fun samples(id: Long): List<SampleEntity>

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)

    /** Sessions that were never finalised (e.g. app killed) and have no data. */
    @Query("DELETE FROM sessions WHERE endMs IS NULL AND id NOT IN (SELECT DISTINCT sessionId FROM samples)")
    suspend fun deleteEmptyUnfinished()
}

@Database(
    entities = [SessionEntity::class, SampleEntity::class, PieceEntity::class],
    version = 3,
    exportSchema = true,
)
abstract class RowDb : RoomDatabase() {
    abstract fun dao(): SessionDao

    companion object {
        fun create(ctx: Context) = Room.databaseBuilder(ctx, RowDb::class.java, "rowcoach.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

        /** v2 (#13): course position on each sample. Nullable columns, so old rows stay valid. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE samples ADD COLUMN chainageM REAL")
                db.execSQL("ALTER TABLE samples ADD COLUMN crossTrackM REAL")
                db.execSQL("ALTER TABLE samples ADD COLUMN lane TEXT")
                db.execSQL("ALTER TABLE samples ADD COLUMN onCourse INTEGER")
            }
        }

        /** v3 (#14): the session's river-aligned current and course. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN riverU REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN riverUSigma REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN riverUMethod TEXT")
                db.execSQL("ALTER TABLE sessions ADD COLUMN courseId TEXT")
            }
        }
    }
}
