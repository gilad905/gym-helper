package gymhelper.core

import kotlinx.serialization.Serializable

/** A whole training plan: a weekly schedule plus the workouts it refers to. */
@Serializable
data class Plan(
    val title: String = "Gym",
    val schedule: List<ScheduleEntry> = emptyList(),
    val workouts: List<Workout> = emptyList(),
) {
    fun workout(name: String): Workout? = workouts.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }

    /** The workout scheduled for [day] (1 = Monday ... 7 = Sunday), if any. */
    fun workoutForDay(day: Int): Workout? =
        schedule.firstOrNull { it.day == day }?.let { workout(it.workout) }
}

/** [day] uses ISO numbering: 1 = Monday ... 7 = Sunday. */
@Serializable
data class ScheduleEntry(val day: Int, val workout: String)

@Serializable
data class Workout(
    val name: String,
    val exercises: List<Exercise> = emptyList(),
)

enum class ExerciseType { STRENGTH, CARDIO, TREADMILL }

/** A key/value property such as "Reps: 12 - 15" or "Seat: 7". Order is kept for round-tripping. */
@Serializable
data class Prop(val key: String, val value: String)

/** Old (v1) treadmill warmup/cooldown; only read from old saves and converted to [Section]s. */
@Serializable
data class Phase(
    val duration: String,
    val props: List<Prop> = emptyList(),
) {
    val durationSec: Int get() = Durations.parse(duration) ?: 180
}

@Serializable
data class Exercise(
    /** Full display name as written, e.g. "Beinstreckung (14) — Leg Extension". */
    val name: String,
    val image: String? = null,
    val props: List<Prop> = emptyList(),
    /** Legacy, see [Phase]. */
    val warmup: Phase? = null,
    /** Legacy, see [Phase]. */
    val cooldown: Phase? = null,
    /** Cardio sections run back to back (e.g. Warmup, Main walk, Cooldown). Each has a Duration. */
    val sections: List<Section> = emptyList(),
    /**
     * Recent value changes, by property key (section props: [LastNext.sectionKey]). Drives the
     * "old → new" arrow, shown for a week after the change.
     */
    val changes: Map<String, PropChange> = emptyMap(),
) {
    /** The old value to show as "old → new", if [key] changed less than a week ago. */
    fun arrowFrom(key: String, current: String, now: Long): String? =
        changes[key]?.takeIf { now - it.at < PropChange.SHOW_FOR_MS && it.from.trim() != current.trim() }?.from

    /** Every value property, including section ones, by change key. */
    fun valuesByKey(): Map<String, String> = buildMap {
        for (p in props) if (!isTextProp(p.key)) put(p.key, p.value)
        for (sec in sections) for (p in sec.props) put(LastNext.sectionKey(sec.name, p.key), p.value)
    }
    fun prop(key: String): String? = props.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    val type: ExerciseType
        get() {
            when (prop(Keys.TYPE)?.trim()?.lowercase()) {
                "treadmill" -> return ExerciseType.TREADMILL
                "cardio" -> return ExerciseType.CARDIO
                "strength" -> return ExerciseType.STRENGTH
            }
            val n = name.lowercase()
            if ("treadmill" in n || "laufband" in n) return ExerciseType.TREADMILL
            return if (prop(Keys.DURATION) != null || sections.isNotEmpty()) ExerciseType.CARDIO else ExerciseType.STRENGTH
        }

    val sets: Int get() = prop(Keys.SETS)?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() } ?: 1
    val restSec: Int? get() = prop(Keys.REST)?.let { Durations.parse(it) }
    val durationSec: Int? get() = prop(Keys.DURATION)?.let { Durations.parse(it) }

    /** Machine number in parentheses, e.g. "14" from "Beinstreckung (14) — Leg Extension". */
    val machine: String? get() = Regex("\\((\\d+)\\)").find(name)?.groupValues?.get(1)

    /**
     * Converts old-style data to sections: legacy warmup/cooldown phases, and a treadmill without
     * sections (it gets Warmup 3 min, Main walk with its settings, Cooldown 3 min).
     */
    fun normalized(): Exercise {
        if (sections.isNotEmpty()) return if (warmup != null || cooldown != null) copy(warmup = null, cooldown = null) else this
        val isTreadmill = type == ExerciseType.TREADMILL
        if (!isTreadmill && warmup == null && cooldown == null) return this
        // Settings that belong to the main part move into it; Type/Instructions/Notes stay.
        val stays = { p: Prop -> isTextProp(p.key) || p.key.equals(Keys.TYPE, true) || p.key.equals(Keys.SETS, true) || p.key.equals(Keys.REST, true) }
        val mainProps = props.filterNot(stays)
        val main = Section(
            if (isTreadmill) "Main walk" else "Main",
            listOf(Prop(Keys.DURATION, prop(Keys.DURATION) ?: "3 min")) + mainProps.filterNot { it.key.equals(Keys.DURATION, true) },
        )
        val w = warmup ?: if (isTreadmill) Phase("3 min") else null
        val c = cooldown ?: if (isTreadmill) Phase("3 min") else null
        val secs = listOfNotNull(
            w?.let { Section("Warmup", listOf(Prop(Keys.DURATION, it.duration)) + it.props) },
            main,
            c?.let { Section("Cooldown", listOf(Prop(Keys.DURATION, it.duration)) + it.props) },
        )
        val keepType = if (isTreadmill && prop(Keys.TYPE) == null && !name.lowercase().let { "treadmill" in it || "laufband" in it }) {
            listOf(Prop(Keys.TYPE, "treadmill"))
        } else emptyList()
        return copy(props = keepType + props.filter(stays), warmup = null, cooldown = null, sections = secs)
    }

    /** Props shown as text blocks rather than values. */
    fun isTextProp(key: String) = key.equals(Keys.INSTRUCTIONS, true) || key.equals(Keys.NOTES, true)

    /** Stable key for matching history entries to this exercise. */
    val historyKey: String get() = name.trim().lowercase()
}

