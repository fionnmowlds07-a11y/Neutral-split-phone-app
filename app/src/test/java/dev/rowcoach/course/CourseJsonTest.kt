package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CourseJsonTest {
    @Test
    fun jsonRoundTripsValues() {
        val v = mapOf(
            "s" to "O'Brien\"s \\ bridge\nline",
            "n" to 3.25, "i" to 7, "neg" to -0.000012,
            "b" to true, "z" to null,
            "a" to listOf(1, 2.5, "x", listOf<Any>(), mapOf<String, Any>()),
        )
        @Suppress("UNCHECKED_CAST")
        val back = Json.parse(Json.write(v)) as Map<String, Any?>
        assertEquals("O'Brien\"s \\ bridge\nline", back["s"])
        assertEquals(3.25, back["n"])
        assertEquals(7.0, back["i"])
        assertEquals(-0.000012, back["neg"] as Double, 1e-12)
        assertEquals(true, back["b"])
        assertNull(back["z"])
        assertEquals(listOf(1.0, 2.5, "x", emptyList<Any>(), emptyMap<String, Any>()), back["a"])
    }

    @Test
    fun parsesWhitespaceAndUnicodeEscape() {
        assertEquals(mapOf("k" to "é"), Json.parse(" { \"k\" : \"\\u00e9\" } "))
    }

    @Test
    fun rejectsGarbage() {
        assertThrows(Exception::class.java) { Json.parse("{\"a\":}") }
        assertThrows(Exception::class.java) { Json.parse("[1,2") }
        assertThrows(Exception::class.java) { Json.parse("{} x") }
    }

    @Test
    fun courseRoundTrip() {
        val up = Geo.line(0.0 to 0.0, 10.0 to 1500.0, -30.0 to 3200.0)
        val c = Course(
            id = "castleconnell", name = "Castleconnell – O'Briensbridge", version = 3,
            upLane = up, downLane = null,
            landmarks = listOf(Landmark("Boathouse", 0.0, LandmarkKind.BOATHOUSE), Landmark("Spin", 3201.4, LandmarkKind.SPIN)),
            notes = "Up lane recorded 2026-12",
        )
        val back = Course.fromJson(c.toJson())
        assertEquals(c.id, back.id)
        assertEquals(c.name, back.name)
        assertEquals(3, back.version)
        assertNull(back.downLane)
        assertEquals(c.landmarks, back.landmarks)
        assertEquals(c.notes, back.notes)
        assertEquals(up.length, back.upLane!!.length, 0.2) // 1e-6° rounding ≈ 0.1 m
    }

    @Test
    fun courseNeedsALane() {
        assertThrows(IllegalArgumentException::class.java) { Course("x", "x") }
    }

    @Test
    fun rejectsOtherJson() {
        assertThrows(IllegalArgumentException::class.java) { Course.fromJson("{\"format\":\"gpx\"}") }
    }
}
