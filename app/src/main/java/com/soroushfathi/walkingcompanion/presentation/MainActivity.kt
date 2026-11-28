package com.soroushfathi.walkingcompanion.presentation

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.wear.ambient.AmbientLifecycleObserver
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.soroushfathi.walkingcompanion.presentation.theme.WalkingCompanionTheme
import com.soroushfathi.walkingcompanion.session.Health
import com.soroushfathi.walkingcompanion.session.Phase
import com.soroushfathi.walkingcompanion.session.Session
import com.soroushfathi.walkingcompanion.session.WalkSession
import com.soroushfathi.walkingcompanion.session.healthPermissions
import com.soroushfathi.walkingcompanion.session.isGranted
import com.soroushfathi.walkingcompanion.session.stats
import kotlinx.coroutines.delay
import com.soroushfathi.walkingcompanion.session.SessionRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val KEY_WALK = "walk_minutes"
private const val KEY_REST = "rest_seconds"
private const val KEY_HEALTH = "health_enabled"

private enum class Screen { TIMER, SETTINGS, HISTORY, DETAIL }

class MainActivity : ComponentActivity() {
    private var ambient by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Restores a session the app was killed in the middle of, and restarts its timer service.
        WalkSession.init(this)
        if (WalkSession.state.value.isActive) WalkSession.act(this) { s, _ -> s }
        // Ambient support keeps the timer on screen (dimmed) instead of dropping to the watch face.
        lifecycle.addObserver(
            AmbientLifecycleObserver(this, object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                    // No session running: behave like a normal app and let the watch face come back.
                    // shortcut: no burn-in pixel shifting; the ambient text is small and changes each interval.
                    if (WalkSession.state.value.isActive) ambient = true else finish()
                }

                override fun onExitAmbient() {
                    ambient = false
                }
            })
        )
        setContent { WalkingCompanionTheme { AppScaffold { WalkApp(ambient) } } }
    }
}

@Composable
private fun WalkApp(ambient: Boolean) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("walk_settings", Context.MODE_PRIVATE) }
    var walkMinutes by remember { mutableIntStateOf(prefs.getInt(KEY_WALK, 3)) }
    var restSeconds by remember { mutableIntStateOf(prefs.getInt(KEY_REST, 30)) }
    var healthEnabled by remember { mutableStateOf(prefs.getBoolean(KEY_HEALTH, true)) }
    var screen by rememberSaveable { mutableStateOf(Screen.TIMER) }
    var detail by remember { mutableStateOf<SessionRecord?>(null) }
    val session by WalkSession.state.collectAsState()
    val health by WalkSession.health.collectAsState()
    val lastRecord by WalkSession.lastRecord.collectAsState()

    // Health mode needs at least one sensor permission; if all are denied the session runs in simple mode.
    fun startSession() {
        val tracksHealth = healthEnabled && healthPermissions().any { context.isGranted(it) }
        WalkSession.act(context) { s, now -> s.start(now, walkMinutes * 60_000L, tracksHealth) }
    }
    // Ask first, then start, so the service knows which sensors it may use. Denied notifications only
    // hide the watch-face icon; the timer works either way. Already-denied requests return instantly.
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startSession()
    }

    BackHandler(enabled = screen != Screen.TIMER && !ambient) {
        screen = if (screen == Screen.DETAIL) Screen.HISTORY else Screen.TIMER
    }

    when {
        ambient -> AmbientScreen(session)
        screen == Screen.HISTORY -> HistoryScreen(onOpen = { detail = it; screen = Screen.DETAIL })
        screen == Screen.DETAIL && detail != null -> DetailScreen(
            record = detail!!,
            onDelete = {
                WalkSession.delete(it.id)
                screen = Screen.HISTORY
            },
        )
        screen == Screen.SETTINGS -> SettingsScreen(
            walkMinutes = walkMinutes,
            restSeconds = restSeconds,
            onWalkChange = {
                walkMinutes = it
                prefs.edit().putInt(KEY_WALK, it).apply()
            },
            onRestChange = {
                restSeconds = it
                prefs.edit().putInt(KEY_REST, it).apply()
            },
            healthEnabled = healthEnabled,
            onHealthChange = {
                healthEnabled = it
                prefs.edit().putBoolean(KEY_HEALTH, it).apply()
            },
            onDone = { screen = Screen.TIMER },
        )
        else -> TimerScreen(
            session = session,
            health = health,
            lastRecord = lastRecord,
            walkMinutes = walkMinutes,
            restSeconds = restSeconds,
            onStart = {
                val missing = (listOf(Manifest.permission.POST_NOTIFICATIONS) + if (healthEnabled) healthPermissions() else emptyList())
                    .filterNot { context.isGranted(it) }
                if (missing.isEmpty()) startSession() else permissions.launch(missing.toTypedArray())
            },
            onRest = { WalkSession.act(context) { s, now -> s.rest(now, restSeconds * 1_000L) } },
            onWalk = { WalkSession.act(context) { s, now -> s.walk(now, walkMinutes * 60_000L) } },
            onEnd = { WalkSession.act(context) { s, now -> s.end(now) } },
            onSettings = { screen = Screen.SETTINGS },
            onHistory = { screen = Screen.HISTORY },
        )
    }
}