@Serializable
data class PropChange(val from: String, val at: Long) {
    companion object {
        const val SHOW_FOR_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/**
 * Notes which values differ between [before] and [after] (e.g. when edits are saved). A new change
 * restarts the week, showing the value it replaced.
 */
fun recordChanges(before: Plan, after: Plan, now: Long): Plan = after.copy(
    workouts = after.workouts.map { w ->
        val oldW = before.workout(w.name)
        w.copy(exercises = w.exercises.map { e ->
            val old = oldW?.exercises?.firstOrNull { it.historyKey == e.historyKey } ?: return@map e
            val oldValues = old.valuesByKey()
            val changed = e.valuesByKey().filter { (k, v) -> oldValues[k] != null && oldValues[k]!!.trim() != v.trim() }
            if (changed.isEmpty()) e
            else e.copy(changes = e.changes + changed.mapValues { (k, _) -> PropChange(oldValues[k]!!, now) })
        })
    },
)

/** One property value that changed when edits were saved. */
@Serializable
data class ValueChange(val workout: String, val exercise: String, val key: String, val from: String, val to: String)

/** Value changes between two versions of the plan (text props like Notes are ignored). */
fun valueChanges(before: Plan, after: Plan): List<ValueChange> = after.workouts.flatMap { w ->
    val oldW = before.workout(w.name) ?: return@flatMap emptyList()
    w.exercises.flatMap { e ->
        val old = oldW.exercises.firstOrNull { it.historyKey == e.historyKey } ?: return@flatMap emptyList()
        val oldValues = old.valuesByKey()
        e.valuesByKey().mapNotNull { (k, v) ->
            val o = oldValues[k] ?: return@mapNotNull null
            if (o.trim() == v.trim()) null else ValueChange(w.name, e.name, k, o, v)
        }
    }
}

/** A named part of a cardio exercise. Always has a Duration prop (3 min by default). */
@Serializable
data class Section(
    val name: String,
    val props: List<Prop> = listOf(Prop(Keys.DURATION, "3 min")),
) {
    fun prop(key: String): String? = props.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
    val durationSec: Int get() = prop(Keys.DURATION)?.let { Durations.parse(it) } ?: 180

    /** Ensures a Duration prop exists (first), defaulting to 3 min. */
    fun withDuration(): Section =
        if (props.any { it.key.equals(Keys.DURATION, true) }) this else copy(props = listOf(Prop(Keys.DURATION, "3 min")) + props)
}

fun Plan.normalized(): Plan = copy(workouts = workouts.map { w -> w.copy(exercises = w.exercises.map { it.normalized() }) })

/** Moves the item at [from] to [to] (both indexes into this list). */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    val m = toMutableList()
    val x = m.removeAt(from)
    m.add(to, x)
    return m
}

object Keys {
    const val TYPE = "Type"
    const val SETS = "Sets"
    const val REPS = "Reps"
    const val WEIGHT = "Weight"
    const val REST = "Rest"
    const val DURATION = "Duration"
    const val WARMUP = "Warmup"
    const val COOLDOWN = "Cooldown"
    const val INSTRUCTIONS = "Instructions"
    const val NOTES = "Notes"
}

object Durations {
    /**
     * Parses "1 min 30 sec", "10 minutes", "25 min", "1:30", "90s", "90" (seconds) and "1.5 min".
     * Returns seconds, or null if nothing recognisable.
     */
    fun parse(text: String): Int? {
        val t = text.trim().lowercase()
        Regex("^(\\d+):(\\d{1,2})$").find(t)?.let {
            return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()
        }
        var total = 0.0
        var found = false
        val unit = Regex("(\\d+(?:[.,]\\d+)?)\\s*(h|hours?|hrs?|m|mins?|minutes?|s|secs?|seconds?)\\b")
        for (m in unit.findAll(t)) {
            found = true
            val n = m.groupValues[1].replace(',', '.').toDouble()
            total += when (m.groupValues[2].first()) {
                'h' -> n * 3600
                'm' -> n * 60
                else -> n
            }
        }
        if (found) return total.toInt()
        return Regex("^(\\d+)$").find(t)?.groupValues?.get(1)?.toInt()
    }

    fun format(sec: Int): String {
        val s = if (sec < 0) 0 else sec
        return "%d:%02d".format(s / 60, s % 60)
    }
}

object Days {
    private val names = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    val short = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** "Mon", "monday", "Thur" -> 1..7, or null. */
    fun parse(text: String): Int? {
        val t = text.trim().lowercase()
        if (t.length < 3) return null
        val i = names.indexOf(t.take(3))
        return if (i >= 0) i + 1 else null
    }
}
