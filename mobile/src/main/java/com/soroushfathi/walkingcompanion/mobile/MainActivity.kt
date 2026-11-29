package com.soroushfathi.walkingcompanion.mobile

import android.Manifest
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.soroushfathi.walkingcompanion.session.Phase
import com.soroushfathi.walkingcompanion.session.Session
import com.soroushfathi.walkingcompanion.session.SessionRecord
import com.soroushfathi.walkingcompanion.session.WalkSession
import com.soroushfathi.walkingcompanion.session.formatClock
import com.soroushfathi.walkingcompanion.session.formatCount
import com.soroushfathi.walkingcompanion.session.formatDate
import com.soroushfathi.walkingcompanion.session.formatDay
import com.soroushfathi.walkingcompanion.session.formatTime
import com.soroushfathi.walkingcompanion.session.recordLine
import com.soroushfathi.walkingcompanion.session.stats
import com.soroushfathi.walkingcompanion.session.steps
import com.soroushfathi.walkingcompanion.session.title
import com.soroushfathi.walkingcompanion.session.walks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Same keys and defaults as the watch app, so both feel the same out of the box.
private const val KEY_WALK = "walk_minutes"
private const val KEY_REST = "rest_seconds"
private const val KEY_HEALTH = "health_enabled"

private enum class Screen { TIMER, SETTINGS, HISTORY, DETAIL }

// Walk = green (primary), rest = sky blue (tertiary): the watch palette.
private val colors = darkColorScheme(
    primary = Color(0xFF8EE6A0),
    onPrimary = Color(0xFF00391A),
    primaryContainer = Color(0xFF1F5130),
    onPrimaryContainer = Color(0xFFA9F5B8),
    tertiary = Color(0xFF8FD3FF),
    onTertiary = Color(0xFF00344F),
    tertiaryContainer = Color(0xFF004B70),
    onTertiaryContainer = Color(0xFFCAE6FF),
    background = Color.Black,
    surface = Color.Black,
)

private val HEART_RED = Color(0xFFFF8A80)

// Chart colours, checked with the dataviz palette validator against the black surface (shared with the watch).
private val CHART_LINE = Color(0xFFEE5A4F)
private val CHART_REST = Color(0xFF3B9FE8)
private const val CHART_GAP_MS = 30_000L // no reading for this long (watch loose): break the line

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Restores a session the app was killed in the middle of, and restarts its timer service.
        WalkSession.init(this, WalkService::class.java)
        if (WalkSession.state.value.isActive) WalkSession.act(this) { s, _ -> s }
        setContent {
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { WalkApp() }
            }
        }
    }
}

