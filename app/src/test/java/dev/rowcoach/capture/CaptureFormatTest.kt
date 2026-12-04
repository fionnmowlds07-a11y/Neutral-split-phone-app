package dev.rowcoach.capture

import dev.rowcoach.capture.CaptureFormat.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

class CaptureFormatTest {
    private val header = mapOf("device" to "Pixel 8 Pro", "android" to 17, "sensors" to listOf(mapOf("name" to "ICM45631")))

    private fun write(records: List<CaptureRecord>, h: Map<String, Any?> = header): ByteArray {
        val out = ByteArrayOutputStream()
        CaptureWriter(out, h).use { w -> records.forEach(w::add) }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray) = CaptureReader.read(ByteArrayInputStream(bytes))

    @Test fun roundTripsEveryRecordKind() {
        val recs = listOf(
            CaptureRecord(Type.ACCEL, 1_000_000_123L, doubleArrayOf(0.01, -0.03, 9.81)),
            CaptureRecord(Type.GAME_ROTATION, 1_005_000_000L, doubleArrayOf(0.1, 0.2, 0.3, 0.9)),
            CaptureRecord(Type.GNSS, 1_010_000_000L, DoubleArray(CaptureFormat.Gnss.COUNT) { 52.7123456789 + it }, wide = true),
            CaptureRecord(Type.MARKER, 1_020_000_000L, doubleArrayOf(CaptureFormat.Marker.MARK.toDouble(), 1.0)),
        )
        val c = read(write(recs))
        assertEquals(CaptureFormat.VERSION, c.version)
        assertEquals("Pixel 8 Pro", c.header["device"])
        assertFalse(c.truncated)
        assertEquals(recs.size, c.records.size)
        // f32 values round to float precision; f64 values are exact.
        assertEquals(9.81f.toDouble(), c.records[0].values[2], 0.0)
        assertEquals(1_000_000_123L, c.records[0].tNs)
        assertEquals(recs[2], c.records[2])
        assertEquals(52.7123456789, c.records[2].values[CaptureFormat.Gnss.UTC_MS], 0.0)
        assertEquals(4, c.records[1].values.size)
    }

    @Test fun layoutIsLittleEndianAsDocumented() {
        val raw = GZIPInputStream(ByteArrayInputStream(write(listOf(CaptureRecord(Type.GYRO, 7, doubleArrayOf(1.0, 2.0, 3.0))), emptyMap())))
            .readBytes()
        val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RCAP", String(raw, 0, 4))
        assertEquals(1, b.getShort(4).toInt())
        val hl = b.getInt(6)
        assertEquals("{}", String(raw, 10, hl))
        val r = 10 + hl
        assertEquals(Type.GYRO, raw[r].toInt())
        assertEquals(7L, b.getLong(r + 1))
        assertEquals(3, raw[r + 9].toInt())
        assertEquals(2f, b.getFloat(r + 14))
        assertEquals(r + 10 + 12, raw.size)
    }

    @Test fun unknownTypesAreKeptSoNewerFilesStillRead() {
        val c = read(write(listOf(CaptureRecord(99, 1, doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)), CaptureRecord(Type.ACCEL, 2, doubleArrayOf(0.0, 0.0, 9.8)))))
        assertEquals(listOf(99, Type.ACCEL), c.records.map { it.type })
    }

    @Test fun readsUncompressedFiles() {
        val raw = GZIPInputStream(ByteArrayInputStream(write(listOf(CaptureRecord(Type.ACCEL, 5, doubleArrayOf(1.0, 2.0, 3.0)))))).readBytes()
        assertEquals(1, read(raw).records.size)
    }

    @Test fun writes10kRecordsInOrder() {
        val recs = (0 until 10_000).map { i -> CaptureRecord(Type.ACCEL + i % 5, i * 5_000_000L, doubleArrayOf(i.toDouble(), -i.toDouble(), 9.81)) }
        val c = read(write(recs))
        assertEquals(10_000, c.records.size)
        assertEquals(recs.map { it.tNs }, c.records.map { it.tNs })
        assertEquals(9_999.0, c.records.last().values[0], 0.0)
    }

    @Test fun killedMidSessionStillReadsUpToLastFlush() {
        // The writer is never closed, as if the app were killed; only sync-flushed bytes reach "disk".
        val out = ByteArrayOutputStream()
        var flushes = 0
        val w = CaptureWriter(out, header, flushIntervalMs = 20, sync = { flushes++ })
        repeat(2_000) { w.add(Type.ACCEL, it * 5_000_000L, 0f, 0f, 9.81f) }
        val deadline = System.currentTimeMillis() + 5_000
        while (flushes < 3 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        val c = read(out.toByteArray())
        assertTrue(c.truncated)
        assertEquals(2_000, c.records.size)
        assertEquals("Pixel 8 Pro", c.header["device"])
        w.close()
    }

    @Test fun recordCutInHalfIsDropped() {
        val raw = GZIPInputStream(ByteArrayInputStream(write(List(3) { CaptureRecord(Type.ACCEL, it.toLong(), doubleArrayOf(1.0, 2.0, 3.0)) })))
            .readBytes()
        val c = read(raw.copyOf(raw.size - 5))
        assertTrue(c.truncated)
        assertEquals(2, c.records.size)
    }

    @Test fun addAfterCloseIsIgnored() {
        val out = ByteArrayOutputStream()
        val w = CaptureWriter(out, header)
        w.add(Type.ACCEL, 1, 0f, 0f, 9.8f)
        w.close()
        w.add(Type.ACCEL, 2, 0f, 0f, 9.8f)
        w.close()
        assertNull(w.error)
        assertEquals(1, read(out.toByteArray()).records.size)
    }
}
