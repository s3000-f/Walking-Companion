package com.soroushfathi.walkingcompanion.session

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.startExercise

private const val TAG = "HealthTracker"

/** Wear OS 6 (API 36) split BODY_SENSORS into granular health permissions. */
fun heartRatePermission(): String =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

fun healthPermissions() = listOf(heartRatePermission(), Manifest.permission.ACTIVITY_RECOGNITION)

fun Context.isGranted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/**
 * Runs a Health Services "walking" exercise for the session and streams heart rate and steps
 * into [WalkSession.health]. Health is optional: every failure is logged and the timer keeps working.
 */
internal class HealthTracker(private val context: Context) {
    private val client = HealthServices.getClient(context).exerciseClient
    private var active = false

    private val callback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val heartRates = update.latestMetrics.getData(DataType.HEART_RATE_BPM)
            // Per-interval step counts (not the running total) carry their time span. With the screen off the
            // watch sends one reading per ~walk; keeping start and end lets stepsPerWalk split it at walk edges.
            val steps = update.latestMetrics.getData(DataType.STEPS)
            steps.forEach {
                DiagLog.log("steps n=${it.value} start=${it.startDurationFromBoot.toMillis()} end=${it.endDurationFromBoot.toMillis()}")
            }
            if (heartRates.isNotEmpty()) {
                DiagLog.log("hr n=${heartRates.size} bpm=${heartRates.joinToString(",") { "${it.value.toInt()}@${it.timeDurationFromBoot.toMillis()}" }}")
            }
            WalkSession.updateHealth { h ->
                var next = h
                heartRates.forEach { next = next.withHeartRate(it.value, it.timeDurationFromBoot.toMillis()) }
                steps.forEach { next = next.withSteps(it.value, it.endDurationFromBoot.toMillis(), it.startDurationFromBoot.toMillis()) }
                next
            }
        }

        override fun onRegistrationFailed(throwable: Throwable) {
            Log.w(TAG, "Health updates unavailable", throwable)
            DiagLog.log("health registration failed: $throwable")
        }

        override fun onRegistered() = Unit
        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            DiagLog.log("availability ${dataType.name}=$availability")
        }
    }

    suspend fun start() {
        runCatching {
            // Only ask for what the user granted and the watch supports, or startExercise throws.
            val wanted = buildSet<DataType<*, *>> {
                if (context.isGranted(heartRatePermission())) add(DataType.HEART_RATE_BPM)
                if (context.isGranted(Manifest.permission.ACTIVITY_RECOGNITION)) add(DataType.STEPS)
            }.intersect(client.getCapabilities().getExerciseTypeCapabilities(ExerciseType.WALKING).supportedDataTypes)
            DiagLog.log("health start wanted=${wanted.map { it.name }}")
            if (wanted.isEmpty()) return
            client.setUpdateCallback(callback)
            client.startExercise(
                ExerciseConfig(ExerciseType.WALKING, wanted, isAutoPauseAndResumeEnabled = false, isGpsEnabled = false)
            )
            active = true
        }.onFailure {
            Log.w(TAG, "Could not start health tracking", it)
            DiagLog.log("health start failed: $it")
        }
    }

    /** Fire-and-forget so it also works from onDestroy. */
    fun stop() {
        if (!active) return
        active = false
        runCatching {
            client.endExerciseAsync()
            client.clearUpdateCallbackAsync(callback)
        }.onFailure { Log.w(TAG, "Could not end health tracking", it) }
    }
}