/** Ticks while [running]; the timer UI reads it, so only that UI recomposes. */
@Composable
private fun rememberNow(running: Boolean): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(running) {
        while (running) {
            now = SystemClock.elapsedRealtime()
            delay(100)
        }
    }
    return now
}

@Composable
private fun TimerScreen(
    session: Session,
    health: Health,
    lastRecord: SessionRecord?,
    walkMinutes: Int,
    restSeconds: Int,
    onStart: () -> Unit,
    onRest: () -> Unit,
    onWalk: () -> Unit,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
    onHistory: () -> Unit,
) {
    val now = rememberNow(session.isActive)
    val phase = session.phase
    val colors = MaterialTheme.colorScheme
    val resting = phase == Phase.REST || phase == Phase.REST_DONE
    val accent = if (resting) colors.tertiary else colors.primary
    var confirmEnd by remember { mutableStateOf(false) }
    val listState = rememberTransformingLazyColumnState()

    ScreenScaffold(scrollState = listState) { padding ->
        if (session.isCounting) {
            // The indicator observes its lambda via snapshotFlow, so it must read State, not a captured value.
            val progress = rememberUpdatedState(session.progress(now))
            CircularProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.fillMaxSize().padding(2.dp),
                colors = ProgressIndicatorDefaults.colors(
                    indicatorColor = accent,
                    trackColor = accent.copy(alpha = 0.2f),
                ),
                strokeWidth = 6.dp,
            )
        }
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            item { Text(title(session), color = accent, style = MaterialTheme.typography.titleMedium) }
            item {
                val big = when {
                    phase == Phase.IDLE -> formatTime(walkMinutes * 60_000L)
                    session.isCounting -> formatTime(session.remainingMs(now), roundUp = true)
                    else -> formatTime(session.totalMs(now))
                }
                Text(big, style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"))
            }
            item {
                val sub = when {
                    phase == Phase.IDLE -> "$walkMinutes min walk · $restSeconds sec rest"
                    session.isCounting -> "Total ${formatTime(session.totalMs(now))}"
                    else -> "Total · ${walks(session.walksDone)}"
                }
                Text(sub, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (session.tracksHealth) {
                if (phase == Phase.FINISHED) {
                    lastRecord?.let { healthSummary(it) } // the record just saved to history
                } else {
                    item { HealthLine(heart = health.currentHeartRate(now)?.toString(), steps = health.steps) }
                }
            }
            when (phase) {
                Phase.IDLE, Phase.FINISHED -> {
                    item { WideButton("Start", onStart) }
                    item { WideButton("History", onHistory, outlined = true) }
                    item { WideButton("Settings", onSettings, outlined = true) }
                }
                Phase.WALK, Phase.REST -> item { WideButton("End session", { confirmEnd = true }, outlined = true) }
                Phase.WALK_DONE -> {
                    item {
                        WideButton(
                            "Rest ${restSeconds}s", onRest,
                            containerColor = colors.tertiary, contentColor = colors.onTertiary,
                        )
                    }
                    item { WideButton("End session", { confirmEnd = true }, outlined = true) }
                }
                Phase.REST_DONE -> {
                    item { WideButton("Walk ${walkMinutes} min", onWalk) }
                    item { WideButton("End session", { confirmEnd = true }, outlined = true) }
                }
            }
        }
    }

    AlertDialog(
        visible = confirmEnd,
        onDismissRequest = { confirmEnd = false },
        title = { Text("End session?") },
        text = { Text("Total ${formatTime(session.totalMs(now))} · ${walks(session.walksDone)}") },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(onClick = {
                confirmEnd = false
                onEnd()
            })
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { confirmEnd = false }) },
    )
}

/** "♥ 112 · 1,234 steps". Missing values show as "--" while the sensors warm up. */
@Composable
private fun HealthLine(heart: String?, steps: Long?) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = HEART_RED)) { append("♥ ") }
        append(heart ?: "--")
        append("  ·  ${steps?.let { "%,d".format(it) } ?: "--"} steps")
    }
    Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
}


private val HEART_RED = Color(0xFFFF8A80)

// Chart colours, checked with the dataviz palette validator against the black watch surface
// (lightness, chroma, colour-blind separation, contrast: all pass).
private val CHART_LINE = Color(0xFFEE5A4F)
private val CHART_REST = Color(0xFF3B9FE8)
private const val CHART_GAP_MS = 30_000L // no reading for this long (watch loose): break the line

