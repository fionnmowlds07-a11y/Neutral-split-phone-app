package dev.rowcoach.capture

import dev.rowcoach.course.Json
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/** A parsed capture. [truncated] is true if the file ended mid-stream (app killed, crash). */
class Capture(
    val version: Int,
    val header: Map<String, Any?>,
    val records: List<CaptureRecord>,
    val truncated: Boolean,
) {
    fun ofType(type: Int) = records.filter { it.type == type }
}

/**
 * Reads a capture written by [CaptureWriter], gzipped or not. A file cut off by a crash is read
 * up to its last complete record instead of failing.
 */
object CaptureReader {
    fun read(input: InputStream): Capture {
        val buffered = BufferedInputStream(input)
        buffered.mark(2)
        val gz = buffered.read() == 0x1f && buffered.read() == 0x8b
        buffered.reset()
        val src = if (gz) GZIPInputStream(buffered, 64 * 1024) else buffered

        val start = ByteArray(10)
        src.readFully(start)
        require(start.copyOfRange(0, 4).contentEquals(CaptureFormat.MAGIC)) { "Not a RowCoach capture" }
        val bb = ByteBuffer.wrap(start).order(ByteOrder.LITTLE_ENDIAN)
        val version = bb.getShort(4).toInt() and 0xffff
        require(version <= CaptureFormat.VERSION) { "Capture version $version is newer than this reader" }
        val headerLen = bb.getInt(6)
        require(headerLen in 0..(1 shl 20)) { "Bad header length $headerLen" }
        val headerBytes = ByteArray(headerLen).also { src.readFully(it) }
        @Suppress("UNCHECKED_CAST")
        val header = Json.parse(String(headerBytes, Charsets.UTF_8)) as? Map<String, Any?> ?: emptyMap()

        val records = ArrayList<CaptureRecord>()
        val head = ByteArray(10)
        val headBuf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val body = ByteArray(8 * CaptureFormat.MAX_VALUES)
        val bodyBuf = { ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN) }
        var truncated = false
        while (true) {
            try {
                val first = src.read()
                if (first < 0) break // clean end of stream
                head[0] = first.toByte()
                src.readFully(head, 1, 9)
                val type = head[0].toInt() and 0xff
                val tNs = headBuf.getLong(1)
                val nb = head[9].toInt() and 0xff
                val wide = nb and CaptureFormat.WIDE != 0
                val n = nb and CaptureFormat.MAX_VALUES
                val len = n * if (wide) 8 else 4
                src.readFully(body, 0, len)
                val b = bodyBuf()
                val values = DoubleArray(n) { if (wide) b.getDouble() else b.getFloat().toDouble() }
                records += CaptureRecord(type, tNs, values, wide)
            } catch (e: EOFException) {
                truncated = true; break
            } catch (e: IOException) {
                // An unfinished gzip stream ends with "Unexpected end of ZLIB input stream".
                truncated = true; break
            }
        }
        return Capture(version, header, records, truncated)
    }

    private fun InputStream.readFully(b: ByteArray, off: Int = 0, len: Int = b.size) {
        var o = off
        val end = off + len
        while (o < end) {
            val r = read(b, o, end - o)
            if (r < 0) throw EOFException()
            o += r
        }
    }
}
