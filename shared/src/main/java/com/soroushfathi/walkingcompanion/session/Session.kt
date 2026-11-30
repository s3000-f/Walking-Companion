package com.soroushfathi.walkingcompanion.session

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class Phase { IDLE, WALK, WALK_DONE, REST, REST_DONE, FINISHED }

/** A walk or rest that has ended. [complete] is false when the session was ended mid-interval. */
@Serializable
data class Interval(val walk: Boolean, val start: Long, val end: Long, val complete: Boolean)

/**
 * Immutable snapshot of a walking session. Pure logic, no Android, so it is unit-tested.
 * All timestamps are SystemClock.elapsedRealtime() millis.
 */
@Serializable
data class Session(
    val phase: Phase = Phase.IDLE,
    val startedAt: Long = 0,
    val intervalEndsAt: Long = 0,
    val intervalMs: Long = 0,
    val endedAt: Long = 0,
    /** Heart rate & steps mode; fixed for the whole session even if the setting changes. */
    val tracksHealth: Boolean = false,
    /** Every walk/rest that has ended, oldest first: the timeline for the summary. */
    val intervals: List<Interval> = emptyList(),
) {
    val isCounting get() = phase == Phase.WALK || phase == Phase.REST
    val isActive get() = phase != Phase.IDLE && phase != Phase.FINISHED
    val walksDone get() = intervals.count { it.walk && it.complete }

    fun remainingMs(now: Long) = if (isCounting) (intervalEndsAt - now).coerceAtLeast(0) else 0

    fun totalMs(now: Long) = when (phase) {
        Phase.IDLE -> 0
        Phase.FINISHED -> endedAt - startedAt
        else -> now - startedAt
    }

    /** Fraction of the current interval still left, 1 → 0. */
    fun progress(now: Long) = if (isCounting && intervalMs > 0) remainingMs(now).toFloat() / intervalMs else 0f

    fun start(now: Long, walkMs: Long, tracksHealth: Boolean = false) =
        if (isActive) this else Session(Phase.WALK, now, now + walkMs, walkMs, tracksHealth = tracksHealth)

    // Guards make double taps harmless: a second "Rest" tap must not restart the rest.
    fun rest(now: Long, restMs: Long) =
        if (phase != Phase.WALK_DONE) this
        else copy(phase = Phase.REST, intervalEndsAt = now + restMs, intervalMs = restMs)

    fun walk(now: Long, walkMs: Long) =
        if (phase != Phase.REST_DONE) this
        else copy(phase = Phase.WALK, intervalEndsAt = now + walkMs, intervalMs = walkMs)

    fun end(now: Long) = when {
        !isActive -> this
        isCounting -> copy(phase = Phase.FINISHED, endedAt = now, intervals = intervals + current(end = now, complete = false))
        else -> copy(phase = Phase.FINISHED, endedAt = now)
    }

    /** Moves WALK → WALK_DONE or REST → REST_DONE once the interval is over. */
    fun advance(now: Long) = when {
        !isCounting || now < intervalEndsAt -> this
        else -> copy(
            phase = if (phase == Phase.WALK) Phase.WALK_DONE else Phase.REST_DONE,
            intervals = intervals + current(end = intervalEndsAt, complete = true),
        )
    }

    private fun current(end: Long, complete: Boolean) =
        Interval(walk = phase == Phase.WALK, start = intervalEndsAt - intervalMs, end = end, complete = complete)
}

/** One heart-rate point on the summary graph. */
@Serializable
data class HrPoint(val at: Long, val bpm: Int)

/**
 * Steps counted in the sensor's reporting window [start]..[at]. With the screen off the watch batches a
 * whole walk into one window; a point event (phone step detector) has start == at.
 */
@Serializable
data class StepPoint(val at: Long, val count: Long, val start: Long = at)

/** Heart rate and steps for one session. Pure, like [Session]. Times are elapsedRealtime millis. */
@Serializable
data class Health(
    val heartRate: Int? = null,
    val heartRateAt: Long = 0,
    val steps: Long? = null,
    val hrSum: Long = 0,
    val hrCount: Int = 0,
    val hrMin: Int = 0,
    val hrMax: Int = 0,
    /** Downsampled to one point per [GRAPH_STEP_MS]: enough for a watch-sized graph, small for long walks. */
    val hrSeries: List<HrPoint> = emptyList(),
    /** Step counts with timestamps, so each step can be credited to the walk it happened in. */
    val stepPoints: List<StepPoint> = emptyList(),
) {
    val avgHeartRate: Int? get() = if (hrCount > 0) (hrSum / hrCount).toInt() else null

    /** Latest reading, or null once the sensor has gone quiet (e.g. watch loose on the wrist). */
    fun currentHeartRate(now: Long) = heartRate?.takeIf { now - heartRateAt <= STALE_MS }

    // 0 bpm means "no lock yet"; it must not drag the average down.
    fun withHeartRate(bpm: Double, at: Long): Health {
        val v = bpm.roundToInt()
        if (v <= 0) return this
        val addPoint = hrSeries.isEmpty() || at - hrSeries.last().at >= GRAPH_STEP_MS
        return copy(
            heartRate = v,
            heartRateAt = at,
            hrSum = hrSum + v,
            hrCount = hrCount + 1,
            hrMin = if (hrCount == 0) v else minOf(hrMin, v),
            hrMax = maxOf(hrMax, v),
            hrSeries = if (addPoint) hrSeries + HrPoint(at, v) else hrSeries,
        )
    }

    /** Adds [count] steps taken between [start] and [at]. Kept unmerged (~1 point/s, ~3,600/hour) so walk boundaries are exact. */
    fun withSteps(count: Long, at: Long, start: Long = at): Health =
        if (count <= 0) this else copy(steps = (steps ?: 0) + count, stepPoints = stepPoints + StepPoint(at, count, start))

    /** Steps in each completed walk, in order. Partial (ended-early) walks are left out so they don't skew min/avg. */
    fun stepsPerWalk(session: Session): List<Long> =
        session.intervals.filter { it.walk && it.complete }.map { w ->
            stepPoints.sumOf { p ->
                if (p.at <= p.start) { if (p.at > w.start && p.at <= w.end) p.count.toDouble() else 0.0 }
                // A window spanning the walk's edge: credit the share that overlaps, assuming an even pace.
                else p.count * (minOf(p.at, w.end) - maxOf(p.start, w.start)).coerceAtLeast(0) / (p.at - p.start).toDouble()
            }.roundToLong()
        }

    companion object {
        const val STALE_MS = 15_000L
        const val GRAPH_STEP_MS = 5_000L
    }
}

data class Stats(val min: Long, val avg: Long, val max: Long)

fun List<Long>.stats(): Stats? = if (isEmpty()) null else Stats(min(), average().roundToLong(), max())
