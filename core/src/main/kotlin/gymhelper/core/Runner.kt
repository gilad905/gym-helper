package gymhelper.core

import kotlinx.serialization.Serializable

enum class StepKind {
    /** A strength set: waits for "Set done". */
    SET,
    /** A timed set (cardio, treadmill phase): counts down once started. */
    TIMED,
    /** Rest between sets of the same machine. */
    REST,
    /** Moving to the next machine. */
    TRANSITION,
}

@Serializable
data class Step(
    val kind: StepKind,
    val exerciseIndex: Int,
    /** 1-based set number this step belongs to (for REST: the set just finished). */
    val set: Int,
    val totalSets: Int,
    val durationSec: Int = 0,
    /** Section name for TIMED steps of a sectioned exercise (old saves: WARMUP/MAIN/COOLDOWN). */
    val phase: String? = null,
    /** Starts its countdown by itself when reached (rest, transition, every section after the first). */
    val autoStart: Boolean = false,
    /** Index of the section, for sectioned cardio. */
    val section: Int? = null,
)

object Steps {
    fun build(workout: Workout, transitionSec: Int, defaultRestSec: Int): List<Step> =
        build(workout, workout.exercises.indices.toList(), transitionSec, defaultRestSec)

    /** Steps for the exercises in [order] (indexes into the workout), with transitions between them. */
    fun build(workout: Workout, order: List<Int>, transitionSec: Int, defaultRestSec: Int): List<Step> {
        val out = mutableListOf<Step>()
        order.forEachIndexed { k, i ->
            val e = workout.exercises[i].normalized()
            val last = k == order.lastIndex
            when {
                e.sections.isNotEmpty() -> {
                    // Sections run back to back: Start the first, the rest follow on their own.
                    e.sections.forEachIndexed { k, sec ->
                        out += Step(StepKind.TIMED, i, 1, 1, sec.durationSec, phase = sec.name, autoStart = k > 0, section = k)
                    }
                }
                e.type != ExerciseType.STRENGTH -> {
                    val sets = e.sets.coerceAtLeast(1)
                    for (s in 1..sets) {
                        out += Step(StepKind.TIMED, i, s, sets, e.durationSec ?: 0)
                        if (s < sets) out += Step(StepKind.REST, i, s, sets, e.restSec ?: defaultRestSec, autoStart = true)
                    }
                }
                else -> {
                    val sets = e.sets.coerceAtLeast(1)
                    for (s in 1..sets) {
                        out += Step(StepKind.SET, i, s, sets)
                        if (s < sets) out += Step(StepKind.REST, i, s, sets, e.restSec ?: defaultRestSec, autoStart = true)
                    }
                }
            }
            if (!last) out += Step(StepKind.TRANSITION, order[k + 1], 1, 1, transitionSec, autoStart = true)
        }
        return out
    }
}

/**
 * Persistent state of a running workout. Timers are stored as an end timestamp so they stay
 * correct across screen-off and process death.
 */
