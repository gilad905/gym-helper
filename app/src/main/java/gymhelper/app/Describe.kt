package gymhelper.app

import gymhelper.core.Durations
import gymhelper.core.Exercise
import gymhelper.core.LastNext
import gymhelper.core.Plan
import gymhelper.core.RunState
import gymhelper.core.StepKind

/** Human text for the current step, shared by the workout screen and the notification. */
data class StepText(
    /** Big label, e.g. "Set 2 of 3", "Rest", "Moving to machine", "Warmup". */
    val headline: String,
    /** The exercise this step is about (for a transition: the next machine). */
    val exercise: Exercise?,
    /** Smaller line, e.g. "Next: set 3 of 3". */
    val detail: String?,
    /** Button label. */
    val action: String,
    /** Short form for the notification, e.g. "Set 2/3". */
    val short: String,
)

fun describe(run: RunState, plan: Plan): StepText {
    val step = run.step ?: return StepText("Workout complete", null, null, "Close", "Done")
    val ex = plan.workout(run.workoutName)?.exercises?.getOrNull(step.exerciseIndex)
    return when (step.kind) {
        StepKind.SET -> StepText(
            "Set ${step.set} of ${step.totalSets}", ex, null, "Set done", "Set ${step.set}/${step.totalSets}",
        )
        StepKind.REST -> StepText(
            "Rest", ex, "Next: set ${step.set + 1} of ${step.totalSets}", "Skip rest",
            "Rest · next set ${step.set + 1}/${step.totalSets}",
        )
        StepKind.TRANSITION -> StepText(
            "Moving to", ex, null, "I'm ready", "Moving to ${ex?.name ?: "next machine"}",
        )
        StepKind.TIMED -> {
            val label = step.phase?.let { LastNext.phaseLabel(it) }
                ?: if (step.totalSets > 1) "Set ${step.set} of ${step.totalSets}" else "Cardio"
            val started = run.counting || run.paused
            StepText(label, ex, null, if (started) "Finish early" else "Start", label)
        }
    }
}

/** "Latzug (05) — Lat Pulldown" -> "Latzug (05)": the part before the dash. */
fun shortName(name: String): String = name.split(Regex("\\s+[—–-]\\s+"), limit = 2)[0].trim()

/** "Set 2 of 3" for the set you're on or about to do (during rest: the next set). */
fun setLabel(run: RunState): String? {
    val step = run.step ?: return null
    return when (step.kind) {
        StepKind.SET -> "Set ${step.set} of ${step.totalSets}"
        StepKind.REST -> "Set ${step.set + 1} of ${step.totalSets}"
        StepKind.TRANSITION -> run.steps.drop(run.index + 1)
            .firstOrNull { it.kind == StepKind.SET || it.kind == StepKind.TIMED }
            ?.let { if (it.phase != null) null else "Set 1 of ${it.totalSets}" }
        StepKind.TIMED -> step.phase?.let { LastNext.phaseLabel(it) } ?: "Set ${step.set} of ${step.totalSets}"
    }
}

/** What the notification and the home screen widget show for a running workout. */
data class WorkoutStatus(
    /** Big line: countdown and stage, e.g. "1:30 · Rest". */
    val title: String,
    /** Small line: short machine name and the set, e.g. "Latzug (05) · Set 2 of 3". */
    val text: String,
    /** Status bar chip text (Live Update). */
    val chip: String,
    /** Main button label, e.g. "Set done". */
    val primary: String,
    /** "Mute" or "Unmute". */
    val mute: String,
)

/** Null when no workout is running (or it has finished). */
fun workoutStatus(run: RunState?, plan: Plan, muted: Boolean, now: Long = System.currentTimeMillis()): WorkoutStatus? {
    if (run == null || run.done) return null
    val step = run.step ?: return null
    val t = describe(run, plan)
    val counting = step.kind != StepKind.SET && (run.counting || run.paused)
    val time = if (counting || step.kind != StepKind.SET) Durations.format(((run.remainingMs(now) + 999) / 1000).toInt()) else null
    val stage = when (step.kind) {
        StepKind.SET -> t.headline                       // "Set 2 of 3"
        StepKind.REST -> "Rest"
        StepKind.TRANSITION -> "Next machine"
        StepKind.TIMED -> t.headline                     // "Warmup", "Main walk", ...
    } + if (run.paused) " (paused)" else ""
    // Small line: short machine name (before the dash) and the set.
    val name = t.exercise?.name?.let { shortName(it) } ?: run.workoutName
    // (For a set or a timed phase, the big line already says which one.)
    val set = if (step.kind == StepKind.REST || step.kind == StepKind.TRANSITION) setLabel(run) else null
    return WorkoutStatus(
        title = if (time != null) "$time · $stage" else stage,
        text = listOfNotNull(name, set).joinToString(" · "),
        chip = time ?: "Set ${step.set}/${step.totalSets}",
        primary = t.action,
        mute = if (muted) "Unmute" else "Mute",
    )
}
