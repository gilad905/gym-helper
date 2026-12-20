package gymhelper.app

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import gymhelper.core.Exercise
import gymhelper.core.History
import gymhelper.core.LastNext
import gymhelper.core.Plan
import gymhelper.core.RunEvent
import gymhelper.core.RunState
import gymhelper.core.Runner
import gymhelper.core.Session
import gymhelper.core.Workout
import gymhelper.core.moved
import gymhelper.core.normalized
import gymhelper.core.recordChanges
import gymhelper.core.valueChanges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Settings(
    val transitionSec: Int = 90,
    val defaultRestSec: Int = 90,
    val muted: Boolean = false,
    val vibrate: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** 0 = small, 1 = normal, 2 = large, 3 = huge. Doesn't affect the big timer or the main button. */
    val textSize: Int = 1,
    /** Alert length: 6 (two groups of three), 3 or 1 beeps. */
    val beeps: Int = 6,
)

class GymApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.init(this)
    }
}

/** Process-wide app state: plan, history, settings and the running workout. Saved as JSON files. */
object AppState {
    private const val DRAFT_BASE = "plan.before-edit.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Application
    lateinit var dir: File
        private set

    private val _plan = MutableStateFlow(Plan())
    private val _history = MutableStateFlow(History())
    private val _settings = MutableStateFlow(Settings())
    private val _run = MutableStateFlow<RunState?>(null)
    private val _locked = MutableStateFlow(true)

    val plan: StateFlow<Plan> = _plan
    val history: StateFlow<History> = _history
    val settings: StateFlow<Settings> = _settings
    val run: StateFlow<RunState?> = _run
    /** Plan editing lock. Always starts locked. */
    val locked: StateFlow<Boolean> = _locked

    /** Live Update (status bar chip) diagnosis, shown in Settings. */
    val liveUpdateStatus = MutableStateFlow("Start a workout to check")

    /** The plan as it was when editing was unlocked; Cancel goes back to it. */
    private var draftBase: Plan? = null

    private val runner = Runner { i -> exerciseOfRun(i)?.let { it.historyKey to LastNext.snapshot(it) } ?: ("?" to emptyMap()) }

    @OptIn(FlowPreview::class)
    fun init(application: Application) {
        app = application
        dir = application.filesDir
        // normalized(): older saves had treadmill warmup/cooldown; they become sections.
        load("plan.json", Plan.serializer())?.let { _plan.value = it.normalized() }
        // Edits that were neither saved nor cancelled before the app was closed: keep them and
        // reopen in editing mode, so Save / Cancel still work.
        load(DRAFT_BASE, Plan.serializer())?.let { draftBase = it.normalized(); _locked.value = false }
        load("history.json", History.serializer())?.let { _history.value = it }
        load("settings.json", Settings.serializer())?.let { _settings.value = it }
        load("run.json", RunState.serializer())?.let { _run.value = it }

        // While unlocked, edits are only a draft: they're written when you tap Save.
        // Every change is written to disk right away, also while editing; the plan from before
        // unlocking is kept separately so Cancel can restore it, even after a restart.
        _plan.drop(1).debounce(300).onEach { save("plan.json", Plan.serializer(), it) }.launchIn(scope)
        _history.drop(1).onEach { save("history.json", History.serializer(), it) }.launchIn(scope)
        _settings.drop(1).onEach { save("settings.json", Settings.serializer(), it) }.launchIn(scope)
        _run.drop(1).debounce(200).onEach {
            if (it == null) File(dir, "run.json").delete() else save("run.json", RunState.serializer(), it)
        }.launchIn(scope)

        // Home screen widget: the service refreshes it while a workout runs; this catches the
        // workout starting, finishing and being closed.
        _run.map { it == null to (it?.done == true) }.distinctUntilChanged()
            .onEach { WorkoutWidget.update(app) }.launchIn(scope)

        if (_run.value != null) ensureService()
    }