@Serializable
data class RunState(
    val workoutName: String,
    val steps: List<Step>,
    val index: Int = 0,
    /** Epoch millis at which the current countdown ends; null when not counting. */
    val endsAt: Long? = null,
    /** Remaining millis while paused; null when not paused. */
    val pausedRemaining: Long? = null,
    val startedAt: Long,
    val log: List<SetLog> = emptyList(),
    /** Workout notes typed during the run; saved with the session. */
    val notes: String = "",
) {
    val step: Step? get() = steps.getOrNull(index)
    val done: Boolean get() = index >= steps.size
    val counting: Boolean get() = endsAt != null
    val paused: Boolean get() = pausedRemaining != null

    fun remainingMs(now: Long): Long = when {
        pausedRemaining != null -> pausedRemaining
        endsAt != null -> (endsAt - now).coerceAtLeast(0)
        else -> (step?.durationSec ?: 0) * 1000L
    }

    private fun isWork(st: Step) = st.kind == StepKind.SET || st.kind == StepKind.TIMED

    /** Exercises with at least one set/phase already behind you (not counting the current one). */
    fun doneExercises(): Set<Int> {
        val before = steps.take(index).filter { isWork(it) }.map { it.exerciseIndex }.toSet()
        val cur = step
        return if (cur != null && isWork(cur)) before - cur.exerciseIndex else before
    }

    /** Exercises still ahead, in the order they'll come (the current one first). */
    fun remainingOrder(): List<Int> = steps.drop(index).filter { isWork(it) }.map { it.exerciseIndex }.distinct()

    /** 1-based position of the current machine among all machines visited so far. */
    fun machineNumber(): Int =
        (steps.take(index).filter { isWork(it) }.map { it.exerciseIndex } + listOfNotNull(step?.exerciseIndex)).distinct().size

    /**
     * True when you're between machines: moving to the next one, or at its first set and not
     * started yet. Then any remaining exercise can be picked as the next one.
     */
    val canChooseNext: Boolean
        get() {
            val st = step ?: return false
            if (st.kind == StepKind.TRANSITION) return true
            if (!isWork(st) || counting || paused) return false
            if (st.set != 1 || (st.section ?: 0) != 0 || (st.phase != null && st.section == null && st.phase != "WARMUP")) return false
            // Nothing of this exercise done yet.
            return steps.take(index).none { it.exerciseIndex == st.exerciseIndex && isWork(it) }
        }

    /** Same run with every exercise index passed through [map] (after the plan's order changed). */
    fun reindexed(map: (Int) -> Int): RunState = copy(
        steps = steps.map { it.copy(exerciseIndex = map(it.exerciseIndex)) },
        log = log.map { it.copy(exerciseIndex = map(it.exerciseIndex)) },
    )

    /** The next step that needs you at a machine (for "up next" display). */
    fun nextWorkStep(): Step? = steps.drop(index + 1).firstOrNull { it.kind == StepKind.SET || it.kind == StepKind.TIMED }
}

/** What the runner wants the outside world to do after an action. */
enum class RunEvent { BEEP, FINISHED }

data class RunResult(val state: RunState, val events: List<RunEvent> = emptyList())

/** Pure state transitions for a workout run. [snapshot] supplies the exercise values to log for a set. */
class Runner(private val snapshot: (exerciseIndex: Int) -> Pair<String, Map<String, String>>) {

    fun start(workout: Workout, transitionSec: Int, defaultRestSec: Int, now: Long): RunState {
        val steps = Steps.build(workout, transitionSec, defaultRestSec)
        return enter(RunState(workout.name, steps, startedAt = now), 0, now)
    }

    /** The big button: "Set done" on a set, "Start" on a timed set, "Skip" on a countdown. */
    fun primary(s: RunState, now: Long): RunResult {
        val step = s.step ?: return RunResult(s)
        return when {
            step.kind == StepKind.SET -> finishWork(s, now)
            step.kind == StepKind.TIMED && !s.counting && !s.paused ->
                RunResult(s.copy(endsAt = now + step.durationSec * 1000L))
            step.kind == StepKind.TIMED -> finishWork(s, now)
            else -> advance(s, now)
        }
    }

    /** Call regularly; fires when a countdown reaches zero. */
    fun tick(s: RunState, now: Long): RunResult {
        val end = s.endsAt ?: return RunResult(s)
        if (s.paused || now < end) return RunResult(s)
        val step = s.step!!
        val r = if (step.kind == StepKind.TIMED) finishWork(s, now) else advance(s, now)
        return r.copy(events = listOf(RunEvent.BEEP) + r.events)
    }

    fun togglePause(s: RunState, now: Long): RunState = when {
        s.paused -> s.copy(endsAt = now + s.pausedRemaining!!, pausedRemaining = null)
        s.counting -> s.copy(pausedRemaining = (s.endsAt!! - now).coerceAtLeast(0), endsAt = null)
        else -> s
    }

    fun addTime(s: RunState, sec: Int): RunState = when {
        s.paused -> s.copy(pausedRemaining = s.pausedRemaining!! + sec * 1000L)
        s.counting -> s.copy(endsAt = s.endsAt!! + sec * 1000L)
        else -> s
    }

