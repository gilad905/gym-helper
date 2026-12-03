package gymhelper.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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

    // Opening the app (e.g. tapping the notification) silences a ringing alert.
    override fun onResume() {
        super.onResume()
        Beeper.stop()
    }
}