/** Session summary: heart-rate graph + min/avg/max, total steps, steps per walk. Used on Finished and in history. */
private fun TransformingLazyColumnScope.healthSummary(r: SessionRecord) {
    if (!r.tracksHealth) return
    item { SectionLabel("Heart rate (bpm)") }
    if (r.hrSeries.size >= 2) item { HeartRateChart(r) }
    item {
        SummaryText(r.hrAvg?.let { "min ${r.hrMin} · avg $it · max ${r.hrMax}" } ?: "No heart rate data")
    }
    item { SectionLabel("Steps") }
    item { SummaryText(r.steps?.let { "${"%,d".format(it)} total" } ?: "No step data") }
    item { SectionLabel("Steps per walk") }
    item {
        val perWalk = r.stepsPerWalk.stats()
        SummaryText(
            perWalk?.let { "min ${"%,d".format(it.min)} · avg ${"%,d".format(it.avg)} · max ${"%,d".format(it.max)}" }
                ?: "No completed walks"
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun SummaryText(text: String) {
    Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"))
}

/**
 * Heart rate over the session, one series (so no legend box; the section label names it).
 * Rests are shaded, with a small key so they don't rely on colour alone.
 * Y labels are the session's min and max; X runs from 0:00 to the session length.
 */
@Composable
private fun HeartRateChart(r: SessionRecord) {
    val hrMin = r.hrMin ?: return
    val hrMax = r.hrMax ?: return
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val label = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val axisWidth = 30.dp
    // Wide side insets: on a round screen the corners of a full-width chart get clipped.
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(72.dp)) {
            Column(
                Modifier.width(axisWidth).fillMaxHeight().padding(end = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("$hrMax", style = label, color = ink, maxLines = 1, softWrap = false)
                Text("$hrMin", style = label, color = ink, maxLines = 1, softWrap = false)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                // Record times are ms from the session start.
                val span = r.durationMs.coerceAtLeast(1).toFloat()
                fun x(t: Long) = (t / span * size.width).coerceIn(0f, size.width)
                val range = (hrMax - hrMin).coerceAtLeast(1).toFloat()
                val inset = 2.dp.toPx() // keep the 2px line inside the plot at min/max
                fun y(bpm: Int) = inset + (1f - (bpm - hrMin) / range) * (size.height - 2 * inset)

                r.rests.forEach {
                    drawRect(
                        CHART_REST.copy(alpha = 0.28f),
                        topLeft = Offset(x(it.start), 0f),
                        size = Size(x(it.end) - x(it.start), size.height),
                    )
                }
                drawLine(ink.copy(alpha = 0.35f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())

                val points = r.hrSeries
                val path = Path()
                points.forEachIndexed { i, p ->
                    if (i == 0 || p.at - points[i - 1].at > CHART_GAP_MS) path.moveTo(x(p.at), y(p.bpm))
                    else path.lineTo(x(p.at), y(p.bpm))
                }
                drawPath(path, CHART_LINE, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = axisWidth, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("0:00", style = label, color = ink)
            Spacer(Modifier.weight(1f))
            if (r.rests.isNotEmpty()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = CHART_REST)) { append("■ ") }
                        append("rest")
                    },
                    style = label,
                    color = ink,
                )
                Spacer(Modifier.weight(1f))
            }
            Text(formatTime(r.durationMs), style = label, color = ink)
        }
    }
}

/** Past sessions, newest first. Tap to open; long-press to delete. */
@Composable
private fun HistoryScreen(onOpen: (SessionRecord) -> Unit) {
    var records by remember { mutableStateOf<List<SessionRecord>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<SessionRecord?>(null) }
    LaunchedEffect(reload) { records = withContext(Dispatchers.IO) { WalkSession.history() } }
    val listState = rememberTransformingLazyColumnState()

    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding) {
            item { ListHeader { Text("History") } }
            val list = records
            when {
                list == null -> item { Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                list.isEmpty() -> item {
                    Text(
                        "No sessions yet.\nFinished walks appear here.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> items(list.size, key = { list[it].id }) { i ->
                    val r = list[i]
                    Button(
                        onClick = { onOpen(r) },
                        onLongClick = { toDelete = r },
                        onLongClickLabel = "Delete",
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        label = { Text(formatDate(r.startedAtWall), maxLines = 1) },
                        secondaryLabel = { Text(recordLine(r), maxLines = 2) },
                    )
                }
            }
        }
    }

    DeleteDialog(
        record = toDelete,
        onConfirm = {
            WalkSession.delete(it.id)
            toDelete = null
            reload++
        },
        onDismiss = { toDelete = null },
    )
}

/** One past session: same summary as the Finished screen, plus Delete. */
@Composable
private fun DetailScreen(record: SessionRecord, onDelete: (SessionRecord) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            // Date alone in the title: date + time is too wide for the top of a round screen.
            item { Text(formatDay(record.startedAtWall), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) }
            item { Text(formatTime(record.durationMs), style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum")) }
            item {
                Text(
                    "${formatClock(record.startedAtWall)} · ${walks(record.walks)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            healthSummary(record)
            item { WideButton("Delete", { confirm = true }, outlined = true) }
        }
    }
    DeleteDialog(
        record = record.takeIf { confirm },
        onConfirm = {
            confirm = false
            onDelete(it)
        },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun DeleteDialog(record: SessionRecord?, onConfirm: (SessionRecord) -> Unit, onDismiss: () -> Unit) {
    // Keep the last record while the dialog animates out, so its text doesn't vanish mid-animation.
    var shown by remember { mutableStateOf(record) }
    if (record != null) shown = record
    AlertDialog(
        visible = record != null,
        onDismissRequest = onDismiss,
        title = { Text("Delete session?") },
        text = { shown?.let { Text(formatDate(it.startedAtWall), textAlign = TextAlign.Center) } },
        confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = { shown?.let(onConfirm) }) },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = onDismiss) },
    )
}

/** "Sat, Nov 28 · 6:52 PM" in the watch's locale and 12/24 h setting. */
@Composable
private fun formatDate(wallMs: Long) = "${formatDay(wallMs)} · ${formatClock(wallMs)}"

/** "Sat, Nov 28" */
private fun formatDay(wallMs: Long) =
    DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), wallMs).toString()

