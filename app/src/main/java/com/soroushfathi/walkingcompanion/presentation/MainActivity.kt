package com.soroushfathi.walkingcompanion.presentation

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.soroushfathi.walkingcompanion.presentation.theme.WalkingCompanionTheme
import kotlinx.coroutines.delay

enum class Phase { IDLE, WALK, WALK_DONE, REST, REST_DONE, FINISHED }

class MainActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WalkingCompanionTheme { WearApp() } }
    }
}

@Composable
fun WearApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("walk_settings", Context.MODE_PRIVATE) }

    var walkMinutes by remember { mutableStateOf(prefs.getInt("walk_minutes", 3)) }
    var restSeconds by remember { mutableStateOf(prefs.getInt("rest_seconds", 30)) }
    LaunchedEffect(walkMinutes) { prefs.edit().putInt("walk_minutes", walkMinutes).apply() }
    LaunchedEffect(restSeconds) { prefs.edit().putInt("rest_seconds", restSeconds).apply() }

    var phase by remember { mutableStateOf(Phase.IDLE) }
    var remainingMs by remember { mutableStateOf(0L) }
    var totalMs by remember { mutableStateOf(0L) }
    var sessionStartRealtime by remember { mutableStateOf<Long?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    val sessionActive = phase in listOf(Phase.WALK, Phase.WALK_DONE, Phase.REST, Phase.REST_DONE)

    // Total timer: keeps counting while the session is live, freezes when finished.
    LaunchedEffect(sessionActive, sessionStartRealtime) {
        val start = sessionStartRealtime
        if (sessionActive && start != null) {
            while (true) {
                totalMs = SystemClock.elapsedRealtime() - start
                delay(200)
            }
        }
    }

    // Interval countdowns.
    LaunchedEffect(phase) {
        when (phase) {
            Phase.WALK -> {
                val duration = walkMinutes * 60_000L
                val start = SystemClock.elapsedRealtime()
                while (true) {
                    val left = duration - (SystemClock.elapsedRealtime() - start)
                    remainingMs = left.coerceAtLeast(0)
                    if (left <= 0) {
                        vibrateEndWalk(context)
                        phase = Phase.WALK_DONE
                        break
                    }
                    delay(100)
                }
            }
            Phase.REST -> {
                val duration = restSeconds * 1_000L
                val start = SystemClock.elapsedRealtime()
                while (true) {
                    val left = duration - (SystemClock.elapsedRealtime() - start)
                    remainingMs = left.coerceAtLeast(0)
                    if (left <= 0) {
                        vibrateEndRest(context)
                        phase = Phase.REST_DONE
                        break
                    }
                    delay(100)
                }
            }
            else -> Unit
        }
    }

    fun startSession() {
        sessionStartRealtime = SystemClock.elapsedRealtime()
        totalMs = 0L
        remainingMs = walkMinutes * 60_000L
        phase = Phase.WALK
    }

    fun endSession() {
        phase = Phase.FINISHED
    }

    WalkingCompanionTheme {
        if (showSettings) {
            SettingsScreen(
                walkMinutes = walkMinutes,
                restSeconds = restSeconds,
                onWalkChange = { walkMinutes = it },
                onRestChange = { restSeconds = it },
                onDone = { showSettings = false },
            )
        } else {
            TimerScreen(
                phase = phase,
                remainingMs = remainingMs,
                totalMs = totalMs,
                walkMinutes = walkMinutes,
                restSeconds = restSeconds,
                onStart = ::startSession,
                onRest = {
                    remainingMs = restSeconds * 1_000L
                    phase = Phase.REST
                },
                onRestart = {
                    remainingMs = walkMinutes * 60_000L
                    phase = Phase.WALK
                },
                onEnd = ::endSession,
                onSettings = { showSettings = true },
            )
        }
    }
}

