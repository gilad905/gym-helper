package gymhelper.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gymhelper.app.AppState
import gymhelper.app.Beeper
import gymhelper.app.describe
import gymhelper.app.setLabel
import gymhelper.app.shortName
import gymhelper.core.Durations
import gymhelper.core.Plan
import gymhelper.core.RunState
import gymhelper.core.StepKind
import kotlinx.coroutines.delay

@Composable
fun RunScreen(run: RunState, plan: Plan, locked: Boolean, modifier: Modifier = Modifier) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(200) }
    }
    var confirmEnd by remember { mutableStateOf(false) }

    if (run.done) {
        Finished(run, modifier)
        return
    }
    val step = run.step!!
    val t = describe(run, plan)
    val workout = plan.workout(run.workoutName)
    val wi = AppState.runWorkoutIndex()
    val exCount = workout?.exercises?.size ?: 0
    val remaining = run.remainingMs(now)
    val hasTimer = step.kind != StepKind.SET

    val stage = stageOf(step)
    val colors = stageColors(stage)
    // The current machine's card is open; the others are collapsed. Moving on re-opens the new one.
    var expanded by remember(step.exerciseIndex) { mutableStateOf(setOf(step.exerciseIndex)) }

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Where the big timer card sits in the scrolling content; once it's mostly scrolled out of
    // view, a slim copy of it stays pinned at the top.
    var cardTop by remember { mutableIntStateOf(0) }
    // Where each exercise card sits in the scrolling content, to jump to it.
    val exerciseY = remember { mutableStateMapOf<Int, Int>() }
    var listTop by remember { mutableIntStateOf(0) }
    var cardHeight by remember { mutableIntStateOf(Int.MAX_VALUE / 2) }
    val folded = scroll.value > cardTop + cardHeight * 0.6f
    val timeText = Durations.format(((remaining + 999) / 1000).toInt())

    Column(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = folded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                color = colors.container,
                contentColor = colors.content,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth().clickable { Beeper.stop(); scope.launch { scroll.scrollTo(0) } },
            ) {
                // Just the current exercise (short name), its set, and the timer.
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            t.exercise?.name?.let { shortName(it) } ?: run.workoutName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        setLabel(run)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (hasTimer) {
                        Spacer(Modifier.width(12.dp))
                        Text(timeText, fontSize = 32.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LinearProgressIndicator(
                progress = { workoutProgress(run, now) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                workoutIcon(run.workoutName)?.let {
                    Icon(it, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "${run.workoutName} · machine ${run.machineNumber()} of $exCount",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = colors.container, contentColor = colors.content),
                modifier = Modifier
                    .onGloballyPositioned { c ->
                        cardTop = c.positionInParent().y.toInt()
                        cardHeight = c.size.height
                    }
                    .clickable { Beeper.stop() }, // tapping the timer box silences the alert
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(stageIcon(stage), null, Modifier.size(32.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(t.headline, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    }
                    t.exercise?.let {
                        // Tap the name to scroll down to its details.
                        Text(
                            it.name,
                            style = MaterialTheme.typography.titleLarge,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable {
                                Beeper.stop()
                                val i = step.exerciseIndex
                                expanded = expanded + i
                                scope.launch { exerciseY[i]?.let { y -> scroll.animateScrollTo(listTop + y) } }
                            },
                        )
                    }
                    t.detail?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    if (hasTimer) {
                        Text(
                            timeText,
                            fontSize = 88.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (run.paused) Text("Paused", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    } else {
                        val rest = t.exercise?.restSec ?: AppState.settings.value.defaultRestSec
                        Text(
                            if (step.set < step.totalSets) "Rest after this set: ${Durations.format(rest)}"
                            else "Last set, then ${Durations.format(AppState.settings.value.transitionSec)} to switch machines",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = AppState::back, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Back")
                }
                FilledTonalButton(
                    onClick = AppState::togglePause, enabled = run.counting || run.paused, modifier = Modifier.weight(1f),
                ) { Icon(if (run.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (run.paused) "Resume" else "Pause") }
                FilledTonalButton(
                    onClick = { AppState.addTime(30) }, enabled = run.counting || run.paused, modifier = Modifier.weight(1f),
                ) { Text("+30") }
                FilledTonalButton(onClick = AppState::skip, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.SkipNext, "Skip")
                }
            }

            // Notes for this workout, any time during it; they're saved with the workout.
            EditField(run.notes, AppState::setRunNotes, Modifier.fillMaxWidth(), label = "Workout notes", singleLine = false)

            val done = run.doneExercises()
            val ahead = run.remainingOrder()
            // Always in plan order; done ones stay in place, ticked, and are skipped when moving on.
            // In edit mode, drag the ≡ handle to reorder; the rest of the workout follows the new order.
            val exList = workout?.exercises.orEmpty()
            ReorderableColumn(
                items = exList,
                enabled = !locked,
                spacing = 12.dp,
                modifier = Modifier.onGloballyPositioned { c -> listTop = c.positionInParent().y.toInt() },
                onMove = { from, to ->
                    AppState.moveExercise(wi, from, to)
                    expanded = expanded.map { j -> if (j == from) to else if (j == to) from else j }.toSet()
                },
            ) { i, e, handle ->
                ExerciseCard(
                    wi, i, e, locked,
                    modifier = Modifier
                        .onGloballyPositioned { c -> exerciseY[i] = c.positionInParent().y.toInt() }
                        .then(if (i == step.exerciseIndex) Modifier.silenceOnTouch() else Modifier),
                    expanded = i in expanded,
                    onToggle = {
                        if (i == step.exerciseIndex) Beeper.stop()
                        val opening = i !in expanded
                        if (opening && run.canChooseNext && i != step.exerciseIndex && i in ahead) {
                            // Picked a different machine while between machines: make it the next one.
                            AppState.chooseNext(i)
                        } else {
                            expanded = if (opening) expanded + i else expanded - i
                        }
                    },
                    highlight = i == step.exerciseIndex,
                    done = i in done,
                    dragHandle = handle,
                )
            }
            TextButton(onClick = { confirmEnd = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(4.dp)); Text("End workout")
            }
        }
        Surface(tonalElevation = 3.dp) {
            val go = step.kind == StepKind.SET || step.kind == StepKind.TRANSITION ||
                (step.kind == StepKind.TIMED && !run.counting && !run.paused)
            val icon = when {
                step.kind == StepKind.SET -> Icons.Filled.Check
                step.kind == StepKind.TRANSITION -> Icons.AutoMirrored.Filled.ArrowForward
                go -> Icons.Filled.PlayArrow
                step.kind == StepKind.TIMED -> Icons.Filled.Flag
                else -> Icons.Filled.SkipNext
            }
            Button(
                onClick = AppState::primary,
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(88.dp),
                colors = if (go) goButtonColors() else ButtonDefaults.filledTonalButtonColors(),
            ) {
                Icon(icon, null, Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text(t.action, fontSize = 24.sp, fontWeight = FontWeight.Medium) // fixed size, ignores the text size setting
            }
        }
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End workout?") },
            text = { Text("Sets done so far (${run.log.size}) are saved to history.") },
            confirmButton = { TextButton(onClick = { confirmEnd = false; AppState.stop() }) { Text("End") } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Keep going") } },
        )
    }
}

/**
 * How far through the workout you are. All-timed workouts (cardio) advance smoothly with elapsed
 * time over the total duration; workouts with sets go step by step.
 */
private fun workoutProgress(run: RunState, now: Long): Float {
    if (run.steps.isEmpty()) return 0f
    if (run.steps.any { it.kind == StepKind.SET }) return (run.index.toFloat() / run.steps.size).coerceIn(0f, 1f)
    val total = run.steps.sumOf { it.durationSec.toLong() } * 1000L
    if (total <= 0) return 0f
    val before = run.steps.take(run.index).sumOf { it.durationSec.toLong() } * 1000L
    val cur = run.step?.let { it.durationSec * 1000L - run.remainingMs(now) } ?: 0L
    return ((before + cur).toFloat() / total).coerceIn(0f, 1f)
}

/** Any touch on this element silences a ringing alert, without taking the touch away from it. */
private fun Modifier.silenceOnTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.any { it.pressed && !it.previousPressed }) Beeper.stop()
        }
    }
}

@Composable
private fun Finished(run: RunState, modifier: Modifier) {
    val last = run.log.lastOrNull()?.at ?: run.startedAt
    val mins = ((last - run.startedAt) / 60000).coerceAtLeast(0)
    // Notes go straight into this workout's history entry (its id is the start time).
    var notes by remember(run.startedAt) { mutableStateOf(AppState.sessionNotes(run.startedAt)) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.EmojiEvents, null, Modifier.size(96.dp), tint = Color(0xFFF9A825))
        Spacer(Modifier.height(12.dp))
        Text("Workout complete", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text("${run.workoutName} · ${run.log.size} sets · ${gymhelper.core.formatMinutes(mins)}", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Saved to history. Tap ✏️ on the plan to set next session's targets.",
            textAlign = TextAlign.Center,
        )
        if (run.log.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            NormalTextSize {
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it; AppState.setSessionNotes(run.startedAt, it) },
                label = { Text("Notes for this workout") },
                placeholder = { Text("How did it go?") },
                leadingIcon = { Icon(Icons.Filled.EditNote, null) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = AppState::dismissFinished, modifier = Modifier.height(56.dp)) {
            Icon(Icons.Filled.Check, null); Spacer(Modifier.width(8.dp)); Text("Close")
        }
    }
}
