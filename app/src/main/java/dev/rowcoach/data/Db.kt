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
    @Insert suspend fun insertErgStrokes(s: List<ErgStrokeEntity>)

    @Query("SELECT * FROM erg_strokes WHERE sessionId = :id ORDER BY idx")
    suspend fun ergStrokes(id: Long): List<ErgStrokeEntity>

    @Query("SELECT * FROM pieces WHERE sessionId = :id ORDER BY startElapsedSec")
    suspend fun pieces(id: Long): List<PieceEntity>

    @Query("SELECT * FROM sessions ORDER BY startMs DESC")
    fun sessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun session(id: Long): SessionEntity?

    @Query("SELECT * FROM samples WHERE sessionId = :id ORDER BY tMs")
    suspend fun samples(id: Long): List<SampleEntity>

    /**
     * (level, U) points for the level → current model. Sessions whose U came mainly from the
     * gauge itself are excluded, or the model would learn from its own predictions.
     */
    @Query(
        "SELECT gaugeLevelM AS levelM, riverU AS u, riverUSigma AS sigma FROM sessions " +
            "WHERE gaugeLevelM IS NOT NULL AND riverU IS NOT NULL AND riverUSigma IS NOT NULL " +
            "AND (riverUMethod IS NULL OR riverUMethod != 'GAUGE') AND courseId = :courseId",
    )
    suspend fun levelCurrentPoints(courseId: String): List<LevelCurrentRow>

    @Query("SELECT MAX(gaugeLevelM) FROM sessions WHERE gaugeLevelM IS NOT NULL")
    suspend fun maxLoggedGaugeLevel(): Double?

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)

    /** Sessions that were never finalised (e.g. app killed) and have no data. */
    @Query("DELETE FROM sessions WHERE endMs IS NULL AND id NOT IN (SELECT DISTINCT sessionId FROM samples)")
    suspend fun deleteEmptyUnfinished()
}

@Database(
    entities = [SessionEntity::class, SampleEntity::class, PieceEntity::class, ErgStrokeEntity::class],
    version = 6,
    exportSchema = true,
)
abstract class RowDb : RoomDatabase() {
    abstract fun dao(): SessionDao

    companion object {
        fun create(ctx: Context) = Room.databaseBuilder(ctx, RowDb::class.java, "rowcoach.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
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

        /** v4 (#16): river gauge level and temperature per session. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN gaugeLevelM REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN gaugeTempC REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN gaugeTimeMs INTEGER")
            }
        }

        /** v5 (#28): erg sessions from a Concept2 PM5. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN kind TEXT")
                db.execSQL("ALTER TABLE sessions ADD COLUMN ergWorkout TEXT")
                db.execSQL("ALTER TABLE sessions ADD COLUMN avgWatts REAL")
                db.execSQL("ALTER TABLE sessions ADD COLUMN calories INTEGER")
                db.execSQL("ALTER TABLE sessions ADD COLUMN avgHeartRate INTEGER")
                db.execSQL("ALTER TABLE sessions ADD COLUMN dragFactor INTEGER")
                db.execSQL("ALTER TABLE samples ADD COLUMN watts INTEGER")
                db.execSQL("ALTER TABLE samples ADD COLUMN heartRate INTEGER")
            }
        }

        /** v6 (#35): every erg stroke with its force curve. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `erg_strokes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` INTEGER NOT NULL, `idx` INTEGER NOT NULL, `elapsedSec` REAL NOT NULL, " +
                        "`driveLengthM` REAL NOT NULL, `driveTimeSec` REAL NOT NULL, `recoveryTimeSec` REAL NOT NULL, " +
                        "`strokeDistanceM` REAL NOT NULL, `peakForceLbs` REAL NOT NULL, `avgForceLbs` REAL NOT NULL, " +
                        "`workJ` REAL NOT NULL, `watts` INTEGER, `spm` INTEGER, `curve` TEXT NOT NULL, " +
                        "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_erg_strokes_sessionId` ON `erg_strokes` (`sessionId`)")
            }
        }
    }
}

data class LevelCurrentRow(val levelM: Double, val u: Double, val sigma: Double)
