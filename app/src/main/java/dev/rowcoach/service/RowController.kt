package dev.rowcoach.service

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import dev.rowcoach.capture.CaptureFormat
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.course.Course
import dev.rowcoach.course.CoursePosition
import dev.rowcoach.course.CourseRecorder
import dev.rowcoach.course.CourseTracker
import dev.rowcoach.course.CourseRepository
import dev.rowcoach.course.TrackFix
import dev.rowcoach.current.CourseCurrentModel
import dev.rowcoach.current.CurrentFusion
import dev.rowcoach.current.DriftToU
import dev.rowcoach.current.PassPairEstimator
import dev.rowcoach.current.ShapeLearner
import dev.rowcoach.current.UEstimate
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionDao
import dev.rowcoach.data.SessionEntity
import dev.rowcoach.data.SettingsRepo
import dev.rowcoach.physics.DriftCalibrator
import dev.rowcoach.physics.Fix
import dev.rowcoach.physics.SpeedEstimator
import dev.rowcoach.physics.Vec2
import dev.rowcoach.sensors.StrokeDetector
import dev.rowcoach.workout.Progress
import dev.rowcoach.workout.WState
import dev.rowcoach.workout.Workout
import dev.rowcoach.workout.WorkoutEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

sealed interface CalState {
    data object Idle : CalState
    data class Running(val elapsedSec: Double, val totalSec: Int, val fixes: Int) : CalState
    /**
     * Drift finished. On a course, [alongRiverMps] is the part that's current (flowing
     * downstream, +) and [crossRiverMps] the sideways part, mostly wind (#14).
     */
    data class Done(
        val result: DriftCalibrator.Result,
        val alongRiverMps: Double? = null,
        val crossRiverMps: Double? = null,
    ) : CalState
}

data class RowLive(
    val active: Boolean = false,
    val hasFix: Boolean = false,
    val accuracyM: Float? = null,
    val groundSpeed: Double = 0.0,
    val waterSpeed: Double = 0.0,
    val spm: Double? = null,
    val groundDistanceM: Double = 0.0,
    val waterDistanceM: Double = 0.0,
    val strokes: Double = 0.0,
    val elapsedSec: Double = 0.0,
    val recording: Boolean = false,
    val current: Vec2? = null,
    val currentStdErr: Double? = null,
    val cal: CalState = CalState.Idle,
    val workout: WState = WState.Idle(),
    /** Course recording in progress (phase IDLE when not recording). */
    val recorder: CourseRecorder.State = CourseRecorder.State(),
    /** Name and length of the active course, if one is set. */
    val courseName: String? = null,
    val courseLengthM: Double? = null,
    /** Landmarks of the active course, for the course strip and mark distances (#17). */
    val courseLandmarks: List<dev.rowcoach.course.Landmark> = emptyList(),
    /** Message after saving a course or a failed attempt, shown once by the UI. */
    val courseMessage: String? = null,
    /** Where the boat is on the active course (#13), or null with no course / no fix yet. */
    val coursePos: CoursePosition? = null,
    /**
     * Distance since recording started, measured along the river while on the course and by GPS
     * while off it. Pieces use this when a course is active.
     */
    val trackDistanceM: Double = 0.0,
    /** Today's river-aligned current speed U ± σ and what it's based on (#14); null without a course. */
    val riverCurrent: UEstimate? = null,
    /** Cross-river push measured by the last drift on the course — mostly wind. */
    val windPushMps: Double? = null,
    /** Latest OPW gauge reading (#16), possibly stale (check [GaugeState.isStale]). */
    val gauge: dev.rowcoach.gauge.GaugeState? = null,
    /** Highest gauge level in any logged session, to flag unusual water. */
    val maxLoggedGaugeM: Double? = null,
    /** Raw sensor capture running for this session (#2), or null. */
    val capture: CaptureLive? = null,
)

/**
 * Owns GNSS + accelerometer while on the water. All sensor callbacks run on one background
 * thread so the estimators need no locking; the UI observes [state].
 */