    private fun <T> load(name: String, s: KSerializer<T>): T? = try {
        File(dir, name).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(s, it) }
    } catch (e: Exception) {
        null
    }

    @Synchronized
    private fun <T> save(name: String, s: KSerializer<T>, value: T) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(json.encodeToString(s, value))
        tmp.renameTo(File(dir, name))
    }

    // ---- lock, mute, settings ----

    fun unlock() {
        val base = _plan.value
        draftBase = base
        _locked.value = false
        scope.launch { save(DRAFT_BASE, Plan.serializer(), base) }
    }

    fun hasUnsavedEdits(): Boolean = draftBase != null && draftBase != _plan.value

    /** Keep the edits and lock again. */
    fun saveEdits() {
        // Changed values get an "old → new" arrow for a week.
        draftBase?.let { base ->
            val t = now()
            // Property changes (not notes) also go to the history log.
            _history.value = _history.value.addChanges(t, valueChanges(base, _plan.value))
            _plan.value = recordChanges(base, _plan.value, t)
        }
        draftBase = null
        _locked.value = true
        val p = _plan.value
        scope.launch {
            save("plan.json", Plan.serializer(), p)
            File(dir, DRAFT_BASE).delete()
        }
    }

    /** Throw away everything changed since unlocking, and lock again. */
    fun cancelEdits() {
        draftBase?.let { base ->
            // A running workout follows the restored exercise order (matched by name).
            val r = _run.value
            val now = _plan.value.workout(r?.workoutName ?: "")
            val old = base.workout(r?.workoutName ?: "")
            if (r != null && now != null && old != null) {
                val map = now.exercises.map { e -> old.exercises.indexOfFirst { it.historyKey == e.historyKey } }
                if (map.none { it < 0 }) _run.value = r.reindexed { i -> map.getOrElse(i) { i } }
            }
            _plan.value = base
        }
        draftBase = null
        _locked.value = true
        val p = _plan.value
        scope.launch {
            save("plan.json", Plan.serializer(), p)
            File(dir, DRAFT_BASE).delete()
        }
    }
    fun toggleMute() { _settings.value = _settings.value.copy(muted = !_settings.value.muted) }
    fun updateSettings(f: (Settings) -> Settings) { _settings.value = f(_settings.value) }

    // ---- plan editing ----

    /** Replaces the plan (import). Saved right away, even while editing is unlocked. */
    fun setPlan(p: Plan) {
        _plan.value = p
        if (draftBase != null) {
            draftBase = p
            scope.launch { save(DRAFT_BASE, Plan.serializer(), p) }
        }
        scope.launch { save("plan.json", Plan.serializer(), p) }
    }

    fun updatePlan(f: (Plan) -> Plan) { _plan.value = f(_plan.value) }

    fun updateWorkout(workoutIndex: Int, f: (Workout) -> Workout) = updatePlan { p ->
        p.copy(workouts = p.workouts.mapIndexed { i, w -> if (i == workoutIndex) f(w) else w })
    }

    /** Drag-reorder exercises; a running workout of this plan follows along. */
    fun moveExercise(workoutIndex: Int, from: Int, to: Int) {
        updateWorkout(workoutIndex) { it.copy(exercises = it.exercises.moved(from, to)) }
        val w = _plan.value.workouts.getOrNull(workoutIndex) ?: return
        val s = _settings.value
        mutate { r -> if (r.workoutName == w.name) runner.moveExercise(r, w, from, to, s.transitionSec, s.defaultRestSec) else r }
    }

    fun updateExercise(workoutIndex: Int, exerciseIndex: Int, f: (Exercise) -> Exercise) =
        updateWorkout(workoutIndex) { w ->
            w.copy(exercises = w.exercises.mapIndexed { i, e -> if (i == exerciseIndex) f(e) else e })
        }

    fun imageFile(path: String?): File? = path?.let { File(dir, it) }?.takeIf { it.exists() }

    // ---- history ----

    fun deleteSession(id: Long) { _history.value = _history.value.remove(id) }
    fun deleteAllSessions() { _history.value = History() }
    fun deleteChangeRecord(at: Long) { _history.value = _history.value.removeChanges(at) }
    fun setSessionNotes(id: Long, notes: String) { _history.value = _history.value.setNotes(id, notes) }
    fun sessionNotes(id: Long): String = _history.value.sessions.firstOrNull { it.id == id }?.notes ?: ""

    // ---- workout run ----

    fun runWorkoutIndex(): Int = _run.value?.let { r -> _plan.value.workouts.indexOfFirst { it.name == r.workoutName } } ?: -1

    fun exerciseOfRun(i: Int): Exercise? =
        _run.value?.let { r -> _plan.value.workout(r.workoutName)?.exercises?.getOrNull(i) }

    fun start(workout: Workout) {
        val s = _settings.value
        _run.value = runner.start(workout, s.transitionSec, s.defaultRestSec, now())
        ensureService()
    }

    fun primary() { Beeper.stop(); act { runner.primary(it, now()) } }
    fun skip() { Beeper.stop(); act { runner.skip(it, now()) } }

    /** Do this exercise next instead of the plan's order (only between machines). */
    fun chooseNext(exerciseIndex: Int) = mutate { r ->
        val w = _plan.value.workout(r.workoutName) ?: return@mutate r
        val s = _settings.value
        runner.chooseNext(r, w, exerciseIndex, s.transitionSec, s.defaultRestSec)
    }
    fun setRunNotes(notes: String) = mutate { it.copy(notes = notes) }
    fun back() = mutate { runner.back(it, now()) }
    fun togglePause() = mutate { runner.togglePause(it, now()) }
    fun addTime(sec: Int) = mutate { runner.addTime(it, sec) }

    /** Called by the service clock. */
    fun tick() = act { runner.tick(it, now()) }

    /** End the workout now. Saves what was done so far. */
    fun stop() {
        val r = _run.value ?: return
        if (!r.done) saveSession(r)
        _run.value = null
    }

    /** Close the "workout complete" screen. */
    fun dismissFinished() { if (_run.value?.done == true) _run.value = null }

    private fun mutate(f: (RunState) -> RunState) {
        val r = _run.value ?: return
        _run.value = f(r)
    }

    @Synchronized
    private fun act(f: (RunState) -> gymhelper.core.RunResult) {
        val r = _run.value ?: return
        if (r.done) return
        val res = f(r)
        if (res.state != r) _run.value = res.state
        if (RunEvent.BEEP in res.events) Beeper.beep(app, _settings.value)
        if (RunEvent.FINISHED in res.events) saveSession(res.state)
    }

    private fun saveSession(r: RunState) {
        if (r.log.isEmpty()) return
        _history.value = _history.value.add(Session(r.startedAt, r.workoutName, r.startedAt, now(), r.log, notes = r.notes.trim()))
    }

    fun ensureService() {
        try {
            ContextCompat.startForegroundService(app, Intent(app, WorkoutService::class.java))
        } catch (e: Exception) {
            // Not allowed from the background; MainActivity calls this again when it opens.
        }
    }

    fun now() = System.currentTimeMillis()

    fun context(): Context = app
}
