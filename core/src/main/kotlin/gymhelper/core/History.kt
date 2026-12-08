package gymhelper.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One completed set (or cardio phase) with the values in effect when it was done. */
@Serializable
data class SetLog(
    val exerciseKey: String,
    val exerciseIndex: Int = 0,
    val set: Int,
    val phase: String? = null,
    val at: Long,
    /** Exercise name plus every property value at the time, e.g. "Reps" -> "12". */
    val values: Map<String, String>,
)

@Serializable
data class Session(
    val id: Long,
    val workoutName: String,
    val startedAt: Long,
    val endedAt: Long,
    val sets: List<SetLog>,
    /** Your notes for this workout (from the Workout complete page). */
    val notes: String = "",
) {
    /** Sets grouped by exercise, in the order they were done. */
    fun byExercise(): List<Pair<String, List<SetLog>>> =
        sets.groupBy { it.exerciseKey }.map { (k, v) -> k to v }

    /** One summary per exercise (not per set or per section). */
    fun summaries(): List<ExerciseSummary> = byExercise().map { (key, logs) ->
        val values = logs.last().values
        val name = values[LastNext.NAME_KEY] ?: key
        val hidden = setOf(LastNext.NAME_KEY, Keys.TYPE, Keys.SETS, Keys.REST)
        val own = values.filterKeys { it !in hidden && LastNext.SEP !in it }.toList()
        val sections = logs.mapNotNull { l -> l.phase }.distinct().map { ph ->
            val label = LastNext.phaseLabel(ph)
            val prefixes = listOf(ph + LastNext.SEP, label + LastNext.SEP)
            SectionSummary(
                label,
                values.mapNotNull { (k, v) -> prefixes.firstOrNull { k.startsWith(it) }?.let { k.removePrefix(it) to v } },
            )
        }
        val planned = values[Keys.SETS]?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
        ExerciseSummary(key, name, setsDone = if (sections.isEmpty()) logs.size else 0, setsPlanned = planned, values = own, sections = sections)
    }
}

data class SectionSummary(val name: String, val values: List<Pair<String, String>>)

data class ExerciseSummary(
    val key: String,
    val name: String,
    /** Sets done (0 for sectioned cardio). */
    val setsDone: Int,
    val setsPlanned: Int?,
    val values: List<Pair<String, String>>,
    val sections: List<SectionSummary>,
)

/** Property values changed in one Save of edits. */
@Serializable
data class ChangeRecord(val at: Long, val changes: List<ValueChange>)

@Serializable
data class History(
    val sessions: List<Session> = emptyList(),
    /** Every saved property change (not notes), newest last. */
    val changeLog: List<ChangeRecord> = emptyList(),
) {
    fun setNotes(id: Long, notes: String) = copy(sessions = sessions.map { if (it.id == id) it.copy(notes = notes) else it })
    fun addChanges(at: Long, changes: List<ValueChange>) =
        if (changes.isEmpty()) this else copy(changeLog = changeLog + ChangeRecord(at, changes))
    fun removeChanges(at: Long) = copy(changeLog = changeLog.filterNot { it.at == at })


    /** Values used for this exercise in the most recent session that included it. */
    fun lastValues(exerciseKey: String): Map<String, String>? =
        sessions.asSequence()
            .sortedByDescending { it.startedAt }
            .mapNotNull { s -> s.sets.lastOrNull { it.exerciseKey == exerciseKey } }
            .firstOrNull()?.values

    fun add(s: Session) = copy(sessions = sessions + s)
    fun remove(id: Long) = copy(sessions = sessions.filterNot { it.id == id })

    /** Exercise progress: (date, value) for one property across sessions, oldest first. */
    fun progress(exerciseKey: String, key: String): List<Pair<Long, String>> =
        sessions.sortedBy { it.startedAt }.mapNotNull { s ->
            s.sets.lastOrNull { it.exerciseKey == exerciseKey }?.values?.get(key)?.let { s.startedAt to it }
        }
}

/** "45 min", or past an hour "1 hr 5 min" / "2 hrs 10 min". */
fun formatMinutes(mins: Long): String =
    if (mins < 60) "$mins min" else "${mins / 60} hr${if (mins / 60 == 1L) "" else "s"} ${mins % 60} min"

object LastNext {
    /** Snapshot of an exercise's values for logging. */
    fun snapshot(e: Exercise): Map<String, String> = buildMap {
        put(NAME_KEY, e.name)
        for (p in e.props) if (!e.isTextProp(p.key)) put(p.key, p.value)
        for (sec in e.sections) for (p in sec.props) put(sectionKey(sec.name, p.key), p.value)
    }

    /** "12 → 15" when last differs from next, otherwise just next. */
    fun display(last: String?, next: String): String =
        if (last == null || last.trim() == next.trim()) next else "$last → $next"

    const val NAME_KEY = "_name"

    const val SEP = " · "

    /** History key for a section property, e.g. "Warmup · Slope". */
    fun sectionKey(section: String, key: String) = "$section$SEP$key"

    /** "WARMUP" (old saves) -> "Warmup"; section names unchanged. */
    fun phaseLabel(phase: String): String = when (phase) {
        "WARMUP" -> "Warmup"
        "MAIN" -> "Main walk"
        "COOLDOWN" -> "Cooldown"
        else -> phase
    }
}

object HistoryMarkdown {
    private val dateFmt = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm")

    fun write(history: History, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("# Workout history\n\n")
        fun date(at: Long) = dateFmt.format(Instant.ofEpochMilli(at).atZone(zone))
        fun vals(v: List<Pair<String, String>>) = v.joinToString(", ") { "${it.first} ${it.second}" }
        val entries = history.sessions.map { it.startedAt to it } + history.changeLog.map { it.at to it }
        for ((_, entry) in entries.sortedByDescending { it.first }) {
            when (entry) {
                is Session -> {
                    val s = entry
                    val mins = ((s.endedAt - s.startedAt) / 60000).coerceAtLeast(0)
                    append("## ").append(date(s.startedAt)).append(" · ").append(s.workoutName)
                        .append(" (").append(formatMinutes(mins)).append(")\n\n")
                    if (s.notes.isNotBlank()) append("> ").append(s.notes.trim().replace("\n", "\n> ")).append("\n\n")
                    for (x in s.summaries()) {
                        append("### ").append(x.name).append('\n')
                        if (x.setsDone > 0) {
                            append("- Sets: ").append(x.setsDone).append(x.setsPlanned?.let { "/$it" } ?: "").append('\n')
                        }
                        if (x.values.isNotEmpty()) append("- ").append(vals(x.values)).append('\n')
                        for (sec in x.sections) append("- ").append(sec.name).append(": ").append(vals(sec.values)).append('\n')
                        append('\n')
                    }
                }
                is ChangeRecord -> {
                    append("## ").append(date(entry.at)).append(" · Plan changes\n\n")
                    for (c in entry.changes) {
                        append("- ").append(c.exercise).append(" — ").append(c.key).append(": ")
                            .append(c.from).append(" → ").append(c.to).append('\n')
                    }
                    append('\n')
                }
            }
        }
    }.trimEnd() + "\n"
}