@Composable
private fun WalkApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("walk_settings", Context.MODE_PRIVATE) }
    var walkMinutes by remember { mutableIntStateOf(prefs.getInt(KEY_WALK, 3)) }
    var restSeconds by remember { mutableIntStateOf(prefs.getInt(KEY_REST, 30)) }
    var stepsEnabled by remember { mutableStateOf(prefs.getBoolean(KEY_HEALTH, true)) }
    var screen by rememberSaveable { mutableStateOf(Screen.TIMER) }
    var detail by remember { mutableStateOf<SessionRecord?>(null) }
    val session by WalkSession.state.collectAsState()
    val health by WalkSession.health.collectAsState()
    val lastRecord by WalkSession.lastRecord.collectAsState()
    val hasStepSensor = remember { context.stepSensor() != null }

    fun startSession() {
        val tracksHealth = stepsEnabled && context.canCountSteps()
        WalkSession.act(context) { s, now -> s.start(now, walkMinutes * 60_000L, tracksHealth) }
    }
    // Ask first, then start. Denied permissions only mean no steps / no notification; the timer works either way.
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startSession()
    }

    BackHandler(enabled = screen != Screen.TIMER) {
        screen = if (screen == Screen.DETAIL) Screen.HISTORY else Screen.TIMER
    }

    when {
        screen == Screen.HISTORY -> HistoryScreen(
            onOpen = { detail = it; screen = Screen.DETAIL },
            onBack = { screen = Screen.TIMER },
        )
        screen == Screen.DETAIL && detail != null -> DetailScreen(
            record = detail!!,
            onBack = { screen = Screen.HISTORY },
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
            stepsEnabled = stepsEnabled && hasStepSensor,
            hasStepSensor = hasStepSensor,
            onStepsChange = {
                stepsEnabled = it
                prefs.edit().putBoolean(KEY_HEALTH, it).apply()
            },
            onBack = { screen = Screen.TIMER },
        )
        else -> TimerScreen(
            session = session,
            steps = health.steps,
            lastRecord = lastRecord,
            walkMinutes = walkMinutes,
            restSeconds = restSeconds,
            onStart = {
                val wanted = listOf(Manifest.permission.POST_NOTIFICATIONS) +
                    if (stepsEnabled && hasStepSensor) listOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyList()
                val missing = wanted.filterNot { context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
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

private val tnum = "tnum"

@Composable
private fun TimerScreen(
    session: Session,
    steps: Long?,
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

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title(session), color = accent, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
            // The indicator reads its lambda while drawing, so it must read State, not a captured value.
            val progress = rememberUpdatedState(if (session.isCounting) session.progress(now) else 0f)
            CircularProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.fillMaxSize(),
                color = accent,
                trackColor = accent.copy(alpha = 0.2f),
                strokeWidth = 12.dp,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val big = when {
                    phase == Phase.IDLE -> formatTime(walkMinutes * 60_000L)
                    session.isCounting -> formatTime(session.remainingMs(now), roundUp = true)
                    else -> formatTime(session.totalMs(now))
                }
                Text(big, style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = tnum))
                val sub = when {
                    phase == Phase.IDLE -> "$walkMinutes min walk · $restSeconds sec rest"
                    session.isCounting -> "Total ${formatTime(session.totalMs(now))}"
                    else -> "Total · ${walks(session.walksDone)}"
                }
                Text(sub, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = tnum))
            }
        }
        Spacer(Modifier.height(16.dp))
        if (session.tracksHealth && session.isActive) {
            Text(
                steps(steps ?: 0),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = tnum),
            )
        }
        Spacer(Modifier.height(24.dp))
        when (phase) {
            Phase.IDLE, Phase.FINISHED -> {
                BigButton("Start", onStart)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onHistory, Modifier.weight(1f).height(52.dp)) { Text("History") }
                    OutlinedButton(onSettings, Modifier.weight(1f).height(52.dp)) { Text("Settings") }
                }
            }
            Phase.WALK, Phase.REST -> EndButton { confirmEnd = true }
            Phase.WALK_DONE -> {
                BigButton("Rest ${restSeconds}s", onRest, colors.tertiary, colors.onTertiary)
                Spacer(Modifier.height(12.dp))
                EndButton { confirmEnd = true }
            }
            Phase.REST_DONE -> {
                BigButton("Walk $walkMinutes min", onWalk)
                Spacer(Modifier.height(12.dp))
                EndButton { confirmEnd = true }
            }
        }
        if (phase == Phase.FINISHED) lastRecord?.takeIf { it.tracksHealth }?.let {
            Spacer(Modifier.height(24.dp))
            Summary(it)
        }
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End session?") },
            text = { Text("Total ${formatTime(session.totalMs(now))} · ${walks(session.walksDone)}") },
            confirmButton = {
                TextButton({
                    confirmEnd = false
                    onEnd()
                }) { Text("End") }
            },
            dismissButton = { TextButton({ confirmEnd = false }) { Text("Keep going") } },
        )
    }
}

@Composable
private fun BigButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Button(
        onClick,
        Modifier.fillMaxWidth().height(64.dp),
        colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = contentColor),
    ) { Text(text, style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun EndButton(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().height(52.dp)) { Text("End session") }
}

/** Session summary: heart-rate chart + min/avg/max (watch sessions), total steps, steps per walk. */
@Composable
private fun Summary(r: SessionRecord) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Phones have no heart-rate sensor: phone sessions only show steps.
            r.hrAvg?.let { avg ->
                SectionLabel(buildAnnotatedString {
                    withStyle(SpanStyle(color = HEART_RED)) { append("♥ ") }
                    append("Heart rate (bpm)")
                })
                if (r.hrSeries.size >= 2) HeartRateChart(r)
                StatRow(r.hrMin?.toLong(), avg.toLong(), r.hrMax?.toLong())
                HorizontalDivider()
            }
            SectionLabel(buildAnnotatedString { append("Steps") })
            Text(
                r.steps?.let { "${formatCount(it)} total" } ?: "No step data",
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = tnum),
            )
            SectionLabel(buildAnnotatedString { append("Steps per walk") })
            val perWalk = r.stepsPerWalk.stats()
            if (perWalk == null) Text("No completed walks", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else StatRow(perWalk.min, perWalk.avg, perWalk.max)
        }
    }
}

