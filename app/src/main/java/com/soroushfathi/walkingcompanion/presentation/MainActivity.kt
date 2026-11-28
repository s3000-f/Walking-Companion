package com.soroushfathi.walkingcompanion.presentation

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.compose.foundation.layout.PaddingValues
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.soroushfathi.walkingcompanion.presentation.theme.WalkingCompanionTheme
import kotlinx.coroutines.delay

private enum class Phase { IDLE, WALK, WALK_DONE, REST, REST_DONE, FINISHED }

private val WALK_END_PATTERN = longArrayOf(0, 500, 200, 500) // two long pulses
private val REST_END_PATTERN = longArrayOf(0, 150, 120, 150, 120, 150) // three short pulses

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WalkingCompanionTheme { AppScaffold { WearApp() } } }
    }
}

@Composable
private fun WearApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("walk_settings", Context.MODE_PRIVATE) }

    var walkMinutes by remember { mutableIntStateOf(prefs.getInt("walk_minutes", 3)) }
    var restSeconds by remember { mutableIntStateOf(prefs.getInt("rest_seconds", 30)) }
    var phase by remember { mutableStateOf(Phase.IDLE) }
    var remainingMs by remember { mutableLongStateOf(0L) }
    var totalMs by remember { mutableLongStateOf(0L) }
    var sessionStart by remember { mutableLongStateOf(0L) }
    var showSettings by remember { mutableStateOf(false) }

    val sessionActive = phase != Phase.IDLE && phase != Phase.FINISHED

    // Total timer: ticks while the session is live.
    LaunchedEffect(sessionActive) {
        while (sessionActive) {
            totalMs = SystemClock.elapsedRealtime() - sessionStart
            delay(200)
        }
    }

    // Interval countdown; vibrates and advances when it hits zero.
    LaunchedEffect(phase) {
        val (durationMs, next, pattern) = when (phase) {
            Phase.WALK -> Triple(walkMinutes * 60_000L, Phase.WALK_DONE, WALK_END_PATTERN)
            Phase.REST -> Triple(restSeconds * 1_000L, Phase.REST_DONE, REST_END_PATTERN)
            else -> return@LaunchedEffect
        }
        val end = SystemClock.elapsedRealtime() + durationMs
        do {
            remainingMs = (end - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            delay(100)
        } while (remainingMs > 0)
        vibrate(context, pattern)
        phase = next
    }

    fun startInterval(p: Phase) {
        remainingMs = if (p == Phase.WALK) walkMinutes * 60_000L else restSeconds * 1_000L
        phase = p
    }

    BackHandler(enabled = showSettings) { showSettings = false }

    if (showSettings) {
        SettingsScreen(
            walkMinutes = walkMinutes,
            restSeconds = restSeconds,
            onWalkChange = {
                walkMinutes = it
                prefs.edit().putInt("walk_minutes", it).apply()
            },
            onRestChange = {
                restSeconds = it
                prefs.edit().putInt("rest_seconds", it).apply()
            },
            onDone = { showSettings = false },
        )
    } else {
        TimerScreen(
            phase = phase,
            remainingMs = remainingMs,
            totalMs = totalMs,
            walkMinutes = walkMinutes,
            restSeconds = restSeconds,
            onStart = {
                sessionStart = SystemClock.elapsedRealtime()
                totalMs = 0L
                startInterval(Phase.WALK)
            },
            onRest = { startInterval(Phase.REST) },
            onWalk = { startInterval(Phase.WALK) },
            onEnd = {
                totalMs = SystemClock.elapsedRealtime() - sessionStart
                phase = Phase.FINISHED
            },
            onSettings = { showSettings = true },
        )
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
    onWalk: () -> Unit,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding) {
            item { Text(phaseLabel(phase), style = MaterialTheme.typography.titleMedium) }
            item {
                val big = when (phase) {
                    Phase.IDLE -> walkMinutes * 60_000L
                    Phase.FINISHED -> totalMs
                    else -> remainingMs
                }
                Text(formatMs(big), style = MaterialTheme.typography.displayMedium)
            }
            item {
                Text(
                    text = when (phase) {
                        Phase.IDLE -> "$walkMinutes min walk · $restSeconds sec rest"
                        Phase.FINISHED -> "Total time"
                        else -> "Total ${formatMs(totalMs)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            when (phase) {
                Phase.IDLE, Phase.FINISHED -> {
                    item { WideButton("Start", onStart) }
                    item { WideButton("Settings", onSettings, outlined = true) }
                }
                Phase.WALK, Phase.REST -> item { WideButton("End session", onEnd, outlined = true) }
                Phase.WALK_DONE -> {
                    item { WideButton("Rest ${restSeconds}s", onRest) }
                    item { WideButton("End session", onEnd, outlined = true) }
                }
                Phase.REST_DONE -> {
                    item { WideButton("Walk ${walkMinutes}m", onWalk) }
                    item { WideButton("End session", onEnd, outlined = true) }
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
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding) {
            item { ListHeader { Text("Settings") } }
            item {
                Stepper(
                    label = "Walk",
                    value = "$walkMinutes min",
                    onMinus = { onWalkChange((walkMinutes - 1).coerceAtLeast(1)) },
                    onPlus = { onWalkChange((walkMinutes + 1).coerceAtMost(60)) },
                )
            }
            item {
                Stepper(
                    label = "Rest",
                    value = "$restSeconds sec",
                    onMinus = { onRestChange((restSeconds - 5).coerceAtLeast(5)) },
                    onPlus = { onRestChange((restSeconds + 5).coerceAtMost(600)) },
                )
            }
            item { WideButton("Done", onDone) }
        }
    }
}

@Composable
private fun WideButton(text: String, onClick: () -> Unit, outlined: Boolean = false) {
    val modifier = Modifier.fillMaxWidth()
    val label: @Composable () -> Unit = {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
    if (outlined) {
        OutlinedButton(onClick = onClick, modifier = modifier) { label() }
    } else {
        Button(onClick = onClick, modifier = modifier) { label() }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onMinus, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
            Text("−", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        Text(
            text = "$label\n$value",
            modifier = Modifier.widthIn(min = 64.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = onPlus, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
            Text("+", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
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

// Rounds up so a countdown shows 0:01 until it truly ends, never 0:00 early.
private fun formatMs(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private fun vibrate(context: Context, pattern: LongArray) {
    context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        ?.vibrate(VibrationEffect.createWaveform(pattern, -1))
}
