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
import kotlinx.coroutines.launch

/** Manual dependency container — the app is small enough not to need DI. */
class RowCoachApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var db: RowDb; private set
    lateinit var settings: SettingsRepo; private set
    lateinit var row: RowController; private set
    lateinit var courses: CourseRepository; private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = RowDb.create(this)
        settings = SettingsRepo(this)
        courses = CourseRepository(java.io.File(filesDir, "courses"))
        row = RowController(this, db.dao(), settings, appScope, courses)
        appScope.launch { db.dao().deleteEmptyUnfinished() }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Active session", NotificationManager.IMPORTANCE_LOW),
        )
    }

    companion object {
        const val CHANNEL = "session"
        lateinit var instance: RowCoachApp; private set
    }
}
