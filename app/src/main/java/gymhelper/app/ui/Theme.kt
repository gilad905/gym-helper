package gymhelper.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gymhelper.app.AppState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Green = Color(0xFF1F6F5C)

/** Light/dark follows the device; uses the wallpaper colors (Material You) where available. */
val TextScales = listOf(0.88f, 1f, 1.18f, 1.4f)
val TextSizeNames = listOf("Small", "Normal", "Large", "Huge")

private fun TextStyle.scaled(f: Float) = copy(
    fontSize = if (fontSize.isSp) (fontSize.value * f).sp else fontSize,
    lineHeight = if (lineHeight.isSp) (lineHeight.value * f).sp else lineHeight,
)

private fun Typography.scaled(f: Float) = Typography(
    displayLarge = displayLarge.scaled(f), displayMedium = displayMedium.scaled(f), displaySmall = displaySmall.scaled(f),
    headlineLarge = headlineLarge.scaled(f), headlineMedium = headlineMedium.scaled(f), headlineSmall = headlineSmall.scaled(f),
    titleLarge = titleLarge.scaled(f), titleMedium = titleMedium.scaled(f), titleSmall = titleSmall.scaled(f),
    bodyLarge = bodyLarge.scaled(f), bodyMedium = bodyMedium.scaled(f), bodySmall = bodySmall.scaled(f),
    labelLarge = labelLarge.scaled(f), labelMedium = labelMedium.scaled(f), labelSmall = labelSmall.scaled(f),
)

/** Text fields always use the Normal text size, so editing stays readable on Large/Huge. */
@Composable
fun NormalTextSize(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = MaterialTheme.colorScheme, typography = Typography(), content = content)

@Composable
fun GymTheme(content: @Composable () -> Unit) {
    val settings by AppState.settings.collectAsStateWithLifecycle()
    val scale = TextScales[settings.textSize.coerceIn(0, TextScales.lastIndex)]
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF7FD8BE))
        else -> lightColorScheme(primary = Green)
    }
    MaterialTheme(colorScheme = scheme, typography = Typography().scaled(scale), content = content)
}
