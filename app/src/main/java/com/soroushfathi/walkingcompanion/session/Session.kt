package com.soroushfathi.walkingcompanion.session

enum class Phase { IDLE, WALK, WALK_DONE, REST, REST_DONE, FINISHED }

/**
 * Immutable snapshot of a walking session. Pure logic, no Android, so it is unit-tested.
 * All timestamps are SystemClock.elapsedRealtime() millis.
 */
data class Session(
    val phase: Phase = Phase.IDLE,
    val startedAt: Long = 0,
    val intervalEndsAt: Long = 0,
    val intervalMs: Long = 0,
    val endedAt: Long = 0,
    val walksDone: Int = 0,
) {
    val isCounting get() = phase == Phase.WALK || phase == Phase.REST
    val isActive get() = phase != Phase.IDLE && phase != Phase.FINISHED

    fun remainingMs(now: Long) = if (isCounting) (intervalEndsAt - now).coerceAtLeast(0) else 0

    fun totalMs(now: Long) = when (phase) {
        Phase.IDLE -> 0
        Phase.FINISHED -> endedAt - startedAt
        else -> now - startedAt
    }

    /** Fraction of the current interval still left, 1 → 0. */
    fun progress(now: Long) = if (isCounting && intervalMs > 0) remainingMs(now).toFloat() / intervalMs else 0f

    fun start(now: Long, walkMs: Long) =
        if (isActive) this else Session(Phase.WALK, now, now + walkMs, walkMs)

    // Guards make double taps harmless: a second "Rest" tap must not restart the rest.
    fun rest(now: Long, restMs: Long) =
        if (phase != Phase.WALK_DONE) this
        else copy(phase = Phase.REST, intervalEndsAt = now + restMs, intervalMs = restMs)

    fun walk(now: Long, walkMs: Long) =
        if (phase != Phase.REST_DONE) this
        else copy(phase = Phase.WALK, intervalEndsAt = now + walkMs, intervalMs = walkMs)

    fun end(now: Long) = if (isActive) copy(phase = Phase.FINISHED, endedAt = now) else this

    /** Moves WALK → WALK_DONE or REST → REST_DONE once the interval is over. */
    fun advance(now: Long) = when {
        !isCounting || now < intervalEndsAt -> this
        phase == Phase.WALK -> copy(phase = Phase.WALK_DONE, walksDone = walksDone + 1)
        else -> copy(phase = Phase.REST_DONE)
    }
}
