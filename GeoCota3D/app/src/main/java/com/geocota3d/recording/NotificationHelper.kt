package com.geocota3d.recording

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.geocota3d.MainActivity
import com.geocota3d.R
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_ID = "recording"
    const val NOTIFICATION_ID = 42

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_recording),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_recording_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun build(context: Context, s: RecordingState): android.app.Notification {
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(a: String, code: Int) = PendingIntent.getService(
            context, code,
            Intent(context, TrackRecordingService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = when (s.status) {
            RecStatus.CALIBRATING -> "Calibrando punto 0 m…"
            RecStatus.RECORDING -> "Grabando track"
            RecStatus.PAUSED -> "Track en pausa"
            RecStatus.SAVING -> "Guardando…"
            RecStatus.IDLE -> "GeoCota 3D"
        }
        val text = buildString {
            append(String.format(Locale.US, "%.2f km", s.distanceM / 1000))
            s.currentRelM?.let { append(String.format(Locale.US, " · %+.1f m", it)) }
            if (s.minRelM != null && s.maxRelM != null) {
                append(String.format(Locale.US, " · mín %+.1f / máx %+.1f", s.minRelM, s.maxRelM))
            }
        }

        val b = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)

        when (s.status) {
            RecStatus.RECORDING -> b.addAction(0, "Pausar", action(TrackRecordingService.ACTION_PAUSE, 1))
            RecStatus.PAUSED -> b.addAction(0, "Reanudar", action(TrackRecordingService.ACTION_RESUME, 2))
            else -> Unit
        }
        if (s.status == RecStatus.RECORDING || s.status == RecStatus.PAUSED) {
            b.addAction(0, "Finalizar y guardar", action(TrackRecordingService.ACTION_STOP, 3))
        }
        return b.build()
    }
}
