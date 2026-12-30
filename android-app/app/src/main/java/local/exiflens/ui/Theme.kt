package local.exiflens.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Graphite = Color(0xFF0C0D10)
val PanelColor = Color(0xFF15171C)
val Hairline = Color(0xFF2A2D35)
val Amber = Color(0xFFE5A93C)
val AmberDeep = Color(0xFF7A5518)
val Cyan = Color(0xFF4FC3F7)
val Alert = Color(0xFFEF5350)
val Safe = Color(0xFF66BB6A)
val Ink = Color(0xFFE9E7E2)
val Muted = Color(0xFF8B8F99)

private val Darkroom = darkColorScheme(
    primary = Amber,
    onPrimary = Graphite,
    secondary = Cyan,
    onSecondary = Graphite,
    error = Alert,
    background = Graphite,
    onBackground = Ink,
    surface = Graphite,
    onSurface = Ink,
    surfaceVariant = PanelColor,
    onSurfaceVariant = Muted,
    surfaceContainer = PanelColor,
    secondaryContainer = Hairline,
    onSecondaryContainer = Amber,
    outline = Hairline,
)

@Composable
fun ExifLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Darkroom, content = content)
}
