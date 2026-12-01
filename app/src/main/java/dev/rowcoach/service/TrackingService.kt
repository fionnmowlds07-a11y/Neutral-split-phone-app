package dev.rowcoach.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import dev.rowcoach.MainActivity
import dev.rowcoach.R
import dev.rowcoach.RowCoachApp

/** Keeps GNSS and the accelerometer alive (screen off, app in background) while on the water. */
class TrackingService : LifecycleService() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ServiceCompat.startForeground(
            this, 1, notification(this, "On the water — GPS active"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rowcoach:tracking")
                .apply { acquire(4 * 60 * 60 * 1000L) }
        }
        RowCoachApp.instance.row.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        RowCoachApp.instance.row.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, TrackingService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, TrackingService::class.java))

        fun notification(ctx: Context, text: String): Notification {
            val pi = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(ctx, RowCoachApp.CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("RowCoach")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build()
        }
    }
}