@Composable
private fun TimerScreen(
    phase: Phase,
    remainingMs: Long,
    totalMs: Long,
    walkMinutes: Int,
    restSeconds: Int,
    onStart: () -> Unit,
    onRest: () -> Unit,
    onRestart: () -> Unit,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
) {
    AppScaffold {
        ScreenScaffold(scrollState = rememberScalingLazyListState()) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = phaseLabel(phase),
                    style = MaterialTheme.typography.titleMedium,
                )

                val bigText = when (phase) {
                    Phase.IDLE -> formatMs(walkMinutes * 60_000L)
                    Phase.WALK, Phase.REST -> formatMs(remainingMs, roundUp = true)
                    else -> formatMs(remainingMs, roundUp = true)
                }
                Text(
                    text = bigText,
                    fontSize = 40.sp,
                    style = MaterialTheme.typography.displayMedium,
                )

                if (phase != Phase.IDLE) {
                    Text(
                        text = "Total ${formatMs(totalMs)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = "$walkMinutes min walk · $restSeconds sec rest",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (phase) {
                        Phase.IDLE -> {
                            Button(onClick = onStart) { Text("Start") }
                            Button(
                                onClick = onSettings,
                                colors = ButtonDefaults.outlinedButtonColors(),
                            ) { Text("Settings") }
                        }
                        Phase.WALK, Phase.REST -> Button(
                            onClick = onEnd,
                            colors = ButtonDefaults.outlinedButtonColors(),
                        ) { Text("End session") }
                        Phase.WALK_DONE -> {
                            Button(onClick = onRest) { Text("Rest $restSeconds s") }
                            Button(
                                onClick = onEnd,
                                colors = ButtonDefaults.outlinedButtonColors(),
                            ) { Text("End session") }
                        }
                        Phase.REST_DONE -> {
                            Button(onClick = onRestart) { Text("Walk ${walkMinutes}m") }
                            Button(
                                onClick = onEnd,
                                colors = ButtonDefaults.outlinedButtonColors(),
                            ) { Text("End session") }
                        }
                        Phase.FINISHED -> Button(onClick = onStart) { Text("Start again") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    walkMinutes: Int,
    restSeconds: Int,
    onWalkChange: (Int) -> Unit,
    onRestChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    AppScaffold {
        ScreenScaffold(scrollState = rememberScalingLazyListState()) { padding ->
            ScalingLazyColumn(
                state = rememberScalingLazyListState(),
                contentPadding = padding,
            ) {
                item { ListHeader { Text("Settings") } }
                item {
                    Stepper(
                        label = "Walk",
                        valueText = "$walkMinutes min",
                        onMinus = { onWalkChange((walkMinutes - 1).coerceAtLeast(1)) },
                        onPlus = { onWalkChange((walkMinutes + 1).coerceAtMost(60)) },
                    )
                }
                item {
                    Stepper(
                        label = "Rest",
                        valueText = "$restSeconds sec",
                        onMinus = { onRestChange((restSeconds - 5).coerceAtLeast(5)) },
                        onPlus = { onRestChange((restSeconds + 5).coerceAtMost(600)) },
                    )
                }
                item {
                    Button(onClick = onDone) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun Stepper(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onMinus,
                modifier = Modifier.size(44.dp),
                contentPadding = PaddingValues(0.dp),
            ) { Text("-") }
            Text(
                text = valueText,
                modifier = Modifier.widthIn(min = 60.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(
                onClick = onPlus,
                modifier = Modifier.size(44.dp),
                contentPadding = PaddingValues(0.dp),
            ) { Text("+") }
        }
    }
}

private fun phaseLabel(phase: Phase): String = when (phase) {
    Phase.IDLE -> "Ready"
    Phase.WALK -> "Walk"
    Phase.WALK_DONE -> "Walk done"
    Phase.REST -> "Rest"
    Phase.REST_DONE -> "Rest done"
    Phase.FINISHED -> "Finished"
}

private fun formatMs(ms: Long, roundUp: Boolean = false): String {
    val totalUnits = if (roundUp) (ms + 999) / 1000 else ms / 1000
    val minutes = totalUnits / 60
    val seconds = totalUnits % 60
    return "%d:%02d".format(minutes, seconds)
}

private fun vibrator(context: Context): Vibrator? {
    val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    return if (v?.hasVibrator() == true) v else null
}

private fun vibrateEndWalk(context: Context) {
    // Two strong pulses: walk interval over.
    vibrator(context)?.vibrate(
        VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500), -1)
    )
}

private fun vibrateEndRest(context: Context) {
    // Three short pulses: rest over.
    vibrator(context)?.vibrate(
        VibrationEffect.createWaveform(longArrayOf(0, 150, 120, 150, 120, 150), -1)
    )
}
