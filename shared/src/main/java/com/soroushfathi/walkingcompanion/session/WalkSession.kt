package com.soroushfathi.walkingcompanion.session

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * The one live session, shared by the UI and the app's [IntervalService]. Saved to disk on every change (health data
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

    /** Bumped whenever history changes from outside the UI (a session synced from the watch). */
    private val _historyVersion = MutableStateFlow(0)
    val historyVersion: StateFlow<Int> = _historyVersion.asStateFlow()

    private var store: SessionStore? = null
    private var service: Class<out Service>? = null
    private var lastLiveSave = 0L

    /** Opens storage once per process and restores a session that was running when the app was killed. */
    fun init(context: Context, service: Class<out Service>) {
        this.service = service
        if (store != null) return
        DiagLog.init(context.applicationContext)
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
        val before = _state.value
        val s = _state.updateAndGet { action(it, SystemClock.elapsedRealtime()) }
        if (s.startedAt != before.startedAt) _health.value = Health() // new session, fresh stats
        if (s.isActive) context.startForegroundService(Intent(context, checkNotNull(service) { "call init first" }))
        persist(before, s)
    }

    fun history(): List<SessionRecord> = store?.all().orEmpty()

    fun delete(id: Long) {
        store?.delete(id)
        if (_lastRecord.value?.id == id) _lastRecord.value = null
    }

    /** Saves a record that finished on another device. Same id overwrites, so re-sending is harmless. */
    fun import(record: SessionRecord) {
        store?.save(record) ?: return
        _historyVersion.update { it + 1 }
    }

    internal fun advance() {
        val before = _state.value
        persist(before, _state.updateAndGet { it.advance(SystemClock.elapsedRealtime()) })
    }

    fun updateHealth(change: (Health) -> Health) {
        _health.update(change)
        // Health ticks ~1/s; writing that often would wear the flash for little gain.
        if (SystemClock.elapsedRealtime() - lastLiveSave >= 30_000) saveLive()
    }

    private fun persist(before: Session, after: Session) {
        val store = store ?: return
        when {
            before.isActive && after.phase == Phase.FINISHED -> {
                val record = SessionRecord.from(after, _health.value, System.currentTimeMillis(), SystemClock.elapsedRealtime())
                    .copy(device = Build.MODEL)
                store.save(record)
                DiagLog.log("finished raw=${historyJson.encodeToString(LiveSnapshot(after, _health.value, 0))}")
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
