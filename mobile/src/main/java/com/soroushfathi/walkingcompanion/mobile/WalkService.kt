package com.soroushfathi.walkingcompanion.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.soroushfathi.walkingcompanion.session.DiagLog
import com.soroushfathi.walkingcompanion.session.IntervalService
import com.soroushfathi.walkingcompanion.session.WalkSession

fun Context.stepSensor(): Sensor? = getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

fun Context.canCountSteps() =
    stepSensor() != null && checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

/** Phone timer service: counts steps with the phone's step detector (phones have no heart-rate sensor). */
class WalkService : IntervalService(), SensorEventListener {
    private val sensors by lazy { getSystemService(SensorManager::class.java) }

    override suspend fun startTracking() {
        val sensor = stepSensor() ?: return
        if (!canCountSteps()) return
        // Batch up to 10 s with the screen off; each event still carries the time of its step.
        sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, 10_000_000)
    }

    override fun stopTracking() = sensors.unregisterListener(this)

    // One event per step. Timestamps are elapsedRealtime nanos, the same clock as Session.
    override fun onSensorChanged(event: SensorEvent) {
        DiagLog.log("step at=${event.timestamp / 1_000_000}")
        WalkSession.updateHealth { it.withSteps(1, event.timestamp / 1_000_000) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
