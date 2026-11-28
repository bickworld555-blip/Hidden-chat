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

// Web MOBILE message-bubble tokens (src/styles.css .app-shell.is-mobile .message-bubble): outgoing --wa-out, incoming
// --wa-in, text --wa-text, meta/ticks --wa-sub — exactly as the WebView renders them on a phone.
@Composable fun outgoingBubbleColor(): Color = if (isSystemInDarkTheme()) Color(0xFF1B56A8) else Color(0xFFD2E5FF) // --wa-out
@Composable fun incomingBubbleColor(): Color = if (isSystemInDarkTheme()) Color(0xFF17243A) else Color(0xFFFFFFFF) // --wa-in
@Composable fun bubbleInkColor(): Color = if (isSystemInDarkTheme()) Color(0xFFE6EDF7) else Color(0xFF0F1B2D) // --wa-text
@Composable fun bubbleMetaColor(): Color = if (isSystemInDarkTheme()) Color(0xFF8FA3BF) else Color(0xFF5D6F86) // --wa-sub
// The conversation scroll + composer background (--wa-chat-bg) and the mobile header (--wa-panel).
@Composable fun chatBgColor(): Color = if (isSystemInDarkTheme()) Color(0xFF0A1220) else Color(0xFFE8EFF8) // --wa-chat-bg
@Composable fun composerFieldColor(): Color = if (isSystemInDarkTheme()) Color(0xFF222931) else Color(0xFFFAFBFC) // .composer bg
@Composable fun waDanger(): Color = if (isSystemInDarkTheme()) Color(0xFFF15C6D) else Color(0xFFEA0038) // .wa-info-row.danger

// Exact web design tokens (src/styles.css :root / .dark-theme) so the native chat list mirrors the WebView same-to-same:
// --wa-bg (page), --wa-panel (search / row-active), --wa-text (name ink), --wa-sub (preview/time/muted), --wa-line
// (dividers), --wa-green (accent). Plus the bottom-nav and unread-badge colors from .mobile-bottom-nav / .wa-badge.
@Composable fun waBg(): Color = if (isSystemInDarkTheme()) Color(0xFF0D1626) else Color(0xFFFFFFFF)
@Composable fun waPanel(): Color = if (isSystemInDarkTheme()) Color(0xFF16233A) else Color(0xFFF2F6FB)
@Composable fun waText(): Color = if (isSystemInDarkTheme()) Color(0xFFE6EDF7) else Color(0xFF0F1B2D)
@Composable fun waSub(): Color = if (isSystemInDarkTheme()) Color(0xFF8FA3BF) else Color(0xFF5D6F86)
@Composable fun waLine(): Color = if (isSystemInDarkTheme()) Color(0xFF1E2C45) else Color(0xFFE3EAF3)
@Composable fun waGreen(): Color = if (isSystemInDarkTheme()) Color(0xFF3B8CFF) else Color(0xFF1A73E8)
@Composable fun waNavBg(): Color = if (isSystemInDarkTheme()) Color(0xFF1D232B) else Color(0xFFFBFBFC)
@Composable fun waNavInactive(): Color = Color(0xFF89919B)
@Composable fun waNavActive(): Color = if (isSystemInDarkTheme()) Color(0xFF3162A2) else Color(0xFF2D6EC3)
@Composable fun waBadgeBg(): Color = if (isSystemInDarkTheme()) Color(0xFF2573DA) else Color(0xFF1A73E8)
@Composable fun waBadgeInk(): Color = if (isSystemInDarkTheme()) Color(0xFF0B1628) else Color.White

@Composable
fun HiddenTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}
