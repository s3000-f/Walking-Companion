package com.soroushfathi.walkingcompanion.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.soroushfathi.walkingcompanion.shared.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Off/on timings in ms. Tuned on a Galaxy Watch 5 Pro: the first version (500 ms / 150 ms pulses) was too short to notice while walking.
private val WALK_END_PATTERN = longArrayOf(0, 800, 250, 800) // two long pulses
private val REST_END_PATTERN = longArrayOf(0, 400, 200, 400, 200, 400) // three shorter pulses

// Repeat the cue while waiting for a tap, then stop so a forgotten session doesn't drain the battery.
private const val REMINDER_EVERY_MS = 20_000L
private const val REMINDER_COUNT = 10 // ~3.5 min of reminders
private const val CHANNEL_ID = "walk_session"
const val NOTIFICATION_ID = 1

/**
 * Keeps the countdown alive with the screen off: foreground service + partial wake lock
 * (while counting, and during the reminder buzzes), vibrates at each interval end and repeats
 * the cue until the user taps. Subclasses plug in the device's sensors and notification extras.
 */
abstract class IntervalService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wakeLock: PowerManager.WakeLock
    private var trackedSessionStart = -1L // startedAt of the session we're tracking, to start only once

    /** Starts heart rate / step tracking for a session with [Session.tracksHealth]. Failures must not throw. */
    protected abstract suspend fun startTracking()

    /** Stops tracking; fire-and-forget so it also works from onDestroy. */
    protected abstract fun stopTracking()

    /** Lets the watch attach its Ongoing Activity to the notification. */
    protected open fun decorate(builder: NotificationCompat.Builder, s: Session, open: PendingIntent) = Unit

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        WalkSession.init(this, javaClass) // after a kill + sticky restart this restores the session
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WalkingCompanion:interval")
            .apply { setReferenceCounted(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Walk session", NotificationManager.IMPORTANCE_LOW)
        )
        scope.launch {
            WalkSession.state.collectLatest { s ->
                DiagLog.log("phase ${s.phase} startedAt=${s.startedAt} endsAt=${s.intervalEndsAt} tracksHealth=${s.tracksHealth}")
                if (!s.isActive) {
                    stopTracking()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                if (s.tracksHealth && trackedSessionStart != s.startedAt) {
                    trackedSessionStart = s.startedAt
                    scope.launch { startTracking() } // separate job: a tap must not cancel it
                }
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(s))
                val pattern = if (s.phase == Phase.WALK || s.phase == Phase.WALK_DONE) WALK_END_PATTERN else REST_END_PATTERN
                // Wake lock: without it the CPU sleeps with the screen off and the vibration comes late.
                // collectLatest cancels the waiting below as soon as the user taps (new state).
                if (s.isCounting) {
                    val remaining = s.remainingMs(SystemClock.elapsedRealtime())
                    wakeLock.acquire(remaining + 10_000)
                    delay(remaining)
                    vibrate(pattern)
                    WalkSession.advance() // emits *_DONE, which starts the reminders below
                } else {
                    wakeLock.acquire(REMINDER_EVERY_MS * REMINDER_COUNT + 10_000)
                    repeat(REMINDER_COUNT) {
                        delay(REMINDER_EVERY_MS)
                        vibrate(pattern)
                    }
                    wakeLock.release()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val s = WalkSession.state.value
        // "health" type is required for sensor access in the background; only valid once the
        // permissions are granted, which the UI guarantees before it sets tracksHealth.
        // After a system restart (sticky) Android may refuse a foreground start from the background:
        // fall back to the plain type, and if even that fails, stop. The saved session is restored
        // the next time the app is opened. Below API 34 (phones) types aren't enforced, so no type is passed.
        val started = if (android.os.Build.VERSION.SDK_INT < 34) {
            runCatching { startForeground(NOTIFICATION_ID, notification(s)) }.isSuccess
        } else {
            listOfNotNull(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH.takeIf { s.tracksHealth },
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            ).any { type -> runCatching { startForeground(NOTIFICATION_ID, notification(s), type) }.isSuccess }
        }
        if (!started) stopSelf()
        // Sticky: if Android kills the app mid-walk, it restarts this service, which restores the session.
        return START_STICKY
    }

    override fun onDestroy() {
        stopTracking()
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun vibrate(pattern: LongArray) {
        // USAGE_ALARM: the user asked for this cue, so it should come through like a timer alarm.
        getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
            // Full amplitude on every "on" segment (odd indexes); off segments stay 0.
            VibrationEffect.createWaveform(pattern, IntArray(pattern.size) { if (it % 2 == 1) 255 else 0 }, -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
    }

    private fun notification(s: Session): Notification {
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_walk)
            .setContentTitle(phaseLabel(s.phase))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        if (s.isCounting) {
            // Live countdown in the notification shade / lock screen.
            builder.setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
                .setWhen(System.currentTimeMillis() + s.remainingMs(SystemClock.elapsedRealtime()))
        }
        decorate(builder, s, open)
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
