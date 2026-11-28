package com.soroushfathi.walkingcompanion.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.soroushfathi.walkingcompanion.R
import com.soroushfathi.walkingcompanion.presentation.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/**
 * The one live session, shared by the UI and [WalkService].
 * shortcut: in memory only; a process kill (rare while the foreground service runs) loses the session.
 * Persist to SharedPreferences if that ever happens in practice.
 */
object WalkSession {
    private val _state = MutableStateFlow(Session())
    val state: StateFlow<Session> = _state.asStateFlow()

    /** Applies a UI action and makes sure the service is running while a session is active. */
    fun act(context: Context, action: (Session, now: Long) -> Session) {
        val s = _state.updateAndGet { action(it, SystemClock.elapsedRealtime()) }
        if (s.isActive) context.startForegroundService(Intent(context, WalkService::class.java))
    }

    internal fun advance() = _state.update { it.advance(SystemClock.elapsedRealtime()) }
}

private val WALK_END_PATTERN = longArrayOf(0, 500, 200, 500) // two long pulses
private val REST_END_PATTERN = longArrayOf(0, 150, 120, 150, 120, 150) // three short pulses
private const val CHANNEL_ID = "walk_session"
private const val NOTIFICATION_ID = 1

/**
 * Keeps the countdown alive with the screen off: foreground service + partial wake lock
 * (only while a countdown runs), vibrates at each interval end, and shows a Wear OS
 * Ongoing Activity so the user can tap back into the app from the watch face.
 */
class WalkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WalkingCompanion:interval")
            .apply { setReferenceCounted(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Walk session", NotificationManager.IMPORTANCE_LOW)
        )
        scope.launch {
            WalkSession.state.collectLatest { s ->
                if (!s.isActive) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(s))
                if (!s.isCounting) {
                    if (wakeLock.isHeld) wakeLock.release()
                    return@collectLatest
                }
                val remaining = s.remainingMs(SystemClock.elapsedRealtime())
                // Without this the CPU sleeps with the screen off and the vibration comes late.
                wakeLock.acquire(remaining + 10_000)
                delay(remaining)
                vibrate(if (s.phase == Phase.WALK) WALK_END_PATTERN else REST_END_PATTERN)
                WalkSession.advance() // emits the *_DONE state, which releases the wake lock
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            notification(WalkSession.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun vibrate(pattern: LongArray) {
        // USAGE_ALARM: the user asked for this cue, so it should come through like a timer alarm.
        getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
            VibrationEffect.createWaveform(pattern, -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
    }

    private fun notification(s: Session): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val label = phaseLabel(s.phase)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_walk)
            .setContentTitle(label)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        val status = if (s.isCounting) {
            Status.Builder()
                .addTemplate("#label# · #time#")
                .addPart("label", Status.TextPart(label))
                .addPart("time", Status.TimerPart(s.intervalEndsAt)) // elapsedRealtime base
                .build()
        } else {
            Status.forPart(Status.TextPart(label))
        }
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_walk)
            .setTouchIntent(open)
            .setStatus(status)
            .build()
            .apply(applicationContext)
        return builder.build()
    }
}

fun phaseLabel(phase: Phase): String = when (phase) {
    Phase.IDLE -> "Ready"
    Phase.WALK -> "Walk"
    Phase.WALK_DONE -> "Walk done"
    Phase.REST -> "Rest"
    Phase.REST_DONE -> "Rest done"
    Phase.FINISHED -> "Finished"
}
