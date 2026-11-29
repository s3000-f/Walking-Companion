package com.soroushfathi.walkingcompanion.session

import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.soroushfathi.walkingcompanion.shared.R

/** Watch timer service: Health Services for heart rate & steps, plus a Wear OS Ongoing Activity for the watch face. */
class WalkService : IntervalService() {
    private val health by lazy { HealthTracker(this) }

    override suspend fun startTracking() = health.start()

    override fun stopTracking() = health.stop()

    override fun decorate(builder: NotificationCompat.Builder, s: Session, open: PendingIntent) {
        val label = phaseLabel(s.phase)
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
    }
}