class RowController(
    private val ctx: Context,
    private val dao: SessionDao,
    private val settings: SettingsRepo,
    private val scope: CoroutineScope,
    private val courses: CourseRepository,
    private val gauge: dev.rowcoach.gauge.GaugeRepository,
) {
    private val _state = MutableStateFlow(RowLive())
    val state: StateFlow<RowLive> = _state

    private val estimator = SpeedEstimator()
    private val strokes = StrokeDetector()
    private val calibrator = DriftCalibrator()
    private val engine = WorkoutEngine()
    private val beeper = Beeper()
    private var settingsJob: Job? = null
    private var lastProg: Progress? = null
    private var workoutName: String? = null
    private val recorder = CourseRecorder()
    /** Active course, loaded on the sensor thread when the setting changes. */
    private var course: Course? = null
    private var courseId: String? = null
    private var tracker: CourseTracker? = null
    /** River-aligned current (#14): fusion of drifts and pass pairs, per course. */
    private var fusion = CurrentFusion()
    private var passPairs: PassPairEstimator? = null
    /** Starting estimate of U from the gauge level, re-applied whenever the fusion is reset. */
    private var gaugePrior: UEstimate? = null
    private var fetchGauge = true

    /** Gauge every 30 min while on the water; the network call runs on IO, results on the sensor thread. */
    private val gaugeTicker = object : Runnable {
        override fun run() {
            if (fetchGauge) refreshGauge()
            handler?.postDelayed(this, 30 * 60 * 1000L)
        }
    }

    private fun refreshGauge() {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val g = gauge.refresh() ?: return@launch
            val c = course
            val fit = c?.let { dao.levelCurrentPoints(it.id) }
                ?.map { dev.rowcoach.current.LevelCurrentModel.Point(it.levelM, it.u, it.sigma) }
                ?.let(dev.rowcoach.current.LevelCurrentModel::fit)
            val prior = g.levelM?.takeIf { !g.isStale(System.currentTimeMillis()) }?.let { fit?.predict(it) }
            val maxLogged = dao.maxLoggedGaugeLevel()
            handler?.post {
                gaugePrior = prior
                fusion.prior = prior
                _state.update { it.copy(gauge = g, maxLoggedGaugeM = maxLogged) }
                refreshRiverCurrent(tracker?.position?.takeIf { it.onCourse }?.chainageM)
            }
        }
    }
    /** Raw sensor capture (#2): enabled in Settings, runs while a session records. Sensor thread only. */
    private var captureEnabled = false
    private var rawCapture: RawCapture? = null
    private val captureTicker = object : Runnable {
        override fun run() {
            val c = rawCapture ?: return
            _state.update { it.copy(capture = c.tick()) }
            handler?.postDelayed(this, 5_000)
        }
    }

    /** Hybrid distance (course while on course, GPS while off) and the last values it was built from. */
    private var trackDist = 0.0
    private var lastCourseDist: Double? = null
    private var lastGpsDist: Double? = null

    /** 4 Hz clock for the workout engine, so rests and timed pieces end on time between fixes. */
    private val ticker = object : Runnable {
        override fun run() {
            runEngine { engine.update(it) }
            handler?.postDelayed(this, 250)
        }
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val lm by lazy { ctx.getSystemService(LocationManager::class.java) }
    private val sm by lazy { ctx.getSystemService(SensorManager::class.java) }

    // Recording state (touched only on the sensor thread).
    private var sessionId: Long? = null
    private var recordStartT: Double? = null
    private var recordStartWall = 0L
    private val pending = mutableListOf<SampleEntity>()
    private var calStartT: Double? = null
    private var calTotal = 30
    private var lastFixT = 0.0

    private val locationListener = LocationListener { onLocation(it) }
    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val t = e.timestamp / 1e9
            if (strokes.add(t, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())) {
                _state.update { it.copy(spm = strokes.spm, strokes = strokes.strokeCount) }
            }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (thread != null) return
        applySettings(runBlocking { settings.flow.first() })
        val t = HandlerThread("rowcoach-sensors").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        val req = LocationRequest.Builder(1000L)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(0L)
            .build()
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, req, { r -> h.post(r) }, locationListener)
        sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
            sm.registerListener(sensorListener, it, 10_000, h) // ~100 Hz
        }
        h.postDelayed(ticker, 250)
        h.post(gaugeTicker)
        settingsJob = scope.launch { settings.flow.collect { s -> handler?.post { applySettings(s) } } }
        _state.update { it.copy(active = true) }
    }

    /** Sensor thread only. */
    private fun applySettings(s: dev.rowcoach.data.AppSettings) {
        estimator.smoothingSec = s.smoothingSec
        calTotal = s.driftSeconds
        engine.useWaterDistance = s.pieceUsesWater
        beeper.enabled = s.beeps
        fetchGauge = s.fetchGauge
        captureEnabled = s.recordRawSensors
        if (s.activeCourseId != courseId) {
            courseId = s.activeCourseId
            course = s.activeCourseId?.let { courses.get(it) }
            tracker = course?.let(::CourseTracker)
            resetRiverCurrent()
            lastCourseDist = null
            // The piece-distance basis may have changed (GPS <-> along-river); don't let the
            // "never go backwards" clamp hold the old basis.
            lastProg = null
            val c = course
            _state.update { it.copy(courseName = c?.name, courseLengthM = c?.lengthM, courseLandmarks = c?.landmarks.orEmpty()) }
        }
    }

    fun stop() {
        val h = handler ?: return
        lm.removeUpdates(locationListener)
        sm.unregisterListener(sensorListener)
        settingsJob?.cancel(); settingsJob = null
        h.removeCallbacks(ticker)
        h.removeCallbacks(gaugeTicker)
        h.post {
            finishRecordingOnThread()
            engine.dismiss()
            beeper.release()
            lastProg = null
            estimator.reset(); strokes.reset(); calStartT = null; lastFixT = 0.0
            tracker?.reset(); lastCourseDist = null; lastGpsDist = null; trackDist = 0.0
            _state.update { RowLive(current = it.current, currentStdErr = it.currentStdErr) }
        }
        thread?.quitSafely()
        thread = null; handler = null
    }

    // ---- Recording -------------------------------------------------------------------------

    fun startRecording() = handler?.post { startRecordingOnThread() }

    private fun startRecordingOnThread() {
        if (recordStartT != null) return
        recordStartT = lastFixT.takeIf { it > 0 } ?: (System.nanoTime() / 1e9)
        recordStartWall = System.currentTimeMillis()
        estimator.resetDistance()
        strokes.resetCount()
        lastProg = null
        trackDist = 0.0
        _state.update { it.copy(recording = true, elapsedSec = 0.0, groundDistanceM = 0.0, waterDistanceM = 0.0, strokes = 0.0) }
        val c = estimator.current
        // Synchronous on the sensor thread (not main) so samples always have a session id.
        sessionId = runBlocking {
            dao.insert(
                SessionEntity(
                    startMs = recordStartWall,
                    currentSpeed = c.norm, currentTowardsDeg = c.bearingDeg,
                ),
            )
        }
        if (captureEnabled) startCapture(sessionId!!)
    }

    private fun startCapture(id: Long) {
        val h = handler ?: return
        val c = runCatching { RawCapture(ctx, sm, h, id, recordStartWall) }
            .onFailure { android.util.Log.e("RowCoach", "Raw capture failed to start", it) }
            .getOrNull() ?: return
        rawCapture = c
        c.start()
        _state.update { it.copy(capture = c.live) }
        h.postDelayed(captureTicker, 5_000)
    }

    /** Unregisters the capture's sensors; the file is finished off the sensor thread. */
    private fun stopCapture() {
        val c = rawCapture ?: return
        rawCapture = null
        handler?.removeCallbacks(captureTicker)
        val w = c.stop()
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { w.close() }
        _state.update { it.copy(capture = null) }
    }

    /** Cox's MARK button: flags this moment in the raw capture ("that stroke felt checked"). */
    fun markStroke() = handler?.post {
        val c = rawCapture ?: return@post
        _state.update { it.copy(capture = c.mark()) }
    }

    fun stopRecording() = handler?.post { finishRecordingOnThread() }

    private fun finishRecordingOnThread() {
        val start = recordStartT ?: return
        // Keep any piece in progress before the session closes.
        if (engine.isRunning) runEngine { engine.endWorkout(it) }
        learnCurrentShape()
        val riverU = _state.value.riverCurrent
        val rowedCourse = course?.id
        val g = _state.value.gauge
        val id = sessionId
        flush()
        val st = _state.value
        stopCapture()
        recordStartT = null
        sessionId = null
        _state.update { it.copy(recording = false) }
        if (id == null) return
        val c = estimator.current
        val duration = lastFixT - start
        scope.launch {
            val s = dao.session(id) ?: return@launch
            dao.update(
                s.copy(
                    endMs = System.currentTimeMillis(),
                    durationSec = duration,
                    distanceM = st.groundDistanceM,
                    waterDistanceM = st.waterDistanceM,
                    strokes = st.strokes.toInt(),
                    avgSpm = if (duration > 0) st.strokes / duration * 60 else null,
                    currentSpeed = c.norm,
                    currentTowardsDeg = c.bearingDeg,
                    riverU = riverU?.u,
                    riverUSigma = riverU?.sigma,
                    riverUMethod = riverU?.method?.name,
                    courseId = rowedCourse,
                    gaugeLevelM = g?.levelM,
                    gaugeTempC = g?.tempC,
                    gaugeTimeMs = g?.levelTimeMs,
                ),
            )
        }
    }

    private fun flush() {
        val id = sessionId ?: return
        if (pending.isEmpty()) return
        val batch = pending.map { it.copy(sessionId = id) }
        pending.clear()
        scope.launch { dao.insertSamples(batch) }
    }

    // ---- Workouts & pieces -------------------------------------------------------------------

    /** Totals now, extrapolated from the last fix so distance moves smoothly between fixes. */
    private fun progressNow(): Progress {
        val t = SystemClock.elapsedRealtimeNanos() / 1e9
        val es = estimator.state
        val dt = if (lastFixT > 0) (t - lastFixT).coerceIn(0.0, 1.5) else 0.0
        val useTrack = tracker != null
        val alongSpeed = _state.value.coursePos?.takeIf { it.onCourse }?.alongRiverMps?.let(Math::abs) ?: es.groundSpeed
        var g = if (useTrack) trackDist + alongSpeed * dt else es.groundDistanceM + es.groundSpeed * dt
        var w = es.waterDistanceM + es.waterSpeed * dt
        // A new fix may land slightly behind the extrapolation; never let distance go backwards.
        lastProg?.let { lp ->
            if (g < lp.groundM) g = lp.groundM
            if (w < lp.waterM) w = lp.waterM
        }
        return Progress(t, g, w, strokes.strokeCount).also { lastProg = it }
    }

    /** Run an engine action, then play cues, save finished pieces and publish state. */
    private fun runEngine(action: (Progress) -> Unit) {
        action(progressNow())
        engine.cues.forEach(beeper::play)
        engine.cues.clear()
        val id = sessionId
        val start = recordStartT
        if (engine.finished.isNotEmpty()) {
            val done = engine.finished.toList()
            engine.finished.clear()
            if (id != null && start != null) {
                val name = workoutName
                scope.launch {
                    done.forEach { r ->
                        dao.insertPiece(
                            PieceEntity(
                                sessionId = id, idx = r.index, workoutName = name, kind = r.interval.kind.name,
                                target = r.interval.amount, startElapsedSec = r.startT - start,
                                durationSec = r.durationSec, groundM = r.groundM, waterM = r.waterM, strokes = r.strokes,
                            ),
                        )
                    }
                }
            }
        }
        val ws = engine.state
        val prev = _state.value.workout
        if (prev != ws) {
            rawCapture?.let { c ->
                val wasWork = prev as? WState.Work
                val isWork = ws as? WState.Work
                if (wasWork != null && wasWork.index != isWork?.index) c.marker(CaptureFormat.Marker.PIECE_END, wasWork.index)
                if (isWork != null && isWork.index != wasWork?.index) c.marker(CaptureFormat.Marker.PIECE_START, isWork.index)
            }
            _state.update { it.copy(workout = ws) }
        }
    }

    fun armWorkout(w: Workout) = handler?.post { workoutName = w.name; runEngine { engine.arm(w) } }

    fun goWorkout(countdownSec: Int) = handler?.post {
        startRecordingOnThread()
        runEngine { engine.go(it, countdownSec) }
    }

    fun openPiece() = handler?.post {
        startRecordingOnThread()
        workoutName = null
        runEngine { engine.openPiece(it) }
    }

    fun endPiece() = handler?.post { runEngine { engine.endPiece(it) } }
    fun skipRest() = handler?.post { runEngine { engine.skipRest(it) } }
    fun endWorkout() = handler?.post { runEngine { engine.endWorkout(it) } }
    fun dismissWorkout() = handler?.post { runEngine { engine.dismiss() } }

    // ---- Course recording (#12) -------------------------------------------------------------

    private fun publishRecorder() = _state.update { it.copy(recorder = recorder.state) }

    fun beginCourseRecording(mode: CourseRecorder.Mode) = handler?.post { recorder.begin(mode); publishRecorder() }
    fun markBoathouse() = handler?.post { recorder.markBoathouse(); publishRecorder() }
    fun markSpin() = handler?.post { recorder.markSpin(); publishRecorder() }
    fun addCourseMark(name: String) = handler?.post { recorder.addMark(name); publishRecorder() }
    fun cancelCourseRecording() = handler?.post { recorder.cancel(); publishRecorder() }

    /** Builds and saves the course, then makes it the active one. */
    fun finishCourseRecording(id: String, name: String) = handler?.post {
        val built = recorder.finish(id, name, existing = courses.get(id))
        if (built == null) {
            _state.update { it.copy(courseMessage = "Lane too short to save — keep rowing, then finish again.") }
            return@post
        }
        val saved = courses.save(built)
        course = saved
        tracker = CourseTracker(saved)
        resetRiverCurrent()
        lastCourseDist = null
        courseId = saved.id
        _state.update {
            it.copy(
                recorder = recorder.state, courseName = saved.name, courseLengthM = saved.lengthM,
                courseLandmarks = saved.landmarks,
                courseMessage = "Saved ${saved.name} (v${saved.version}, %.0f m)".format(saved.lengthM),
            )
        }
        scope.launch { settings.setActiveCourse(saved.id) }
    }

    fun clearCourseMessage() = _state.update { it.copy(courseMessage = null) }

    /**
     * Adds this fix's progress to the hybrid distance: along-river progress while on the course
     * (no steering weave, no GPS zig-zag), GPS distance while off it, so the total never jumps when
     * the boat leaves or rejoins the course.
     */
    private fun updateTrackDistance(cp: CoursePosition?, gpsDist: Double) {
        val prevGps = lastGpsDist
        lastGpsDist = gpsDist
        if (cp == null) { lastCourseDist = null; return }
        val prevCourse = lastCourseDist
        lastCourseDist = cp.courseDistanceM
        if (recordStartT == null) return
        trackDist += when {
            cp.onCourse && prevCourse != null -> (cp.courseDistanceM - prevCourse).coerceAtLeast(0.0)
            prevGps != null -> (gpsDist - prevGps).coerceAtLeast(0.0)
            else -> 0.0
        }
    }

    // ---- Drift calibration -----------------------------------------------------------------

    fun startCalibration() = handler?.post {
        calibrator.reset()
        calStartT = null
        rawCapture?.marker(CaptureFormat.Marker.DRIFT_START)
        _state.update { it.copy(cal = CalState.Running(0.0, calTotal, 0)) }
    }

    fun cancelCalibration() = handler?.post {
        if (_state.value.cal is CalState.Running) rawCapture?.marker(CaptureFormat.Marker.DRIFT_END)
        calStartT = null
        _state.update { it.copy(cal = CalState.Idle) }
    }

    fun acceptCalibration(r: DriftCalibrator.Result) = handler?.post {
        val c = course
        val pos = tracker?.position
        if (c != null && pos != null && pos.onCourse) {
            // On the course: the drift measures today's U; direction comes from the river (#14).
            val d = DriftToU.estimate(r, pos.chainageM, c, ShapeLearner.currentShape(c))
            fusion.addDrift(d.estimate, lastFixT)
            _state.update { it.copy(windPushMps = d.crossRiverMps, cal = CalState.Idle) }
            refreshRiverCurrent(pos.chainageM)
        } else {
            estimator.current = r.current
            _state.update { it.copy(current = r.current, currentStdErr = r.stdErr, cal = CalState.Idle) }
        }
    }

    fun clearCurrent() = handler?.post {
        estimator.current = Vec2.ZERO
        fusion.clearDrifts()
        _state.update { it.copy(current = null, currentStdErr = null, riverCurrent = null, windPushMps = null) }
    }

    private fun resetRiverCurrent() {
        fusion = CurrentFusion().also { it.prior = gaugePrior }
        passPairs = course?.let { PassPairEstimator(it, ShapeLearner.currentShape(it)) }
        _state.update { it.copy(riverCurrent = null, windPushMps = null) }
    }

    /**
     * Re-evaluates today's U and sets the current vector used for water speed to the river's
     * current at [chainageM] (direction from the course, speed U·k(s)). Off course, the last
     * on-course value is kept.
     */
    private fun refreshRiverCurrent(chainageM: Double?) {
        val c = course ?: return
        val u = fusion.estimate(lastFixT, passPairs?.estimate(lastFixT))
        _state.update { it.copy(riverCurrent = u) }
        if (u == null || chainageM == null) return
        val v = CourseCurrentModel(c, u.u, ShapeLearner.currentShape(c)).currentAt(chainageM)
        estimator.current = v
        _state.update { it.copy(current = v, currentStdErr = u.sigma) }
    }

    /** End of session: teach the course where the current runs faster/slower (#14). */
    private fun learnCurrentShape() {
        val c = course ?: return
        val pairs = passPairs?.pairs.orEmpty()
        val u = fusion.estimate(lastFixT, passPairs?.estimate(lastFixT))?.u ?: return
        val learned = ShapeLearner.learn(c, u, pairs)
        if (learned !== c) {
            course = courses.save(learned, bumpVersion = false)
        }
        // Each session's pairs teach the shape once: start the next session with a fresh
        // estimator (using the updated shape), or its learning would re-count these pairs.
        passPairs = course?.let { PassPairEstimator(it, ShapeLearner.currentShape(it)) }
    }

    // ---- GNSS --------------------------------------------------------------------------------

    private fun onLocation(loc: Location) {
        val t = loc.elapsedRealtimeNanos / 1e9
        if (t <= lastFixT) return
        lastFixT = t
        rawCapture?.gnss(loc)
        val speed = if (loc.hasSpeed()) loc.speed.toDouble() else null
        val bearingOk = loc.hasBearing() && (speed ?: 0.0) >= 0.3 &&
            (!loc.hasBearingAccuracy() || loc.bearingAccuracyDegrees < 45f)
        val fix = Fix(
            tSec = t, lat = loc.latitude, lon = loc.longitude,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 10.0,
            speed = speed,
            bearingDeg = if (bearingOk) loc.bearing.toDouble() else null,
        )

        // Calibration.
        var cal = _state.value.cal
        val drifting = cal is CalState.Running
        if (cal is CalState.Running) {
            val t0 = calStartT ?: t.also { calStartT = it }
            calibrator.add(
                DriftCalibrator.Sample(
                    t, fix.lat, fix.lon, fix.accuracyM,
                    if (speed != null && fix.bearingDeg != null) Vec2.fromSpeedBearing(speed, fix.bearingDeg) else null,
                ),
            )
            val el = t - t0
            cal = if (el >= cal.totalSec) {
                calStartT = null
                rawCapture?.marker(CaptureFormat.Marker.DRIFT_END)
                val res = calibrator.result()
                val c = course; val pos = tracker?.position
                if (c != null && pos != null && pos.onCourse) {
                    val d = DriftToU.estimate(res, pos.chainageM, c, ShapeLearner.currentShape(c))
                    CalState.Done(res, d.alongRiverMps, d.crossRiverMps)
                } else CalState.Done(res)
            } else {
                CalState.Running(el, cal.totalSec, calibrator.count)
            }
        }

        if (recorder.state.phase != CourseRecorder.Phase.IDLE) {
            recorder.onFix(TrackFix(t, loc.latitude, loc.longitude, fix.accuracyM))
            publishRecorder()
        }

        // Course position first, so the current used for this fix is the river's current here.
        val cp = tracker?.update(TrackFix(t, loc.latitude, loc.longitude, fix.accuracyM))
        if (cp != null) {
            passPairs?.update(t, cp.chainageM, cp.alongRiverMps, strokes.spm, cp.heading, cp.onCourse)
            refreshRiverCurrent(cp.chainageM.takeIf { cp.onCourse })
        }
        val s = estimator.update(fix)
        updateTrackDistance(cp, s.groundDistanceM)
        val start = recordStartT
        val elapsed = if (start != null) t - start else 0.0
        _state.update {
            it.copy(
                hasFix = true,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                groundSpeed = s.groundSpeed,
                waterSpeed = s.waterSpeed,
                groundDistanceM = s.groundDistanceM,
                waterDistanceM = s.waterDistanceM,
                elapsedSec = elapsed,
                cal = cal,
                coursePos = cp,
                trackDistanceM = trackDist,
            )
        }

        if (start != null) {
            val c = estimator.current
            pending += SampleEntity(
                sessionId = 0,
                tMs = loc.time,
                elapsedSec = elapsed,
                lat = loc.latitude, lon = loc.longitude,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                groundSpeed = s.groundSpeed,
                waterSpeed = s.waterSpeed,
                spm = strokes.spm,
                distanceM = s.groundDistanceM,
                waterDistanceM = s.waterDistanceM,
                currentE = c.e, currentN = c.n,
                drifting = drifting,
                piece = (engine.state as? WState.Work)?.index,
                chainageM = cp?.chainageM,
                crossTrackM = cp?.crossFromCentreM,
                lane = cp?.lane?.name,
                onCourse = cp?.onCourse,
            )
            if (pending.size >= 10) flush()
        }
    }
}
