package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CourseRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun course(id: String = "castleconnell") =
        Course(id, "Castleconnell", upLane = Geo.line(0.0 to 0.0, 0.0 to 1000.0))

    @Test
    fun saveGetListDelete() {
        val repo = CourseRepository(tmp.newFolder("courses"))
        repo.save(course())
        repo.save(course("other"))
        assertEquals("Castleconnell", repo.get("castleconnell")!!.name)
        assertEquals(listOf("castleconnell", "other"), repo.list().map { it.id })
        repo.delete("other")
        assertNull(repo.get("other"))
    }

    @Test
    fun resavingBumpsVersion() {
        val repo = CourseRepository(tmp.newFolder("c"))
        assertEquals(1, repo.save(course()).version)
        assertEquals(2, repo.save(course()).version)
        assertEquals(2, repo.get("castleconnell")!!.version)
    }

    @Test
    fun shapeOnlyUpdatesKeepTheVersion() {
        val repo = CourseRepository(tmp.newFolder("v"))
        repo.save(course())
        val withShape = repo.get("castleconnell")!!.copy(currentShape = List(10) { 1.0 })
        assertEquals(1, repo.save(withShape, bumpVersion = false).version)
        assertEquals(10, repo.get("castleconnell")!!.currentShape!!.size)
    }

    @Test
    fun corruptFileIsSkippedNotFatal() {
        val dir = tmp.newFolder("c")
        val repo = CourseRepository(dir)
        repo.save(course())
        java.io.File(dir, "broken.json").writeText("{not json")
        assertEquals(1, repo.list().size)
    }

    @Test
    fun bundledCourseInstallsOnceAndNeverOverwrites() {
        val repo = CourseRepository(tmp.newFolder("b"))
        val bundled = course().copy(notes = "bundled")
        assertEquals(true, repo.installBundled(bundled))
        // Crew edits it (e.g. renames a mark): version 2.
        repo.save(repo.get("castleconnell")!!.copy(notes = "crew edit"))
        assertEquals(false, repo.installBundled(bundled))
        assertEquals("crew edit", repo.get("castleconnell")!!.notes)
    }

    @Test
    fun rejectsPathLikeIds() {
        val repo = CourseRepository(tmp.newFolder("c"))
        assertThrows(IllegalArgumentException::class.java) { repo.get("../etc") }
    }
}
