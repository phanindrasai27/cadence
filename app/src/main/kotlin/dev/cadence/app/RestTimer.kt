package dev.cadence.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.ceil

/**
 * The rest between sets, which is the part of a session that happens with the
 * phone in your hand or in your pocket, screen off.
 *
 * A foreground service holds a countdown notification, so the timer keeps
 * running when the app is not on screen and the phone can sleep. If the service
 * cannot run, the session screen says so in one line and keeps counting in the
 * app instead: a timer that is silently killed and never notifies would be
 * worse than no timer at all.
 */
class RestService : Service() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val endAt = intent?.getLongExtra(EXTRA_END_AT, 0L) ?: 0L
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Next set"
        if (endAt <= 0L) {
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel(this)
        val remaining = (endAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Rest")
            .setContentText(label)
            .setWhen(System.currentTimeMillis() + remaining)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(NOTIFICATION_ID, notification)

        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            val done = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Rest over")
                .setContentText(label)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching {
                ContextCompat.getSystemService(this, NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID + 1, done)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, remaining)

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "rest"
        const val NOTIFICATION_ID = 42
        const val EXTRA_END_AT = "end_at"
        const val EXTRA_LABEL = "label"

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Rest timer", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Counts the rest between sets so you do not have to watch the screen."
                    setShowBadge(false)
                }
            )
        }

        fun start(context: Context, seconds: Int, label: String): Boolean = runCatching {
            val intent = Intent(context, RestService::class.java)
                .putExtra(EXTRA_END_AT, SystemClock.elapsedRealtime() + seconds * 1000L)
                .putExtra(EXTRA_LABEL, label)
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrDefault(false)

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, RestService::class.java)) }
        }
    }
}

/**
 * The countdown the session screen draws, and the switch between the service
 * and the in-app fallback.
 */
class RestTimer(private val context: Context) {

    /** The instant this rest is over, on the clock the service counts to as well. */
    private var endAt: Long = 0

    var remaining by mutableStateOf(0)
        private set

    var running by mutableStateOf(false)
        private set

    /** True when the phone can be put down: the foreground service is holding the timer. */
    var background by mutableStateOf(true)
        private set

    /** One line for the screen when the fallback is in use, null when it is not. */
    var notice by mutableStateOf<String?>(null)
        private set

    fun start(seconds: Int, label: String) {
        if (seconds <= 0) return
        endAt = SystemClock.elapsedRealtime() + seconds * 1000L
        remaining = seconds
        running = true
        background = RestService.start(context, seconds, label)
        notice = if (background) null else
            "Notifications are off, so the timer only runs while this screen is open."
    }

    fun skip() {
        running = false
        remaining = 0
        endAt = 0
        RestService.stop(context)
    }

    /**
     * Called once a second while [running]. The number is read off the clock rather than taken
     * from the last one: the screen can be away for a while - backgrounded, the phone asleep, a
     * composition paused - and a counter then drifts away from the countdown the notification is
     * showing for the same rest.
     */
    fun tick() {
        if (!running) return
        val left = ((endAt - SystemClock.elapsedRealtime()) / 1000L).toInt()
        if (left <= 0) {
            remaining = 0
            running = false
            // The service holds the same deadline and stops itself when it arrives. Stopping it
            // from here raced it, and could remove the "Rest over" alert before it fired.
            return
        }
        remaining = left
    }

    val label: String
        get() = if (remaining >= 60) "${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}"
        else "$remaining s"

    /** For the notification title, in words rather than digits. */
    fun minutesRounded(): Int = ceil(remaining / 60.0).toInt()
}
