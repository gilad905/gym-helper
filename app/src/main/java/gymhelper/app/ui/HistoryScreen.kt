package gymhelper.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gymhelper.app.AppState
import gymhelper.core.ChangeRecord
import gymhelper.core.ExerciseSummary
import gymhelper.core.Session
import gymhelper.core.formatMinutes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val fmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm")
private fun date(at: Long) = fmt.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

/** One row of the timeline: a workout, or a saved set of plan changes. */
private sealed interface Entry { val at: Long; val key: String }
private data class SessionEntry(val s: Session) : Entry { override val at = s.startedAt; override val key = "s${s.id}" }
private data class ChangeEntry(val c: ChangeRecord) : Entry { override val at = c.at; override val key = "c${c.at}" }

@Composable
fun HistoryScreen(locked: Boolean, modifier: Modifier = Modifier) {
    val history by AppState.history.collectAsStateWithLifecycle()
    val entries = remember(history) {
        (history.sessions.map { SessionEntry(it) } + history.changeLog.map { ChangeEntry(it) }).sortedByDescending { it.at }
    }
    var toDelete by remember { mutableStateOf<Entry?>(null) }
    var confirmAll by remember { mutableStateOf(false) }

    if (entries.isEmpty()) {
        Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.History, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text("No workouts yet", style = MaterialTheme.typography.headlineSmall)
            Text("Finished workouts and plan changes show up here.")
        }
        return
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val n = history.sessions.size
                val c = history.changeLog.size
                Text(
                    "$n workout${if (n == 1) "" else "s"}" + if (c > 0) " · $c plan change${if (c == 1) "" else "s"}" else "",
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { confirmAll = true }) {
                    Icon(Icons.Filled.DeleteSweep, null); Spacer(Modifier.width(4.dp)); Text("Delete all")
                }
            }
        }
        items(entries, key = { it.key }) { e ->
            when (e) {
                is SessionEntry -> SessionCard(e.s) { toDelete = e }
                is ChangeEntry -> ChangeCard(e.c) { toDelete = e }
            }
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Delete all history?") },
            text = { Text("All workouts and plan changes will be deleted for good, and the last → next values start over. Export first if you want a copy.") },
            confirmButton = { TextButton(onClick = { AppState.deleteAllSessions(); confirmAll = false }) { Text("Delete all") } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } },
        )
    }

    toDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(if (e is SessionEntry) "Delete this workout?" else "Delete these plan changes?") },
            text = { Text((if (e is SessionEntry) e.s.workoutName + ", " else "") + date(e.at)) },
            confirmButton = {
                TextButton(onClick = {
                    when (e) {
                        is SessionEntry -> AppState.deleteSession(e.s.id)
                        is ChangeEntry -> AppState.deleteChangeRecord(e.c.at)
                    }
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, container: Color, content: Color) {
    Box(Modifier.size(44.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(s: Session, onDelete: () -> Unit) {
    var open by rememberSaveable(s.id) { mutableStateOf(false) }
    var editNotes by remember { mutableStateOf(false) }
    if (editNotes) NotesDialog(s) { editNotes = false }
    val summaries = remember(s) { s.summaries() }
    val cs = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth().animateContentSize().clickable { open = !open }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(workoutIcon(s.workoutName) ?: Icons.Filled.EventAvailable, cs.primaryContainer, cs.onPrimaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.workoutName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(date(s.startedAt), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete workout", tint = cs.onSurfaceVariant) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val mins = ((s.endedAt - s.startedAt) / 60000).coerceAtLeast(0)
                Pill(Icons.Filled.Schedule, formatMinutes(mins))
                Pill(Icons.Filled.FitnessCenter, "${summaries.size} exercise${if (summaries.size == 1) "" else "s"}")
                val sets = summaries.sumOf { it.setsDone }
                if (sets > 0) Pill(Icons.Filled.Layers, "$sets sets")
            }
            if (s.notes.isNotBlank()) Notes(s.notes) { editNotes = true }
            else TextButton(onClick = { editNotes = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(Icons.Filled.EditNote, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Add notes")
            }
            if (open) {
                for (x in summaries) {
                    HorizontalDivider()
                    ExerciseRow(x)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Less" else "Details",
                    tint = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Notes(text: String, onEdit: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp), onClick = onEdit) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Icon(Icons.Filled.EditNote, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(text.trim(), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Edit, "Edit notes", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/** Edit a past workout's notes; Save writes them to history, Cancel leaves them as they were. */
@Composable
private fun NotesDialog(s: Session, onClose: () -> Unit) {
    var text by remember { mutableStateOf(s.notes) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Workout notes") },
        text = {
            Column {
                Text("${s.workoutName} · ${date(s.startedAt)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(8.dp))
                NormalTextSize {
                    OutlinedTextField(text, { text = it }, placeholder = { Text("How did it go?") }, minLines = 4,
                        modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton(onClick = { AppState.setSessionNotes(s.id, text.trim()); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseRow(x: ExerciseSummary) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(x.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (x.setsDone > 0) {
                val full = x.setsPlanned == null || x.setsDone >= x.setsPlanned!!
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(16.dp), tint = if (full) GoGreen else cs.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(
                    "${x.setsDone}${x.setsPlanned?.let { "/$it" } ?: ""} sets",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (full) GoGreen else cs.onSurfaceVariant,
                )
            }
        }
        if (x.values.isNotEmpty()) ValueChips(x.values)
        for (sec in x.sections) {
            val stage = when {
                "warm" in sec.name.lowercase() -> Stage.WARMUP
                "cool" in sec.name.lowercase() -> Stage.COOLDOWN
                else -> Stage.WORK
            }
            val colors = stageColors(stage)
            Row(verticalAlignment = Alignment.Top) {
                Surface(color = colors.container, contentColor = colors.content, shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(stageIcon(stage), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(sec.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.width(8.dp))
                ValueChips(sec.values, Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValueChips(values: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, v) in values) Pill(propIcon(k), "$k $v")
    }
}

@Composable
private fun Pill(icon: ImageVector?, text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChangeCard(c: ChangeRecord, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    OutlinedCard(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = cs.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.Filled.Tune, cs.tertiaryContainer, cs.onTertiaryContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Plan changes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(date(c.at), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete plan changes", tint = cs.onSurfaceVariant) }
            }
            for ((exercise, changes) in c.changes.groupBy { it.workout to it.exercise }) {
                Text("${shortNameOf(exercise.second)} · ${exercise.first}", style = MaterialTheme.typography.titleSmall)
                for (ch in changes) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                        Icon(propIcon(ch.key.substringAfterLast(" · ")) ?: Icons.Filled.Tune, null, Modifier.size(16.dp), tint = cs.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(ch.key, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(ch.from, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 4.dp).size(14.dp), tint = cs.onSurfaceVariant)
                        Text(ch.to, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun shortNameOf(name: String) = gymhelper.app.shortName(name)
