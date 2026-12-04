package dev.rowcoach.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.rowcoach.workout.Workout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

/** Metrics that can be shown in a display tile. */
enum class Metric(val label: String) {
    WATER_SPLIT("WATER /500"),
    GROUND_SPLIT("GPS /500"),
    SPM("SPM"),
    WATER_SPEED("WATER m/s"),
    GROUND_SPEED("GPS m/s"),
    ELAPSED("TIME"),
    WATER_DIST("WATER m"),
    GROUND_DIST("GPS m"),
    DPS("m/STROKE"),
    CURRENT("CURRENT m/s"),
    /** Course mode (#17): metres to the spin going up, to the boathouse coming down. */
    TO_TURN("TO TURN m"),
    /** Course mode: metres to the next landmark ahead. */
    NEXT_MARK("NEXT MARK m"),
    /** Course mode: position on the course, metres from the boathouse. */
    CHAINAGE("COURSE m"),
    /** Course mode: distance from the lane being rowed, for steering practice. */
    OFF_LINE("OFF LINE m"),
}

data class AppSettings(
    val driftSeconds: Int = 30,
    val smoothingSec: Double = 3.0,
    val tiles: List<Metric> = DEFAULT_TILES,
    /** Distance pieces measured through the water (true) or over the ground/course (false). */
    val pieceUsesWater: Boolean = false,
    val beeps: Boolean = true,
    /** Fetch the OPW river gauge (#16). */
    val fetchGauge: Boolean = true,
    val savedWorkouts: List<Workout> = emptyList(),
    /** Id of the course in use (see CourseRepository), or null for "no course". */
    val activeCourseId: String? = null,
    /** Developer: record raw sensors at 200 Hz to a capture file while a session records (#2). */
    val recordRawSensors: Boolean = false,
) {
    companion object {
        val DEFAULT_TILES = listOf(Metric.WATER_SPLIT, Metric.SPM, Metric.ELAPSED, Metric.WATER_DIST)
    }
}

class SettingsRepo(private val ctx: Context) {
    private object K {
        val drift = intPreferencesKey("drift_seconds")
        val smoothing = doublePreferencesKey("smoothing_sec")
        val tiles = stringPreferencesKey("tiles")
        val pieceWater = booleanPreferencesKey("piece_water")
        val beeps = booleanPreferencesKey("beeps")
        val fetchGauge = booleanPreferencesKey("fetch_gauge")
        val workouts = stringPreferencesKey("workouts")
        val activeCourse = stringPreferencesKey("active_course")
        val rawSensors = booleanPreferencesKey("record_raw_sensors")
    }

    val flow: Flow<AppSettings> = ctx.dataStore.data.map { p ->
        AppSettings(
            driftSeconds = p[K.drift] ?: 30,
            smoothingSec = p[K.smoothing] ?: 3.0,
            tiles = p[K.tiles]?.split(",")?.mapNotNull { runCatching { Metric.valueOf(it) }.getOrNull() }
                ?.takeIf { it.size == 4 } ?: AppSettings.DEFAULT_TILES,
            pieceUsesWater = p[K.pieceWater] ?: false,
            beeps = p[K.beeps] ?: true,
            fetchGauge = p[K.fetchGauge] ?: true,
            activeCourseId = p[K.activeCourse]?.takeIf { it.isNotBlank() },
            recordRawSensors = p[K.rawSensors] ?: false,
            savedWorkouts = p[K.workouts]?.split("\n")?.mapNotNull { Workout.decode(it) } ?: emptyList(),
        )
    }

    suspend fun setDrift(sec: Int) = ctx.dataStore.edit { it[K.drift] = sec }
    suspend fun setSmoothing(sec: Double) = ctx.dataStore.edit { it[K.smoothing] = sec }
    suspend fun setPieceUsesWater(v: Boolean) = ctx.dataStore.edit { it[K.pieceWater] = v }
    suspend fun setBeeps(v: Boolean) = ctx.dataStore.edit { it[K.beeps] = v }
    suspend fun setFetchGauge(v: Boolean) = ctx.dataStore.edit { it[K.fetchGauge] = v }
    suspend fun setRecordRawSensors(v: Boolean) = ctx.dataStore.edit { it[K.rawSensors] = v }

    suspend fun saveWorkout(w: Workout) = ctx.dataStore.edit { p ->
        val list = p[K.workouts]?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
            .filterNot { Workout.decode(it)?.name == w.name }
        p[K.workouts] = (list + w.encode()).joinToString("\n")
    }

    suspend fun deleteWorkout(w: Workout) = ctx.dataStore.edit { p ->
        p[K.workouts] = p[K.workouts]?.split("\n").orEmpty()
            .filterNot { Workout.decode(it)?.name == w.name }.joinToString("\n")
    }

    suspend fun setActiveCourse(id: String?) = ctx.dataStore.edit { it[K.activeCourse] = id ?: "" }

    suspend fun setTiles(t: List<Metric>) = ctx.dataStore.edit { it[K.tiles] = t.joinToString(",") { m -> m.name } }
}
