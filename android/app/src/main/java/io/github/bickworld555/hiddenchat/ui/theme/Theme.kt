package io.github.bickworld555.hiddenchat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * The app's visual language for the native (Compose) UI, aligned 1:1 to the web app's own tokens (src/styles.css):
 * the brand accent --accent (#1a73e8 light / #3b8cff dark), --wa-bg background, --wa-text ink, and the web's surface
 * colors, so the native screens read the same as the Hidden Messenger WebView.
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF3B8CFF),           // web --accent (dark)
    onPrimary = Color.White,
    background = Color(0xFF0D1626),         // web --wa-bg (dark)
    onBackground = Color(0xFFE6EDF7),       // web --wa-text (dark)
    surface = Color(0xFF1D232B),            // web .dark-theme header/sidebar
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF2D343D),     // web --line (dark) — dividers
    onSurfaceVariant = Color(0xFF9BA1A9),   // web muted
    secondary = Color(0xFF3B8CFF),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A73E8),            // web --accent (light)
    onPrimary = Color.White,
    background = Color(0xFFFFFFFF),         // web --wa-bg (light)
    onBackground = Color(0xFF0F1B2D),       // web --wa-text (light)
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F1B2D),
    surfaceVariant = Color(0xFFE8EAED),     // web conversation-header border — dividers
    onSurfaceVariant = Color(0xFF667481),   // web muted
    secondary = Color(0xFF1A73E8),
)

// Web message-bubble colors (src/styles.css .message-bubble): a soft light-blue-grey for our own messages and white for
// the other person's, with dark ink — not a bold filled bubble. Exposed as helpers so the conversation matches the web.
@Composable fun outgoingBubbleColor(): Color = if (isSystemInDarkTheme()) Color(0xFF313944) else Color(0xFFDEE6F1)
@Composable fun incomingBubbleColor(): Color = if (isSystemInDarkTheme()) Color(0xFF262D35) else Color(0xFFFFFFFF)
@Composable fun bubbleInkColor(): Color = if (isSystemInDarkTheme()) Color(0xFFE3E6EB) else Color(0xFF2B3440)
@Composable fun bubbleMetaColor(): Color = if (isSystemInDarkTheme()) Color(0xFF9BA1A9) else Color(0xFF7C8690)

@Composable
fun HiddenTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}
