package io.github.max786.sidebook.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import io.github.max786.sidebook.R
import io.github.max786.sidebook.graph

/** Keeps the tab on the screen while other apps are in front. What the tab does is in [Capturing]. */
class CaptureService : Service() {
    private var capturing: Capturing? = null
    private var isSharing = false

    /** Came while the last stretch was still finishing its clip, and begins after it. */
    private var waiting: Intent? = null
    private var lastStart = 0
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        when (intent?.action) {
            BEGIN -> begin(intent)
            STOP -> graph.capture.stop()
        }
        if (capturing == null) stopSelf(startId)
        // Android gives the permission to see the screen for one time only, so a restart is of no use.
        return START_NOT_STICKY
    }

    private fun begin(intent: Intent) {
        // Android wants to know that the screen will be shared before it is.
        isSharing = true
        toForeground()
        // Allowed twice, for example from the app and from the tab. A second one would end the first.
        if (graph.capture.isSharing.value) return
        if (capturing?.isClosing == true) {
            waiting = intent
            return
        }
        val couldShowTab = Access.canShowTab(this)
        val projection = projection(intent) ?: return finish()
        graph.capture.isTabLent = !couldShowTab
        if (!Access.canShowTab(this)) {
            // Should come with the sharing, but this device does not do that.
            projection.stop()
            graph.capture.target.value?.let { startActivity(CaptureActivity.askForTab(this, it)) }
            return finish()
        }
        notifications.cancel(PAUSED)
        val run = capturing ?: Capturing(this, graph).also {
            capturing = it
            graph.capture.running = it
        }
        run.shareScreen(projection)
    }

    private fun projection(intent: Intent): MediaProjection? {
        val consent = IntentCompat.getParcelableExtra(intent, EXTRA_CONSENT, Intent::class.java) ?: return null
        return try {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent)
        } catch (refused: SecurityException) {
            Log.w("Sidebook", "The permission to share the screen was used up", refused)
            null
        }
    }

    internal fun sharingIs(on: Boolean) {
        isSharing = on
        toForeground()
    }

    /** The type has to be repeated in every call, or Android 14 ends the sharing. */
    private fun toForeground() {
        var types = if (isSharing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        // To Android 11, recording the sound of other apps is using the microphone.
        if (isSharing && Build.VERSION.SDK_INT == Build.VERSION_CODES.R) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        ServiceCompat.startForeground(this, RUNNING, runningNotification(), types)
    }

    internal fun updateNotification() = notifications.notify(RUNNING, runningNotification())

    private fun runningNotification(): Notification {
        val name = graph.notes.library.value.nameOf(graph.capture.target.value)
        return NotificationCompat.Builder(this, runningChannel())
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (name == null) "Ready to capture" else "Capturing into $name")
            .setContentText("Tap the tab at the edge of the screen. Hold it for more.")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Find the tab", findTab())
            .addAction(0, "Stop", end())
            .build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, checkNotNull(packageManager.getLaunchIntentForPackage(packageName)), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun findTab(): PendingIntent = PendingIntent.getActivity(this, 0, CaptureActivity.findTab(this), PendingIntent.FLAG_IMMUTABLE)

    private fun end(): PendingIntent =
        PendingIntent.getService(this, 0, Intent(this, CaptureService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)

    /** Offers a page that Android did not let the app open by itself. */
    internal fun offer(page: Intent) {
        val open = PendingIntent.getActivity(this, 1, page, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notifications.notify(
            READY,
            NotificationCompat.Builder(this, channel(READY_CHANNEL, "Page ready", NotificationManager.IMPORTANCE_HIGH))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Your page is ready")
                .setContentText("Tap to write on it")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(NOTICE_MS)
                .build(),
        )
    }

    /** Takes the place of the tab when Android has ended the sharing and does not let the tab stay. */
    internal fun offerToGoOn(target: CaptureTarget) {
        val again = CaptureActivity.startFromOutside(this, target)
        notifications.notify(
            PAUSED,
            NotificationCompat.Builder(this, runningChannel())
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Capturing has stopped")
                .setContentText("Everything is saved. Tap to go on.")
                .setContentIntent(PendingIntent.getActivity(this, 3, again, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .setSilent(true)
                .setTimeoutAfter(NOTICE_MS)
                .build(),
        )
    }

    private fun runningChannel() = channel(RUNNING_CHANNEL, "While you watch", NotificationManager.IMPORTANCE_LOW)

    private fun channel(id: String, name: String, importance: Int): String {
        notifications.createNotificationChannel(NotificationChannel(id, name, importance))
        return id
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The windows get their new measures a moment after the service does.
        Handler(Looper.getMainLooper()).post { capturing?.screenChanged() }
    }

    internal fun finish() {
        close()
        val next = waiting
        waiting = null
        // Without a target, it was stopped again before it could begin.
        if (next != null && graph.capture.target.value != null) return begin(next)
        // Another start is on its way. Android ends the app if that does not find the service here.
        if (!stopSelfResult(lastStart)) return
        graph.capture.ended()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun close() {
        capturing?.close()
        capturing = null
    }

    override fun onDestroy() {
        if (capturing != null) {
            close()
            graph.capture.ended()
        }
        super.onDestroy()
    }

    companion object {
        private const val RUNNING = 1
        private const val READY = 2
        private const val PAUSED = 3
        private const val NOTICE_MS = 3 * 60 * 60_000L
        private const val RUNNING_CHANNEL = "capture"
        private const val READY_CHANNEL = "ready"
        private const val BEGIN = "begin"
        private const val STOP = "stop"
        private const val EXTRA_CONSENT = "consent"

        /** [consent] is what Android returned when the user allowed sharing the screen. */
        fun begin(context: Context, consent: Intent) {
            context.startForegroundService(Intent(context, CaptureService::class.java).setAction(BEGIN).putExtra(EXTRA_CONSENT, consent))
        }

        fun clearOffer(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(READY)
    }
}
