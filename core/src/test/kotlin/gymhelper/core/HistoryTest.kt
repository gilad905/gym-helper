package gymhelper.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HistoryTest {
    @Test
    fun lastNextShowsPreviousSessionValue() {
        val ex = Exercise("Latzug (05) — Lat Pulldown", props = listOf(Prop("Reps", "12"), Prop("Weight", "25 kg")))
        val log = SetLog(ex.historyKey, 0, 1, null, 1000, LastNext.snapshot(ex))
        val h = History().add(Session(1, "Full Body", 0, 2000, listOf(log)))

        val updated = ex.copy(props = listOf(Prop("Reps", "15"), Prop("Weight", "25 kg")))
        val last = h.lastValues(updated.historyKey)!!
        assertEquals("12 → 15", LastNext.display(last["Reps"], updated.prop("Reps")!!))
        assertEquals("25 kg", LastNext.display(last["Weight"], updated.prop("Weight")!!))
        assertEquals("15", LastNext.display(null, "15"))
    }

    @Test
    fun picksMostRecentSession() {
        val ex = Exercise("Row")
        fun s(id: Long, at: Long, reps: String) =
            Session(id, "W", at, at + 1, listOf(SetLog(ex.historyKey, 0, 1, null, at, mapOf("Reps" to reps))))
        val h = History(listOf(s(2, 200, "14"), s(1, 100, "12")))
        assertEquals("14", h.lastValues(ex.historyKey)!!["Reps"])
        assertEquals(listOf(100L to "12", 200L to "14"), h.progress(ex.historyKey, "Reps"))
    }

    @Test
    fun writesHistoryMarkdown() {
        val log = SetLog("row", 0, 1, null, 0, mapOf(LastNext.NAME_KEY to "Seated Row", "Reps" to "12", "Weight" to "15 kg"))
        val md = HistoryMarkdown.write(History(listOf(Session(1, "Full Body", 0, 3_600_000, listOf(log)))), ZoneOffset.UTC)
        assertTrue("## Thu 1970-01-01 00:00 · Full Body (1 hr 0 min)" in md, md)
        assertTrue("### Seated Row\n- Sets: 1\n- Reps 12, Weight 15 kg" in md, md)
    }

    @Test
    fun formatsLongDurations() {
        assertEquals("59 min", formatMinutes(59))
        assertEquals("1 hr 5 min", formatMinutes(65))
        assertEquals("2 hrs 10 min", formatMinutes(130))
    }

    @Test
    fun oneSummaryPerExerciseAndSectionsOnlyOwnValues() {
        val row = Exercise("Row", props = listOf(Prop("Sets", "3"), Prop("Reps", "12")))
        val tm = Exercise("Treadmill", sections = listOf(
            Section("Warmup", listOf(Prop("Duration", "3 min"), Prop("Slope", "2"))),
            Section("Main walk", listOf(Prop("Duration", "25 min"), Prop("Slope", "6"))),
        ))
        val logs = (1..3).map { SetLog(row.historyKey, 0, it, null, it.toLong(), LastNext.snapshot(row)) } +
            tm.sections.mapIndexed { i, sec -> SetLog(tm.historyKey, 1, 1, sec.name, 10L + i, LastNext.snapshot(tm)) }
        val s = Session(1, "W", 0, 1, logs, notes = "Felt strong")
        val (r, t) = s.summaries()
        assertEquals(3, r.setsDone); assertEquals(3, r.setsPlanned)
        assertEquals(listOf("Reps" to "12"), r.values)
        assertEquals(listOf("Warmup", "Main walk"), t.sections.map { it.name })
        assertEquals(listOf("Duration" to "25 min", "Slope" to "6"), t.sections[1].values)
        assertTrue(t.values.isEmpty())

        val plan = Plan(workouts = listOf(Workout("W", listOf(row))))
        val plan2 = Plan(workouts = listOf(Workout("W", listOf(row.copy(props = listOf(Prop("Sets", "3"), Prop("Reps", "15")))))))
        val h = History(listOf(s)).addChanges(100, valueChanges(plan, plan2))
        assertEquals(listOf(ValueChange("W", "Row", "Reps", "12", "15")), h.changeLog.single().changes)
        val md = HistoryMarkdown.write(h, ZoneOffset.UTC)
        assertTrue("> Felt strong" in md, md)
        assertTrue("- Row — Reps: 12 → 15" in md, md)
        assertTrue("- Main walk: Duration 25 min, Slope 6" in md, md)
    }
}

class ChangeArrowTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun plan(reps: String, slope: String = "4") = Plan(workouts = listOf(Workout("W", listOf(
        Exercise("Latzug (05)", props = listOf(Prop("Reps", reps), Prop("Notes", "x"))),
        Exercise("Treadmill", sections = listOf(Section("Main walk", listOf(Prop("Duration", "25 min"), Prop("Slope", slope))))),
    ))))

    @Test
    fun arrowForAWeekThenResetByNewChange() {
        val p1 = recordChanges(plan("12"), plan("15"), now = 0)
        val lat = p1.workouts[0].exercises[0]
        assertEquals("12", lat.arrowFrom("Reps", "15", now = 6 * day))
        assertEquals(null, lat.arrowFrom("Reps", "15", now = 7 * day))   // a week later: just the value

        // Another change within the week restarts it, from the value it replaced.
        val p2 = recordChanges(p1, p1.copy(workouts = listOf(p1.workouts[0].copy(exercises = listOf(
            lat.copy(props = listOf(Prop("Reps", "18"), Prop("Notes", "x"))), p1.workouts[0].exercises[1])))), now = 5 * day)
        val lat2 = p2.workouts[0].exercises[0]
        assertEquals("15", lat2.arrowFrom("Reps", "18", now = 11 * day))
        assertEquals(null, lat2.arrowFrom("Reps", "18", now = 12 * day))
    }

    @Test
    fun sectionPropsAndNoChange() {
        val p = recordChanges(plan("12", "4"), plan("12", "5"), now = 0)
        val t = p.workouts[0].exercises[1]
        assertEquals("4", t.arrowFrom(LastNext.sectionKey("Main walk", "Slope"), "5", now = day))
        assertEquals(null, p.workouts[0].exercises[0].arrowFrom("Reps", "12", now = day))
    }
}
