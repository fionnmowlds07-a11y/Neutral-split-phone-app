package dev.rowcoach.course

import java.io.File

/**
 * Courses stored as JSON files (`<id>.json`) in a directory in app storage.
 *
 * Plain files rather than Room: a course is one small document that's replaced as a whole, it's
 * handy to be able to pull it off the phone and commit it, and it keeps the DB schema out of it.
 * Writes go to a temp file then rename, so a crash mid-write never leaves a half course.
 */
class CourseRepository(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(id: String): File {
        require(id.matches(Regex("[a-z0-9][a-z0-9_-]{0,63}"))) { "Bad course id: $id" }
        return File(dir, "$id.json")
    }

    fun list(): List<Course> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .sortedBy { it.name }
        .mapNotNull { runCatching { Course.fromJson(it.readText()) }.getOrNull() }

    fun get(id: String): Course? = file(id).takeIf { it.exists() }?.let { runCatching { Course.fromJson(it.readText()) }.getOrNull() }

    /**
     * Saves [course], bumping its version if one with the same id already exists. Pass
     * [bumpVersion] = false for updates that don't change the geometry (e.g. a learned current
     * shape), so sessions' "rowed on course version N" stays meaningful.
     */
    fun save(course: Course, bumpVersion: Boolean = true): Course {
        val existing = get(course.id)
        val toSave = if (bumpVersion && existing != null && course.version <= existing.version) course.copy(version = existing.version + 1) else course
        val target = file(toSave.id)
        val tmp = File(dir, "${toSave.id}.json.tmp")
        tmp.writeText(toSave.toJson())
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Could not write course ${toSave.id}" }
        }
        return toSave
    }

    fun delete(id: String) = file(id).delete()

    /**
     * Installs a course shipped with the app if this phone doesn't have one with that id yet.
     * A course the crew has recorded, re-recorded or edited is never overwritten.
     * Returns true if it was installed.
     */
    fun installBundled(bundled: Course): Boolean {
        if (file(bundled.id).exists()) return false
        save(bundled)
        return true
    }
}
