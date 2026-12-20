package gymhelper.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/**
 * Home screen widget: shows what the workout notification shows (countdown and stage, machine
 * and set) with the same two buttons. The workout service refreshes it whenever it refreshes the
 * notification.
 */
class WorkoutWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        /** Redraws every placed widget from the current app state. Cheap when none are placed. */
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, WorkoutWidget::class.java))
            if (ids.isNotEmpty()) update(context, manager, ids)
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val run = AppState.run.value
            val st = workoutStatus(run, AppState.plan.value, AppState.settings.value.muted, AppState.now())
            val v = RemoteViews(context.packageName, R.layout.widget_workout)
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 10, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            if (st == null) {
                v.setTextViewText(R.id.widget_title, "Gym Helper")
                v.setTextViewText(R.id.widget_text, if (run?.done == true) "Workout finished" else "No workout running")
                v.setViewVisibility(R.id.widget_buttons, View.GONE)
            } else {
                v.setTextViewText(R.id.widget_title, st.title)
                v.setTextViewText(R.id.widget_text, st.text)
                v.setViewVisibility(R.id.widget_buttons, View.VISIBLE)
                v.setTextViewText(R.id.widget_primary, st.primary)
                v.setTextViewText(R.id.widget_mute, st.mute)
                v.setOnClickPendingIntent(R.id.widget_primary, service(context, WorkoutService.ACTION_PRIMARY, 11))
                v.setOnClickPendingIntent(R.id.widget_mute, service(context, WorkoutService.ACTION_MUTE, 12))
            }
            manager.updateAppWidget(ids, v)
        }

        // A foreground-service start: allowed from a widget tap even if the service isn't running.
        private fun service(context: Context, action: String, code: Int) = PendingIntent.getForegroundService(
            context, code, Intent(context, WorkoutService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
