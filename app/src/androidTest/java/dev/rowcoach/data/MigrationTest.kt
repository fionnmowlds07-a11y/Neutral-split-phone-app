package dev.rowcoach.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Room migration checks against the exported schemas (run on a device: ./gradlew connectedAndroidTest). */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RowDb::class.java)

    @Test
    fun v5GetsAnEmptyStrokesTable() {
        helper.createDatabase("m6.db", 5).use { db ->
            db.execSQL("INSERT INTO sessions (id, startMs, durationSec, distanceM, strokes, kind) VALUES (1, 0, 420, 2000, 210, 'ERG')")
        }
        helper.runMigrationsAndValidate("m6.db", 6, true, RowDb.MIGRATION_5_6).use { db ->
            db.execSQL(
                "INSERT INTO erg_strokes (sessionId, idx, elapsedSec, driveLengthM, driveTimeSec, recoveryTimeSec, " +
                    "strokeDistanceM, peakForceLbs, avgForceLbs, workJ, curve) VALUES (1, 0, 2, 1.4, 0.8, 1.6, 10, 250, 150, 600, '0,250,0')",
            )
            db.query("SELECT COUNT(*) FROM erg_strokes").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        }
    }

    @Test
    fun v4SessionsSurviveV5AsWaterSessions() {
        helper.createDatabase("m5.db", 4).use { db ->
            db.execSQL("INSERT INTO sessions (id, startMs, durationSec, distanceM, strokes) VALUES (1, 0, 600, 2500, 240)")
            db.execSQL("INSERT INTO samples (sessionId, tMs, elapsedSec, distanceM, drifting) VALUES (1, 0, 0, 0, 0)")
        }
        helper.runMigrationsAndValidate("m5.db", 5, true, RowDb.MIGRATION_4_5).use { db ->
            db.query("SELECT COUNT(*) FROM sessions WHERE kind IS NULL AND avgWatts IS NULL").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM samples WHERE watts IS NULL").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun v3SessionsSurviveV4() {
        helper.createDatabase("m4.db", 3).use { db ->
            db.execSQL("INSERT INTO sessions (id, startMs, durationSec, distanceM, strokes) VALUES (1, 0, 600, 2500, 240)")
        }
        helper.runMigrationsAndValidate("m4.db", 4, true, RowDb.MIGRATION_3_4).use { db ->
            db.query("SELECT COUNT(*) FROM sessions WHERE gaugeLevelM IS NULL").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun v2SessionsSurviveV3() {
        helper.createDatabase("m3.db", 2).use { db ->
            db.execSQL("INSERT INTO sessions (id, startMs, durationSec, distanceM, strokes) VALUES (1, 0, 600, 2500, 240)")
        }
        helper.runMigrationsAndValidate("m3.db", 3, true, RowDb.MIGRATION_2_3).use { db ->
            db.query("SELECT COUNT(*), MAX(riverU) FROM sessions").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
                assertEquals(true, c.isNull(1))
            }
        }
    }

    @Test
    fun v1SessionsAndSamplesSurviveV2() {
        helper.createDatabase("m.db", 1).use { db ->
            db.execSQL("INSERT INTO sessions (id, startMs, durationSec, distanceM, strokes) VALUES (1, 0, 600, 2500, 240)")
            db.execSQL("INSERT INTO samples (sessionId, tMs, elapsedSec, distanceM, drifting) VALUES (1, 0, 0, 0, 0)")
        }
        helper.runMigrationsAndValidate("m.db", 2, true, RowDb.MIGRATION_1_2).use { db ->
            db.query("SELECT COUNT(*), MAX(chainageM) FROM samples").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
                assertEquals(true, c.isNull(1))
            }
        }
    }
}
