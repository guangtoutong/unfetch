package app.unfetch.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val UnfetchBg = Color(0xFF070710)
val UnfetchSurface = Color(0xFF111222)
val UnfetchSurfaceVariant = Color(0xFF1A1C33)
val UnfetchPrimary = Color(0xFF6366F1)
val UnfetchSecondary = Color(0xFF22D3EE)
val UnfetchSuccess = Color(0xFF10B981)
val UnfetchError = Color(0xFFEF4444)
val UnfetchWarning = Color(0xFFF59E0B)

private val DarkColors = darkColorScheme(
    primary = UnfetchPrimary,
    onPrimary = Color.White,
    secondary = UnfetchSecondary,
    onSecondary = Color(0xFF041318),
    background = UnfetchBg,
    onBackground = Color(0xFFF1F5F9),
    surface = UnfetchSurface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = UnfetchSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
    error = UnfetchError,
    onError = Color.White
)

@Composable
fun UnfetchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
