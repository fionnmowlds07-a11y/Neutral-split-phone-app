package dev.rowcoach.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startMs: Long,
    val endMs: Long? = null,
    val durationSec: Double = 0.0,
    /** GPS distance over ground. */
    val distanceM: Double = 0.0,
    /** Through-water distance (current removed). */
    val waterDistanceM: Double? = null,
    val strokes: Int = 0,
    val avgSpm: Double? = null,
    /** Current vector in force at the end of the session (m/s, towards bearing). */
    val currentSpeed: Double? = null,
    val currentTowardsDeg: Double? = null,
    /** River-aligned current for the session (#14): U ± sigma and its main source. DB v3. */
    val riverU: Double? = null,
    val riverUSigma: Double? = null,
    val riverUMethod: String? = null,
    /** Course id the session was rowed on, if any. DB v3. */
    val courseId: String? = null,
    /** OPW gauge at the time of the session (#16): level (m), water temperature (°C), reading time. DB v4. */
    val gaugeLevelM: Double? = null,
    val gaugeTempC: Double? = null,
    val gaugeTimeMs: Long? = null,
    /** "ERG" for a session rowed on a Concept2 PM5 (#28); null or "WATER" on the water. DB v5. */
    val kind: String? = null,
    /** Erg only (#28): PM5 workout ("2000 m", "500 m intervals"), averages and drag. DB v5. */
    val ergWorkout: String? = null,
    val avgWatts: Double? = null,
    val calories: Int? = null,
    val avgHeartRate: Int? = null,
    val dragFactor: Int? = null,
) {
    val isErg get() = kind == KIND_ERG

    companion object {
        const val KIND_ERG = "ERG"
    }
}

/** 1 Hz GPS samples. */
@Entity(
    tableName = "samples",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val tMs: Long,
    val elapsedSec: Double,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyM: Float? = null,
    val groundSpeed: Double? = null,
    val waterSpeed: Double? = null,
    val spm: Double? = null,
    val distanceM: Double = 0.0,
    val waterDistanceM: Double? = null,
    val currentE: Double? = null,
    val currentN: Double? = null,
    val drifting: Boolean = false,
    /** Index of the piece this sample belongs to, null when not in a piece. */
    val piece: Int? = null,
    /** Course position (#13), null when no course is active. Added in DB version 2. */
    val chainageM: Double? = null,
    val crossTrackM: Double? = null,
    /** "UP" or "DOWN" lane. */
    val lane: String? = null,
    val onCourse: Boolean? = null,
    /** Erg (#28): stroke power and heart rate from the PM5. DB v5. */
    val watts: Int? = null,
    val heartRate: Int? = null,
)

/** One completed piece of a workout (or an open Just Row piece). */
@Entity(
    tableName = "pieces",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class PieceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val idx: Int,
    val workoutName: String?,
    /** DISTANCE, TIME or OPEN. */
    val kind: String,
    /** Target metres or seconds; 0 for open pieces. */
    val target: Double,
    val startElapsedSec: Double,
    val durationSec: Double,
    val groundM: Double,
    val waterM: Double,
    val strokes: Double,
) {
    val waterSplit get() = if (waterM > 10) durationSec / waterM * 500 else null
    val groundSplit get() = if (groundM > 10) durationSec / groundM * 500 else null
    val avgSpm get() = if (durationSec > 1) strokes / durationSec * 60 else null
}

/** One erg stroke with its force curve (#35). DB v6. */
@Entity(
    tableName = "erg_strokes",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class ErgStrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** Order in the session, from 0. */
    val idx: Int,
    val elapsedSec: Double,
    val driveLengthM: Double,
    val driveTimeSec: Double,
    val recoveryTimeSec: Double,
    val strokeDistanceM: Double,
    val peakForceLbs: Double,
    val avgForceLbs: Double,
    val workJ: Double,
    val watts: Int? = null,
    val spm: Int? = null,
    /** Force curve points (lbf), comma-separated; empty when the curve didn't arrive. */
    val curve: String = "",
)