@Composable
private fun SectionLabel(text: androidx.compose.ui.text.AnnotatedString) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun StatRow(min: Long?, avg: Long?, max: Long?) {
    Row(Modifier.fillMaxWidth()) {
        listOf("min" to min, "avg" to avg, "max" to max).forEach { (label, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v?.let(::formatCount) ?: "--", style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = tnum))
                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Heart rate over the session, one series (so no legend box; the section label names it).
 * Rests are shaded, with a small key so they don't rely on colour alone.
 */
@Composable
private fun HeartRateChart(r: SessionRecord) {
    val hrMin = r.hrMin ?: return
    val hrMax = r.hrMax ?: return
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val label = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = tnum)
    val axisWidth = 32.dp
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = "Heart rate chart, $hrMin to $hrMax bpm over ${formatTime(r.durationMs)}"
        }
    ) {
        Row(Modifier.fillMaxWidth().height(160.dp)) {
            Column(
                Modifier.width(axisWidth).fillMaxHeight().padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("$hrMax", style = label, color = ink, maxLines = 1)
                Text("$hrMin", style = label, color = ink, maxLines = 1)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                // Record times are ms from the session start.
                val span = r.durationMs.coerceAtLeast(1).toFloat()
                fun x(t: Long) = (t / span * size.width).coerceIn(0f, size.width)
                val range = (hrMax - hrMin).coerceAtLeast(1).toFloat()
                val inset = 2.dp.toPx() // keep the line inside the plot at min/max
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
        Row(Modifier.fillMaxWidth().padding(start = axisWidth, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { actions() },
            )
        },
        content = content,
    )
}

/** Past sessions from this phone and the watch, newest first. */
@Composable
private fun HistoryScreen(onOpen: (SessionRecord) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var records by remember { mutableStateOf<List<SessionRecord>?>(null) }
    val synced by WalkSession.historyVersion.collectAsState() // reload when a watch session arrives
    LaunchedEffect(synced) { records = withContext(Dispatchers.IO) { WalkSession.history() } }

    Page("History", onBack) { padding ->
        val list = records
        when {
            list == null -> Unit
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    "No sessions yet.\nFinished walks from this phone and your watch appear here.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp),
                )
            }
            else -> LazyColumn(contentPadding = padding) {
                items(list, key = { it.id }) { r ->
                    ListItem(
                        headlineContent = { Text(formatDate(context, r.startedAtWall)) },
                        supportingContent = { Text(recordLine(r)) },
                        trailingContent = r.device?.let { { Text(it, style = MaterialTheme.typography.labelMedium) } },
                        modifier = Modifier.clickable { onOpen(r) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

/** One past session: summary, plus Delete. */
@Composable
private fun DetailScreen(record: SessionRecord, onBack: () -> Unit, onDelete: (SessionRecord) -> Unit) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    Page(
        formatDay(record.startedAtWall),
        onBack,
        actions = { IconButton({ confirm = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete session") } },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(formatTime(record.durationMs), style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = tnum))
            Text(
                listOfNotNull(formatClock(context, record.startedAtWall), walks(record.walks), record.device).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (record.tracksHealth) {
                Spacer(Modifier.height(24.dp))
                Summary(record)
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete session?") },
            text = { Text(formatDate(context, record.startedAtWall)) },
            confirmButton = {
                TextButton({
                    confirm = false
                    onDelete(record)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsScreen(
    walkMinutes: Int,
    restSeconds: Int,
    onWalkChange: (Int) -> Unit,
    onRestChange: (Int) -> Unit,
    stepsEnabled: Boolean,
    hasStepSensor: Boolean,
    onStepsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Page("Settings", onBack) { padding ->
        Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Stepper(
                label = "Walk",
                value = "$walkMinutes min",
                onMinus = { onWalkChange((walkMinutes - 1).coerceAtLeast(1)) },
                onPlus = { onWalkChange((walkMinutes + 1).coerceAtMost(60)) },
            )
            Stepper(
                label = "Rest",
                value = "$restSeconds sec",
                onMinus = { onRestChange((restSeconds - 5).coerceAtLeast(5)) },
                onPlus = { onRestChange((restSeconds + 5).coerceAtMost(600)) },
            )
            ListItem(
                headlineContent = { Text("Count steps") },
                supportingContent = {
                    Text(if (hasStepSensor) "Uses the phone's step sensor" else "This phone has no step sensor")
                },
                trailingContent = { Switch(stepsEnabled, onStepsChange, enabled = hasStepSensor) },
            )
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = tnum)) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onMinus, Modifier.semantics { contentDescription = "Decrease $label" }) { Text("−") }
                FilledTonalIconButton(onPlus, Modifier.semantics { contentDescription = "Increase $label" }) { Text("+") }
            }
        },
    )
}
