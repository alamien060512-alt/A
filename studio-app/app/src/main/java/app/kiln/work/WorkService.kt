package app.kiln.work

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.kiln.KilnApp
import app.kiln.MainActivity
import app.kiln.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Work that must not be frozen or killed when Kiln leaves the screen: a reply being
 * generated, a model loading, or a file being verified/imported.
 *
 * Without this, Android freezes a backgrounded app's process (cached-app freezer)
 * mid-generation and later reclaims it, which on return looked like a crash or hang.
 * While any such work runs Kiln shows an ongoing notification with a Stop action
 * and holds a partial wake lock; both end the moment the work does.
 */
class WorkService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as KilnApp).stopAllWork()
            return START_NOT_STICKY
        }
        val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Working"
        val n = notification(this, text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
        acquireWakeLock()
        return START_NOT_STICKY
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        // Bounded so a bug can never drain the battery: long replies re-acquire on the next update.
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kiln:work").apply { setReferenceCounted(false); acquire(30 * 60_000L) }
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "work"
        private const val NOTIFICATION_ID = 7
        private const val EXTRA_TEXT = "text"
        private const val ACTION_STOP = "app.kiln.STOP"

        private fun notification(ctx: Context, text: String): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Running work", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while Kiln generates, loads a model or verifies a download."
                })
            }
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            val stop = PendingIntent.getService(ctx, 1, Intent(ctx, WorkService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_kiln)
                .setContentTitle("Kiln")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .build()
        }

        /** Keeps the service in step with [activity]: started while non-null, stopped when null. */
        fun follow(ctx: Context, scope: CoroutineScope, activity: StateFlow<String?>) = scope.launch {
            activity.collectLatest { text ->
                if (text != null) {
                    runCatching {
                        ContextCompat.startForegroundService(ctx, Intent(ctx, WorkService::class.java).putExtra(EXTRA_TEXT, text))
                    } // Starting from the background is refused on Android 12+; the work then runs as before.
                } else {
                    ctx.stopService(Intent(ctx, WorkService::class.java))
                }
            }
        }
    }
}