/** "6:52 PM" or "18:52", following the watch setting. */
@Composable
private fun formatClock(wallMs: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(wallMs))

/** "12:30 · 4 walks · 1,234 steps" */
private fun recordLine(r: SessionRecord) = buildList {
    add(formatTime(r.durationMs))
    add(walks(r.walks))
    r.steps?.let { add("${"%,d".format(it)} steps") }
}.joinToString(" · ")

/** Low-power screen: no ticking, no fills. Shows the clock time the interval ends instead of a countdown. */
@Composable
private fun AmbientScreen(session: Session) {
    val context = LocalContext.current
    val sub = when {
        session.isCounting -> {
            val endsAt = System.currentTimeMillis() + session.remainingMs(SystemClock.elapsedRealtime())
            val skeleton = if (DateFormat.is24HourFormat(context)) "Hms" else "hms"
            "until ${DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), endsAt)}"
        }
        session.isActive -> "Raise wrist to continue"
        else -> ""
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title(session), color = Color.White, style = MaterialTheme.typography.displaySmall)
        if (sub.isNotEmpty()) Text(sub, color = Color.LightGray, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SettingsScreen(
    walkMinutes: Int,
    restSeconds: Int,
    onWalkChange: (Int) -> Unit,
    onRestChange: (Int) -> Unit,
    healthEnabled: Boolean,
    onHealthChange: (Boolean) -> Unit,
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
            item {
                SwitchButton(
                    checked = healthEnabled,
                    onCheckedChange = onHealthChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Heart rate & steps") },
                    secondaryLabel = { Text(if (healthEnabled) "Uses more battery" else "Simple timer only") },
                )
            }
            item { WideButton("Done", onDone) }
        }
    }
}

@Composable
private fun WideButton(
    text: String,
    onClick: () -> Unit,
    outlined: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val modifier = Modifier.fillMaxWidth()
    val label: @Composable () -> Unit = {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
    if (outlined) {
        OutlinedButton(onClick = onClick, modifier = modifier) { label() }
    } else {
        Button(
            onClick = onClick,
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = contentColor),
        ) { label() }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundButton("−", "Decrease $label", onMinus)
        Text(
            text = "$label\n$value",
            modifier = Modifier.widthIn(min = 64.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        RoundButton("+", "Increase $label", onPlus)
    }
}

@Composable
private fun RoundButton(symbol: String, description: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(symbol) }
    }
}

private fun title(s: Session): String = when (s.phase) {
    Phase.IDLE -> "Ready"
    Phase.WALK -> "Walk ${s.walksDone + 1}"
    Phase.WALK_DONE -> "Walk ${s.walksDone} done"
    Phase.REST -> "Rest"
    Phase.REST_DONE -> "Rest done"
    Phase.FINISHED -> "Finished"
}

private fun walks(n: Int) = if (n == 1) "1 walk" else "$n walks"

// roundUp: a countdown shows 0:01 until it truly ends, never 0:00 early.
private fun formatTime(ms: Long, roundUp: Boolean = false): String {
    val s = if (roundUp) (ms + 999) / 1000 else ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(s / 60, s % 60)
}