    /**
     * Makes [exerciseIndex] the next exercise (see [RunState.canChooseNext]). The rest keep their
     * plan order. A running machine-switch timer keeps running.
     */
    fun chooseNext(s: RunState, workout: Workout, exerciseIndex: Int, transitionSec: Int, defaultRestSec: Int): RunState {
        if (!s.canChooseNext) return s
        val remaining = s.remainingOrder()
        if (exerciseIndex !in remaining || remaining.firstOrNull() == exerciseIndex) return s
        val order = listOf(exerciseIndex) + remaining.filter { it != exerciseIndex }
        val head = s.steps.take(s.index)
        val step = s.step!!
        return if (step.kind == StepKind.TRANSITION) {
            val moving = step.copy(exerciseIndex = exerciseIndex)
            s.copy(steps = head + moving + Steps.build(workout, order, transitionSec, defaultRestSec))
        } else {
            s.copy(steps = head + Steps.build(workout, order, transitionSec, defaultRestSec), endsAt = null, pausedRemaining = null)
        }
    }

    /**
     * The exercise at [from] was dragged to [to] in the plan ([workout] is the plan after the move).
     * Indexes in the run are updated, and the exercises not started yet follow the new order.
     * The current exercise and any running timer are kept.
     */
    fun moveExercise(s: RunState, workout: Workout, from: Int, to: Int, transitionSec: Int, defaultRestSec: Int): RunState {
        if (from == to) return s
        val newOrder = workout.exercises.indices.toList().moved(from, to)   // position -> old index
        val newIndex = IntArray(newOrder.size).also { a -> newOrder.forEachIndexed { pos, old -> a[old] = pos } }
        fun map(i: Int) = newIndex.getOrElse(i) { i }
        val r = s.reindexed(::map)
        val step = r.step ?: return r
        val cur = step.exerciseIndex
        val others = r.remainingOrder().filter { it != cur }.sorted()
        val head = r.steps.take(r.index)
        return when {
            step.kind == StepKind.TRANSITION || r.canChooseNext -> {
                // Current machine not started yet: it stays next, the rest follow the plan order.
                val order = listOf(cur) + others
                if (step.kind == StepKind.TRANSITION) r.copy(steps = head + step + Steps.build(workout, order, transitionSec, defaultRestSec))
                else r.copy(steps = head + Steps.build(workout, order, transitionSec, defaultRestSec))
            }
            else -> {
                // Mid-exercise: finish its remaining steps, then the rest in plan order.
                val rest = r.steps.drop(r.index)
                val curSteps = rest.takeWhile { it.exerciseIndex == cur && it.kind != StepKind.TRANSITION }
                val tail = if (others.isEmpty()) emptyList()
                else listOf(Step(StepKind.TRANSITION, others[0], 1, 1, transitionSec, autoStart = true)) +
                    Steps.build(workout, others, transitionSec, defaultRestSec)
                r.copy(steps = head + curSteps + tail)
            }
        }
    }

    /** Skip forward without logging. */
    fun skip(s: RunState, now: Long): RunResult = advance(s, now)

    /** Go back one step (does not remove logged sets). */
    fun back(s: RunState, now: Long): RunState {
        if (s.index <= 0) return s.copy(endsAt = null, pausedRemaining = null)
        var i = s.index - 1
        // Going back onto a rest/transition is rarely useful; land on the previous work step.
        while (i > 0 && s.steps[i].kind != StepKind.SET && s.steps[i].kind != StepKind.TIMED) i--
        return s.copy(index = i, endsAt = null, pausedRemaining = null)
    }

    private fun finishWork(s: RunState, now: Long): RunResult {
        val step = s.step!!
        val (key, values) = snapshot(step.exerciseIndex)
        val entry = SetLog(
            exerciseKey = key,
            exerciseIndex = step.exerciseIndex,
            set = step.set,
            phase = step.phase,
            at = now,
            values = values,
        )
        return advance(s.copy(log = s.log + entry), now)
    }

    private fun advance(s: RunState, now: Long): RunResult {
        val next = enter(s, s.index + 1, now)
        return RunResult(next, if (next.done) listOf(RunEvent.FINISHED) else emptyList())
    }

    private fun enter(s: RunState, index: Int, now: Long): RunState {
        val step = s.steps.getOrNull(index)
        val ends = if (step != null && step.autoStart && step.durationSec > 0) now + step.durationSec * 1000L else null
        return s.copy(index = index, endsAt = ends, pausedRemaining = null)
    }
}
