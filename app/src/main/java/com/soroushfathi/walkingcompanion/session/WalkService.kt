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
 * The one live session, shared by the UI and [WalkService]. Saved to disk on every change (health data
 * at most every 30 s) so a killed app can pick the session back up; finished sessions go to history.
 * Call [init] from every entry point before use.
 */
object WalkSession {
    private val _state = MutableStateFlow(Session())
    val state: StateFlow<Session> = _state.asStateFlow()

    private val _health = MutableStateFlow(Health())
    val health: StateFlow<Health> = _health.asStateFlow()

    /** Summary of the session that just finished, shown on the Finished screen. */
    private val _lastRecord = MutableStateFlow<SessionRecord?>(null)
    val lastRecord: StateFlow<SessionRecord?> = _lastRecord.asStateFlow()

    private var store: SessionStore? = null
    private var lastLiveSave = 0L

    /** Opens storage once per process and restores a session that was running when the app was killed. */
    fun init(context: Context) {
        if (store != null) return
        val s = SessionStore(context.applicationContext).also { store = it }
        val snap = s.loadLive() ?: return
        val bootNow = bootWallMs(System.currentTimeMillis(), SystemClock.elapsedRealtime())
        if (snap.session.isActive && sameBoot(snap.bootWallMs, bootNow)) {
            _state.value = snap.session
            _health.value = snap.health
        } else {
            s.clearLive() // finished, or from before a reboot: its timestamps no longer mean anything
        }
    }

    /** Applies a UI action and makes sure the service is running while a session is active. */
    fun act(context: Context, action: (Session, now: Long) -> Session) {
        init(context)
        val before = _state.value
        val s = _state.updateAndGet { action(it, SystemClock.elapsedRealtime()) }
        if (s.startedAt != before.startedAt) _health.value = Health() // new session, fresh stats
        if (s.isActive) context.startForegroundService(Intent(context, WalkService::class.java))
        persist(before, s)
    }

    fun history(): List<SessionRecord> = store?.all().orEmpty()

    fun delete(id: Long) {
        store?.delete(id)
        if (_lastRecord.value?.id == id) _lastRecord.value = null
    }

    internal fun advance() {
        val before = _state.value
        persist(before, _state.updateAndGet { it.advance(SystemClock.elapsedRealtime()) })
    }

    internal fun updateHealth(change: (Health) -> Health) {
        _health.update(change)
        // Health ticks ~1/s; writing that often would wear the flash for little gain.
        if (SystemClock.elapsedRealtime() - lastLiveSave >= 30_000) saveLive()
    }

    private fun persist(before: Session, after: Session) {
        val store = store ?: return
        when {
            before.isActive && after.phase == Phase.FINISHED -> {
                val record = SessionRecord.from(after, _health.value, System.currentTimeMillis(), SystemClock.elapsedRealtime())
                store.save(record)
                store.clearLive()
                _lastRecord.value = record
            }
            after.isActive -> saveLive()
        }
    }

    private fun saveLive() {
        val store = store ?: return
        val now = SystemClock.elapsedRealtime()
        lastLiveSave = now
        store.saveLive(LiveSnapshot(_state.value, _health.value, bootWallMs(System.currentTimeMillis(), now)))
    }
}

// Off/on timings in ms. Tuned on a Galaxy Watch 5 Pro: the first version (500 ms / 150 ms pulses) was too short to notice while walking.
private val WALK_END_PATTERN = longArrayOf(0, 800, 250, 800) // two long pulses
private val REST_END_PATTERN = longArrayOf(0, 400, 200, 400, 200, 400) // three shorter pulses

// Repeat the cue while waiting for a tap, then stop so a forgotten session doesn't drain the battery.
private const val REMINDER_EVERY_MS = 20_000L
private const val REMINDER_COUNT = 10 // ~3.5 min of reminders
private const val CHANNEL_ID = "walk_session"
private const val NOTIFICATION_ID = 1

/**
 * Keeps the countdown alive with the screen off: foreground service + partial wake lock
 * (while counting, and during the reminder buzzes), vibrates at each interval end and repeats
 * the cue until the user taps, and shows a Wear OS
 * Ongoing Activity so the user can tap back into the app from the watch face.
 */
class WalkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var health: HealthTracker
    private var healthSessionStart = -1L // startedAt of the session we're tracking, to start only once

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        WalkSession.init(this) // after a kill + sticky restart this restores the session
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WalkingCompanion:interval")
            .apply { setReferenceCounted(false) }
        health = HealthTracker(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Walk session", NotificationManager.IMPORTANCE_LOW)
        )
        scope.launch {
            WalkSession.state.collectLatest { s ->
                if (!s.isActive) {
                    health.stop()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                if (s.tracksHealth && healthSessionStart != s.startedAt) {
                    healthSessionStart = s.startedAt
                    scope.launch { health.start() } // separate job: a tap must not cancel it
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
        // the next time the app is opened.
        val types = listOfNotNull(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH.takeIf { s.tracksHealth },
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        val started = types.any { type ->
            runCatching { startForeground(NOTIFICATION_ID, notification(s), type) }.isSuccess
        }
        if (!started) stopSelf()
        // Sticky: if Android kills the app mid-walk, it restarts this service, which restores the session.
        return START_STICKY
    }

    override fun onDestroy() {
        health.stop()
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
