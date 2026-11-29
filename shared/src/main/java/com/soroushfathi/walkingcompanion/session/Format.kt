package com.soroushfathi.walkingcompanion.session

import android.content.Context
import android.text.format.DateFormat
import java.util.Locale

/** Screen title for the current phase: "Walk 3", "Rest done"… */
fun title(s: Session): String = when (s.phase) {
    Phase.IDLE -> "Ready"
    Phase.WALK -> "Walk ${s.walksDone + 1}"
    Phase.WALK_DONE -> "Walk ${s.walksDone} done"
    Phase.REST -> "Rest"
    Phase.REST_DONE -> "Rest done"
    Phase.FINISHED -> "Finished"
}

fun walks(n: Int) = if (n == 1) "1 walk" else "$n walks"

// roundUp: a countdown shows 0:01 until it truly ends, never 0:00 early.
fun formatTime(ms: Long, roundUp: Boolean = false): String {
    val s = if (roundUp) (ms + 999) / 1000 else ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(s / 60, s % 60)
}

fun formatCount(n: Long) = "%,d".format(n)

fun steps(n: Long) = if (n == 1L) "1 step" else "${formatCount(n)} steps"

/** "Sat, Nov 28" */
fun formatDay(wallMs: Long) =
    DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), wallMs).toString()

/** "6:52 PM" or "18:52", following the device setting. */
fun formatClock(context: Context, wallMs: Long): String = DateFormat.getTimeFormat(context).format(java.util.Date(wallMs))

/** "Sat, Nov 28 · 6:52 PM" */
fun formatDate(context: Context, wallMs: Long) = "${formatDay(wallMs)} · ${formatClock(context, wallMs)}"

/** "12:30 · 4 walks · 1,234 steps" */
fun recordLine(r: SessionRecord) = buildList {
    add(formatTime(r.durationMs))
    add(walks(r.walks))
    r.steps?.let { add(steps(it)) }
}.joinToString(" · ")
