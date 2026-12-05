package gymhelper.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SysSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import gymhelper.app.AppState
import gymhelper.app.Settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onImport: () -> Unit, onExport: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionTitle(Icons.Filled.Timer, "Timers")
        DurationSetting("Machine switch", settings.transitionSec) { s -> AppState.updateSettings { it.copy(transitionSec = s) } }
        DurationSetting("Rest when the plan has none", settings.defaultRestSec) { s -> AppState.updateSettings { it.copy(defaultRestSec = s) } }

        HorizontalDivider()
        SectionTitle(Icons.Filled.NotificationsActive, "Alerts")
        SwitchRow("Mute beeps", settings.muted) { AppState.toggleMute() }
        Text("Alert")
        val beepOptions = listOf(6, 3, 1)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            beepOptions.forEachIndexed { i, n ->
                SegmentedButton(
                    selected = settings.beeps == n,
                    onClick = { AppState.updateSettings { it.copy(beeps = n) } },
                    shape = SegmentedButtonDefaults.itemShape(i, beepOptions.size),
                ) { Text(if (n == 1) "1 beep" else "$n beeps") }
            }
        }
        SwitchRow("Vibrate", settings.vibrate) { v -> AppState.updateSettings { it.copy(vibrate = v) } }
        Text(
            "Beeps play on the speaker at alarm volume. With headphones connected they play only in the headphones, at media volume. Tap anywhere to stop them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val live by AppState.liveUpdateStatus.collectAsStateWithLifecycle()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Status bar timer (Live Update)")
                Text(live, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { openNotificationSettings(ctx) }) { Text("Settings") }
        }
        SwitchRow("Keep screen on during workouts", settings.keepScreenOn) { v -> AppState.updateSettings { it.copy(keepScreenOn = v) } }

        HorizontalDivider()
        SectionTitle(Icons.Filled.FormatSize, "Text size")
        Text(
            "The running timer and the big action button keep their size.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TextSizeNames.forEachIndexed { i, name ->
                SegmentedButton(
                    selected = settings.textSize == i,
                    onClick = { AppState.updateSettings { it.copy(textSize = i) } },
                    shape = SegmentedButtonDefaults.itemShape(i, TextSizeNames.size),
                ) { Text(name) }
            }
        }

        HorizontalDivider()
        SectionTitle(Icons.Filled.Folder, "Plan files")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onImport) { Text("Import .md / .zip") }
            OutlinedButton(onClick = onExport) { Text("Export zip") }
        }
        Text(
            "Export writes plan.md, its photos and history.md into one zip.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        SectionTitle(Icons.Filled.SystemUpdate, "Updating the app")
        Text(
            "Samsung's Auto Blocker stops installs from outside the Play Store. Turn it off under Security, install the update, then turn it back on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { openSecuritySettings(ctx) }) { Text("Security settings") }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Download latest") }
        }

        HorizontalDivider()
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        val built = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
            .format(java.time.Instant.ofEpochMilli(gymhelper.app.BuildConfig.BUILD_TIME).atZone(java.time.ZoneId.systemDefault()))
        Text("Gym Helper $version · built $built", style = MaterialTheme.typography.bodySmall)
    }
}

private const val RELEASES_URL = "https://github.com/gilad905/gym-helper/releases/latest"

/** Opens the phone's security settings (Samsung: Security and privacy, where Auto Blocker lives). */
private fun openSecuritySettings(ctx: Context) {
    val tries = listOf(
        Intent(SysSettings.ACTION_SECURITY_SETTINGS),
        Intent(SysSettings.ACTION_SETTINGS),
    )
    for (i in tries) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}

/** Opens the Live Update toggle for this app if the system has one, else its notification settings. */
private fun openNotificationSettings(ctx: Context) {
    val pkg = ctx.packageName
    val tries = listOf(
        Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(SysSettings.EXTRA_APP_PACKAGE, pkg),
        Intent(SysSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SysSettings.EXTRA_APP_PACKAGE, pkg),
    )
    for (i in tries) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        }
    }
}

@Composable
private fun SectionTitle(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DurationSetting(label: String, sec: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        EditField(
            sec.toString(),
            { v -> v.trim().toIntOrNull()?.let { if (it in 0..3600) onChange(it) } },
            Modifier.fillMaxWidth(0.4f),
            label = "seconds",
            number = true,
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
