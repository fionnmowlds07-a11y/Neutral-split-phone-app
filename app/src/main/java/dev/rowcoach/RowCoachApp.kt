package dev.rowcoach

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import dev.rowcoach.course.CourseRepository
import dev.rowcoach.data.RowDb
import dev.rowcoach.data.SettingsRepo
import dev.rowcoach.service.RowController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Manual dependency container — the app is small enough not to need DI. */
class RowCoachApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var db: RowDb; private set
    lateinit var settings: SettingsRepo; private set
    lateinit var row: RowController; private set
    lateinit var courses: CourseRepository; private set
    lateinit var gauge: dev.rowcoach.gauge.GaugeRepository; private set
    lateinit var erg: dev.rowcoach.erg.ErgController; private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = RowDb.create(this)
        settings = SettingsRepo(this)
        courses = CourseRepository(java.io.File(filesDir, "courses"))
        gauge = dev.rowcoach.gauge.GaugeRepository(
            dev.rowcoach.gauge.HttpGaugeClient("RowCoach/" + packageManager.getPackageInfo(packageName, 0).versionName),
            dev.rowcoach.gauge.PrefsGaugeCache(this),
        )
        row = RowController(this, db.dao(), settings, appScope, courses, gauge)
        erg = dev.rowcoach.erg.ErgController(this, db.dao(), appScope)
        appScope.launch { db.dao().deleteEmptyUnfinished() }
        appScope.launch { installBundledCourse() }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Active session", NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** First launch: put the shipped Castleconnell course on the phone and use it if none is active. */
    private suspend fun installBundledCourse() {
        val bundled = runCatching {
            assets.open("courses/castleconnell.json").bufferedReader().use { dev.rowcoach.course.Course.fromJson(it.readText()) }
        }.getOrNull() ?: return
        // Only activate on the install itself: if the crew later chose "stop using course",
        // relaunching the app must not switch it back on.
        if (courses.installBundled(bundled) && settings.flow.first().activeCourseId == null) {
            settings.setActiveCourse(bundled.id)
        }
    }

    companion object {
        const val CHANNEL = "session"
        lateinit var instance: RowCoachApp; private set
    }
}
