package dev.rowcoach.erg

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import dev.rowcoach.RowCoachApp
import dev.rowcoach.service.TrackingService

/** Keeps the PM5 link and the recording alive while the screen is off or another app is open. */
class ErgService : LifecycleService() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, TrackingService.notification(this, "On the erg — PM5 link active"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        RowCoachApp.instance.erg.open()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        RowCoachApp.instance.erg.close()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, ErgService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, ErgService::class.java))
    }
}
