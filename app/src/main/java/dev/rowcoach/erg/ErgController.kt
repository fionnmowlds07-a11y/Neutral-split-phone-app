package dev.rowcoach.erg

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import dev.rowcoach.data.ErgStrokeEntity
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionDao
import dev.rowcoach.data.SessionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID

enum class Link { OFF, BLUETOOTH_OFF, SCANNING, CONNECTING, CONNECTED, RECONNECTING }

data class ErgUi(
    val link: Link = Link.OFF,
    val deviceName: String? = null,
    val found: List<FoundPm5> = emptyList(),
    val live: ErgLive = ErgLive(),
    /** This drive, the last one and recent averages (#35). */
    val drive: DriveLive = DriveLive(),
    /** Id of the session being recorded, or the last one finished on this screen. */
    val sessionId: Long? = null,
)

/**
 * Owns the PM5 link and records erg sessions. Bluetooth callbacks, the session logic and the
 * 1 Hz sampler all run on one thread, like RowController on the water.
 */
class ErgController(
    private val ctx: Context,
    private val dao: SessionDao,
    private val scope: CoroutineScope,
) : Pm5Client.Listener {
    private val _state = MutableStateFlow(ErgUi())
    val state: StateFlow<ErgUi> = _state

    private val prefs by lazy { ctx.getSharedPreferences("erg", Context.MODE_PRIVATE) }
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var client: Pm5Client? = null
    private var session = ErgSession()
    private var drive = DriveTracker()
    /** Phone-clock start of the session being recorded, and the next stroke's index in it. */
    private var sessionStartT: Double? = null
    private var strokeIdx = 0

    /** Address of the PM5 the rower chose; reconnect to it whenever the link drops. */
    private var target: String? = null
    /** The link to [target] has been up at least once (else a drop means "still connecting"). */
    private var wasReady = false
    private var sessionId: Long? = null
    private var lastFinishedId: Long? = null
    private val pending = mutableListOf<SampleEntity>()

    private fun now() = SystemClock.elapsedRealtime() / 1000.0

    private val sampler = object : Runnable {
        override fun run() {
            session.sample(now())?.let { s ->
                pending += SampleEntity(
                    sessionId = 0, tMs = System.currentTimeMillis(), elapsedSec = s.elapsedSec,
                    groundSpeed = s.speedMps, spm = s.spm?.toDouble(), distanceM = s.distanceM,
                    piece = s.piece, watts = s.watts, heartRate = s.heartRate,
                )
                if (pending.size >= 10) flush()
            }
            handler?.postDelayed(this, 1000)
        }
    }

    /** Called when the erg screen opens: scan, and reconnect to the last PM5 when it shows up. */
    fun open() {
        if (thread != null) return
        val t = HandlerThread("rowcoach-erg").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        client = Pm5Client(ctx, h, this)
        h.post {
            session = ErgSession()
            drive = DriveTracker()
            _state.value = ErgUi()
            scan()
        }
        h.postDelayed(sampler, 1000)
    }

    /** Leaving the erg: end any session and drop the link. */
    fun close() {
        val h = handler ?: return
        h.removeCallbacks(sampler)
        h.post {
            session.end(now())
            drain()
            flush()
            target = null
            client?.stopScan()
            client?.close()
            client = null
            _state.value = ErgUi()
        }
        // Wait for the close to finish, so reopening the screen straight away can't have this
        // close land on the new link.
        thread?.let { it.quitSafely(); it.join(CLOSE_WAIT_MS) }
        thread = null; handler = null
    }

    fun rescan() = handler?.post {
        if (target == null) { _state.update { it.copy(found = emptyList()) }; scan() }
    }

    fun connect(pm5: FoundPm5) = handler?.post { connectNow(pm5) }

    private fun connectNow(pm5: FoundPm5) {
        prefs.edit().putString(KEY_ADDRESS, pm5.address).apply()
        target = pm5.address
        wasReady = false
        client?.stopScan()
        _state.update { it.copy(link = Link.CONNECTING, deviceName = pm5.name) }
        client?.connect(pm5.address)
    }

    /** Disconnect on purpose; forget the PM5 so it doesn't reconnect by itself. */
    fun disconnect() = handler?.post {
        session.end(now()); drain()
        target = null
        prefs.edit().remove(KEY_ADDRESS).apply()
        client?.close()
        _state.update { it.copy(link = Link.OFF, deviceName = null, found = emptyList(), live = session.live) }
        scan()
    }

    /** End the recorded session in the app (the PM5 can keep going; it won't be re-recorded). */
    fun endSession() = handler?.post { session.end(now()); drain(); publish() }

    private fun scan() {
        val c = client ?: return
        if (!c.bluetoothOn) {
            _state.update { it.copy(link = Link.BLUETOOTH_OFF) }
            handler?.postDelayed({ if (target == null && client != null) scan() }, 2000)
            return
        }
        c.startScan()
        _state.update { it.copy(link = Link.SCANNING) }
    }

    // ---- Pm5Client.Listener (on the erg thread) ------------------------------------------------

    override fun onFound(pm5: FoundPm5) {
        if (target != null) return
        val list = (_state.value.found.filter { it.address != pm5.address } + pm5).sortedByDescending { it.rssi }
        _state.update { it.copy(found = list) }
        // On this thread, so the next scan result already sees the target and doesn't connect again.
        if (pm5.address == prefs.getString(KEY_ADDRESS, null)) connectNow(pm5)
    }

    override fun onReady(name: String) {
        wasReady = true
        _state.update { it.copy(link = Link.CONNECTED, deviceName = name) }
    }

    override fun onDisconnected(status: Int) {
        val address = target ?: return
        // Keep the session open: the PM5 keeps counting, and its totals catch up on reconnect.
        _state.update { it.copy(link = if (wasReady) Link.RECONNECTING else Link.CONNECTING) }
        handler?.postDelayed({ if (target == address) client?.connect(address) }, RECONNECT_MS)
    }

    override fun onPacket(uuid: UUID, bytes: ByteArray) {
        val t = now()
        when (uuid) {
            Pm5.GENERAL_STATUS -> Pm5.generalStatus(bytes)?.let { session.onGeneral(it, t) }
            Pm5.ADDITIONAL_STATUS -> Pm5.additionalStatus(bytes)?.let { session.onAdditional(it, t) }
            Pm5.ADDITIONAL_STATUS_2 -> Pm5.additionalStatus2(bytes)?.let { session.onAdditional2(it) }
            Pm5.STROKE_DATA -> Pm5.strokeData(bytes)?.let {
                session.onStroke(it, t)
                drive.onStroke(it, sessionStartT?.let { s -> t - s } ?: 0.0, session.live.spm)
            }
            Pm5.ADDITIONAL_STROKE_DATA -> Pm5.additionalStrokeData(bytes)?.let { session.onStrokePower(it, t); drive.onPower(it) }
            Pm5.FORCE_CURVE -> Pm5.forceCurvePacket(bytes)?.let { drive.onCurvePacket(it) }
            Pm5.SPLIT_DATA -> Pm5.splitData(bytes)?.let { session.onSplit(it, t) }
            Pm5.ADDITIONAL_SPLIT_DATA -> Pm5.additionalSplitData(bytes)?.let { session.onSplit2(it) }
            Pm5.WORKOUT_SUMMARY -> Pm5.workoutSummary(bytes)?.let { session.onSummary(it, t) }
        }
        drain()
        storeStrokes()
        publish()
    }

    private fun publish() {
        val live = session.live
        val d = drive.live
        _state.update { it.copy(live = live, drive = d, sessionId = sessionId ?: lastFinishedId) }
    }

    /** Saves finished strokes to the session being recorded; outside a session they're only shown. */
    private fun storeStrokes() {
        if (drive.finished.isEmpty()) return
        val done = drive.finished.toList()
        drive.finished.clear()
        val id = sessionId ?: return
        val rows = done.map { d ->
            ErgStrokeEntity(
                sessionId = id, idx = strokeIdx++, elapsedSec = d.t, driveLengthM = d.driveLengthM,
                driveTimeSec = d.driveTimeSec, recoveryTimeSec = d.recoveryTimeSec, strokeDistanceM = d.strokeDistanceM,
                peakForceLbs = d.peakForceLbs, avgForceLbs = d.avgForceLbs, workJ = d.workJ, watts = d.watts, spm = d.spm,
                curve = d.curve.joinToString(",") { "%.0f".format(it) },
            )
        }
        scope.launch { dao.insertErgStrokes(rows) }
    }

    // ---- Recording -----------------------------------------------------------------------------

    private fun drain() {
        if (session.events.isEmpty()) return
        val events = session.events.toList()
        session.events.clear()
        for (e in events) when (e) {
            is ErgSession.Event.Started -> {
                // Synchronous on the erg thread so samples and pieces always have a session id.
                sessionId = runBlocking {
                    dao.insert(
                        SessionEntity(
                            startMs = System.currentTimeMillis(),
                            kind = SessionEntity.KIND_ERG,
                            ergWorkout = session.live.workoutName,
                        ),
                    )
                }
                lastFinishedId = null
                sessionStartT = e.t
                strokeIdx = 0
                // Strokes from before the session (warming up) aren't part of it.
                drive.finished.clear()
            }
            is ErgSession.Event.Piece -> {
                val id = sessionId ?: continue
                val p = e.piece
                val name = session.live.workoutName
                scope.launch {
                    dao.insertPiece(
                        PieceEntity(
                            sessionId = id, idx = p.index, workoutName = name,
                            kind = if (p.isDistance) "DISTANCE" else "TIME", target = p.target,
                            startElapsedSec = p.startSec, durationSec = p.durationSec,
                            groundM = p.distanceM, waterM = p.distanceM, strokes = p.strokes,
                        ),
                    )
                }
            }
            is ErgSession.Event.Finished -> {
                flush()
                drive.flush()
                storeStrokes()
                sessionStartT = null
                val id = sessionId ?: continue
                sessionId = null
                lastFinishedId = id
                val tot = e.totals
                // In order on this thread: the PM5 summary that follows updates this same row.
                runBlocking {
                    val s = dao.session(id) ?: return@runBlocking
                    dao.update(
                        s.copy(
                            endMs = System.currentTimeMillis(),
                            // Work time, so the average split leaves the rests out.
                            durationSec = tot.workSec,
                            distanceM = tot.distanceM,
                            strokes = tot.strokes,
                            avgSpm = tot.avgSpm,
                            ergWorkout = tot.workoutName,
                            avgWatts = tot.avgWatts,
                            calories = tot.calories,
                            avgHeartRate = tot.avgHeartRate,
                            dragFactor = tot.dragFactor,
                        ),
                    )
                }
            }
            is ErgSession.Event.Summary -> {
                val id = lastFinishedId ?: continue
                val w = e.summary
                runBlocking {
                    val s = dao.session(id) ?: return@runBlocking
                    dao.update(
                        s.copy(
                            avgHeartRate = s.avgHeartRate ?: w.avgHeartRate,
                            dragFactor = w.avgDragFactor.takeIf { it > 0 } ?: s.dragFactor,
                            // The PM5's own figures are the reference for the logbook.
                            distanceM = w.distanceM.takeIf { it > 0 } ?: s.distanceM,
                            durationSec = w.elapsedSec.takeIf { it > 0 } ?: s.durationSec,
                            avgSpm = w.avgSpm.takeIf { it > 0 }?.toDouble() ?: s.avgSpm,
                        ),
                    )
                }
            }
        }
    }

    private fun flush() {
        val id = sessionId ?: return
        if (pending.isEmpty()) return
        val batch = pending.map { it.copy(sessionId = id) }
        pending.clear()
        scope.launch { dao.insertSamples(batch) }
    }

    companion object {
        private const val KEY_ADDRESS = "pm5_address"
        private const val RECONNECT_MS = 2000L
        private const val CLOSE_WAIT_MS = 3000L
    }
}
