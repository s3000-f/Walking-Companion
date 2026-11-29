package com.soroushfathi.walkingcompanion.session

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

/** A time span in ms from the session start. */
@Serializable
data class Span(val start: Long, val end: Long)

/**
 * A finished session as kept in history: just what the summary shows, already computed.
 * Times are ms from the session start (not elapsedRealtime), so records stay valid after a reboot.
 */
@Serializable
data class SessionRecord(
    /** Wall-clock start (System.currentTimeMillis); also the record's id and file name. */
    val startedAtWall: Long,
    val durationMs: Long,
    val walks: Int,
    val tracksHealth: Boolean,
    val rests: List<Span> = emptyList(),
    val hrSeries: List<HrPoint> = emptyList(),
    val hrMin: Int? = null,
    val hrAvg: Int? = null,
    val hrMax: Int? = null,
    val steps: Long? = null,
    val stepsPerWalk: List<Long> = emptyList(),
    /** Model of the device that recorded it ("SM-R920", "Pixel 7 Pro"); null in records from v1.0. */
    val device: String? = null,
) {
    val id get() = startedAtWall

    companion object {
        /** Builds the record for a FINISHED [session]. [wallNow]/[elapsedNow] are the two clocks read at the same moment. */
        fun from(session: Session, health: Health, wallNow: Long, elapsedNow: Long): SessionRecord {
            val t0 = session.startedAt
            val hasHr = health.hrCount > 0
            return SessionRecord(
                startedAtWall = wallNow - (elapsedNow - t0),
                durationMs = session.totalMs(elapsedNow),
                walks = session.walksDone,
                tracksHealth = session.tracksHealth,
                rests = session.intervals.filter { !it.walk }.map { Span(it.start - t0, it.end - t0) },
                hrSeries = health.hrSeries.map { HrPoint(it.at - t0, it.bpm) },
                hrMin = health.hrMin.takeIf { hasHr },
                hrAvg = health.avgHeartRate,
                hrMax = health.hrMax.takeIf { hasHr },
                steps = health.steps,
                stepsPerWalk = health.stepsPerWalk(session),
            )
        }
    }
}

/**
 * The in-progress session, saved so it survives the app being killed. Session times are
 * elapsedRealtime, which restarts at 0 on reboot, so [bootWallMs] tells us whether they still mean anything.
 */
@Serializable
data class LiveSnapshot(val session: Session, val health: Health, val bootWallMs: Long)

/** Wall-clock time of the last boot. Equal (within NTP drift) across process restarts, different after a reboot. */
fun bootWallMs(wallNow: Long, elapsedNow: Long) = wallNow - elapsedNow

fun sameBoot(savedBootWallMs: Long, currentBootWallMs: Long) = abs(savedBootWallMs - currentBootWallMs) < 60_000

val historyJson = Json { ignoreUnknownKeys = true } // older/newer app versions can still read each other's files

/** Plain JSON files in the app's private storage: one per finished session, plus one for the live session. */
/** Data Layer path prefix for finished sessions sent from the watch to the phone: "/session/<id>". */
const val SYNC_PATH = "/session"
const val SYNC_KEY_JSON = "json"

class SessionStore(context: Context) {
    private val dir = File(context.filesDir, "history").apply { mkdirs() }
    private val live = File(context.filesDir, "live.json")

    fun saveLive(snapshot: LiveSnapshot) = writeAtomically(live, historyJson.encodeToString(snapshot))

    fun loadLive(): LiveSnapshot? =
        runCatching { historyJson.decodeFromString<LiveSnapshot>(live.readText()) }.getOrNull()

    fun clearLive() {
        live.delete()
    }

    fun save(record: SessionRecord) = writeAtomically(File(dir, "${record.id}.json"), historyJson.encodeToString(record))

    /**
     * Newest first. Unreadable files are skipped, never fatal.
     * shortcut: parses every file on each open (~10 KB per hour of walking); add an index file if a
     * multi-year history ever makes the list slow to appear.
     */
    fun all(): List<SessionRecord> =
        dir.listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { runCatching { historyJson.decodeFromString<SessionRecord>(it.readText()) }.getOrNull() }
            .sortedByDescending { it.startedAtWall }

    fun delete(id: Long) {
        File(dir, "$id.json").delete()
    }

    // Write then rename: rename is atomic, so being killed mid-write can't leave a half-written file.
    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }
}
