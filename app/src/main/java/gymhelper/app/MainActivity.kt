package gymhelper.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import gymhelper.app.ui.GymAppUi
import gymhelper.app.ui.GymTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (AppState.run.value != null) AppState.ensureService()
        setContent { GymTheme { GymAppUi() } }
    }

    // Any touch anywhere in the app silences a ringing alert (the touch still works as usual).
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) Beeper.stop()
        return super.dispatchTouchEvent(ev)
    }

    // Opening the app (e.g. tapping the notification) silences a ringing alert.
    override fun onResume() {
        super.onResume()
        Beeper.stop()
    }
}
