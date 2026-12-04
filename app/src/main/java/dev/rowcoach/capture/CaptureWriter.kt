package dev.rowcoach.capture

import dev.rowcoach.course.Json
import java.io.Closeable
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * Streams capture records to a gzip file from its own thread, so the sensor thread only enqueues.
 *
 * Every [flushIntervalMs] the gzip stream is sync-flushed and [sync] is called (fsync on the
 * phone): if the app is killed, [CaptureReader] still reads everything up to the last flush.
 * An I/O error stops the capture (see [error]) without affecting the session.
 */
class CaptureWriter(
    out: OutputStream,
    private val header: Map<String, Any?>,
    private val flushIntervalMs: Long = 1000,
    private val sync: () -> Unit = {},
) : Closeable {
    private val gz = GZIPOutputStream(out, 64 * 1024, true)
    private val queue = LinkedBlockingQueue<CaptureRecord>()
    private val buf = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
    @Volatile private var closed = false
    @Volatile var error: Throwable? = null; private set
    @Volatile var bytesWritten = 0L; private set
    private val thread = Thread(::run, "rowcoach-capture").apply { isDaemon = true; start() }

    /** Queue one record. Safe from any thread; ignored after [close] or an error. */
    fun add(r: CaptureRecord) {
        if (!closed && error == null) queue.put(r)
    }

    fun add(type: Int, tNs: Long, vararg values: Float) =
        add(CaptureRecord(type, tNs, DoubleArray(values.size) { values[it].toDouble() }))

    /** Writes everything queued, finishes the gzip stream and closes the file. Blocks until done. */
    override fun close() {
        if (closed) return
        closed = true
        queue.put(POISON)
        thread.join()
    }

    private fun run() {
        try {
            val h = Json.write(header).toByteArray(Charsets.UTF_8)
            val start = ByteBuffer.allocate(10 + h.size).order(ByteOrder.LITTLE_ENDIAN)
            start.put(CaptureFormat.MAGIC).putShort(CaptureFormat.VERSION.toShort()).putInt(h.size).put(h)
            gz.write(start.array())
            var nextFlush = System.currentTimeMillis() + flushIntervalMs
            while (true) {
                val wait = (nextFlush - System.currentTimeMillis()).coerceAtLeast(0)
                val r = queue.poll(wait, TimeUnit.MILLISECONDS)
                if (r === POISON) break
                if (r != null) put(r)
                if (System.currentTimeMillis() >= nextFlush) {
                    flush()
                    nextFlush = System.currentTimeMillis() + flushIntervalMs
                }
            }
            // Anything queued after the poison pill was added before close() returned to the caller.
            queue.forEach { if (it !== POISON) put(it) }
            drain()
            gz.finish()
            gz.flush()
            sync()
        } catch (t: Throwable) {
            error = t
        } finally {
            runCatching { gz.close() }
        }
    }

    private fun put(r: CaptureRecord) {
        if (buf.remaining() < CaptureFormat.recordSize(r.values.size, r.wide)) drain()
        CaptureFormat.encode(r, buf)
    }

    private fun drain() {
        if (buf.position() == 0) return
        gz.write(buf.array(), 0, buf.position())
        bytesWritten += buf.position()
        buf.clear()
    }

    private fun flush() {
        drain()
        gz.flush() // sync flush: everything so far is decodable
        sync()
    }

    private companion object {
        val POISON = CaptureRecord(-1, 0, DoubleArray(0))
    }
}
